package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** While enabled, sells every item that has a price set in the menu. */
public final class AutoSellModule extends Module {

    public final BooleanSetting openMenu =
            new BooleanSetting("Открыть меню цен", "Задать ценники предметам", false);
    public final BooleanSetting autoConfirm =
            new BooleanSetting("Авто-подтверждение", "Нажимать зелёную кнопку", true);
    public final SliderSetting pause =
            new SliderSetting("Пауза между продажами (сек)", 3.0, 2.0, 30.0, 1.0);

    public AutoSellModule() {
        super("AutoSell", "Сам продаёт всё, чему задана цена", Category.MISC);
        addSetting(openMenu);
        addSetting(autoConfirm);
        addSetting(pause);
    }
}