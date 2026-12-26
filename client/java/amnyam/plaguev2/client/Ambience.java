package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AmbienceModule;

import com.mojang.blaze3d.platform.NativeImage;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3x2fStack;

/**
 * Port of the "Afterglow" script as screen overlays: same palettes, sun,
 * rays, mist, glow, vignette and fireflies. Wet reflections and real shadows
 * need a depth shader and are not included.
 */
public final class Ambience {

    private static final Identifier GLOW = Identifier.fromNamespaceAndPath("plaguev2", "glow");
    private static final Identifier VIGNETTE =
            Identifier.fromNamespaceAndPath("plaguev2", "vignette");
    private static boolean textures;
    private static float outdoor = 1.0f;
    private static float sunOpen = 1.0f;

    private Ambience() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(Ambience::tick);
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("plaguev2", "ambience"),
                Ambience::render);
    }

    private static AmbienceModule module(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("Ambience");
        return found instanceof AmbienceModule module && module.isEnabled()
                && client.level != null && client.player != null
                && client.level.dimension() == Level.OVERWORLD ? module : null;
    }

    private static Vec3 sun(AmbienceModule m) {
        double a = Math.toRadians(m.azimuth.getValue()), h = Math.toRadians(m.elevation.getValue());
        return new Vec3(-Math.sin(a) * Math.cos(h), Math.sin(h), Math.cos(a) * Math.cos(h));
    }

    private static void tick(Minecraft client) {
        AmbienceModule m = module(client);
        if (m == null) {
            return;
        }
        if (m.dusk.isEnabled()) {
            long time = "Moonlight".equals(m.light.getValue()) ? 17800L : 11900L;
            client.level.setTimeFromServer(client.level.getGameTime(), time, false);
            client.level.setRainLevel(0.0f);
            client.level.setThunderLevel(0.0f);
        }
        int sky = client.level.getBrightness(LightLayer.SKY,
                client.player.blockPosition().above());
        outdoor += 0.14f * (Math.min(1.0f, Math.max(0.0f, (sky - 3) / 10.0f)) - outdoor);
        Vec3 eye = client.player.getEyePosition();
        boolean open = client.level.clip(new ClipContext(eye, eye.add(sun(m).scale(64)),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player))
                .getType() == HitResult.Type.MISS;
        sunOpen += 0.2f * ((open ? 1.0f : 0.15f) - sunOpen);
    }

    private static int argb(double alpha, int rgb) {
        return ((int) Math.max(0, Math.min(255, alpha * 255)) << 24) | (rgb & 0xFFFFFF);
    }

    private static void texture(Identifier id, boolean vignette) {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, 128, 128, false);
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                double r = Math.hypot(x - 63.5, y - 63.5) / 63.5;
                double a = vignette ? Math.min(1.0, r * r * 0.5)
                        : Math.exp(-r * 4.0) * Math.max(0.0, 1.0 - r);
                image.setPixel(x, y, argb(a, 0xFFFFFF));
            }
        }
        Minecraft.getInstance().getTextureManager().register(id,
                new DynamicTexture(() -> "Plague Ambience", image));
    }

    private static void sprite(GuiGraphics g, Identifier id, float x, float y,
                               float width, float height, int color) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(width / 128.0f, height / 128.0f);
        g.blit(RenderPipelines.GUI_TEXTURED, id, 0, 0, 0.0f, 0.0f,
                128, 128, 128, 128, 128, 128, color);
        pose.popMatrix();
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        AmbienceModule m = module(client);
        if (m == null || client.getCameraEntity() == null) {
            return;
        }
        if (!textures) {
            texture(GLOW, false);
            texture(VIGNETTE, true);
            textures = true;
        }
        // Palettes of the script (agHot, agHorizon, agHigh, agShade).
        int theme = "Rose".equals(m.light.getValue()) ? 1
                : "Moonlight".equals(m.light.getValue()) ? 2 : 0;
        int hot = new int[] {0xFF7A2A, 0xFF636E, 0x457DDB}[theme];
        int horizon = new int[] {0xD66B57, 0xC45E8F, 0x1D2E63}[theme];
        int high = new int[] {0x0C2844, 0x1B1347, 0x020411}[theme];
        int shade = new int[] {0x13273A, 0x211F40, 0x0C1836}[theme];

        float partial = delta.getGameTimeDeltaPartialTick(true);
        int w = g.guiWidth(), h = g.guiHeight();
        Vec3 eye = client.getCameraEntity().getEyePosition(partial);
        Vec3 look = client.getCameraEntity().getViewVector(partial);
        double t = (System.currentTimeMillis() % 10_000_000L) * 0.001;

        // Where the horizon is on screen.
        Vec3 flat = new Vec3(look.x, 0.0, look.z);
        double[] point = flat.lengthSqr() < 1.0e-4 ? null
                : WorldOverlay.project(g, eye.add(flat.normalize().scale(100.0)), partial);
        int line = point != null ? (int) Math.max(-h, Math.min(2 * h, point[1]))
                : look.y > 0 ? 2 * h : -h;

        double sky = outdoor;
        g.fillGradient(0, Math.min(0, line - h), w, line - h / 4, argb(0.40 * sky, high),
                argb(0.26 * sky, high));
        g.fillGradient(0, line - h / 4, w, line, argb(0.26 * sky, high), argb(0.30 * sky, horizon));
        // Mist: thickest on the horizon.
        double fog = m.fog.getValue() * sky;
        g.fillGradient(0, line, w, line + h / 6, argb(0.20 * fog, horizon), argb(0.09 * fog, shade));
        g.fillGradient(0, line - h / 14, w, line, argb(0.0, horizon), argb(0.20 * fog, horizon));
        g.fillGradient(0, line + h / 6, w, Math.max(h, line + h / 3), argb(0.09 * fog, shade),
                argb(0.05 * fog, shade));
        g.fill(0, 0, w, h, argb(0.06 * sky, shade));

        // Sun or moon with halo and rays.
        double[] at = WorldOverlay.project(g, eye.add(sun(m).scale(100.0)), partial);
        if (at != null && Math.abs(at[0]) < w * 2 && Math.abs(at[1]) < h * 2) {
            float x = (float) at[0], y = (float) at[1];
            double glow = m.bloom.getValue() * sunOpen * sky;
            float big = (float) (h * (1.1 + 0.5 * m.bloom.getValue()));
            sprite(g, GLOW, x - big / 2, y - big / 2, big, big, argb(0.62 * glow, hot));
            float core = h * 0.28f;
            sprite(g, GLOW, x - core / 2, y - core / 2, core, core, argb(0.9 * glow, hot));
            if (sunOpen > 0.5f) {
                int radius = Math.max(4, h / 42);
                RenderUtils.rounded(g, (int) x - radius, (int) y - radius, radius * 2, radius * 2,
                        radius, argb(0.92 * sky, theme == 2 ? 0xDBF7FF : 0xFFF4D8));
            }
            int count = switch (m.quality.getValue()) {
                case "Fast" -> 8;
                case "Ultra" -> 32;
                default -> 18;
            };
            double strength = m.rays.getValue() * sunOpen * sky;
            Matrix3x2fStack pose = g.pose();
            for (int i = 0; i < count && strength > 0.01; i++) {
                double wave = 0.5 + 0.5 * Math.sin(i * 12.9898 + t * 0.35);
                pose.pushMatrix();
                pose.translate(x, y);
                pose.rotate((float) (i * Math.PI * 2 / count + 0.07 * Math.sin(t * 0.2 + i)));
                int length = (int) (h * (0.35 + 0.55 * wave));
                int half = 3 + (int) (7 * wave);
                g.fillGradient(-half, 0, half, length, argb(0.085 * strength * (0.4 + wave), hot),
                        argb(0.0, hot));
                pose.popMatrix();
            }
        }
        double exposure = m.exposure.getValue() - 1.0;
        if (exposure > 0.0) {
            g.fill(0, 0, w, h, argb(exposure * 0.14, 0xFFFFFF));
        } else if (exposure < 0.0) {
            g.fill(0, 0, w, h, argb(-exposure * 0.6, 0x000000));
        }
        sprite(g, VIGNETTE, 0, 0, w, h, argb(0.75, 0x000000));
        if (m.fireflies.isEnabled() && outdoor > 0.02f) {
            fireflies(g, client, m, eye, partial, t, theme == 2);
        }
    }

    private static double wrap(double value, double range) {
        double r = value % range;
        return r < 0 ? r + range : r;
    }

    private static void fireflies(GuiGraphics g, Minecraft client, AmbienceModule m, Vec3 eye,
                                  float partial, double t, boolean moon) {
        int tint = moon ? 0x6DEEFF : 0xFFCA58;
        Vec3 p = client.player.getPosition(partial);
        int count = "Fast".equals(m.quality.getValue()) ? 48 : 96;
        for (int i = 1; i <= count; i++) {
            double x = wrap(i * 47.43 + i * i * 4.134 + Math.sin(t * 0.41 + i) * 0.65 - p.x + 12, 24) - 12;
            double z = wrap(i * 11.782 + i * i * 1.672 + Math.cos(t * 0.35 + i * 2) * 0.78 - p.z + 12, 24) - 12;
            double y = wrap(i * 2.691 + 0.38 * Math.sin(t * 0.74 + i) - p.y + 3, 8) - 3;
            double k = Math.min(1.0, Math.min((12 - Math.max(Math.abs(x), Math.abs(z))) * 0.4,
                    Math.min((5 - y) * 1.5, y + 3))) * outdoor;
            Vec3 point = new Vec3(p.x + x, p.y + y, p.z + z);
            double[] at = k <= 0 ? null : WorldOverlay.project(g, point, partial);
            if (at == null || at[0] < 0 || at[1] < 0 || at[0] > g.guiWidth()
                    || at[1] > g.guiHeight()) {
                continue;
            }
            double f = 0.5 + 0.5 * Math.sin(i * 32.13 + t * 1.7);
            float size = (float) Math.min(40.0, (0.075 + 0.09 * f) * g.guiHeight() * 2.6
                    / Math.max(1.0, eye.distanceTo(point)));
            sprite(g, GLOW, (float) at[0] - size, (float) at[1] - size, size * 2, size * 2,
                    argb(k * (0.18 + 0.82 * f), tint));
            g.fill((int) at[0], (int) at[1], (int) at[0] + 1, (int) at[1] + 1,
                    argb(k * f, 0xFFFFFF));
        }
    }
}