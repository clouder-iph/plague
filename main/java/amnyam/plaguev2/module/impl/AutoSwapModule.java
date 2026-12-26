package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.ModeSetting;

public final class AutoSwapModule extends Module {
    public final ModeSetting first =
            new ModeSetting("Предмет 1", "Тотем", "Тотем", "Щит", "Голова", "Яблоко", "Зач. яблоко");
    public final ModeSetting second =
            new ModeSetting("Предмет 2", "Щит", "Тотем", "Щит", "Голова", "Яблоко", "Зач. яблоко");

    public AutoSwapModule() {
        super("AutoSwap", "Смена предмета в левой руке (по бинду)", Category.COMBAT);
        addSetting(first);
        addSetting(second);
    }

    private boolean requested;

    @Override
    protected void onEnable() {
        requested = true;
    }

    public boolean consumeRequest() {
        boolean value = requested;
        requested = false;
        return value;
    }
}