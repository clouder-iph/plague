package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.ModeSetting;
import amnyam.plaguev2.setting.SliderSetting;

public final class WatermarkModule extends Module {
    public final BooleanSetting showLogo =
            new BooleanSetting("Показывать лого", "Показывать логотип Plague", true);

    public final BooleanSetting showVersion =
            new BooleanSetting("Версия билда", "Показывать версию клиента", true);

    public final BooleanSetting showName =
            new BooleanSetting("Показывать ник", "Показывать имя игрока", true);

    public final BooleanSetting animation =
            new BooleanSetting(
                    "Анимация",
                    "Анимировать название Plague и имя игрока",
                    false
            );

    public final BooleanSetting showFps =
            new BooleanSetting("FPS", "Show current frame rate", true);
    public final BooleanSetting showPing =
            new BooleanSetting("Ping", "Show server latency", true);
    public final BooleanSetting showTime =
            new BooleanSetting("Время", "Показывать текущее время", true);
    public final BooleanSetting showCoordinates =
            new BooleanSetting("Координаты", "Показывать координаты игрока", true);
    public final BooleanSetting showSpeed =
            new BooleanSetting("BPS", "Показывать горизонтальную скорость", true);
    public final BooleanSetting showServer =
            new BooleanSetting("Сервер", "Показывать текущий сервер", true);

    public final ModeSetting style =
            new ModeSetting("Стиль", "Панель", "Панель", "Пилюли");

    public final ModeSetting position =
            new ModeSetting(
                    "Позиция", "Top Right", "Top Left", "Top Right",
                    "Bottom Left", "Bottom Right"
            );

    public final SliderSetting scale =
            new SliderSetting("Scale", 1.0, 0.5, 1.5, 0.05);

    public final SliderSetting x =
            new SliderSetting("X", 0.0, 0.0, 4096.0, 1.0);
    public final SliderSetting y =
            new SliderSetting("Y", 0.0, 0.0, 4096.0, 1.0);

    public WatermarkModule() {
        super(
                "Watermark",
                "Standalone Plague watermark",
                Category.VISUALS
        );

        addSetting(showLogo);
        addSetting(showVersion);
        addSetting(showName);
        addSetting(animation);
        addSetting(showFps);
        addSetting(showPing);
        addSetting(showTime);
        addSetting(showCoordinates);
        addSetting(showSpeed);
        addSetting(showServer);
        addSetting(style);
        addSetting(position);
        addSetting(scale);
        addSetting(x);
        addSetting(y);
    }
}