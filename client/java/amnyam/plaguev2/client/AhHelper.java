package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AhHelperModule;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemLore;

import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Reads the price from the tooltip of every item in the open container.
 * Mode "Окно": the cheapest lots in a draggable side panel (click = buy).
 * Mode "Подсветка": the cheapest lots are outlined right in the menu.
 * Only the open page is known to the client.
 */
public final class AhHelper {

    private static final int TEXT = 0xFFF0F3FA;
    private static final int MUTED = 0xFF8E98AE;
    private static final int GOOD = 0xFF43D6A0;

    private static final int WIDTH = 214;
    private static final int ROW = 28;
    private static final int HEADER = 26;

    private record Lot(
            ItemStack stack,
            String name,
            int count,
            long price,
            String seller,
            int slot,
            int menuSlot
    ) {
        long unitPrice() {
            return price / Math.max(1, count);
        }
    }

    private static boolean registered;
    private static final java.util.Map<String, Long> hidden = new java.util.HashMap<>();

    private static String key(Lot lot) {
        return lot.name() + "|" + lot.price() + "|" + lot.seller() + "|" + lot.count();
    }

    private static Screen scannedScreen;
    private static long lastScan;
    private static List<Lot> cache = List.of();
    private static int scannedSlots;
    private static List<String> sample = List.of();

    // Mouse handling for the window (polled, no event API needed).
    private static boolean wasDown;
    private static boolean dragging;
    private static double dragOffsetX;
    private static double dragOffsetY;

    private AhHelper() {
    }

