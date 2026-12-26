package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** Learns from your fights, then fights mobs and NPCs in your own world the same way. */
public final class NeuroAuraModule extends Module {

    public final ModeSetting mode = new ModeSetting("Режим", "Учиться", "Учиться", "Бить");
    public final BooleanSetting critsOnly = new BooleanSetting("Только криты", false);
    public final ModeSetting priority =
            new ModeSetting("Приоритет", "Ближайший", "Ближайший", "Слабый", "По прицелу");
    public final SliderSetting range = new SliderSetting("Дистанция", 3.0, 2.5, 6.0, 0.1);
    public final SliderSetting fov = new SliderSetting("FOV", 180.0, 30.0, 360.0, 10.0);
    public final BooleanSetting weaponOnly = new BooleanSetting("Только с мечом/топором", false);
    public final BooleanSetting forget = new BooleanSetting("Стереть обучение", false);

    public NeuroAuraModule() {
        super("NeuroAura", "Учится у тебя в PvP и бьёт как ты (свой мир)", Category.COMBAT);
        addSetting(mode);
        addSetting(critsOnly);
        addSetting(priority);
        addSetting(range);
        addSetting(fov);
        addSetting(weaponOnly);
        addSetting(forget);
    }
}