package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.DeltaTracker;
import amnyam.plaguev2.module.impl.PotionsModule;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.RenderPipelines;
import org.joml.Matrix3x2fStack;
import java.util.ArrayList;
import java.util.List;

public final class PotionsHud {

    private static final String[] ROMAN = {"", " II", " III", " IV", " V"};

    private PotionsHud() {
    }

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "potions"), PotionsHud::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        Module found = ModuleManager.getInstance().getModule("Potions");
        if (!(found instanceof PotionsModule module) || !module.isEnabled()
                || client.player == null || client.options.hideGui) {
            return;
        }
        List<MobEffectInstance> effects = new ArrayList<>(client.player.getActiveEffects());
        if (effects.isEmpty() && !(client.screen instanceof ChatScreen)) {
            return;
        }
        int width = 160;
        int height = 24 + effects.size() * 21;
        float scale = module.scale.getValue().floatValue();
        int[] at = HudDrag.place("potions", g, width, height, module.x, module.y, module.scale,
                8, g.guiHeight() / 4);
        int x = at[0], y = at[1];
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);
            HudDrag.card(g, x, y, 82, 20, 1.0f);
            RenderUtils.rounded(g, x + 9, y + 7, 7, 7, 3, ThemeManager.accent());
            HudDrag.text(g, "Effects", x + 24, y + 10, 10.5f, 0xFFF0F3FA, true);

            int row = y + 24;
            for (MobEffectInstance effect : effects) {
                int seconds = effect.getDuration() / 20;
                String time = effect.isInfiniteDuration() ? "∞"
                        : String.format("%02d:%02d", seconds / 60, seconds % 60);
                String name = effect.getEffect().value().getDisplayName().getString().replaceAll("§.", "")
                        + ROMAN[Math.max(0, Math.min(4, effect.getAmplifier()))];
                name = HudDrag.fit(name, 90, 9.5f);

                HudDrag.card(g, x, row, 56, 18, 1.0f);
                g.blitSprite(RenderPipelines.GUI_TEXTURED,
                        Gui.getMobEffectSprite(effect.getEffect()), x + 3, row + 2, 14, 14);
                HudDrag.text(g, time, x + 21, row + 9, 9.5f, 0xFFF0F3FA, false);
                HudDrag.card(g, x + 59, row, SystemFontRenderer.width(name, 9.5f, false) + 14, 18, 1.0f);
                HudDrag.text(g, name, x + 66, row + 9, 9.5f, 0xFFF0F3FA, false);
                row += 21;
            }
        } finally {
            pose.popMatrix();
        }
    }
}