    public static void register() {
        if (registered) {
            return;
        }

        registered = true;

        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                .register(AhHelper::searchKey);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof AbstractContainerScreen<?>) {
                dragging = false;
                wasDown = GLFW.glfwGetMouseButton(client.getWindow().handle(),
                        GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
                ScreenEvents.afterRender(screen).register(AhHelper::render);
            }
        });
    }

    private static boolean searchDown;

    /** "/ah search <item in hand>" on the chosen key. */
    private static void searchKey(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("AhHelper");
        if (!(found instanceof AhHelperModule module) || !module.isEnabled()
                || client.player == null || client.screen != null) {
            searchDown = false;
            return;
        }
        String key = module.searchKey.getValue();
        boolean down = !key.equals("Нет") && org.lwjgl.glfw.GLFW.glfwGetKey(
                client.getWindow().handle(),
                org.lwjgl.glfw.GLFW.GLFW_KEY_A + key.charAt(0) - 'A')
                == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        if (down && !searchDown && !client.player.getMainHandItem().isEmpty()) {
            // Server items look like "[*] Name": the marker is not searchable.
            String name = clean(client.player.getMainHandItem().getHoverName().getString())
                    .replaceAll("\\[[^\\]]{0,6}\\]", "").trim();
            client.player.connection.sendCommand("ah search " + name);
        }
        searchDown = down;
    }

    // ------------------------------------------------------------
    // Scanning
    // ------------------------------------------------------------

    private static List<Lot> scan(Minecraft client, AbstractContainerScreen<?> screen) {
        List<Lot> lots = new ArrayList<>();
        Item.TooltipContext context = Item.TooltipContext.of(client.level);
        scannedSlots = 0;
        sample = List.of();

        List<Slot> slots = screen.getMenu().slots;
        for (int index = 0; index < slots.size(); index++) {
            Slot slot = slots.get(index);

            if (slot.container == client.player.getInventory()) {
                continue;
            }

            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) {
                continue;
            }
            scannedSlots++;

            // Tooltip lines plus the raw lore, in case one of them is filtered.
            List<String> texts = new ArrayList<>();
            for (Component component : stack.getTooltipLines(
                    context, client.player, TooltipFlag.NORMAL)) {
                texts.add(clean(component.getString()));
            }
            ItemLore lore = stack.get(DataComponents.LORE);
            if (lore != null) {
                for (Component component : lore.lines()) {
                    texts.add(clean(component.getString()));
                }
            }

            long price = findPrice(texts);
            String seller = findSeller(texts);

            if (sample.isEmpty()) {
                sample = texts.size() > 6 ? new ArrayList<>(texts.subList(0, 6)) : texts;
            }

            if (price > 0L) {
                lots.add(new Lot(
                        stack,
                        // The server's star glyph is missing in the client font (shown as a box).
                        clean(stack.getHoverName().getString())
                                .replaceFirst("^\\s*\\[[^\\p{L}\\p{N}$\\]]{1,3}\\]\\s*", ""),
                        Math.max(1, stack.getCount()),
                        price,
                        seller,
                        slot.getContainerSlot(),
                        index
                ));
            }
        }

        return lots;
    }

    /** Removes legacy color codes and invisible characters. */
    static String clean(String text) {
        return text.replaceAll("\u00a7.", "")
                .replaceAll("[\\p{Cf}\\p{Co}]", "");
    }

    static long findPrice(List<String> texts) {
        for (String text : texts) {
            String lower = text.toLowerCase(Locale.ROOT);
            int index = keywordEnd(lower, "цена", "price", "стоимость", "cost");
            if (index >= 0) {
                long value = parseNumber(text.substring(index));
                if (value > 0L) {
                    return value;
                }
            }
        }
        for (String text : texts) {
            for (int i = text.indexOf('$'); i >= 0; i = text.indexOf('$', i + 1)) {
                int next = i + 1;
                while (next < text.length() && text.charAt(next) == ' ') {
                    next++;
                }
                if (next < text.length() && Character.isDigit(text.charAt(next))) {
                    long value = parseNumber(text.substring(next));
                    if (value > 0L) {
                        return value;
                    }
                }
            }
        }
        return -1L;
    }

    private static String findSeller(List<String> texts) {
        for (String text : texts) {
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.contains("продавец") || lower.contains("seller")) {
                int colon = text.indexOf(':');
                if (colon >= 0) {
                    return text.substring(colon + 1).trim();
                }
            }
        }
        return "";
    }

    private static int keywordEnd(String lower, String... keywords) {
        for (String keyword : keywords) {
            int index = lower.indexOf(keyword);
            if (index >= 0) {
                return index + keyword.length();
            }
        }

        return -1;
    }

    /** First number in the text; separators like , . space and $ are skipped. */
    private static long parseNumber(String text) {
        StringBuilder digits = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);

            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else if (digits.length() > 0
                    && (c == ',' || c == '.' || c == ' ' || c == '\u00a0' || c == '\'')) {
                continue;
            } else if (digits.length() > 0) {
                break;
            }
        }

        if (digits.length() == 0 || digits.length() > 17) {
            return -1L;
        }

        return Long.parseLong(digits.toString());
    }

    // ------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------

    private static void render(Screen screen, GuiGraphics graphics, int mouseX,
                               int mouseY, float tickDelta) {
        Module found = ModuleManager.getInstance().getModule("AhHelper");
        Minecraft client = Minecraft.getInstance();

        if (!(found instanceof AhHelperModule module) || !module.isEnabled()
                || !(screen instanceof AbstractContainerScreen<?> container)
                || client.player == null || client.level == null) {
            return;
        }

        long now = System.currentTimeMillis();
        if (scannedScreen != screen || now - lastScan > 50L) {
            cache = scan(client, container);
            scannedScreen = screen;
            lastScan = now;
        }

        String title = screen.getTitle().getString().toLowerCase(Locale.ROOT);
        boolean auctionScreen = title.contains("аукцион") || title.contains("auction")
                || title.contains("ah");

        boolean perItem = module.perItem.isEnabled();
        int limit = module.count.getValue().intValue();

        List<Lot> lots = new ArrayList<>(cache);
        hidden.values().removeIf(until -> until < System.currentTimeMillis());
        lots.removeIf(lot -> hidden.containsKey(key(lot)));
        lots.sort(Comparator.comparingLong(
                lot -> perItem ? lot.unitPrice() : lot.price()));
        if (lots.size() > limit) {
            lots = lots.subList(0, limit);
        }

        if ("Подсветка".equals(module.mode.getValue())) {
            renderHighlight(graphics, container, module, lots);
            return;
        }

        if (lots.isEmpty() && !auctionScreen) {
            return;
        }

        renderWindow(client, graphics, container, module, lots, mouseX, mouseY);
    }

    // ------------------------------------------------------------
    // Mode: highlight
    // ------------------------------------------------------------

    private static void renderHighlight(GuiGraphics graphics,
                                        AbstractContainerScreen<?> container,
                                        AhHelperModule module, List<Lot> lots) {
        // Generic chest layout: 176 px wide, 114 px + 18 px per row high.
        if (!(container.getMenu() instanceof ChestMenu chest)) {
            return;
        }

        int imageHeight = 114 + chest.getRowCount() * 18;
        int left = (container.width - 176) / 2;
        int top = (container.height - imageHeight) / 2;
        int color = module.highlightColor.getColor() | 0xFF000000;

        for (int i = lots.size() - 1; i >= 0; i--) {
            Lot lot = lots.get(i);
            if (lot.menuSlot() < 0 || lot.menuSlot() >= chest.slots.size()) {
                continue;
            }

            Slot slot = chest.slots.get(lot.menuSlot());
            int x = left + slot.x;
            int y = top + slot.y;
            boolean best = i == 0;
            int border = best ? 2 : 1;
            int fill = ThemeManager.withAlpha(color, best ? 0x66 : 0x38);

            graphics.fill(x, y, x + 16, y + 16, fill);
            graphics.fill(x - border, y - border, x + 16 + border, y, color);
            graphics.fill(x - border, y + 16, x + 16 + border, y + 16 + border, color);
            graphics.fill(x - border, y, x, y + 16, color);
            graphics.fill(x + 16, y, x + 16 + border, y + 16, color);
        }
    }

    // ------------------------------------------------------------
    // Mode: window
    // ------------------------------------------------------------

    private static void renderWindow(Minecraft client, GuiGraphics graphics,
                                     AbstractContainerScreen<?> container,
                                     AhHelperModule module, List<Lot> lots,
                                     int mouseX, int mouseY) {
        boolean perItem = module.perItem.isEnabled();
        boolean seller = module.showSeller.isEnabled();
        boolean buy = module.buyOnClick.isEnabled();
        boolean empty = lots.isEmpty();
        boolean debug = module.debug.isEnabled();

        float scale = (float) Math.max(0.5, Math.min(1.5, module.scale.getValue()));
        int extraLines = debug ? Math.min(sample.size(), 6) + 1 : 0;
        int height = empty
                ? 30 + 24 + extraLines * 12 + 6
                : 30 + lots.size() * ROW + 6 + (debug ? extraLines * 12 : 0);
        int logicalWidth = (int) (container.width / scale);
        int logicalHeight = (int) (container.height / scale);

        boolean left = "Left".equals(module.side.getValue());
        int x = module.panelX.getValue() > 0
                ? module.panelX.getValue().intValue()
                : (left ? 6 : Math.max(6, logicalWidth - WIDTH - 6));
        int y = module.panelY.getValue() > 0
                ? module.panelY.getValue().intValue()
                : Math.max(6, (logicalHeight - height) / 2);
        x = Math.max(0, Math.min(x, logicalWidth - WIDTH));
        y = Math.max(0, Math.min(y, logicalHeight - height));

        // Polled mouse: drag by the header, click a row to buy it.
        long window = client.getWindow().handle();
        boolean down = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT)
                == GLFW.GLFW_PRESS;
        boolean clicked = down && !wasDown;
        wasDown = down;

        double mx = mouseX / (double) scale;
        double my = mouseY / (double) scale;

        if (!down) {
            dragging = false;
        }
        if (clicked) {
            if (mx >= x && mx <= x + WIDTH && my >= y && my <= y + HEADER) {
                dragging = true;
                dragOffsetX = mx - x;
                dragOffsetY = my - y;
            } else if (buy && mx >= x + 5 && mx <= x + WIDTH - 5) {
                for (int i = 0; i < lots.size(); i++) {
                    int rowY = y + 30 + i * ROW;
                    if (my >= rowY && my <= rowY + ROW - 2) {
                        // Hide it at once, the next cheapest moves up.
                        hidden.put(key(lots.get(i)), System.currentTimeMillis() + 8000L);
                        client.gameMode.handleInventoryMouseClick(
                                container.getMenu().containerId,
                                lots.get(i).menuSlot(),
                                0,
                                ClickType.PICKUP,
                                client.player);
                        break;
                    }
                }
            }
        }
        if (dragging) {
            module.panelX.setValue(Math.max(0.0, mx - dragOffsetX));
            module.panelY.setValue(Math.max(0.0, my - dragOffsetY));
            x = Math.max(0, Math.min(module.panelX.getValue().intValue(),
                    logicalWidth - WIDTH));
            y = Math.max(0, Math.min(module.panelY.getValue().intValue(),
                    logicalHeight - height));
        }

        int accent = ThemeManager.accent();
        Matrix3x2fStack pose = graphics.pose();

        pose.pushMatrix();
        try {
            pose.scale(scale, scale);

            RenderUtils.rounded(graphics, x - 2, y - 2, WIDTH + 4, height + 4, 14,
                    ThemeManager.withAlpha(0xFF000000, 0x28));
            RenderUtils.rounded(graphics, x, y, WIDTH, height, 12,
                    ThemeManager.mix(0xFF2A2D36, accent, 0.28f));
            RenderUtils.rounded(graphics, x + 1, y + 1, WIDTH - 2, height - 2, 11,
                    ThemeManager.withAlpha(0xFF12141B, 0xE6));
            RenderUtils.rounded(graphics, x + 14, y, WIDTH - 28, 2, 1,
                    ThemeManager.withAlpha(accent, 0xC8));

            text(graphics, "AH Helper", x + 12, y + 15, 10.5f, TEXT, true);
            String info = buy ? (perItem ? "за 1 шт. · ЛКМ: купить" : "ЛКМ: купить")
                    : (perItem ? "за 1 шт." : "дешёвые");
            text(graphics, info, x + WIDTH - 12 - SystemFontRenderer.width(info, 9.0f, false),
                    y + 15, 9.0f, MUTED, false);
            graphics.fill(x + 10, y + 26, x + WIDTH - 10, y + 27,
                    ThemeManager.withAlpha(0xFFFFFFFF, 0x14));

            if (empty) {
                text(graphics, "Лоты с ценой не найдены", x + 12, y + 41,
                        9.5f, MUTED, false);
            }

            if (debug) {
                int debugY = y + 30 + (empty ? 24 : lots.size() * ROW) + 8;
                text(graphics, "слотов: " + scannedSlots + ", лотов: " + cache.size(),
                        x + 12, debugY, 8.5f, accent, false);
                for (int i = 0; i < Math.min(sample.size(), 6); i++) {
                    text(graphics, fit(sample.get(i), WIDTH - 24, 8.5f), x + 12,
                            debugY + 12 * (i + 1), 8.5f, MUTED, false);
                }
            }

            for (int i = 0; i < lots.size(); i++) {
                Lot lot = lots.get(i);
                int rowY = y + 30 + i * ROW;
                int centerY = rowY + ROW / 2;
                boolean best = i == 0;
                boolean hovered = buy && mx >= x + 5 && mx <= x + WIDTH - 5
                        && my >= rowY && my <= rowY + ROW - 2;

                if (best) {
                    RenderUtils.rounded(graphics, x + 5, rowY, WIDTH - 10, ROW - 2, 8,
                            ThemeManager.withAlpha(accent, 0x22));
                }
                if (hovered) {
                    RenderUtils.rounded(graphics, x + 5, rowY, WIDTH - 10, ROW - 2, 8,
                            ThemeManager.withAlpha(0xFFFFFFFF, 0x14));
                }

                graphics.renderItem(lot.stack(), x + 9, rowY + 5);

                long shown = perItem ? lot.unitPrice() : lot.price();
                String price = "$" + format(shown);
                int priceWidth = SystemFontRenderer.width(price, 10.0f, true);
                text(graphics, price, x + WIDTH - 10 - priceWidth, centerY,
                        10.0f, best ? GOOD : TEXT, true);

                String name = fit(lot.name(), WIDTH - 10 - 30 - priceWidth - 12, 10.0f);
                text(graphics, name, x + 31, centerY, 10.0f, TEXT, false);

            }
        } finally {
            pose.popMatrix();
        }
    }

    private static void text(GuiGraphics graphics, String text, int x, int centerY,
                             float size, int color, boolean bold) {
        SystemFontRenderer.draw(graphics, text, x,
                centerY - Math.round(size * 0.35f) - 1, size, color, bold);
    }

    private static String fit(String text, int maxWidth, float size) {
        if (SystemFontRenderer.width(text, size, false) <= maxWidth) {
            return text;
        }

        String result = text;
        while (!result.isEmpty()
                && SystemFontRenderer.width(result + "…", size, false) > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }

        return result + "…";
    }

    private static String format(long value) {
        return String.format(Locale.US, "%,d", value).replace(',', ' ');
    }
}