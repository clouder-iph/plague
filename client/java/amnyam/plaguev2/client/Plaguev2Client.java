package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.ClientThemeModule;
import amnyam.plaguev2.module.impl.AltManagerModule;
import amnyam.plaguev2.mixin.client.ScreenWidgetInvoker;
import amnyam.plaguev2.ui.ClickGui2Screen;
import amnyam.plaguev2.ui.ClickGui3Screen;
import amnyam.plaguev2.ui.ClickGuiScreen;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import org.lwjgl.glfw.GLFW;

public class Plaguev2Client implements ClientModInitializer {

    private static KeyMapping openClickGuiKey;
    private static boolean tickCallbackLogged;

    @Override
    public void onInitializeClient() {
        System.out.println("[plague] Plaguev2Client initialized");
        Features.register();
        ModuleManager manager = ModuleManager.getInstance();
        manager.initialize();
        AltManagerModule.setOpenHandler(() ->
                Minecraft.getInstance().setScreen(new AltManagerScreen(
                        Minecraft.getInstance().screen)));
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof TitleScreen) {
                Button altButton = Button.builder(
                        net.minecraft.network.chat.Component.literal("AltManager"),
                        button -> client.setScreen(new AltManagerScreen(screen)))
                        .bounds(width - 114, height - 30, 104, 20).build();
                ((ScreenWidgetInvoker) screen).plaguev2$addRenderableWidget(altButton);
            }
        });
        new SandEsp().onInitializeClient();

        ConfigManager.load(manager);
        ConfigManager.register(manager);
        DiscordRpc.register();
        HudRenderer.register();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("plaguev2", "main")
        );

        openClickGuiKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping(
                        "key.plaguev2.clickgui",
                        InputConstants.Type.KEYSYM,
                        GLFW.GLFW_KEY_RIGHT_SHIFT,
                        category
                )
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!tickCallbackLogged) {
                System.out.println("[plague] END_CLIENT_TICK callback is running");
                tickCallbackLogged = true;
            }

            manager.tick();

            // Apply hotkey toggles before the modules read their enabled state.
            if (client.screen == null) {
                manager.handleKeybinds(client.getWindow().handle());
            }

            GuiMove.tick(client);
            FreeCam.pre(client);
            AutoSand.tick(client);
            AutoSandV2.tick(client);
            DragonFly.tick(client);
            FreeCam.post(client);
            FreeCam.post(client);

            Module fullBright = manager.getModule("FullBright");
            FullBright.tick(client, fullBright != null && fullBright.isEnabled());
            Module nameTags = manager.getModule("NameTags");
            NameTags.tick(client, nameTags != null && nameTags.isEnabled());

            Module rpcModule = manager.getModule("Discord RPC");
            DiscordRpc.sync(rpcModule != null && rpcModule.isEnabled());

            while (openClickGuiKey.consumeClick()) {
                if (client.screen instanceof ClickGui2Screen
                        || client.screen instanceof ClickGuiScreen
                        || client.screen instanceof ClickGui3Screen) {
                    client.setScreen(null);
                } else {
                    Module themeFound = manager.getModule("Client Theme");
                    String style = themeFound instanceof ClientThemeModule theme
                            ? theme.clickGuiStyle.getValue() : "New";
                    client.setScreen("Old".equals(style) ? new ClickGuiScreen()
                            : "Split".equals(style) ? new ClickGui3Screen()
                            : new ClickGui2Screen());
                }
            }
        });
    }
}
