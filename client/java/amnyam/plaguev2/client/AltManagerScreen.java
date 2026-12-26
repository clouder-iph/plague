package amnyam.plaguev2.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Offline/local nickname editor; does not collect or store account credentials. */
public final class AltManagerScreen extends Screen {
    private EditBox nickname;
    private int panelX;
    private int panelY;
    private final Screen parent;
    private String status = "Введите offline-ник и примените в главном меню";

    public AltManagerScreen() {
        this(null);
    }

    public AltManagerScreen(Screen parent) {
        super(Component.literal("AltManager"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        panelX = (width - 300) / 2;
        panelY = (height - 150) / 2;
        nickname = new EditBox(font, panelX + 20, panelY + 45, 260, 20,
                Component.literal("Ник"));
        nickname.setMaxLength(16);
        nickname.setValue(NicknameManager.getNickname());
        addRenderableWidget(nickname);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(panelX, panelY, panelX + 300, panelY + 130, 0xF0141720);
        graphics.drawString(font, "AltManager · локальный ник", panelX + 20,
                panelY + 18, 0xFFF0F3FA);
        graphics.drawString(font, status, panelX + 20, panelY + 70, 0xFF9AA4B6);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, "Применить", panelX + 93, panelY + 112, 0xFF42D6A4);
        graphics.drawCenteredString(font, "Esc — назад", panelX + 220, panelY + 112, 0xFF9AA4B6);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (click.button() == 0 && click.x() >= panelX + 20 && click.x() <= panelX + 165
                && click.y() >= panelY + 104 && click.y() <= panelY + 132) {
            if (NicknameManager.applyOfflineProfile(nickname.getValue())) {
                status = "Offline-профиль применён. Запускайте мир.";
            } else {
                status = "Сначала вернитесь в главное меню.";
            }
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 257) {
            if (NicknameManager.applyOfflineProfile(nickname.getValue())) {
                status = "Offline-профиль применён. Запускайте мир.";
            } else {
                status = "Сначала вернитесь в главное меню.";
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (minecraft != null && parent != null) minecraft.setScreen(parent);
        else super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
