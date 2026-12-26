package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.GuiMoveModule;
import amnyam.plaguev2.ui.ClickGui2Screen;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import org.lwjgl.glfw.GLFW;

public final class GuiMove {

    private GuiMove() {
    }

    public static void tick(Minecraft client) {
        if (client.player == null) {
            return;
        }

        Screen screen = client.screen;

        if (screen == null) {
            return;
        }

        Module module = ModuleManager.getInstance()
                .getModule("GuiMove");

        if (!(module instanceof GuiMoveModule guiMove)
                || !guiMove.isEnabled()) {
            return;
        }

        if (!isAllowed(screen, guiMove)) {
            return;
        }

        long window = client.getWindow().handle();

        update(client.options.keyUp, window);
        update(client.options.keyDown, window);
        update(client.options.keyLeft, window);
        update(client.options.keyRight, window);
        update(client.options.keyJump, window);
        update(client.options.keySprint, window);

        if (guiMove.sneak.isEnabled()) {
            update(client.options.keyShift, window);
        }
    }

    private static boolean isAllowed(
            Screen screen,
            GuiMoveModule guiMove
    ) {
        // Never steal keys from text fields (search, anvil rename...).
        if (screen.getFocused() instanceof EditBox) {
            return false;
        }

        if (screen instanceof ClickGui2Screen gui) {
            return guiMove.clickGui.isEnabled()
                    && !gui.isWaitingForBind();
        }

        if (screen instanceof AbstractContainerScreen<?>) {
            return guiMove.inventory.isEnabled();
        }

        return false;
    }

    private static void update(
            KeyMapping mapping,
            long window
    ) {
        InputConstants.Key key =
                KeyBindingHelper.getBoundKeyOf(mapping);

        boolean down = false;

        if (key.getType() == InputConstants.Type.KEYSYM
                && key.getValue() != GLFW.GLFW_KEY_UNKNOWN) {
            down = GLFW.glfwGetKey(
                    window,
                    key.getValue()
            ) == GLFW.GLFW_PRESS;
        }

        mapping.setDown(down);
    }
}