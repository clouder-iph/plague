package amnyam.plaguev2.client;

import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.ClientThemeModule;

import net.minecraft.client.gui.GuiGraphics;

/** Shared look of the new HUD and menus: dark rounded pills, blue accent. */
public final class NeoStyle {

    public static final int TEXT = 0xFFF4F5F8;
    public static final int MUTED = 0xFF8B8D96;
    public static final int CHIP = 0xFF2B2C33;

    private NeoStyle() {
    }

    public static int accent() {
        return 0xFF000000 | ThemeManager.accent();
    }

    /** True while the ClickGUI draws: it uses the "GUI ..." colors of Client Theme. */
    public static boolean menu;

    private static ClientThemeModule theme() {
        return ModuleManager.getInstance().getModule("Client Theme")
                instanceof ClientThemeModule theme ? theme : null;
    }

    /** The layout color while the setting is untouched, else the chosen one. */
    private static int pick(int chosen, int untouched, int layout) {
        return chosen == untouched ? layout : chosen;
    }

    private static int alpha(int color, double opacity) {
        return ((int) (Math.max(0.0, Math.min(1.0, opacity)) * 255) << 24) | (color & 0xFFFFFF);
    }

    public static void card(GuiGraphics g, int x, int y, int width, int height) {
        ClientThemeModule t = theme();
        int back = 0x17181D, border = 0;
        double opacity = 0.94;
        int radius = 8;
        if (t != null) {
            back = menu ? pick(t.guiBackground.getColor(), 0xFF0E1220, 0xFF17181D)
                    : pick(t.hudBackground.getColor(), 0xFF101725, 0xFF17181D);
            int chosen = menu ? t.guiBorder.getColor() : t.hudBorder.getColor();
            border = chosen == (menu ? 0xFF1E2538 : 0xFF394B64) ? 0 : chosen;
            opacity = menu ? t.panelOpacity.getValue() : t.hudOpacity.getValue();
            radius = Math.max(2, (int) Math.round(t.cornerRadius.getValue() / 2.0));
        }
        RenderUtils.rounded(g, x, y + 2, width, height, radius + 1, 0x28000000);
        if (border != 0) {
            RenderUtils.rounded(g, x - 1, y - 1, width + 2, height + 2, radius + 1,
                    alpha(border, opacity));
        }
        RenderUtils.rounded(g, x, y, width, height, radius, alpha(back, opacity));
    }

    public static void chip(GuiGraphics g, int x, int y, int width, int height) {
        ClientThemeModule t = theme();
        int color = t == null ? CHIP : pick(t.guiHeader.getColor(), 0xFF151B2D, CHIP);
        RenderUtils.rounded(g, x, y, width, height, 5, color);
    }

    public static int width(String text, float size, boolean bold) {
        return SystemFontRenderer.width(text, size, bold);
    }

    public static void text(GuiGraphics g, String text, int x, int centerY, float size,
                            int color, boolean bold) {
        SystemFontRenderer.draw(g, text, x, centerY - Math.round(size * 0.35f) - 1, size,
                color, bold);
    }

    public static void icon(GuiGraphics g, VectorIcons.Kind kind, int x, int centerY, int size,
                            int color) {
        VectorIcons.draw(g, kind, x, centerY - size / 2, size, color);
    }

    public static String fit(String text, int width, float size) {
        String result = text;
        while (result.length() > 1 && width(result, size, false) > width) {
            result = result.substring(0, result.length() - 2) + "…";
        }
        return result;
    }
}