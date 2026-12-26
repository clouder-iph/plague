package amnyam.plaguev2.module;

import amnyam.plaguev2.module.impl.AutoSandModule;
import amnyam.plaguev2.module.impl.DragonFlyModule;
import amnyam.plaguev2.module.impl.*;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ModuleManager {

    private static final ModuleManager INSTANCE =
            new ModuleManager();

    private final List<Module> modules = new ArrayList<>();

    private final Set<Integer> previousKeysDown =
            new HashSet<>();

    private boolean initialized;

    private ModuleManager() {
    }

    public static ModuleManager getInstance() {
        return INSTANCE;
    }

    public void initialize() {
        if (initialized) {
            return;
        }

        register(new SprintModule());

        GuiMoveModule guiMove = new GuiMoveModule();
        register(guiMove);
        guiMove.setEnabled(true);

        register(new HudModule());
        register(new WatermarkModule());

        ArmorHudModule armorHud = new ArmorHudModule();
        register(armorHud);
        armorHud.setEnabled(true);

        register(new ClientThemeModule());
        register(new AhHelperModule());
        register(new AutoSandModule());
        register(new AmbienceModule());
        register(new NotificationModule());
        register(new CustomBarModule());
        register(new AutoSandV2Module());
        register(new AutoSellModule());
        register(new DragonFlyModule());
        register(new AltManagerModule());
        register(new FreeCamModule());
        register(new FullBrightModule());
        register(new NameTagsModule());

        DiscordRpcModule discordRpc = new DiscordRpcModule();
        register(discordRpc);

        // Keep the existing RPC behavior enabled by default.
        discordRpc.setEnabled(true);

        initialized = true;
    }

    public void register(Module module) {
        if (module == null || getModule(module.getName()) != null) {
            return;
        }

        modules.add(module);
    }

    public List<Module> getModules() {
        return Collections.unmodifiableList(modules);
    }

    public List<Module> getModulesByCategory(Category category) {
        return modules.stream()
                .filter(module -> module.getCategory() == category)
                .toList();
    }

    public Module getModule(String name) {
        if (name == null) {
            return null;
        }

        return modules.stream()
                .filter(module ->
                        module.getName().equalsIgnoreCase(name))
                .findFirst()
                .orElse(null);
    }

    public void tick() {
        for (Module module : modules) {
            if (module.isEnabled()) {
                module.onTick();
            }
        }
    }

    public void handleKeybinds(long window) {
        Set<Integer> currentKeysDown = new HashSet<>();

        for (Module module : modules) {
            int key = module.getKeyCode();

            if (key == GLFW.GLFW_KEY_UNKNOWN) {
                continue;
            }

            boolean down = module.hasMouseBind()
                    ? GLFW.glfwGetMouseButton(window, module.getMouseButton()) == GLFW.GLFW_PRESS
                    : GLFW.glfwGetKey(window, key) == GLFW.GLFW_PRESS;

            if (!down) {
                continue;
            }

            currentKeysDown.add(key);

            if (!previousKeysDown.contains(key)) {
                module.toggle();
            }
        }

        previousKeysDown.clear();
        previousKeysDown.addAll(currentKeysDown);
    }
}
