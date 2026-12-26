package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.setting.ModeSetting;

public final class AssistHelperModule extends Module {
    public final ModeSetting ender =
            new ModeSetting("Клавиша: Око эндера", "Нет", "Нет", "R", "G", "V", "C", "X", "Z", "F", "Y", "H", "J", "K", "U", "O", "LALT", "MOUSE3", "MOUSE4", "MOUSE5");
    public final ModeSetting scrap =
            new ModeSetting("Клавиша: Незеритовый лом", "Нет", "Нет", "R", "G", "V", "C", "X", "Z", "F", "Y", "H", "J", "K", "U", "O", "LALT", "MOUSE3", "MOUSE4", "MOUSE5");
    public final ModeSetting kelp =
            new ModeSetting("Клавиша: Ламинария", "Нет", "Нет", "R", "G", "V", "C", "X", "Z", "F", "Y", "H", "J", "K", "U", "O", "LALT", "MOUSE3", "MOUSE4", "MOUSE5");
    public final ModeSetting snowball =
            new ModeSetting("Клавиша: Снежок", "Нет", "Нет", "R", "G", "V", "C", "X", "Z", "F", "Y", "H", "J", "K", "U", "O", "LALT", "MOUSE3", "MOUSE4", "MOUSE5");
    public final ModeSetting sugar =
            new ModeSetting("Клавиша: Сахар", "Нет", "Нет", "R", "G", "V", "C", "X", "Z", "F", "Y", "H", "J", "K", "U", "O", "LALT", "MOUSE3", "MOUSE4", "MOUSE5");
    public final ModeSetting membrane =
            new ModeSetting("Клавиша: Мембрана фантома", "Нет", "Нет", "R", "G", "V", "C", "X", "Z", "F", "Y", "H", "J", "K", "U", "O", "LALT", "MOUSE3", "MOUSE4", "MOUSE5");
    public final ModeSetting wind =
            new ModeSetting("Клавиша: Заряд ветра", "Нет", "Нет", "R", "G", "V", "C", "X", "Z", "F", "Y", "H", "J", "K", "U", "O", "LALT", "MOUSE3", "MOUSE4", "MOUSE5");

    public AssistHelperModule() {
        super("AssistHelper", "Достать и применить предмет по клавише", Category.PLAYER);
        addSetting(ender);
        addSetting(scrap);
        addSetting(kelp);
        addSetting(snowball);
        addSetting(sugar);
        addSetting(membrane);
        addSetting(wind);
    }
}