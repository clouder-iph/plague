package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class AutoSandModule extends Module {
    public final BooleanSetting useFlyCommand =
            new BooleanSetting(
                    "С флаем",
                    "Send /fly when the module starts",
                    false
            );

    public final SliderSetting searchRadius =
            new SliderSetting("Радиус поиска", 96.0, 16.0, 192.0, 8.0);

    public final SliderSetting rotationSpeed =
            new SliderSetting("Скорость ротации", 60.0, 10.0, 180.0, 5.0);

    public final SliderSetting actionDelay =
            new SliderSetting("Задержка действия", 6.0, 2.0, 40.0, 1.0);

    public final BooleanSetting avoidObstacles =
            new BooleanSetting(
                    "Обходить постройки",
                    "Try local detours around obstacles and skip unreachable sand",
                    true
            );

    public final BooleanSetting digObstacles =
            new BooleanSetting(
                    "Ломать постройки",
                    "Dig through breakable blocks that cover the sand",
                    true
            );

    public final BooleanSetting autoSell =
            new BooleanSetting(
                    "АвтоСелл",
                    "Sell collected glass with /ah sellgui",
                    true
            );

    public final SliderSetting sellPrice =
            new SliderSetting(
                    "Цена продажи", 2_300_000.0, 10_000.0, 10_000_000.0, 10_000.0
            );

    public final SliderSetting sellStacks =
            new SliderSetting("От скольки стаков", 9.0, 1.0, 36.0, 1.0);

    public final SliderSetting stacksPerSale =
            new SliderSetting("Стаков на продажу", 1.0, 1.0, 27.0, 1.0);

    public final BooleanSetting debug =
            new BooleanSetting(
                    "Дебаги(офай)",
                    "Print state changes, target coordinates and failure reasons",
                    false
            );

    public AutoSandModule() {
        super(
                "AutoSand",
                "Flies, digs sand with a shovel and sells glass",
                Category.PLAYER
        );

        addSetting(useFlyCommand);
        addSetting(searchRadius);
        addSetting(rotationSpeed);
        addSetting(actionDelay);
        addSetting(avoidObstacles);
        addSetting(digObstacles);
        addSetting(autoSell);
        addSetting(sellPrice);
        addSetting(sellStacks);
        addSetting(stacksPerSale);
        addSetting(debug);
    }
}
