package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoSellModule;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Catalog of the server's custom items, the saved prices and the selling
 * routine: "/ah sellgui <price>" and then the item is moved into the menu
 * that the server opens.
 */
public final class AutoSell {

    public enum Group {
        POTIONS("Зелья"),
        ARMOR("Броня"),
        TALISMANS("Талисманы"),
        SPHERES("Сферы"),
        CONSUMABLES("Расходники");

        private final String title;

        Group(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    /**
     * nameKey: the item is recognised by its custom name (contains, ignoring
     * case and color codes). matchItem: or simply by its item type.
     */
    public record Entry(String key, String name, Group group, Item icon,
                        String nameKey, Item matchItem) {
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();

    static {
        potion("Зелье Ассасина", Items.SPLASH_POTION);
        potion("Зелье Радиации", Items.SPLASH_POTION);
        potion("Святая Вода", Items.SPLASH_POTION);
        potion("Снотворное", Items.SPLASH_POTION);
        potion("Зелье Палладина", Items.SPLASH_POTION);
        potion("Зелье Гнева", Items.SPLASH_POTION);
        potion("Хлопушка", Items.FIREWORK_STAR);

        gear("Незеритовый шлем", Items.NETHERITE_HELMET);
        gear("Незеритовый нагрудник", Items.NETHERITE_CHESTPLATE);
        gear("Незеритовые поножи", Items.NETHERITE_LEGGINGS);
        gear("Незеритовые ботинки", Items.NETHERITE_BOOTS);
        gear("Алмазный шлем", Items.DIAMOND_HELMET);
        gear("Алмазный нагрудник", Items.DIAMOND_CHESTPLATE);
        gear("Алмазные поножи", Items.DIAMOND_LEGGINGS);
        gear("Алмазные ботинки", Items.DIAMOND_BOOTS);
        gear("Незеритовый меч", Items.NETHERITE_SWORD);
        gear("Арбалет", Items.CROSSBOW);
        gear("Булава", Items.MACE);

        for (String name : new String[] {"Ярости", "Тирана", "Раздора", "Вихря",
                "Мрака", "Демона", "Крушителя"}) {
            custom("Талисман " + name, Group.TALISMANS, Items.TOTEM_OF_UNDYING);
        }

        for (String name : new String[] {"Хаоса", "Эрида", "Икара", "Сатира",
                "Ареса", "Гидры", "Бестии"}) {
            custom("Сфера " + name, Group.SPHERES, Items.PLAYER_HEAD);
        }

        custom("Пласт", Group.CONSUMABLES, Items.DRIED_KELP);
        custom("Дезориентация", Group.CONSUMABLES, Items.ENDER_EYE);
        custom("Явная пыль", Group.CONSUMABLES, Items.SUGAR);
        custom("Трапка", Group.CONSUMABLES, Items.NETHERITE_SCRAP);
        custom("Божья аура", Group.CONSUMABLES, Items.PHANTOM_MEMBRANE);
        custom("Снежок заморозка", Group.CONSUMABLES, Items.SNOWBALL);
        ENTRIES.add(new Entry("Заряд ветра", "Заряд ветра", Group.CONSUMABLES,
                Items.WIND_CHARGE, "Заряд ветра", Items.WIND_CHARGE));
    }

    private static void potion(String name, Item icon) {
        custom(name, Group.POTIONS, icon);
    }

    private static void custom(String name, Group group, Item icon) {
        ENTRIES.add(new Entry(name, name, group, icon, name, null));
    }

    private static void gear(String name, Item item) {
        ENTRIES.add(new Entry(name, name, Group.ARMOR, item, null, item));
    }

    public static List<Entry> entries(Group group) {
        List<Entry> result = new ArrayList<>();
        for (Entry entry : ENTRIES) {
            if (entry.group() == group) {
                result.add(entry);
            }
        }
        return result;
    }

    // ------------------------------------------------------------
    // Prices (saved to config/plaguev2_autosell.properties)
    // ------------------------------------------------------------

    private static final Properties PRICES = new Properties();
    private static boolean loaded;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("plaguev2_autosell.properties");
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;

        Path path = file();
        if (Files.exists(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                PRICES.load(new java.io.InputStreamReader(in,
                        java.nio.charset.StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // Start with empty prices.
            }
        }
    }

    public static long price(Entry entry) {
        load();
        try {
            return Long.parseLong(PRICES.getProperty("price." + entry.key(), "0"));
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    public static void setPrice(Entry entry, long price) {
        load();
        if (price > 0L) {
            PRICES.setProperty("price." + entry.key(), Long.toString(price));
        } else {
            PRICES.remove("price." + entry.key());
        }

        try (OutputStream out = Files.newOutputStream(file())) {
            PRICES.store(new java.io.OutputStreamWriter(out,
                    java.nio.charset.StandardCharsets.UTF_8), "Plague AutoSell prices");
        } catch (IOException ignored) {
            // Prices stay in memory for this session.
        }
    }

    // ------------------------------------------------------------
    // Inventory matching
    // ------------------------------------------------------------

    private static String cleanName(ItemStack stack) {
        return stack.getHoverName().getString()
                .replaceAll("\u00a7.", "")
                .replaceAll("[\\p{Cf}\\p{Co}]", "")
                .toLowerCase(Locale.ROOT);
    }

    public static boolean matches(ItemStack stack, Entry entry) {
        if (stack.isEmpty()) {
            return false;
        }
        if (entry.nameKey() != null
                && cleanName(stack).contains(entry.nameKey().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return entry.matchItem() != null && stack.is(entry.matchItem());
    }

    /** How many matching items the player carries. */
    public static int count(LocalPlayer player, Entry entry) {
        int total = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (matches(stack, entry)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    // ------------------------------------------------------------
    // Selling
    // ------------------------------------------------------------

    private static Entry pendingEntry;
    private static long pendingPrice;
    private static long tickCounter;
    private static long pendingSince;
    private static long openedAt = -1L;
    private static boolean registered;

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(AutoSell::tick);
    }

    /** Returns an error text, or null when the command was sent. */
    public static String sell(Minecraft client, Entry entry, long price) {
        LocalPlayer player = client.player;
        if (player == null) {
            return "Нет игрока";
        }
        if (price <= 0L) {
            return "Укажи цену";
        }
        if (count(player, entry) <= 0) {
            return "Предмета нет в инвентаре";
        }

        pendingEntry = entry;
        pendingPrice = price;
        pendingSince = tickCounter;
        openedAt = -1L;
        movedAt = -1L;

        client.setScreen(null);
        player.connection.sendCommand("ah sellgui " + price);
        return null;
    }

    private static long movedAt = -1L;

    private static boolean autoConfirm() {
        Module module = ModuleManager.getInstance().getModule("AutoSell");
        return !(module instanceof AutoSellModule sell) || sell.autoConfirm.isEnabled();
    }

    /**
     * The /ah sellgui menu is a 2-row chest: item slots in the first row,
     * a red "cancel" button (slot 12) and a green "confirm" button (slot 14).
     * The button is looked up by name first, the fixed slot is the fallback.
     */
    private static int findConfirm(AbstractContainerMenu menu, LocalPlayer player,
                                   Entry sold) {
        for (int index = 0; index < menu.slots.size(); index++) {
            Slot slot = menu.slots.get(index);
            if (slot.container == player.getInventory()) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (stack.isEmpty() || matches(stack, sold)) {
                continue;
            }
            String name = cleanName(stack);
            if (name.contains("подтверд") || name.contains("confirm")
                    || name.contains("принять") || name.contains("accept")
                    || name.contains("продать") || name.contains("sell")) {
                return index;
            }
        }

        if (menu.slots.size() > 14) {
            Slot slot = menu.slots.get(14);
            if (slot.container != player.getInventory() && !slot.getItem().isEmpty()) {
                return 14;
            }
        }
        return -1;
    }

    private static void finish() {
        pendingEntry = null;
        movedAt = -1L;
    }

    private static void tick(Minecraft client) {
        tickCounter++;

        Module found = ModuleManager.getInstance().getModule("AutoSell");
        if (found instanceof AutoSellModule module) {
            if (module.openMenu.isEnabled()) {
                module.openMenu.setValue(false);
                client.setScreen(new AutoSellScreen());
                return;
            }
            if (module.isEnabled() && pendingEntry == null) {
                auto(client, module);
            }
        }

        if (pendingEntry == null) {
            return;
        }

        LocalPlayer player = client.player;
        if (player == null || client.gameMode == null
                || tickCounter - pendingSince > 140L) {
            if (player != null) {
                say(player, "не удалось завершить продажу");
            }
            finish();
            return;
        }

        AbstractContainerMenu menu = player.containerMenu;
        if (menu == player.inventoryMenu) {
            return; // the sell menu has not opened yet
        }

        if (openedAt < 0L) {
            openedAt = tickCounter;
        }
        if (tickCounter - openedAt < 3L) {
            return;
        }

        // Step 1: shift-click the item from the inventory into the sell menu.
        if (movedAt < 0L) {
            for (int index = 0; index < menu.slots.size(); index++) {
                Slot slot = menu.slots.get(index);
                if (slot.container != player.getInventory()) {
                    continue;
                }
                if (matches(slot.getItem(), pendingEntry)) {
                    client.gameMode.handleInventoryMouseClick(
                            menu.containerId, index, 0, ClickType.QUICK_MOVE, player);
                    movedAt = tickCounter;
                    return;
                }
            }

            say(player, "предмет не найден в инвентаре");
            finish();
            return;
        }

        // Step 2: wait until the server shows the item in the sell menu.
        boolean placed = false;
        for (Slot slot : menu.slots) {
            if (slot.container != player.getInventory()
                    && matches(slot.getItem(), pendingEntry)) {
                placed = true;
                break;
            }
        }
        if (!placed) {
            if (tickCounter - movedAt > 25L) {
                say(player, "предмет не поместился в меню продажи");
                finish();
            }
            return;
        }
        if (tickCounter - movedAt < 4L) {
            return;
        }

        // Step 3: press the green confirm button.
        if (!autoConfirm()) {
            say(player, pendingEntry.name() + " в меню, цена " + pendingPrice
                    + ". Нажми зелёную кнопку.");
            finish();
            return;
        }

        int confirm = findConfirm(menu, player, pendingEntry);
        if (confirm < 0) {
            say(player, "кнопка подтверждения не найдена, нажми её сам");
            finish();
            return;
        }

        client.gameMode.handleInventoryMouseClick(
                menu.containerId, confirm, 0, ClickType.PICKUP, player);
        say(player, pendingEntry.name() + " выставлен за " + pendingPrice);
        finish();
    }

    private static long nextSale;
    private static long closeAt = -1L;
    private static Entry lastEntry;
    private static int lastCount;

    /** Next item that has a price and is in the inventory. */
    private static void auto(Minecraft client, AutoSellModule module) {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        // Close a sell window the server left open after confirming.
        if (closeAt > 0L && tickCounter >= closeAt) {
            closeAt = -1L;
            if (player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
        }
        if (client.screen != null || tickCounter < nextSale) {
            return;
        }
        if (lastEntry != null) {
            if (count(player, lastEntry) >= lastCount) {
                say(player, "лот не выставился (нет мест на аукционе?), жду 30 с");
                nextSale = tickCounter + 600L;
                lastEntry = null;
                return;
            }
            lastEntry = null;
        }
        for (Group group : Group.values()) {
            for (Entry entry : entries(group)) {
                if (price(entry) > 0L && count(player, entry) > 0) {
                    lastEntry = entry;
                    lastCount = count(player, entry);
                    sell(client, entry, price(entry));
                    long wait = (long) (module.pause.getValue() * 20.0);
                    nextSale = tickCounter + wait + 40L;
                    closeAt = tickCounter + 60L;
                    return;
                }
            }
        }
        nextSale = tickCounter + 100L;
    }

    private static void say(LocalPlayer player, String text) {
        player.displayClientMessage(Component.literal("[plague] AutoSell: " + text), false);
    }
}