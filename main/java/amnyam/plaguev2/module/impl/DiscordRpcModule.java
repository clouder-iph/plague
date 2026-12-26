package amnyam.plaguev2.module.impl;

import amnyam.plaguev2.module.Category;
import amnyam.plaguev2.module.Module;

public final class DiscordRpcModule extends Module {

    public DiscordRpcModule() {
        super(
                "Discord RPC",
                "Toggle Discord Rich Presence",
                Category.MISC
        );
    }
}