
package amnyam.plaguev2.setting;

public class BooleanSetting extends Setting<Boolean> {

    public BooleanSetting(String name, boolean defaultValue) {
        super(name, "", defaultValue);
    }

    public BooleanSetting(
            String name,
            String description,
            boolean defaultValue
    ) {
        super(name, description, defaultValue);
    }

    public boolean isEnabled() {
        return getValue();
    }

    public void toggle() {
        setValue(!isEnabled());
    }
}
