package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.FreeCamModule;

import com.mojang.authlib.GameProfile;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import org.lwjgl.glfw.GLFW;

import java.util.UUID;

/**
 * Runtime for the FreeCam module.
 *
 * A detached RemotePlayer is the camera entity; the real player stays put
 * and keeps running AutoSandV2.
 *
 * Everything that must look smooth (mouse look, camera movement) is done
 * once per rendered FRAME from a HUD callback, not once per tick. Doing it
 * per tick (20 Hz) was the cause of the heavy camera jitter.
 *
 * Mouse look without mixins: vanilla turns the real player with the mouse.
 * The camera accumulates the same turn, minus whatever the modules rotated
 * the player by themselves (measured between pre() and post()).
 *
 * Tick order in Plaguev2Client: FreeCam.pre -> AutoSand / AutoSandV2 /
 * DragonFly -> FreeCam.post.
 */
public final class FreeCam {

    private static final Identifier HUD_ID =
            Identifier.fromNamespaceAndPath("plaguev2", "freecam_frame");

    private static boolean registered;

    private static RemotePlayer camera;
    private static ClientLevel cameraLevel;
    private static boolean active;

    private static double camX, camY, camZ;
    private static float camYaw, camPitch;

    // Last player rotation the camera has already accounted for.
    private static float seenYaw, seenPitch;
    // Rotation applied by modules since the last frame (not mouse input).
    private static float moduleYaw, modulePitch;
    private static float beforeYaw, beforePitch;

    private static long lastFrameNanos;

    private FreeCam() {
    }

