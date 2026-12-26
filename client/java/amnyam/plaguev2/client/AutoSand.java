package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoSandModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * AutoSand v3: own state machine, no Baritone and no pathfinding library.
 *
 * FLY_SETUP -> SEARCH -> APPROACH -> MINE -> SEARCH ...
 *                  \-> SELL (enough glass collected) -> SEARCH
 *
 * Called every client tick from Plaguev2Client (same pattern as GuiMove).
 */
public final class AutoSand {

    private enum State {
        FLY_SETUP,
        SEARCH,
        APPROACH,
        MINE,
        SELL
    }

    /** A chosen sand block and the free air cell next to it (or null). */
    private record Pick(BlockPos pos, BlockPos cell) {
    }

    private static final class SectionRef {

        private final LevelChunkSection section;
        private final int baseX;
        private final int baseY;
        private final int baseZ;
        private final double minDistance;

        private SectionRef(
                LevelChunkSection section,
                int baseX,
                int baseY,
                int baseZ,
                double minDistance
        ) {
            this.section = section;
            this.baseX = baseX;
            this.baseY = baseY;
            this.baseZ = baseZ;
            this.minDistance = minDistance;
        }
    }

    private static final Predicate<BlockState> IS_SAND =
            state -> state.is(BlockTags.SAND);

    private static final double REACH = 4.3;
    private static final double CRUISE_ALTITUDE = 95.0;
    private static final double CRUISE_TOLERANCE = 1.5;
    private static final double LANDING_CLEARANCE = 0.01;
    private static double cruiseAltitude = CRUISE_ALTITUDE;
    private static final int NEARBY_RADIUS = 5;
    private static final int SCAN_INTERVAL = 10;

    /** Covered sand is only chosen when nothing exposed is close. */
    private static final double COVER_PENALTY = 10.0;

    private static final long DEBUG_INTERVAL_TICKS = 70L;

    private static final float MAX_HARDNESS = 3.0f;
    private static final long BLACKLIST_TICKS = 1200L;

    private static final int MAX_FLY_ATTEMPTS = 3;
    private static final int TAKEOFF_TIMEOUT = 200;

    private static final int MAX_SELL_FAILURES = 3;
    private static final int SELL_COOLDOWN_TICKS = 600;
    private static final int GUI_WAIT_TICKS = 40;

    private static final int APPROACH_TIMEOUT = 400;
    private static final int NO_PROGRESS_LIMIT = 70;
    private static final int MINE_TIMEOUT = 600;

    private static final float AIM_TOLERANCE = 6.0f;

    /** Sand the bot gave up on, with the tick when the entry expires. */
    private static final Map<BlockPos, Long> BLACKLIST = new HashMap<>();

    private static boolean active;
    private static boolean debug;
    private static long tickCounter;
    private static long lastDebugTick = Long.MIN_VALUE;

    private static State state = State.FLY_SETUP;
    private static int stateTicks;

    private static BlockPos target;
    private static BlockPos approachCell;
    private static BlockPos lastBroken;
    private static BlockPos lastBreakPos;
    private static int mineWaitTicks;
    private static Vec3 detourGoal;
    private static Vec3 previousDetourGoal;
    private static int detourSide;
    private static int detourAttempts;
    private static double bestDetourDistance = Double.MAX_VALUE;
    private static int detourNoProgress;

    private static double bestGoalDistance = Double.MAX_VALUE;
    private static int noProgress;

    private static int wait;
    private static int scanTimer;
    private static int flyAttempts;
    private static boolean cruiseBeforeSearch = true;

    private static int sellStep;
    private static int sellFailures;
    private static int sellCooldown;
    private static int glassBefore;
    private static int placed;
    private static int guiWait;
    private static int sourceIndex;

    private static float yawStep = 60.0f;
    private static float pitchStep = 45.0f;

    private AutoSand() {
    }

    // ------------------------------------------------------------
    // Read-only access for the Sand ESP debug overlay
    // ------------------------------------------------------------

    public static BlockPos getTarget() {
        return active ? target : null;
    }

    public static boolean isActive() {
        return active;
    }

    public static BlockPos getApproachCell() {
        return active ? approachCell : null;
    }

    public static List<BlockPos> getRouteWaypoints() {
        if (!active) return List.of();
        List<BlockPos> route = new ArrayList<>();
        if (detourGoal != null) route.add(BlockPos.containing(detourGoal));
        if (approachCell != null && !route.contains(approachCell)) route.add(approachCell);
        if (target != null && !route.contains(target)) route.add(target);
        return route;
    }

    /** Current committed navigation point for the debug overlay. */
    public static Vec3 getNavigationPoint() {
        if (!active || target == null) return null;
        return detourGoal != null ? detourGoal : aboveSand(target);
    }

    public static boolean isBlacklisted(BlockPos pos) {
        Long until = BLACKLIST.get(pos);

        if (until == null) {
            return false;
        }

        if (tickCounter > until) {
            BLACKLIST.remove(pos);
            return false;
        }

        return true;
    }

    private static void blacklist(BlockPos pos) {
        if (BLACKLIST.size() > 4000) {
            BLACKLIST.clear();
        }

        BLACKLIST.put(pos.immutable(), tickCounter + BLACKLIST_TICKS);
    }

    // ------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------

