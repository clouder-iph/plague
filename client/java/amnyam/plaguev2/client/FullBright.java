package amnyam.plaguev2.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * FullBright through a client-side Night Vision effect. Changing the gamma
 * option does not brighten anything in recent versions (the slider is
 * clamped), the effect is applied directly to the light texture instead.
 *
 * Call once per client tick: FullBright.tick(client, moduleEnabled).
 */
public final class FullBright {

    private static final int DURATION = 1_000_000;

    // True while the effect on the player is the one WE added.
    private static boolean applied;
    private static LocalPlayer appliedTo;

    private FullBright() {
    }

    public static void tick(Minecraft client, boolean enabled) {
        LocalPlayer player = client == null ? null : client.player;

        if (player == null) {
            applied = false;
            appliedTo = null;
            return;
        }

        if (appliedTo != player) {
            // New player object (respawn, dimension change, rejoin).
            applied = false;
            appliedTo = player;
        }

        MobEffectInstance current = player.getEffect(MobEffects.NIGHT_VISION);

        if (enabled) {
            // A real Night Vision from the server is left alone.
            if (current == null || (applied && current.getDuration() < 20_000)) {
                player.addEffect(new MobEffectInstance(
                        MobEffects.NIGHT_VISION,
                        DURATION,
                        0,
                        false,
                        false,
                        false
                ));
                applied = true;
            }

        } else if (applied) {
            player.removeEffect(MobEffects.NIGHT_VISION);
            applied = false;
        }
    }

    public static void reset() {
        Minecraft client = Minecraft.getInstance();

        if (applied && client != null && client.player != null) {
            client.player.removeEffect(MobEffects.NIGHT_VISION);
        }

        applied = false;
        appliedTo = null;
    }
}