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

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** All categories open side by side, in the style of the new HUD. */
public final class ClickGui4Screen extends Screen {

    private static final int COLUMN = 112;
    private static final int GAP = 6;
    private static final int[] COLORS = {0xFF8B8DFF, 0xFF43D6A0, 0xFFFF6B81, 0xFFF2C94C,
            0xFF4FA8FF, 0xFFFF8A3D, 0xFFB96BFF, 0xFFFFFFFF, 0xFF17181D, 0xFF101725};
    private static final Set<String> EXPANDED = new HashSet<>();
    private static final Map<Category, Double> SCROLL = new EnumMap<>(Category.class);

    /** Clickable area; the action gets the mouse button and the mouse x. */
    private record Region(double x, double y, double w, double h,
                          BiConsumer<Integer, Double> action, SliderSetting slider) {
    }

    private final List<Region> regions = new ArrayList<>();
    private Module binding;
    private Region dragging;
    private String search = "";
    private float scale = 1.0f;
    private Category draggedColumn;
    private int grabX, grabY;
    private static final Map<Category, int[]> POSITIONS = new EnumMap<>(Category.class);
    private static boolean loaded;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("plaguev2_clickgui.properties");
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Properties saved = new Properties();
        try (InputStream in = Files.newInputStream(file())) {
            saved.load(in);
            for (Category category : Category.values()) {
                String value = saved.getProperty(category.name());
                if (value != null) {
                    String[] parts = value.split(",");
                    POSITIONS.put(category,
                            new int[] {Integer.parseInt(parts[0]), Integer.parseInt(parts[1])});
                }
            }
        } catch (Exception ignored) {
            // nothing saved yet
        }
    }

    private static void save() {
        Properties saved = new Properties();
        POSITIONS.forEach((category, at) -> saved.setProperty(category.name(), at[0] + "," + at[1]));
        try (OutputStream out = Files.newOutputStream(file())) {
            saved.store(out, "ClickGUI columns");
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }

    private int[] position(Category category, int screenW) {
        load();
        int[] at = POSITIONS.computeIfAbsent(category, key -> new int[] {
                (screenW - columnsWidth()) / 2 + key.ordinal() * (COLUMN + GAP), 10});
        at[0] = Math.max(0, Math.min(at[0], screenW - COLUMN));
        at[1] = Math.max(0, Math.min(at[1], (int) (height / scale) - 24));
        return at;
    }

    private static boolean blur() {
        return !(ModuleManager.getInstance().getModule("Client Theme")
                instanceof ClientThemeModule theme) || theme.guiBlur.isEnabled();
    }

    /** Called by the game once per frame; only switches the vanilla blur. */
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (blur()) {
            super.renderBackground(g, mouseX, mouseY, delta);
        }
    }

    public ClickGui4Screen() {
        super(Component.literal("Plague"));
    }

    private int columnsWidth() {
        return Category.values().length * (COLUMN + GAP) - GAP;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, (int) (ThemeManager.backgroundDimming() * 255.0f) << 24);
        NeoStyle.menu = true;
        scale = Math.min(1.0f, (width - 12.0f) / columnsWidth())
                * Math.min(1.05f, ThemeManager.guiScale());
        regions.clear();
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(scale, scale);
        int screenW = (int) (width / scale), screenH = (int) (height / scale);
        for (Category category : Category.values()) {
            int[] at = position(category, screenW);
            column(g, category, at[0], at[1], screenH);
        }
        String hint = binding != null ? "Клавиша для " + binding.getName() + " (Esc: убрать)"
                : search.isEmpty() ? "Печатай для поиска" : "Поиск: " + search;
        int w = NeoStyle.width(hint, 8.5f, false) + 24;
        NeoStyle.card(g, (screenW - w) / 2, screenH - 24, w, 17);
        NeoStyle.text(g, hint, (screenW - w) / 2 + 12, screenH - 15, 8.5f,
                search.isEmpty() && binding == null ? NeoStyle.MUTED : NeoStyle.TEXT, false);
        pose.popMatrix();
        NeoStyle.menu = false;
    }

    private static VectorIcons.Kind icon(Category category) {
        return switch (category) {
            case COMBAT -> VectorIcons.Kind.SWORDS;
            case MOVEMENT -> VectorIcons.Kind.RUNNER;
            case VISUALS -> VectorIcons.Kind.EYE;
            case PLAYER -> VectorIcons.Kind.USER;
            default -> VectorIcons.Kind.GRID;
        };
    }

    private List<Module> modules(Category category) {
        List<Module> list = new ArrayList<>();
        for (Module module : ModuleManager.getInstance().getModulesByCategory(category)) {
            if (module.getName().toLowerCase(Locale.ROOT).contains(search)) {
                list.add(module);
            }
        }
        return list;
    }

    private static int settingHeight(Setting<?> setting) {
        return setting instanceof SliderSetting ? 19 : 13;
    }

    private static int height(Module module) {
        int h = 15;
        if (EXPANDED.contains(module.getName())) {
            for (Setting<?> setting : module.getSettings()) {
                h += settingHeight(setting);
            }
            h += 4;
        }
        return h;
    }

    private void column(GuiGraphics g, Category category, int x, int headerY, int screenH) {
        NeoStyle.card(g, x, headerY, COLUMN, 19);
        NeoStyle.icon(g, icon(category), x + 8, headerY + 10, 9, NeoStyle.accent());
        NeoStyle.text(g, category.getDisplayName(), x + 22, headerY + 10, 9.0f, NeoStyle.TEXT, true);
        List<Module> list = modules(category);
        NeoStyle.text(g, String.valueOf(list.size()), x + COLUMN - 14, headerY + 10, 8.0f,
                NeoStyle.MUTED, false);
        // The header is the handle of the column.
        regions.add(new Region(x, headerY, COLUMN, 19, (button, mx) -> draggedColumn = category,
                null));
        if (list.isEmpty()) {
            return;
        }
        int content = 8;
        for (Module module : list) {
            content += height(module);
        }
        int top = headerY + 22;
        int visible = Math.max(20, Math.min(content, screenH - top - 30));
        double scroll = Math.max(0.0, Math.min(SCROLL.getOrDefault(category, 0.0), content - visible));
        SCROLL.put(category, scroll);
        NeoStyle.card(g, x, top, COLUMN, visible);
        g.enableScissor(x, top + 2, x + COLUMN, top + visible - 2);
        int y = top + 4 - (int) scroll;
        for (Module module : list) {
            int h = height(module);
            if (y + h > top && y < top + visible) {
                module(g, module, x + 4, y, COLUMN - 8, top, top + visible);
            }
            y += h;
        }
        g.disableScissor();
    }

    /** Registers a region, clipped to the visible part of the column. */
    private void region(int x, int y, int w, int h, int top, int bottom,
                        BiConsumer<Integer, Double> action, SliderSetting slider) {
        int from = Math.max(y, top), to = Math.min(y + h, bottom);
        if (to > from) {
            regions.add(new Region(x, from, w, to - from, action, slider));
        }
    }

    private void module(GuiGraphics g, Module module, int x, int y, int w, int top, int bottom) {
        boolean on = module.isEnabled();
        if (on) {
            NeoStyle.chip(g, x, y, w, 14);
            RenderUtils.rounded(g, x + 4, y + 5, 4, 4, 2, NeoStyle.accent());
        }
        NeoStyle.text(g, NeoStyle.fit(module.getName(), w - 30, 8.5f), x + (on ? 12 : 6), y + 7,
                8.5f, on ? NeoStyle.TEXT : NeoStyle.MUTED, on);
        String key = binding == module ? "…" : NeoHud.keyName(module.getKeyCode());
        if (!key.isEmpty()) {
            NeoStyle.text(g, key, x + w - 8 - NeoStyle.width(key, 7.0f, true), y + 7, 7.0f,
                    NeoStyle.accent(), true);
        } else if (!module.getSettings().isEmpty()) {
            NeoStyle.text(g, EXPANDED.contains(module.getName()) ? "−" : "+", x + w - 9, y + 7,
                    8.5f, 0xFF5E6069, false);
        }
        region(x, y, w, 14, top, bottom, (button, mx) -> {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                module.toggle();
            } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                if (!EXPANDED.remove(module.getName())) {
                    EXPANDED.add(module.getName());
                }
            } else {
                binding = module;
            }
        }, null);
        if (!EXPANDED.contains(module.getName())) {
            return;
        }
        int rowY = y + 16;
        for (Setting<?> setting : module.getSettings()) {
            setting(g, setting, x + 4, rowY, w - 8, top, bottom);
            rowY += settingHeight(setting);
        }
    }

    private void setting(GuiGraphics g, Setting<?> setting, int x, int y, int w, int top,
                         int bottom) {
        String name = NeoStyle.fit(setting.getName(), w - 30, 7.5f);
        NeoStyle.text(g, name, x + 2, y + 6, 7.5f, 0xFFC4C6CE, false);
        if (setting instanceof BooleanSetting flag) {
            RenderUtils.rounded(g, x + w - 17, y + 2, 16, 8, 4,
                    flag.isEnabled() ? NeoStyle.accent() : NeoStyle.CHIP);
            RenderUtils.rounded(g, x + w - (flag.isEnabled() ? 8 : 16), y + 3, 6, 6, 3, 0xFFFFFFFF);
            region(x, y, w, 12, top, bottom, (button, mx) -> flag.toggle(), null);
        } else if (setting instanceof SliderSetting slider) {
            double value = slider.getValue();
            String text = value == Math.rint(value) ? String.valueOf((long) value)
                    : String.format(Locale.ROOT, "%.2f", value);
            NeoStyle.text(g, text, x + w - 2 - NeoStyle.width(text, 7.5f, true), y + 6, 7.5f,
                    NeoStyle.TEXT, true);
            double ratio = (value - slider.getMinimum())
                    / (slider.getMaximum() - slider.getMinimum());
            RenderUtils.rounded(g, x + 2, y + 13, w - 4, 3, 1, NeoStyle.CHIP);
            RenderUtils.rounded(g, x + 2, y + 13, Math.max(3, (int) ((w - 4) * ratio)), 3, 1,
                    NeoStyle.accent());
            region(x, y + 9, w, 10, top, bottom, (button, mx) -> slide(slider, x + 2, w - 4, mx),
                    slider);
        } else if (setting instanceof ModeSetting mode) {
            String value = NeoStyle.fit(mode.getValue(), w - 30, 7.5f);
            NeoStyle.text(g, value, x + w - 2 - NeoStyle.width(value, 7.5f, true), y + 6, 7.5f,
                    NeoStyle.accent(), true);
            region(x, y, w, 12, top, bottom, (button, mx) -> {
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    mode.previousMode();
                } else {
                    mode.nextMode();
                }
            }, null);
        } else if (setting instanceof ColorSetting color) {
            RenderUtils.rounded(g, x + w - 17, y + 2, 16, 8, 3, 0xFF000000 | color.getColor());
            region(x, y, w, 12, top, bottom, (button, mx) -> {
                int index = 0;
                for (int i = 0; i < COLORS.length; i++) {
                    if (COLORS[i] == color.getColor()) {
                        index = i + 1;
                    }
                }
                color.setColor(COLORS[index % COLORS.length]);
            }, null);
        }
    }

    private static void slide(SliderSetting slider, int x, int w, double mouseX) {
        double ratio = Math.max(0.0, Math.min(1.0, (mouseX - x) / w));
        slider.setValue(slider.getMinimum()
                + ratio * (slider.getMaximum() - slider.getMinimum()));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (binding != null) {
            binding.setKeyCode(Module.MOUSE_BIND_BASE + click.button());
            binding = null;
            return true;
        }
        double mx = click.x() / scale, my = click.y() / scale;
        for (int i = regions.size() - 1; i >= 0; i--) {
            Region r = regions.get(i);
            if (mx >= r.x() && mx < r.x() + r.w() && my >= r.y() && my < r.y() + r.h()) {
                dragging = r.slider() == null ? null : r;
                draggedColumn = null;
                r.action().accept(click.button(), mx);
                if (draggedColumn != null) {
                    int[] at = position(draggedColumn, (int) (width / scale));
                    grabX = (int) mx - at[0];
                    grabY = (int) my - at[1];
                }
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (draggedColumn != null) {
            int[] at = position(draggedColumn, (int) (width / scale));
            at[0] = (int) (click.x() / scale) - grabX;
            at[1] = (int) (click.y() / scale) - grabY;
        }
        if (dragging != null) {
            dragging.action().accept(click.button(), click.x() / scale);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        dragging = null;
        if (draggedColumn != null) {
            draggedColumn = null;
            save();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        for (Category category : Category.values()) {
            int[] at = position(category, (int) (width / scale));
            double mx = mouseX / scale;
            if (mx >= at[0] && mx < at[0] + COLUMN && mouseY / scale >= at[1]) {
                SCROLL.put(category, SCROLL.getOrDefault(category, 0.0) - vertical * 20.0);
                break;
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (binding != null) {
            boolean clear = key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE;
            binding.setKeyCode(clear ? GLFW.GLFW_KEY_UNKNOWN : key);
            binding = null;
        } else if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_RIGHT_SHIFT) {
            onClose();
        } else if (key == GLFW.GLFW_KEY_BACKSPACE && !search.isEmpty()) {
            search = search.substring(0, search.length() - 1);
        } else if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z && search.length() < 16) {
            search += (char) ('a' + key - GLFW.GLFW_KEY_A);
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}