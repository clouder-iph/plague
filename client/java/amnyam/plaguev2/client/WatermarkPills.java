package amnyam.plaguev2.client;

import amnyam.plaguev2.module.impl.WatermarkModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;

import org.joml.Matrix3x2fStack;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Watermark variant: every value in its own small pill. */
public final class WatermarkPills {

    private WatermarkPills() {
    }

    static void render(GuiGraphics g, WatermarkModule m, Minecraft client, LocalPlayer player) {
        List<String> values = new ArrayList<>();
        if (m.showName.isEnabled()) {
            String nick = NicknameManager.getNickname();
            values.add(nick == null || nick.isBlank() ? player.getName().getString() : nick);
        }
        if (m.showFps.isEnabled()) {
            values.add(client.getFps() + " fps");
        }
        if (m.showPing.isEnabled() && client.getConnection() != null
                && client.getConnection().getPlayerInfo(player.getUUID()) != null) {
            values.add(client.getConnection().getPlayerInfo(player.getUUID()).getLatency() + " ms");
        }
        if (m.showTime.isEnabled()) {
            values.add(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
        }
        if (m.showCoordinates.isEnabled()) {
            values.add(String.format(Locale.ROOT, "%d %d %d", player.getBlockX(),
                    player.getBlockY(), player.getBlockZ()));
        }
        int width = 26;
        for (String value : values) {
            width += SystemFontRenderer.width(value, 9.5f, true) + 20;
        }
        float scale = m.scale.getValue().floatValue();
        int[] at = HudDrag.place("watermark_pills", g, width, 22, m.x, m.y, m.scale, 8, 8);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(scale, scale);
        int x = at[0];
        HudDrag.card(g, x, at[1], 22, 22, 1.0f);
        RenderUtils.rounded(g, x + 4, at[1] + 4, 14, 14, 7, ThemeManager.accent());
        HudDrag.text(g, "P", x + 8, at[1] + 11, 10.0f, 0xFF10131C, true);
        x += 26;
        for (String value : values) {
            int w = SystemFontRenderer.width(value, 9.5f, true) + 16;
            HudDrag.card(g, x, at[1], w, 22, 1.0f);
            HudDrag.text(g, value, x + 8, at[1] + 11, 9.5f, 0xFFF0F3FA, true);
            x += w + 4;
        }
        pose.popMatrix();
    }
}