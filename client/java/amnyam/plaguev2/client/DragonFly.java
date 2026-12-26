package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.DragonFlyModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Runtime implementation for the existing Plague DragonFly module.
 * Uses Minecraft's existing flying-speed ability and does not enable flight.
 * Flight speed support with gentle braking that cooperates with AutoSand.
 */
public final class DragonFly {

    private static LocalPlayer trackedPlayer;
    private static float originalFlyingSpeed = -1.0F;

    private DragonFly() {
    }

    /** Call once per client tick, after AutoSand.tick(client). */
    public static void tick(Minecraft client) {
        if (client == null) {
            restoreFlyingSpeed();
            return;
        }

        Module found = ModuleManager.getInstance().getModule("DragonFly");
        LocalPlayer player = client.player;

        if (!(found instanceof DragonFlyModule module)) {
            restoreFlyingSpeed();
            return;
        }

        if (!module.isEnabled()) {
            restoreFlyingSpeed();
            return;
        }

        if (player == null || client.level == null || !player.isAlive()) {
            restoreFlyingSpeed();
            return;
        }

        if (!player.getAbilities().flying) {
            restoreFlyingSpeed();
            return;
        }

        if (trackedPlayer != player) {
            restoreFlyingSpeed();
            trackedPlayer = player;
            originalFlyingSpeed = player.getAbilities().getFlyingSpeed();
        }

        if (!Float.isFinite(originalFlyingSpeed) || originalFlyingSpeed <= 0.0F) {
            originalFlyingSpeed = player.getAbilities().getFlyingSpeed();
        }

        // Vanilla flight is about 10.9 blocks per second.
        float multiplier = module.speed.getValue().floatValue() / 10.9F;
        if (!Float.isFinite(multiplier)) {
            multiplier = 1.0F;
        }
        multiplier = Math.max(0.9F, Math.min(7.4F, multiplier));
        if (AutoSand.isActive()) {
            multiplier = Math.min(multiplier, 1.15F);
        }

        float boostedSpeed = originalFlyingSpeed * multiplier;
        if (!Float.isFinite(boostedSpeed)) {
            boostedSpeed = originalFlyingSpeed;
        }

        player.getAbilities().setFlyingSpeed(boostedSpeed);

        if (module.quickStop.isEnabled() && client.screen == null) {
            if (AutoSand.isActive()) {
                brakeBeforeTurn(client.options, player);
            } else if (AutoSandV2.isActive()) {
                // AutoSandV2 drives the velocity itself; any braking from
                // here would fight its landing on the waypoints.
            } else {
                applyQuickStop(client.options, player);
            }
        }

        if (module.instantMotion.isEnabled() && !AutoSand.isActive()
                && !AutoSandV2.isActive()
                && client.screen == null) {
            applyInstantMotion(client.options, player, multiplier);
        }
    }

    public static void reset() {
        restoreFlyingSpeed();
    }

    private static void applyQuickStop(Options options, LocalPlayer player) {
        boolean hasHorizontalInput = options.keyUp.isDown()
                || options.keyDown.isDown()
                || options.keyLeft.isDown()
                || options.keyRight.isDown();

        if (hasHorizontalInput) {
            return;
        }

        Vec3 velocity = player.getDeltaMovement();
        if (Math.abs(velocity.x) + Math.abs(velocity.z) > 0.002) {
            player.setDeltaMovement(velocity.x * 0.55, velocity.y,
                    velocity.z * 0.55);
        }
    }

    private static void brakeBeforeTurn(Options options, LocalPlayer player) {
        if (!options.keyUp.isDown() && !options.keyDown.isDown()
                && !options.keyLeft.isDown() && !options.keyRight.isDown()) {
            applyQuickStop(options, player);
            return;
        }

        Vec3 velocity = player.getDeltaMovement();
        double speed = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        if (speed < 0.01) {
            return;
        }

        double velocityYaw = Math.toDegrees(Math.atan2(-velocity.x, velocity.z));
        double yawError = Math.abs(net.minecraft.util.Mth.wrapDegrees(
                player.getYRot() - (float) velocityYaw));
        if (yawError > 22.0) {
            double damping = yawError > 75.0 ? 0.62 : 0.82;
            player.setDeltaMovement(velocity.x * damping, velocity.y,
                    velocity.z * damping);
        }
    }

    private static void applyInstantMotion(
            Options options,
            LocalPlayer player,
            float multiplier
    ) {
        double forward = (options.keyUp.isDown() ? 1.0 : 0.0)
                - (options.keyDown.isDown() ? 1.0 : 0.0);
        double side = (options.keyLeft.isDown() ? 1.0 : 0.0)
                - (options.keyRight.isDown() ? 1.0 : 0.0);
        double speed = Math.min(4.0, multiplier * 0.545);
        Vec3 velocity = player.getDeltaMovement();
        if (forward != 0.0 || side != 0.0) {
            double norm = Math.sqrt(forward * forward + side * side);
            forward /= norm;
            side /= norm;
            double yaw = Math.toRadians(player.getYRot());
            double x = -Math.sin(yaw) * forward + Math.cos(yaw) * side;
            double z = Math.cos(yaw) * forward + Math.sin(yaw) * side;
            player.setDeltaMovement(x * speed, velocity.y, z * speed);
        } else {
            player.setDeltaMovement(0.0, velocity.y, 0.0);
        }

        double vertical = (options.keyJump.isDown() ? Math.min(1.0, speed * 0.4) : 0.0)
                - (options.keyShift.isDown() ? Math.min(1.0, speed * 0.4) : 0.0);
        if (vertical != 0.0) {
            Vec3 current = player.getDeltaMovement();
            player.setDeltaMovement(current.x, vertical, current.z);
        }
    }

    private static void restoreFlyingSpeed() {
        if (trackedPlayer != null && Float.isFinite(originalFlyingSpeed)
                && originalFlyingSpeed > 0.0F) {
            trackedPlayer.getAbilities().setFlyingSpeed(originalFlyingSpeed);
        }

        trackedPlayer = null;
        originalFlyingSpeed = -1.0F;
    }
}