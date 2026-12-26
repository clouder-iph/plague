package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;

/** Client-side gamma boost, implemented by the client tick handler. */
public final class FullBrightModule extends Module {
    public FullBrightModule() {
        super("FullBright", "Повышает яркость в темноте", Category.VISUALS);
    }
}
