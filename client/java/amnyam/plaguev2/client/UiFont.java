package amnyam.plaguev2.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

public final class UiFont {

    private static final float DEFAULT_SIZE = 10.5f;

    private UiFont() {
    }

    public static void draw(
            GuiGraphics graphics,
            Font ignored,
            String text,
            int x,
            int y,
            int color
    ) {
        SystemFontRenderer.draw(
                graphics,
                text,
                x,
                y,
                DEFAULT_SIZE,
                color
        );
    }

    public static void drawCentered(
            GuiGraphics graphics,
            Font ignored,
            String text,
            int x,
            int y,
            int color
    ) {
        SystemFontRenderer.drawCentered(
                graphics,
                text,
                x,
                y,
                DEFAULT_SIZE,
                color
        );
    }

    public static int width(
            Font ignored,
            String text
    ) {
        return SystemFontRenderer.width(
                text,
                DEFAULT_SIZE,
                false
        );
    }
}