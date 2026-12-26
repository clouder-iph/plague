package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoSandV2Module;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3x2fStack;

import java.util.List;

/** Thin route line of AutoSandV2 with node dots and a green diamond on the target. */
public final class SandPathOverlay {

    private SandPathOverlay() {
    }

    static void register() {
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("plaguev2", "sand_path"),
                SandPathOverlay::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Module found = ModuleManager.getInstance().getModule("AutoSandV2");
        if (!(found instanceof AutoSandV2Module module) || !module.isEnabled()
                || !module.showPath.isEnabled()) {
            return;
        }
        List<Vec3> points = AutoSandV2.routePoints();
        if (points.size() < 2) {
            return;
        }
        float partial = delta.getGameTimeDeltaPartialTick(true);
        for (int i = 0; i + 1 < points.size(); i++) {
            Vec3 a = points.get(i);
            Vec3 b = points.get(i + 1);
            // Short pieces, so a segment going behind the camera is only cut there.
            int pieces = (int) Math.max(1, Math.min(40, a.distanceTo(b) / 1.5));
            double[] previous = WorldOverlay.project(g, a, partial);
            for (int p = 1; p <= pieces; p++) {
                double[] next = WorldOverlay.project(g, a.lerp(b, p / (double) pieces), partial);
                if (previous != null && next != null) {
                    line(g, previous, next, 0xE0A8E6FF);
                }
                previous = next;
            }
            double[] node = WorldOverlay.project(g, a, partial);
            if (node != null && i > 0) {
                diamond(g, node, 2, 0xFFD6F4FF);
            }
        }
        double[] end = WorldOverlay.project(g, points.get(points.size() - 1), partial);
        if (end != null) {
            diamond(g, end, 6, 0xFF1E7A4C);
            diamond(g, end, 4, 0xFF43F08A);
        }
    }

    private static boolean sane(GuiGraphics g, double[] p) {
        return Math.abs(p[0]) < g.guiWidth() * 3 && Math.abs(p[1]) < g.guiHeight() * 3;
    }

    private static void line(GuiGraphics g, double[] a, double[] b, int color) {
        if (!sane(g, a) || !sane(g, b)) {
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) a[0], (float) a[1]);
        pose.rotate((float) Math.atan2(b[1] - a[1], b[0] - a[0]));
        g.fill(0, 0, (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1])), 1, color);
        pose.popMatrix();
    }

    private static void diamond(GuiGraphics g, double[] at, int radius, int color) {
        if (!sane(g, at)) {
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) at[0], (float) at[1]);
        pose.rotate((float) (Math.PI / 4.0));
        g.fill(-radius, -radius, radius, radius, color);
        pose.popMatrix();
    }
}