    /** Call once from HudRenderer.register(). */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        HudElementRegistry.addFirst(HUD_ID, FreeCam::frame);
    }

    public static boolean isActive() {
        return active;
    }

    // ------------------------------------------------------------
    // Tick part: lifecycle, input blocking, module rotation bookkeeping
    // ------------------------------------------------------------

    public static void pre(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("FreeCam");
        LocalPlayer player = client.player;
        boolean wanted = found instanceof FreeCamModule module && module.isEnabled()
                && player != null && client.level != null;

        if (!wanted) {
            if (active) {
                deactivate(client);
            }
            return;
        }

        if (active && cameraLevel != client.level) {
            deactivate(client);
        }
        if (!active) {
            activate(client, player);
        }
        if (client.getCameraEntity() != camera) {
            client.setCameraEntity(camera);
        }

        if (client.screen == null) {
            // The real player must not walk around while the camera flies.
            client.options.keyUp.setDown(false);
            client.options.keyDown.setDown(false);
            client.options.keyLeft.setDown(false);
            client.options.keyRight.setDown(false);
            client.options.keyJump.setDown(false);
            client.options.keyShift.setDown(false);
            client.options.keySprint.setDown(false);
        }

        beforeYaw = player.getYRot();
        beforePitch = player.getXRot();
    }

    public static void post(Minecraft client) {
        LocalPlayer player = client.player;
        if (!active || player == null) {
            return;
        }
        // Rotation done by modules inside this tick is not mouse input.
        moduleYaw += player.getYRot() - beforeYaw;
        modulePitch += player.getXRot() - beforePitch;
    }

    /** Rotation applied by a module outside the tick (not mouse input). */
    static void addModuleRotation(float yaw, float pitch) {
        if (active) {
            moduleYaw += yaw;
            modulePitch += pitch;
        }
    }

    public static void reset(Minecraft client) {
        if (active) {
            deactivate(client);
        }
    }

    // ------------------------------------------------------------
    // Frame part: smooth look and movement
    // ------------------------------------------------------------

    private static void frame(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (!active || camera == null || client.player == null) {
            lastFrameNanos = 0L;
            return;
        }

        Module found = ModuleManager.getInstance().getModule("FreeCam");
        if (!(found instanceof FreeCamModule module)) {
            return;
        }

        long now = System.nanoTime();
        double dt = lastFrameNanos == 0L
                ? 0.0 : Math.min(0.1, (now - lastFrameNanos) / 1_000_000_000.0);
        lastFrameNanos = now;

        LocalPlayer player = client.player;

        // Mouse look: everything that turned the player and was not a module.
        float dyaw = player.getYRot() - seenYaw - moduleYaw;
        float dpitch = player.getXRot() - seenPitch - modulePitch;
        seenYaw = player.getYRot();
        seenPitch = player.getXRot();
        moduleYaw = 0.0f;
        modulePitch = 0.0f;
        camYaw += dyaw;
        camPitch = Mth.clamp(camPitch + dpitch, -90.0f, 90.0f);

        double mx = 0.0, my = 0.0, mz = 0.0;
        if (client.screen == null && dt > 0.0) {
            long window = client.getWindow().handle();
            double forward = axis(window, GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_S);
            double side = axis(window, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_A);
            double vertical = axis(window, GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_LEFT_SHIFT);

            double yaw = Math.toRadians(camYaw);
            double pitch = Math.toRadians(camPitch);
            double fx = -Math.sin(yaw) * Math.cos(pitch);
            double fy = -Math.sin(pitch);
            double fz = Math.cos(yaw) * Math.cos(pitch);
            double rx = -Math.cos(yaw);
            double rz = -Math.sin(yaw);

            mx = fx * forward + rx * side;
            my = fy * forward + vertical;
            mz = fz * forward + rz * side;
            double length = Math.sqrt(mx * mx + my * my + mz * mz);
            if (length > 1.0) {
                mx /= length;
                my /= length;
                mz /= length;
            }

            // Slider value = tens of blocks per second.
            double speed = module.speed.getValue() * 10.0;
            if (module.fastWithCtrl.isEnabled()
                    && GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS) {
                speed *= 3.0;
            }
            mx *= speed * dt;
            my *= speed * dt;
            mz *= speed * dt;
        }

        camX += mx;
        camY += my;
        camZ += mz;
        applyToEntity();
    }

    // ------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------

    private static double axis(long window, int positive, int negative) {
        return (GLFW.glfwGetKey(window, positive) == GLFW.GLFW_PRESS ? 1.0 : 0.0)
                - (GLFW.glfwGetKey(window, negative) == GLFW.GLFW_PRESS ? 1.0 : 0.0);
    }

    /** Old and new values are equal, so the renderer does no tick interpolation. */
    private static void applyToEntity() {
        camera.setPos(camX, camY, camZ);
        camera.setYRot(camYaw);
        camera.setXRot(camPitch);
        camera.xo = camX;
        camera.yo = camY;
        camera.zo = camZ;
        camera.yRotO = camYaw;
        camera.xRotO = camPitch;
        // LivingEntity#getViewYRot reads the HEAD rotation, not yRot. The
        // entity is never ticked, so yHeadRot has to be driven by hand,
        // otherwise the camera can not turn left/right.
        camera.setYHeadRot(camYaw);
        camera.yHeadRotO = camYaw;
        camera.yBodyRot = camYaw;
        camera.yBodyRotO = camYaw;
    }

    private static void activate(Minecraft client, LocalPlayer player) {
        cameraLevel = client.level;
        camera = new RemotePlayer(client.level,
                new GameProfile(UUID.randomUUID(), "FreeCam"));
        camX = player.getX();
        camY = player.getY();
        camZ = player.getZ();
        camYaw = player.getYRot();
        camPitch = player.getXRot();
        seenYaw = camYaw;
        seenPitch = camPitch;
        moduleYaw = 0.0f;
        modulePitch = 0.0f;
        lastFrameNanos = 0L;
        applyToEntity();
        client.setCameraEntity(camera);
        active = true;
    }

    private static void deactivate(Minecraft client) {
        active = false;
        camera = null;
        cameraLevel = null;
        lastFrameNanos = 0L;
        if (client != null && client.player != null) {
            client.setCameraEntity(client.player);
        }
    }
}