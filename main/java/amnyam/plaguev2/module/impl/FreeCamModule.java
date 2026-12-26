package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** Detached camera: look at the world (and AutoSandV2 at work) from any angle. */
public final class FreeCamModule extends Module {

    public final SliderSetting speed =
            new SliderSetting("Скорость", 1.0, 0.2, 5.0, 0.1);

    public final BooleanSetting fastWithCtrl =
            new BooleanSetting("Ускорение на Ctrl",
                    "Hold Left Ctrl to move the camera 3x faster", true);

    public FreeCamModule() {
        super("FreeCam",
                "Свободная камера: игрок остаётся на месте, камера летает отдельно",
                Category.VISUALS);
        addSetting(speed);
        addSetting(fastWithCtrl);
    }
}