    public static void tick(Minecraft client) {
        Module found = ModuleManager.getInstance()
                .getModule("AutoSand");

        if (!(found instanceof AutoSandModule module)
                || !module.isEnabled()) {

            if (active) {
                stop(client);
            }

            return;
        }

        LocalPlayer player = client.player;

        if (player == null
                || client.level == null
                || client.gameMode == null) {

            if (active) {
                stop(client);
            }

            return;
        }

        tickCounter++;
        debug = module.debug.isEnabled();

        if (debug && tickCounter - lastDebugTick >= DEBUG_INTERVAL_TICKS) {
            String targetText = target == null ? "none"
                    : target.getX() + "," + target.getY() + "," + target.getZ();
            String detourText = detourGoal == null ? "none"
                    : String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.1f",
                    detourGoal.x, detourGoal.y, detourGoal.z);
            String patchText = lastBroken == null ? "none"
                    : lastBroken.getX() + "," + lastBroken.getY() + ","
                    + lastBroken.getZ();
            String mineText = "";
            if (target != null && client.level != null) {
                double targetDistance = player.getEyePosition()
                        .distanceTo(Vec3.atCenterOf(target));
                boolean visible = hasLineOfSight(
                        client, player, player.getEyePosition(),
                        Vec3.atCenterOf(target)
                );
                mineText = String.format(java.util.Locale.ROOT,
                        ", dist=%.2f, los=%s, ground=%s, water=%s",
                        targetDistance, visible, player.onGround(), player.isInWater());
            }
            debugMessage("status " + state + ", target=" + targetText
                    + ", patch=" + patchText + ", waypoint=" + detourText
                    + ", stuck=" + noProgress + ", detours=" + detourAttempts
                    + mineText);
            lastDebugTick = tickCounter;
        }

        boolean sellWindow =
                state == State.SELL
                        && client.screen instanceof AbstractContainerScreen<?>;

        // Pause while any other screen (chat, menu...) is open.
        if (client.screen != null && !sellWindow) {
            releaseKeys(client);
            return;
        }

        if (!active) {
            start(module, player);
        }

        if (wait > 0) {
            wait--;
            return;
        }

        stateTicks++;

        yawStep = module.rotationSpeed.getValue().floatValue();
        pitchStep = yawStep * 0.75f;

        // Landed or lost flight (server toggled it, death, ...):
        // take off again.
        if (module.useFlyCommand.isEnabled()
                && state != State.FLY_SETUP
                && state != State.SELL
                && state == State.SEARCH
                && cruiseBeforeSearch
                && (!isFlying(player) || player.onGround())) {

            if (debug) {
                debugMessage(
                        "lost flight: flying=" + isFlying(player)
                                + ", mayfly="
                                + player.getAbilities().mayfly
                                + ", onGround=" + player.onGround()
                );
            }

            flyAttempts = 0;
            target = null;
            approachCell = null;

            client.gameMode.stopDestroyBlock();
            releaseKeys(client);

            setState(State.FLY_SETUP);
        }

