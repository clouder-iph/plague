package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;

/** Opens the local nickname manager. */
public final class AltManagerModule extends Module {
    private static Runnable openHandler;

    public AltManagerModule() {
        super("AltManager", "Локальный менеджер ника", Category.MISC);
    }

    @Override
    protected void onEnable() {
        if (openHandler != null) openHandler.run();
        setEnabled(false);
    }

    public static void setOpenHandler(Runnable handler) {
        openHandler = handler;
    }
}
