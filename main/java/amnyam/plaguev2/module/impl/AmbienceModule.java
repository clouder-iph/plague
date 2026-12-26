package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

/** Settings of the "Afterglow" script. */
public final class AmbienceModule extends Module {

    public final ModeSetting light = new ModeSetting("Свет", "Amber", "Amber", "Rose", "Moonlight");
    public final ModeSetting quality = new ModeSetting("Качество", "High", "Fast", "High", "Ultra");
    public final SliderSetting fog = new SliderSetting("Глубина тумана", 0.90, 0.0, 2.0, 0.05);
    public final SliderSetting rays = new SliderSetting("Солнечные лучи", 1.0, 0.0, 2.0, 0.05);
    public final SliderSetting bloom = new SliderSetting("Свечение", 0.78, 0.0, 2.0, 0.02);
    public final SliderSetting exposure = new SliderSetting("Экспозиция", 1.04, 0.6, 1.6, 0.02);
    public final SliderSetting azimuth = new SliderSetting("Азимут света", 90.0, -180.0, 180.0, 1.0);
    public final SliderSetting elevation = new SliderSetting("Высота светила", 9.0, 2.0, 43.0, 1.0);
    public final BooleanSetting fireflies = new BooleanSetting("Светлячки", true);
    public final BooleanSetting dusk = new BooleanSetting("Свои сумерки", true);

    public AmbienceModule() {
        super("Ambience", "Afterglow: сумерки после дождя", Category.VISUALS);
        addSetting(light);
        addSetting(quality);
        addSetting(fog);
        addSetting(rays);
        addSetting(bloom);
        addSetting(exposure);
        addSetting(azimuth);
        addSetting(elevation);
        addSetting(fireflies);
        addSetting(dusk);
    }
}