        switch (state) {
            case FLY_SETUP -> tickFlySetup(client, player, module);
            case SEARCH -> tickSearch(client, player, module);
            case APPROACH -> tickApproach(client, player, module);
            case MINE -> tickMine(client, player, module);
            case SELL -> tickSell(client, player, module);
        }
    }

    // ------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------

    private static void start(AutoSandModule module, LocalPlayer player) {
        active = true;

        target = null;
        approachCell = null;
        lastBroken = null;
        lastBreakPos = null;
        detourGoal = null;
        previousDetourGoal = null;
        detourSide = 0;
        detourAttempts = 0;
        bestDetourDistance = Double.MAX_VALUE;
        detourNoProgress = 0;
        BLACKLIST.clear();

        wait = 0;
        scanTimer = 0;
        flyAttempts = 0;
        cruiseBeforeSearch = true;
        // Do not force a player who starts on a high mountain to crouch
        // down to the normal cruise level before searching.
        cruiseAltitude = Math.max(CRUISE_ALTITUDE, player.getY());

        sellStep = 0;
        sellFailures = 0;
        sellCooldown = 0;

        setState(
                module.useFlyCommand.isEnabled()
                        ? State.FLY_SETUP
                        : State.SEARCH
        );
    }

    private static void stop(Minecraft client) {
        if (state == State.SELL) {
            closeWindow(client);
        }

        active = false;
        target = null;
        approachCell = null;
        lastBreakPos = null;

        releaseKeys(client);

        if (client.gameMode != null) {
            client.gameMode.stopDestroyBlock();
        }
    }

    private static void fail(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module,
            String message
    ) {
        player.displayClientMessage(
                Component.literal("[plague] AutoSand: " + message),
                false
        );

        module.setEnabled(false);
        stop(client);
    }

    private static void setState(State next) {
        if (debug && next != state) {
            if (tickCounter - lastDebugTick >= DEBUG_INTERVAL_TICKS
                    || lastDebugTick == Long.MIN_VALUE) {
                debugMessage("state " + state + " -> " + next);
                lastDebugTick = tickCounter;
            }
        }

        state = next;
        stateTicks = 0;
    }

    private static void debugMessage(String text) {
        LocalPlayer player = Minecraft.getInstance().player;

        if (player != null) {
            player.displayClientMessage(
                    Component.literal("[plague] AutoSand: " + text),
                    false
            );
        }
    }

    // ------------------------------------------------------------
    // FLY_SETUP
    // ------------------------------------------------------------

    private static void tickFlySetup(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        Options options = client.options;

        boolean airborne = !player.onGround();

        if (isFlying(player) && airborne) {
            options.keyJump.setDown(false);
            setState(State.SEARCH);
            return;
        }

        if (stateTicks > TAKEOFF_TIMEOUT) {
            fail(client, player, module, "could not take off.");
            return;
        }

        if (player.getAbilities().mayfly) {
            // Vanilla cancels flight while standing on the ground, so
            // jump first and switch flight on in the air (this is what
            // a double jump does).
            if (!airborne) {
                options.keyJump.setDown(true);
                return;
            }

            options.keyJump.setDown(false);

            player.getAbilities().flying = true;
            player.onUpdateAbilities();

            wait = 4;
            return;
        }

        releaseKeys(client);

        if (flyAttempts >= MAX_FLY_ATTEMPTS) {
            fail(
                    client,
                    player,
                    module,
                    "could not enable flight with /fly."
            );

            return;
        }

        flyAttempts++;

        player.connection.sendCommand("fly");

        wait = Math.max(
                20,
                module.actionDelay.getValue().intValue() * 2
        );
    }

    // ------------------------------------------------------------
    // SEARCH
    // ------------------------------------------------------------

    private static void tickSearch(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        if (cruiseBeforeSearch) {
            Options options = client.options;
            double altitudeError = cruiseAltitude - player.getY();

            if (Math.abs(altitudeError) <= CRUISE_TOLERANCE) {
                cruiseBeforeSearch = false;
                releaseKeys(client);
                scanTimer = 0;
            } else {
                if (altitudeError > 0.0 && handleOverheadBlock(client, player, module)) {
                    return;
                }
                options.keyUp.setDown(false);
                options.keySprint.setDown(false);
                options.keyJump.setDown(altitudeError > 0.0);
                options.keyShift.setDown(
                        altitudeError < 0.0 && roomBelow(client, player)
                );
                player.setXRot(Mth.approach(player.getXRot(), 0.0f, pitchStep));
                return;
            }
        }

        if (sellCooldown > 0) {
            sellCooldown--;
        }

        if (module.autoSell.isEnabled()
                && sellCooldown == 0
                && glassStacks(player)
                >= module.sellStacks.getValue().intValue()) {

            sellStep = 0;
            sellFailures = 0;

            releaseKeys(client);
            setState(State.SELL);
            return;
        }

        // Fast path: sand right next to the player.
        Pick pick = findNearby(client, player, module);

        // Slow path: sections of loaded chunks, nearest first.
        boolean fullScanDone = false;
        if (pick == null && scanTimer-- <= 0) {
            scanTimer = SCAN_INTERVAL;
            pick = findSand(client, player, module);
            fullScanDone = true;
        }

        if (pick != null) {
            detourGoal = null;
            previousDetourGoal = null;
            detourSide = 0;
            detourAttempts = 0;
            target = pick.pos();
            approachCell = pick.cell();

            bestGoalDistance = Double.MAX_VALUE;
            noProgress = 0;

            setState(State.APPROACH);
            return;
        }

        // Keep working nearby sand while grounded after a landing. Take
        // off again only after the current area has no usable target.
        if (module.useFlyCommand.isEnabled()
                && (!isFlying(player) || player.onGround())) {
            if (!fullScanDone) {
                releaseKeys(client);
                return;
            }

            cruiseBeforeSearch = true;
            flyAttempts = 0;
            releaseKeys(client);
            setState(State.FLY_SETUP);
            return;
        }

        // Nothing found: keep flying forward (sprinting) until more
        // chunks with sand are loaded.
        Options options = client.options;

        // After finishing a patch, cruise used to only press jump when a
        // block was ahead. That leaves the player pushing into the same
        // wall/underside forever. Commit to a clear side waypoint and keep
        // it until reached, then resume the straight search heading.
        Vec3 eye = player.getEyePosition();
        if (detourGoal != null && eye.distanceTo(detourGoal) <= 1.4) {
            detourGoal = null;
            previousDetourGoal = null;
            detourSide = 0;
            detourAttempts = 0;
        }
        if (detourGoal == null && blockedAhead(client, player)
                && module.avoidObstacles.isEnabled()) {
            float yaw = player.getYRot() * Mth.DEG_TO_RAD;
            Vec3 cruiseGoal = new Vec3(
                    player.getX() - Mth.sin(yaw) * 16.0,
                    eye.y,
                    player.getZ() + Mth.cos(yaw) * 16.0
            );
            detourGoal = findDetour(client, player, cruiseGoal);
        }
        if (detourGoal != null) {
            double dx = detourGoal.x - eye.x;
            double dy = detourGoal.y - eye.y;
            double dz = detourGoal.z - eye.z;
            double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
            face(player, detourGoal);
            options.keyUp.setDown(horizontalDistance > 0.8);
            options.keySprint.setDown(horizontalDistance > 6.0);
            options.keyJump.setDown(dy > 0.8);
            options.keyShift.setDown(dy < -1.2 && roomBelow(client, player));
            return;
        }

        options.keyUp.setDown(true);
        options.keySprint.setDown(true);
        options.keyShift.setDown(false);

        double altitudeError = cruiseAltitude - player.getY();
        options.keyJump.setDown(
                altitudeError > CRUISE_TOLERANCE || blockedAhead(client, player)
        );
        options.keyShift.setDown(
                altitudeError < -CRUISE_TOLERANCE && roomBelow(client, player)
        );
        player.setXRot(Mth.approach(player.getXRot(), 0.0f, pitchStep));
    }

    // ------------------------------------------------------------
    // APPROACH
    // ------------------------------------------------------------

    private static void tickApproach(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        if (target == null || !isSand(client, target)) {
            giveUpTarget(client, false);
            return;
        }

        if (stateTicks > APPROACH_TIMEOUT) {
            giveUpTarget(client, true);
            return;
        }

        boolean avoid = module.avoidObstacles.isEnabled();

        Vec3 eye = player.getEyePosition();
        Vec3 targetCenter = Vec3.atCenterOf(target);

        boolean lineOfSight = hasLineOfSight(
                client, player, eye, targetCenter
        );

        // When the sand is visible, line up above its exact center. While
        // it is still behind a wall, approach a free neighboring cell first.
        // Prefer a real exposed face around the sand. Flying to the exact
        // center above the block sent the player into leaf canopies, where
        // detour search repeatedly chose a waypoint on top of the tree.
        Vec3 baseGoal = approachCell != null
                ? Vec3.atCenterOf(approachCell)
                : aboveSand(target);
        Vec3 goal = baseGoal;

        if (detourGoal != null) {
            if (eye.distanceTo(detourGoal) <= 1.2) {
                if (clearRouteTo(client, player, baseGoal)) {
                    detourGoal = null;
                    previousDetourGoal = null;
                    detourSide = 0;
                    bestDetourDistance = Double.MAX_VALUE;
                    detourNoProgress = 0;
                } else {
                    if (++detourAttempts > 2) {
                        // Bound retries so a bad waypoint cannot create an
                        // endless left-right orbit around the same obstacle.
                        giveUpTarget(client, true);
                        return;
                    }
                    if (detourAttempts == 2) {
                        detourSide = -detourSide;
                        previousDetourGoal = null;
                    }
                    previousDetourGoal = detourGoal;
                    double landingY = aboveSand(target).y;
                    Vec3 verticalDrop = new Vec3(
                            player.getX(), landingY, player.getZ()
                    );
                    // Once beside the canopy, descend vertically first.
                    // Replanning another high lateral waypoint here made
                    // the controller orbit above the same tree forever.
                    if (eye.y > landingY + 0.8
                            && clearRouteTo(client, player, verticalDrop)) {
                        detourGoal = verticalDrop;
                    } else {
                        detourGoal = findDetour(client, player, baseGoal);
                    }
                    if (detourGoal == null) {
                        detourSide = -detourSide;
                        detourGoal = findDetour(client, player, baseGoal);
                    }
                    bestDetourDistance = Double.MAX_VALUE;
                    detourNoProgress = 0;
                }
            }
            if (detourGoal != null) {
                goal = detourGoal;
            }
        }

        // A waypoint can be collision-free yet unreachable by the current
        // steering (for example in water or against the underside of leaves).
        // Detect that separately; the old code reset progress every tick.
        if (detourGoal != null) {
            double waypointDistance = eye.distanceTo(detourGoal);
            if (waypointDistance < bestDetourDistance - 0.12) {
                bestDetourDistance = waypointDistance;
                detourNoProgress = 0;
            } else if (++detourNoProgress >= 40) {
                previousDetourGoal = detourGoal;
                if (++detourAttempts > 2) {
                    giveUpTarget(client, true);
                    return;
                }
                double landingY = aboveSand(target).y;
                Vec3 verticalDrop = new Vec3(player.getX(), landingY, player.getZ());
                detourGoal = eye.y > landingY + 0.8
                        && clearRouteTo(client, player, verticalDrop)
                        ? verticalDrop : findDetour(client, player, baseGoal);
                if (detourGoal == null) {
                    detourSide = -detourSide;
                    detourGoal = findDetour(client, player, baseGoal);
                }
                bestDetourDistance = Double.MAX_VALUE;
                detourNoProgress = 0;
                if (detourGoal != null) goal = detourGoal;
            }
        } else {
            bestDetourDistance = Double.MAX_VALUE;
            detourNoProgress = 0;
        }

        face(player, goal);

        double targetDistance = eye.distanceTo(targetCenter);
        double approachDistance = eye.distanceTo(goal);
        boolean routeBlocked = !clearRouteTo(client, player, goal);
        if (module.useFlyCommand.isEnabled()
                && (!isFlying(player) || player.onGround())
                && (targetDistance > REACH
                || (lineOfSight && approachDistance > 0.8))) {
            cruiseBeforeSearch = true;
            flyAttempts = 0;
            releaseKeys(client);
            setState(State.FLY_SETUP);
            return;
        }

        boolean canMine = targetDistance <= REACH
                && lineOfSight;

        // Completely enclosed sand has no usable approach side.
        if (!lineOfSight && approachCell == null) {
            giveUpTarget(client, true);
            return;
        }

        if (canMine) {
            releaseKeys(client);
            setState(State.MINE);
            return;
        }

        // Watchdog: no real progress toward the goal -> skip this
        // sand and look for another one (this stops circling).
        double goalDistance = eye.distanceTo(goal);

        if (detourGoal != null) {
            // A side step can temporarily increase the distance to the
            // sand while it gets around the wall.
            noProgress = 0;
            bestGoalDistance = Double.MAX_VALUE;
        } else if (goalDistance < bestGoalDistance - 0.4) {
            bestGoalDistance = goalDistance;
            noProgress = 0;

        } else if (++noProgress > NO_PROGRESS_LIMIT) {
            giveUpTarget(client, true);
            return;
        }

        // Reaching a detour waypoint is progress. Do not abandon the sand
        // there; replan the next leg around the same obstacle instead.
        if (avoid && detourGoal == null && goalDistance < 0.9) {
            giveUpTarget(client, true);
            return;
        }

        double dx = goal.x - eye.x;
        double dz = goal.z - eye.z;

        double horizontal = Math.sqrt(dx * dx + dz * dz);

        boolean blocked = routeBlocked
                || player.horizontalCollision
                || (horizontal > 3.0 && blockedAhead(client, player));

        if (blocked && detourGoal == null
                && approachDistance > 1.2 && avoid) {
            Vec3 detour = findDetour(client, player, goal);
            if (detour != null) {
                detourGoal = detour;
                previousDetourGoal = null;
                detourAttempts = 0;
                bestDetourDistance = Double.MAX_VALUE;
                detourNoProgress = 0;
                goal = detour;
                dx = goal.x - eye.x;
                dz = goal.z - eye.z;
                horizontal = Math.sqrt(dx * dx + dz * dz);
                face(player, goal);
                // The old blocked result referred to the direct route to
                // the sand. Recheck the selected detour segment so a safe
                // lower waypoint can actually enable descent this tick.
                routeBlocked = !clearRouteTo(client, player, goal);
                noProgress = 0;
                bestGoalDistance = Double.MAX_VALUE;
            }
        }

        boolean needUp = goal.y > eye.y + 0.8
                || (blocked && player.getY() < cruiseAltitude - 1.0);

        // A blocked horizontal route must not suppress a clear vertical
        // descent. This was leaving the player hovering beside the sand
        // while the controller kept steering around the canopy.
        boolean needDown = roomBelow(client, player)
                && (goal.y < eye.y - 1.2
                || player.getY() > cruiseAltitude + 2.0);

        Options options = client.options;

        options.keyUp.setDown(horizontal > 0.8);
        options.keySprint.setDown(horizontal > 6.0);

        // Obstacle in front: climb over it.
        options.keyJump.setDown(needUp || blocked);
        options.keyShift.setDown(needDown);
    }

    // ------------------------------------------------------------
    // MINE (the sand itself, or whatever covers it)
    // ------------------------------------------------------------

    private static void tickMine(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        if (target == null || !isSand(client, target)) {
            // Broken: remember where we were working.
            if (target != null) {
                lastBroken = target;
            }

            giveUpTarget(client, false);
            return;
        }

        if (stateTicks > MINE_TIMEOUT) {
            giveUpTarget(client, true);
            return;
        }

        if (findShovel(player) < 0) {
            fail(client, player, module, "no shovel in the hotbar.");
            return;
        }

        Vec3 eye = player.getEyePosition();
        Vec3 center = Vec3.atCenterOf(target);

        if (eye.distanceTo(center) > REACH + 0.5) {
            bestGoalDistance = Double.MAX_VALUE;
            noProgress = 0;

            setState(State.APPROACH);
            return;
        }

        // What is actually in the way between the eyes and the sand?
        BlockPos breakPos = target;

        Direction direction = Direction.getApproximateNearest(
                eye.x - center.x,
                eye.y - center.y,
                eye.z - center.z
        );

        BlockHitResult clip = client.level.clip(
                new ClipContext(
                        eye,
                        center,
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        player
                )
        );

        if (clip.getType() == HitResult.Type.BLOCK) {
            breakPos = clip.getBlockPos();
            direction = clip.getDirection();
        }

        BlockState breakState =
                client.level.getBlockState(breakPos);

        if (!breakPos.equals(target)
                && !breakState.is(BlockTags.SAND)) {

            float hardness = breakState.getDestroySpeed(
                    client.level,
                    breakPos
            );

            if (!module.digObstacles.isEnabled()
                    || hardness < 0.0f
                    || hardness > MAX_HARDNESS) {

                // Cannot be reached: look for another sand block.
                giveUpTarget(client, true);
                return;
            }
        }

        if (!breakPos.equals(lastBreakPos)) {
            lastBreakPos = breakPos.immutable();
            mineWaitTicks = 0;
            stateTicks = 0;
            // continueDestroyBlock only advances an active break action.
            // Start the action explicitly whenever the aimed block changes;
            // this is especially important after approaching underwater sand.
            client.gameMode.startDestroyBlock(breakPos, direction);
        }

        int tool = bestTool(player, breakState);

        if (tool >= 0
                && player.getInventory().getSelectedSlot() != tool) {

            player.getInventory().setSelectedSlot(tool);
        }

        float error = face(player, Vec3.atCenterOf(breakPos));

        if (error > AIM_TOLERANCE) {
            return;
        }

        if (mineWaitTicks > 0) {
            mineWaitTicks--;
            return;
        }

        client.gameMode.continueDestroyBlock(breakPos, direction);
        player.swing(InteractionHand.MAIN_HAND);
        int baseDelay = Math.max(1, module.actionDelay.getValue().intValue() / 2);
        mineWaitTicks = Math.max(1, baseDelay
                + ThreadLocalRandom.current().nextInt(-1, 2));
    }

    private static boolean handleOverheadBlock(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        BlockPos headPos = BlockPos.containing(player.getX(),
                player.getBoundingBox().maxY + 0.02, player.getZ());
        BlockState headState = client.level.getBlockState(headPos);
        if (headState.getCollisionShape(client.level, headPos).isEmpty()) {
            lastBreakPos = null;
            mineWaitTicks = 0;
            client.options.keyLeft.setDown(false);
            client.options.keyRight.setDown(false);
            return false;
        }

        Options options = client.options;
        options.keyJump.setDown(false);
        options.keyUp.setDown(false);
        if (module.digObstacles.isEnabled()) {
            float hardness = headState.getDestroySpeed(client.level, headPos);
            if (hardness >= 0.0f && hardness <= MAX_HARDNESS) {
                int tool = bestTool(player, headState);
                if (tool >= 0) player.getInventory().setSelectedSlot(tool);
                float aimError = face(player, Vec3.atCenterOf(headPos));
                if (!headPos.equals(lastBreakPos)) {
                    lastBreakPos = headPos.immutable();
                    client.gameMode.startDestroyBlock(headPos, Direction.DOWN);
                }
                if (aimError <= AIM_TOLERANCE) {
                    client.gameMode.continueDestroyBlock(headPos, Direction.DOWN);
                    player.swing(InteractionHand.MAIN_HAND);
                }
                return true;
            }
        }

        boolean strafeLeft = (tickCounter / 12L & 1L) == 0L;
        options.keyLeft.setDown(strafeLeft);
        options.keyRight.setDown(!strafeLeft);
        return true;
    }

    private static void giveUpTarget(
            Minecraft client,
            boolean markUnreachable
    ) {
        if (markUnreachable && target != null) {
            blacklist(target);
        }

        target = null;
        approachCell = null;
        detourGoal = null;
        previousDetourGoal = null;
        detourSide = 0;
        lastBreakPos = null;
        scanTimer = 0;

        client.gameMode.stopDestroyBlock();
        releaseKeys(client);

        setState(State.SEARCH);
    }

    // ------------------------------------------------------------
    // SELL: /ah sellgui <price>, put glass into the window
    // ------------------------------------------------------------

    private static void tickSell(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        releaseKeys(client);

        int delay = Math.max(
                2,
                module.actionDelay.getValue().intValue()
        );

        switch (sellStep) {
            // Open the window.
            case 0 -> {
                glassBefore = glassStacks(player);

                if (glassBefore == 0) {
                    finishSell(client);
                    return;
                }

                long price = Math.round(
                        module.sellPrice.getValue()
                );

                player.connection.sendCommand(
                        "ah sellgui " + price
                );

                placed = 0;
                guiWait = 0;

                sellStep = 1;
                wait = 2;
            }

            // Wait until the window opens.
            case 1 -> {
                if (client.screen
                        instanceof AbstractContainerScreen<?>) {

                    sellStep = 2;
                    wait = delay;
                    return;
                }

                if (++guiWait > GUI_WAIT_TICKS) {
                    sellFailure(client, player, delay);
                }
            }

            // Pick up one glass stack.
            case 2 -> {
                if (!(client.screen
                        instanceof AbstractContainerScreen<?> screen)) {

                    sellFailure(client, player, delay);
                    return;
                }

                AbstractContainerMenu menu = screen.getMenu();

                Slot source = findGlassSlot(menu, player);

                if (placed
                        >= module.stacksPerSale.getValue().intValue()
                        || source == null) {

                    sellStep = 4;
                    return;
                }

                sourceIndex = source.index;

                client.gameMode.handleInventoryMouseClick(
                        menu.containerId,
                        source.index,
                        0,
                        ClickType.PICKUP,
                        player
                );

                sellStep = 3;
                wait = Math.max(1, delay / 2);
            }

            // Put it into a free slot of the window.
            case 3 -> {
                if (!(client.screen
                        instanceof AbstractContainerScreen<?> screen)) {

                    sellFailure(client, player, delay);
                    return;
                }

                AbstractContainerMenu menu = screen.getMenu();

                Slot free = findFreeWindowSlot(menu, player);

                if (free == null) {
                    // No room: give the stack back and finish.
                    client.gameMode.handleInventoryMouseClick(
                            menu.containerId,
                            sourceIndex,
                            0,
                            ClickType.PICKUP,
                            player
                    );

                    sellStep = 4;
                    return;
                }

                client.gameMode.handleInventoryMouseClick(
                        menu.containerId,
                        free.index,
                        0,
                        ClickType.PICKUP,
                        player
                );

                placed++;

                sellStep = 2;
                wait = delay;
            }

            // Close the window.
            case 4 -> {
                closeWindow(client);

                sellStep = 5;
                wait = delay * 2;
            }

            // Check the result.
            default -> {
                if (glassStacks(player) >= glassBefore) {
                    sellFailure(client, player, delay);
                    return;
                }

                sellFailures = 0;

                sellStep = 0;
                wait = delay;
            }
        }
    }

    private static void sellFailure(
            Minecraft client,
            LocalPlayer player,
            int delay
    ) {
        closeWindow(client);

        if (++sellFailures >= MAX_SELL_FAILURES) {
            player.displayClientMessage(
                    Component.literal(
                            "[plague] AutoSand: selling did not "
                                    + "work, will retry later."
                    ),
                    false
            );

            sellCooldown = SELL_COOLDOWN_TICKS;
            finishSell(client);
            return;
        }

        sellStep = 0;
        wait = delay * 2;
    }

    private static void finishSell(Minecraft client) {
        closeWindow(client);

        sellStep = 0;
        setState(State.SEARCH);
    }

    private static void closeWindow(Minecraft client) {
        if (client.player != null
                && client.screen instanceof AbstractContainerScreen<?>) {

            client.player.closeContainer();
        }
    }

    private static Slot findGlassSlot(
            AbstractContainerMenu menu,
            LocalPlayer player
    ) {
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory()
                    && slot.getItem().is(Items.GLASS)) {

                return slot;
            }
        }

        return null;
    }

    private static Slot findFreeWindowSlot(
            AbstractContainerMenu menu,
            LocalPlayer player
    ) {
        ItemStack carried = menu.getCarried();

        for (Slot slot : menu.slots) {
            if (slot.container != player.getInventory()
                    && !slot.hasItem()
                    && slot.mayPlace(carried)) {

                return slot;
            }
        }

        return null;
    }

    // ------------------------------------------------------------
    // Sand search
    // ------------------------------------------------------------

    private static double score(
            double distance,
            boolean exposed,
            BlockPos pos
    ) {
        double value = distance + (exposed ? 0.0 : COVER_PENALTY);
        return value;
    }

    /**
     * Fast search in a small cube around the player.
     */
    private static Pick findNearby(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        ClientLevel level = client.level;

        boolean allowCovered = module.digObstacles.isEnabled();

        Vec3 eye = player.getEyePosition();
        BlockPos origin = player.blockPosition();

        BlockPos.MutableBlockPos pos =
                new BlockPos.MutableBlockPos();

        BlockPos.MutableBlockPos neighbor =
                new BlockPos.MutableBlockPos();

        double best = Double.MAX_VALUE;
        BlockPos bestPos = null;
        Direction bestDirection = null;

        for (int dx = -NEARBY_RADIUS; dx <= NEARBY_RADIUS; dx++) {
            for (int dy = -NEARBY_RADIUS; dy <= NEARBY_RADIUS; dy++) {
                for (int dz = -NEARBY_RADIUS;
                     dz <= NEARBY_RADIUS;
                     dz++) {

                    pos.set(
                            origin.getX() + dx,
                            origin.getY() + dy,
                            origin.getZ() + dz
                    );

                    if (!level.getBlockState(pos)
                            .is(BlockTags.SAND)) {
                        continue;
                    }

                    double distance = distanceTo(eye, pos);

                    if (distance > REACH - 0.2
                            || distance >= best) {
                        continue;
                    }

                    if (isBlacklisted(pos)) {
                        continue;
                    }

                    Direction direction =
                            exposedDirection(level, pos, neighbor, eye);

                    boolean exposed = direction != null;

                    if (!exposed && !allowCovered) {
                        continue;
                    }

                    double value = score(distance, exposed, pos);

                    if (value < best) {
                        best = value;
                        bestPos = pos.immutable();
                        bestDirection = direction;
                    }
                }
            }
        }

        return toPick(bestPos, bestDirection);
    }

    /**
     * Full search over loaded chunk sections that contain sand.
     * Sections are visited nearest first and the search stops as soon
     * as no remaining section can beat the best result, so the cost
     * stays small even with a large radius.
     */
    private static Pick findSand(
            Minecraft client,
            LocalPlayer player,
            AutoSandModule module
    ) {
        ClientLevel level = client.level;

        int radius = module.searchRadius.getValue().intValue();
        boolean allowCovered = module.digObstacles.isEnabled();

        Vec3 eye = player.getEyePosition();
        BlockPos origin = player.blockPosition();

        int minChunkX = (origin.getX() - radius) >> 4;
        int maxChunkX = (origin.getX() + radius) >> 4;
        int minChunkZ = (origin.getZ() - radius) >> 4;
        int maxChunkZ = (origin.getZ() + radius) >> 4;

        int minSection = level.getMinSectionY();

        List<SectionRef> refs = new ArrayList<>();

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }

                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();

                for (int index = 0; index < sections.length; index++) {
                    LevelChunkSection section = sections[index];

                    if (section.hasOnlyAir()
                            || !section.maybeHas(IS_SAND)) {
                        continue;
                    }

                    int baseX = cx << 4;
                    int baseY = (minSection + index) << 4;
                    int baseZ = cz << 4;

                    double minDistance = boxDistance(
                            eye,
                            baseX,
                            baseY,
                            baseZ
                    );

                    if (minDistance > radius) {
                        continue;
                    }

                    refs.add(
                            new SectionRef(
                                    section,
                                    baseX,
                                    baseY,
                                    baseZ,
                                    minDistance
                            )
                    );
                }
            }
        }

        refs.sort(Comparator.comparingDouble(ref -> ref.minDistance));

        BlockPos.MutableBlockPos pos =
                new BlockPos.MutableBlockPos();

        BlockPos.MutableBlockPos neighbor =
                new BlockPos.MutableBlockPos();

        double best = Double.MAX_VALUE;
        BlockPos bestPos = null;
        Direction bestDirection = null;

        for (SectionRef ref : refs) {
            // Every score is at least the distance, so nothing in
            // this or any later section can win anymore.
            if (ref.minDistance >= best) {
                break;
            }

            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int ly = 0; ly < 16; ly++) {
                        if (!ref.section.getBlockState(lx, ly, lz)
                                .is(BlockTags.SAND)) {
                            continue;
                        }

                        pos.set(
                                ref.baseX + lx,
                                ref.baseY + ly,
                                ref.baseZ + lz
                        );

                        double distance = distanceTo(eye, pos);

                        if (distance > radius || distance >= best) {
                            continue;
                        }

                        if (isBlacklisted(pos)) {
                            continue;
                        }

                        Direction direction = exposedDirection(
                                level, pos, neighbor, eye
                        );

                        boolean exposed = direction != null;

                        if (!exposed && !allowCovered) {
                            continue;
                        }

                        double value = score(distance, exposed, pos);

                        if (value < best) {
                            best = value;
                            bestPos = pos.immutable();
                            bestDirection = direction;
                        }
                    }
                }
            }
        }

        return toPick(bestPos, bestDirection);
    }

    private static Pick toPick(BlockPos pos, Direction direction) {
        if (pos == null) {
            return null;
        }

        return new Pick(
                pos,
                direction == null ? null : pos.relative(direction)
        );
    }

    /** Distance from a point to the 16x16x16 box at (x, y, z). */
    private static double boxDistance(
            Vec3 point,
            int x,
            int y,
            int z
    ) {
        double dx = Math.max(
                Math.max(x - point.x, 0.0),
                point.x - (x + 16)
        );

        double dy = Math.max(
                Math.max(y - point.y, 0.0),
                point.y - (y + 16)
        );

        double dz = Math.max(
                Math.max(z - point.z, 0.0),
                point.z - (z + 16)
        );

        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double distanceTo(Vec3 eye, BlockPos pos) {
        double dx = pos.getX() + 0.5 - eye.x;
        double dy = pos.getY() + 0.5 - eye.y;
        double dz = pos.getZ() + 0.5 - eye.z;

        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Eye position that leaves the configured gap above the sand. */
    private static Vec3 aboveSand(BlockPos pos) {
        return new Vec3(
                pos.getX() + 0.5,
                pos.getY() + 2.62 + LANDING_CLEARANCE,
                pos.getZ() + 0.5
        );
    }

    /**
     * Side of the sand block that touches air and is closest to the
     * player, or null when the block is completely covered.
     */
    private static Direction exposedDirection(
            ClientLevel level,
            BlockPos pos,
            BlockPos.MutableBlockPos neighbor,
            Vec3 eye
    ) {
        Direction best = null;
        double bestDistance = Double.MAX_VALUE;

        for (Direction direction : Direction.values()) {
            neighbor.setWithOffset(pos, direction);

            BlockState adjacent = level.getBlockState(neighbor);
            // Plants such as grass are non-air block states, but have no
            // collision volume and must not hide an otherwise reachable
            // sand face. Water is also a valid approach side for mining.
            boolean passable = adjacent.getCollisionShape(level, neighbor).isEmpty()
                    || !adjacent.getFluidState().isEmpty();
            if (!passable) {
                continue;
            }

            double distance = distanceTo(eye, neighbor);

            if (distance < bestDistance) {
                bestDistance = distance;
                best = direction;
            }
        }

        return best;
    }

    private static boolean isSand(
            Minecraft client,
            BlockPos pos
    ) {
        return client.level.getBlockState(pos)
                .is(BlockTags.SAND);
    }

    /** True when nothing solid except the sand itself is in the way. */
    private static boolean hasLineOfSight(
            Minecraft client,
            LocalPlayer player,
            Vec3 eye,
            Vec3 center
    ) {
        BlockHitResult clip = client.level.clip(
                new ClipContext(
                        eye,
                        center,
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        player
                )
        );

        return clip.getType() != HitResult.Type.BLOCK
                || clip.getBlockPos().equals(target);
    }

    // ------------------------------------------------------------
    // Inventory helpers
    // ------------------------------------------------------------

    private static int findShovel(LocalPlayer player) {
        Inventory inventory = player.getInventory();

        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getItem(slot).is(ItemTags.SHOVELS)) {
                return slot;
            }
        }

        return -1;
    }

    /**
     * Sand is always dug with a shovel. Anything else that covers the
     * sand is dug with the fastest tool in the hotbar.
     */
    private static int bestTool(
            LocalPlayer player,
            BlockState block
    ) {
        Inventory inventory = player.getInventory();

        boolean shovelOnly = block.is(BlockTags.SAND);

        int best = -1;
        float bestSpeed = 0.0f;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getItem(slot);

            if (shovelOnly && !stack.is(ItemTags.SHOVELS)) {
                continue;
            }

            float speed = stack.getDestroySpeed(block);

            if (speed > bestSpeed) {
                bestSpeed = speed;
                best = slot;
            }
        }

        return best;
    }

    private static int glassStacks(LocalPlayer player) {
        Inventory inventory = player.getInventory();

        int count = 0;

        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getItem(slot).is(Items.GLASS)) {
                count++;
            }
        }

        return count;
    }

    // ------------------------------------------------------------
    // Movement helpers
    // ------------------------------------------------------------

    private static boolean isFlying(LocalPlayer player) {
        return player.getAbilities().flying;
    }

    private static void releaseKeys(Minecraft client) {
        Options options = client.options;

        options.keyUp.setDown(false);
        options.keyJump.setDown(false);
        options.keyShift.setDown(false);
        options.keySprint.setDown(false);
    }

    /** True when something solid is about two blocks ahead. */
    private static boolean blockedAhead(
            Minecraft client,
            LocalPlayer player
    ) {
        float yaw = player.getYRot() * Mth.DEG_TO_RAD;

        double dx = -Mth.sin(yaw) * 2.0;
        double dz = Mth.cos(yaw) * 2.0;

        AABB box = player.getBoundingBox().move(dx, 0.0, dz);

        return !client.level.noCollision(player, box);
    }

    /** True when there is free space under the player. */
    private static boolean roomBelow(
            Minecraft client,
            LocalPlayer player
    ) {
        AABB box = player.getBoundingBox().move(
                0.0,
                -LANDING_CLEARANCE,
                0.0
        );

        return client.level.noCollision(player, box);
    }

    /**
     * Find a short clear side step when a direct approach is blocked.
     * The endpoint and intermediate player boxes must all be collision-free.
     */
    private static Vec3 findDetour(
            Minecraft client,
            LocalPlayer player,
            Vec3 goal
    ) {
        double toX = goal.x - player.getX();
        double toZ = goal.z - player.getZ();
        double length = Math.sqrt(toX * toX + toZ * toZ);
        if (length < 0.001) {
            return null;
        }

        toX /= length;
        toZ /= length;

        double bestScore = Double.MAX_VALUE;
        Vec3 best = null;
        int bestSide = detourSide;
        double[] angles = detourSide == 0
                ? new double[]{45, -45, 70, -70, 100, -100, 135, -135, 160, -160}
                : detourSide > 0
                ? new double[]{45, 70, 100, 135, 160}
                : new double[]{-45, -70, -100, -135, -160};

        double eyeY = player.getEyePosition().y;
        double lowestEyeY = Math.max(goal.y, eyeY - 64.0);

        for (double angle : angles) {
            double radians = Math.toRadians(angle);
            double dirX = toX * Math.cos(radians) - toZ * Math.sin(radians);
            double dirZ = toX * Math.sin(radians) + toZ * Math.cos(radians);
            for (double distance : new double[]{4.0, 7.0, 10.0, 14.0}) {
                double x = player.getX() + dirX * distance;
                double z = player.getZ() + dirZ * distance;
                double candidateSideSign = toX * dirZ - toZ * dirX;
                int candidateSide = candidateSideSign >= 0.0 ? 1 : -1;

                for (double candidateY = lowestEyeY;
                     candidateY <= eyeY;
                     candidateY += 8.0) {
                    Vec3 candidate = new Vec3(x, candidateY, z);
                    if (!clearRouteTo(client, player, candidate)) continue;

                    double candidateGoalDistance = candidate.distanceTo(goal);
                    double forward = dirX * toX + dirZ * toZ;
                    // Reject backwards waypoints. They were the source of
                    // the visible left-right orbit around large obstacles.
                    if (forward < 0.15) continue;
                    double score = candidateGoalDistance + distance * 0.2;
                    if (previousDetourGoal != null
                            && candidate.distanceTo(previousDetourGoal) < 2.0) {
                        score += 100.0;
                    }

                    if (score < bestScore) {
                        bestScore = score;
                        best = candidate;
                        // Keep the same side for the complete obstacle pass.
                        if (detourSide == 0) bestSide = candidateSide;
                    }
                }
            }
        }

        if (best != null) detourSide = bestSide;

        return best;
    }

    /** Check the full player hitbox along the descent/approach segment. */
    private static boolean clearRouteTo(
            Minecraft client,
            LocalPlayer player,
            Vec3 eyeGoal
    ) {
        Vec3 eye = player.getEyePosition();
        double dx = eyeGoal.x - eye.x;
        double dy = eyeGoal.y - eye.y;
        double dz = eyeGoal.z - eye.z;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = Math.max(2, (int) Math.ceil(distance / 0.45));
        AABB body = player.getBoundingBox();
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            if (!client.level.noCollision(player,
                    body.move(dx * t, dy * t, dz * t))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Turns the player toward a point, limited by the Rotation Speed
     * setting per tick. Returns the remaining angle error in degrees.
     */
    private static float face(LocalPlayer player, Vec3 point) {
        Vec3 eye = player.getEyePosition();

        double dx = point.x - eye.x;
        double dy = point.y - eye.y;
        double dz = point.z - eye.z;

        double horizontal = Math.sqrt(dx * dx + dz * dz);

        float wantedYaw = (float) (
                Math.toDegrees(Math.atan2(dz, dx)) - 90.0
        );

        float wantedPitch = (float) -Math.toDegrees(
                Math.atan2(dy, horizontal)
        );

        float yaw = Mth.approachDegrees(
                player.getYRot(),
                wantedYaw,
                yawStep
        );

        float pitch = Mth.clamp(
                Mth.approach(
                        player.getXRot(),
                        wantedPitch,
                        pitchStep
                ),
                -90.0f,
                90.0f
        );

        player.setYRot(yaw);
        player.setXRot(pitch);

        return Math.abs(Mth.wrapDegrees(wantedYaw - yaw))
                + Math.abs(wantedPitch - pitch);
    }
}
