package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.ArmorHudModule;
import amnyam.plaguev2.module.impl.HudModule;
import amnyam.plaguev2.module.impl.WatermarkModule;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.resources.Identifier;

import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class HudRenderer {

    private static final Identifier HUD_ID =
            Identifier.fromNamespaceAndPath(
                    "plaguev2",
                    "main_hud"
            );

    private static final String BRAND_NAME = "plague";

    private static final int TEXT = 0xFFF0F3FA;
    private static final int MUTED = 0xFF8E98AE;

    private static final float TEXT_SIZE = 10.5f;
    private static final float BRAND_SIZE = 11.0f;
    private static final float SMALL_SIZE = 9.0f;

    private static final int MARGIN = 9;

    private static final int PILL_HEIGHT = 25;
    private static final int PILL_GAP = 5;
    private static final int ROW_GAP = 5;

    private static final int PAD = 9;
    private static final int ITEM_GAP = 7;
    private static final int UNIT_GAP = 4;

    private static final int ICON_SIZE = 10;
    private static final int ICON_GAP = 5;

    private static final int BADGE_SIZE = 18;
    private static final int BADGE_INSET = 3;
    private static final int BADGE_GAP = 7;

    private static final int VERSION_GAP = 5;

    private static final long TYPE_SPEED = 55L;
    private static final long DELETE_SPEED = 35L;
    private static final long HOLD_DURATION = 2200L;

    private enum AnimationPhase {
        TYPING,
        HOLD,
        DELETING
    }

    private enum Icon {
        NONE,
        USER,
        PIN,
        SPEED,
        SERVER
    }

    private record Item(
            Icon icon,
            String value,
            String unit,
            boolean bold
    ) {
    }

    private record Brand(
            String text,
            String version,
            boolean versionVisible,
            boolean logo,
            boolean cursor,
            int textWidth
    ) {
    }

    private record Pill(
            Brand brand,
            List<Item> items
    ) {
        static Pill ofBrand(Brand brand) {
            return new Pill(brand, List.of());
        }

        static Pill ofItems(List<Item> items) {
            return new Pill(null, items);
        }
    }

    private static boolean registered;

    private static boolean animationWasEnabled;
    private static boolean showingBrand = true;

    private static AnimationPhase animationPhase =
            AnimationPhase.HOLD;

    private static int visibleLength = BRAND_NAME.length();

    private static long phaseStart =
            System.currentTimeMillis();

    private static float smoothedSpeed;

    private static String cachedVersion;
    private static String draggingPanel;
    private static double dragOffsetX;
    private static double dragOffsetY;
    private static double watermarkScale = 1.0;
    private static double watermarkLeft, watermarkTop, watermarkRight, watermarkBottom;
    private static double keybindScale = 1.0;
    private static double keybindLeft, keybindTop, keybindRight, keybindBottom;
    private static double watermarkLocalBottom;
    private static float watermarkLayoutScale = 1.0f;
    private static boolean watermarkLayoutVisible;
    private static LivingEntity lastTarget;
    private static float targetHudAlpha;
    private static double targetLeft, targetTop, targetRight, targetBottom;
    private static double armorLeft, armorTop, armorRight, armorBottom;
    private static float shownHealth = -1.0f;
    private static LivingEntity healthOwner;

    private HudRenderer() {
    }

    // ------------------------------------------------------------
    // Registration
    // ------------------------------------------------------------

    public static void register() {
        if (registered) {
            return;
        }

        registered = true;

        FreeCam.register();
        AhHelper.register();
        AutoSell.register();
        RotationSmoother.register();
        AutoBrew.register();
        Features.register();

        HudElementRegistry.addLast(
                HUD_ID,
                HudRenderer::render
        );

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                ScreenMouseEvents.allowMouseScroll(screen).register(
                        (current, mouseX, mouseY, horizontal, vertical) -> {
                            if (!(current instanceof ChatScreen)
                                    || GLFW.glfwGetKey(client.getWindow().handle(),
                                    GLFW.GLFW_KEY_LEFT_CONTROL) != GLFW.GLFW_PRESS
                                    && GLFW.glfwGetKey(client.getWindow().handle(),
                                    GLFW.GLFW_KEY_RIGHT_CONTROL) != GLFW.GLFW_PRESS) {
                                return true;
                            }
                            if (resizeAt(mouseX, mouseY, vertical)) {
                                return false;
                            }
                            return true;
                        }));
    }

    // ------------------------------------------------------------
    // Main rendering
    // ------------------------------------------------------------

    private static void render(
            GuiGraphics graphics,
            net.minecraft.client.DeltaTracker deltaTracker
    ) {
        Minecraft client = Minecraft.getInstance();

        if (client.player == null || client.options.hideGui) {
            return;
        }

        renderArmorHud(graphics, client, client.player);
        LocalPlayer player = client.player;
        Module hudFound = ModuleManager.getInstance().getModule("HUD");
        HudModule hud = hudFound instanceof HudModule value && value.isEnabled()
                ? value : null;
        Module markFound = ModuleManager.getInstance().getModule("Watermark");
        WatermarkModule watermark = markFound instanceof WatermarkModule value
                && value.isEnabled() ? value : null;
        watermarkLayoutVisible = false;

        if (watermark != null) {
            renderWatermark(graphics, watermark,
                    createBrand(watermark, NicknameManager.getNickname().isBlank()
                            ? player.getName().getString() : NicknameManager.getNickname()),
                    client, player, "New");
        } else {
            animationWasEnabled = false;
        }

        if (hud != null && hud.keybinds.isEnabled()) {
            float keyScale = hud.keybindScale.getValue().floatValue();
            int keyY = MARGIN;
            if (watermark != null
                    && "Top Left".equals(watermark.position.getValue())
                    && watermark.x.getValue() <= 0.0
                    && watermark.y.getValue() <= 0.0
                    && hud.keybindX.getValue() <= 0.0
                    && hud.keybindY.getValue() <= 0.0
                    && watermarkLayoutVisible) {
                keyY = (int) Math.ceil(
                        (watermarkLocalBottom * watermarkLayoutScale + 8.0) / keyScale
                );
            }
            drawKeybinds(graphics, keyScale, keyY, hud, "New");
        }

        if (false) {   // TargetHUD is its own module now (client.TargetHud)

            LivingEntity visibleTarget = null;
            if (client.screen instanceof ChatScreen) {
                visibleTarget = player;
            } else if (client.hitResult instanceof EntityHitResult hit) {
                Entity entity = hit.getEntity();
                if (entity instanceof LivingEntity living) {
                    visibleTarget = living;
                }
            }
            if (visibleTarget != null) {
                lastTarget = visibleTarget;
                targetHudAlpha = Math.min(1.0f, targetHudAlpha + 0.18f);
            } else {
                targetHudAlpha = Math.max(0.0f, targetHudAlpha - 0.08f);
            }
            if (lastTarget != null && targetHudAlpha > 0.0f) {
                drawTargetHud(graphics, lastTarget, hud, targetHudAlpha);
            } else if (targetHudAlpha <= 0.0f) {
                lastTarget = null;
            }
        } else {
            targetHudAlpha = 0.0f;
            lastTarget = null;
        }
    }

    // ------------------------------------------------------------
    // Shared HUD helpers
    // ------------------------------------------------------------

    private static float clampScale(double value) {
        return (float) Math.max(0.4, Math.min(1.6, value));
    }

    private static int healthColor(float ratio) {
        float r = Math.max(0.0f, Math.min(1.0f, ratio));
        return r > 0.5f
                ? ThemeManager.mix(0xFFF2C94C, 0xFF43D6A0, (r - 0.5f) * 2.0f)
                : ThemeManager.mix(0xFFEF4B4B, 0xFFF2C94C, r * 2.0f);
    }

    private static void drawGlassCard(GuiGraphics graphics, int x, int y,
                                      int width, int height, float opacity) {
        HudDrag.card(graphics, x, y, width, height, opacity);
    }

    private static final String[] HEART = {
            "..##.##..",
            ".#######.",
            "#########",
            "#########",
            ".#######.",
            "..#####..",
            "...###...",
            "....#...."
    };

    private static void drawHeart(GuiGraphics graphics, int x, int y, int color) {
        for (int row = 0; row < HEART.length; row++) {
            for (int col = 0; col < HEART[row].length(); col++) {
                if (HEART[row].charAt(col) == '#') {
                    graphics.fill(x + col, y + row, x + col + 1, y + row + 1, color);
                }
            }
        }
    }

    // ------------------------------------------------------------
    // Armor HUD
    // ------------------------------------------------------------

    private static void renderArmorHud(GuiGraphics graphics, Minecraft client,
                                       LocalPlayer player) {
        Module found = ModuleManager.getInstance().getModule("Armor HUD");
        if (!(found instanceof ArmorHudModule armor) || !armor.isEnabled()
                || player == null) {
            return;
        }

        float scale = clampScale(armor.scale.getValue());
        EquipmentSlot[] allSlots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET};
        List<EquipmentSlot> worn = new ArrayList<>();
        for (EquipmentSlot candidate : allSlots) {
            if (!player.getItemBySlot(candidate).isEmpty()) {
                worn.add(candidate);
            }
        }
        if (worn.isEmpty()) {
            // Hidden without armor; in the chat all slots show so the panel can be moved.
            if (!(client.screen instanceof ChatScreen)) {
                return;
            }
            worn.addAll(List.of(allSlots));
        }
        EquipmentSlot[] slots = worn.toArray(new EquipmentSlot[0]);

        int rowHeight = 22;
        int width = armor.showPercent.isEnabled() ? 108 : 84;
        int height = 8 + rowHeight * slots.length;

        int logicalWidth = (int) (graphics.guiWidth() / scale);
        int logicalHeight = (int) (graphics.guiHeight() / scale);
        int x = armor.x.getValue() > 0 ? armor.x.getValue().intValue() : MARGIN;
        int y = armor.y.getValue() > 0 ? armor.y.getValue().intValue()
                : Math.max(MARGIN, (logicalHeight - height) / 2);
        String preset = armor.position.getValue();
        if (preset.equals("Слева")) {
            x = MARGIN;
            y = (logicalHeight - height) / 2;
        } else if (preset.equals("Справа")) {
            x = logicalWidth - width - MARGIN;
            y = (logicalHeight - height) / 2;
        } else if (preset.equals("Над хотбаром")) {
            x = logicalWidth / 2 + 95;
            y = logicalHeight - height - MARGIN;
        }
        x = Math.max(0, Math.min(x, logicalWidth - width));
        y = Math.max(0, Math.min(y, logicalHeight - height));

        // Grabbing a preset panel in the chat turns it into a custom position.
        if (!preset.equals("Своя") && HudDrag.leftDown(client)) {
            double mx = HudDrag.mouseX(client) / scale;
            double my = HudDrag.mouseY(client) / scale;
            if (mx >= x && mx <= x + width && my >= y && my <= y + height) {
                armor.x.setValue((double) x);
                armor.y.setValue((double) y);
                armor.position.setValue("Своя");
                preset = "Своя";
            }
        }
        if (preset.equals("Своя")) {
            updateDrag(client, "armor", x, y, width, height, scale, armor.x, armor.y);
        }
        if (preset.equals("Своя")) {
            x = armor.x.getValue() > 0 ? armor.x.getValue().intValue() : x;
            y = armor.y.getValue() > 0 ? armor.y.getValue().intValue() : y;
        }
        x = Math.max(0, Math.min(x, logicalWidth - width));
        y = Math.max(0, Math.min(y, logicalHeight - height));

        armorLeft = x * scale;
        armorTop = y * scale;
        armorRight = armorLeft + width * scale;
        armorBottom = armorTop + height * scale;

        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);
            drawGlassCard(graphics, x, y, width, height, 1.0f);

            for (int i = 0; i < slots.length; i++) {
                ItemStack stack = player.getItemBySlot(slots[i]);
                int rowY = y + 4 + i * rowHeight;
                int centerY = rowY + rowHeight / 2;

                RenderUtils.rounded(graphics, x + 5, rowY + 2, 18, 18, 6,
                        ThemeManager.withAlpha(0xFFFFFFFF, 0x0E));

                if (stack.isEmpty()) {
                    graphics.fill(x + 11, centerY, x + 17, centerY + 1,
                            ThemeManager.withAlpha(0xFFFFFFFF, 0x30));
                    continue;
                }

                graphics.renderItem(stack, x + 6, rowY + 3);

                int barX = x + 28;
                int barW = armor.showPercent.isEnabled() ? width - 28 - 38 : width - 28 - 8;
                if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
                    float ratio = 1.0f - stack.getDamageValue()
                            / (float) stack.getMaxDamage();
                    ratio = Math.max(0.0f, Math.min(1.0f, ratio));
                    int color = healthColor(ratio);

                    RenderUtils.rounded(graphics, barX, centerY - 2, barW, 4, 2,
                            ThemeManager.withAlpha(0xFFFFFFFF, 0x18));
                    RenderUtils.rounded(graphics, barX, centerY - 2,
                            Math.max(2, Math.round(barW * ratio)), 4, 2, color);

                    if (armor.showPercent.isEnabled()) {
                        String percent = Math.round(ratio * 100.0f) + "%";
                        drawText(graphics, percent,
                                x + width - 7 - tw(percent, SMALL_SIZE, true),
                                centerY, SMALL_SIZE, color, true);
                    }
                } else {
                    RenderUtils.rounded(graphics, barX, centerY - 2, barW, 4, 2,
                            ThemeManager.withAlpha(ThemeManager.accent(), 0x80));
                }
            }
        } finally {
            pose.popMatrix();
        }
    }

    // ------------------------------------------------------------
    // Target HUD
    // ------------------------------------------------------------

    private static void drawHead(GuiGraphics graphics, LivingEntity target,
                                 int x, int y, int size) {
        RenderUtils.rounded(graphics, x, y, size, size, 8,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x12));

        if (target instanceof AbstractClientPlayer player) {
            PlayerFaceRenderer.draw(graphics, player.getSkin(),
                    x + 2, y + 2, size - 4);
        } else {
            InventoryScreen.renderEntityInInventoryFollowsMouse(graphics,
                    x + 1, y + 1, x + size - 1, y + size - 1, 11, 0.0625f,
                    x + size / 2.0f, y + size / 2.0f, target);
        }
    }

    private static void drawTargetHud(GuiGraphics graphics, LivingEntity target,
                                      HudModule hud, float alpha) {
        Minecraft client = Minecraft.getInstance();
        float scale = clampScale(hud.targetScale.getValue());

        List<ItemStack> gear = new ArrayList<>();
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD,
                EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
                EquipmentSlot.MAINHAND}) {
            ItemStack piece = target.getItemBySlot(slot);
            if (!piece.isEmpty()) {
                gear.add(piece);
            }
        }
        boolean hasGear = !gear.isEmpty();

        int width = 160;
        int height = hasGear ? 58 : 44;
        int logicalWidth = (int) (graphics.guiWidth() / scale);
        int logicalHeight = (int) (graphics.guiHeight() / scale);
        int x = hud.targetX.getValue() > 0
                ? hud.targetX.getValue().intValue() : (logicalWidth - width) / 2;
        int y = hud.targetY.getValue() > 0
                ? hud.targetY.getValue().intValue() : logicalHeight * 5 / 8;
        x = Math.max(0, Math.min(x, logicalWidth - width));
        y = Math.max(0, Math.min(y, logicalHeight - height));

        updateDrag(client, "target", x, y, width, height, scale,
                hud.targetX, hud.targetY);
        x = hud.targetX.getValue() > 0 ? hud.targetX.getValue().intValue() : x;
        y = hud.targetY.getValue() > 0 ? hud.targetY.getValue().intValue() : y;
        x = Math.max(0, Math.min(x, logicalWidth - width));
        y = Math.max(0, Math.min(y, logicalHeight - height));

        targetLeft = x * scale;
        targetTop = y * scale;
        targetRight = targetLeft + width * scale;
        targetBottom = targetTop + height * scale;

        float maxHealth = Math.max(1.0f, target.getMaxHealth());
        float health = Math.max(0.0f, Math.min(maxHealth, target.getHealth()));
        if (healthOwner != target || shownHealth < 0.0f) {
            healthOwner = target;
            shownHealth = health;
        } else {
            shownHealth += (health - shownHealth) * 0.15f;
        }
        float ratio = Math.max(0.0f, Math.min(1.0f, shownHealth / maxHealth));
        int color = ThemeManager.withAlpha(healthColor(ratio), Math.round(255 * alpha));
        int textColor = ThemeManager.withAlpha(TEXT, Math.round(255 * alpha));

        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);
            drawGlassCard(graphics, x, y, width, height, alpha);

            drawHead(graphics, target, x + 7, y + (height - 30) / 2, 30);

            String name = target == client.player
                    && !NicknameManager.getNickname().isBlank()
                    ? NicknameManager.getNickname() : target.getName().getString();
            drawText(graphics, fitText(name, width - 52), x + 45, y + 14,
                    11.0f, textColor, true);

            int barY = y + 27;

            // Armor / held item row sits between the name and the health bar.
            if (hasGear) {
                int gearX = x + 45;
                int gearY = y + 22;
                for (ItemStack piece : gear) {
                    pose.pushMatrix();
                    pose.translate((float) gearX, (float) gearY);
                    pose.scale(0.75f, 0.75f);
                    graphics.renderItem(piece, 0, 0);
                    pose.popMatrix();

                    if (piece.isDamageableItem() && piece.getMaxDamage() > 0) {
                        float left = 1.0f - piece.getDamageValue()
                                / (float) piece.getMaxDamage();
                        left = Math.max(0.0f, Math.min(1.0f, left));
                        RenderUtils.rounded(graphics, gearX, gearY + 13, 12, 2, 1,
                                ThemeManager.withAlpha(0xFFFFFFFF, Math.round(0x20 * alpha)));
                        RenderUtils.rounded(graphics, gearX, gearY + 13,
                                Math.max(1, Math.round(12 * left)), 2, 1,
                                ThemeManager.withAlpha(healthColor(left),
                                        Math.round(255 * alpha)));
                    }
                    gearX += 17;
                }

                int armorPoints = target.getArmorValue();
                if (armorPoints > 0) {
                    String points = String.valueOf(armorPoints);
                    int pointsX = x + width - 9 - tw(points, SMALL_SIZE, true);
                    drawText(graphics, points, pointsX, gearY + 6, SMALL_SIZE,
                            textColor, true);
                    VectorIcons.draw(graphics, VectorIcons.Kind.SHIELD,
                            pointsX - 14, gearY + 0, 12,
                            ThemeManager.withAlpha(0xFF8FB4FF, Math.round(255 * alpha)));
                }
                barY = y + 44;
            }

            String hp = String.format(Locale.ROOT, "%.1f", health);
            int hpWidth = tw(hp, SMALL_SIZE, true);
            int blockWidth = 10 + 3 + hpWidth;
            int barX = x + 45;
            int barW = width - 45 - 9 - blockWidth - 6;

            RenderUtils.rounded(graphics, barX, barY, barW, 4, 2,
                    ThemeManager.withAlpha(0xFFFFFFFF, Math.round(0x18 * alpha)));
            if (ratio > 0.0f) {
                RenderUtils.rounded(graphics, barX, barY,
                        Math.max(2, Math.round(barW * ratio)), 4, 2, color);
            }

            int heartX = x + width - 9 - blockWidth;
            RenderUtils.heart(graphics, heartX, barY - 3, 10, color);
            drawText(graphics, hp, heartX + 13, barY + 2, SMALL_SIZE, color, true);
        } finally {
            pose.popMatrix();
        }
    }

    // ------------------------------------------------------------
    // Data helpers
    // ------------------------------------------------------------

    private static Item createPingItem(
            Minecraft client,
            LocalPlayer player
    ) {
        String value = "-";

        if (client.getConnection() != null) {
            PlayerInfo info = client.getConnection()
                    .getPlayerInfo(player.getUUID());

            if (info != null) {
                value = String.valueOf(info.getLatency());
            }
        }

        return new Item(
                Icon.NONE,
                value,
                value.equals("-") ? "" : "ms",
                true
        );
    }

    private static float updateSpeed(LocalPlayer player) {
        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;

        float raw = (float) (Math.sqrt(dx * dx + dz * dz) * 20.0);

        smoothedSpeed += (raw - smoothedSpeed) * 0.12f;

        if (smoothedSpeed < 0.05f) {
            smoothedSpeed = 0.0f;
        }

        return smoothedSpeed;
    }

    private static String serverName(Minecraft client) {
        ServerData data = client.getCurrentServer();

        if (data == null || data.ip == null || data.ip.isBlank()) {
            return "Singleplayer";
        }

        String ip = data.ip;

        return ip.length() > 24
                ? ip.substring(0, 23) + "…"
                : ip;
    }

    private static String modVersion() {
        if (cachedVersion == null) {
            cachedVersion = FabricLoader.getInstance()
                    .getModContainer("plaguev2")
                    .map(container ->
                            container.getMetadata()
                                    .getVersion()
                                    .getFriendlyString())
                    .orElse("1.0");
        }

        return cachedVersion;
    }

    private static final int WM_PAD = 5;
    private static final int WM_CHIP_HEIGHT = 18;
    private static final int WM_CHIP_GAP = 4;
    private static final int WM_ROW_GAP = 4;

    private static int chipWidth(Item item) {
        return itemWidth(item) + 16;
    }

    private static int drawChip(GuiGraphics graphics, Item item, int x, int y) {
        int width = chipWidth(item);
        int centerY = y + WM_CHIP_HEIGHT / 2;

        RenderUtils.rounded(graphics, x, y, width, WM_CHIP_HEIGHT, 7,
                ThemeManager.withAlpha(0xFFFFFFFF, 0x12));

        int cursor = x + 8;
        if (item.icon() != Icon.NONE) {
            drawIcon(graphics, item.icon(), cursor,
                    y + (WM_CHIP_HEIGHT - ICON_SIZE) / 2);
            cursor += ICON_SIZE + ICON_GAP;
        }
        drawText(graphics, item.value(), cursor, centerY, TEXT_SIZE, TEXT,
                item.bold());
        cursor += tw(item.value(), TEXT_SIZE, item.bold());
        if (!item.unit().isEmpty()) {
            drawText(graphics, item.unit(), cursor + UNIT_GAP, centerY,
                    TEXT_SIZE, MUTED, false);
        }
        return width;
    }

    /** Segmented glass bar: brand | fps | ping | time, chips with world info below. */
    private static void renderWatermark(
            GuiGraphics graphics,
            WatermarkModule watermark,
            Brand brand,
            Minecraft client,
            LocalPlayer player,
            String style
    ) {
        if ("Пилюли".equals(watermark.style.getValue())) {
            WatermarkPills.render(graphics, watermark, client, player);
            return;
        }
        float scale = Math.max(
                0.5f,
                Math.min(1.5f, watermark.scale.getValue().floatValue())
        );

        List<Item> head = new ArrayList<>();
        if (watermark.showFps.isEnabled()) {
            head.add(new Item(Icon.NONE, String.valueOf(client.getFps()), "fps", true));
        }
        if (watermark.showPing.isEnabled()) {
            head.add(createPingItem(client, player));
        }
        if (watermark.showTime.isEnabled()) {
            head.add(new Item(Icon.NONE,
                    java.time.LocalTime.now().format(
                            java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
                    "", true));
        }

        List<Item> chips = new ArrayList<>();
        if (watermark.showCoordinates.isEnabled()) {
            chips.add(new Item(Icon.PIN,
                    String.format(Locale.ROOT, "%d %d %d", player.getBlockX(),
                            player.getBlockY(), player.getBlockZ()), "", false));
        }
        if (watermark.showSpeed.isEnabled()) {
            chips.add(new Item(Icon.SPEED,
                    String.format(Locale.ROOT, "%.1f", updateSpeed(player)),
                    "bps", false));
        }
        if (watermark.showServer.isEnabled()) {
            chips.add(new Item(Icon.SERVER, serverName(client), "", false));
        }

        if (brand == null && head.isEmpty() && chips.isEmpty()) {
            return;
        }

        int brandWidth = brand == null ? 0 : pillWidth(Pill.ofBrand(brand));
        int headWidth = head.isEmpty() ? 0 : pillWidth(Pill.ofItems(head));
        int firstRow = brandWidth + headWidth
                + (brandWidth > 0 && headWidth > 0 ? 1 : 0);
        int chipRow = 0;
        for (Item chip : chips) {
            chipRow += chipWidth(chip);
        }
        chipRow += Math.max(0, chips.size() - 1) * WM_CHIP_GAP;

        int width = Math.max(firstRow, chipRow) + WM_PAD * 2;
        boolean firstVisible = firstRow > 0;
        int totalHeight = WM_PAD * 2
                + (firstVisible ? PILL_HEIGHT : 0)
                + (chips.isEmpty() ? 0
                : (firstVisible ? WM_ROW_GAP : 0) + WM_CHIP_HEIGHT);

        int logicalWidth = (int) (graphics.guiWidth() / scale);
        int logicalHeight = (int) (graphics.guiHeight() / scale);
        String position = watermark.position.getValue();
        boolean right = position.endsWith("Right");
        boolean bottom = position.startsWith("Bottom");
        int x = watermark.x.getValue() > 0
                ? watermark.x.getValue().intValue()
                : (right ? Math.max(MARGIN, logicalWidth - width - MARGIN) : MARGIN);
        int y = watermark.y.getValue() > 0
                ? watermark.y.getValue().intValue()
                : (bottom ? Math.max(MARGIN, logicalHeight - totalHeight - MARGIN) : MARGIN);
        updateDrag(client, "watermark", x, y, width, totalHeight, scale,
                watermark.x, watermark.y);
        x = watermark.x.getValue() > 0 ? watermark.x.getValue().intValue() : x;
        y = watermark.y.getValue() > 0 ? watermark.y.getValue().intValue() : y;
        // A saved absolute position may no longer fit (other window size,
        // rejoin): keep the whole panel on screen.
        x = Math.max(0, Math.min(x, logicalWidth - width));
        y = Math.max(0, Math.min(y, logicalHeight - totalHeight));
        watermarkScale = scale;
        watermarkLeft = x * scale;
        watermarkTop = y * scale;
        watermarkRight = watermarkLeft + width * scale;
        watermarkBottom = watermarkTop + totalHeight * scale;
        watermarkLocalBottom = y + totalHeight;
        watermarkLayoutScale = scale;
        watermarkLayoutVisible = true;

        int accent = ThemeManager.accent();

        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);

            // Soft shadow, accent tinted border, dark body, accent top line.
            RenderUtils.rounded(graphics, x - 2, y - 2, width + 4,
                    totalHeight + 4, 14, ThemeManager.withAlpha(0xFF000000, 0x28));
            RenderUtils.rounded(graphics, x, y, width, totalHeight, 12,
                    ThemeManager.mix(0xFF2A2D36, accent, 0.28f));
            RenderUtils.rounded(graphics, x + 1, y + 1, width - 2,
                    totalHeight - 2, 11,
                    ThemeManager.hudPanelColor());
            RenderUtils.rounded(graphics, x + 14, y, width - 28, 2, 1,
                    ThemeManager.withAlpha(accent, 0xC8));

            int rowX = x + WM_PAD;
            int rowY = y + WM_PAD;
            if (firstVisible) {
                if (brand != null) {
                    drawBrandContent(graphics, brand, rowX, rowY);
                    rowX += brandWidth;
                }
                if (!head.isEmpty()) {
                    if (brandWidth > 0) {
                        graphics.fill(rowX, rowY + 6, rowX + 1,
                                rowY + PILL_HEIGHT - 6,
                                ThemeManager.withAlpha(0xFFFFFFFF, 0x1C));
                        rowX += 1;
                    }
                    drawItemsContent(graphics, head, rowX, rowY);
                }
                rowY += PILL_HEIGHT + WM_ROW_GAP;
            }

            int chipX = x + WM_PAD;
            for (Item chip : chips) {
                chipX += drawChip(graphics, chip, chipX, rowY) + WM_CHIP_GAP;
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static void updateDrag(
            Minecraft client,
            String id,
            int x,
            int y,
            int width,
            int height,
            float scale,
            amnyam.plaguev2.setting.SliderSetting settingX,
            amnyam.plaguev2.setting.SliderSetting settingY
    ) {
        long window = client.getWindow().handle();
        boolean down = client.screen instanceof ChatScreen
                && GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT)
                == GLFW.GLFW_PRESS;
        double mouseX = client.mouseHandler.xpos()
                / client.getWindow().getGuiScale() / scale;
        double mouseY = client.mouseHandler.ypos()
                / client.getWindow().getGuiScale() / scale;

        if (!down) {
            if (id.equals(draggingPanel)) {
                draggingPanel = null;
            }
            return;
        }

        if (draggingPanel == null && mouseX >= x && mouseX <= x + width
                && mouseY >= y && mouseY <= y + height) {
            draggingPanel = id;
            dragOffsetX = mouseX - x;
            dragOffsetY = mouseY - y;
        }

        if (id.equals(draggingPanel)) {
            settingX.setValue(Math.max(0.0, mouseX - dragOffsetX));
            settingY.setValue(Math.max(0.0, mouseY - dragOffsetY));
        }
    }

    private static void drawKeybinds(
            GuiGraphics graphics,
            float scale,
            int y,
            HudModule hud,
            String style
    ) {
        List<Module> bound = ModuleManager.getInstance().getModules()
                .stream()
                .filter(module -> module.isEnabled()
                        && module.getKeyCode() != GLFW.GLFW_KEY_UNKNOWN
                        && !module.getName().equalsIgnoreCase("ClickGui")
                        && !module.getName().equalsIgnoreCase("HUD"))
                .toList();

        if (bound.isEmpty()) {
            return;
        }

        int visible = Math.min(7, bound.size());
        int rowCount = visible + (bound.size() > visible ? 1 : 0);
        int logicalWidth = (int) (graphics.guiWidth() / scale);
        int logicalHeight = (int) (graphics.guiHeight() / scale);
        int nameMax = 0;
        int badgeMax = 20;
        for (int i = 0; i < visible; i++) {
            Module entry = bound.get(i);
            nameMax = Math.max(nameMax, tw(entry.getName(), TEXT_SIZE, false));
            badgeMax = Math.max(badgeMax,
                    tw(keyName(entry.getKeyCode()), SMALL_SIZE, true) + 10);
        }
        int width = Math.min(logicalWidth - MARGIN * 2,
                Math.max(120, 20 + nameMax + 14 + badgeMax + 9));
        int rowHeight = 20;
        int height = 29 + rowCount * rowHeight + 6;
        int x = hud.keybindX.getValue() > 0
                ? hud.keybindX.getValue().intValue() : MARGIN;
        y = hud.keybindY.getValue() > 0
                ? hud.keybindY.getValue().intValue() : y;
        y = Math.max(MARGIN, Math.min(y, logicalHeight - height - MARGIN));
        updateDrag(Minecraft.getInstance(), "keybinds", x, y, width, height,
                scale, hud.keybindX, hud.keybindY);
        x = hud.keybindX.getValue() > 0
                ? hud.keybindX.getValue().intValue() : x;
        y = hud.keybindY.getValue() > 0
                ? hud.keybindY.getValue().intValue() : y;
        x = Math.max(0, Math.min(x, logicalWidth - width));
        y = Math.max(0, Math.min(y, logicalHeight - height));
        keybindScale = scale;
        keybindLeft = x * scale;
        keybindTop = y * scale;
        keybindRight = keybindLeft + width * scale;
        keybindBottom = keybindTop + height * scale;

        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale, scale);

            int accent = ThemeManager.accent();
            drawHudCardBackground(graphics, x, y, width, height, style, 1.0f);

            int titleY = y + 15;
            int iconX = x + 10;
            int iconY = y + 11;
            // Crisp 12x8 keyboard, built only from whole pixels.
            graphics.fill(iconX, iconY, iconX + 12, iconY + 8, accent);
            graphics.fill(iconX + 1, iconY + 1, iconX + 11, iconY + 7, 0xFF12141B);
            for (int key = 0; key < 4; key++) {
                graphics.fill(iconX + 2 + key * 2, iconY + 2,
                        iconX + 3 + key * 2, iconY + 3, 0xFFF0F3FA);
            }
            graphics.fill(iconX + 3, iconY + 4, iconX + 9, iconY + 5, 0xFFD8DFEB);

            drawText(graphics, "Keybinds", x + 28, titleY,
                    10.0f, TEXT, true);
            String count = String.valueOf(bound.size());
            int countWidth = Math.max(17, tw(count, SMALL_SIZE, true) + 8);
            int countX = x + width - 9 - countWidth;
            RenderUtils.rounded(graphics, countX, titleY - 7,
                    countWidth, 14, 5,
                    0x303B3E42);
            drawTextCentered(graphics, count, countX + countWidth / 2,
                    titleY, SMALL_SIZE, accent, true);

            graphics.fill(x + 10, y + 25, x + width - 10, y + 26,
                    ThemeManager.withAlpha(0xFFFFFFFF, 0x14));

            for (int i = 0; i < visible; i++) {
                Module module = bound.get(i);
                int rowY = y + 29 + i * rowHeight;
                int centerY = rowY + rowHeight / 2;
                int badgeWidth = Math.max(
                        20,
                        tw(keyName(module.getKeyCode()), SMALL_SIZE, true) + 10
                );
                int badgeX = x + width - 9 - badgeWidth;

                RenderUtils.rounded(
                        graphics, x + 10, centerY - 2, 4, 4, 2, TEXT
                );
                drawText(
                        graphics,
                        fitText(module.getName(), badgeX - x - 29),
                        x + 20,
                        centerY,
                        TEXT_SIZE,
                        TEXT,
                        false
                );
                RenderUtils.rounded(
                        graphics, badgeX, centerY - 7,
                        badgeWidth, 14, 5,
                        0x383B3E42
                );
                drawTextCentered(graphics, keyName(module.getKeyCode()),
                        badgeX + badgeWidth / 2, centerY, SMALL_SIZE, TEXT, true);
            }

            if (bound.size() > visible) {
                int centerY = y + 29 + visible * rowHeight + rowHeight / 2;
                drawText(
                        graphics,
                        "+ " + (bound.size() - visible) + " more",
                        x + 20,
                        centerY,
                        TEXT_SIZE,
                        MUTED,
                        false
                );
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static boolean resizeAt(double x, double y, double wheel) {
        if (HudDrag.resize(x, y, wheel > 0 ? 0.05 : -0.05)) {
            return true;
        }
        if (wheel == 0.0) return false;
        double step = wheel > 0.0 ? 0.05 : -0.05;
        Module wm = ModuleManager.getInstance().getModule("Watermark");
        if (wm instanceof WatermarkModule watermark && watermark.isEnabled()
                && x >= watermarkLeft && x <= watermarkRight
                && y >= watermarkTop && y <= watermarkBottom) {
            watermark.scale.setValue(watermark.scale.getValue() + step);
            return true;
        }
        Module hud = ModuleManager.getInstance().getModule("HUD");
        if (hud instanceof HudModule module && module.isEnabled()
                && module.keybinds.isEnabled() && x >= keybindLeft
                && x <= keybindRight && y >= keybindTop && y <= keybindBottom) {
            module.keybindScale.setValue(module.keybindScale.getValue() + step);
            return true;
        }
        if (hud instanceof HudModule module && module.isEnabled()
                && module.targetHud.isEnabled() && x >= targetLeft
                && x <= targetRight && y >= targetTop && y <= targetBottom) {
            module.targetScale.setValue(module.targetScale.getValue() + step);
            return true;
        }
        Module armorFound = ModuleManager.getInstance().getModule("Armor HUD");
        if (armorFound instanceof ArmorHudModule armor && armor.isEnabled()
                && x >= armorLeft && x <= armorRight
                && y >= armorTop && y <= armorBottom) {
            armor.scale.setValue(armor.scale.getValue() + step);
            return true;
        }
        return false;
    }

    private static String fitText(String value, int maxWidth) {
        if (tw(value, TEXT_SIZE, false) <= maxWidth) {
            return value;
        }

        String shortened = value;
        while (!shortened.isEmpty()
                && tw(shortened + "…", TEXT_SIZE, false) > maxWidth) {
            shortened = shortened.substring(0, shortened.length() - 1);
        }
        return shortened.isEmpty() ? "…" : shortened + "…";
    }

    private static String keyName(int key) {
        if (key >= Module.MOUSE_BIND_BASE && key < Module.MOUSE_BIND_BASE + 8) {
            return key - Module.MOUSE_BIND_BASE == GLFW.GLFW_MOUSE_BUTTON_MIDDLE
                    ? "M3" : "M" + (key - Module.MOUSE_BIND_BASE + 1);
        }
        String name = GLFW.glfwGetKeyName(key, 0);
        if (name != null && !name.isBlank()) {
            return name.toUpperCase(Locale.ROOT);
        }

        return switch (key) {
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "L-SHIFT";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "R-SHIFT";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "L-CTRL";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "R-CTRL";
            case GLFW.GLFW_KEY_LEFT_ALT -> "L-ALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "R-ALT";
            default -> "KEY";
        };
    }

    // ------------------------------------------------------------
    // Brand and typewriter animation
    // ------------------------------------------------------------

    private static Brand createBrand(
            WatermarkModule watermark,
            String owner
    ) {
        boolean animate =
                watermark.showName.isEnabled()
                        && watermark.animation.isEnabled();

        boolean logo = watermark.showLogo.isEnabled();

        String version = watermark.showVersion.isEnabled()
                ? "v" + modVersion()
                : "";

        if (animate) {
            String text = updateAnimation(owner);

            boolean cursor =
                    animationPhase != AnimationPhase.HOLD
                            && System.currentTimeMillis() / 300L % 2L == 0L;

            int reserve = Math.max(
                    tw(BRAND_NAME, BRAND_SIZE, true),
                    tw(owner, BRAND_SIZE, true)
            ) + 4;

            return new Brand(
                    text,
                    version,
                    showingBrand,
                    logo,
                    cursor,
                    reserve
            );
        }

        animationWasEnabled = false;

        String text = watermark.showName.isEnabled()
                ? BRAND_NAME + " · " + owner
                : BRAND_NAME;

        return new Brand(
                text,
                version,
                true,
                logo,
                false,
                tw(text, BRAND_SIZE, true)
        );
    }

    private static String updateAnimation(String owner) {
        long now = System.currentTimeMillis();

        if (!animationWasEnabled) {
            animationWasEnabled = true;

            showingBrand = true;

            animationPhase = AnimationPhase.HOLD;

            visibleLength = BRAND_NAME.length();

            phaseStart = now;
        }

        String full = showingBrand ? BRAND_NAME : owner;

        long elapsed = now - phaseStart;

        switch (animationPhase) {
            case HOLD -> {
                visibleLength = full.length();

                if (elapsed >= HOLD_DURATION) {
                    animationPhase = AnimationPhase.DELETING;
                    phaseStart = now;
                }
            }

            case DELETING -> {
                visibleLength = Math.max(
                        0,
                        full.length() - (int) (elapsed / DELETE_SPEED)
                );

                if (visibleLength == 0) {
                    showingBrand = !showingBrand;

                    animationPhase = AnimationPhase.TYPING;
                    phaseStart = now;
                }
            }

            case TYPING -> {
                visibleLength = Math.min(
                        full.length(),
                        (int) (elapsed / TYPE_SPEED)
                );

                if (visibleLength >= full.length()) {
                    visibleLength = full.length();

                    animationPhase = AnimationPhase.HOLD;
                    phaseStart = now;
                }
            }
        }

        full = showingBrand ? BRAND_NAME : owner;

        int safeLength = Math.max(
                0,
                Math.min(visibleLength, full.length())
        );

        return full.substring(0, safeLength);
    }

    // ------------------------------------------------------------
    // Text helpers
    // ------------------------------------------------------------

    private static int tw(
            String text,
            float size,
            boolean bold
    ) {
        return SystemFontRenderer.width(text, size, bold);
    }

    private static int textY(
            int centerY,
            float size
    ) {
        return centerY - Math.round(size * 0.35f) - 1;
    }

    private static void drawText(
            GuiGraphics graphics,
            String text,
            int x,
            int centerY,
            float size,
            int color,
            boolean bold
    ) {
        if (text == null || text.isEmpty()) {
            return;
        }

        SystemFontRenderer.draw(
                graphics,
                text,
                x,
                textY(centerY, size),
                size,
                color,
                bold
        );
    }

    private static void drawTextCentered(
            GuiGraphics graphics,
            String text,
            int centerX,
            int centerY,
            float size,
            int color,
            boolean bold
    ) {
        drawText(
                graphics,
                text,
                centerX - tw(text, size, bold) / 2,
                centerY,
                size,
                color,
                bold
        );
    }

    // ------------------------------------------------------------
    // Measurements
    // ------------------------------------------------------------

    private static int itemWidth(Item item) {
        int result = 0;

        if (item.icon() != Icon.NONE) {
            result += ICON_SIZE + ICON_GAP;
        }

        result += tw(item.value(), TEXT_SIZE, item.bold());

        if (!item.unit().isEmpty()) {
            result += UNIT_GAP + tw(item.unit(), TEXT_SIZE, false);
        }

        return result;
    }

    private static int pillWidth(Pill pill) {
        Brand brand = pill.brand();

        if (brand != null) {
            int result = brand.logo()
                    ? BADGE_INSET + BADGE_SIZE + BADGE_GAP
                    : PAD;

            result += brand.textWidth();

            if (!brand.version().isEmpty()) {
                result += VERSION_GAP
                        + tw(brand.version(), SMALL_SIZE, false);
            }

            return result + PAD;
        }

        int result = PAD * 2;

        List<Item> items = pill.items();

        for (int i = 0; i < items.size(); i++) {
            result += itemWidth(items.get(i));

            if (i > 0) {
                result += ITEM_GAP * 2 + 1;
            }
        }

        return result;
    }

    // ------------------------------------------------------------
    // Drawing
    // ------------------------------------------------------------

    private static void drawHudCardBackground(
            GuiGraphics graphics,
            int x,
            int y,
            int width,
            int height,
            String style,
            float opacity
    ) {
        HudDrag.card(graphics, x, y, width, height, opacity);
    }

    private static void drawBrandContent(
            GuiGraphics graphics,
            Brand brand,
            int x,
            int y
    ) {
        int centerY = y + PILL_HEIGHT / 2;

        int textX;

        if (brand.logo()) {
            int badgeX = x + BADGE_INSET;
            int badgeY = y + (PILL_HEIGHT - BADGE_SIZE) / 2;

            RenderUtils.rounded(
                    graphics,
                    badgeX,
                    badgeY,
                    BADGE_SIZE,
                    BADGE_SIZE,
                    7,
                    ThemeManager.accent()
            );

            drawTextCentered(
                    graphics,
                    "P",
                    badgeX + BADGE_SIZE / 2,
                    centerY,
                    11.0f,
                    0xFF0E1220,
                    true
            );

            textX = x + BADGE_INSET + BADGE_SIZE + BADGE_GAP;

        } else {
            textX = x + PAD;
        }

        drawText(
                graphics,
                brand.text(),
                textX,
                centerY,
                BRAND_SIZE,
                TEXT,
                true
        );

        if (brand.cursor()) {
            drawText(
                    graphics,
                    "|",
                    textX + tw(brand.text(), BRAND_SIZE, true) + 1,
                    centerY,
                    BRAND_SIZE,
                    ThemeManager.accent(),
                    false
            );
        }

        if (brand.versionVisible() && !brand.version().isEmpty()) {
            drawText(
                    graphics,
                    brand.version(),
                    textX + brand.textWidth() + VERSION_GAP,
                    centerY,
                    SMALL_SIZE,
                    ThemeManager.accent(),
                    false
            );
        }
    }

    private static void drawItemsContent(
            GuiGraphics graphics,
            List<Item> items,
            int x,
            int y
    ) {
        int centerY = y + PILL_HEIGHT / 2;

        int cursorX = x + PAD;

        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);

            if (i > 0) {
                cursorX += ITEM_GAP;

                graphics.fill(
                        cursorX,
                        y + 6,
                        cursorX + 1,
                        y + PILL_HEIGHT - 6,
                        ThemeManager.withAlpha(0xFFFFFFFF, 0x1C)
                );

                cursorX += 1 + ITEM_GAP;
            }

            if (item.icon() != Icon.NONE) {
                drawIcon(
                        graphics,
                        item.icon(),
                        cursorX,
                        y + (PILL_HEIGHT - ICON_SIZE) / 2
                );

                cursorX += ICON_SIZE + ICON_GAP;
            }

            drawText(
                    graphics,
                    item.value(),
                    cursorX,
                    centerY,
                    TEXT_SIZE,
                    TEXT,
                    item.bold()
            );

            cursorX += tw(item.value(), TEXT_SIZE, item.bold());

            if (!item.unit().isEmpty()) {
                cursorX += UNIT_GAP;

                drawText(
                        graphics,
                        item.unit(),
                        cursorX,
                        centerY,
                        TEXT_SIZE,
                        MUTED,
                        false
                );

                cursorX += tw(item.unit(), TEXT_SIZE, false);
            }
        }
    }

    // ------------------------------------------------------------
    // Icons (10x10)
    // ------------------------------------------------------------

    private static void drawIcon(
            GuiGraphics graphics,
            Icon icon,
            int x,
            int y
    ) {
        int color = MUTED;

        int hole = ThemeManager.withAlpha(
                ThemeManager.hudPanelColor(),
                0xFF
        );

        switch (icon) {
            case USER -> {
                RenderUtils.rounded(graphics, x + 2, y, 6, 6, 3, color);
                RenderUtils.rounded(graphics, x, y + 6, 10, 4, 2, color);
            }

            case PIN -> VectorIcons.draw(graphics, VectorIcons.Kind.PIN,
                    x, y, ICON_SIZE, color);

            case SPEED -> VectorIcons.draw(graphics, VectorIcons.Kind.SPEED,
                    x, y, ICON_SIZE, color);

            case SERVER -> VectorIcons.draw(graphics, VectorIcons.Kind.SERVER,
                    x, y, ICON_SIZE, color);

            default -> {
            }
        }
    }
}