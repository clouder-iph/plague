package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** A second player sees the screen in a browser and can steer, protected by a code. */
public final class DoubleConnectModule extends Module {

    public final SliderSetting port =
            new SliderSetting("Порт", 25580.0, 25500.0, 25600.0, 1.0);
    public final BooleanSetting control =
            new BooleanSetting("Разрешить управление", "Иначе второй игрок только смотрит", true);
    public final BooleanSetting publicLink =
            new BooleanSetting("Публичная ссылка (Pinggy)", "Туннель через ssh Windows", false);
    public final SliderSetting fps =
            new SliderSetting("Кадров в секунду", 8.0, 2.0, 20.0, 1.0);

    public DoubleConnectModule() {
        super("DoubleConnect", "Показать экран и передать управление", Category.MISC);
        addSetting(port);
        addSetting(control);
        addSetting(publicLink);
        addSetting(fps);
    }
}