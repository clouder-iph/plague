package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import amnyam.plaguev2.module.impl.*;

/** Registers the added modules and their runtimes; no manual wiring needed. */
public final class Features {

    private static boolean done;

    private Features() {
    }

    public static void register() {
        if (done) {
            return;
        }
        done = true;
        ModuleManager manager = ModuleManager.getInstance();
        // register() ignores names that are already there.
        for (Module module : new Module[] {new FreeCamModule(), new AhHelperModule(),
                new AutoSellModule(), new AutoBrewModule(), new TargetHudModule(),
                new PotionsModule(), new MediaModule(), new HitBoxColorModule(),
                new AimAssistModule(), new AutoSwapModule(), new AssistHelperModule(),
                new ViewModelModule(),
                new AmbienceModule(), new CustomBarModule(), new NotificationModule(),
                new ItemScrollerModule(), new DoubleConnectModule(),
                new NeoHudModule(), new NeuroAuraModule(), new AutoBuyModule()}) {
            manager.register(module);
        }
        // Load the saved settings of the modules added here.
        ConfigManager.load(manager);
        TargetHud.register();
        PotionsHud.register();
        MediaPlayer.register();
        HitBoxColor.register();
        NameTags.register();
        AimAssist.register();
        ItemActions.register();
        ViewModel.register();
        SandPathOverlay.register();
        GlassSeller.register();
        Ambience.register();
        CustomBar.register();
        Notifications.register();
        ShovelRepair.register();
        ItemScroller.register();
        DoubleConnect.register();
        NeoHud.register();
        NeuroAura.register();
        AutoBuy.register();
        // Client Theme "Neo": show the new menu instead of the older ones.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                .register(client -> {
                    if ((client.screen instanceof amnyam.plaguev2.ui.ClickGuiScreen
                            || client.screen instanceof amnyam.plaguev2.ui.ClickGui2Screen
                            || client.screen instanceof amnyam.plaguev2.ui.ClickGui3Screen)
                            && ModuleManager.getInstance().getModule("Client Theme")
                            instanceof ClientThemeModule theme
                            && "Neo".equals(theme.clickGuiStyle.getValue())) {
                        client.setScreen(new amnyam.plaguev2.ui.ClickGui4Screen());
                    }
                });
        // No sneaking from GuiMove while a chest or menu is open. Start of tick
        // runs before the player reads the keys.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK
                .register(client -> {
                    if (client.player != null && client.screen != null
                            && !(client.screen
                            instanceof net.minecraft.client.gui.screens.ChatScreen)) {
                        client.options.keyShift.setDown(false);
                    }
                });
    }
}