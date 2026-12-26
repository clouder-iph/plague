package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** Settings of AutoBrew; the logic is in client.AutoBrew. */
public final class AutoBrewModule extends Module {

    public static final String INVIS = "Инвиз 8 минут";
    public static final String COMBO = "Сила III + Скорость III";

    public final ModeSetting mode = new ModeSetting("Что варить", INVIS, INVIS, COMBO);
    public final BooleanSetting sell =
            new BooleanSetting("Продавать готовые зелья из инвентаря", false);
    public final SliderSetting priceMillions =
            new SliderSetting("Цена лота: миллионы", 0.0, 0.0, 500.0, 1.0);
    public final SliderSetting priceThousands =
            new SliderSetting("Цена лота: тысячи", 0.0, 0.0, 999.0, 1.0);
    public final SliderSetting pack =
            new SliderSetting("Зелий в одном лоте", 1.0, 1.0, 8.0, 1.0);
    public final BooleanSetting relist =
            new BooleanSetting("Перевыставлять ВСЕ лоты каждые 60 с", false);
    public final BooleanSetting drink = new BooleanSetting("Пить инвиз I или II", true);
    public final SliderSetting threshold =
            new SliderSetting("Обновить инвиз за (сек)", 30.0, 3.0, 60.0, 1.0);
    public final SliderSetting delay =
            new SliderSetting("Ожидание после клика (мс)", 500.0, 200.0, 1500.0, 50.0);
    public final SliderSetting batch =
            new SliderSetting("Лотов за одно выставление", 5.0, 1.0, 5.0, 1.0);
    public final SliderSetting auditSec =
            new SliderSetting("Перепроверка хранилища (сек)", 60.0, 15.0, 300.0, 5.0);
    public final SliderSetting cap =
            new SliderSetting("Лимит активных лотов /ah", 5.0, 1.0, 45.0, 1.0);
    public final BooleanSetting idleJump =
            new BooleanSetting("Прыгать на месте при ожидании", true);
    public final SliderSetting jumpSec =
            new SliderSetting("Интервал прыжков (сек)", 45.0, 15.0, 180.0, 5.0);
    public final SliderSetting standLimit =
            new SliderSetting("Количество стоек", 3.0, 1.0, 8.0, 1.0);

    public AutoBrewModule() {
        super("AutoBrew", "Варка, объединение на наковальне и продажа", Category.PLAYER);
        addSetting(mode);
        addSetting(sell);
        addSetting(priceMillions);
        addSetting(priceThousands);
        addSetting(pack);
        addSetting(relist);
        addSetting(drink);
        addSetting(threshold);
        addSetting(delay);
        addSetting(batch);
        addSetting(auditSec);
        addSetting(cap);
        addSetting(idleJump);
        addSetting(jumpSec);
        addSetting(standLimit);
    }
}