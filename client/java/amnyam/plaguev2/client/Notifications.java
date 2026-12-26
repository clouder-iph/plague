package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.NotificationModule;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Slide-in cards: module toggles, potions about to end, low health. */
public final class Notifications {

    private record Note(String text, int color, long start, String highlight) {
    }

    private static final long LIFE = 2600L;
    private static final List<Note> NOTES = new ArrayList<>();
    private static final Map<String, Boolean> STATES = new HashMap<>();
    private static final Set<String> ENDING = new HashSet<>();
    private static boolean lowHealth;

    private Notifications() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(Notifications::tick);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "notifications"),
                Notifications::render);
    }

    private static void push(String text, int color) {
        NOTES.add(new Note(text, color, System.currentTimeMillis(), ""));
        while (NOTES.size() > 6) {
            NOTES.remove(0);
        }
    }

    private static void tick(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("Notification");
        NotificationModule m = found instanceof NotificationModule module && module.isEnabled()
                ? module : null;
        for (Module module : ModuleManager.getInstance().getModules()) {
            Boolean old = STATES.put(module.getName(), module.isEnabled());
            if (old != null && old != module.isEnabled() && m != null && m.modules.isEnabled() && !module.getName().equals("AutoSwap")) {
                push(module.getName() + (module.isEnabled() ? " on" : " off"),
                        module.isEnabled() ? 0xFF43D6A0 : 0xFFEF4B4B);
                Note last = NOTES.get(NOTES.size() - 1);
                NOTES.set(NOTES.size() - 1,
                        new Note(last.text(), last.color(), last.start(), module.getName()));
            }
        }
        if (m == null || client.player == null) {
            return;
        }
        Set<String> active = new HashSet<>();
        for (MobEffectInstance effect : client.player.getActiveEffects()) {
            String name = effect.getEffect().value().getDisplayName().getString()
                    .replaceAll("§.", "");
            if (!effect.isInfiniteDuration() && effect.getDuration() <= 200) {
                active.add(name);
                if (m.potions.isEnabled() && ENDING.add(name)) {
                    push(name + " заканчивается", 0xFFF2C94C);
                }
            }
        }
        ENDING.retainAll(active);
        float health = client.player.getHealth();
        if (m.health.isEnabled() && client.player.isAlive() && health <= m.threshold.getValue()) {
            if (!lowHealth) {
                push("Мало здоровья: " + Math.round(health) + " HP", 0xFFEF4B4B);
            }
            lowHealth = true;
        } else if (health > m.threshold.getValue() + 2) {
            lowHealth = false;
        }
    }

    /** Figma style: square icon plus a pill, newest at the bottom. */
    private static void neo(GuiGraphics g, NotificationModule m, long now, boolean editing) {
        float scale = m.scale.getValue().floatValue();
        int[] at = HudDrag.place("notifications", g, 130, 17, m.x, m.y, m.scale,
                g.guiWidth() * 5 / 8, g.guiHeight() * 3 / 4);
        org.joml.Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(scale, scale);
        List<Note> shown = NOTES.isEmpty() && editing
                ? List.of(new Note("Обычное уведомление", 0, now - 1000, "")) : NOTES;
        for (int i = 0; i < shown.size(); i++) {
            Note note = shown.get(i);
            long age = now - note.start();
            double in = Math.min(1.0, age / 220.0), out = Math.min(1.0, (LIFE - age) / 220.0);
            double visible = Math.max(0.0, Math.min(in, out));
            int y = at[1] + i * 20;
            boolean toggle = !note.highlight().isEmpty();
            String before = toggle ? "Модуль " : "";
            String middle = toggle ? note.highlight() : "";
            String after = toggle ? (note.text().endsWith(" on") ? " включён" : " выключен")
                    : note.text();
            int width = NeoStyle.width(before, 8.0f, false) + NeoStyle.width(middle, 8.0f, true)
                    + NeoStyle.width(after, 8.0f, false) + 14;
            // Rows share one centre line, like in the layout.
            int x = at[0] + 65 - (width + 21) / 2 + (int) ((1.0 - visible) * 30);
            NeoStyle.card(g, x, y, 17, 17);
            NeoStyle.icon(g, toggle ? VectorIcons.Kind.TOGGLE : VectorIcons.Kind.BELL, x + 4,
                    y + 9, 9, NeoStyle.accent());
            NeoStyle.card(g, x + 21, y, width, 17);
            int cursor = x + 28;
            NeoStyle.text(g, before, cursor, y + 9, 8.0f, NeoStyle.TEXT, false);
            cursor += NeoStyle.width(before, 8.0f, false);
            NeoStyle.text(g, middle, cursor, y + 9, 8.0f, NeoStyle.accent(), true);
            cursor += NeoStyle.width(middle, 8.0f, true);
            NeoStyle.text(g, after, cursor, y + 9, 8.0f, NeoStyle.TEXT, false);
        }
        pose.popMatrix();
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Module found = ModuleManager.getInstance().getModule("Notification");
        long now = System.currentTimeMillis();
        NOTES.removeIf(note -> now - note.start() > LIFE);
        if (!(found instanceof NotificationModule m) || !m.isEnabled()) {
            return;
        }
        boolean editing = Minecraft.getInstance().screen
                instanceof net.minecraft.client.gui.screens.ChatScreen;
        if (NOTES.isEmpty() && !editing) {
            return;
        }
        amnyam.plaguev2.module.impl.NeoHudModule neo = NeoHud.module();
        if (neo != null && neo.notifications.isEnabled()) {
            neo(g, m, now, editing);
            return;
        }
        float scale = m.scale.getValue().floatValue();
        int[] at = HudDrag.place("notifications", g, 120, 16, m.x, m.y, m.scale,
                g.guiWidth() - 126, g.guiHeight() - 60);
        // Stack away from the closer screen edge.
        int direction = at[1] * scale > g.guiHeight() / 2.0f ? -1 : 1;
        boolean right = (at[0] + 60) * scale > g.guiWidth() / 2.0f;
        org.joml.Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(scale, scale);
        int row = 0;
        List<Note> shown = NOTES.isEmpty()
                ? List.of(new Note("AimAssist on", 0xFF43D6A0, now - 1000, "AimAssist")) : NOTES;
        for (int i = shown.size() - 1; i >= 0; i--) {
            Note note = shown.get(i);
            long age = now - note.start();
            double in = Math.min(1.0, age / 200.0), out = Math.min(1.0, (LIFE - age) / 200.0);
            float alpha = (float) Math.max(0.05, Math.min(in, out));
            int width = SystemFontRenderer.width(note.text(), 9.0f, false) + 22;
            int x = right ? at[0] + 120 - width : at[0];
            int y = at[1] + direction * row * 18 + (int) ((1.0f - alpha) * 6);
            HudDrag.card(g, x, y, width, 16, alpha);
            int color = ((int) (alpha * 255) << 24) | (note.color() & 0xFFFFFF);
            RenderUtils.rounded(g, x + 6, y + 6, 4, 4, 2, color);
            HudDrag.text(g, note.text(), x + 15, y + 8, 9.0f,
                    ((int) (Math.max(0.1f, alpha) * 255) << 24) | 0xF0F3FA, false);
            row++;
        }
        pose.popMatrix();
    }
}