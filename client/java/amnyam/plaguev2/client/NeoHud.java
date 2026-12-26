package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.NeoHudModule;
import amnyam.plaguev2.setting.SliderSetting;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/** HUD drawn after the Figma layout. */
public final class NeoHud {

    /** One value of a top bar: icon, bright number, grey unit. */
    private record Part(VectorIcons.Kind icon, String value, String unit) {
    }

    private static final Map<String, SliderSetting[]> PLACES = new HashMap<>();
    private static final Properties SAVED = new Properties();
    private static boolean loaded;
    private static boolean dirty;
    private static double tps = 20.0;
    private static long tpsTime;
    private static long tpsGame;
    private static double speed;
    private static final Map<Item, double[]> COOLDOWNS = new HashMap<>();

    private NeoHud() {
    }

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("plaguev2", "neo_hud"),
                NeoHud::render);
    }

    static NeoHudModule module() {
        Module found = ModuleManager.getInstance().getModule("NeoHUD");
        return found instanceof NeoHudModule module && module.isEnabled() ? module : null;
    }

    // ------------------------------------------------------------ positions

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("plaguev2_neohud.properties");
    }

    private static int[] place(String id, GuiGraphics g, int width, int height,
                               NeoHudModule m, int defaultX, int defaultY) {
        if (!loaded) {
            loaded = true;
            try (InputStream in = Files.newInputStream(file())) {
                SAVED.load(in);
            } catch (Exception ignored) {
                // first start
            }
        }
        SliderSetting[] place = PLACES.computeIfAbsent(id, key -> {
            SliderSetting x = new SliderSetting("x", 0.0, 0.0, 8192.0, 1.0);
            SliderSetting y = new SliderSetting("y", 0.0, 0.0, 8192.0, 1.0);
            x.setValue(Double.parseDouble(SAVED.getProperty(key + ".x", "0")));
            y.setValue(Double.parseDouble(SAVED.getProperty(key + ".y", "0")));
            return new SliderSetting[] {x, y};
        });
        double oldX = place[0].getValue(), oldY = place[1].getValue();
        int[] at = HudDrag.place("neo_" + id, g, width, height, place[0], place[1], m.scale,
                defaultX, defaultY);
        if (place[0].getValue() != oldX || place[1].getValue() != oldY) {
            SAVED.setProperty(id + ".x", Double.toString(place[0].getValue()));
            SAVED.setProperty(id + ".y", Double.toString(place[1].getValue()));
            dirty = true;
        }
        return at;
    }

    private static void save(Minecraft client) {
        if (dirty && GLFW.glfwGetMouseButton(client.getWindow().handle(),
                GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            dirty = false;
            try (OutputStream out = Files.newOutputStream(file())) {
                SAVED.store(out, "NeoHUD positions");
            } catch (Exception exception) {
                exception.printStackTrace();
            }
        }
    }

    // ------------------------------------------------------------ render

    private static void render(GuiGraphics g, DeltaTracker delta) {
        NeoHudModule m = module();
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (m == null || player == null || client.level == null || client.options.hideGui) {
            return;
        }
        sample(client, player);
        boolean editing = client.screen instanceof ChatScreen;
        float scale = m.scale.getValue().floatValue();
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);
            if (m.watermark.isEnabled()) {
                watermark(g, client, player, m);
            }
            if (m.modules.isEnabled()) {
                moduleList(g, m);
            }
            if (m.staff.isEnabled()) {
                staff(g, client, m, editing);
            }
            if (m.potions.isEnabled()) {
                potions(g, client, player, m, editing);
            }
            if (m.target.isEnabled()) {
                target(g, client, m, editing);
            }
            if (m.coords.isEnabled()) {
                coords(g, player, m);
            }
            if (m.cooldowns.isEnabled()) {
                cooldowns(g, player, m, editing);
            }
        } finally {
            pose.popMatrix();
        }
        save(client);
    }

    private static void sample(Minecraft client, LocalPlayer player) {
        long now = System.currentTimeMillis();
        speed = speed * 0.85 + Math.hypot(player.getX() - player.xo,
                player.getZ() - player.zo) * 20.0 * 0.15;
        if (client.getSingleplayerServer() != null) {
            tps = Math.min(20.0, 1.0e9 / Math.max(1.0,
                    client.getSingleplayerServer().getAverageTickTimeNanos()));
        } else if (now - tpsTime > 4000L) {
            long game = client.level.getGameTime();
            if (tpsTime > 0L && game > tpsGame) {
                tps = Math.min(20.0, (game - tpsGame) / ((now - tpsTime) / 1000.0));
            }
            tpsTime = now;
            tpsGame = game;
        }
    }

    private static int barWidth(List<Part> parts) {
        int width = 8;
        for (Part part : parts) {
            width += (part.unit().isEmpty() ? 12 : 14) + NeoStyle.width(part.value(), 8.5f, true)
                    + NeoStyle.width(part.unit(), 8.5f, false) + 9;
        }
        return width - 2;
    }

    private static void bar(GuiGraphics g, int x, int y, List<Part> parts) {
        NeoStyle.card(g, x, y, barWidth(parts), 17);
        int cursor = x + 7;
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            NeoStyle.icon(g, part.icon(), cursor, y + 9, 8, NeoStyle.accent());
            cursor += 11;
            NeoStyle.text(g, part.value(), cursor, y + 9, 8.5f, NeoStyle.TEXT, true);
            cursor += NeoStyle.width(part.value(), 8.5f, true) + (part.unit().isEmpty() ? 0 : 2);
            NeoStyle.text(g, part.unit(), cursor, y + 9, 8.5f, NeoStyle.MUTED, false);
            cursor += NeoStyle.width(part.unit(), 8.5f, false) + 5;
            if (i + 1 < parts.size()) {
                g.fill(cursor, y + 5, cursor + 1, y + 12, 0x30FFFFFF);
                cursor += 6;
            }
        }
    }

    private static void watermark(GuiGraphics g, Minecraft client, LocalPlayer player,
                                  NeoHudModule m) {
        String nick = NicknameManager.getNickname();
        List<Part> top = new ArrayList<>();
        top.add(new Part(VectorIcons.Kind.USER,
                nick == null || nick.isBlank() ? player.getName().getString() : nick, ""));
        top.add(new Part(VectorIcons.Kind.MONITOR, String.valueOf(client.getFps()), "fps"));
        PlayerInfo info = client.getConnection() == null ? null
                : client.getConnection().getPlayerInfo(player.getUUID());
        top.add(new Part(VectorIcons.Kind.WIFI,
                String.valueOf(info == null ? 0 : info.getLatency()), "ms"));
        top.add(new Part(VectorIcons.Kind.CLOCK,
                LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")), ""));
        List<Part> bottom = new ArrayList<>();
        bottom.add(new Part(VectorIcons.Kind.GLOBE, client.getCurrentServer() == null
                ? "Singleplayer" : client.getCurrentServer().ip, ""));
        bottom.add(new Part(VectorIcons.Kind.GAUGE,
                String.valueOf(Math.round(tps)), "tps"));
        int width = 21 + Math.max(barWidth(top), barWidth(bottom));
        int[] at = place("watermark", g, width, 37, m, 8, 8);
        int x = at[0], y = at[1];
        RenderUtils.rounded(g, x, y, 17, 17, 6, 0xF03A3B41);
        VectorIcons.draw(g, VectorIcons.Kind.LOGO, x + 3, y + 3, 11, NeoStyle.accent());
        bar(g, x + 21, y, top);
        bar(g, x + 21, y + 20, bottom);
    }

    public static String keyName(int key) {
        if (key == GLFW.GLFW_KEY_UNKNOWN) {
            return "";
        }
        if (key >= Module.MOUSE_BIND_BASE) {
            return "M" + (key - Module.MOUSE_BIND_BASE + 1);
        }
        String name = GLFW.glfwGetKeyName(key, 0);
        return name == null ? "K" + key : name.toUpperCase(Locale.ROOT);
    }

    /** Window with the enabled modules that have a bind. */
    private static void moduleList(GuiGraphics g, NeoHudModule m) {
        List<Module> shown = new ArrayList<>();
        for (Module module : ModuleManager.getInstance().getModules()) {
            if (module.isEnabled() && module.getKeyCode() != GLFW.GLFW_KEY_UNKNOWN) {
                shown.add(module);
            }
        }
        if (shown.isEmpty() && !(Minecraft.getInstance().screen instanceof ChatScreen)) {
            return;
        }
        int width = 108;
        for (Module module : shown) {
            width = Math.max(width, NeoStyle.width(module.getName(), 8.5f, false) + 48);
        }
        int height = 23 + Math.max(1, shown.size()) * 13;
        int[] at = place("keybinds", g, width, height, m, 8, 52);
        int x = at[0], y = at[1];
        NeoStyle.card(g, x, y, width, height);
        NeoStyle.icon(g, VectorIcons.Kind.BOLT, x + 8, y + 11, 9, NeoStyle.accent());
        NeoStyle.text(g, "Keybinds", x + 21, y + 11, 8.5f, NeoStyle.TEXT, true);
        NeoStyle.text(g, String.valueOf(shown.size()), x + width - 13, y + 11, 8.5f,
                NeoStyle.MUTED, false);
        for (int i = 0; i < shown.size(); i++) {
            Module module = shown.get(i);
            int rowY = y + 25 + i * 13;
            RenderUtils.rounded(g, x + 10, rowY - 1, 3, 3, 1, NeoStyle.accent());
            NeoStyle.text(g, module.getName(), x + 21, rowY, 8.5f, NeoStyle.TEXT, false);
            String key = keyName(module.getKeyCode());
            int w = Math.max(12, NeoStyle.width(key, 7.5f, true) + 6);
            NeoStyle.chip(g, x + width - 7 - w, rowY - 6, w, 11);
            NeoStyle.text(g, key, x + width - 7 - w / 2 - NeoStyle.width(key, 7.5f, true) / 2,
                    rowY, 7.5f, NeoStyle.MUTED, true);
        }
    }

    private static String role(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        if (t.contains("админ") || t.contains("admin")) {
            return "Админ";
        }
        if (t.contains("модер") || t.contains("moder") || t.contains("[mod]")) {
            return "Модер";
        }
        if (t.contains("хелпер") || t.contains("helper")) {
            return "Хелпер";
        }
        return t.contains("куратор") ? "Куратор" : "";
    }

    private static void staff(GuiGraphics g, Minecraft client, NeoHudModule m, boolean editing) {
        List<PlayerInfo> staff = new ArrayList<>();
        List<String> roles = new ArrayList<>();
        if (client.getConnection() != null) {
            for (PlayerInfo info : client.getConnection().getListedOnlinePlayers()) {
                String text = (info.getTeam() == null ? ""
                        : info.getTeam().getPlayerPrefix().getString())
                        + (info.getTabListDisplayName() == null ? ""
                        : info.getTabListDisplayName().getString());
                String role = role(text);
                if (!role.isEmpty() && staff.size() < 8) {
                    staff.add(info);
                    roles.add(role);
                }
            }
        }
        if (staff.isEmpty() && !editing) {
            return;
        }
        int width = 110;
        int height = 24 + Math.max(1, staff.size()) * 13;
        int[] at = place("staff", g, width, height, m, 230, 8);
        int x = at[0], y = at[1];
        NeoStyle.card(g, x, y, width, height);
        NeoStyle.icon(g, VectorIcons.Kind.SHIELD, x + 8, y + 11, 9, NeoStyle.accent());
        NeoStyle.text(g, "Персонал", x + 21, y + 11, 8.5f, NeoStyle.TEXT, true);
        NeoStyle.text(g, String.valueOf(staff.size()), x + width - 14, y + 11, 8.5f,
                NeoStyle.MUTED, false);
        for (int i = 0; i < staff.size(); i++) {
            int rowY = y + 26 + i * 13;
            PlayerInfo info = staff.get(i);
            PlayerFaceRenderer.draw(g, info.getSkin(), x + 8, rowY - 4, 9);
            String name = NeoStyle.fit(info.getProfile().name(), 56, 8.5f);
            NeoStyle.text(g, name, x + 21, rowY, 8.5f, NeoStyle.TEXT, false);
            NeoStyle.text(g, roles.get(i), x + 24 + NeoStyle.width(name, 8.5f, false), rowY,
                    8.0f, NeoStyle.MUTED, false);
            if (info.getGameMode() == GameType.SPECTATOR) {
                NeoStyle.icon(g, VectorIcons.Kind.EYE, x + width - 15, rowY, 8, NeoStyle.MUTED);
            }
        }
    }

    private static void potions(GuiGraphics g, Minecraft client, LocalPlayer player,
                                NeoHudModule m, boolean editing) {
        List<MobEffectInstance> effects = new ArrayList<>(player.getActiveEffects());
        if (effects.isEmpty() && !editing) {
            return;
        }
        int width = 116;
        int height = 23 + Math.max(1, effects.size()) * 13;
        int[] at = place("potions", g, width, height, m, 112, g.guiHeight() / 2 + 30);
        int x = at[0], y = at[1];
        NeoStyle.card(g, x, y, width, height);
        NeoStyle.icon(g, VectorIcons.Kind.FLASK, x + 8, y + 11, 9, NeoStyle.accent());
        NeoStyle.text(g, "Зелья", x + 21, y + 11, 8.5f, NeoStyle.TEXT, true);
        NeoStyle.text(g, "Время", x + width - 8 - NeoStyle.width("Время", 8.0f, false), y + 11,
                8.0f, 0xFF5E6069, false);
        for (int i = 0; i < effects.size(); i++) {
            MobEffectInstance effect = effects.get(i);
            int rowY = y + 25 + i * 13;
            g.blitSprite(RenderPipelines.GUI_TEXTURED,
                    Gui.getMobEffectSprite(effect.getEffect()), x + 7, rowY - 5, 10, 10);
            String name = NeoStyle.fit(effect.getEffect().value().getDisplayName().getString()
                    .replaceAll("§.", ""), 62, 8.5f);
            NeoStyle.text(g, name, x + 21, rowY, 8.5f, NeoStyle.TEXT, false);
            if (effect.getAmplifier() > 0) {
                NeoStyle.text(g, String.valueOf(effect.getAmplifier() + 1),
                        x + 24 + NeoStyle.width(name, 8.5f, false), rowY, 8.5f, NeoStyle.MUTED, false);
            }
            int seconds = effect.getDuration() / 20;
            String time = effect.isInfiniteDuration() ? "**:**"
                    : String.format("%d:%02d", seconds / 60, seconds % 60);
            NeoStyle.text(g, time, x + width - 8 - NeoStyle.width(time, 8.5f, true), rowY, 8.5f,
                    effect.isInfiniteDuration() ? NeoStyle.MUTED : NeoStyle.TEXT, true);
        }
    }

    private static void item(GuiGraphics g, ItemStack stack, int x, int y, float size) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        pose.scale(size / 16.0f, size / 16.0f);
        g.renderItem(stack, 0, 0);
        pose.popMatrix();
    }

    private static void target(GuiGraphics g, Minecraft client, NeoHudModule m, boolean editing) {
        LivingEntity target = client.crosshairPickEntity instanceof LivingEntity living
                ? living : editing ? client.player : null;
        if (target == null) {
            return;
        }
        int[] at = place("target", g, 134, 40, m, g.guiWidth() / 2 - 40, g.guiHeight() / 2 + 40);
        int x = at[0], cardY = at[1];
        NeoStyle.card(g, x, cardY, 134, 40);
        if (target instanceof AbstractClientPlayer other) {
            PlayerFaceRenderer.draw(g, other.getSkin(), x + 6, cardY + 6, 28);
        } else {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, x + 6, cardY + 6, x + 34,
                    cardY + 34, 11, 0.0625f, x + 20.0f, cardY + 20.0f, target);
        }
        // armor and weapons between the name and the health bar
        EquipmentSlot[] gear = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
        int gearX = x + 39;
        for (EquipmentSlot slot : gear) {
            ItemStack stack = target.getItemBySlot(slot);
            if (!stack.isEmpty()) {
                item(g, stack, gearX, cardY + 17, 11.0f);
                gearX += 13;
            }
        }
        String health = String.format(Locale.ROOT, "%.1f", target.getHealth());
        int hpWidth = NeoStyle.width(health, 8.5f, true) + NeoStyle.width("hp", 8.5f, true);
        NeoStyle.text(g, NeoStyle.fit(target.getName().getString(), 86 - hpWidth, 8.5f),
                x + 40, cardY + 10, 8.5f, NeoStyle.TEXT, true);
        NeoStyle.text(g, health, x + 127 - hpWidth, cardY + 10, 8.5f, NeoStyle.TEXT, true);
        NeoStyle.text(g, "hp", x + 127 - NeoStyle.width("hp", 8.5f, true), cardY + 10, 8.5f,
                NeoStyle.accent(), true);
        float ratio = Math.max(0.0f, Math.min(1.0f,
                target.getHealth() / Math.max(1.0f, target.getMaxHealth())));
        RenderUtils.rounded(g, x + 40, cardY + 32, 87, 3, 1, NeoStyle.CHIP);
        if (ratio > 0.0f) {
            RenderUtils.rounded(g, x + 40, cardY + 32, Math.max(3, (int) (87 * ratio)), 3, 1,
                    NeoStyle.accent());
        }
    }

    private static void coords(GuiGraphics g, LocalPlayer player, NeoHudModule m) {
        String[][] parts = {{String.valueOf(player.getBlockX()), "x "},
                {String.valueOf(player.getBlockY()), "y "},
                {String.valueOf(player.getBlockZ()), "z"}};
        String bps = String.format(Locale.ROOT, "%.1f", speed);
        int width = 52 + NeoStyle.width(bps, 8.5f, true) + NeoStyle.width("bps", 8.5f, false);
        for (String[] part : parts) {
            width += NeoStyle.width(part[0], 8.5f, true) + NeoStyle.width(part[1], 8.5f, false);
        }
        int[] at = place("coords", g, width, 17, m, 8, g.guiHeight() - 25);
        int x = at[0], y = at[1];
        NeoStyle.card(g, x, y, width, 17);
        NeoStyle.icon(g, VectorIcons.Kind.PIN, x + 7, y + 9, 9, NeoStyle.accent());
        int cursor = x + 19;
        for (String[] part : parts) {
            NeoStyle.text(g, part[0], cursor, y + 9, 8.5f, NeoStyle.TEXT, true);
            cursor += NeoStyle.width(part[0], 8.5f, true);
            NeoStyle.text(g, part[1], cursor, y + 9, 8.5f, NeoStyle.MUTED, false);
            cursor += NeoStyle.width(part[1], 8.5f, false);
        }
        g.fill(cursor + 6, y + 5, cursor + 7, y + 12, 0x30FFFFFF);
        NeoStyle.icon(g, VectorIcons.Kind.RUNNER, cursor + 13, y + 9, 9, NeoStyle.accent());
        NeoStyle.text(g, bps, cursor + 25, y + 9, 8.5f, NeoStyle.TEXT, true);
        NeoStyle.text(g, "bps", cursor + 25 + NeoStyle.width(bps, 8.5f, true), y + 9, 8.5f,
                NeoStyle.MUTED, false);
    }

    private static void cooldowns(GuiGraphics g, LocalPlayer player, NeoHudModule m,
                                  boolean editing) {
        Item[] items = {Items.ENDER_PEARL, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE,
                Items.CHORUS_FRUIT, Items.WIND_CHARGE, Items.SHIELD, Items.SNOWBALL,
                Items.ENDER_EYE, Items.DRIED_KELP, Items.SUGAR, Items.NETHERITE_SCRAP,
                Items.PHANTOM_MEMBRANE};
        List<Item> active = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Item item : items) {
            float percent = player.getCooldowns().getCooldownPercent(new ItemStack(item), 0.0f);
            if (percent <= 0.0f) {
                COOLDOWNS.remove(item);
                continue;
            }
            // first seen percent and time, to estimate the time left
            double[] start = COOLDOWNS.computeIfAbsent(item, key -> new double[] {percent, now, 0.0});
            double used = start[0] - percent;
            start[2] = used > 0.02 ? percent / used * (now - start[1]) / 1000.0 : -1.0;
            active.add(item);
        }
        if (active.isEmpty() && !editing) {
            return;
        }
        int width = 108;
        int height = 23 + Math.max(1, active.size()) * 13;
        int[] at = place("cooldowns", g, width, height, m, g.guiWidth() * 3 / 4, g.guiHeight() - 90);
        int x = at[0], y = at[1];
        NeoStyle.card(g, x, y, width, height);
        NeoStyle.icon(g, VectorIcons.Kind.CLOCK, x + 8, y + 11, 9, NeoStyle.accent());
        NeoStyle.text(g, "Cooldowns", x + 21, y + 11, 8.5f, NeoStyle.TEXT, true);
        NeoStyle.text(g, "Time", x + width - 8 - NeoStyle.width("Time", 8.0f, false), y + 11,
                8.0f, 0xFF5E6069, false);
        for (int i = 0; i < active.size(); i++) {
            Item item = active.get(i);
            int rowY = y + 25 + i * 13;
            ItemStack stack = new ItemStack(item);
            item(g, stack, x + 7, rowY - 5, 10.0f);
            NeoStyle.text(g, NeoStyle.fit(stack.getHoverName().getString(), 52, 8.5f), x + 21,
                    rowY, 8.5f, NeoStyle.TEXT, false);
            double left = COOLDOWNS.get(item)[2];
            String time = left < 0 ? "…" : String.format("0:%02d", (int) Math.ceil(left));
            NeoStyle.text(g, time, x + width - 20 - NeoStyle.width(time, 8.5f, true), rowY, 8.5f,
                    NeoStyle.TEXT, true);
            float percent = player.getCooldowns().getCooldownPercent(stack, 0.0f);
            TargetHud.ring(g, x + width - 16, rowY - 4, 8, 60, NeoStyle.CHIP);
            TargetHud.ring(g, x + width - 16, rowY - 4, 8, Math.round(percent * 60.0f),
                    NeoStyle.accent());
        }
    }
}