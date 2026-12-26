package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.BooleanSetting;

public final class GuiMoveModule extends Module {

    public final BooleanSetting inventory =
            new BooleanSetting(
                    "Инвентарь",
                    "Move while inventories and containers are open",
                    true
            );

    public final BooleanSetting clickGui =
            new BooleanSetting(
                    "Меню чита",
                    "Move while the Plague menu is open",
                    true
            );

    public final BooleanSetting sneak =
            new BooleanSetting(
                    "Sneak",
                    "Allow sneaking inside menus",
                    true
            );

    public GuiMoveModule() {
        super(
                "GuiMove",
                "Move while menus are open",
                Category.MOVEMENT
        );

        addSetting(inventory);
        addSetting(clickGui);
        addSetting(sneak);
    }
}
