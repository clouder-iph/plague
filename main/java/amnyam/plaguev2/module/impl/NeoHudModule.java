package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** The HUD from the Figma layout. Elements are dragged while the chat is open. */
public final class NeoHudModule extends Module {

    public final BooleanSetting watermark = new BooleanSetting("Ватермарка", true);
    public final BooleanSetting modules = new BooleanSetting("Кейбинды", true);
    public final BooleanSetting staff = new BooleanSetting("Персонал", true);
    public final BooleanSetting potions = new BooleanSetting("Зелья", true);
    public final BooleanSetting target = new BooleanSetting("Цель", true);
    public final BooleanSetting coords = new BooleanSetting("Координаты", true);
    public final BooleanSetting cooldowns = new BooleanSetting("Кулдауны", true);
    public final BooleanSetting notifications = new BooleanSetting("Уведомления", true);
    public final SliderSetting scale = new SliderSetting("Scale", 1.0, 0.6, 1.6, 0.05);

    public NeoHudModule() {
        super("NeoHUD", "HUD по макету Figma", Category.VISUALS);
        addSetting(watermark);
        addSetting(modules);
        addSetting(staff);
        addSetting(potions);
        addSetting(target);
        addSetting(coords);
        addSetting(cooldowns);
        addSetting(notifications);
        addSetting(scale);
    }

    @Override
    protected void onEnable() {
        // Turn off the old elements that would draw the same information twice.
        ModuleManager manager = ModuleManager.getInstance();
        for (String name : new String[] {"Watermark", "Potions", "TargetHUD"}) {
            Module old = manager.getModule(name);
            if (old != null) {
                old.setEnabled(false);
            }
        }
        if (manager.getModule("HUD") instanceof HudModule hud) {
            hud.keybinds.setValue(false);
            hud.targetHud.setValue(false);
        }
        Module notes = manager.getModule("Notification");
        if (notes != null) {
            notes.setEnabled(true);
        }
    }
}