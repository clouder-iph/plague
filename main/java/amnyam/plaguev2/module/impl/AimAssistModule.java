package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class AimAssistModule extends Module {
    public final SliderSetting sensitivity =
            new SliderSetting("Чувствительность %", 76.0, 1.0, 200.0, 1.0);
    public final SliderSetting smooth =
            new SliderSetting("Плавность", 8.0, 1.0, 20.0, 1.0);
    public final SliderSetting fov =
            new SliderSetting("FOV", 60.0, 10.0, 180.0, 5.0);
    public final SliderSetting range =
            new SliderSetting("Дистанция", 6.0, 3.0, 8.0, 0.5);
    public final ModeSetting point =
            new ModeSetting("Точка", "Тело", "Голова", "Тело", "Ближайшая");
    public final BooleanSetting onlyAttack =
            new BooleanSetting("Только при зажатой ЛКМ", true);
    public final BooleanSetting onlyWeapon =
            new BooleanSetting("Только с мечом/топором", false);
    public final BooleanSetting horizontal =
            new BooleanSetting("Только по горизонтали", false);

    public final BooleanSetting hint =
            new BooleanSetting("Подсказка под прицелом", true);

    public AimAssistModule() {
        super("AimAssist", "Тренировка наводки на NPC и мобов", Category.COMBAT);
        addSetting(sensitivity);
        addSetting(smooth);
        addSetting(fov);
        addSetting(range);
        addSetting(point);
        addSetting(onlyAttack);
        addSetting(onlyWeapon);
        addSetting(horizontal);
        addSetting(hint);
    }
}