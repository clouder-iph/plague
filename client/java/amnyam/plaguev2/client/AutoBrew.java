package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoBrewModule;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java port of the "AutoBrew" WILD script: brews in the stands around the
 * player, combines on an anvil, drinks invisibility and sells through
 * /ah sellgui. It is a step machine: every step is a check that runs each
 * tick until it moves on to the next step or times out.
 */
public final class AutoBrew {

    private static final class Timer {
        private long start = System.currentTimeMillis();

        void reset() {
            start = System.currentTimeMillis();
        }

        boolean passed(long ms) {
            return System.currentTimeMillis() - start >= ms;
        }
    }

    private static final class Stand {
        BlockPos pos;
        double distance;
        final Timer clock = new Timer();
        String label;
        String out;
        int num;
        int nextStage;
        int conflicts;
        long ms;
        long cooldown = -1L;
        boolean visited;
        Runnable recheck;
        Runnable resume;
    }

    private static final class Drinking {
        int src;
        int hot;
        int old;
        int count;
        String kind;
        String saved;
        double before;
        boolean started;
    }

    private static final class Run {
        String goal;
        boolean sell;
        boolean audit;
        String price;
        int pack;

        String name = "";
        Runnable step;
        long limit = 9000L;

        int containerId = -1;
        int size;
        Object work;

        int room;
        int lots;
        boolean opening;
        boolean full;
        boolean listing;
        boolean relisting;
        boolean ack;
        boolean sipped;
        boolean round;
        int lastReady = -1;
        int lastNeeded = -1;
        int lastVisit;
        String missing;

        List<Stand> stands;
        final Map<String, Integer> used = new HashMap<>();
        Drinking drinking;
    }

    /** A failed check: stops the module with this message. */
    private static final class Stop extends RuntimeException {
        Stop(String message) {
            super(message);
        }
    }

    private static final Map<String, String[][]> RECIPES = Map.of(
            "inv8", new String[][] {{"nether_wart", "awkward"}, {"golden_carrot", "night_vision1"},
                    {"fermented_spider_eye", "inv1"}, {"redstone", "inv8"}},
            "strength2", new String[][] {{"nether_wart", "awkward"}, {"blaze_powder", "strength1"},
                    {"glowstone_dust", "strength2"}},
            "speed2", new String[][] {{"nether_wart", "awkward"}, {"sugar", "speed1"},
                    {"glowstone_dust", "speed2"}});

    private static final Map<String, String> NAMES = Map.of(
            "nether_wart", "адский нарост",
            "golden_carrot", "золотая морковь",
            "fermented_spider_eye", "маринованный паучий глаз",
            "redstone", "редстоун",
            "blaze_powder", "огненный порошок",
            "sugar", "сахар",
            "glowstone_dust", "светокаменная пыль");

    private static final Timer jumpClock = new Timer();
    private static final Timer audit = new Timer();
    private static final Timer tick = new Timer();
    private static final Timer timeout = new Timer();
    private static final Timer auction = new Timer();
    private static final Timer sip = new Timer();

    private static boolean registered;
    private static Minecraft mc;
    private static AutoBrewModule m;
    private static Run r;
    private static int jumpTicks;

