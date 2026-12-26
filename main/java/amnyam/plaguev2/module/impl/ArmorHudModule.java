package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

/**
 * Armor durability panel. It is drawn by HudRenderer and can be moved with
 * the mouse while the chat is open (Ctrl + mouse wheel resizes it).
 */
public final class ArmorHudModule extends Module {

    public final BooleanSetting showPercent =
            new BooleanSetting("Проценты", "Показывать прочность в процентах", true);

    public final ModeSetting position =
            new ModeSetting("Позиция", "Своя", "Своя", "Слева", "Справа", "Над хотбаром");

    public final SliderSetting x =
            new SliderSetting("X", 0.0, 0.0, 2000.0, 1.0);
    public final SliderSetting y =
            new SliderSetting("Y", 0.0, 0.0, 2000.0, 1.0);
    public final SliderSetting scale =
            new SliderSetting("Scale", 1.0, 0.4, 1.6, 0.05);

    public ArmorHudModule() {
        super("Armor HUD", "Прочность надетой брони", Category.VISUALS);
        addSetting(showPercent);
        addSetting(position);
        addSetting(x);
        addSetting(y);
        addSetting(scale);
    }
}