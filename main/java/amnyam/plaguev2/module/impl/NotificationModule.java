package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class NotificationModule extends Module {

    public final BooleanSetting modules = new BooleanSetting("Вкл/выкл модулей", true);
    public final BooleanSetting potions = new BooleanSetting("Конец зелий", true);
    public final BooleanSetting health = new BooleanSetting("Мало здоровья", true);
    public final SliderSetting threshold =
            new SliderSetting("Порог здоровья", 8.0, 1.0, 18.0, 1.0);
    public final SliderSetting x = new SliderSetting("X", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting y = new SliderSetting("Y", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting scale = new SliderSetting("Scale", 1.0, 0.5, 1.6, 0.05);

    public NotificationModule() {
        super("Notification", "Уведомления (перетаскиваются в чате)", Category.VISUALS);
        addSetting(modules);
        addSetting(potions);
        addSetting(health);
        addSetting(threshold);
        addSetting(x);
        addSetting(y);
        addSetting(scale);
    }
}