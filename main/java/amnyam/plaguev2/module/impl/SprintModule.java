
package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;

public class SprintModule extends Module {

    public final BooleanSetting omniSprint =
            new BooleanSetting(
                    "Omni Sprint",
                    "Sprint in all directions",
                    false
            );

    public final ModeSetting mode =
            new ModeSetting(
                    "Режим",
                    "Legit",
                    "Legit",
                    "Rage"
            );

    public SprintModule() {
        super(
                "Sprint",
                "Automatically sprint while moving",
                Category.MOVEMENT
        );

        addSetting(mode);
        addSetting(omniSprint);
    }
}
