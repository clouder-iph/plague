package amnyam.plaguev2.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * AutoSell menu: the custom items of the server with a price field each.
 * "Продать" runs /ah sellgui <price> and moves the item into the menu.
 */
public final class AutoSellScreen extends Screen {

    private static final int TEXT = 0xFFF0F3FA;
    private static final int MUTED = 0xFF8E98AE;
    private static final int PANEL_WIDTH = 440;
    private static final int ROW_HEIGHT = 38;

    private enum Kind {
        TAB,
        PRICE,
        SELL
    }

    private record Hit(Kind kind, int x, int y, int w, int h, Object target) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private final AutoSell.Group[] groups = AutoSell.Group.values();

    private int groupIndex;
    private double scroll;
    private double scrollTarget;

    private AutoSell.Entry editing;
    private String editText = "";

    private String status = "";
    private long statusUntil;

    public AutoSellScreen() {
        super(Component.literal("AutoSell"));
    }

    // ------------------------------------------------------------
    // Layout helpers
    // ------------------------------------------------------------

    private int panelHeight() {
        return Math.min(420, Math.round(height * 0.88f));
    }

    private int panelX() {
        return (width - PANEL_WIDTH) / 2;
    }

    private int panelY() {
        return (height - panelHeight()) / 2;
    }

    private int listTop() {
        return panelY() + 74;
    }

    private int listBottom() {
        return panelY() + panelHeight() - 30;
    }

    private List<AutoSell.Entry> entries() {
        return AutoSell.entries(groups[groupIndex]);
    }

    private double maxScroll() {
        return Math.max(0.0, entries().size() * ROW_HEIGHT + 4
                - (listBottom() - listTop()));
    }

    private void text(GuiGraphics g, String text, int x, int centerY,
                      float size, int color, boolean bold) {
        SystemFontRenderer.draw(g, text, x,
                centerY - Math.round(size * 0.35f) - 1, size, color, bold);
    }

    private int textWidth(String text, float size, boolean bold) {
        return SystemFontRenderer.width(text, size, bold);
    }

    private String fit(String text, int maxWidth, float size, boolean bold) {
        if (textWidth(text, size, bold) <= maxWidth) {
            return text;
        }
        String result = text;
        while (!result.isEmpty()
                && textWidth(result + "…", size, bold) > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }
        return result + "…";
    }

    private static String format(long value) {
        return String.format(Locale.US, "%,d", value).replace(',', ' ');
    }

    private void setStatus(String text) {
        status = text;
        statusUntil = System.currentTimeMillis() + 4000L;
    }

    // ------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        hits.clear();

        scrollTarget = Math.max(0.0, Math.min(scrollTarget, maxScroll()));
        scroll += (scrollTarget - scroll) * 0.35;
        if (Math.abs(scrollTarget - scroll) < 0.3) {
            scroll = scrollTarget;
        }

        int px = panelX();
        int py = panelY();
        int ph = panelHeight();
        int accent = ThemeManager.accent();

        RenderUtils.rounded(g, px - 2, py - 2, PANEL_WIDTH + 4, ph + 4, 18,
                ThemeManager.withAlpha(0xFF000000, 0x28));
        RenderUtils.rounded(g, px, py, PANEL_WIDTH, ph, 16,
                ThemeManager.mix(0xFF2A2D36, accent, 0.28f));
        RenderUtils.rounded(g, px + 1, py + 1, PANEL_WIDTH - 2, ph - 2, 15,
                ThemeManager.withAlpha(0xFF12141B, 0xEE));
        RenderUtils.rounded(g, px + 18, py, PANEL_WIDTH - 36, 2, 1,
                ThemeManager.withAlpha(accent, 0xC8));

        text(g, "AutoSell", px + 18, py + 22, 13.0f, TEXT, true);
        String hint = "/ah sellgui <цена>";
        text(g, hint, px + PANEL_WIDTH - 18 - textWidth(hint, 9.0f, false),
                py + 22, 9.0f, MUTED, false);

        // Tabs
        int tabX = px + 14;
        for (int i = 0; i < groups.length; i++) {
            String title = groups[i].title();
            int tabW = textWidth(title, 9.5f, i == groupIndex) + 24;
            boolean selected = i == groupIndex;

            RenderUtils.rounded(g, tabX, py + 40, tabW, 22, 9, selected
                    ? ThemeManager.withAlpha(accent, 0x38)
                    : ThemeManager.withAlpha(0xFFFFFFFF, 0x0C));
            text(g, title, tabX + 12, py + 51, 9.5f,
                    selected ? accent : MUTED, selected);

            hits.add(new Hit(Kind.TAB, tabX, py + 40, tabW, 22, i));
            tabX += tabW + 6;
        }

