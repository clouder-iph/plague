package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.SliderSetting;

public final class ViewModelModule extends Module {
    public final SliderSetting mainX =
            new SliderSetting("Правая X", 0.0, -1.5, 1.5, 0.01);
    public final SliderSetting mainY =
            new SliderSetting("Правая Y", 0.0, -1.5, 1.5, 0.01);
    public final SliderSetting mainZ =
            new SliderSetting("Правая Z", 0.0, -1.5, 1.5, 0.01);
    public final SliderSetting offX =
            new SliderSetting("Левая X", 0.0, -1.5, 1.5, 0.01);
    public final SliderSetting offY =
            new SliderSetting("Левая Y", 0.0, -1.5, 1.5, 0.01);
    public final SliderSetting offZ =
            new SliderSetting("Левая Z", 0.0, -1.5, 1.5, 0.01);

    public ViewModelModule() {
        super("ViewModel", "Положение рук (тащить в чате)", Category.VISUALS);
        addSetting(mainX);
        addSetting(mainY);
        addSetting(mainZ);
        addSetting(offX);
        addSetting(offY);
        addSetting(offZ);
    }
}