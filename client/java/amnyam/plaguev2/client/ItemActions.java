package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import amnyam.plaguev2.module.impl.AssistHelperModule;
import amnyam.plaguev2.module.impl.AutoSwapModule;
import amnyam.plaguev2.setting.ModeSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;
import java.util.HashSet;
import java.util.Set;

/** AutoSwap (offhand) and AssistHelper (use an item with one key). */
public final class ItemActions {

    private static final Set<String> HELD = new HashSet<>();
    private static int stage;
    private static int wait;
    private static int oldSlot;
    private static int swappedFrom = -1;

    private ItemActions() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(ItemActions::tick);
    }

    private static Item item(String name) {
        return switch (name) {
            case "Тотем" -> Items.TOTEM_OF_UNDYING;
            case "Щит" -> Items.SHIELD;
            case "Голова" -> Items.PLAYER_HEAD;
            case "Яблоко" -> Items.GOLDEN_APPLE;
            default -> Items.ENCHANTED_GOLDEN_APPLE;
        };
    }

    /** Inventory index (0..35) of the item, or -1. */
    private static int find(LocalPlayer player, Item item) {
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    private static void swap(Minecraft client, int inventorySlot, int button) {
        int menuSlot = inventorySlot < 9 ? 36 + inventorySlot : inventorySlot;
        client.gameMode.handleInventoryMouseClick(client.player.inventoryMenu.containerId,
                menuSlot, button, ClickType.SWAP, client.player);
    }

    private static boolean pressed(long window, String key) {
        int code = switch (key) {
            case "LALT" -> GLFW.GLFW_KEY_LEFT_ALT;
            case "MOUSE3", "MOUSE4", "MOUSE5" -> -1;
            default -> GLFW.GLFW_KEY_A + key.charAt(0) - 'A';
        };
        if (code < 0) {
            return GLFW.glfwGetMouseButton(window, key.charAt(5) - '1') == GLFW.GLFW_PRESS;
        }
        return GLFW.glfwGetKey(window, code) == GLFW.GLFW_PRESS;
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.gameMode == null) {
            stage = 0;
            return;
        }
        boolean ownMenu = player.containerMenu == player.inventoryMenu;

        Module swapModule = ModuleManager.getInstance().getModule("AutoSwap");
        if (swapModule instanceof AutoSwapModule module && module.consumeRequest()) {
            module.setEnabled(false);
            if (ownMenu) {
                Item first = item(module.first.getValue());
                ItemStack off = player.getOffhandItem();
                Item wanted = off.is(first) ? item(module.second.getValue()) : first;
                int slot = find(player, wanted);
                if (slot >= 0) {
                    swap(client, slot, 40);
                }
            }
        }

        if (stage > 0) {
            if (--wait > 0) {
                return;
            }
            if (stage == 1) {
                client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                player.swing(InteractionHand.MAIN_HAND);
                stage = 2;
                wait = 2;
            } else {
                if (swappedFrom >= 0) {
                    swap(client, swappedFrom, player.getInventory().getSelectedSlot());
                } else {
                    player.getInventory().setSelectedSlot(oldSlot);
                }
                stage = 0;
            }
            return;
        }

        Module helper = ModuleManager.getInstance().getModule("AssistHelper");
        if (!(helper instanceof AssistHelperModule module) || !module.isEnabled()
                || client.screen != null || !ownMenu) {
            return;
        }
        ModeSetting[] keys = {module.ender, module.scrap, module.kelp, module.snowball,
                module.sugar, module.membrane, module.wind};
        Item[] items = {Items.ENDER_EYE, Items.NETHERITE_SCRAP, Items.DRIED_KELP, Items.SNOWBALL,
                Items.SUGAR, Items.PHANTOM_MEMBRANE, Items.WIND_CHARGE};
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i].getValue();
            boolean down = !key.equals("Нет") && pressed(client.getWindow().handle(), key);
            if (!down) {
                HELD.remove(i + key);
                continue;
            }
            if (!HELD.add(i + key) || stage > 0) {
                continue;
            }
            int slot = find(player, items[i]);
            if (slot < 0) {
                continue;
            }
            oldSlot = player.getInventory().getSelectedSlot();
            if (slot < 9) {
                swappedFrom = -1;
                player.getInventory().setSelectedSlot(slot);
            } else {
                swappedFrom = slot;
                swap(client, slot, oldSlot);
            }
            stage = 1;
            wait = 2;
        }
    }
}