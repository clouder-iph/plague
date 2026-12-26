package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.ItemScrollerModule;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import org.lwjgl.glfw.GLFW;

/** Moves items with the mouse wheel or by sliding with Shift held. */
public final class ItemScroller {

    private static boolean pressed;
    private static int last = -1;

    private ItemScroller() {
    }

    private static long lastMixin;
    private static long openedAt;

    static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) {
                return;
            }
            openedAt = System.currentTimeMillis();
            // Says so when the mixin is missing instead of silently doing nothing.
            ScreenEvents.afterRender(screen).register((current, graphics, mouseX, mouseY, delta) -> {
                long now = System.currentTimeMillis();
                if (module() != null && now - openedAt > 600 && now - lastMixin > 600) {
                    graphics.drawString(client.font,
                            "ItemScroller: миксин не подключён, запусти reorganize.ps1",
                            6, 6, 0xFFFF5555);
                }
            });
        });
    }

    private static ItemScrollerModule module() {
        Module found = ModuleManager.getInstance().getModule("ItemScroller");
        return found instanceof ItemScrollerModule module && module.isEnabled()
                && Minecraft.getInstance().player != null ? module : null;
    }

    private static boolean key(int code) {
        return GLFW.glfwGetKey(Minecraft.getInstance().getWindow().handle(), code) == GLFW.GLFW_PRESS;
    }

    private static void quickMove(AbstractContainerScreen<?> screen, int slot) {
        Minecraft client = Minecraft.getInstance();
        client.gameMode.handleInventoryMouseClick(screen.getMenu().containerId, slot, 0,
                ClickType.QUICK_MOVE, client.player);
    }

    /** Called by the mixin with the slot the game itself considers hovered. */
    public static boolean wheel(AbstractContainerScreen<?> screen, Slot slot, double amount) {
        ItemScrollerModule module = module();
        if (module == null || amount == 0.0) {
            return false;
        }
        if (module.debug.isEnabled()) {
            Minecraft.getInstance().player.displayClientMessage(Component.literal(
                    "[plague] ItemScroller: слот " + (slot == null ? "нет" : slot.index)), false);
        }
        if (slot == null || !slot.hasItem()) {
            return false;
        }
        if (key(GLFW.GLFW_KEY_LEFT_CONTROL)) {
            ItemStack wanted = slot.getItem().copy();
            for (Slot other : screen.getMenu().slots) {
                if (other.container == slot.container && other.hasItem()
                        && ItemStack.isSameItemSameComponents(other.getItem(), wanted)) {
                    quickMove(screen, other.index);
                }
            }
        } else {
            quickMove(screen, slot.index);
        }
        return true;
    }

    public static void slide(AbstractContainerScreen<?> screen, Slot slot) {
        lastMixin = System.currentTimeMillis();
        long window = Minecraft.getInstance().getWindow().handle();
        boolean held = module() != null
                && GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS
                && (key(GLFW.GLFW_KEY_LEFT_SHIFT) || key(GLFW.GLFW_KEY_RIGHT_SHIFT));
        if (!held) {
            pressed = false;
            last = -1;
            return;
        }
        if (slot != null && slot.index != last) {
            // The first slot is already handled by the normal shift-click.
            if (pressed && slot.hasItem()) {
                quickMove(screen, slot.index);
            }
            last = slot.index;
        }
        pressed = true;
    }
}