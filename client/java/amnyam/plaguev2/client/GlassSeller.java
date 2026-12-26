package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoSandV2Module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Sells the glass in the inventory through /ah sellgui while AutoSandV2 runs. */
public final class GlassSeller {

    private static int stage;
    private static int wait;
    private static int cooldown;
    private static int placed;
    private static int before;
    private static long price = -1L;
    private static int source = -1;
    private static int target = -1;
    private static int attempts;

    private GlassSeller() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(GlassSeller::tick);
    }

    static boolean busy() {
        return stage > 0;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("plaguev2_glass_price.txt");
    }

    static long price() {
        if (price < 0L) {
            try {
                price = Long.parseLong(Files.readString(file()).trim());
            } catch (Exception exception) {
                price = 0L;
            }
        }
        return price;
    }

    private static void setPrice(long value) {
        price = value;
        try {
            Files.writeString(file(), Long.toString(value));
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }

    private static int glass(LocalPlayer player) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.GLASS)) {
                // one glass always stays in its slot
                total += stack.getCount() - 1;
            }
        }
        return total;
    }

    private static void click(Minecraft client, AbstractContainerMenu menu, int slot) {
        client.gameMode.handleInventoryMouseClick(menu.containerId, slot, 0,
                ClickType.PICKUP, client.player);
    }

    private static void say(LocalPlayer player, String text) {
        player.displayClientMessage(Component.literal("[plague] Стекло: " + text), false);
    }

    private static void fail(Minecraft client, String reason) {
        say(client.player, reason + ". Повторю через 30 с.");
        client.player.closeContainer();
        stage = 0;
        cooldown = 600;
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        Module found = ModuleManager.getInstance().getModule("AutoSandV2");
        if (player == null || client.gameMode == null
                || !(found instanceof AutoSandV2Module module)) {
            stage = 0;
            return;
        }
        if (module.editPrice.isEnabled()) {
            module.editPrice.setValue(false);
            client.setScreen(new PriceScreen());
            return;
        }
        if (cooldown > 0) {
            cooldown--;
        }
        if (!module.isEnabled() || !module.sellGlass.isEnabled()) {
            stage = 0;
            return;
        }
        if (stage == 0) {
            if (cooldown == 0 && price() > 0L && client.screen == null && !ShovelRepair.busy()
                    && glass(player) >= module.sellAt.getValue().intValue()) {
                before = glass(player);
                placed = 0;
                stage = 1;
                wait = 0;
                player.connection.sendCommand("ah sellgui " + price());
            }
            return;
        }
        wait++;
        if (stage == 1) {
            if (client.screen instanceof AbstractContainerScreen<?>
                    && player.containerMenu != player.inventoryMenu && wait > 12) {
                stage = 2;
                wait = 0;
            } else if (wait > 100) {
                fail(client, "окно продажи не открылось");
            }
            return;
        }
        if (stage == 4) {
            if (wait > 30) {
                if (glass(player) >= before) {
                    fail(client, "стекло не продалось");
                } else {
                    client.player.closeContainer();
                    stage = 0;
                    cooldown = 40;
                }
            }
            return;
        }
        if (player.containerMenu == player.inventoryMenu) {
            stage = 0;
            cooldown = 200;
            return;
        }
        AbstractContainerMenu menu = player.containerMenu;
        int size = menu.slots.size() - 36;
        if (stage == 3) {
            // Some servers take one item per click: keep clicking until the cursor is empty.
            if (wait < 2) {
                return;
            }
            wait = 0;
            if (!menu.getCarried().isEmpty() && attempts++ < 80) {
                click(client, menu, target);
                return;
            }
            if (!menu.getCarried().isEmpty()) {
                click(client, menu, source);
            }
            placed++;
            stage = 2;
            return;
        }
        if (wait < 6) {
            return;
        }
        wait = 0;
        if (placed < module.sellStacks.getValue().intValue()) {
            for (int i = size; i < menu.slots.size(); i++) {
                ItemStack stack = menu.getSlot(i).getItem();
                if (!stack.is(Items.GLASS) || stack.getCount() < 2) {
                    continue;
                }
                for (int free = 0; free < Math.min(9, size); free++) {
                    if (!menu.getSlot(free).hasItem()) {
                        source = i;
                        target = free;
                        attempts = 0;
                        click(client, menu, i);
                        // Right click: one glass stays behind and keeps the slot.
                        client.gameMode.handleInventoryMouseClick(menu.containerId, i, 1,
                                ClickType.PICKUP, player);
                        stage = 3;
                        return;
                    }
                }
                break;
            }
        }
        if (placed == 0) {
            fail(client, "нечего положить в окно продажи");
            return;
        }
        int confirm = -1;
        for (int i = 0; i < size; i++) {
            String name = menu.getSlot(i).getItem().getHoverName().getString().toLowerCase(Locale.ROOT);
            if (name.contains("подтвер") || name.contains("выставить") || name.contains("продать")) {
                confirm = i;
                break;
            }
        }
        if (confirm < 0 && size == 18 && menu.getSlot(14).hasItem()) {
            confirm = 14;
        }
        if (confirm < 0) {
            fail(client, "не нашёл кнопку подтверждения");
            return;
        }
        click(client, menu, confirm);
        stage = 4;
        wait = 0;
    }

    /** Price typed with the keyboard. */
    private static final class PriceScreen extends Screen {

        private String text = price() > 0L ? Long.toString(price()) : "";

        PriceScreen() {
            super(Component.literal("Цена стекла"));
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
            int x = width / 2 - 100, y = height / 2 - 32;
            HudDrag.card(g, x, y, 200, 64, 1.0f);
            HudDrag.text(g, "Цена за стекло (цифры)", x + 12, y + 14, 10.0f, 0xFFF0F3FA, true);
            RenderUtils.rounded(g, x + 10, y + 24, 180, 18, 6, 0x30FFFFFF);
            HudDrag.text(g, text + "_", x + 16, y + 33, 11.0f, ThemeManager.accent(), true);
            HudDrag.text(g, "Enter: сохранить, Esc: отмена", x + 12, y + 53, 8.5f, 0xFF8E98AE, false);
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            int key = event.key();
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9 && text.length() < 12) {
                text += key - GLFW.GLFW_KEY_0;
            } else if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9 && text.length() < 12) {
                text += key - GLFW.GLFW_KEY_KP_0;
            } else if (key == GLFW.GLFW_KEY_BACKSPACE && !text.isEmpty()) {
                text = text.substring(0, text.length() - 1);
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                setPrice(text.isEmpty() ? 0L : Long.parseLong(text));
                onClose();
            } else if (key == GLFW.GLFW_KEY_ESCAPE) {
                onClose();
            }
            return true;
        }
    }
}