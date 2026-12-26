package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

/**
 * Debug overlay for AutoSand: shows through walls which sand blocks
 * AutoSand would notice and which ones it ignores.
 */
public final class SandEspModule extends Module {

    public final SliderSetting radius =
            new SliderSetting(
                    "Radius",
                    48.0,
                    8.0,
                    128.0,
                    4.0
            );

    public final SliderSetting maxBlocks =
            new SliderSetting(
                    "Max Blocks",
                    1200.0,
                    100.0,
                    4000.0,
                    100.0
            );

    public final SliderSetting opacity =
            new SliderSetting(
                    "Opacity",
                    0.35,
                    0.10,
                    0.80,
                    0.05
            );

    public final BooleanSetting showCovered =
            new BooleanSetting(
                    "Show Covered",
                    "Show sand covered by other blocks",
                    true
            );

    public final BooleanSetting showIgnored =
            new BooleanSetting(
                    "Show Ignored",
                    "Show sand that AutoSand skips",
                    true
            );

    public SandEspModule() {
        super(
                "Sand ESP",
                "Debug view of the sand AutoSand sees",
                Category.VISUALS
        );

        addSetting(radius);
        addSetting(maxBlocks);
        addSetting(opacity);
        addSetting(showCovered);
        addSetting(showIgnored);
    }
}