package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.DeltaTracker;
import amnyam.plaguev2.module.impl.ViewModelModule;
import amnyam.plaguev2.setting.SliderSetting;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.InteractionHand;
import com.mojang.blaze3d.vertex.PoseStack;

/** Hand position; in the chat drag the two handles, Ctrl+wheel changes distance. */
public final class ViewModel {

    private static int dragging;
    private static double lastX, lastY;
    private static int width, height;
    private static long applied;

    private ViewModel() {
    }

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "viewmodel"), ViewModel::handles);
    }

    private static ViewModelModule module() {
        Module found = ModuleManager.getInstance().getModule("ViewModel");
        return found instanceof ViewModelModule module && module.isEnabled() ? module : null;
    }

    /** Called from the mixin before a hand is rendered. */
    public static void apply(PoseStack pose, InteractionHand hand) {
        applied = System.currentTimeMillis();
        ViewModelModule m = module();
        if (m == null) {
            return;
        }
        boolean main = hand == InteractionHand.MAIN_HAND;
        pose.translate((main ? m.mainX : m.offX).getValue(), (main ? m.mainY : m.offY).getValue(),
                (main ? m.mainZ : m.offZ).getValue());
    }

    private static int handleAt(double x, double y) {
        if (y < height - 70 || y > height - 50) {
            return 0;
        }
        if (x >= width - 100 && x <= width - 10) {
            return 1;
        }
        return x >= 10 && x <= 100 ? 2 : 0;
    }

    private static void handles(GuiGraphics g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        ViewModelModule m = module();
        width = g.guiWidth();
        height = g.guiHeight();
        if (m == null || !(client.screen instanceof ChatScreen)) {
            dragging = 0;
            return;
        }
        double x = HudDrag.mouseX(client), y = HudDrag.mouseY(client);
        if (!HudDrag.leftDown(client)) {
            dragging = 0;
        } else {
            if (dragging == 0) {
                dragging = handleAt(x, y);
            } else {
                move(dragging == 1 ? m.mainX : m.offX, (x - lastX) / 150.0);
                move(dragging == 1 ? m.mainY : m.offY, -(y - lastY) / 150.0);
            }
            lastX = x;
            lastY = y;
        }
        if (client.options.getCameraType().isFirstPerson()
                && System.currentTimeMillis() - applied > 1000) {
            HudDrag.card(g, width / 2 - 120, height - 92, 240, 18, 1.0f);
            HudDrag.text(g, "Миксин рук не загружен: проверь mixins.json",
                    width / 2 - 110, height - 83, 9.0f, 0xFFEF4B4B, false);
        }
        HudDrag.card(g, width - 100, height - 70, 90, 20, 1.0f);
        HudDrag.text(g, "Правая рука", width - 88, height - 60, 9.5f, 0xFFF0F3FA, false);
        HudDrag.card(g, 10, height - 70, 90, 20, 1.0f);
        HudDrag.text(g, "Левая рука", 26, height - 60, 9.5f, 0xFFF0F3FA, false);
    }

    private static void move(SliderSetting setting, double amount) {
        if (amount == 0.0) {
            return;
        }
        // The slider snaps to 0.01, so always move at least one step.
        double step = Math.signum(amount) * Math.max(0.01, Math.abs(amount));
        setting.setValue(setting.getValue() + step);
    }

    static boolean resize(double x, double y, double step) {
        ViewModelModule m = module();
        int handle = m == null ? 0 : handleAt(x, y);
        if (handle == 0) {
            return false;
        }
        SliderSetting z = handle == 1 ? m.mainZ : m.offZ;
        // Scrolling down moves the hand away.
        z.setValue(z.getValue() + step);
        return true;
    }
}