    private AutoBrew() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(AutoBrew::update);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> onChat(message));
    }

    // ------------------------------------------------------------ main loop

    private static void update(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("AutoBrew");
        if (!(found instanceof AutoBrewModule module)) {
            return;
        }
        mc = client;
        m = module;

        if (jumpTicks > 0 && --jumpTicks == 0) {
            client.options.keyJump.setDown(false);
        }

        if (!module.isEnabled()) {
            if (r != null) {
                restore();
                r = null;
            }
            return;
        }

        LocalPlayer player = client.player;
        if (player == null || client.level == null || client.gameMode == null) {
            r = null;
            module.setEnabled(false);
            return;
        }

        try {
            if (r == null) {
                start();
                return;
            }
            if (!player.isAlive()) {
                stop("Игрок недоступен");
                return;
            }
            if (r.drinking != null && r.drinking.started) {
                // Keep the use key held only while the potion is being drunk.
                client.options.keyUse.setDown(player.isUsingItem() || !sip.passed(600));
            }

            // A window closed on its own: never repeat the last click, read again.
            if (r.work != null && !containerOpen()) {
                recoverClosed();
                return;
            }
            if (timeout.passed(r.limit)) {
                stop(r.name + " • истекло время ожидания");
                return;
            }
            if (tick.passed((long) (double) m.delay.getValue()) && r.step != null) {
                r.step.run();
            }
        } catch (Stop stop) {
            stop(stop.getMessage());
        } catch (RuntimeException exception) {
            exception.printStackTrace();
            stop("Ошибка: " + exception);
        }
    }

    private static void start() {
        long price = m.priceMillions.getValue().longValue() * 1_000_000L
                + m.priceThousands.getValue().longValue() * 1_000L;
        if (m.sell.isEnabled() && price <= 0L) {
            stop("Задай цену лота (миллионы и тысячи)");
            return;
        }
        r = new Run();
        r.goal = AutoBrewModule.INVIS.equals(m.mode.getValue()) ? "inv8" : "combo";
        r.sell = m.sell.isEnabled();
        r.audit = r.sell;
        r.price = String.valueOf(price);
        r.pack = m.pack.getValue().intValue();
        auction.reset();
        jumpClock.reset();
        say("Закрой меню. Режим • " + m.mode.getValue());
        step("Ожидание закрытия меню", AutoBrew::plan, 60_000L);
    }

    private static void recoverClosed() {
        if (!idle()) {
            if (timeout.passed(r.limit)) {
                stop("Закрой постороннее окно");
            }
            return;
        }
        if (count(hand()) > 0) {
            stop("Окно закрылось с предметом на курсоре. Проверь инвентарь.");
            return;
        }
        Object job = r.work;
        r.work = null;
        r.containerId = -1;
        if (job instanceof Stand stand) {
            String out = stand.out;
            int num = stand.num;
            say(stand.label + " закрылась. Перепроверяю бутылочки.");
            step("Повторное открытие стойки", () -> {
                if (timeout.passed(1000) && idle()) {
                    stand.out = null;
                    stand.nextStage = 0;
                    if (out != null) {
                        brew(out, num, stand);
                    } else {
                        plan();
                    }
                }
            });
        } else {
            say("Наковальня закрылась. Перепроверяю инвентарь.");
            step("Возврат с наковальни", () -> {
                if (timeout.passed(1200)) {
                    plan();
                }
            });
        }
    }

    private static void stop(String message) {
        say("Остановка • " + message);
        restore();
        r = null;
        m.setEnabled(false);
    }

    private static void say(String text) {
        if (mc.player != null) {
            mc.player.displayClientMessage(
                    Component.literal("§b[AutoBrew] §f" + text), false);
        }
    }

    private static void step(String name, Runnable action) {
        step(name, action, 9000L);
    }

    private static void step(String name, Runnable action, long limit) {
        r.name = name;
        r.step = action;
        r.limit = limit;
        tick.reset();
        timeout.reset();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new Stop(message);
        }
    }

    // ------------------------------------------------------------ items

    private static int count(ItemStack stack) {
        return stack == null || stack.isEmpty() ? 0 : stack.getCount();
    }

    private static ItemStack inv(int slot) {
        return mc.player.getInventory().getItem(slot);
    }

    private static ItemStack hand() {
        return mc.player.containerMenu.getCarried();
    }

    private static boolean containerOpen() {
        return mc.screen != null && mc.player.containerMenu != mc.player.inventoryMenu;
    }

    private static int containerSize() {
        return mc.player.containerMenu.slots.size() - 36;
    }

    private static ItemStack box(int slot) {
        AbstractContainerMenu menu = mc.player.containerMenu;
        return containerOpen() && slot < containerSize()
                ? menu.getSlot(slot).getItem() : ItemStack.EMPTY;
    }

    private static String norm(String text) {
        return text == null ? "" : text.replaceAll("§.", "").toLowerCase();
    }

    private static boolean has(String text, String part) {
        return text.contains(part);
    }

    private static boolean hasAny(String text, String... parts) {
        for (String part : parts) {
            if (text.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static String label(ItemStack stack) {
        Component custom = stack.get(DataComponents.CUSTOM_NAME);
        return norm((custom == null ? "" : custom.getString()) + " "
                + stack.getHoverName().getString());
    }

    private static List<String> lore(ItemStack stack) {
        List<String> lines = new ArrayList<>();
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) {
            for (Component line : lore.lines()) {
                lines.add(norm(line.getString()));
            }
        }
        return lines;
    }

    private static String kind(ItemStack stack) {
        if (count(stack) == 0) {
            return "-";
        }
        if (!stack.is(Items.POTION)) {
            return itemId(stack);
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) {
            return "unknown";
        }
        int n = 0;
        int strength = 0;
        int speed = 0;
        int invisibility = 0;
        int night = 0;
        int invisibilityDuration = 0;
        for (MobEffectInstance effect : contents.getAllEffects()) {
            n++;
            int level = effect.getAmplifier() + 1;
            if (effect.getEffect().equals(MobEffects.STRENGTH)) {
                strength = level;
            } else if (effect.getEffect().equals(MobEffects.SPEED)) {
                speed = level;
            } else if (effect.getEffect().equals(MobEffects.INVISIBILITY)) {
                invisibility = level;
                invisibilityDuration = effect.getDuration();
            } else if (effect.getEffect().equals(MobEffects.NIGHT_VISION)) {
                night = level;
            }
        }
        if (n == 2 && strength == 3 && speed == 3) {
            return "combo";
        }
        if (n == 1) {
            if (invisibility == 2) {
                return "inv2";
            }
            if (invisibility == 1) {
                return invisibilityDuration == 9600 ? "inv8" : "inv1";
            }
            if (strength > 0) {
                return "strength" + strength;
            }
            if (speed > 0) {
                return "speed" + speed;
            }
            if (night > 0) {
                return "night_vision" + night;
            }
        } else if (n == 0) {
            String name = norm(stack.getHoverName().getString());
            if (contents.is(Potions.WATER) || name.equals("бутылочка воды")
                    || name.equals("бутылочка с водой")) {
                return "water";
            }
            if (contents.is(Potions.AWKWARD) || name.equals("мутное зелье")
                    || name.equals("грубое зелье")) {
                return "awkward";
            }
        }
        return "unknown";
    }

    /** Inventory slot holding this kind, or -1. */
    private static int find(String k) {
        for (int i = 0; i < 36; i++) {
            if (kind(inv(i)).equals(k)) {
                return i;
            }
        }
        return -1;
    }

    private static int total(String k) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            if (kind(inv(i)).equals(k)) {
                n += count(inv(i));
            }
        }
        return n;
    }

    // ------------------------------------------------------------ clicks

    private static void click(int menuSlot, int button, ClickType type) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,
                menuSlot, button, type, mc.player);
    }

    /** Menu slot index of an inventory slot in the currently open menu. */
    private static int menuSlot(int inventorySlot) {
        if (mc.player.containerMenu == mc.player.inventoryMenu) {
            return inventorySlot < 9 ? 36 + inventorySlot : inventorySlot;
        }
        return containerSize() + (inventorySlot < 9 ? 27 + inventorySlot : inventorySlot - 9);
    }

    /** Left click: pick the stack up, or put the carried stack down. */
    private static void pickup(int inventorySlot) {
        click(menuSlot(inventorySlot), 0, ClickType.PICKUP);
    }

    // ------------------------------------------------------------ windows

    private static boolean idle() {
        return mc.screen == null && mc.player.containerMenu == mc.player.inventoryMenu;
    }

    private static void clear() {
        check(count(hand()) == 0, "Проверь предмет на курсоре");
    }

    private static void window(int n) {
        check(containerOpen() && containerSize() == n, "Окно изменилось");
        if (r.containerId >= 0) {
            check(mc.player.containerMenu.containerId == r.containerId, "Сменился контейнер");
        }
        if (n == 3) {
            check(mc.screen instanceof AnvilScreen, "Нужна наковальня");
        }
        if (n == 54 || n == 18) {
            check(mc.screen instanceof ContainerScreen, "Нужно меню аукциона");
        }
    }

    private static void lock(int n) {
        r.containerId = mc.player.containerMenu.containerId;
        r.size = n;
        window(n);
    }

    private static void close() {
        clear();
        r.work = null;
        if (containerOpen()) {
            window(r.size);
            mc.player.closeContainer();
        }
        r.containerId = -1;
        step("Закрытие окна", () -> {
            if (idle()) {
                plan();
            }
        });
    }

    private static boolean visible(BlockPos pos) {
        BlockHitResult hit = mc.level.clip(new ClipContext(mc.player.getEyePosition(),
                Vec3.atCenterOf(pos), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                mc.player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }

    private static double reach(BlockPos pos) {
        double dx = pos.getX() + 0.5 - mc.player.getX();
        double dy = pos.getY() + 0.5 - mc.player.getY() - 1.6;
        double dz = pos.getZ() + 0.5 - mc.player.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private static List<BlockPos> around() {
        List<BlockPos> list = new ArrayList<>();
        BlockPos origin = mc.player.blockPosition();
        for (int x = -4; x <= 4; x++) {
            for (int y = -3; y <= 5; y++) {
                for (int z = -4; z <= 4; z++) {
                    BlockPos pos = origin.offset(x, y, z);
                    if (reach(pos) <= 16.0) {
                        list.add(pos);
                    }
                }
            }
        }
        return list;
    }

    private static BlockPos nearestAnvil() {
        BlockPos best = null;
        for (BlockPos pos : around()) {
            if (mc.level.getBlockState(pos).is(BlockTags.ANVIL) && visible(pos)
                    && (best == null || reach(pos) < reach(best))) {
                best = pos;
            }
        }
        return best;
    }

    private static final class Opening {
        int tries;
        boolean aiming;
        final Timer delay = new Timer();
        BlockPos pos;
        Direction side;
    }

    private static boolean onTarget(Opening o) {
        return mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(o.pos);
    }

    /** Turns to the block and picks a visible height on it (stands are thin). */
    private static void aimAt(Opening o, boolean stand) {
        double[] heights = stand ? new double[] {0.45, 0.75, 0.16, 0.06}
                : new double[] {0.8, 0.45, 0.17};
        double height = heights[0];
        o.side = null;
        Vec3 eye = mc.player.getEyePosition();
        for (double h : heights) {
            Vec3 point = new Vec3(o.pos.getX() + 0.5, o.pos.getY() + h, o.pos.getZ() + 0.5);
            Vec3 past = point.add(point.subtract(eye).normalize().scale(0.3));
            BlockHitResult ray = mc.level.clip(new ClipContext(eye, past,
                    ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
            if (ray.getType() == HitResult.Type.BLOCK && ray.getBlockPos().equals(o.pos)) {
                height = h;
                o.side = ray.getDirection();
                break;
            }
        }
        double dx = o.pos.getX() + 0.5 - eye.x;
        double dy = o.pos.getY() + height - eye.y;
        double dz = o.pos.getZ() + 0.5 - eye.z;
        mc.player.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }

    private static void attempt(Opening o, Stand at, String name) {
        boolean stand = at != null;
        if (!idle() || count(hand()) > 0 || mc.player.isUsingItem()) {
            return;
        }
        if (mc.player.isShiftKeyDown()) {
            r.name = "Отпусти Shift • " + name;
            return;
        }
        if (!o.aiming) {
            if (stand) {
                o.pos = at.pos;
            } else if (mc.hitResult instanceof BlockHitResult hit
                    && mc.level.getBlockState(hit.getBlockPos()).is(BlockTags.ANVIL)) {
                o.pos = hit.getBlockPos();
            } else {
                o.pos = nearestAnvil();
            }
            o.delay.reset();
            if (o.pos == null) {
                r.name = "Не вижу наковальню в радиусе 4 блоков";
                return;
            }
            if (!onTarget(o)) {
                aimAt(o, stand);
                o.aiming = true;
                return;
            }
        }
        o.aiming = false;
        check(stand ? mc.level.getBlockState(o.pos).is(Blocks.BREWING_STAND)
                : mc.level.getBlockState(o.pos).is(BlockTags.ANVIL), name + " • блок исчез");
        o.tries++;
        o.delay.reset();

        BlockHitResult hit;
        if (onTarget(o) && o.tries != 2 && mc.crosshairPickEntity == null) {
            hit = (BlockHitResult) mc.hitResult;
        } else {
            Direction side = o.side != null ? o.side : Direction.UP;
            Vec3 point = Vec3.atCenterOf(o.pos).add(side.getStepX() * 0.5,
                    side.getStepY() * 0.5, side.getStepZ() * 0.5);
            hit = new BlockHitResult(point, side, o.pos, false);
        }
        InteractionResult result = mc.gameMode.useItemOn(mc.player,
                InteractionHand.MAIN_HAND, hit);
        mc.player.swing(InteractionHand.MAIN_HAND);
        r.name = name + " • " + (result == InteractionResult.FAIL ? "ПКМ отклонён" : "жду окно")
                + " • " + o.tries + "/3";
        if (o.tries == 2) {
            say(r.name);
        }
    }

    private static void openBlock(int n, Runnable then, Stand at) {
        boolean stand = n == 5;
        String name = stand ? at.label : "Наковальня";
        Opening o = new Opening();
        r.work = null;
        step("Открытие • " + name, () -> {
            if (containerOpen()) {
                if (containerSize() != n) {
                    r.name = name + " • открыто другое окно";
                    return;
                }
                if (stand) {
                    String title = title();
                    if (!(mc.screen instanceof BrewingStandScreen)
                            && !hasAny(title, "вароч", "зельевар", "brew")) {
                        r.name = name + " • не распознано окно " + title;
                        return;
                    }
                } else if (!(mc.screen instanceof AnvilScreen)) {
                    return;
                }
                clear();
                lock(n);
                r.work = stand ? at : "anvil";
                then.run();
                return;
            }
            if (o.tries < 3 && (o.aiming || o.delay.passed(1800))) {
                attempt(o, stand ? at : null, name);
            }
            if (stand && o.tries == 3 && o.delay.passed(2400) && idle() && r.stands.size() > 1) {
                say(name + " не открылась. Вернусь через 15 с.");
                at.clock.reset();
                if (at.out != null) {
                    at.resume = then;
                    at.ms = 15_000L;
                } else {
                    at.cooldown = 15_000L;
                }
                step("Продолжение обхода", AutoBrew::plan);
            }
        }, 18_000L);
        attempt(o, stand ? at : null, name);
    }

    // ------------------------------------------------------------ moving items

    private static void slotChanged(int dst, int src, String k, int n) {
        int size = r.size;
        Stand job = r.work instanceof Stand s ? s : null;
        ItemStack found = box(dst);
        String detail = "слот " + dst + " • "
                + (found.isEmpty() ? "?" : found.getHoverName().getString());
        if (src >= 0) {
            check(kind(hand()).equals(k) && count(hand()) == n && count(inv(src)) == 0,
                    "Изменился исходный слот. Проверь курсор");
            pickup(src);
        }
        step("Перепроверка • " + detail, () -> {
            window(size);
            if (count(hand()) != 0 || !timeout.passed(800)) {
                return;
            }
            if (src >= 0 && (!kind(inv(src)).equals(k) || count(inv(src)) != n)) {
                return;
            }
            check(size == 5 && job != null && job.recheck != null,
                    "Проверь наковальню • " + detail);
            job.conflicts++;
            say(job.label + " • " + detail + ". Перепроверяю содержимое.");
            if (job.conflicts > 3) {
                check(r.stands.size() > 1, job.label + " • содержимое постоянно меняется");
                job.out = null;
                job.recheck = null;
                job.cooldown = 15_000L;
                job.clock.reset();
                close();
                return;
            }
            job.recheck.run();
        });
    }

    /** Moves exactly one item of kind k into container slot dst. */
    private static void put(String k, int dst, Runnable then) {
        window(r.size);
        clear();
        if (count(box(dst)) != 0) {
            slotChanged(dst, -1, k, 0);
            return;
        }
        int src = find(k);
        check(src >= 0, "Нужно в инвентаре " + k);
        int n = count(inv(src));
        boolean ingredient = r.size == 5 && dst == 3;
        int[] pickups = {1};
        Timer pickClock = new Timer();
        pickup(src);
        step("Взять " + k, () -> {
            window(r.size);
            if (ingredient && count(hand()) == 0 && count(box(dst)) == 0
                    && kind(inv(src)).equals(k) && count(inv(src)) == n
                    && pickClock.passed(1800)) {
                check(pickups[0] < 3, "Клиент не взял " + k + " из инвентаря");
                pickups[0]++;
                pickClock.reset();
                pickup(src);
                return;
            }
            if (!kind(hand()).equals(k) || count(hand()) != n || count(inv(src)) != 0) {
                return;
            }
            if (count(box(dst)) != 0) {
                slotChanged(dst, src, k, n);
                return;
            }
            placeOne(k, dst, src, n, ingredient, then);
        });
    }

    private static void placeOne(String k, int dst, int src, int n, boolean ingredient,
                                 Runnable then) {
        int[] tries = {1};
        Timer retry = new Timer();
        click(dst, 1, ClickType.PICKUP);
        step("Положить " + k, () -> {
            window(r.size);
            if (count(hand()) == n && kind(hand()).equals(k) && count(inv(src)) == 0
                    && count(box(dst)) > 0 && retry.passed(1800)) {
                slotChanged(dst, src, k, n);
                return;
            }
            if (ingredient && retry.passed(1800) && count(box(dst)) == 0) {
                if (count(hand()) == 0 && kind(inv(src)).equals(k) && count(inv(src)) == n) {
                    then.run();
                    return;
                }
                if (count(hand()) == n && kind(hand()).equals(k) && count(inv(src)) == 0) {
                    if (tries[0] >= 3) {
                        pickup(src);
                        throw new Stop("Не удалось положить " + k + " за три попытки");
                    }
                    tries[0]++;
                    retry.reset();
                    click(dst, 1, ClickType.PICKUP);
                    return;
                }
            }
            if (count(hand()) != n - 1) {
                return;
            }
            if (n > 1) {
                check(kind(hand()).equals(k) && count(inv(src)) == 0, "Изменился остаток");
                pickup(src);
            }
            step("Возврат остатка", () -> {
                window(r.size);
                if (count(hand()) == 0 && (count(inv(src)) == n - 1
                        || ingredient && kind(inv(src)).equals(k) && count(inv(src)) == n)) {
                    then.run();
                }
            });
        });
    }

    private static void take(int slot, String k, Runnable then) {
        window(r.size);
        clear();
        int before = total(k);
        check(kind(box(slot)).equals(k) && count(box(slot)) == 1, "Проверь результат");
        click(slot, 0, ClickType.QUICK_MOVE);
        step("Забрать " + k, () -> {
            window(r.size);
            if (count(box(slot)) == 0 && total(k) == before + 1) {
                then.run();
            }
        });
    }

    private static void combine(String a, String b, String out) {
        say("Наковальня • " + a + " + " + b);
        openBlock(3, () -> {
            for (int i = 0; i < 3; i++) {
                check(count(box(i)) == 0, "Освободи наковальню");
            }
            put(a, 0, () -> {
                check(kind(box(0)).equals(a), "Не принят первый предмет");
                put(b, 1, () -> step("Результат " + out + " (проверь рецепт и опыт)", () -> {
                    window(3);
                    if (kind(box(0)).equals(a) && kind(box(1)).equals(b)
                            && kind(box(2)).equals(out)) {
                        take(2, out, () -> {
                            check(count(box(0)) + count(box(1)) == 0, "Остались входные зелья");
                            close();
                        });
                    }
                }));
            });
        }, null);
    }

    private static void waitSupply(String message) {
        if (!message.equals(r.missing)) {
            say(message + ". Проверю снова через 5 с.");
            r.missing = message;
        }
        step("Ожидание ингредиентов", () -> {
            if (timeout.passed(5000)) {
                plan();
            }
        }, 60_000L);
    }

    // ------------------------------------------------------------ stands

    private static void discover() {
        List<Stand> list = new ArrayList<>();
        for (BlockPos pos : around()) {
            if (mc.level.getBlockState(pos).is(Blocks.BREWING_STAND) && visible(pos)) {
                Stand stand = new Stand();
                stand.pos = pos;
                stand.distance = reach(pos);
                list.add(stand);
            }
        }
        list.sort(Comparator.<Stand>comparingDouble(s -> s.distance)
                .thenComparingInt(s -> s.pos.getX())
                .thenComparingInt(s -> s.pos.getY())
                .thenComparingInt(s -> s.pos.getZ()));
        while (list.size() > m.standLimit.getValue().intValue()) {
            list.remove(list.size() - 1);
        }
        check(!list.isEmpty(), "Нет видимых стоек в радиусе 4 блоков");
        for (int i = 0; i < list.size(); i++) {
            BlockPos p = list.get(i).pos;
            list.get(i).label = "Стойка №" + (i + 1) + " (" + p.getX() + ", " + p.getY()
                    + ", " + p.getZ() + ")";
        }
        r.stands = list;
        r.used.clear();
        say("Стоек в работе • " + list.size());
    }

    private static int reserved(String id, Stand except) {
        int n = 0;
        for (Stand p : r.stands) {
            if (p != except && p.out != null) {
                String[][] recipe = RECIPES.get(p.out);
                for (int i = Math.max(1, p.nextStage); i <= recipe.length; i++) {
                    if (recipe[i - 1][0].equals(id)) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    private static void defer(Stand p, Runnable then, long ms) {
        p.resume = then;
        p.ms = ms;
        p.clock.reset();
        close();
    }

    private static boolean visitDue() {
        if (r.stands == null) {
            return false;
        }
        for (int offset = 1; offset <= r.stands.size(); offset++) {
            int index = (r.lastVisit + offset - 1) % r.stands.size() + 1;
            Stand p = r.stands.get(index - 1);
            if (p.resume != null && p.clock.passed(p.ms)) {
                r.lastVisit = index;
                Runnable then = p.resume;
                p.resume = null;
                openBlock(5, then, p);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ brewing

    /** One batch in one stand. Stages are numbered from 1 like the recipe. */
    private static final class Brew {
        final Stand p;
        final int requested;
        String out;
        String[][] recipe;
        final List<Integer> slots = new ArrayList<>();
        int num;

        Brew(String out, int num, Stand p) {
            this.out = out;
            this.requested = num;
            this.num = num;
            this.p = p;
            this.recipe = RECIPES.get(out);
        }

        boolean all(String k) {
            for (int i : slots) {
                if (!kind(box(i)).equals(k) || count(box(i)) != 1) {
                    return false;
                }
            }
            for (int i = 0; i < 3; i++) {
                if (count(box(i)) > 0 && !kind(box(i)).equals(k)) {
                    return false;
                }
            }
            return true;
        }

        void collect(int i) {
            if (i == num) {
                p.out = null;
                p.recheck = null;
                close();
                return;
            }
            take(slots.get(i), out, () -> collect(i + 1));
        }

        void stage(int j) {
            if (j > recipe.length) {
                collect(0);
                return;
            }
            new Stage(this, j).run();
        }

        void fill(int i, int first) {
            if (i >= num) {
                stage(first);
                return;
            }
            put("water", slots.get(i), () -> fill(i + 1, first));
        }

        void stopStand(int i, ItemStack stack) {
            String where = i == 3 ? "ингредиент" : "бутылочка №" + (i + 1);
            say(p.label + " • " + where + " • " + stack.getHoverName().getString() + " × "
                    + count(stack) + ". Состав не подходит для выбранного рецепта.");
            if (r.stands.size() == 1) {
                restore();
                r = null;
                m.setEnabled(false);
                return;
            }
            p.cooldown = 30_000L;
            p.clock.reset();
            close();
        }

        void pause(String message) {
            r.work = null;
            if (r.stands.size() > 1) {
                if (!message.equals(r.missing)) {
                    say(p.label + " • " + message);
                    r.missing = message;
                }
                p.cooldown = 5000L;
                p.clock.reset();
                close();
                return;
            }
            clear();
            mc.player.closeContainer();
            r.containerId = -1;
            waitSupply(message);
        }

        void inspect() {
            window(5);
            clear();
            slots.clear();
            num = requested;
            p.out = null;
            String current = null;
            for (int i = 0; i < 3; i++) {
                ItemStack stack = box(i);
                if (count(stack) > 0) {
                    String k = kind(stack);
                    if (count(stack) != 1 || k.equals("unknown")
                            || current != null && !current.equals(k)) {
                        stopStand(i, stack);
                        return;
                    }
                    current = k;
                    slots.add(i);
                }
            }
            if (r.goal.equals("combo")) {
                String cur = current == null ? "" : current;
                if (cur.equals("speed1") || cur.equals("speed2")
                        || cur.equals("awkward") && kind(box(3)).equals("minecraft:sugar")) {
                    out = "speed2";
                }
                if (cur.equals("strength1") || cur.equals("strength2")
                        || cur.equals("awkward") && kind(box(3)).equals("minecraft:blaze_powder")) {
                    out = "strength2";
                }
                recipe = RECIPES.get(out);
            }
            int first = 1;
            if (current != null && !current.equals("water")) {
                first = 0;
                for (int j = 0; j < recipe.length; j++) {
                    if (recipe[j][1].equals(current)) {
                        first = j + 2;
                    }
                }
                if (first == 0) {
                    stopStand(slots.get(0), box(slots.get(0)));
                    return;
                }
            }
            boolean loaded = count(box(3)) > 0;
            if (loaded && (current == null || first > recipe.length || count(box(3)) != 1
                    || !kind(box(3)).equals("minecraft:" + recipe[first - 1][0]))) {
                stopStand(3, box(3));
                return;
            }
            int existing = slots.size();
            if (first == 1 && !loaded) {
                for (int i = 0; i < 3; i++) {
                    if (slots.size() >= num || slots.size() - existing >= total("water")) {
                        break;
                    }
                    if (count(box(i)) == 0) {
                        slots.add(i);
                    }
                }
            }
            num = slots.size();
            if (num == 0) {
                pause("Нужны бутылочки воды");
                return;
            }
            for (int j = first + (loaded ? 1 : 0); j <= recipe.length; j++) {
                String id = recipe[j - 1][0];
                if (total("minecraft:" + id) <= reserved(id, p)) {
                    pause("Не найден ингредиент • " + NAMES.get(id));
                    return;
                }
            }
            r.missing = null;
            p.out = out;
            p.num = num;
            p.nextStage = first + (loaded ? 1 : 0);
            say(p.label + " • " + (existing > 0 ? "Продолжаю • " : "Варка • ") + out + " × " + num);
            if (first > recipe.length) {
                collect(0);
                return;
            }
            String fuel = "minecraft:blaze_powder";
            int reserve = out.equals("strength2")
                    && (first < 2 || first == 2 && !loaded) ? 1 : 0;
            int start = first;
            if (!loaded && count(box(4)) == 0
                    && total(fuel) > reserve + reserved("blaze_powder", p)) {
                put(fuel, 4, () -> {
                    r.used.merge(fuel, 1, Integer::sum);
                    fill(existing, start);
                });
            } else {
                fill(existing, start);
            }
        }
    }

    /** Loading one ingredient and waiting until the potions change. */
    private static final class Stage {
        final Brew brew;
        final int j;
        final String ingredient;
        final String id;
        final String result;
        final String input;
        final Timer elapsed = new Timer();
        int before = -1;
        int attempts;
        boolean accepted;

        Stage(Brew brew, int j) {
            this.brew = brew;
            this.j = j;
            this.ingredient = brew.recipe[j - 1][0];
            this.result = brew.recipe[j - 1][1];
            this.input = j == 1 ? "water" : brew.recipe[j - 2][1];
            this.id = "minecraft:" + ingredient;
        }

        void run() {
            check(brew.all(input), brew.p.label + " • проверь бутылочки");
            if (kind(box(3)).equals(id) && count(box(3)) == 1) {
                verify();
                return;
            }
            send();
        }

        boolean unchanged() {
            return brew.all(input) && count(box(3)) == 0;
        }

        /** Counts all spending, so another stand cannot hide a returned item. */
        int balance() {
            return total(id) + r.used.getOrDefault(id, 0);
        }

        void accept() {
            if (accepted) {
                return;
            }
            if (before >= 0) {
                r.used.merge(id, 1, Integer::sum);
            }
            accepted = true;
            brew.p.nextStage = j + 1;
            elapsed.reset();
        }

        void inspect() {
            window(5);
            Stand p = brew.p;
            if (count(box(3)) == 0 && brew.all(result)) {
                accept();
                brew.stage(j + 1);
                return;
            }
            if (count(box(3)) > 0) {
                check(kind(box(3)).equals(id) && count(box(3)) == 1,
                        p.label + " • посторонний ингредиент");
                if (!brew.all(input)) {
                    return;
                }
                accept();
                check(!elapsed.passed(38_000),
                        p.label + " • варка не завершилась, проверь топливо и " + ingredient);
                if (r.stands.size() > 1 && !elapsed.passed(19_000)) {
                    defer(p, this::verify, 19_500L);
                    return;
                }
                if (auctionDue() || drinkDue() >= 0 || jumpDue()) {
                    defer(p, this::verify, 0L);
                }
            } else if (unchanged() && timeout.passed(1800)) {
                if (before >= 0 && balance() == before + (accepted ? 1 : 0) && attempts < 3) {
                    if (accepted) {
                        r.used.merge(id, -1, Integer::sum);
                    }
                    say(p.label + " • ингредиент вернулся, повторяю " + ingredient);
                    send();
                    return;
                }
                check(!timeout.passed(4000),
                        p.label + " • нет " + ingredient + ", расход не подтверждён. Проверь стойку");
            }
        }

        void verify() {
            step(brew.p.label + " • варка " + result, this::inspect, 41_000L);
        }

        void send() {
            check(unchanged(), brew.p.label + " • содержимое изменилось");
            accepted = false;
            brew.p.nextStage = j;
            if (find(id) < 0) {
                say(brew.p.label + " • жду " + ingredient);
                defer(brew.p, this::send, 5000L);
                return;
            }
            before = balance();
            attempts++;
            put(id, 3, this::verify);
        }
    }

    private static void brew(String out, int num, Stand p) {
        Brew job = new Brew(out, num, p);
        p.conflicts = 0;
        p.recheck = job::inspect;
        // The first snapshot sometimes arrives before the items are synced.
        openBlock(5, () -> step("Загрузка • " + p.label, job::inspect), p);
    }

    // ------------------------------------------------------------ auction

    private static String title() {
        return mc.screen == null ? "" : norm(mc.screen.getTitle().getString());
    }

    private static final Pattern DOLLAR_BEFORE = Pattern.compile("\\$\\s*([0-9,. \\u00a0]+)");
    private static final Pattern DOLLAR_AFTER = Pattern.compile("([0-9,. \\u00a0]+)\\s*\\$");

    private static String dollars(String text) {
        for (Pattern pattern : new Pattern[] {DOLLAR_BEFORE, DOLLAR_AFTER}) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                String digits = matcher.group(1).replaceAll("[^0-9]", "");
                if (!digits.isEmpty()) {
                    return digits;
                }
            }
        }
        return null;
    }

    /** Checks the sell window; returns null when fine, else what is missing. */
    private static String verifySell(boolean confirming) {
        window(18);
        String t = title();
        ItemStack yes = box(14);
        if (count(box(12)) == 0 || count(yes) == 0) {
            return "Жду кнопки 12 и 14";
        }
        String label = label(yes);
        String value = dollars(t);
        if (value == null) {
            value = dollars(label);
            for (String line : lore(yes)) {
                if (value == null && hasAny(line, "цена", "стоимость")) {
                    value = dollars(line);
                }
            }
        }
        if (value == null) {
            return "Не вижу цену в меню «" + t + "»";
        }
        check(value.equals(r.price), "Проверь цену в меню $" + value + ", задано $" + r.price);
        if (!(hasAny(t, "продаж", "продать", "выстав", "sell")
                || has(label, "подтверд") && (has(t, "цена") || has(label, "продаж")))) {
            return "Не распознано окно «" + t + "»";
        }
        if (confirming && (has(itemId(yes), ":red_")
                || hasAny(label, "отмен", "нельзя", "недоступ", "недостаточно", "назад"))) {
            return "Подтверждение недоступно";
        }
        return null;
    }

    private static final class Sale {
        final List<Integer> queue;
        final int before = total(r.goal);
        int moved;
        int limit;
        final Map<Integer, String> blocked = new HashMap<>();

        Sale(List<Integer> queue) {
            this.queue = queue;
        }

        boolean stock(int src) {
            return kind(inv(src)).equals(r.goal) && count(inv(src)) == r.pack;
        }

        void start() {
            clear();
            r.opening = true;
            r.full = false;
            mc.player.connection.sendCommand("ah sellgui " + r.price);
            step("Окно продажи", this::waitWindow, 12_000L);
        }

        void waitWindow() {
            if (r.full && idle()) {
                r.opening = false;
                r.room = 0;
                audit.reset();
                step("Ожидание свободных мест", AutoBrew::plan, 320_000L);
                return;
            }
            if (!containerOpen()) {
                return;
            }
            if (containerSize() != 18 || !(mc.screen instanceof ContainerScreen)) {
                r.name = "Ожидалось 18 слотов, получено " + containerSize() + " • " + title();
                return;
            }
            lock(18);
            clear();
            String why = verifySell(false);
            if (why != null) {
                r.name = why;
                return;
            }
            if (!timeout.passed(700)) {
                return;
            }
            int free = 0;
            String marker = null;
            for (int i = 0; i < 9; i++) {
                ItemStack stack = box(i);
                if (count(stack) == 0) {
                    if (marker != null) {
                        return;
                    }
                    free++;
                } else {
                    String id = itemId(stack);
                    check(!has(id, "potion") && (marker == null || marker.equals(id)),
                            "Проверь верхний ряд окна продажи");
                    marker = id;
                    blocked.put(i, id);
                }
            }
            r.opening = false;
            limit = m.batch.getValue().intValue();
            if (free < limit || queue.size() != limit || r.room < limit) {
                r.room = Math.min(r.room, free);
                audit.reset();
                say("Нужно мест для всей партии • " + limit + ". Товар не переносил.");
                close();
                return;
            }
            transfer();
        }

        void transfer() {
            clear();
            String why = verifySell(moved == limit);
            if (why != null) {
                r.name = why;
                return;
            }
            int lots = 0;
            int free = -1;
            for (int i = 0; i < 9; i++) {
                ItemStack stack = box(i);
                if (count(stack) == 0) {
                    if (free < 0) {
                        free = i;
                    }
                } else if (kind(stack).equals(r.goal) && count(stack) == r.pack) {
                    lots++;
                } else {
                    check(itemId(stack).equals(blocked.get(i)), "Изменился состав окна продажи");
                }
            }
            if (lots != moved || total(r.goal) != before - r.pack * moved) {
                return;
            }
            if (moved == limit) {
                r.listing = true;
                r.lots = limit;
                r.ack = false;
                step("Нет подтверждения продажи, проверь /ah", () -> {
                    if (!r.ack) {
                        return;
                    }
                    r.listing = false;
                    r.audit = true;
                    say("Выставлено лотов " + limit + " по " + r.pack + " шт. за $" + r.price
                            + " каждый");
                    close();
                }, 20_000L);
                click(14, 0, ClickType.PICKUP);
                return;
            }
            int src = queue.get(moved);
            check(free >= 0 && stock(src), "Лот или свободные места изменились");
            int target = free;
            pickup(src);
            step("Взять лот из слота " + src, () -> {
                window(18);
                if (count(inv(src)) > 0 || count(hand()) != r.pack
                        || !kind(hand()).equals(r.goal)) {
                    return;
                }
                check(count(box(target)) == 0, "Место занято, проверь курсор");
                String invalid = verifySell(false);
                if (invalid != null) {
                    r.name = invalid;
                    return;
                }
                click(target, 0, ClickType.PICKUP);
                moved++;
                step("Проверка переноса в слот " + target, () -> {
                    window(18);
                    if (count(hand()) == 0) {
                        transfer();
                    }
                });
            });
        }
    }

    /** Ready stacks are queued, the rest are split and merged to lot size. */
    private static void packLot() {
        clear();
        int dst = -1;
        int src = -1;
        List<Integer> queue = new ArrayList<>();
        int target = m.batch.getValue().intValue();
        if (r.room < target || total(r.goal) < target * r.pack) {
            step("Пересчёт партии", AutoBrew::plan);
            return;
        }
        for (int i = 0; i < 36; i++) {
            if (kind(inv(i)).equals(r.goal)) {
                int n = count(inv(i));
                if (n == r.pack) {
                    queue.add(i);
                    if (queue.size() == target) {
                        new Sale(queue).start();
                        return;
                    }
                } else if (n < r.pack && dst < 0) {
                    dst = i;
                } else {
                    src = i;
                }
            }
        }
        if (dst < 0) {
            dst = find("-");
        }
        check(dst >= 0 && src >= 0 && src != dst, "Освободи слот для лота");
        new Merge(src, dst).start();
    }

    private static final class Merge {
        final int src;
        final int dst;
        int a;
        int b;

        Merge(int src, int dst) {
            this.src = src;
            this.dst = dst;
        }

        void start() {
            a = count(inv(src));
            b = count(inv(dst));
            pickup(src);
            step("Подготовка лота", this::move);
        }

        void move() {
            check(idle(), "Закрой окно");
            int used = count(inv(dst)) - b;
            if (used < 0 || count(hand()) != a - used) {
                return;
            }
            if (used > 0) {
                check(kind(inv(dst)).equals(r.goal), "Лот изменился");
            }
            if (count(hand()) == 0) {
                step("Сбор лота", AutoBrew::packLot);
                return;
            }
            check(kind(hand()).equals(r.goal) && count(inv(src)) == 0, "Проверь курсор");
            if (count(inv(dst)) == r.pack) {
                pickup(src);
                step("Возврат остатка", () -> {
                    if (count(hand()) == 0) {
                        packLot();
                    }
                });
                return;
            }
            check(b + used == 0 && count(inv(dst)) == 0 || kind(inv(dst)).equals(r.goal),
                    "Занят слот лота");
            click(menuSlot(dst), 1, ClickType.PICKUP);
            step("Объединение зелий", () -> {
                check(idle(), "Закрой окно");
                if (count(inv(dst)) == b + used + 1) {
                    move();
                    return;
                }
                if (timeout.passed(2000) && count(inv(dst)) == b + used
                        && count(hand()) == a - used) {
                    if (count(inv(src)) == 0 && kind(hand()).equals(r.goal)) {
                        pickup(src);
                    }
                    throw new Stop("Сервер не сложил зелья. Уменьши размер лота");
                }
            });
        }
    }

    private static int button(boolean storage) {
        int found = -1;
        for (int i = 45; i < 54; i++) {
            ItemStack stack = box(i);
            if (count(stack) == 0) {
                continue;
            }
            String s = label(stack);
            boolean ok = hasAny(s, "хранилищ", "мои товары", "мои лоты", "storage");
            if (!storage) {
                ok = relistText(s);
                for (String line : lore(stack)) {
                    if (relistText(line) && hasAny(line, "лкм", "нажм")) {
                        ok = true;
                    }
                }
                ok = ok && !hasAny(s, "назад", "обнов", "забрать");
            }
            if (ok) {
                if (storage && i == 46) {
                    return i;
                }
                if (found >= 0) {
                    return -1;
                }
                found = i;
            }
        }
        return found;
    }

    private static boolean relistText(String text) {
        return hasAny(text, "перевыставить предметы", "перевыставить все предметы",
                "перевыставить товары", "перевыставить все лоты", "перевыставить лоты");
    }

    private static int usage() {
        int active = 0;
        for (int i = 0; i < 45; i++) {
            ItemStack stack = box(i);
            if (count(stack) == 0) {
                continue;
            }
            boolean expired = hasAny(label(stack), "нет товаров", "нет лотов", "хранилище пусто",
                    "нет предметов", "ничего не прода");
            for (String line : lore(stack)) {
                if (hasAny(line, "статус", "status")) {
                    expired = hasAny(line, "не прода", "истек", "истёк", "продан", "снят", "куплен");
                    break;
                }
            }
            if (!expired) {
                active++;
            }
        }
        return active;
    }

    private static void refresh() {
        mc.player.connection.sendCommand("ah");
        step("Хранилище аукциона", () -> {
            if (!containerOpen()) {
                return;
            }
            lock(54);
            clear();
            int slot = button(true);
            if (slot < 0) {
                return;
            }
            click(slot, 0, ClickType.PICKUP);
            checkStorage();
        });
    }

    private static void checkStorage() {
        int[] previous = {-1};
        step("Проверка хранилища /ah", () -> {
            if (!containerOpen() || !timeout.passed(700)) {
                return;
            }
            lock(54);
            clear();
            int key = button(false);
            if (key < 0 && !hasAny(title(), "хранилищ", "мои товары", "мои лоты", "storage")) {
                return;
            }
            int active = usage();
            if (previous[0] != active) {
                previous[0] = active;
                return;
            }
            if (active == 0 && !timeout.passed(1200)) {
                return;
            }
            r.room = Math.max(0, m.cap.getValue().intValue() - active);
            r.audit = false;
            audit.reset();
            say("Хранилище /ah • занято " + active + " из " + m.cap.getValue().intValue());
            if (active == 0) {
                auction.reset();
                close();
                return;
            }
            if (!m.relist.isEnabled() || !auction.passed(60_000)) {
                close();
                return;
            }
            if (key < 0) {
                auction.reset();
                say("Кнопка перевыставления не найдена");
                close();
                return;
            }
            r.relisting = true;
            r.ack = false;
            auction.reset();
            step("Ответ аукциона", () -> {
                if (!r.ack && !timeout.passed(5500)) {
                    return;
                }
                r.relisting = false;
                say(r.ack ? "Лоты перевыставлены" : "Нет подтверждения перевыставления");
                if (containerOpen()) {
                    lock(54);
                }
                close();
            });
            click(key, 0, ClickType.PICKUP);
        });
    }

    private static final Pattern QUANTITY = Pattern.compile("выставлено\\s+([0-9]+)\\s+предмет");

    private static void onChat(Component message) {
        if (r == null) {
            return;
        }
        String t = norm(message.getString());
        if (t.startsWith("[autobrew]") || hasAny(t, "не выстав", "не удалось", "ошиб",
                "нельзя", "не перевыстав")) {
            return;
        }
        if (r.relisting && has(t, "перевыстав")
                && hasAny(t, "успеш", "перевыставлены", "вы перевыставили")) {
            r.ack = true;
        }
        if (r.sell && !r.listing && r.opening
                && hasAny(t, "нет свободных мест", "нет свободных слотов", "лимит лотов")) {
            r.full = true;
        }
        if (r.listing && !has(t, "перевыстав") && hasAny(t, "аукцион", "продаж")
                && hasAny(t, "выставлен", "выставил", "размещ")) {
            String cash = dollars(t);
            Matcher quantity = QUANTITY.matcher(t);
            if (quantity.find() && !quantity.group(1).equals(String.valueOf(r.lots))) {
                return;
            }
            boolean priceMatches = cash == null || cash.equals(r.price)
                    || cash.equals(String.valueOf(Long.parseLong(r.price) * r.lots));
            if (priceMatches && (has(t, "зель") || cash != null && has(t, "предмет"))) {
                r.ack = true;
            }
        }
    }

    // ------------------------------------------------------------ drinking, jumping

    private static boolean auctionDue() {
        return m.relist.isEnabled() && auction.passed(60_000)
                || r.sell && (r.audit
                || audit.passed((long) (m.auditSec.getValue() * 1000.0)));
    }

    private static boolean jumpDue() {
        LocalPlayer p = mc.player;
        return m.idleJump.isEnabled() && p.onGround() && !p.isSprinting() && !p.isShiftKeyDown()
                && Math.abs(p.getDeltaMovement().x) <= 0.01
                && Math.abs(p.getDeltaMovement().z) <= 0.01
                && jumpClock.passed((long) (m.jumpSec.getValue() * 1000.0));
    }

    private static double remaining() {
        MobEffectInstance effect = mc.player.getEffect(MobEffects.INVISIBILITY);
        if (effect == null) {
            return 0.0;
        }
        return effect.isInfiniteDuration() ? Double.MAX_VALUE : effect.getDuration() / 20.0;
    }

    /** Inventory slot of the potion to drink now, or -1. */
    private static int drinkDue() {
        if (!m.drink.isEnabled() || remaining() > m.threshold.getValue()
                || r.sipped && !sip.passed(15_000)) {
            return -1;
        }
        int spare = find("inv1");
        if (spare < 0) {
            spare = find("inv2");
        }
        if (spare >= 0) {
            return spare;
        }
        if (r.sell && r.goal.equals("inv8") && total("inv8") >= r.pack) {
            return -1;
        }
        return find("inv8");
    }

    private static boolean tryDrink() {
        int src = drinkDue();
        if (src < 0) {
            return false;
        }
        Drinking d = new Drinking();
        d.src = src;
        d.old = mc.player.getInventory().getSelectedSlot();
        d.hot = src < 9 ? src : d.old;
        d.kind = kind(inv(src));
        d.saved = kind(inv(d.hot));
        d.count = count(inv(d.hot));
        d.before = remaining();
        r.drinking = d;
        if (src < 9) {
            mc.player.getInventory().setSelectedSlot(src);
        } else {
            click(menuSlot(src), d.hot, ClickType.SWAP);
        }
        step("Подготовка инвиза", () -> {
            if (!idle() || mc.player.getInventory().getSelectedSlot() != d.hot
                    || !kind(inv(d.hot)).equals(d.kind)) {
                return;
            }
            d.started = true;
            sip.reset();
            r.sipped = true;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            step("Питьё инвиза", () -> {
                if (remaining() > d.before || sip.passed(4000)) {
                    if (remaining() <= d.before) {
                        say("Эффект инвиза не подтверждён");
                    }
                    restore();
                    step("Продолжение", AutoBrew::plan);
                }
            });
        });
        return true;
    }

    private static void restore() {
        Drinking d = r == null ? null : r.drinking;
        if (d == null) {
            return;
        }
        r.drinking = null;
        LocalPlayer player = mc.player;
        if (d.started) {
            mc.options.keyUse.setDown(false);
        }
        if (player == null || !player.isAlive()
                || player.getInventory().getSelectedSlot() != d.hot) {
            return;
        }
        if (d.started && player.isUsingItem()) {
            mc.gameMode.releaseUsingItem(player);
        }
        if (d.src < 9) {
            player.getInventory().setSelectedSlot(d.old);
        } else if (idle() && count(hand()) == 0 && kind(inv(d.src)).equals(d.saved)
                && count(inv(d.src)) == d.count) {
            String k = kind(inv(d.hot));
            if (k.equals(d.kind) || k.equals("-") || k.equals("minecraft:glass_bottle")) {
                click(menuSlot(d.src), d.hot, ClickType.SWAP);
            }
        }
    }

    // ------------------------------------------------------------ planning

    /** Start one batch on every stand first; lot size only affects selling. */
    private static boolean fillRound() {
        int a = total("strength2") + 2 * total("strength3");
        int b = total("speed2") + 2 * total("speed3");
        Stand next = null;
        boolean active = false;
        for (Stand p : r.stands) {
            if (p.out != null) {
                active = true;
                if (p.out.equals("strength2")) {
                    a += p.num;
                }
                if (p.out.equals("speed2")) {
                    b += p.num;
                }
            } else if (next == null && !p.visited
                    && (p.cooldown < 0 || p.clock.passed(p.cooldown))) {
                next = p;
            }
        }
        if (next != null) {
            next.visited = true;
            next.cooldown = -1L;
            String out = r.goal.equals("inv8") ? "inv8" : a <= b ? "strength2" : "speed2";
            say("Перехожу • " + next.label + " • " + out);
            brew(out, 3, next);
            return true;
        }
        if (active) {
            if (!visitDue()) {
                step("Ожидание стоек", AutoBrew::plan, 60_000L);
            }
            return true;
        }
        for (Stand p : r.stands) {
            p.visited = false;
        }
        r.round = false;
        return false;
    }

    private static void plan() {
        if (!idle() || mc.player.isUsingItem()) {
            return;
        }
        clear();
        if (tryDrink()) {
            return;
        }
        if (auctionDue()) {
            refresh();
            return;
        }
        if (jumpDue()) {
            jumpClock.reset();
            mc.options.keyJump.setDown(true);
            jumpTicks = 3;
            step("Приземление", () -> {
                if (timeout.passed(600) && mc.player.onGround()) {
                    plan();
                }
            }, 5000L);
            return;
        }
        if (r.round) {
            if (fillRound()) {
                return;
            }
        } else if (visitDue()) {
            return;
        }
        int batch = m.batch.getValue().intValue();
        int needed = batch * r.pack;
        check(!r.sell || batch <= m.cap.getValue().intValue(),
                "Лимит активных лотов должен быть не меньше размера партии");
        if (r.sell && r.room < batch) {
            step("Ожидание мест для всей партии", AutoBrew::plan, 320_000L);
            return;
        }
        int ready = total(r.goal);
        if (r.sell) {
            if (ready >= needed) {
                packLot();
                return;
            }
            if (ready != r.lastReady || needed != r.lastNeeded) {
                say("Готово зелий • " + ready + " из " + needed + " для " + batch + " лот.");
                r.lastReady = ready;
                r.lastNeeded = needed;
            }
        }
        if (r.goal.equals("combo")) {
            if (find("strength3") >= 0 && find("speed3") >= 0) {
                combine("strength3", "speed3", "combo");
                return;
            }
            for (String id : new String[] {"strength", "speed"}) {
                if (find(id + "3") < 0 && total(id + "2") >= 2) {
                    combine(id + "2", id + "2", id + "3");
                    return;
                }
            }
        }
        if (r.stands == null) {
            discover();
        }
        if (r.stands.size() > 1) {
            r.round = true;
            if (!fillRound()) {
                step("Ожидание доступных стоек", AutoBrew::plan, 60_000L);
            }
            return;
        }
        Stand p = r.stands.get(0);
        if (p.out != null) {
            step("Ожидание стойки", AutoBrew::plan, 60_000L);
            return;
        }
        if (r.goal.equals("inv8")) {
            brew("inv8", r.sell ? Math.min(3, needed - ready) : 3, p);
            return;
        }
        int a = total("strength2") + 2 * total("strength3");
        int b = total("speed2") + 2 * total("speed3");
        brew(a <= b ? "strength2" : "speed2", 3, p);
    }
}