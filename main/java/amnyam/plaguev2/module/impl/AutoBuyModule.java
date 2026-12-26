package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** Searches the auction and buys items that cost no more than the set price. */
public final class AutoBuyModule extends Module {

    public final BooleanSetting openMenu =
            new BooleanSetting("Открыть меню", "Задать максимальные цены", false);
    public final SliderSetting delay =
            new SliderSetting("Пауза между поисками (сек)", 5.0, 2.0, 60.0, 1.0);
    public final SliderSetting maxBuys =
            new SliderSetting("Максимум покупок за запуск", 5.0, 1.0, 50.0, 1.0);

    public AutoBuyModule() {
        super("AutoBuy", "Скупает дешёвые лоты аукциона", Category.MISC);
        addSetting(openMenu);
        addSetting(delay);
        addSetting(maxBuys);
    }
}