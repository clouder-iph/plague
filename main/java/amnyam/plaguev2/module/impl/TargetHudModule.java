package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class TargetHudModule extends Module {
    public final ModeSetting style =
            new ModeSetting("Стиль", "Полоска", "Полоска", "Кругляш");
    public final BooleanSetting armor =
            new BooleanSetting("Броня цели", true);
    public final SliderSetting x =
            new SliderSetting("X", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting y =
            new SliderSetting("Y", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting scale =
            new SliderSetting("Scale", 1.0, 0.4, 1.6, 0.05);

    public TargetHudModule() {
        super("TargetHUD", "Информация о цели под прицелом", Category.VISUALS);
        addSetting(style);
        addSetting(armor);
        addSetting(x);
        addSetting(y);
        addSetting(scale);
    }
}