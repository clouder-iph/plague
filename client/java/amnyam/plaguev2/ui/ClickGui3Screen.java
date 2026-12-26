package amnyam.plaguev2.ui;

import amnyam.plaguev2.client.*;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.ClientThemeModule;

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ClickGui3Screen extends Screen {

    // ------------------------------------------------------------
    // Layout constants
    // ------------------------------------------------------------

    private static final int LIST_WIDTH = 228;
    private static final int PANE_GAP = 8;
    private static final int SIDEBAR_WIDTH = 148;
    private static final int PANEL_WIDTH = 760;
    private static final int MAX_HEIGHT = 480;
    private static final int HEADER_HEIGHT = 46;
    private static final int ROW_HEIGHT = 30;
    private static final int ROW_GAP = 4;
    private static final int DETAIL_HEADER = 52;

    private static final int PANEL_PADDING = 7;
    private static final int CARD_PADDING = 10;

    private static final int MODULE_HEIGHT = 26;
    private static final int MODULE_GAP = 7;
    private static final int SETTING_GAP = 8;

    private static final int COLOR_HEADER_HEIGHT = 26;
    private static final int COLOR_OPEN_HEIGHT = 123;

    // ------------------------------------------------------------
    // Typography
    // ------------------------------------------------------------

    private static final float NAME_SIZE = 11.5f;
    private static final float LABEL_SIZE = 10.5f;
    private static final float DESC_SIZE = 8.5f;
    private static final float SMALL_SIZE = 9.5f;

    // ------------------------------------------------------------
    // Colors
    // ------------------------------------------------------------

    private static final int TEXT = 0xFFEEF1FA;
    private static final int TEXT_SOFT = 0xFFD3D9E6;
    private static final int TEXT_MUTED = 0xFF9199AE;
    private static final int TEXT_DIM = 0xFF656F86;

    private static final int TRACK = 0xFF2A3247;
    private static final int KNOB = 0xFFF4F6FC;

    private static final int[] COLOR_PRESETS = {
            0xFF8B8DFF,
            0xFF60A5FA,
            0xFF43D6A0,
            0xFFFF7A90,
            0xFFFFB454,
            0xFFF4D35E,
            0xFF55D6D0,
            0xFFE6EAF2,
            0xFFEF5350,
            0xFF9B87F5
    };

    private static final int[] RGB_SHIFTS = {16, 8, 0};
    private static final String[] RGB_NAMES = {"R", "G", "B"};

    // ------------------------------------------------------------
    // Click regions (recorded while drawing)
    // ------------------------------------------------------------

    private enum Kind {
        CATEGORY,
        MODULE,
        TOGGLE,
        SEARCH,
        BIND,
        BOOLEAN,
        MODE_HEADER,
        MODE_OPTION,
        SLIDER,
        COLOR_HEADER,
        COLOR_CHANNEL,
        COLOR_PRESET
    }

    private record Region(
            Kind kind,
            int x,
            int y,
            int w,
            int h,
            Object target,
            int index,
            int trackX,
            int trackW
    ) {
        boolean contains(double mx, double my) {
            return mx >= x
                    && mx <= x + w
                    && my >= y
                    && my <= y + h;
        }
    }

    // ------------------------------------------------------------
    // State
    // ------------------------------------------------------------

    private final ModuleManager moduleManager =
            ModuleManager.getInstance();

    private final Set<Module> expandedModules = new HashSet<>();
    private final Set<ModeSetting> openedModes = new HashSet<>();
    private final Set<ColorSetting> openedColors = new HashSet<>();

    private Module selectedModule;
    private String search = "";
    private boolean searchFocused;

    private double listScrollTarget;
    private double listScroll;
    private double detailScrollTarget;
    private double detailScroll;

    private final Map<Module, Float> enabledAnim = new HashMap<>();
    private final Map<Module, Float> hoverAnim = new HashMap<>();
    private final Map<BooleanSetting, Float> switchAnim = new HashMap<>();

    private final List<Region> regions = new ArrayList<>();

    private Category selectedCategory = Category.COMBAT;

    private Module waitingForBind;

    private SliderSetting draggingSlider;
    private int draggingSliderX;
    private int draggingSliderWidth;

    private ColorSetting draggingColor;
    private int draggingColorShift;
    private int draggingColorX;
    private int draggingColorWidth;

    private int mouseGuiX;
    private int mouseGuiY;

    private float frameDt = 0.016f;
    private long lastFrameNanos = System.nanoTime();

    public ClickGui3Screen() {
        super(Component.literal("Plague"));

        if (moduleManager.getModulesByCategory(selectedCategory).isEmpty()) {
            for (Category category : Category.values()) {
                if (!moduleManager.getModulesByCategory(category).isEmpty()) {
                    selectedCategory = category;
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------
    // Layout and scaling
    // ------------------------------------------------------------

    private int guiWidth() {
        return PANEL_WIDTH;
    }

    private int guiHeight() {
        return Math.max(
                260,
                Math.min(MAX_HEIGHT, Math.round(height * 0.9f))
        );
    }

    private float visualScale() {
        float requested = Math.max(
                0.55f,
                Math.min(1.35f, ThemeManager.guiScale())
        );

        float fitX = Math.max(1.0f, width - 24.0f)
                / Math.max(1.0f, guiWidth());

        float fitY = Math.max(1.0f, height - 24.0f)
                / Math.max(1.0f, guiHeight());

        float maximum = Math.max(0.25f, Math.min(fitX, fitY));

        return Math.max(0.25f, Math.min(requested, maximum));
    }

    private double toGuiX(double screenX) {
        float scale = visualScale();
        return width / 2.0 + (screenX - width / 2.0) / scale;
    }

    private double toGuiY(double screenY) {
        float scale = visualScale();
        return height / 2.0 + (screenY - height / 2.0) / scale;
    }

    private int panelX() {
        return (width - guiWidth()) / 2;
    }

    private int panelY() {
        return (height - guiHeight()) / 2;
    }

    private int listX() {
        return panelX() + SIDEBAR_WIDTH + PANE_GAP;
    }

    private int detailX() {
        return listX() + LIST_WIDTH + PANE_GAP;
    }

    private int detailWidth() {
        return panelX() + guiWidth() - 8 - detailX();
    }

    private int contentTop() {
        return panelY() + HEADER_HEIGHT + 6;
    }

    private int contentBottom() {
        return panelY() + guiHeight() - 12;
    }

    private int viewportHeight() {
        return Math.max(1, contentBottom() - contentTop());
    }

    private boolean inside(
            double mx,
            double my,
            double x,
            double y,
            double w,
            double h
    ) {
        return mx >= x
                && mx <= x + w
                && my >= y
                && my <= y + h;
    }

    // ------------------------------------------------------------
    // Palette
    // ------------------------------------------------------------

    private int accent() {
        return ThemeManager.accent();
    }

    private int panelColor() {
        return ThemeManager.clickGuiPanelColor();
    }

    private int cardColor() {
        return ThemeManager.clickGuiHeaderColor();
    }

    private int borderColor() {
        return ThemeManager.clickGuiBorderColor();
    }

    private int surfaceColor() {
        return ThemeManager.mix(cardColor(), 0xFFFFFFFF, 0.08f);
    }

    private int insetColor() {
        return ThemeManager.mix(cardColor(), 0xFF000000, 0.35f);
    }

    private int channelColor(int channel) {
        return switch (channel) {
            case 0 -> 0xFFEF5350;
            case 1 -> 0xFF43D6A0;
            default -> 0xFF60A5FA;
        };
    }

    // ------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private <K> float approach(
            Map<K, Float> map,
            K key,
            float target
    ) {
        float current = map.getOrDefault(key, target);

        float factor = 1.0f - (float) Math.exp(-frameDt * 16.0f);

        float next = current + (target - current) * factor;

        if (Math.abs(target - next) < 0.003f) {
            next = target;
        }

        map.put(key, next);

        return next;
    }

    private void rounded(
            GuiGraphics g,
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

        RenderUtils.rounded(g, x, y, w, h, safeRadius, color);
    }

    private int tw(String text, float size, boolean bold) {
        return SystemFontRenderer.width(text, size, bold);
    }

    /**
     * Converts the vertical center of a line to the y coordinate
     * expected by SystemFontRenderer (top of the glyph ink + 1px padding).
     */
    private int textY(int centerY, float size) {
        return centerY - Math.round(size * 0.35f) - 1;
    }

    private void drawText(
            GuiGraphics g,
            String text,
            int x,
            int centerY,
            float size,
            int color,
            boolean bold
    ) {
        if (text == null || text.isEmpty()) {
            return;
        }

        SystemFontRenderer.draw(
                g,
                text,
                x,
                textY(centerY, size),
                size,
                color,
                bold
        );
    }

    private void drawTextRight(
            GuiGraphics g,
            String text,
            int rightX,
            int centerY,
            float size,
            int color,
            boolean bold
    ) {
        drawText(
                g,
                text,
                rightX - tw(text, size, bold),
                centerY,
                size,
                color,
                bold
        );
    }

    private void drawTextCentered(
            GuiGraphics g,
            String text,
            int centerX,
            int centerY,
            float size,
            int color,
            boolean bold
    ) {
        drawText(
                g,
                text,
                centerX - tw(text, size, bold) / 2,
                centerY,
                size,
                color,
                bold
        );
    }

    private String fit(
            String text,
            int maxWidth,
            float size,
            boolean bold
    ) {
        if (text == null || text.isBlank() || maxWidth <= 0) {
            return "";
        }

        String result = text;

        while (!result.isEmpty()
                && tw(result + "…", size, bold) > maxWidth
                && tw(result, size, bold) > maxWidth) {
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

    private void addRegion(
            Kind kind,
            int x,
            int y,
            int w,
            int h,
            Object target,
            int index,
            int trackX,
            int trackW
    ) {
        boolean global = kind == Kind.CATEGORY || kind == Kind.SEARCH;
        if (!global && (y + h < contentTop() || y > contentBottom())) {
            return;
        }

        regions.add(
                new Region(
                        kind,
                        x,
                        y,
                        w,
                        h,
                        target,
                        index,
                        trackX,
                        trackW
                )
        );
    }

    // ------------------------------------------------------------
    // Small vector icons
    // ------------------------------------------------------------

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

    private void drawCheck(
            GuiGraphics g,
            int x,
            int y,
            int color
    ) {
        int[][] points = {
                {0, 3}, {1, 4}, {2, 5}, {3, 4},
                {4, 3}, {5, 2}, {6, 1}, {7, 0}
        };

        for (int[] point : points) {
            g.fill(
                    x + point[0],
                    y + point[1],
                    x + point[0] + 1,
                    y + point[1] + 2,
                    color
            );
        }
    }

    private void drawCategoryIcon(
            GuiGraphics g,
            Category category,
            int x,
            int y
    ) {
        // Category icons intentionally omitted: the original reference uses
        // clean text navigation and these hand-drawn glyphs looked jagged.
    }

    // ------------------------------------------------------------
    // Setting dimensions
    // ------------------------------------------------------------

    private boolean hasDescription(Setting<?> setting) {
        String description = setting.getDescription();

        return description != null && !description.isBlank();
    }

    private int settingHeight(Setting<?> setting) {
        boolean desc = hasDescription(setting);

        if (setting instanceof BooleanSetting) {
            return desc ? 30 : 22;
        }

        if (setting instanceof SliderSetting) {
            return desc ? 40 : 28;
        }

        if (setting instanceof ModeSetting mode) {
            int base = desc ? 30 : 26;

            return openedModes.contains(mode)
                    ? base + 8 + mode.getModes().size() * 20
                    : base;
        }

        if (setting instanceof ColorSetting color) {
            return openedColors.contains(color)
                    ? COLOR_OPEN_HEIGHT
                    : COLOR_HEADER_HEIGHT;
        }

        return 22;
    }

    private int settingsHeight(Module module) {
        List<Setting<?>> list = module.getSettings();

        if (list.isEmpty()) {
            return 30;
        }

        int total = 6 + 10;

        for (Setting<?> setting : list) {
            total += settingHeight(setting);
        }

        total += (list.size() - 1) * SETTING_GAP;

        return total;
    }

    private List<Module> visibleModules() {
        String query = search.trim().toLowerCase(Locale.ROOT);

        if (query.isEmpty()) {
            return moduleManager.getModulesByCategory(selectedCategory);
        }

        List<Module> result = new ArrayList<>();

        for (Module module : moduleManager.getModules()) {
            if (module.getName().toLowerCase(Locale.ROOT).contains(query)
                    || module.getDescription().toLowerCase(Locale.ROOT)
                    .contains(query)) {
                result.add(module);
            }
        }

        return result;
    }

    private void ensureSelection() {
        List<Module> list = visibleModules();

        if (selectedModule == null || !list.contains(selectedModule)) {
            selectedModule = list.isEmpty() ? null : list.get(0);
            detailScrollTarget = 0.0;
            detailScroll = 0.0;
        }
    }

    private int detailContentHeight(Module module) {
        return 6 + DETAIL_HEADER + 10 + settingsHeight(module) + 10;
    }

    private double maxListScroll() {
        int content = visibleModules().size() * (ROW_HEIGHT + ROW_GAP) + 8;
        return Math.max(0.0, content - viewportHeight());
    }

    private double maxDetailScroll() {
        return selectedModule == null
                ? 0.0
                : Math.max(0.0,
                detailContentHeight(selectedModule) - viewportHeight());
    }

    private void updateScroll() {
        float factor = 1.0f - (float) Math.exp(-frameDt * 20.0f);

        listScrollTarget = clamp(listScrollTarget, 0.0, maxListScroll());
        listScroll += (listScrollTarget - listScroll) * factor;
        if (Math.abs(listScrollTarget - listScroll) < 0.3) {
            listScroll = listScrollTarget;
        }

        detailScrollTarget = clamp(detailScrollTarget, 0.0, maxDetailScroll());
        detailScroll += (detailScrollTarget - detailScroll) * factor;
        if (Math.abs(detailScrollTarget - detailScroll) < 0.3) {
            detailScroll = detailScrollTarget;
        }
    }

    // ------------------------------------------------------------
    // Settings drawing
    // ------------------------------------------------------------

    private void drawSettings(
            GuiGraphics g,
            Module module,
            int cardX,
            int y,
            int cardW
    ) {
        List<Setting<?>> list = module.getSettings();

        if (list.isEmpty()) {
            drawText(
                    g,
                    "No settings",
                    cardX + CARD_PADDING,
                    y + 15,
                    LABEL_SIZE,
                    TEXT_DIM,
                    false
            );

            return;
        }

        int sx = cardX + CARD_PADDING;
        int sw = cardW - CARD_PADDING * 2;
        int sy = y + 6;

        for (Setting<?> setting : list) {
            if (setting instanceof BooleanSetting bool) {
                drawBoolean(g, bool, sx, sy, sw);

            } else if (setting instanceof SliderSetting slider) {
                drawSlider(g, slider, sx, sy, sw);

            } else if (setting instanceof ModeSetting mode) {
                drawMode(g, mode, sx, sy, sw);

            } else if (setting instanceof ColorSetting color) {
                drawColor(g, color, sx, sy, sw);

            } else {
                drawText(
                        g,
                        setting.getName(),
                        sx,
                        sy + 11,
                        LABEL_SIZE,
                        TEXT_DIM,
                        false
                );
            }

            sy += settingHeight(setting) + SETTING_GAP;
        }
    }

    private void drawBoolean(
            GuiGraphics g,
            BooleanSetting setting,
            int x,
            int y,
            int w
    ) {
        int h = settingHeight(setting);
        boolean desc = hasDescription(setting);

        float p = approach(
                switchAnim,
                setting,
                setting.isEnabled() ? 1.0f : 0.0f
        );

        int labelCenter = desc ? y + 8 : y + h / 2;

        drawText(
                g,
                fit(setting.getName(), w - 40, LABEL_SIZE, false),
                x,
                labelCenter,
                LABEL_SIZE,
                TEXT_SOFT,
                false
        );

        if (desc) {
            drawText(
                    g,
                    fit(setting.getDescription(), w - 40, DESC_SIZE, false),
                    x,
                    y + 21,
                    DESC_SIZE,
                    TEXT_DIM,
                    false
            );
        }

        int sx = x + w - 24;
        int sy = y + (h - 12) / 2;

        rounded(
                g,
                sx,
                sy,
                24,
                12,
                6,
                ThemeManager.mix(TRACK, accent(), p)
        );

        rounded(
                g,
                sx + 2 + Math.round(12.0f * p),
                sy + 2,
                8,
                8,
                4,
                KNOB
        );

        addRegion(Kind.BOOLEAN, x - 2, y, w + 4, h, setting, 0, 0, 0);
    }

    private void drawSlider(
            GuiGraphics g,
            SliderSetting slider,
            int x,
            int y,
            int w
    ) {
        boolean desc = hasDescription(slider);

        String value = sliderText(slider.getValue());
        int valueWidth = tw(value, LABEL_SIZE, true);

        drawText(
                g,
                fit(slider.getName(), w - valueWidth - 10, LABEL_SIZE, false),
                x,
                y + 7,
                LABEL_SIZE,
                TEXT_SOFT,
                false
        );

        drawTextRight(
                g,
                value,
                x + w,
                y + 7,
                LABEL_SIZE,
                TEXT,
                true
        );

        if (desc) {
            drawText(
                    g,
                    fit(slider.getDescription(), w, DESC_SIZE, false),
                    x,
                    y + 19,
                    DESC_SIZE,
                    TEXT_DIM,
                    false
            );
        }

        int trackY = y + (desc ? 32 : 20);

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

        int knobX = Math.max(
                x,
                Math.min(x + w - 10, x + filled - 5)
        );

        rounded(g, knobX, trackY - 3, 10, 10, 5, KNOB);

        addRegion(
                Kind.SLIDER,
                x - 4,
                trackY - 7,
                w + 8,
                18,
                slider,
                0,
                x,
                w
        );
    }

    private void drawMode(
            GuiGraphics g,
            ModeSetting mode,
            int x,
            int y,
            int w
    ) {
        boolean desc = hasDescription(mode);
        boolean open = openedModes.contains(mode);

        int headH = desc ? 30 : 26;

        String value = mode.getValue();

        int chipH = 20;

        int chipW = Math.min(
                w / 2 + 10,
                Math.max(56, tw(value, LABEL_SIZE, false) + 28)
        );

        int chipX = x + w - chipW;
        int chipY = y + (headH - chipH) / 2;

        int labelCenter = desc ? y + 8 : y + headH / 2;

        drawText(
                g,
                fit(mode.getName(), w - chipW - 10, LABEL_SIZE, false),
                x,
                labelCenter,
                LABEL_SIZE,
                TEXT_SOFT,
                false
        );

        if (desc) {
            drawText(
                    g,
                    fit(mode.getDescription(), w - chipW - 10, DESC_SIZE, false),
                    x,
                    y + 21,
                    DESC_SIZE,
                    TEXT_DIM,
                    false
            );
        }

        rounded(
                g,
                chipX,
                chipY,
                chipW,
                chipH,
                6,
                open
                        ? ThemeManager.mix(surfaceColor(), accent(), 0.18f)
                        : surfaceColor()
        );

        drawText(
                g,
                fit(value, chipW - 28, LABEL_SIZE, false),
                chipX + 9,
                chipY + chipH / 2,
                LABEL_SIZE,
                TEXT,
                false
        );

        drawChevron(
                g,
                chipX + chipW - 14,
                chipY + chipH / 2 - 2,
                open,
                TEXT_MUTED
        );

        addRegion(Kind.MODE_HEADER, x - 2, y, w + 4, headH, mode, 0, 0, 0);

        if (!open) {
            return;
        }

        List<String> options = mode.getModes();

        int listY = y + headH + 2;
        int listH = options.size() * 20 + 6;

        rounded(g, x, listY, w, listH, 7, insetColor());

        int optionY = listY + 3;

        for (int i = 0; i < options.size(); i++) {
            String option = options.get(i);

            boolean selected = option.equals(value);

            if (selected) {
                rounded(
                        g,
                        x + 3,
                        optionY,
                        w - 6,
                        20,
                        5,
                        ThemeManager.withAlpha(accent(), 0x2E)
                );
            }

            drawText(
                    g,
                    fit(option, w - 40, LABEL_SIZE, selected),
                    x + 11,
                    optionY + 10,
                    LABEL_SIZE,
                    selected ? TEXT : TEXT_MUTED,
                    selected
            );

            if (selected) {
                drawCheck(g, x + w - 19, optionY + 7, accent());
            }

            addRegion(
                    Kind.MODE_OPTION,
                    x + 3,
                    optionY,
                    w - 6,
                    20,
                    mode,
                    i,
                    0,
                    0
            );

            optionY += 20;
        }
    }

    private void drawColor(
            GuiGraphics g,
            ColorSetting setting,
            int x,
            int y,
            int w
    ) {
        boolean open = openedColors.contains(setting);

        String hex = String.format(
                Locale.ROOT,
                "#%06X",
                setting.getColor() & 0xFFFFFF
        );

        int swatch = 14;
        int swatchX = x + w - swatch;
        int swatchY = y + (COLOR_HEADER_HEIGHT - swatch) / 2;

        int hexWidth = tw(hex, SMALL_SIZE, false);

        drawText(
                g,
                fit(setting.getName(), w - hexWidth - swatch - 18, LABEL_SIZE, false),
                x,
                y + COLOR_HEADER_HEIGHT / 2,
                LABEL_SIZE,
                TEXT_SOFT,
                false
        );

        drawTextRight(
                g,
                hex,
                swatchX - 8,
                y + COLOR_HEADER_HEIGHT / 2,
                SMALL_SIZE,
                TEXT_DIM,
                false
        );

        rounded(
                g,
                swatchX - 1,
                swatchY - 1,
                swatch + 2,
                swatch + 2,
                5,
                0x30FFFFFF
        );

        rounded(
                g,
                swatchX,
                swatchY,
                swatch,
                swatch,
                4,
                0xFF000000 | (setting.getColor() & 0xFFFFFF)
        );

        addRegion(
                Kind.COLOR_HEADER,
                x - 2,
                y,
                w + 4,
                COLOR_HEADER_HEIGHT,
                setting,
                0,
                0,
                0
        );

        if (!open) {
            return;
        }

        int trackX = x + 14;
        int trackW = Math.max(8, w - 14 - 28);

        for (int i = 0; i < 3; i++) {
            int rowY = y + 30 + i * 18;

            int shift = RGB_SHIFTS[i];
            int value = (setting.getColor() >>> shift) & 255;

            drawText(
                    g,
                    RGB_NAMES[i],
                    x,
                    rowY + 9,
                    SMALL_SIZE,
                    TEXT_DIM,
                    false
            );

            drawTextRight(
                    g,
                    String.valueOf(value),
                    x + w,
                    rowY + 9,
                    SMALL_SIZE,
                    TEXT,
                    false
            );

            int trackY = rowY + 7;

            rounded(g, trackX, trackY, trackW, 4, 2, TRACK);

            int filled = (int) Math.round(trackW * value / 255.0);

            if (filled > 0) {
                rounded(g, trackX, trackY, filled, 4, 2, channelColor(i));
            }

            int knobX = Math.max(
                    trackX,
                    Math.min(trackX + trackW - 6, trackX + filled - 3)
            );

            rounded(g, knobX, trackY - 2, 6, 8, 3, KNOB);

            addRegion(
                    Kind.COLOR_CHANNEL,
                    trackX - 3,
                    rowY + 1,
                    trackW + 6,
                    16,
                    setting,
                    i,
                    trackX,
                    trackW
            );
        }

        int chipW = 16;
        int chipH = 13;

        int gap = Math.max(3, (w - chipW * 5) / 4);

        for (int i = 0; i < COLOR_PRESETS.length; i++) {
            int chipX = x + (i % 5) * (chipW + gap);
            int chipY = y + 90 + (i / 5) * 16;

            int color = COLOR_PRESETS[i];

            rounded(g, chipX, chipY, chipW, chipH, 4, 0x30FFFFFF);

            rounded(
                    g,
                    chipX + 1,
                    chipY + 1,
                    chipW - 2,
                    chipH - 2,
                    3,
                    color
            );

            if ((setting.getColor() & 0xFFFFFF) == (color & 0xFFFFFF)) {
                g.fill(
                        chipX + 6,
                        chipY + 5,
                        chipX + 10,
                        chipY + 8,
                        0xFFFFFFFF
                );
            }

            addRegion(
                    Kind.COLOR_PRESET,
                    chipX,
                    chipY,
                    chipW,
                    chipH,
                    setting,
                    i,
                    0,
                    0
            );
        }
    }

    // ------------------------------------------------------------
    // Module drawing
    // ------------------------------------------------------------

    private void drawSwitch(GuiGraphics g, int x, int y, int w, int h, float on) {
        rounded(g, x, y, w, h, h / 2, ThemeManager.mix(TRACK, accent(), on));

        int knob = h - 4;
        int knobX = x + 2 + Math.round((w - knob - 4) * on);

        rounded(g, knobX, y + 2, knob, knob, knob / 2, KNOB);
    }

    private void drawListRow(GuiGraphics g, Module module, int x, int y, int w) {
        boolean selected = module == selectedModule;
        boolean enabled = module.isEnabled();

        float on = approach(enabledAnim, module, enabled ? 1.0f : 0.0f);

        boolean hovered = inside(mouseGuiX, mouseGuiY, x, y, w, ROW_HEIGHT)
                && mouseGuiY >= contentTop() && mouseGuiY <= contentBottom();

        float hover = approach(hoverAnim, module, hovered ? 1.0f : 0.0f);

        if (selected) {
            rounded(g, x, y, w, ROW_HEIGHT, 9,
                    ThemeManager.withAlpha(accent(), 0x30));
            rounded(g, x + 3, y + 8, 2, ROW_HEIGHT - 16, 1, accent());
        } else if (hover > 0.01f) {
            rounded(g, x, y, w, ROW_HEIGHT, 9,
                    ThemeManager.withAlpha(0xFFFFFFFF,
                            Math.round(0x12 * hover)));
        }

        int switchW = 26;
        int switchX = x + w - switchW - 10;

        drawText(g,
                fit(module.getName(), switchX - x - 28, NAME_SIZE, selected),
                x + 15,
                y + ROW_HEIGHT / 2,
                NAME_SIZE,
                selected || enabled ? TEXT : TEXT_MUTED,
                selected);

        drawSwitch(g, switchX, y + (ROW_HEIGHT - 14) / 2, switchW, 14, on);

        addRegion(Kind.MODULE, x, y, w, ROW_HEIGHT, module, 0, 0, 0);
        addRegion(Kind.TOGGLE, switchX - 4, y + 2, switchW + 8,
                ROW_HEIGHT - 4, module, 0, 0, 0);
    }

    private void drawList(GuiGraphics g) {
        int x = listX();
        int top = contentTop();
        int bottom = contentBottom();

        rounded(g, x, top - 2, LIST_WIDTH, bottom - top + 4, 12,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x08));

        List<Module> modules = visibleModules();

        g.enableScissor(x, top, x + LIST_WIDTH, bottom);

        int rowY = top + 4 - (int) Math.round(listScroll);

        if (modules.isEmpty()) {
            drawText(g, "Ничего не найдено", x + 16, top + 22,
                    NAME_SIZE, TEXT_DIM, false);
        }

        for (Module module : modules) {
            if (rowY + ROW_HEIGHT >= top - 2 && rowY <= bottom + 2) {
                drawListRow(g, module, x + 6, rowY, LIST_WIDTH - 12);
            }

            rowY += ROW_HEIGHT + ROW_GAP;
        }

        g.disableScissor();

        drawScrollbar(g, x + LIST_WIDTH - 5, top, listScroll, maxListScroll());
    }

    private void drawScrollbar(GuiGraphics g, int x, int top, double scroll,
                               double max) {
        if (max <= 0.0) {
            return;
        }

        int viewport = viewportHeight();
        int barHeight = Math.max(10, viewport - 4);
        int thumb = Math.max(18,
                (int) (barHeight * viewport / (viewport + max)));
        int travel = Math.max(0, barHeight - thumb);
        int thumbY = top + 2 + (int) Math.round(travel * scroll / max);

        rounded(g, x, top + 2, 2, barHeight, 1, 0x30FFFFFF);
        rounded(g, x, thumbY, 2, thumb, 1, 0x80AEB8D0);
    }

    private void drawDetail(GuiGraphics g) {
        int x = detailX();
        int w = detailWidth();
        int top = contentTop();
        int bottom = contentBottom();

        rounded(g, x, top - 2, w, bottom - top + 4, 12,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x08));

        Module module = selectedModule;

        if (module == null) {
            drawTextCentered(g, "Выберите модуль", x + w / 2,
                    (top + bottom) / 2, NAME_SIZE, TEXT_DIM, false);
            return;
        }

        g.enableScissor(x, top, x + w, bottom);

        int y = top + 6 - (int) Math.round(detailScroll);
        int cardX = x + 8;
        int cardW = w - 16;

        // Header card: name, description, switch and keybind.
        boolean enabled = module.isEnabled();
        float on = approach(enabledAnim, module, enabled ? 1.0f : 0.0f);

        rounded(g, cardX, y, cardW, DETAIL_HEADER, 10, cardColor());

        int textMax = cardW - 120;

        drawText(g, fit(module.getName(), textMax, 14.0f, true),
                cardX + 14, y + 19, 14.0f, TEXT, true);
        drawText(g, fit(module.getDescription(), textMax, DESC_SIZE, false),
                cardX + 14, y + 37, DESC_SIZE, TEXT_MUTED, false);

        int switchW = 34;
        int switchX = cardX + cardW - 14 - switchW;
        drawSwitch(g, switchX, y + 9, switchW, 18, on);
        addRegion(Kind.TOGGLE, switchX - 4, y + 5, switchW + 8, 26,
                module, 0, 0, 0);

        String key = waitingForBind == module
                ? "..." : keyName(module.getKeyCode());
        String label = key.isEmpty() ? "BIND" : key;
        int bindW = Math.max(34, tw(label, SMALL_SIZE, true) + 14);
        int bindX = cardX + cardW - 14 - bindW;
        int bindY = y + 31;

        rounded(g, bindX, bindY, bindW, 16, 6,
                waitingForBind == module
                        ? ThemeManager.withAlpha(accent(), 0x40)
                        : surfaceColor());
        drawTextCentered(g, label, bindX + bindW / 2, bindY + 8, SMALL_SIZE,
                waitingForBind == module ? accent() : TEXT_MUTED, true);
        addRegion(Kind.BIND, bindX - 2, bindY - 2, bindW + 4, 20,
                module, 0, 0, 0);

        y += DETAIL_HEADER + 10;

        // Settings card.
        rounded(g, cardX, y, cardW, settingsHeight(module), 10, cardColor());
        drawSettings(g, module, cardX, y, cardW);

        g.disableScissor();

        drawScrollbar(g, x + w - 5, top, detailScroll, maxDetailScroll());
    }

    private static final String[] SHIELD = {
            ".#########.",
            "###########",
            "###########",
            "###########",
            "###########",
            "###########",
            ".#########.",
            ".#########.",
            "..#######..",
            "...#####...",
            "....###...."
    };

    private static final String[] SPARKLE = {
            ".....#.....",
            ".....#.....",
            "....###....",
            "...#####...",
            ".#########.",
            "###########",
            ".#########.",
            "...#####...",
            "....###....",
            ".....#.....",
            ".....#....."
    };

    private void drawBitmap(GuiGraphics g, String[] bitmap, int x, int y,
                            int color) {
        for (int row = 0; row < bitmap.length; row++) {
            for (int col = 0; col < bitmap[row].length(); col++) {
                if (bitmap[row].charAt(col) == '#') {
                    g.fill(x + col, y + row, x + col + 1, y + row + 1, color);
                }
            }
        }
    }

    private void pxLine(GuiGraphics g, int x0, int y0, int x1, int y1,
                        int color) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;

        while (true) {
            g.fill(x0, y0, x0 + 1, y0 + 1, color);
            if (x0 == x1 && y0 == y1) {
                break;
            }
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                x0 += sx;
            }
            if (e2 < dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    /** Smooth vector icons (shield, runner, eye, sparkle, grid). */
    private void drawCatIcon(GuiGraphics g, Category category, int x, int y,
                             int color) {
        VectorIcons.Kind kind = switch (category) {
            case COMBAT -> VectorIcons.Kind.SHIELD;
            case MOVEMENT -> VectorIcons.Kind.RUNNER;
            case PLAYER -> VectorIcons.Kind.EYE;
            case VISUALS -> VectorIcons.Kind.SPARKLE;
            default -> VectorIcons.Kind.GRID;
        };

        VectorIcons.draw(g, kind, x, y, 14, color);
    }

    private void drawSidebar(GuiGraphics g) {
        int x = panelX() + 8;
        int top = panelY() + 8;
        int w = SIDEBAR_WIDTH - 8;
        int h = guiHeight() - 16;

        rounded(g, x, top, w, h, 14,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x08));

        rounded(g, x + 12, top + 14, 28, 28, 9,
                ThemeManager.withAlpha(accent(), 0xE8));
        drawTextCentered(g, "P", x + 26, top + 28, 16.0f, 0xFF10131C, true);
        drawText(g, "PLAGUE", x + 48, top + 22, 11.0f, TEXT, true);
        drawText(g, "CLIENT", x + 48, top + 36, 8.0f, TEXT_MUTED, false);

        g.fill(x + 12, top + 56, x + w - 12, top + 57,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x13));
        drawText(g, "МОДУЛИ", x + 14, top + 72, 8.0f, TEXT_DIM, true);

        int rowTop = top + 82;
        int rowHeight = Math.min(30,
                Math.max(24, (h - 150) / Category.values().length));

        for (Category category : Category.values()) {
            int rowY = rowTop + category.ordinal() * rowHeight;
            int rowX = x + 7;
            int rowW = w - 14;
            int rowH = Math.min(26, rowHeight - 2);
            boolean selected = category == selectedCategory
                    && search.isBlank();

            if (selected) {
                rounded(g, rowX, rowY, rowW, rowH, 8,
                        ThemeManager.withAlpha(accent(), 0x35));
            } else if (inside(mouseGuiX, mouseGuiY, rowX, rowY, rowW, rowH)) {
                rounded(g, rowX, rowY, rowW, rowH, 8,
                        ThemeManager.withAlpha(0xFFFFFFFF, 0x0C));
            }

            drawCatIcon(g, category, rowX + 9, rowY + (rowH - 14) / 2,
                    selected ? accent() : TEXT_MUTED);

            drawText(g, category.getDisplayName(), rowX + 31,
                    rowY + rowH / 2, 9.5f,
                    selected ? TEXT : TEXT_MUTED, selected);

            long enabledCount = moduleManager.getModulesByCategory(category)
                    .stream().filter(Module::isEnabled).count();
            if (enabledCount > 0) {
                drawTextRight(g, String.valueOf(enabledCount),
                        rowX + rowW - 9, rowY + rowH / 2, 8.5f,
                        selected ? accent() : TEXT_DIM, true);
            }

            addRegion(Kind.CATEGORY, rowX, rowY, rowW, rowH,
                    category, 0, 0, 0);
        }

        // User card.
        String nick = NicknameManager.getNickname();
        if (nick == null || nick.isBlank()) {
            nick = net.minecraft.client.Minecraft.getInstance().player != null
                    ? net.minecraft.client.Minecraft.getInstance().player
                    .getName().getString()
                    : "Player";
        }

        int cardY = top + h - 46;
        rounded(g, x + 8, cardY, w - 16, 36, 10,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x0A));
        rounded(g, x + 16, cardY + 8, 20, 20, 7,
                ThemeManager.withAlpha(accent(), 0x55));
        drawTextCentered(g, nick.isEmpty() ? "?" : nick.substring(0, 1)
                        .toUpperCase(Locale.ROOT), x + 26, cardY + 18,
                10.0f, TEXT, true);
        drawText(g, fit(nick, w - 62, 9.5f, true), x + 44, cardY + 14,
                9.5f, TEXT, true);
        drawText(g, "Plague", x + 44, cardY + 26, 8.0f, TEXT_MUTED, false);
    }

    private void drawHeader(GuiGraphics g) {
        int px = panelX();
        int py = panelY();
        int pw = guiWidth();

        String crumb = search.isBlank()
                ? "Модули  /  " + selectedCategory.getDisplayName()
                : "Модули  /  Поиск";

        drawText(g, crumb, listX() + 6, py + 23, 12.0f, TEXT, true);

        int fieldW = 220;
        int fieldH = 26;
        int fieldX = px + pw - 8 - fieldW;
        int fieldY = py + 10;

        rounded(g, fieldX, fieldY, fieldW, fieldH, 9,
                searchFocused
                        ? ThemeManager.withAlpha(accent(), 0x28)
                        : ThemeManager.withAlpha(0xFFFFFFFF, 0x0C));

        boolean caret = searchFocused
                && System.currentTimeMillis() / 500L % 2L == 0L;

        drawText(g,
                search.isEmpty()
                        ? "Поиск модулей..."
                        : search + (caret ? "|" : ""),
                fieldX + 12, fieldY + fieldH / 2, LABEL_SIZE,
                search.isEmpty() ? TEXT_DIM : TEXT, false);

        if (!search.isEmpty()) {
            drawTextRight(g, String.valueOf(visibleModules().size()),
                    fieldX + fieldW - 12, fieldY + fieldH / 2, SMALL_SIZE,
                    accent(), true);
        }

        addRegion(Kind.SEARCH, fieldX, fieldY, fieldW, fieldH,
                null, 0, 0, 0);
    }

    // ------------------------------------------------------------
    // Main render
    // ------------------------------------------------------------

    private boolean blurEnabled() {
        Module theme = moduleManager.getModule("Client Theme");
        return !(theme instanceof ClientThemeModule value)
                || value.guiBlur.isEnabled();
    }

    /**
     * Minecraft already calls this exactly once per frame (and blurs only
     * once per frame), so it must never be called from render() as well.
     * Here the vanilla blur is simply switched on or off.
     */
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY,
                                 float delta) {
        if (blurEnabled()) {
            super.renderBackground(g, mouseX, mouseY, delta);
        }
    }

    @Override
    public void render(
            GuiGraphics g,
            int mouseX,
            int mouseY,
            float delta
    ) {
        long now = System.nanoTime();

        frameDt = Math.min(0.05f, Math.max(0.001f,
                (now - lastFrameNanos) / 1_000_000_000.0f));
        lastFrameNanos = now;

        mouseGuiX = (int) Math.round(toGuiX(mouseX));
        mouseGuiY = (int) Math.round(toGuiY(mouseY));

        regions.clear();
        ensureSelection();
        updateScroll();

        int dimAlpha = Math.round(ThemeManager.backgroundDimming() * 255.0f);
        g.fill(0, 0, width, height, (dimAlpha << 24) | 0x00080B16);

        Matrix3x2fStack pose = g.pose();

        pose.pushMatrix();

        float scale = visualScale();

        try {
            pose.translate(width / 2.0f, height / 2.0f);
            pose.scale(scale, scale);
            pose.translate(-width / 2.0f, -height / 2.0f);

            int px = panelX();
            int py = panelY();
            int pw = guiWidth();
            int ph = guiHeight();

            rounded(g, px, py, pw, ph, 19, borderColor());
            rounded(g, px + 1, py + 1, pw - 2, ph - 2, 18, panelColor());

            drawSidebar(g);
            drawHeader(g);
            drawList(g);
            drawDetail(g);

            drawTextRight(g, "ESC  close", px + pw - 18,
                    py + ph - 5, 8.0f, TEXT_DIM, false);

            if (waitingForBind != null) {
                String hint = "Press a key for "
                        + waitingForBind.getName()
                        + "  -  ESC clears";

                int hintWidth = tw(hint, LABEL_SIZE, false) + 24;
                int hintY = Math.max(4, panelY() - 26);

                rounded(g, (width - hintWidth) / 2, hintY, hintWidth, 20,
                        7, 0xEE111628);
                drawTextCentered(g, hint, width / 2, hintY + 10,
                        LABEL_SIZE, TEXT, false);
            }

        } finally {
            pose.popMatrix();
        }

        super.render(g, mouseX, mouseY, delta);
    }

    // ------------------------------------------------------------
    // Interaction
    // ------------------------------------------------------------

    private void toggleExpanded(Module module) {
        if (expandedModules.add(module)) {
            return;
        }

        expandedModules.remove(module);

        for (Setting<?> setting : module.getSettings()) {
            if (setting instanceof ModeSetting mode) {
                openedModes.remove(mode);

            } else if (setting instanceof ColorSetting color) {
                openedColors.remove(color);
            }
        }
    }

    private void setSliderFromMouse(
            SliderSetting slider,
            double mouseX,
            int trackX,
            int trackW
    ) {
        if (slider == null || trackW <= 0) {
            return;
        }

        double ratio = clamp(
                (mouseX - trackX) / trackW,
                0.0,
                1.0
        );

        slider.setValue(
                slider.getMinimum()
                        + ratio * (slider.getMaximum() - slider.getMinimum())
        );
    }

    private void setColorChannelFromMouse(
            ColorSetting setting,
            double mouseX,
            int trackX,
            int trackW,
            int shift
    ) {
        if (setting == null || trackW <= 0) {
            return;
        }

        double ratio = clamp(
                (mouseX - trackX) / trackW,
                0.0,
                1.0
        );

        int value = (int) Math.round(ratio * 255.0);

        int mask = 0xFF << shift;

        setting.setColor(
                (setting.getColor() & ~mask) | ((value & 255) << shift)
        );
    }

    private boolean handleRegion(
            Region region,
            double mx,
            int button
    ) {
        boolean left = button == GLFW.GLFW_MOUSE_BUTTON_LEFT;
        boolean right = button == GLFW.GLFW_MOUSE_BUTTON_RIGHT;
        boolean middle = button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE;

        switch (region.kind()) {
            case CATEGORY -> {
                if (left) {
                    selectedCategory = (Category) region.target();
                    search = "";
                    searchFocused = false;
                    selectedModule = null;
                    listScrollTarget = 0.0;
                    listScroll = 0.0;
                }
                return true;
            }

            case SEARCH -> {
                if (left) {
                    searchFocused = true;
                }
                return true;
            }

            case TOGGLE -> {
                if (left) {
                    ((Module) region.target()).toggle();
                }
                return true;
            }

            case MODULE -> {
                Module module = (Module) region.target();

                if (left) {
                    selectedModule = module;
                    detailScrollTarget = 0.0;
                    detailScroll = 0.0;

                } else if (right) {
                    module.toggle();

                } else if (middle) {
                    waitingForBind = module;
                }

                return true;
            }

            case BIND -> {
                if (left) {
                    waitingForBind = (Module) region.target();
                }

                return true;
            }

            case BOOLEAN -> {
                if (left) {
                    ((BooleanSetting) region.target()).toggle();
                }

                return true;
            }

            case MODE_HEADER -> {
                ModeSetting mode = (ModeSetting) region.target();

                if (left) {
                    if (!openedModes.add(mode)) {
                        openedModes.remove(mode);
                    }

                } else if (right) {
                    mode.nextMode();
                }

                return true;
            }

            case MODE_OPTION -> {
                ModeSetting mode = (ModeSetting) region.target();

                if (left) {
                    mode.setValue(mode.getModes().get(region.index()));
                    openedModes.remove(mode);
                }

                return true;
            }

            case SLIDER -> {
                if (left) {
                    SliderSetting slider = (SliderSetting) region.target();

                    draggingSlider = slider;
                    draggingSliderX = region.trackX();
                    draggingSliderWidth = region.trackW();

                    setSliderFromMouse(
                            slider,
                            mx,
                            region.trackX(),
                            region.trackW()
                    );
                }

                return true;
            }

            case COLOR_HEADER -> {
                ColorSetting color = (ColorSetting) region.target();

                if (left) {
                    if (!openedColors.add(color)) {
                        openedColors.remove(color);
                    }
                }

                return true;
            }

            case COLOR_CHANNEL -> {
                if (left) {
                    ColorSetting color = (ColorSetting) region.target();

                    draggingColor = color;
                    draggingColorShift = RGB_SHIFTS[region.index()];
                    draggingColorX = region.trackX();
                    draggingColorWidth = region.trackW();

                    setColorChannelFromMouse(
                            color,
                            mx,
                            region.trackX(),
                            region.trackW(),
                            draggingColorShift
                    );
                }

                return true;
            }
            case COLOR_PRESET -> {
                if (left) {
                    ((ColorSetting) region.target())
                            .setColor(COLOR_PRESETS[region.index()]);
                }

                return true;
            }
        }

        return false;
    }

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

        // A click anywhere else drops the search focus.
        searchFocused = false;

        for (int i = regions.size() - 1; i >= 0; i--) {
            Region region = regions.get(i);

            if (!region.contains(mx, my)) {
                continue;
            }

            boolean global = region.kind() == Kind.CATEGORY
                    || region.kind() == Kind.SEARCH;

            if (!global && (my < contentTop() || my > contentBottom())) {
                continue;
            }

            if (handleRegion(region, mx, click.button())) {
                return true;
            }
        }

        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(
            MouseButtonEvent click,
            double offsetX,
            double offsetY
    ) {
        if (draggingColor != null
                && click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            setColorChannelFromMouse(
                    draggingColor,
                    toGuiX(click.x()),
                    draggingColorX,
                    draggingColorWidth,
                    draggingColorShift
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

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (draggingColor != null) {
            draggingColor = null;
            return true;
        }

        if (draggingSlider != null) {
            draggingSlider = null;
            return true;
        }

        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(
            double mouseX,
            double mouseY,
            double horizontalAmount,
            double verticalAmount
    ) {
        double mx = toGuiX(mouseX);
        double my = toGuiY(mouseY);

        if (inside(mx, my, listX(), contentTop(), LIST_WIDTH,
                viewportHeight())) {
            listScrollTarget = clamp(listScrollTarget - verticalAmount * 30.0,
                    0.0, maxListScroll());
            return true;
        }

        if (inside(mx, my, detailX(), contentTop(), detailWidth(),
                viewportHeight())) {
            detailScrollTarget = clamp(
                    detailScrollTarget - verticalAmount * 30.0,
                    0.0, maxDetailScroll());
            return true;
        }

        return super.mouseScrolled(
                mouseX,
                mouseY,
                horizontalAmount,
                verticalAmount
        );
    }

    private static char typedChar(int key) {
        if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z) {
            return (char) ('a' + (key - GLFW.GLFW_KEY_A));
        }
        if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9) {
            return (char) ('0' + (key - GLFW.GLFW_KEY_0));
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            return ' ';
        }
        if (key == GLFW.GLFW_KEY_MINUS) {
            return '-';
        }
        return 0;
    }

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

        if (searchFocused) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (search.isEmpty()) {
                    searchFocused = false;
                } else {
                    search = "";
                }
            } else if (key == GLFW.GLFW_KEY_ENTER) {
                searchFocused = false;
            } else if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!search.isEmpty()) {
                    search = search.substring(0, search.length() - 1);
                }
            } else {
                char typed = typedChar(key);
                if (typed != 0 && search.length() < 24) {
                    search += typed;
                }
            }

            listScrollTarget = 0.0;
            listScroll = 0.0;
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
        searchFocused = false;

        draggingSlider = null;
        draggingColor = null;

        // Save settings every time the GUI is closed.
        ConfigManager.save(moduleManager);

        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public boolean isWaitingForBind() {
        return waitingForBind != null;
    }
}