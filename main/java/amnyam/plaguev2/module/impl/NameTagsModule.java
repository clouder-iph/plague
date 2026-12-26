package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class NameTagsModule extends Module {

    public final SliderSetting size = new SliderSetting("Размер", 1.0, 0.5, 2.0, 0.05);
    public final BooleanSetting throughWalls = new BooleanSetting("Видеть через стены", true);
    public final BooleanSetting health = new BooleanSetting("Здоровье", true);
    public final BooleanSetting distance = new BooleanSetting("Дистанция", true);
    public final BooleanSetting hands = new BooleanSetting("Предметы в руках", true);
    public final BooleanSetting armor = new BooleanSetting("Броня", true);
    public final BooleanSetting durability = new BooleanSetting("Прочность", true);

    public final BooleanSetting hideVanilla = new BooleanSetting("Скрывать ник Майнкрафта", true);

    public NameTagsModule() {
        super("NameTags", "Ник, здоровье и снаряжение над игроками", Category.VISUALS);
        addSetting(size);
        addSetting(hideVanilla);
        addSetting(throughWalls);
        addSetting(health);
        addSetting(distance);
        addSetting(hands);
        addSetting(armor);
        addSetting(durability);
    }
}