        g.fill(px + 12, py + 68, px + PANEL_WIDTH - 12, py + 69,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x14));

        // Rows
        int top = listTop();
        int bottom = listBottom();
        g.enableScissor(px, top, px + PANEL_WIDTH, bottom);

        List<AutoSell.Entry> entries = entries();
        for (int i = 0; i < entries.size(); i++) {
            int rowY = top + 4 + i * ROW_HEIGHT - (int) Math.round(scroll);
            if (rowY + ROW_HEIGHT < top || rowY > bottom) {
                continue;
            }
            drawRow(g, entries.get(i), px + 10, rowY, PANEL_WIDTH - 20, accent);
        }

        g.disableScissor();

        // Status line
        boolean showStatus = !status.isEmpty()
                && System.currentTimeMillis() < statusUntil;
        text(g, showStatus ? status
                        : "Цена сохраняется. Предмет берётся из инвентаря.",
                px + 18, py + ph - 14, 9.0f, showStatus ? accent : MUTED, false);

        super.render(g, mouseX, mouseY, delta);
    }

    private void drawRow(GuiGraphics g, AutoSell.Entry entry, int x, int y,
                         int w, int accent) {
        int count = minecraft.player == null ? 0 : AutoSell.count(minecraft.player, entry);
        long price = AutoSell.price(entry);
        boolean isEditing = entry == editing;

        RenderUtils.rounded(g, x, y, w, ROW_HEIGHT - 4, 10,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x0A));

        RenderUtils.rounded(g, x + 8, y + 7, 22, 22, 7,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x10));
        g.renderItem(new ItemStack(entry.icon()), x + 11, y + 10);

        int sellW = 76;
        int priceW = 120;
        int sellX = x + w - 10 - sellW;
        int priceX = sellX - 8 - priceW;

        text(g, fit(entry.name(), priceX - x - 52, 10.5f, true), x + 40, y + 12,
                10.5f, TEXT, true);
        text(g, count > 0 ? "в инвентаре: " + count : "нет в инвентаре",
                x + 40, y + 25, 8.5f, count > 0 ? accent : MUTED, false);

        // Price box
        RenderUtils.rounded(g, priceX, y + 5, priceW, 24, 8, isEditing
                ? ThemeManager.withAlpha(accent, 0x2C)
                : ThemeManager.withAlpha(0xFFFFFFFF, 0x0E));
        String shown;
        int shownColor;
        if (isEditing) {
            boolean caret = System.currentTimeMillis() / 500L % 2L == 0L;
            shown = (editText.isEmpty() ? "" : format(parse(editText)))
                    + (caret ? "|" : "");
            shownColor = TEXT;
        } else if (price > 0L) {
            shown = "$" + format(price);
            shownColor = TEXT;
        } else {
            shown = "Цена";
            shownColor = MUTED;
        }
        text(g, fit(shown, priceW - 20, 10.0f, false), priceX + 10, y + 17,
                10.0f, shownColor, false);
        hits.add(new Hit(Kind.PRICE, priceX, y + 5, priceW, 24, entry));

        // Sell button
        boolean canSell = count > 0 && (price > 0L || (isEditing && !editText.isEmpty()));
        RenderUtils.rounded(g, sellX, y + 5, sellW, 24, 8, canSell
                ? ThemeManager.withAlpha(accent, 0xC0)
                : ThemeManager.withAlpha(0xFFFFFFFF, 0x0C));
        String label = "Продать";
        text(g, label, sellX + (sellW - textWidth(label, 10.0f, true)) / 2, y + 17,
                10.0f, canSell ? 0xFF10131C : MUTED, true);
        hits.add(new Hit(Kind.SELL, sellX, y + 5, sellW, 24, entry));
    }

    // ------------------------------------------------------------
    // Input
    // ------------------------------------------------------------

    private static long parse(String digits) {
        if (digits.isEmpty()) {
            return 0L;
        }
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    private void commitEdit() {
        if (editing != null) {
            AutoSell.setPrice(editing, parse(editText));
            editing = null;
            editText = "";
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        double mx = click.x();
        double my = click.y();

        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (!hit.contains(mx, my)) {
                continue;
            }
            // Rows are clipped by the list area.
            if (hit.kind() != Kind.TAB && (my < listTop() || my > listBottom())) {
                continue;
            }

            switch (hit.kind()) {
                case TAB -> {
                    commitEdit();
                    groupIndex = (Integer) hit.target();
                    scroll = 0.0;
                    scrollTarget = 0.0;
                }

                case PRICE -> {
                    AutoSell.Entry entry = (AutoSell.Entry) hit.target();
                    if (editing != entry) {
                        commitEdit();
                        editing = entry;
                        long current = AutoSell.price(entry);
                        editText = current > 0L ? Long.toString(current) : "";
                    }
                }

                case SELL -> {
                    AutoSell.Entry entry = (AutoSell.Entry) hit.target();
                    if (editing == entry) {
                        commitEdit();
                    }
                    String error = AutoSell.sell(minecraft, entry, AutoSell.price(entry));
                    if (error != null) {
                        setStatus(entry.name() + ": " + error);
                    }
                }
            }
            return true;
        }

        commitEdit();
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY,
                                 double horizontalAmount, double verticalAmount) {
        scrollTarget = Math.max(0.0, Math.min(scrollTarget - verticalAmount * 34.0,
                maxScroll()));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();

        if (editing != null) {
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9
                    && editText.length() < 12) {
                editText += (char) ('0' + (key - GLFW.GLFW_KEY_0));
            } else if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9
                    && editText.length() < 12) {
                editText += (char) ('0' + (key - GLFW.GLFW_KEY_KP_0));
            } else if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!editText.isEmpty()) {
                    editText = editText.substring(0, editText.length() - 1);
                }
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER
                    || key == GLFW.GLFW_KEY_ESCAPE) {
                commitEdit();
            }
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
        commitEdit();
        super.onClose();
    }
}