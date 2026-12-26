package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;

/** Wheel over a slot moves it; Ctrl+wheel moves all the same; Shift+LMB slides. */
public final class ItemScrollerModule extends Module {

    public final BooleanSetting debug = new BooleanSetting("Дебаг", false);

    public ItemScrollerModule() {
        super("ItemScroller", "Колесо по слоту или Shift + ЛКМ и провести", Category.PLAYER);
        addSetting(debug);
    }
}