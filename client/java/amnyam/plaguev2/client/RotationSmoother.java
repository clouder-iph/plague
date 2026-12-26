package amnyam.plaguev2.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * Smooth head rotation for AutoSandV2. The module only says WHERE to look
 * (once per tick); the head is moved every rendered frame with a critically
 * damped spring: it accelerates, is fast on large angles and brakes softly.
 * A small random change of tempo on every new direction keeps it lively.
 */
public final class RotationSmoother {

    private static boolean registered;
    /** Adds a slowly changing small error to where the head points. */
    static boolean humanize;
    /** 1.0 is the configured speed, lower turns more slowly. */
    static double speedFactor = 1.0;
    private static double noiseYaw, noisePitch;
    private static long noiseUntil;
    private static boolean active;

    private static float wantedYaw;
    private static float wantedPitch;
    private static double yawVelocity;
    private static double pitchVelocity;
    private static double smoothTime = 0.1;
    private static double maxSpeed = 600.0;
    private static double tempo = 1.0;

    private static long lastRequest;
    private static long lastFrame;

    private RotationSmoother() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        HudElementRegistry.addFirst(
                Identifier.fromNamespaceAndPath("plaguev2", "rotation_frame"),
                RotationSmoother::frame);
    }

    public static void request(LocalPlayer player, float yaw, float pitch,
                               float rotationSpeed) {
        long now = System.currentTimeMillis();

        if (!active || Math.abs(Mth.wrapDegrees(yaw - wantedYaw)) > 15.0f) {
            tempo = 0.85 + Math.random() * 0.35;
        }

        if (humanize && now > noiseUntil) {
            noiseYaw = (Math.random() - 0.5) * 3.0;
            noisePitch = (Math.random() - 0.5) * 2.0;
            noiseUntil = now + 250 + (long) (Math.random() * 600);
        }
        if (humanize) {
            yaw += (float) noiseYaw;
            pitch += (float) noisePitch;
        }
        wantedYaw = yaw;
        rotationSpeed *= (float) speedFactor;
        wantedPitch = Mth.clamp(pitch, -90.0f, 90.0f);
        // Setting 5..180: higher means a shorter turn and a higher speed cap.
        smoothTime = Mth.clamp(0.17 - rotationSpeed * 0.0012, 0.045, 0.17) * tempo;
        maxSpeed = Math.max(90.0, rotationSpeed * 16.0);
        active = true;
        lastRequest = now;

        // HUD hidden (F1): no frames arrive, so turn once per tick instead.
        if (now - lastFrame > 250L) {
            apply(player, 0.05);
        }
    }

    public static void stop() {
        active = false;
        yawVelocity = 0.0;
        pitchVelocity = 0.0;
    }

    private static void frame(GuiGraphics graphics, DeltaTracker deltaTracker) {
        long now = System.currentTimeMillis();
        double dt = Math.min(0.05, Math.max(0.0, (now - lastFrame) / 1000.0));
        lastFrame = now;

        Minecraft client = Minecraft.getInstance();
        if (!active || client.player == null) {
            return;
        }
        // No new request for a while (module off, menu open): stop turning.
        if (now - lastRequest > 250L || AutoSandV2.pausedBy(client.screen)) {
            stop();
            return;
        }
        apply(client.player, dt);
    }

    private static void apply(LocalPlayer player, double dt) {
        if (dt <= 0.0) {
            return;
        }

        float yaw = player.getYRot();
        float pitch = player.getXRot();

        double[] yawStep = damp(Mth.wrapDegrees(wantedYaw - yaw), yawVelocity, dt);
        double[] pitchStep = damp(wantedPitch - pitch, pitchVelocity, dt);
        yawVelocity = yawStep[1];
        pitchVelocity = pitchStep[1];

        float newYaw = yaw + (float) yawStep[0];
        float newPitch = Mth.clamp(pitch + (float) pitchStep[0], -90.0f, 90.0f);

        player.setYRot(newYaw);
        player.setXRot(newPitch);
        // The free camera must not read this as mouse movement.
        FreeCam.addModuleRotation(newYaw - yaw, newPitch - pitch);
    }

    /** Critically damped step towards {@code error}; returns {delta, velocity}. */
    private static double[] damp(double error, double velocity, double dt) {
        double omega = 2.0 / smoothTime;
        double x = omega * dt;
        double decay = 1.0 / (1.0 + x + 0.48 * x * x + 0.235 * x * x * x);
        double limit = maxSpeed * smoothTime;
        double change = -Mth.clamp(error, -limit, limit);
        double temp = (velocity + omega * change) * dt;
        double newVelocity = (velocity - omega * temp) * decay;
        double delta = -change + (change + temp) * decay;

        if ((error > 0.0) == (delta > error)) {
            return new double[] {error, 0.0};
        }
        return new double[] {delta, newVelocity};
    }
}