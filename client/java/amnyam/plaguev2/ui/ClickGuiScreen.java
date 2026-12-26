package amnyam.plaguev2.ui;

import amnyam.plaguev2.client.RenderUtils;
import amnyam.plaguev2.client.SystemFontRenderer;
import amnyam.plaguev2.client.ThemeManager;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;

import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ColorSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.Setting;
import amnyam.plaguev2.setting.SliderSetting;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ClickGuiScreen extends Screen {

    private static final float BASE_WIDTH_RATIO = 0.92f;
    private static final float BASE_HEIGHT_RATIO = 0.88f;

    private static final int BASE_MAX_WIDTH = 1320;
    private static final int BASE_MAX_HEIGHT = 760;

    private static final int COLUMN_GAP = 10;
    private static final int HEADER_HEIGHT = 39;

    private static final int MODULE_HEIGHT = 26;
    private static final int MODULE_GAP = 3;
    private static final int SETTING_GAP = 3;

    private static final int DIM = 0x72050912;

    private static final int TEXT = 0xFFF0F3FA;
    private static final int TEXT_SOFT = 0xFFC0C9D8;
    private static final int TEXT_MUTED = 0xFF8491A8;

    private static final int TRACK = 0xFF45536B;

    private static final int[] COLOR_PRESETS = {
            0xFF43D6A0,
            0xFF60A5FA,
            0xFF9B87F5,
            0xFFFF7A90,
            0xFFFFB454,
            0xFFF4D35E,
            0xFF55D6D0,
            0xFFE6EAF2,
            0xFFEF5350,
            0xFF8BC34A
    };

    private static final int[] RGB_SHIFTS = {
            16,
            8,
            0
    };

    private static final String[] RGB_NAMES = {
            "R",
            "G",
            "B"
    };

    private final ModuleManager moduleManager =
            ModuleManager.getInstance();

    private final Set<Module> expandedModules =
            new HashSet<>();

    private final Set<ModeSetting> openedModes =
            new HashSet<>();

    private final Set<ColorSetting> openedColors =
            new HashSet<>();

    private final EnumMap<Category, Double> scroll =
            new EnumMap<>(Category.class);

    private final Map<Module, Float> activeAnimations =
            new HashMap<>();

    private final Map<Module, Float> hoverAnimations =
            new HashMap<>();

    private Module waitingForBind;

    private SliderSetting draggingSlider;

    private int draggingSliderX;
    private int draggingSliderWidth;

    private ColorSetting draggingColorSetting;

    private int draggingColorChannelShift;
    private int draggingColorX;
    private int draggingColorWidth;

    private long lastFrameNanos = System.nanoTime();

    public ClickGuiScreen() {
        super(Component.literal("Plague"));

        for (Category category : Category.values()) {
            scroll.put(category, 0.0);
        }
    }

    // ------------------------------------------------------------
    // Layout and scaling
    // ------------------------------------------------------------

    private int guiWidth() {
        return Math.max(
                1,
                Math.min(
                        BASE_MAX_WIDTH,
                        Math.round(width * BASE_WIDTH_RATIO)
                )
        );
    }

    private int guiHeight() {
        return Math.max(
                1,
                Math.min(
                        BASE_MAX_HEIGHT,
                        Math.round(height * BASE_HEIGHT_RATIO)
                )
        );
    }

    private float visualScale() {
        float requested = clamp(
                ThemeManager.guiScale(),
                0.55f,
                1.35f
        );

        float availableX = Math.max(1.0f, width - 24.0f);
        float availableY = Math.max(1.0f, height - 24.0f);

        float fitX = availableX / Math.max(1.0f, guiWidth());
        float fitY = availableY / Math.max(1.0f, guiHeight());

        float maximum = Math.max(
                0.25f,
                Math.min(fitX, fitY)
        );

        return Math.max(
                0.25f,
                Math.min(requested, maximum)
        );
    }

    private double toGuiX(double screenX) {
        float scale = visualScale();

        return width / 2.0
                + (screenX - width / 2.0) / scale;
    }

    private double toGuiY(double screenY) {
        float scale = visualScale();

        return height / 2.0
                + (screenY - height / 2.0) / scale;
    }

    private int panelX() {
        return (width - guiWidth()) / 2;
    }

    private int panelY() {
        return (height - guiHeight()) / 2;
    }

    private int columnWidth() {
        return Math.max(
                1,
                (guiWidth() - COLUMN_GAP * 4) / 5
        );
    }

    private int columnX(Category category) {
        return panelX()
                + category.ordinal() * (columnWidth() + COLUMN_GAP);
    }

    private int contentTop() {
        return panelY() + HEADER_HEIGHT + 8;
    }

    private int contentBottom() {
        return panelY() + guiHeight() - 10;
    }

    private int viewportHeight() {
        return Math.max(
                1,
                contentBottom() - contentTop()
        );
    }

    private boolean inside(
            double mouseX,
            double mouseY,
            double x,
            double y,
            double w,
            double h
    ) {
        return mouseX >= x
                && mouseX <= x + w
                && mouseY >= y
                && mouseY <= y + h;
    }

    // ------------------------------------------------------------
    // Theme helpers
    // ------------------------------------------------------------

    private int accent() {
        return ThemeManager.accent();
    }

    private int accentBackground() {
        return ThemeManager.withAlpha(accent(), 0x55);
    }

    private int hoverBackground() {
        return ThemeManager.withAlpha(accent(), 0x20);
    }

    private int panelColor() {
        return ThemeManager.clickGuiPanelColor();
    }

    private int headerColor() {
        return ThemeManager.clickGuiHeaderColor();
    }

    private int settingsColor() {
        return ThemeManager.clickGuiSettingsColor();
    }

    private int presetColor(int index) {
        return index == 0
                ? accent()
                : COLOR_PRESETS[index];
    }

    private static float clamp(
            float value,
            float min,
            float max
    ) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(
            double value,
            double min,
            double max
    ) {
        return Math.max(min, Math.min(max, value));
    }

    private int blend(
            int from,
            int to,
            float amount
    ) {
        float t = clamp(amount, 0.0f, 1.0f);

        int a = Math.round(
                ((from >>> 24) & 255) * (1.0f - t)
                        + ((to >>> 24) & 255) * t
        );

        int r = Math.round(
                ((from >>> 16) & 255) * (1.0f - t)
                        + ((to >>> 16) & 255) * t
        );

        int green = Math.round(
                ((from >>> 8) & 255) * (1.0f - t)
                        + ((to >>> 8) & 255) * t
        );

        int b = Math.round(
                (from & 255) * (1.0f - t)
                        + (to & 255) * t
        );

        return (a << 24) | (r << 16) | (green << 8) | b;
    }

    private void rounded(
            GuiGraphics graphics,
            int x,
            int y,
            int w,
            int h,
            int radius,
            int color
    ) {
        if (w <= 0 || h <= 0) {
            return;
        }

        int safeRadius = Math.max(
                0,
                Math.min(
                        Math.min(radius, ThemeManager.cornerRadius()),
                        Math.min(w, h) / 2
                )
        );

        RenderUtils.rounded(
                graphics,
                x,
                y,
                w,
                h,
                safeRadius,
                color
        );
    }

    private String fit(
            String text,
            int maxWidth
    ) {
        if (text == null || text.isBlank() || maxWidth <= 0) {
            return "";
        }

        String result = text;

        while (!result.isEmpty()
                && SystemFontRenderer.width(result + "…") > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }

        return result.equals(text)
                ? result
                : result + "…";
    }

    private String sliderText(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.000001) {
            return String.format(Locale.ROOT, "%.0f", value);
        }

        return String.format(Locale.ROOT, "%.2f", value)
                .replaceAll("0+$", "")
                .replaceAll("\\.$", "");
    }

    // ------------------------------------------------------------
    // Category icons
    // ------------------------------------------------------------

    private void drawCategoryIcon(
            GuiGraphics g,
            Category category,
            int x,
            int y
    ) {
        int color = accent();

        switch (category) {
            case COMBAT -> {
                g.fill(x + 1, y + 1, x + 3, y + 10, color);
                g.fill(x + 8, y + 1, x + 10, y + 10, color);
                g.fill(x, y + 3, x + 11, y + 5, color);
                g.fill(x + 3, y + 8, x + 9, y + 10, color);
            }

            case MOVEMENT -> {
                g.fill(x, y + 3, x + 8, y + 5, color);
                g.fill(x + 6, y, x + 11, y + 4, color);
                g.fill(x + 6, y + 6, x + 11, y + 10, color);
            }

            case PLAYER -> {
                rounded(g, x + 3, y, 5, 5, 2, color);
                rounded(g, x + 1, y + 6, 9, 6, 3, color);
            }

            case VISUALS -> {
                rounded(g, x, y + 2, 12, 8, 4, color);
                rounded(g, x + 4, y + 3, 4, 6, 2, panelColor());
                rounded(g, x + 5, y + 4, 2, 4, 1, color);
            }

            case MISC -> {
                rounded(g, x, y, 4, 4, 1, color);
                rounded(g, x + 7, y, 4, 4, 1, color);
                rounded(g, x, y + 7, 4, 4, 1, color);
                rounded(g, x + 7, y + 7, 4, 4, 1, color);
            }

            default -> rounded(g, x + 2, y + 2, 8, 8, 3, color);
        }
    }

    private void drawChevron(
            GuiGraphics g,
            int x,
            int y,
            boolean open,
            int color
    ) {
        if (open) {
            g.fill(x, y + 3, x + 1, y + 5, color);
            g.fill(x + 1, y + 2, x + 2, y + 4, color);
            g.fill(x + 2, y + 1, x + 3, y + 3, color);
            g.fill(x + 3, y + 2, x + 4, y + 4, color);
            g.fill(x + 4, y + 3, x + 5, y + 5, color);
        } else {
            g.fill(x, y + 1, x + 1, y + 3, color);
            g.fill(x + 1, y + 2, x + 2, y + 4, color);
            g.fill(x + 2, y + 3, x + 3, y + 5, color);
            g.fill(x + 3, y + 2, x + 4, y + 4, color);
            g.fill(x + 4, y + 1, x + 5, y + 3, color);
        }
    }

    private String keyName(int key) {
        if (key >= Module.MOUSE_BIND_BASE && key < Module.MOUSE_BIND_BASE + 8) {
            return key - Module.MOUSE_BIND_BASE == GLFW.GLFW_MOUSE_BUTTON_MIDDLE
                    ? "M3" : "M" + (key - Module.MOUSE_BIND_BASE + 1);
        }
        if (key == GLFW.GLFW_KEY_UNKNOWN || key == 0) {
            return "";
        }

        String name = GLFW.glfwGetKeyName(key, 0);

        if (name != null && !name.isBlank()) {
            return name.toUpperCase(Locale.ROOT);
        }

        return switch (key) {
            case GLFW.GLFW_KEY_SPACE -> "SPC";
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "LSH";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RSH";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCT";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCT";
            case GLFW.GLFW_KEY_LEFT_ALT -> "ALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "RAT";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            case GLFW.GLFW_KEY_ENTER -> "ENT";
            case GLFW.GLFW_KEY_ESCAPE -> "ESC";
            case GLFW.GLFW_KEY_BACKSPACE -> "BSP";
            case GLFW.GLFW_KEY_DELETE -> "DEL";
            default -> "KEY";
        };
    }

    private void drawSwitch(
            GuiGraphics g,
            int x,
            int y,
            boolean enabled
    ) {
        rounded(
                g,
                x,
                y,
                25,
                13,
                7,
                enabled ? accent() : TRACK
        );

        rounded(
                g,
                x + (enabled ? 14 : 2),
                y + 2,
                9,
                9,
                5,
                0xFFF5F7FB
        );
    }

    // ------------------------------------------------------------
    // Settings dimensions
    // ------------------------------------------------------------

    private int settingHeight(Setting<?> setting) {
        if (setting instanceof BooleanSetting) {
            return 23;
        }

        if (setting instanceof ModeSetting mode) {
            return 24 + (
                    openedModes.contains(mode)
                            ? 3 + mode.getModes().size() * 16
                            : 0
            );
        }

        if (setting instanceof SliderSetting) {
            return 37;
        }

        if (setting instanceof ColorSetting color) {
            return openedColors.contains(color) ? 111 : 24;
        }

        return 23;
    }

    private int settingsHeight(Module module) {
        if (module.getSettings().isEmpty()) {
            return 25;
        }

        int total = 7;

        for (Setting<?> setting : module.getSettings()) {
            total += settingHeight(setting) + SETTING_GAP;
        }

        return total + 2;
    }

    private int moduleBlockHeight(Module module) {
        int total = MODULE_HEIGHT;

        if (expandedModules.contains(module)) {
            total += 3 + settingsHeight(module);
        }

        return total + MODULE_GAP;
    }

    private int categoryContentHeight(Category category) {
        int total = 0;

        for (Module module : moduleManager.getModulesByCategory(category)) {
            total += moduleBlockHeight(module);
        }

        return Math.max(
                0,
                total - (total == 0 ? 0 : MODULE_GAP)
        );
    }

    private double maxScroll(Category category) {
        return Math.max(
                0,
                categoryContentHeight(category) - viewportHeight()
        );
    }

    private double getScroll(Category category) {
        double value = scroll.getOrDefault(category, 0.0);

        value = clamp(
                value,
                0.0,
                maxScroll(category)
        );

        scroll.put(category, value);

        return value;
    }

    // ------------------------------------------------------------
    // Slider rendering
    // ------------------------------------------------------------

    private void drawSlider(
            GuiGraphics g,
            SliderSetting slider,
            int x,
            int y,
            int w
    ) {
        String value = sliderText(slider.getValue());
        int valueWidth = SystemFontRenderer.width(value);
        SystemFontRenderer.draw(
                g,
                fit(slider.getName(), Math.max(0, w - valueWidth - 8)),
                x,
                y,
                TEXT_SOFT
        );

        SystemFontRenderer.draw(
                g,
                value,
                x + w - SystemFontRenderer.width(value),
                y,
                TEXT
        );

        int trackY = y + 23;

        double range = slider.getMaximum() - slider.getMinimum();

        double progress = range <= 0.0
                ? 0.0
                : (slider.getValue() - slider.getMinimum()) / range;

        progress = clamp(progress, 0.0, 1.0);

        int filled = (int) Math.round(w * progress);

        rounded(g, x, trackY, w, 4, 2, TRACK);

        if (filled > 0) {
            rounded(g, x, trackY, filled, 4, 2, accent());
        }

        int knobX = x + filled - 4;

        rounded(g, knobX, trackY - 3, 8, 10, 4, accent());
        rounded(g, knobX + 2, trackY - 1, 4, 6, 2, 0xFFEFFFF8);
    }

    private void setSliderFromMouse(
            SliderSetting slider,
            double mouseX,
            int x,
            int w
    ) {
        if (slider == null || w <= 0) {
            return;
        }

        double ratio = clamp(
                (mouseX - x) / w,
                0.0,
                1.0
        );

        slider.setValue(
                slider.getMinimum()
                        + ratio * (
                        slider.getMaximum() - slider.getMinimum()
                )
        );
    }

    // ------------------------------------------------------------
    // Color editor rendering
    // ------------------------------------------------------------

    private void drawColorSetting(
            GuiGraphics g,
            ColorSetting setting,
            int x,
            int y,
            int w
    ) {
        String hex = String.format(
                Locale.ROOT,
                "#%06X",
                setting.getColor() & 0xFFFFFF
        );

        int swatchX = x + w - 17;
        int hexWidth = SystemFontRenderer.width(hex);

        SystemFontRenderer.draw(
                g,
                fit(setting.getName(), Math.max(0, swatchX - x - hexWidth - 14)),
                x,
                y + 5,
                TEXT_SOFT
        );

        rounded(
                g,
                swatchX - 1,
                y + 1,
                17,
                17,
                5,
                0xFF78869D
        );

        rounded(
                g,
                swatchX + 1,
                y + 3,
                13,
                13,
                4,
                setting.getColor()
        );

        SystemFontRenderer.draw(
                g,
                hex,
                swatchX - 7 - hexWidth,
                y + 5,
                TEXT
        );

        if (!openedColors.contains(setting)) {
            return;
        }

        int trackX = x + 14;
        int trackW = Math.max(8, w - 48);

        for (int i = 0; i < 3; i++) {
            int rowY = y + 25 + i * 17;
            int shift = RGB_SHIFTS[i];

            int value = (setting.getColor() >>> shift) & 255;

            SystemFontRenderer.draw(
                    g,
                    RGB_NAMES[i],
                    x,
                    rowY + 1,
                    TEXT_MUTED
            );

            String valueText = String.valueOf(value);

            SystemFontRenderer.draw(
                    g,
                    valueText,
                    x + w - SystemFontRenderer.width(valueText),
                    rowY + 1,
                    TEXT
            );

            int trackY = rowY + 5;

            rounded(
                    g,
                    trackX,
                    trackY,
                    trackW,
                    4,
                    2,
                    TRACK
            );

            int filled = (int) Math.round(
                    trackW * value / 255.0
            );

            if (filled > 0) {
                rounded(
                        g,
                        trackX,
                        trackY,
                        filled,
                        4,
                        2,
                        channelColor(i)
                );
            }

            int knobX = Math.max(
                    trackX,
                    Math.min(
                            trackX + trackW - 5,
                            trackX + filled - 2
                    )
            );

            rounded(
                    g,
                    knobX,
                    trackY - 2,
                    5,
                    8,
                    3,
                    0xFFF0F3FA
            );
        }

        // Presets.
        int chipW = 17;

        int gap = Math.max(
                3,
                (w - chipW * 5) / 4
        );

        for (int i = 0; i < COLOR_PRESETS.length; i++) {
            int chipX = x + (i % 5) * (chipW + gap);
            int chipY = y + 80 + (i / 5) * 16;

            int color = presetColor(i);

            rounded(
                    g,
                    chipX,
                    chipY,
                    chipW,
                    13,
                    4,
                    0xFF78869D
            );

            rounded(
                    g,
                    chipX + 1,
                    chipY + 1,
                    chipW - 2,
                    11,
                    3,
                    color
            );

            if (setting.getColor() == color) {
                g.fill(
                        chipX + 6,
                        chipY + 5,
                        chipX + 11,
                        chipY + 9,
                        0xFFFFFFFF
                );
            }
        }
    }

    private int channelColor(int channel) {
        return switch (channel) {
            case 0 -> 0xFFEF5350;
            case 1 -> 0xFF43D6A0;
            default -> 0xFF60A5FA;
        };
    }

    private void setColorChannelFromMouse(
            ColorSetting setting,
            double mouseX,
            int trackX,
            int trackWidth,
            int shift
    ) {
        if (setting == null || trackWidth <= 0) {
            return;
        }

        double ratio = clamp(
                (mouseX - trackX) / trackWidth,
                0.0,
                1.0
        );

        int value = (int) Math.round(ratio * 255.0);

        int current = setting.getColor();
        int mask = 0xFF << shift;

        int updated = (current & ~mask)
                | ((value & 255) << shift);

        setting.setColor(updated);
    }

    // ------------------------------------------------------------
    // Settings drawing
    // ------------------------------------------------------------

    private void drawSettings(
            GuiGraphics g,
            Module module,
            int x,
            int y,
            int w
    ) {
        int h = settingsHeight(module);

        rounded(
                g,
                x,
                y,
                w,
                h,
                5,
                settingsColor()
        );

        if (module.getSettings().isEmpty()) {
            SystemFontRenderer.draw(
                    g,
                    "No settings",
                    x + 9,
                    y + 10,
                    TEXT_MUTED
            );
            return;
        }

        int settingY = y + 7;
        int settingX = x + 8;
        int settingW = w - 16;

        for (Setting<?> setting : module.getSettings()) {

            if (setting instanceof BooleanSetting bool) {
                int switchX = x + w - 33;
                SystemFontRenderer.draw(
                        g,
                        fit(setting.getName(), Math.max(0, switchX - settingX - 7)),
                        settingX,
                        settingY + 6,
                        TEXT_SOFT
                );

                drawSwitch(
                        g,
                        switchX,
                        settingY + 4,
                        bool.isEnabled()
                );

            } else if (setting instanceof ModeSetting mode) {
                String value = fit(
                        mode.getValue(),
                        Math.max(25, w / 3)
                );

                int chipW = Math.min(
                        w - 16,
                        Math.max(
                                42,
                                SystemFontRenderer.width(value) + 14
                        )
                );

                int chipX = x + w - 8 - chipW;

                SystemFontRenderer.draw(
                        g,
                        fit(setting.getName(), Math.max(0, chipX - settingX - 7)),
                        settingX,
                        settingY + 6,
                        TEXT_SOFT
                );

                rounded(
                        g,
                        chipX,
                        settingY + 2,
                        chipW,
                        18,
                        5,
                        0xFF303D54
                );

                SystemFontRenderer.drawCentered(
                        g,
                        value,
                        chipX + chipW / 2,
                        settingY + 4,
                        TEXT
                );

                if (openedModes.contains(mode)) {
                    int optionY = settingY + 25;

                    for (String option : mode.getModes()) {
                        boolean selected = option.equals(mode.getValue());

                        rounded(
                                g,
                                settingX,
                                optionY,
                                settingW,
                                15,
                                3,
                                selected
                                        ? accentBackground()
                                        : 0x552B374D
                        );

                        SystemFontRenderer.draw(
                                g,
                                fit(option, settingW - 10),
                                settingX + 5,
                                optionY + 2,
                                selected ? accent() : TEXT_SOFT
                        );

                        optionY += 16;
                    }
                }

            } else if (setting instanceof SliderSetting slider) {
                drawSlider(
                        g,
                        slider,
                        settingX,
                        settingY + 1,
                        settingW
                );

            } else if (setting instanceof ColorSetting color) {
                drawColorSetting(
                        g,
                        color,
                        settingX,
                        settingY,
                        settingW
                );

            } else {
                SystemFontRenderer.draw(
                        g,
                        setting.getName(),
                        settingX,
                        settingY + 6,
                        TEXT_MUTED
                );
            }

            settingY += settingHeight(setting) + SETTING_GAP;
        }
    }

    // ------------------------------------------------------------
    // Animations
    // ------------------------------------------------------------

    private void updateAnimations(
            float dt,
            int mouseX,
            int mouseY
    ) {
        float factor = 1.0f - (float) Math.exp(-dt * 15.0f);

        int colW = columnWidth();

        for (Category category : Category.values()) {
            int x = columnX(category);

            int rowY = contentTop() + 1
                    - (int) Math.round(getScroll(category));

            for (Module module : moduleManager.getModulesByCategory(category)) {
                boolean hovered = inside(
                        mouseX,
                        mouseY,
                        x + 6,
                        rowY,
                        colW - 12,
                        MODULE_HEIGHT
                );

                float oldHover = hoverAnimations.getOrDefault(
                        module,
                        0.0f
                );

                float targetHover = hovered ? 1.0f : 0.0f;

                hoverAnimations.put(
                        module,
                        oldHover + (targetHover - oldHover) * factor
                );

                float oldActive = activeAnimations.getOrDefault(
                        module,
                        module.isEnabled() ? 1.0f : 0.0f
                );

                float targetActive = module.isEnabled() ? 1.0f : 0.0f;

                activeAnimations.put(
                        module,
                        oldActive + (targetActive - oldActive) * factor
                );

                rowY += moduleBlockHeight(module);
            }
        }
    }

    // ------------------------------------------------------------
    // Category drawing
    // ------------------------------------------------------------

    private void drawColumn(
            GuiGraphics g,
            Category category,
            int mouseX,
            int mouseY
    ) {
        int x = columnX(category);
        int colW = columnWidth();

        int top = panelY();
        int panelH = guiHeight();

        int listTop = contentTop() + 1;
        int listBottom = contentBottom();

        int viewport = viewportHeight();

        // No shadow: only the border and the panels remain.
        rounded(
                g,
                x,
                top,
                colW,
                panelH,
                11,
                ThemeManager.clickGuiBorderColor()
        );

        rounded(
                g,
                x + 1,
                top + 1,
                colW - 2,
                panelH - 2,
                10,
                panelColor()
        );

        rounded(
                g,
                x + 1,
                top + 1,
                colW - 2,
                HEADER_HEIGHT,
                9,
                headerColor()
        );

        g.fill(
                x + 9,
                top + HEADER_HEIGHT,
                x + colW - 9,
                top + HEADER_HEIGHT + 1,
                ThemeManager.separatorColor()
        );

        String categoryName = category.getDisplayName();
        int categoryTitleX = x + (colW - SystemFontRenderer.width(categoryName)) / 2;
        SystemFontRenderer.draw(
                g,
                categoryName,
                categoryTitleX,
                top + 11,
                TEXT
        );

        List<Module> modules =
                moduleManager.getModulesByCategory(category);

        long activeCount = modules.stream()
                .filter(Module::isEnabled)
                .count();

        String counter = activeCount + " / " + modules.size();

        SystemFontRenderer.draw(
                g,
                counter,
                x + colW - 9 - SystemFontRenderer.width(counter),
                top + 12,
                TEXT_MUTED
        );

        g.enableScissor(
                x + 2,
                listTop,
                x + colW - 2,
                listBottom
        );

        int rowY = listTop
                - (int) Math.round(getScroll(category));

        if (modules.isEmpty()) {
            SystemFontRenderer.draw(
                    g,
                    "No modules",
                    x + 12,
                    rowY + 6,
                    TEXT_MUTED
            );
        }

        for (Module module : modules) {
            boolean expanded = expandedModules.contains(module);

            float active = activeAnimations.getOrDefault(
                    module,
                    module.isEnabled() ? 1.0f : 0.0f
            );

            float hover = hoverAnimations.getOrDefault(module, 0.0f);

            if (active > 0.01f || hover > 0.01f) {
                int base = blend(
                        hoverBackground(),
                        accentBackground(),
                        active * 0.55f
                );

                rounded(
                        g,
                        x + 6,
                        rowY,
                        colW - 12,
                        MODULE_HEIGHT,
                        5,
                        blend(
                                0x00000000,
                                base,
                                Math.max(hover * 0.75f, active * 0.78f)
                        )
                );
            }

            if (active > 0.01f) {
                int alpha = Math.max(
                        0,
                        Math.min(255, Math.round(255 * active))
                );

                rounded(
                        g,
                        x + 6,
                        rowY + 4,
                        2,
                        MODULE_HEIGHT - 8,
                        1,
                        (alpha << 24) | (accent() & 0x00FFFFFF)
                );
            }

            SystemFontRenderer.draw(
                    g,
                    fit(module.getName(), colW - 72),
                    x + 14,
                    rowY + 7,
                    blend(TEXT_SOFT, accent(), active)
            );

            String key = waitingForBind == module
                    ? "..."
                    : keyName(module.getKeyCode());

            int badgeWidth = key.isEmpty()
                    ? 0
                    : Math.max(
                    20,
                    SystemFontRenderer.width(key) + 8
            );

            int badgeX = x + colW - 24 - badgeWidth;

            if (!key.isEmpty()) {
                rounded(
                        g,
                        badgeX,
                        rowY + 5,
                        badgeWidth,
                        14,
                        4,
                        waitingForBind == module
                                ? accentBackground()
                                : 0x553B4960
                );

                SystemFontRenderer.drawCentered(
                        g,
                        key,
                        badgeX + badgeWidth / 2,
                        rowY + 3,
                        waitingForBind == module
                                ? accent()
                                : TEXT_MUTED
                );
            }

            drawChevron(
                    g,
                    x + colW - 15,
                    rowY + 9,
                    expanded,
                    TEXT_MUTED
            );

            rowY += MODULE_HEIGHT;

            if (expanded) {
                int detailsHeight = settingsHeight(module);

                drawSettings(
                        g,
                        module,
                        x + 6,
                        rowY + 2,
                        colW - 12
                );

                rowY += detailsHeight + 3;
            }

            rowY += MODULE_GAP;
        }

        g.disableScissor();

        // Scrollbar.
        int contentHeight = categoryContentHeight(category);

        if (contentHeight > viewport) {
            int barX = x + colW - 4;
            int barY = listTop + 2;

            int barHeight = Math.max(10, viewport - 4);

            int thumbHeight = Math.max(
                    18,
                    (int) (
                            barHeight * viewport
                                    / (double) contentHeight
                    )
            );

            int travel = Math.max(0, barHeight - thumbHeight);

            double max = maxScroll(category);

            int thumbY = barY + (
                    max <= 0.0
                            ? 0
                            : (int) Math.round(
                            travel * getScroll(category) / max
                    )
            );

            rounded(g, barX, barY, 2, barHeight, 1, 0x443D4B63);
            rounded(g, barX, thumbY, 2, thumbHeight, 1, 0xCC7E8DA6);
        }
    }

    // ------------------------------------------------------------
    // Main render
    // ------------------------------------------------------------

    @Override
    public void render(
            GuiGraphics g,
            int mouseX,
            int mouseY,
            float delta
    ) {
        long now = System.nanoTime();

        float dt = Math.min(
                0.05f,
                Math.max(
                        0.001f,
                        (now - lastFrameNanos) / 1_000_000_000.0f
                )
        );

        lastFrameNanos = now;

        int virtualMouseX = (int) Math.round(toGuiX(mouseX));
        int virtualMouseY = (int) Math.round(toGuiY(mouseY));

        updateAnimations(
                dt,
                virtualMouseX,
                virtualMouseY
        );

        g.fill(
                0,
                0,
                width,
                height,
                DIM
        );

        Matrix3x2fStack pose = g.pose();

        pose.pushMatrix();

        float scale = visualScale();

        try {
            pose.translate(width / 2.0f, height / 2.0f);
            pose.scale(scale, scale);
            pose.translate(-width / 2.0f, -height / 2.0f);

            for (Category category : Category.values()) {
                drawColumn(
                        g,
                        category,
                        virtualMouseX,
                        virtualMouseY
                );
            }

            if (waitingForBind != null) {
                String hint = "Press a key for "
                        + waitingForBind.getName()
                        + "  -  ESC clears";

                int hintWidth = SystemFontRenderer.width(hint) + 18;

                rounded(
                        g,
                        (width - hintWidth) / 2,
                        panelY() - 23,
                        hintWidth,
                        19,
                        6,
                        0xEE19263A
                );

                SystemFontRenderer.drawCentered(
                        g,
                        hint,
                        width / 2,
                        panelY() - 21,
                        TEXT
                );
            }

        } finally {
            pose.popMatrix();
        }

        super.render(g, mouseX, mouseY, delta);
    }

    // ------------------------------------------------------------
    // Mouse clicks
    // ------------------------------------------------------------

    @Override
    public boolean mouseClicked(
            MouseButtonEvent click,
            boolean doubled
    ) {
        if (waitingForBind != null) {
            waitingForBind.setKeyCode(Module.MOUSE_BIND_BASE + click.button());
            waitingForBind = null;
            return true;
        }
        double mx = toGuiX(click.x());
        double my = toGuiY(click.y());

        int button = click.button();

        int colW = columnWidth();

        int listTop = contentTop() + 1;
        int listBottom = contentBottom();

        for (Category category : Category.values()) {
            int x = columnX(category);

            if (!inside(
                    mx,
                    my,
                    x,
                    listTop,
                    colW,
                    listBottom - listTop
            )) {
                continue;
            }

            int rowY = listTop
                    - (int) Math.round(getScroll(category));

            List<Module> modules =
                    moduleManager.getModulesByCategory(category);

            for (Module module : modules) {

                // Bind capture.
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT
                        && inside(
                        mx,
                        my,
                        x + colW - 50,
                        rowY + 4,
                        27,
                        17
                )) {
                    waitingForBind = module;
                    return true;
                }

                // Module header.
                if (inside(
                        mx,
                        my,
                        x + 6,
                        rowY,
                        colW - 12,
                        MODULE_HEIGHT
                )) {
                    if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                        module.toggle();

                    } else if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
                        waitingForBind = module;

                    } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                        if (!expandedModules.add(module)) {
                            expandedModules.remove(module);

                            for (Setting<?> setting : module.getSettings()) {
                                if (setting instanceof ModeSetting mode) {
                                    openedModes.remove(mode);
                                } else if (setting instanceof ColorSetting color) {
                                    openedColors.remove(color);
                                }
                            }
                        }
                    }

                    return true;
                }

                rowY += MODULE_HEIGHT;

                if (expandedModules.contains(module)) {
                    int settingY = rowY + 9;
                    int settingX = x + 14;
                    int settingW = colW - 28;

                    for (Setting<?> setting : module.getSettings()) {
                        int h = settingHeight(setting);

                        // Boolean.
                        if (setting instanceof BooleanSetting bool) {
                            if (inside(
                                    mx,
                                    my,
                                    settingX,
                                    settingY,
                                    settingW,
                                    h
                            )) {
                                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                                    bool.toggle();
                                }

                                return true;
                            }

                            // Mode.
                        } else if (setting instanceof ModeSetting mode) {

                            if (openedModes.contains(mode)) {
                                int optionY = settingY + 25;

                                for (String option : mode.getModes()) {
                                    if (inside(
                                            mx,
                                            my,
                                            settingX,
                                            optionY,
                                            settingW,
                                            15
                                    )) {
                                        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                                            mode.setValue(option);
                                        }

                                        openedModes.remove(mode);
                                        return true;
                                    }

                                    optionY += 16;
                                }
                            }

                            if (inside(
                                    mx,
                                    my,
                                    settingX,
                                    settingY,
                                    settingW,
                                    24
                            )) {
                                if (!openedModes.add(mode)) {
                                    openedModes.remove(mode);
                                }

                                return true;
                            }

                            // Slider.
                        } else if (setting instanceof SliderSetting slider) {

                            if (inside(
                                    mx,
                                    my,
                                    settingX,
                                    settingY + 16,
                                    settingW,
                                    20
                            )) {
                                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                                    draggingSlider = slider;

                                    draggingSliderX = settingX;
                                    draggingSliderWidth = settingW;

                                    setSliderFromMouse(
                                            slider,
                                            mx,
                                            settingX,
                                            settingW
                                    );
                                }

                                return true;
                            }

                            // RGB Color editor.
                        } else if (setting instanceof ColorSetting color) {

                            if (openedColors.contains(color)) {
                                int trackX = settingX + 14;
                                int trackW = Math.max(8, settingW - 48);

                                // Three RGB channel sliders.
                                for (int i = 0; i < 3; i++) {
                                    int channelY = settingY + 25 + i * 17;

                                    if (inside(
                                            mx,
                                            my,
                                            trackX,
                                            channelY,
                                            trackW,
                                            13
                                    )) {
                                        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                                            draggingColorSetting = color;

                                            draggingColorChannelShift =
                                                    RGB_SHIFTS[i];

                                            draggingColorX = trackX;
                                            draggingColorWidth = trackW;

                                            setColorChannelFromMouse(
                                                    color,
                                                    mx,
                                                    trackX,
                                                    trackW,
                                                    RGB_SHIFTS[i]
                                            );
                                        }

                                        return true;
                                    }
                                }

                                // Presets.
                                int chipW = 17;

                                int gap = Math.max(
                                        3,
                                        (settingW - chipW * 5) / 4
                                );

                                for (int i = 0; i < COLOR_PRESETS.length; i++) {
                                    int chipX = settingX
                                            + (i % 5) * (chipW + gap);

                                    int chipY = settingY
                                            + 80
                                            + (i / 5) * 16;

                                    if (inside(
                                            mx,
                                            my,
                                            chipX,
                                            chipY,
                                            chipW,
                                            13
                                    )) {
                                        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                                            color.setColor(presetColor(i));
                                        }

                                        return true;
                                    }
                                }
                            }

                            // Color editor header.
                            if (inside(
                                    mx,
                                    my,
                                    settingX,
                                    settingY,
                                    settingW,
                                    24
                            )) {
                                if (!openedColors.add(color)) {
                                    openedColors.remove(color);
                                }

                                return true;
                            }
                        }

                        settingY += h + SETTING_GAP;
                    }

                    rowY += settingsHeight(module) + 3;
                }

                rowY += MODULE_GAP;
            }

            return true;
        }

        return super.mouseClicked(click, doubled);
    }

    // ------------------------------------------------------------
    // Mouse dragging
    // ------------------------------------------------------------

    @Override
    public boolean mouseDragged(
            MouseButtonEvent click,
            double offsetX,
            double offsetY
    ) {
        if (draggingColorSetting != null
                && click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            setColorChannelFromMouse(
                    draggingColorSetting,
                    toGuiX(click.x()),
                    draggingColorX,
                    draggingColorWidth,
                    draggingColorChannelShift
            );

            return true;
        }

        if (draggingSlider != null
                && click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            setSliderFromMouse(
                    draggingSlider,
                    toGuiX(click.x()),
                    draggingSliderX,
                    draggingSliderWidth
            );

            return true;
        }

        return super.mouseDragged(click, offsetX, offsetY);
    }

    // ------------------------------------------------------------
    // Mouse release
    // ------------------------------------------------------------

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (draggingColorSetting != null) {
            draggingColorSetting = null;
            return true;
        }

        if (draggingSlider != null) {
            draggingSlider = null;
            return true;
        }

        return super.mouseReleased(click);
    }

    // ------------------------------------------------------------
    // Scrolling
    // ------------------------------------------------------------

    @Override
    public boolean mouseScrolled(
            double mouseX,
            double mouseY,
            double horizontalAmount,
            double verticalAmount
    ) {
        mouseX = toGuiX(mouseX);
        mouseY = toGuiY(mouseY);

        int colW = columnWidth();

        int top = contentTop();
        int bottom = contentBottom();

        for (Category category : Category.values()) {
            int x = columnX(category);

            if (inside(
                    mouseX,
                    mouseY,
                    x,
                    top,
                    colW,
                    bottom - top
            )) {
                scroll.put(
                        category,
                        clamp(
                                getScroll(category) - verticalAmount * 22.0,
                                0.0,
                                maxScroll(category)
                        )
                );

                return true;
            }
        }

        return super.mouseScrolled(
                mouseX,
                mouseY,
                horizontalAmount,
                verticalAmount
        );
    }

    // ------------------------------------------------------------
    // Keyboard and lifecycle
    // ------------------------------------------------------------

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();

        if (waitingForBind != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE
                    || key == GLFW.GLFW_KEY_BACKSPACE
                    || key == GLFW.GLFW_KEY_DELETE) {
                waitingForBind.setKeyCode(GLFW.GLFW_KEY_UNKNOWN);

            } else if (key != GLFW.GLFW_KEY_UNKNOWN) {
                waitingForBind.setKeyCode(key);
            }

            waitingForBind = null;
            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }

        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        waitingForBind = null;

        draggingSlider = null;
        draggingColorSetting = null;

        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
