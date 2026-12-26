package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.ClientThemeModule;

public final class ThemeManager {

    private static final int DEFAULT_ACCENT = 0xFF43D6A0;

    private ThemeManager() {
    }

    private static ClientThemeModule settings() {
        Module module = ModuleManager.getInstance()
                .getModule("Client Theme");

        if (module instanceof ClientThemeModule theme) {
            return theme;
        }

        return null;
    }

    // ------------------------------------------------------------
    // Accent
    // ------------------------------------------------------------

    public static int accent() {
        ClientThemeModule theme = settings();

        return theme == null
                ? DEFAULT_ACCENT
                : theme.accent.getColor();
    }

    // ------------------------------------------------------------
    // Scaling
    // ------------------------------------------------------------

    public static float guiScale() {
        ClientThemeModule theme = settings();

        return theme == null
                ? 1.0f
                : theme.guiScale.getValue().floatValue();
    }

    // ------------------------------------------------------------
    // Transparency
    // ------------------------------------------------------------

    public static float panelOpacity() {
        ClientThemeModule theme = settings();

        return theme == null
                ? 0.88f
                : theme.panelOpacity.getValue().floatValue();
    }

    public static float guiOpacity() {
        return panelOpacity();
    }

    public static float backgroundDimming() {
        ClientThemeModule theme = settings();
        return theme == null
                ? 0.60f
                : Math.max(0.0f, Math.min(0.90f,
                        theme.backgroundDimming.getValue().floatValue()));
    }

    public static float hudOpacity() {
        ClientThemeModule theme = settings();

        return theme == null
                ? 0.88f
                : theme.hudOpacity.getValue().floatValue();
    }

    // ------------------------------------------------------------
    // Rounded corners
    // ------------------------------------------------------------

    public static int cornerRadius() {
        ClientThemeModule theme = settings();

        return theme == null
                ? 15
                : theme.cornerRadius.getValue().intValue();
    }

    // ------------------------------------------------------------
    // Alpha helpers
    // ------------------------------------------------------------

    public static int applyOpacity(
            int color,
            float opacity
    ) {
        float value = Math.max(
                0.0f,
                Math.min(1.0f, opacity)
        );

        int alpha = (color >>> 24) & 255;
        int newAlpha = Math.round(alpha * value);

        return (newAlpha << 24) | (color & 0x00FFFFFF);
    }

    public static int withAlpha(
            int color,
            int alpha
    ) {
        return ((alpha & 255) << 24)
                | (color & 0x00FFFFFF);
    }

    // ------------------------------------------------------------
    // ClickGUI palette
    // ------------------------------------------------------------

    public static int clickGuiPanelColor() {
        ClientThemeModule theme = settings();

        int color = theme == null
                ? 0xFF172032
                : theme.guiBackground.getColor();

        return applyOpacity(
                color,
                guiOpacity()
        );
    }

    public static int clickGuiHeaderColor() {
        ClientThemeModule theme = settings();

        int color = theme == null
                ? 0xFF1B293E
                : theme.guiHeader.getColor();

        return applyOpacity(
                color,
                guiOpacity()
        );
    }

    public static int clickGuiBorderColor() {
        ClientThemeModule theme = settings();

        int color = theme == null
                ? 0xFF394B64
                : theme.guiBorder.getColor();

        return applyOpacity(
                color,
                guiOpacity()
        );
    }

    public static int clickGuiSettingsColor() {
        return applyOpacity(
                clickGuiPanelColor(),
                0.78f
        );
    }

    // Compatibility with existing ClickGUI calls.
    public static int borderColor() {
        return clickGuiBorderColor();
    }

    // ------------------------------------------------------------
    // HUD palette
    // ------------------------------------------------------------

    public static int hudPanelColor() {
        ClientThemeModule theme = settings();

        int color = theme == null
                ? 0xFF101725
                : theme.hudBackground.getColor();

        return applyOpacity(
                color,
                hudOpacity()
        );
    }

    public static int hudBorderColor() {
        ClientThemeModule theme = settings();

        int color = theme == null
                ? 0xFF394B64
                : theme.hudBorder.getColor();

        return applyOpacity(
                color,
                hudOpacity()
        );
    }

    // ------------------------------------------------------------
    // Separators
    // ------------------------------------------------------------

    public static int separatorColor() {
        return withAlpha(
                accent(),
                0x45
        );
    }

    // ------------------------------------------------------------
    // Color mixing
    // ------------------------------------------------------------

    public static int mix(
            int from,
            int to,
            float amount
    ) {
        float t = Math.max(
                0.0f,
                Math.min(1.0f, amount)
        );

        int a = Math.round(
                ((from >>> 24) & 255) * (1.0f - t)
                        + ((to >>> 24) & 255) * t
        );

        int r = Math.round(
                ((from >>> 16) & 255) * (1.0f - t)
                        + ((to >>> 16) & 255) * t
        );

        int g = Math.round(
                ((from >>> 8) & 255) * (1.0f - t)
                        + ((to >>> 8) & 255) * t
        );

        int b = Math.round(
                (from & 255) * (1.0f - t)
                        + (to & 255) * t
        );

        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
