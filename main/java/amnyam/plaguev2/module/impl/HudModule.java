package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;

import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;
import amnyam.plaguev2.setting.ModeSetting;

public final class HudModule extends Module {
    public final ModeSetting style = new ModeSetting("Стиль HUD", "New", "New", "Old");

    public final BooleanSetting keybinds =
            new BooleanSetting(
                    "Keybinds",
                    "Show enabled modules and their keybinds",
                    true
            );

    public final BooleanSetting targetHud =
            new BooleanSetting("TargetHUD", "Show the entity under your crosshair", true);


    public final SliderSetting keybindX =
            new SliderSetting("Keybinds X", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting keybindY =
            new SliderSetting("Keybinds Y", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting keybindScale =
            new SliderSetting("Keybinds Scale", 1.0, 0.5, 1.5, 0.05);

    public final SliderSetting targetX =
            new SliderSetting("TargetHUD X", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting targetY =
            new SliderSetting("TargetHUD Y", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting targetScale =
            new SliderSetting("TargetHUD Scale", 1.0, 0.4, 1.6, 0.05);

    public HudModule() {
        super(
                "HUD",
                "Plague interface and information",
                Category.VISUALS
        );

        addSetting(keybinds);
        addSetting(style);
        addSetting(targetHud);
        addSetting(keybindX);
        addSetting(keybindY);
        addSetting(keybindScale);
        addSetting(targetX);
        addSetting(targetY);
        addSetting(targetScale);
    }
}
