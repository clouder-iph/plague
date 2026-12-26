package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class DragonFlyModule extends Module {

    public final SliderSetting speed =
            new SliderSetting("Скорость (бпс)", 20.0, 10.0, 80.0, 1.0);

    public final BooleanSetting quickStop =
            new BooleanSetting(
                    "Момент. тормоз",
                    "Stop faster when you release the movement keys",
                    true
            );

    public final BooleanSetting instantMotion =
            new BooleanSetting(
                    "Моментальный разгон",
                    "Apply the selected flight speed immediately",
                    true
            );

    public DragonFlyModule() {
        super(
                "DragonFly",
                "Faster and more responsive flight on top of /fly",
                Category.MOVEMENT
        );

        addSetting(speed);
        addSetting(quickStop);
        addSetting(instantMotion);
    }
}