
package amnyam.plaguev2.setting;

public class ColorSetting extends Setting<Integer> {

    public ColorSetting(String name, int argb) {
        super(name, "", argb);
    }

    public ColorSetting(
            String name,
            String description,
            int argb
    ) {
        super(name, description, argb);
    }

    public int getColor() {
        return getValue();
    }

    public void setColor(int argb) {
        setValue(argb);
    }
}
