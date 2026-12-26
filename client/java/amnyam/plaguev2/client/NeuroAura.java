package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.NeuroAuraModule;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Imitation learning from the player's own fights: it keeps samples of how fast
 * the aim closes on a target (by size of the error), where on the body the
 * crosshair sits at a hit, how charged the hit was, the time between hits and
 * how often hits were critical. The fighting part draws from those samples.
 * It aims with a virtual rotation, so the camera is never moved. Fighting works
 * only in a singleplayer world and never against real players.
 */
public final class NeuroAura {

    private static final int LIMIT = 300;
    private static final Map<String, List<Double>> DATA = new HashMap<>();
    public static boolean attacking;
    private static boolean loaded;
    private static boolean dirty;
    private static int hits;

    // learning
    private static LivingEntity fought;
    private static long foughtTick;
    private static long lastHitTick;
    private static float lastYaw, lastPitch;
    private static float charge;
    private static boolean falling;
    private static boolean attackDown;

    // fighting
    private static LivingEntity target;
    private static float yaw, pitch;
    private static double aimHeight = 0.65, aimSide;
    private static double wantedCharge = 0.92;
    private static int cooldown;
    private static int reaction;
    private static boolean warned;

    private NeuroAura() {
    }

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(NeuroAura::tick);
    }

    // ------------------------------------------------------------ samples

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("plaguev2_neuroaura.txt");
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try (BufferedReader in = Files.newBufferedReader(file())) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] parts = line.split(" ");
                if (parts.length == 2) {
                    add(parts[0], Double.parseDouble(parts[1]));
                }
            }
        } catch (Exception ignored) {
            // nothing learned yet
        }
        dirty = false;
    }

    private static void save() {
        if (!dirty) {
            return;
        }
        dirty = false;
        try (BufferedWriter out = Files.newBufferedWriter(file())) {
            for (Map.Entry<String, List<Double>> entry : DATA.entrySet()) {
                for (double value : entry.getValue()) {
                    out.write(entry.getKey() + " " + value);
                    out.newLine();
                }
            }
        } catch (Exception exception) {
            exception.printStackTrace();
        }
    }

    private static void add(String key, double value) {
        List<Double> list = DATA.computeIfAbsent(key, k -> new ArrayList<>());
        list.add(value);
        if (list.size() > LIMIT) {
            list.remove(0);
        }
        dirty = true;
    }

    private static double sample(String key, double fallback) {
        List<Double> list = DATA.get(key);
        return list == null || list.isEmpty()
                ? fallback : list.get((int) (Math.random() * list.size()));
    }

    private static double average(String key, double fallback) {
        List<Double> list = DATA.get(key);
        return list == null || list.isEmpty()
                ? fallback : list.stream().mapToDouble(d -> d).average().orElse(fallback);
    }

    private static String bin(double error) {
        return error < 5 ? "turn0" : error < 15 ? "turn1" : error < 30 ? "turn2"
                : error < 60 ? "turn3" : "turn4";
    }

    // ------------------------------------------------------------ geometry

    private static float[] angles(Vec3 eye, Vec3 point) {
        double dx = point.x - eye.x, dy = point.y - eye.y, dz = point.z - eye.z;
        return new float[] {(float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0),
                (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))};
    }

    private static double error(float fromYaw, float fromPitch, float[] to) {
        return Math.hypot(Mth.wrapDegrees(to[0] - fromYaw), to[1] - fromPitch);
    }

    private static void say(LocalPlayer player, String text) {
        player.displayClientMessage(Component.literal("[plague] NeuroAura: " + text), false);
    }

    // ------------------------------------------------------------ tick

    private static void tick(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("NeuroAura");
        LocalPlayer player = client.player;
        if (!(found instanceof NeuroAuraModule module) || player == null || client.level == null
                || client.gameMode == null) {
            return;
        }
        load();
        if (module.forget.isEnabled()) {
            module.forget.setValue(false);
            DATA.clear();
            hits = 0;
            dirty = true;
            save();
            say(player, "обучение стёрто");
        }
        if (!module.isEnabled()) {
            target = null;
            warned = false;
            save();
            return;
        }
        if ("Учиться".equals(module.mode.getValue())) {
            target = null;
            learn(client, player);
        } else {
            fight(client, player, module);
        }
    }

    /** Only records your own input; it changes nothing in the game. */
    private static void learn(Minecraft client, LocalPlayer player) {
        long now = player.tickCount;
        boolean down = client.screen == null && client.options.keyAttack.isDown();
        Vec3 eye = player.getEyePosition();

        // How the aim moved towards the opponent during the fight.
        if (fought != null && fought.isAlive() && now - foughtTick < 60) {
            float[] wanted = angles(eye, fought.getBoundingBox().getCenter());
            double before = error(lastYaw, lastPitch, wanted);
            double moved = Math.hypot(Mth.wrapDegrees(player.getYRot() - lastYaw),
                    player.getXRot() - lastPitch);
            double after = error(player.getYRot(), player.getXRot(), wanted);
            if (before > 1.0 && moved > 0.1 && after < before) {
                add(bin(before), Math.max(0.0, Math.min(1.0, (before - after) / before)));
            }
        }
        if (down && !attackDown && client.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof LivingEntity living) {
            AABB box = living.getBoundingBox();
            add("charge", charge);
            add("crit", falling ? 1.0 : 0.0);
            add("height", Math.max(0.0, Math.min(1.0,
                    (hit.getLocation().y - box.minY) / Math.max(0.1, box.getYsize()))));
            add("side", Mth.wrapDegrees(angles(eye, box.getCenter())[0] - player.getYRot()));
            if (fought == living && now - lastHitTick < 60) {
                add("interval", now - lastHitTick);
            }
            fought = living;
            foughtTick = now;
            lastHitTick = now;
            if (++hits % 10 == 0) {
                say(player, "выучено ударов: " + DATA.getOrDefault("charge", List.of()).size());
                save();
            }
        }
        attackDown = down;
        lastYaw = player.getYRot();
        lastPitch = player.getXRot();
        // values from before the next click
        charge = player.getAttackStrengthScale(0.5f);
        falling = !player.onGround() && player.getDeltaMovement().y < -0.05;
    }

    private static boolean allowed(Minecraft client, LivingEntity entity) {
        if (entity instanceof ArmorStand) {
            return false;
        }
        return !(entity instanceof Player) || entity.getUUID().version() == 2
                || client.getConnection().getPlayerInfo(entity.getUUID()) == null;
    }

    private static boolean canCrit(LocalPlayer player) {
        return !player.onGround() && player.getDeltaMovement().y < -0.05 && !player.isInWater()
                && !player.onClimbable() && !player.isPassenger();
    }

    private static void fight(Minecraft client, LocalPlayer player, NeuroAuraModule module) {
        if (!client.hasSingleplayerServer()) {
            if (!warned) {
                warned = true;
                say(player, "бьёт только в своём одиночном мире (учиться можно где угодно)");
            }
            return;
        }
        if (cooldown > 0) {
            cooldown--;
        }
        if (client.screen != null || module.weaponOnly.isEnabled()
                && !player.getMainHandItem().is(ItemTags.SWORDS)
                && !player.getMainHandItem().is(ItemTags.AXES)) {
            return;
        }
        double range = module.range.getValue();
        Vec3 eye = player.getEyePosition();
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity == player || !(entity instanceof LivingEntity living) || !living.isAlive()
                    || living.isInvisible() || player.distanceTo(entity) > range + 0.5
                    || !allowed(client, living) || !player.hasLineOfSight(entity)) {
                continue;
            }
            double angle = error(player.getYRot(), player.getXRot(),
                    angles(eye, entity.getBoundingBox().getCenter()));
            if (angle > module.fov.getValue() / 2.0) {
                continue;
            }
            double score = switch (module.priority.getValue()) {
                case "Слабый" -> living.getHealth();
                case "По прицелу" -> angle;
                default -> player.distanceTo(entity);
            };
            if (entity == target) {
                score *= 0.8;
            }
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        if (best != target) {
            if (target == null) {
                yaw = player.getYRot();
                pitch = player.getXRot();
            }
            target = best;
            reaction = 2 + (int) (Math.random() * 4);
        }
        if (target == null) {
            return;
        }

        // The virtual aim follows the target with your own speeds.
        AABB box = target.getBoundingBox();
        Vec3 point = new Vec3(target.getX(), box.minY + box.getYsize() * aimHeight, target.getZ());
        float[] wanted = angles(eye, point);
        wanted[0] += (float) (aimSide * 0.5);
        double off = error(yaw, pitch, wanted);
        double share = Math.max(0.08, Math.min(1.0, sample(bin(off), 0.4)));
        yaw += (float) (Mth.wrapDegrees(wanted[0] - yaw) * share + (Math.random() - 0.5) * 0.8);
        pitch += (float) ((wanted[1] - pitch) * share + (Math.random() - 0.5) * 0.5);

        if (reaction > 0) {
            reaction--;
            return;
        }
        Vec3 direction = Vec3.directionFromRotation(pitch, yaw);
        boolean onTarget = box.inflate(0.1).clip(eye, eye.add(direction.scale(range))).isPresent();
        if (!onTarget || cooldown > 0 || player.getAttackStrengthScale(0.5f) < wantedCharge) {
            return;
        }
        boolean crit = canCrit(player);
        if (module.critsOnly.isEnabled()) {
            if (!crit) {
                return;
            }
        } else if (!player.onGround() && !crit && average("crit", 0.5) > 0.5) {
            // You usually wait for the fall after a jump, so it does too.
            return;
        }
        if (crit && player.isSprinting()) {
            player.setSprinting(false);
        }
        client.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND);
        // New habits for the next hit, taken from your samples.
        aimHeight = Math.max(0.15, Math.min(0.92, sample("height", 0.65)));
        aimSide = Math.max(-8.0, Math.min(8.0, sample("side", 0.0)));
        wantedCharge = Math.max(module.critsOnly.isEnabled() ? 0.9 : 0.3,
                Math.min(1.0, sample("charge", 0.95)) - 0.01);
        cooldown = (int) Math.max(0.0, Math.min(20.0, sample("interval", 10.0)) - 2.0);
    }
}