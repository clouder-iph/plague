package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import amnyam.plaguev2.setting.SliderSetting;
import net.minecraft.client.gui.screens.ChatScreen;
import org.lwjgl.glfw.GLFW;
import java.util.HashMap;
import java.util.Map;

/** Shared card drawing, chat dragging and Ctrl+wheel resizing for HUD elements. */
public final class HudDrag {

    public static Double size(String neuro) {
        return null;
    }

    public static void end() {
        
    }

    private record Box(double left, double top, double right, double bottom,
                       SliderSetting scale, long time) {
    }

    private static final Map<String, Box> BOXES = new HashMap<>();
    private static String dragging;
    private static double offsetX, offsetY;

    private HudDrag() {
    }

    static double mouseX(Minecraft client) {
        return client.mouseHandler.xpos() * client.getWindow().getGuiScaledWidth()
                / Math.max(1, client.getWindow().getScreenWidth());
    }

    static double mouseY(Minecraft client) {
        return client.mouseHandler.ypos() * client.getWindow().getGuiScaledHeight()
                / Math.max(1, client.getWindow().getScreenHeight());
    }

    static boolean leftDown(Minecraft client) {
        return client.screen instanceof ChatScreen && GLFW.glfwGetMouseButton(
                client.getWindow().handle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
    }

    /** Returns {x, y} in unscaled-element units and handles dragging. */
    static int[] place(String id, GuiGraphics graphics, int width, int height,
                       SliderSetting sx, SliderSetting sy, SliderSetting sscale,
                       int defaultX, int defaultY) {
        Minecraft client = Minecraft.getInstance();
        float scale = sscale.getValue().floatValue();
        int maxX = Math.max(0, (int) (graphics.guiWidth() / scale) - width);
        int maxY = Math.max(0, (int) (graphics.guiHeight() / scale) - height);
        int x = sx.getValue() > 0 ? sx.getValue().intValue() : (int) (defaultX / scale);
        int y = sy.getValue() > 0 ? sy.getValue().intValue() : (int) (defaultY / scale);
        x = Math.max(0, Math.min(x, maxX));
        y = Math.max(0, Math.min(y, maxY));

        if (leftDown(client)) {
            double mx = mouseX(client) / scale;
            double my = mouseY(client) / scale;
            if (dragging == null && mx >= x && mx <= x + width && my >= y && my <= y + height) {
                dragging = id;
                offsetX = mx - x;
                offsetY = my - y;
            }
            if (id.equals(dragging)) {
                x = (int) Math.max(1, Math.min(mx - offsetX, maxX));
                y = (int) Math.max(1, Math.min(my - offsetY, maxY));
                sx.setValue((double) x);
                sy.setValue((double) y);
            }
        } else if (id.equals(dragging)) {
            dragging = null;
        }
        BOXES.put(id, new Box(x * scale, y * scale, (x + width) * scale,
                (y + height) * scale, sscale, System.currentTimeMillis()));
        return new int[] {x, y};
    }

    static boolean resize(double x, double y, double step) {
        if (ViewModel.resize(x, y, step)) {
            return true;
        }
        for (Box box : BOXES.values()) {
            if (System.currentTimeMillis() - box.time() < 250 && x >= box.left()
                    && x <= box.right() && y >= box.top() && y <= box.bottom()) {
                box.scale().setValue(box.scale().getValue() + step);
                return true;
            }
        }
        return false;
    }

    /** Card in the colors of Client Theme (HUD background / border / accent). */
    static void card(GuiGraphics graphics, int x, int y, int width, int height, float alpha) {
        RenderUtils.rounded(graphics, x, y, width, height, 12, ThemeManager.applyOpacity(
                ThemeManager.mix(ThemeManager.hudBorderColor(), ThemeManager.accent(), 0.35f), alpha));
        RenderUtils.rounded(graphics, x + 1, y + 1, width - 2, height - 2, 11,
                ThemeManager.applyOpacity(ThemeManager.hudPanelColor(), alpha));
    }

    static void text(GuiGraphics graphics, String value, int x, int centerY, float size,
                     int color, boolean bold) {
        SystemFontRenderer.draw(graphics, value, x,
                centerY - Math.round(size * 0.35f) - 1, size, color, bold);
    }

    static String fit(String value, int maxWidth, float size) {
        String result = value;
        while (result.length() > 1
                && SystemFontRenderer.width(result, size, false) > maxWidth) {
            result = result.substring(0, result.length() - 2) + "…";
        }
        return result;
    }
}