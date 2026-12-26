package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.DeltaTracker;
import amnyam.plaguev2.module.impl.TargetHudModule;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class TargetHud {

    private static final Identifier[] RINGS = new Identifier[61];
    private static final int RING_PIXELS = 96;
    private static LivingEntity target;
    private static float shown;
    private static long lastSeen;

    private TargetHud() {
    }

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "target_hud"), TargetHud::render);
    }

    private static int healthColor(float ratio) {
        return ratio > 0.5f
                ? ThemeManager.mix(0xFFF2C94C, ThemeManager.accent(), (ratio - 0.5f) * 2.0f)
                : ThemeManager.mix(0xFFEF4B4B, 0xFFF2C94C, ratio * 2.0f);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        Module found = ModuleManager.getInstance().getModule("TargetHUD");
        if (!(found instanceof TargetHudModule module) || !module.isEnabled()
                || client.player == null || client.options.hideGui) {
            return;
        }
        LivingEntity seen = client.crosshairPickEntity instanceof LivingEntity living ? living : null;
        if (seen == null && client.screen instanceof ChatScreen) {
            seen = client.player;
        }
        long now = System.currentTimeMillis();
        if (seen != null) {
            if (seen != target) {
                shown = seen.getHealth();
            }
            target = seen;
            lastSeen = now;
        }
        if (target == null || now - lastSeen > 1200 || target.isRemoved()) {
            return;
        }

        boolean circle = "Кругляш".equals(module.style.getValue());
        List<ItemStack> gear = new ArrayList<>();
        if (module.armor.isEnabled()) {
            for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
                    EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
                ItemStack stack = target.getItemBySlot(slot);
                if (!stack.isEmpty()) {
                    gear.add(stack);
                }
            }
        }

        float max = Math.max(1.0f, target.getMaxHealth());
        float health = Math.max(0.0f, Math.min(max, target.getHealth()));
        shown += (health - shown) * 0.15f;
        float ratio = Math.max(0.0f, Math.min(1.0f, shown / max));
        int color = healthColor(ratio);
        String hp = String.format(Locale.ROOT, "%.0f", health);
        String name = HudDrag.fit(target.getName().getString(), 100, 11.0f);

        int width = 172;
        int height = circle ? 46 : (gear.isEmpty() ? 44 : 56);
        float scale = module.scale.getValue().floatValue();
        int[] at = HudDrag.place("target", g, width, height, module.x, module.y, module.scale,
                (g.guiWidth() - width) / 2, g.guiHeight() * 5 / 8);
        int x = at[0], y = at[1];

        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);
            HudDrag.card(g, x, y, width, height, 1.0f);

            int head = 32;
            int headY = y + (height - head) / 2;
            if (target instanceof AbstractClientPlayer player) {
                PlayerFaceRenderer.draw(g, player.getSkin(), x + 7, headY, head);
            } else {
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, x + 7, headY,
                        x + 7 + head, headY + head, 12, 0.0625f,
                        x + 23.0f, headY + 16.0f, target);
            }

            int left = x + 46;
            HudDrag.text(g, name, left, y + 12, 11.0f, 0xFFF0F3FA, true);
            int gearY = circle ? y + 25 : y + 21;
            int gearX = left;
            for (ItemStack stack : gear) {
                if (gearX > x + width - (circle ? 56 : 18)) {
                    break;
                }
                pose.pushMatrix();
                pose.translate((float) gearX, (float) gearY);
                pose.scale(0.8f, 0.8f);
                g.renderItem(stack, 0, 0);
                pose.popMatrix();
                gearX += 15;
            }

            if (circle) {
                int size = 32;
                int ringX = x + width - size - 7;
                int ringY = y + (height - size) / 2;
                ring(g, ringX, ringY, size, 60, 0x30FFFFFF);
                ring(g, ringX, ringY, size, Math.round(ratio * 60.0f), color);
                HudDrag.text(g, hp, ringX + (size - SystemFontRenderer.width(hp, 11.0f, true)) / 2,
                        ringY + size / 2, 11.0f, 0xFFF0F3FA, true);
            } else {
                int barY = y + height - 13;
                int textWidth = SystemFontRenderer.width(hp, 10.0f, true);
                int barWidth = width - 46 - textWidth - 26;
                RenderUtils.rounded(g, left, barY, barWidth, 4, 2, 0x30FFFFFF);
                if (ratio > 0.0f) {
                    RenderUtils.rounded(g, left, barY, Math.max(2, Math.round(barWidth * ratio)),
                            4, 2, color);
                }
                RenderUtils.heart(g, x + width - textWidth - 21, barY - 3, 10, color);
                HudDrag.text(g, hp, x + width - textWidth - 8, barY + 2, 10.0f, color, true);
            }
        } finally {
            pose.popMatrix();
        }
    }

    /** Anti-aliased ring filled clockwise; step 0..60. */
    static void ring(GuiGraphics g, int x, int y, int size, int step, int color) {
        if (step <= 0) {
            return;
        }
        int index = Math.min(60, step);
        if (RINGS[index] == null) {
            BufferedImage image = new BufferedImage(RING_PIXELS, RING_PIXELS,
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D draw = image.createGraphics();
            draw.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            draw.setColor(Color.WHITE);
            draw.setStroke(new BasicStroke(10.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            draw.draw(new Arc2D.Float(7, 7, RING_PIXELS - 14, RING_PIXELS - 14,
                    90, -index * 6.0f, Arc2D.OPEN));
            draw.dispose();
            NativeImage pixels = new NativeImage(NativeImage.Format.RGBA, RING_PIXELS,
                    RING_PIXELS, false);
            for (int py = 0; py < RING_PIXELS; py++) {
                for (int px = 0; px < RING_PIXELS; px++) {
                    pixels.setPixel(px, py, image.getRGB(px, py));
                }
            }
            Identifier id = Identifier.fromNamespaceAndPath("plaguev2", "ring/" + index);
            Minecraft.getInstance().getTextureManager().register(id,
                    new DynamicTexture(() -> "Plague Ring " + index, pixels));
            RINGS[index] = id;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        pose.scale(size / (float) RING_PIXELS, size / (float) RING_PIXELS);
        g.blit(RenderPipelines.GUI_TEXTURED, RINGS[index], 0, 0, 0.0f, 0.0f,
                RING_PIXELS, RING_PIXELS, RING_PIXELS, RING_PIXELS, RING_PIXELS, RING_PIXELS, color);
        pose.popMatrix();
    }
}