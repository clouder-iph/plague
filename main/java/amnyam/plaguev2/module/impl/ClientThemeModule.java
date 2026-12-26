package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ColorSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class ClientThemeModule extends Module {

    public final ModeSetting clickGuiStyle =
            new ModeSetting("ClickGUI", "New", "New", "Old", "Split", "Neo");

    public final ColorSetting accent =
            new ColorSetting(
                    "Accent",
                    "Main client accent color",
                    0xFF8B8DFF
            );

    public final ColorSetting guiBackground =
            new ColorSetting(
                    "GUI Background",
                    "Main ClickGUI background",
                    0xFF0E1220
            );

    public final ColorSetting guiHeader =
            new ColorSetting(
                    "GUI Header",
                    "ClickGUI module cards",
                    0xFF151B2D
            );

    public final ColorSetting guiBorder =
            new ColorSetting(
                    "GUI Border",
                    "ClickGUI border color",
                    0xFF1E2538
            );

    public final ColorSetting hudBackground =
            new ColorSetting(
                    "HUD Background",
                    "HUD and watermark panel background",
                    0xFF101725
            );

    public final ColorSetting hudBorder =
            new ColorSetting(
                    "HUD Border",
                    "HUD and watermark panel border",
                    0xFF394B64
            );

    public final BooleanSetting guiBlur =
            new BooleanSetting(
                    "GUI Blur",
                    "Blur the world behind the ClickGUI",
                    true
            );

    public final SliderSetting guiScale =
            new SliderSetting(
                    "GUI Scale",
                    1.0,
                    0.70,
                    1.05,
                    0.05
            );

    public final SliderSetting panelOpacity =
            new SliderSetting(
                    "Panel Opacity",
                    0.94,
                    0.20,
                    1.0,
                    0.05
            );

    public final SliderSetting backgroundDimming =
            new SliderSetting(
                    "Background Dimming",
                    0.60,
                    0.0,
                    0.90,
                    0.05
            );

    public final SliderSetting hudOpacity =
            new SliderSetting(
                    "HUD Opacity",
                    0.88,
                    0.20,
                    1.0,
                    0.05
            );

    public final SliderSetting cornerRadius =
            new SliderSetting(
                    "Corner Radius",
                    15.0,
                    4.0,
                    24.0,
                    1.0
            );

    public ClientThemeModule() {
        super(
                "Client Theme",
                "Shared visual settings for Plague",
                Category.MISC
        );

        addSetting(accent);
        addSetting(clickGuiStyle);

        addSetting(guiBackground);
        addSetting(guiHeader);
        addSetting(guiBorder);

        addSetting(hudBackground);
        addSetting(hudBorder);

        addSetting(guiBlur);
        addSetting(guiScale);
        addSetting(panelOpacity);
        addSetting(backgroundDimming);
        addSetting(hudOpacity);
        addSetting(cornerRadius);
    }
}