package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ColorSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** Shows (or highlights) the cheapest lots of the open auction page. */
public final class AhHelperModule extends Module {

    public final ModeSetting mode =
            new ModeSetting("Режим", "Окно", "Окно", "Подсветка");

    public final SliderSetting count =
            new SliderSetting("Количество лотов", 5.0, 1.0, 12.0, 1.0);

    public final ColorSetting highlightColor =
            new ColorSetting(
                    "Цвет подсветки",
                    "Цвет, которым подсвечиваются самые дешёвые лоты",
                    0xFF43D6A0
            );

    public final BooleanSetting buyOnClick =
            new BooleanSetting(
                    "Покупка кликом",
                    "ЛКМ по лоту в окне нажимает на него в меню (покупка)",
                    true
            );

    public final BooleanSetting perItem =
            new BooleanSetting(
                    "Цена за 1 шт.",
                    "Сравнивать цену за одну штуку, а не за весь лот",
                    false
            );

    public final BooleanSetting showSeller =
            new BooleanSetting("Продавец", "Показывать продавца лота", true);

    public final BooleanSetting debug =
            new BooleanSetting(
                    "Дебаг",
                    "Показывать в окне, что прочитано из предметов",
                    false
            );

    public final ModeSetting side =
            new ModeSetting("Сторона", "Right", "Right", "Left");

    public final SliderSetting panelX =
            new SliderSetting("X", 0.0, 0.0, 4096.0, 1.0);

    public final SliderSetting panelY =
            new SliderSetting("Y", 0.0, 0.0, 4096.0, 1.0);

    public final SliderSetting scale =
            new SliderSetting("Scale", 1.0, 0.5, 1.5, 0.05);

    public final ModeSetting searchKey =
            new ModeSetting("Клавиша /ah search", "Нет", "Нет", "R", "G", "V", "C", "X", "Z",
                    "F", "Y", "H", "J", "K", "U", "O", "P", "N");

    public AhHelperModule() {
        super(
                "AhHelper",
                "Самые дешёвые лоты аукциона: окно или подсветка",
                Category.MISC
        );

        addSetting(mode);
        addSetting(count);
        addSetting(searchKey);
        addSetting(highlightColor);
        addSetting(buyOnClick);
        addSetting(perItem);
        addSetting(showSeller);
        addSetting(debug);
        addSetting(side);
        addSetting(panelX);
        addSetting(panelY);
        addSetting(scale);
    }
}