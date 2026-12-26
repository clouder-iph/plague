package amnyam.plaguev2.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.setting.Setting;

import java.io.IOException;

import java.lang.reflect.Method;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import java.util.concurrent.atomic.AtomicBoolean;

public final class ConfigManager {

    private static final Gson GSON =
            new GsonBuilder()
                    .setPrettyPrinting()
                    .disableHtmlEscaping()
                    .create();

    private static final AtomicBoolean REGISTERED =
            new AtomicBoolean(false);

    private static final String CONFIG_NAME =
            "plaguev2.json";

    private ConfigManager() {
    }

    // ------------------------------------------------------------
    // Config location
    // ------------------------------------------------------------

    public static Path getConfigPath() {
        return FabricLoader.getInstance()
                .getConfigDir()
                .resolve(CONFIG_NAME);
    }

    // ------------------------------------------------------------
    // Lifecycle registration
    // ------------------------------------------------------------

    public static void register(ModuleManager manager) {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }

        ClientLifecycleEvents.CLIENT_STOPPING.register(
                client -> save(manager)
        );
    }

    // ------------------------------------------------------------
    // Save
    // ------------------------------------------------------------

    public static void save(ModuleManager manager) {
        if (manager == null) {
            return;
        }

        Path path = getConfigPath();

        Path temporary = path.resolveSibling(
                CONFIG_NAME + ".tmp"
        );

        try {
            Files.createDirectories(path.getParent());

            JsonObject root = new JsonObject();

            root.addProperty("version", 1);

            JsonObject modulesJson = new JsonObject();

            for (Module module : manager.getModules()) {
                JsonObject moduleJson = new JsonObject();

                moduleJson.addProperty(
                        "enabled",
                        module.isEnabled()
                );

                moduleJson.addProperty(
                        "keyCode",
                        module.getKeyCode()
                );

                JsonObject settingsJson = new JsonObject();

                for (Setting<?> setting : module.getSettings()) {
                    Object value = readSettingValue(setting);

                    if (value == null) {
                        continue;
                    }

                    try {
                        settingsJson.add(
                                setting.getName(),
                                GSON.toJsonTree(value)
                        );

                    } catch (RuntimeException error) {
                        System.err.println(
                                "[Plague Config] Could not serialize setting: "
                                        + setting.getName()
                        );
                    }
                }

                moduleJson.add(
                        "settings",
                        settingsJson
                );

                modulesJson.add(
                        module.getName(),
                        moduleJson
                );
            }

            root.add(
                    "modules",
                    modulesJson
            );

            Files.writeString(
                    temporary,
                    GSON.toJson(root),
                    StandardCharsets.UTF_8
            );

            try {
                Files.move(
                        temporary,
                        path,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                );

            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(
                        temporary,
                        path,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }

            System.out.println(
                    "[Plague Config] Saved: " + path
            );

        } catch (Exception error) {
            System.err.println(
                    "[Plague Config] Could not save configuration:"
            );

            error.printStackTrace();

            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
            }
        }
    }

    // ------------------------------------------------------------
    // Load
    // ------------------------------------------------------------

    public static void load(ModuleManager manager) {
        if (manager == null) {
            return;
        }

        Path path = getConfigPath();

        if (!Files.exists(path)) {
            System.out.println(
                    "[Plague Config] No configuration found. Using defaults."
            );
            return;
        }

        try {
            String content = Files.readString(
                    path,
                    StandardCharsets.UTF_8
            );

            JsonElement parsed = JsonParser.parseString(content);

            if (!parsed.isJsonObject()) {
                throw new IllegalStateException(
                        "Configuration root must be a JSON object."
                );
            }

            JsonObject root = parsed.getAsJsonObject();

            if (!root.has("modules")
                    || !root.get("modules").isJsonObject()) {
                throw new IllegalStateException(
                        "Configuration has no valid modules object."
                );
            }

            JsonObject modulesJson =
                    root.getAsJsonObject("modules");

            int loadedModules = 0;

            for (Module module : manager.getModules()) {
                if (!modulesJson.has(module.getName())) {
                    continue;
                }

                JsonElement element =
                        modulesJson.get(module.getName());

                if (!element.isJsonObject()) {
                    continue;
                }

                JsonObject moduleJson =
                        element.getAsJsonObject();

                try {
                    if (moduleJson.has("keyCode")) {
                        module.setKeyCode(
                                moduleJson.get("keyCode").getAsInt()
                        );
                    }

                    if (moduleJson.has("settings")
                            && moduleJson.get("settings").isJsonObject()) {

                        JsonObject settingsJson =
                                moduleJson.getAsJsonObject("settings");

                        for (Setting<?> setting : module.getSettings()) {
                            if (!settingsJson.has(setting.getName())) {
                                continue;
                            }

                            try {
                                applySetting(
                                        setting,
                                        settingsJson.get(setting.getName())
                                );

                            } catch (Exception error) {
                                System.err.println(
                                        "[Plague Config] Could not load setting: "
                                                + setting.getName()
                                );

                                error.printStackTrace();
                            }
                        }
                    }

                    if (moduleJson.has("enabled")) {
                        module.setEnabled(
                                moduleJson.get("enabled").getAsBoolean()
                        );
                    }

                    loadedModules++;

                } catch (Exception error) {
                    System.err.println(
                            "[Plague Config] Could not load module: "
                                    + module.getName()
                    );

                    error.printStackTrace();
                }
            }

            System.out.println(
                    "[Plague Config] Loaded "
                            + loadedModules
                            + " modules from "
                            + path
            );

        } catch (Exception error) {
            System.err.println(
                    "[Plague Config] Could not read configuration:"
            );

            error.printStackTrace();
        }
    }

    // ------------------------------------------------------------
    // Read setting value
    // ------------------------------------------------------------

    private static Object readSettingValue(
            Setting<?> setting
    ) {
        String type = setting.getClass().getSimpleName();

        if (type.contains("Boolean")) {
            Object value = invokeNoArgs(
                    setting,
                    "isEnabled",
                    "getValue"
            );

            if (value != null) {
                return value;
            }
        }

        if (type.contains("Color")) {
            Object value = invokeNoArgs(
                    setting,
                    "getColor",
                    "getValue"
            );

            if (value != null) {
                return value;
            }
        }

        return invokeNoArgs(
                setting,
                "getValue",
                "getColor",
                "isEnabled"
        );
    }

    // ------------------------------------------------------------
    // Apply setting value
    // ------------------------------------------------------------

    private static void applySetting(
            Setting<?> setting,
            JsonElement value
    ) {
        if (value == null || value.isJsonNull()) {
            return;
        }

        String type = setting.getClass().getSimpleName();

        if (type.contains("Boolean")) {
            applyBoolean(setting, value);
            return;
        }

        if (type.contains("Color")) {
            invokeSetter(
                    setting,
                    new String[]{"setColor", "setValue"},
                    value
            );

            return;
        }

        if (type.contains("Mode")) {
            invokeSetter(
                    setting,
                    new String[]{"setValue"},
                    value
            );

            return;
        }

        if (type.contains("Slider")) {
            invokeSetter(
                    setting,
                    new String[]{"setValue"},
                    value
            );

            return;
        }

        invokeSetter(
                setting,
                new String[]{"setValue", "setColor", "setEnabled"},
                value
        );
    }

    private static void applyBoolean(
            Setting<?> setting,
            JsonElement value
    ) {
        boolean desired = value.getAsBoolean();

        if (invokeSetter(
                setting,
                new String[]{"setEnabled", "setValue"},
                value
        )) {
            return;
        }

        Object currentValue = invokeNoArgs(
                setting,
                "isEnabled",
                "getValue"
        );

        if (currentValue instanceof Boolean current
                && current != desired) {

            invokeNoArgs(
                    setting,
                    "toggle"
            );
        }
    }

    // ------------------------------------------------------------
    // Reflection helpers
    // ------------------------------------------------------------

    private static Object invokeNoArgs(
            Object target,
            String... names
    ) {
        if (target == null) {
            return null;
        }

        for (String name : names) {
            try {
                Method method = target.getClass().getMethod(name);

                if (method.getParameterCount() != 0) {
                    continue;
                }

                return method.invoke(target);

            } catch (NoSuchMethodException ignored) {
            } catch (Exception error) {
                System.err.println(
                        "[Plague Config] Method failed: " + name
                );
            }
        }

        return null;
    }

    private static boolean invokeSetter(
            Object target,
            String[] names,
            JsonElement value
    ) {
        if (target == null || value == null) {
            return false;
        }

        for (String name : names) {
            for (Method method : target.getClass().getMethods()) {
                if (!method.getName().equals(name)
                        || method.getParameterCount() != 1) {
                    continue;
                }

                Class<?> parameter =
                        method.getParameterTypes()[0];

                Object argument = convertValue(
                        value,
                        parameter
                );

                if (argument == Invalid.VALUE) {
                    continue;
                }

                try {
                    method.invoke(target, argument);
                    return true;

                } catch (Exception error) {
                    System.err.println(
                            "[Plague Config] Setter failed: " + name
                    );
                }
            }
        }

        return false;
    }

    // ------------------------------------------------------------
    // JSON conversion
    // ------------------------------------------------------------

    private enum Invalid {
        VALUE
    }

    private static Object convertValue(
            JsonElement value,
            Class<?> target
    ) {
        if (value == null || value.isJsonNull()) {
            return target.isPrimitive()
                    ? Invalid.VALUE
                    : null;
        }

        try {
            if (target == String.class) {
                return value.getAsString();
            }

            if (target == boolean.class
                    || target == Boolean.class) {
                return value.getAsBoolean();
            }

            if (target == int.class
                    || target == Integer.class) {
                return value.getAsInt();
            }

            if (target == long.class
                    || target == Long.class) {
                return value.getAsLong();
            }

            if (target == double.class
                    || target == Double.class) {
                return value.getAsDouble();
            }

            if (target == float.class
                    || target == Float.class) {
                return value.getAsFloat();
            }

            if (target == short.class
                    || target == Short.class) {
                return value.getAsShort();
            }

            if (target == byte.class
                    || target == Byte.class) {
                return value.getAsByte();
            }

            if (target == Object.class) {
                if (value.isJsonPrimitive()) {
                    if (value.getAsJsonPrimitive().isBoolean()) {
                        return value.getAsBoolean();
                    }

                    if (value.getAsJsonPrimitive().isNumber()) {
                        return value.getAsDouble();
                    }

                    return value.getAsString();
                }
            }

        } catch (RuntimeException ignored) {
        }

        return Invalid.VALUE;
    }
}