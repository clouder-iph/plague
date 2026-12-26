package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.setting.BooleanSetting;
import amnyam.plaguev2.setting.SliderSetting;
import org.lwjgl.glfw.GLFW;

/** Experimental A*-guided flying sand collector. Requires server flight. */
public final class AutoSandV2Module extends Module {
    public final SliderSetting searchRadius =
            new SliderSetting("Радиус поиска", 64.0, 8.0, 256.0, 8.0);
    public final SliderSetting rotationSpeed =
            new SliderSetting("Скорость ротации", 45.0, 5.0, 180.0, 5.0);
    public final BooleanSetting debug =
            new BooleanSetting("Дебаг", "Показывать состояние AutoSandV2", false);

    public final BooleanSetting showPath =
            new BooleanSetting("Показывать путь", "Линия маршрута и ромбик на цели", true);

    public final BooleanSetting sellGlass =
            new BooleanSetting("Продавать стекло", "Через /ah sellgui", false);
    public final BooleanSetting editPrice =
            new BooleanSetting("Задать цену стекла", "Открывает поле для ввода цифр", false);
    public final SliderSetting sellAt =
            new SliderSetting("Продавать от (шт.)", 64.0, 64.0, 576.0, 64.0);
    public final SliderSetting sellStacks =
            new SliderSetting("Стаков за продажу", 1.0, 1.0, 9.0, 1.0);

    public final BooleanSetting humanize =
            new BooleanSetting("Сильная хуманизация", "Разная скорость наводки и изогнутый путь", false);
    public final SliderSetting aimSpread =
            new SliderSetting("Разброс скорости наводки %", 50.0, 0.0, 75.0, 5.0);
    public final SliderSetting curve =
            new SliderSetting("Извилистость пути %", 40.0, 0.0, 100.0, 5.0);
    public final SliderSetting reaction =
            new SliderSetting("Реакция после блока (тиков)", 3.0, 0.0, 10.0, 1.0);
    public final SliderSetting blockLimit =
            new SliderSetting("Лимит на блок (сек)", 4.0, 2.0, 5.0, 0.5);
    public final BooleanSetting repair =
            new BooleanSetting("Чинить лопату", "Покупает опыт на аукционе", false);
    public final SliderSetting repairAt =
            new SliderSetting("Чинить при прочности %", 22.0, 10.0, 50.0, 1.0);
    public final SliderSetting repairMax =
            new SliderSetting("Макс. цена стака (тыс.)", 500.0, 10.0, 5000.0, 10.0);

    public AutoSandV2Module() {
        super("AutoSandV2", "A*-маршрут к ближайшему открытому песку", Category.PLAYER);
        addSetting(searchRadius);
        addSetting(rotationSpeed);
        addSetting(debug);
        addSetting(showPath);
        addSetting(sellGlass);
        addSetting(editPrice);
        addSetting(sellAt);
        addSetting(sellStacks);
        addSetting(humanize);
        addSetting(aimSpread);
        addSetting(curve);
        addSetting(reaction);
        addSetting(blockLimit);
        addSetting(repair);
        addSetting(repairAt);
        addSetting(repairMax);
        setKeyCode(GLFW.GLFW_KEY_B);
    }

    @Override
    protected void onEnable() {
        Module old = ModuleManager.getInstance().getModule("AutoSand");
        if (old != null && old.isEnabled()) old.setEnabled(false);
    }
}