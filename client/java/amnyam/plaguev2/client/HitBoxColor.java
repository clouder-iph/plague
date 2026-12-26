package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.DeltaTracker;
import amnyam.plaguev2.module.impl.HitBoxColorModule;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Colored, filled 3D hitboxes for entities that are in line of sight. */
public final class HitBoxColor {

    private static final int[][] EDGES = {{0, 1}, {1, 3}, {3, 2}, {2, 0}, {4, 5}, {5, 7},
            {7, 6}, {6, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

    private static List<Entity> chosen = List.of();
    private static long chosenAt;
    private static Object chosenLevel;

    private HitBoxColor() {
    }

    static void register() {
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("plaguev2", "hitbox"), HitBoxColor::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        Module found = ModuleManager.getInstance().getModule("HitBoxColor");
        if (!(found instanceof HitBoxColorModule module) || !module.isEnabled()
                || client.player == null || client.level == null) {
            return;
        }
        float partial = delta.getGameTimeDeltaPartialTick(true);
        int color = module.color.getColor() | 0xFF000000;
        int fill = ((int) (module.fill.getValue() * 2.55) << 24) | (color & 0xFFFFFF);

        for (Entity entity : nearest(client, module)) {
            Vec3 offset = entity.getPosition(partial).subtract(entity.position());
            AABB box = entity.getBoundingBox().move(offset);
            double[][] points = new double[8][];
            boolean visible = true;
            for (int i = 0; i < 8 && visible; i++) {
                points[i] = WorldOverlay.project(g, new Vec3(
                        (i & 1) == 0 ? box.minX : box.maxX,
                        (i & 4) == 0 ? box.minY : box.maxY,
                        (i & 2) == 0 ? box.minZ : box.maxZ), partial);
                visible = points[i] != null && Math.abs(points[i][0]) < g.guiWidth() * 2
                        && Math.abs(points[i][1]) < g.guiHeight() * 2;
            }
            if (!visible) {
                continue;
            }
            if (module.fill.getValue() > 0) {
                fill(g, points, fill);
            }
            for (int[] edge : EDGES) {
                line(g, points[edge[0]], points[edge[1]], color);
            }
        }
    }

    /** At most 12 visible targets, chosen 10 times a second (not every frame). */
    private static List<Entity> nearest(Minecraft client, HitBoxColorModule module) {
        long now = System.currentTimeMillis();
        if (now - chosenAt < 100 && chosenLevel == client.level) {
            return chosen;
        }
        chosenAt = now;
        chosenLevel = client.level;
        Vec3 look = client.player.getViewVector(1.0f);
        List<Entity> found = new ArrayList<>();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity != client.player && entity instanceof LivingEntity living
                    && !living.isInvisible()
                    && (entity instanceof Player ? module.players : module.mobs).isEnabled()
                    && client.player.distanceToSqr(entity) < 32 * 32
                    && entity.position().subtract(client.player.position()).dot(look) > 0) {
                found.add(entity);
            }
        }
        found.sort(Comparator.comparingDouble(client.player::distanceToSqr));
        List<Entity> result = new ArrayList<>();
        for (Entity entity : found) {
            if (result.size() >= 12) {
                break;
            }
            if (client.player.hasLineOfSight(entity)) {
                result.add(entity);
            }
        }
        chosen = result;
        return result;
    }

    /** Scanline fill of the box silhouette. */
    private static void fill(GuiGraphics g, double[][] points, int color) {
        double top = Double.MAX_VALUE, bottom = -Double.MAX_VALUE;
        for (double[] p : points) {
            top = Math.min(top, p[1]);
            bottom = Math.max(bottom, p[1]);
        }
        int start = Math.max(0, (int) top);
        int end = Math.min(g.guiHeight(), (int) Math.ceil(bottom));
        // Never more than about 32 rectangles per box.
        int stripe = Math.max(2, (end - start) / 32);
        for (int y = start; y < end; y += stripe) {
            int next = Math.min(end, y + stripe);
            double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
            double row = (y + next) / 2.0;
            for (int[] edge : EDGES) {
                double[] a = points[edge[0]], b = points[edge[1]];
                if ((a[1] - row) * (b[1] - row) <= 0 && a[1] != b[1]) {
                    double x = a[0] + (b[0] - a[0]) * (row - a[1]) / (b[1] - a[1]);
                    min = Math.min(min, x);
                    max = Math.max(max, x);
                }
            }
            if (max > min) {
                g.fill((int) Math.max(0, min), y, (int) Math.min(g.guiWidth(), max), next, color);
            }
        }
    }

    /** One rotated rectangle per edge instead of a fill per pixel. */
    private static void line(GuiGraphics g, double[] a, double[] b, int color) {
        double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) a[0], (float) a[1]);
        pose.rotate((float) Math.atan2(b[1] - a[1], b[0] - a[0]));
        g.fill(0, 0, (int) Math.ceil(length), 1, color);
        pose.popMatrix();
    }
}