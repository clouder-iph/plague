package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class CustomBarModule extends Module {
    public final BooleanSetting hotbar =
            new BooleanSetting("Хотбар", true);
    public final BooleanSetting tab =
            new BooleanSetting("Таб", true);
    public final BooleanSetting scoreboard =
            new BooleanSetting("Скорборд", true);
    public final SliderSetting opacity =
            new SliderSetting("Плотность стекла", 0.55, 0.2, 0.9, 0.05);

    public CustomBarModule() {
        super("CustomBar", "Стеклянные хотбар, таб и скорборд", Category.VISUALS);
        addSetting(hotbar);
        addSetting(tab);
        addSetting(scoreboard);
        addSetting(opacity);
    }
}