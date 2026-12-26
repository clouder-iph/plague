package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class MediaModule extends Module {
    public final BooleanSetting lyrics =
            new BooleanSetting("Текст песни", true);
    public final SliderSetting x =
            new SliderSetting("X", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting y =
            new SliderSetting("Y", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting scale =
            new SliderSetting("Scale", 1.0, 0.4, 1.6, 0.05);

    public MediaModule() {
        super("MediaPlayer", "Трек и текст из Spotify / VK в Edge", Category.MISC);
        addSetting(lyrics);
        addSetting(x);
        addSetting(y);
        addSetting(scale);
    }
}