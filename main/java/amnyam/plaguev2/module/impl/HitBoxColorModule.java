package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ColorSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class HitBoxColorModule extends Module {
    public final ColorSetting color =
            new ColorSetting("Цвет", 0xFF43D6A0);
    public final SliderSetting fill =
            new SliderSetting("Заливка %", 25.0, 0.0, 80.0, 5.0);
    public final BooleanSetting players =
            new BooleanSetting("Игроки", true);
    public final BooleanSetting mobs =
            new BooleanSetting("Мобы", true);

    public HitBoxColorModule() {
        super("HitBoxColor", "Цветной хитбокс с заливкой", Category.VISUALS);
        addSetting(color);
        addSetting(fill);
        addSetting(players);
        addSetting(mobs);
    }
}