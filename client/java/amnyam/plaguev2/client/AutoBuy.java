package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoBuyModule;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/** Price limits menu and the "search, compare, buy" loop. */
public final class AutoBuy {

    private static final Properties LIMITS = new Properties();
    private static boolean loaded;
    private static int stage;
    private static int wait;
    private static int index;
    private static int bought;
    private static int owned;
    private static long paid;
    private static AutoSell.Entry entry;

    private AutoBuy() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(AutoBuy::tick);
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("plaguev2_autobuy.properties");
    }

    private static long limit(AutoSell.Entry item) {
        if (!loaded) {
            loaded = true;
            try (InputStream in = Files.newInputStream(file())) {
                LIMITS.load(in);
            } catch (Exception ignored) {
                // no file yet
            }
        }
        try {
            return Long.parseLong(LIMITS.getProperty(item.key(), "0"));
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    private static void setLimit(AutoSell.Entry item, long value) {
        limit(item);
        LIMITS.setProperty(item.key(), Long.toString(value));
        try (OutputStream out = Files.newOutputStream(file())) {
            LIMITS.store(out, "AutoBuy max prices");
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }

    private static List<AutoSell.Entry> wanted() {
        List<AutoSell.Entry> list = new ArrayList<>();
        for (AutoSell.Group group : AutoSell.Group.values()) {
            for (AutoSell.Entry item : AutoSell.entries(group)) {
                if (limit(item) > 0L) {
                    list.add(item);
                }
            }
        }
        return list;
    }

    private static void say(String text) {
        Minecraft.getInstance().player.displayClientMessage(
                Component.literal("[plague] AutoBuy: " + text), false);
    }

    private static void click(Minecraft client, int slot) {
        client.gameMode.handleInventoryMouseClick(client.player.containerMenu.containerId,
                slot, 0, ClickType.PICKUP, client.player);
    }

    private static boolean windowOpen(Minecraft client) {
        return client.screen != null && client.player.containerMenu != client.player.inventoryMenu;
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        Module found = ModuleManager.getInstance().getModule("AutoBuy");
        if (player == null || client.gameMode == null
                || !(found instanceof AutoBuyModule module)) {
            stage = 0;
            return;
        }
        if (module.openMenu.isEnabled()) {
            module.openMenu.setValue(false);
            client.setScreen(new MenuScreen());
            return;
        }
        if (!module.isEnabled()) {
            stage = 0;
            bought = 0;
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (stage == 0) {
            List<AutoSell.Entry> list = wanted();
            if (list.isEmpty()) {
                say("не задано ни одной цены, открой меню");
                module.setEnabled(false);
                return;
            }
            if (bought >= module.maxBuys.getValue().intValue()) {
                say("куплено " + bought + ", останавливаюсь");
                module.setEnabled(false);
                return;
            }
            if (client.screen != null) {
                return;
            }
            entry = list.get(index++ % list.size());
            player.connection.sendCommand("ah search " + entry.name());
            stage = 1;
            wait = 25;
        } else if (stage == 1) {
            Slot best = windowOpen(client) ? cheapest(client, player, limit(entry)) : null;
            if (best == null) {
                stage = 3;
                return;
            }
            owned = AutoSell.count(player, entry);
            click(client, best.index);
            stage = 2;
            wait = 12;
        } else if (stage == 2) {
            // some servers ask to confirm the purchase in a second window
            if (windowOpen(client)) {
                for (Slot slot : player.containerMenu.slots) {
                    if (slot.container == player.getInventory()) {
                        continue;
                    }
                    ItemStack stack = slot.getItem();
                    String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
                    if (name.contains("подтвер") || name.contains("купить")
                            || stack.is(Items.LIME_STAINED_GLASS_PANE)) {
                        click(client, slot.index);
                        break;
                    }
                }
            }
            stage = 3;
            wait = 15;
        } else {
            if (entry != null && paid > 0L) {
                if (AutoSell.count(player, entry) > owned) {
                    bought++;
                    say("куплено: " + entry.name() + " за " + paid);
                } else {
                    say("не удалось купить " + entry.name());
                }
                paid = 0L;
            }
            if (player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
            stage = 0;
            wait = (int) (module.delay.getValue() * 20.0);
        }
    }

    private static Slot cheapest(Minecraft client, LocalPlayer player, long max) {
        Item.TooltipContext context = Item.TooltipContext.of(client.level);
        Slot best = null;
        long bestPrice = Long.MAX_VALUE;
        for (Slot slot : player.containerMenu.slots) {
            ItemStack stack = slot.getItem();
            if (slot.container == player.getInventory() || stack.isEmpty()
                    || !AutoSell.matches(stack, entry)) {
                continue;
            }
            List<String> lines = new ArrayList<>();
            for (Component line : stack.getTooltipLines(context, player, TooltipFlag.NORMAL)) {
                lines.add(AhHelper.clean(line.getString()));
            }
            long price = AhHelper.findPrice(lines);
            if (price > 0L && price <= max && price < bestPrice) {
                bestPrice = price;
                best = slot;
            }
        }
        paid = best == null ? 0L : bestPrice;
        return best;
    }

    /** Items with a box for the highest acceptable price. */
    public static final class MenuScreen extends Screen {

        private int group;
        private AutoSell.Entry editing;
        private String text = "";
        private int scroll;

        public MenuScreen() {
            super(Component.literal("AutoBuy"));
        }

        private int left() {
            return width / 2 - 130;
        }

        private int visibleRows() {
            return Math.max(3, (height - 110) / 19);
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
            g.fill(0, 0, width, height, 0x66000000);
            int x = left(), y = 14;
            Module module = ModuleManager.getInstance().getModule("AutoBuy");
            boolean running = module != null && module.isEnabled();
            NeoStyle.card(g, x, y, 260, 20);
            NeoStyle.icon(g, VectorIcons.Kind.BELL, x + 9, y + 10, 10, NeoStyle.accent());
            NeoStyle.text(g, "AutoBuy", x + 24, y + 10, 10.0f, NeoStyle.TEXT, true);
            NeoStyle.chip(g, x + 196, y + 4, 58, 12);
            NeoStyle.text(g, running ? "Остановить" : "Запустить", x + 203, y + 10, 8.0f,
                    running ? 0xFFFF6B81 : NeoStyle.accent(), true);
            int tabX = x;
            AutoSell.Group[] groups = AutoSell.Group.values();
            for (int i = 0; i < groups.length; i++) {
                NeoStyle.card(g, tabX, y + 24, 50, 15);
                NeoStyle.text(g, NeoStyle.fit(groups[i].title(), 44, 7.5f), tabX + 4, y + 32, 7.5f,
                        i == group ? NeoStyle.accent() : NeoStyle.MUTED, i == group);
                tabX += 52;
            }
            List<AutoSell.Entry> items = AutoSell.entries(groups[group]);
            int rows = Math.min(visibleRows(), items.size());
            scroll = Math.max(0, Math.min(scroll, items.size() - rows));
            NeoStyle.card(g, x, y + 42, 260, rows * 19 + 6);
            for (int i = 0; i < rows; i++) {
                AutoSell.Entry item = items.get(scroll + i);
                int rowY = y + 45 + i * 19;
                g.renderItem(new ItemStack(item.icon()), x + 7, rowY + 1);
                NeoStyle.text(g, NeoStyle.fit(item.name(), 130, 8.5f), x + 29, rowY + 9, 8.5f,
                        limit(item) > 0L ? NeoStyle.TEXT : NeoStyle.MUTED, false);
                NeoStyle.chip(g, x + 166, rowY + 2, 88, 14);
                String value = editing == item ? text + "_"
                        : limit(item) > 0L ? "до " + limit(item) : "цена";
                NeoStyle.text(g, value, x + 172, rowY + 9, 8.0f,
                        editing == item ? NeoStyle.accent() : limit(item) > 0L ? NeoStyle.TEXT
                                : NeoStyle.MUTED, limit(item) > 0L);
            }
            NeoStyle.text(g, "Клик по цене, цифры, Enter. 0 или пусто: не покупать.", x + 4,
                    y + 42 + rows * 19 + 16, 8.0f, NeoStyle.MUTED, false);
        }

        private void commit() {
            if (editing != null) {
                setLimit(editing, text.isEmpty() ? 0L : Long.parseLong(text));
                editing = null;
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
            commit();
            int x = left(), y = 14;
            double mx = click.x(), my = click.y();
            if (mx >= x + 196 && mx < x + 254 && my >= y + 4 && my < y + 16) {
                Module module = ModuleManager.getInstance().getModule("AutoBuy");
                if (module != null) {
                    module.toggle();
                    if (module.isEnabled()) {
                        onClose();
                    }
                }
                return true;
            }
            if (my >= y + 24 && my < y + 39 && mx >= x && mx < x + 260) {
                group = Math.min(AutoSell.Group.values().length - 1, (int) (mx - x) / 52);
                scroll = 0;
                return true;
            }
            List<AutoSell.Entry> items = AutoSell.entries(AutoSell.Group.values()[group]);
            int row = (int) Math.floor((my - y - 45) / 19);
            if (mx >= x + 166 && mx < x + 254 && row >= 0
                    && row < Math.min(visibleRows(), items.size())) {
                editing = items.get(scroll + row);
                text = limit(editing) > 0L ? Long.toString(limit(editing)) : "";
            }
            return true;
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double horizontal,
                                     double vertical) {
            scroll -= (int) Math.signum(vertical);
            return true;
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            int key = event.key();
            if (editing != null) {
                if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9 && text.length() < 12) {
                    text += key - GLFW.GLFW_KEY_0;
                } else if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9
                        && text.length() < 12) {
                    text += key - GLFW.GLFW_KEY_KP_0;
                } else if (key == GLFW.GLFW_KEY_BACKSPACE && !text.isEmpty()) {
                    text = text.substring(0, text.length() - 1);
                } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                    commit();
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                onClose();
            }
            return true;
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}