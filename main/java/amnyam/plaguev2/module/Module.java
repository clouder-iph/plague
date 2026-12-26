
package amnyam.plaguev2.module;

import amnyam.plaguev2.setting.Setting;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class Module {

    private final String name;
    private final String description;
    private final Category category;

    private final List<Setting<?>> settings = new ArrayList<>();

    private boolean enabled;
    private int keyCode = GLFW.GLFW_KEY_UNKNOWN;
    public static final int MOUSE_BIND_BASE = 1000;

    public final boolean hasMouseBind() {
        return keyCode >= MOUSE_BIND_BASE && keyCode < MOUSE_BIND_BASE + 8;
    }

    public final int getMouseButton() {
        return hasMouseBind() ? keyCode - MOUSE_BIND_BASE : -1;
    }

    protected Module(String name, Category category) {
        this(name, "", category);
    }

    protected Module(String name, String description, Category category) {
        this.name = name;
        this.description = description == null ? "" : description;
        this.category = category;
    }

    protected final void addSetting(Setting<?> setting) {
        settings.add(setting);
    }

    public final List<Setting<?>> getSettings() {
        return Collections.unmodifiableList(settings);
    }

    public final void toggle() {
        setEnabled(!enabled);
    }

    public final void setEnabled(boolean enabled) {
        if (this.enabled == enabled) {
            return;
        }

        this.enabled = enabled;

        if (enabled) {
            onEnable();
        } else {
            onDisable();
        }
    }

    protected void onEnable() {
    }

    protected void onDisable() {
    }

    public void onTick() {
    }

    public final String getName() {
        return name;
    }

    public final String getDescription() {
        return description;
    }

    public final Category getCategory() {
        return category;
    }

    public final boolean isEnabled() {
        return enabled;
    }

    public final int getKeyCode() {
        return keyCode;
    }

    public final void setKeyCode(int keyCode) {
        this.keyCode = keyCode < 0
                ? GLFW.GLFW_KEY_UNKNOWN
                : keyCode;
    }
}
