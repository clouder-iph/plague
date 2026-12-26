package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoSandV2Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** A small, independent A* flight controller for AutoSandV2. */
public final class AutoSandV2 {
    private record Node(BlockPos pos, double score) { }
    private record SectionRef(LevelChunkSection section, int x, int y, int z,
                              double minDistance) { }
    private record SandCandidate(BlockPos pos, double distance) { }
    private static final int MAX_EXPANSIONS = 3_000;
    private static final int BORDER = 2500;
    private static int scanCursor;
    private static int pauseTicks;
    private static final Map<BlockPos, Long> ignored = new HashMap<>();
    private static BlockPos nearTarget;
    private static int nearTicks;
    private static int trappedTicks;
    private static BlockPos humanTarget;
    private static double curvePhase;
    private static double curveAmount;
    private static int forcedExplore;
    private static int blockedTicks;
    private static int unstickTicks;
    private static Vec3 unstickDir = Vec3.ZERO;
    private static long progressTick;
    private static Vec3 progressAnchor = Vec3.ZERO;
    private static String debugState = "";
    private static long debugTick;
    private static final int SCAN_INTERVAL = 12;
    private static final int BLACKLIST_TICKS = 300;
    private static final double REACH = 4.25;
    // Ticks spent on one block (turning + digging) before it counts as failed.
    private static final int MINE_LIMIT = 120;
    // Failed blocks in a row before the whole deposit is abandoned.
    private static final int MAX_FAILS = 3;
    private static final long AREA_TICKS = 2400;
    private static final double AREA_RADIUS = 12.0;

    private record Area(BlockPos center, long until) { }
    private static final List<Area> areas = new ArrayList<>();
    private static BlockPos miningTarget;
    private static int miningTicks;
    private static int failStreak;
    // Scans in a row that produced no target; only then fly off to search.
    private static int emptyScans;
    private static boolean noSandFound;

    // Exploration while no sand is loaded.
    private static double exploreYaw = Double.NaN;
    private static double exploreLeft;
    private static int exploreLegs;

    private static boolean wasActive;
    private static long ticks;
    private static int scanCooldown;
    private static long lastDebug;
    private static BlockPos target;
    private static boolean aimingTarget;
    private static BlockPos lastBreaking;
    private static List<BlockPos> path = List.of();
    private static int pathIndex;
    private static Vec3 progressPosition;
    private static int noProgressTicks;
    private static long targetSince;
    private static long lastMineTick;
    private static int finalWait;
    private static long lastPlanTick = Long.MIN_VALUE;
    private static final Map<BlockPos, Long> blacklist = new HashMap<>();

    private AutoSandV2() { }

    public static boolean isActive() {
        return wasActive;
    }

    public static BlockPos getTarget() {
        return isActive() ? target : null;
    }

    public static BlockPos getNextWaypoint() {
        return isActive() && !path.isEmpty() && pathIndex < path.size()
                ? path.get(pathIndex) : null;
    }

    public static Vec3 getNavigationPoint() {
        BlockPos waypoint = getNextWaypoint();
        return waypoint == null ? null : nodePoint(waypoint);
    }

    public static void tick(Minecraft client) {
        Module found = ModuleManager.getInstance().getModule("AutoSandV2");
        if (!(found instanceof AutoSandV2Module module) || !module.isEnabled()) {
            if (wasActive) reset(client);
            wasActive = false;
            return;
        }
        LocalPlayer player = client.player;
        if (player == null || client.level == null || client.gameMode == null
                || pausedBy(client.screen)) {
            clearInput(client);
            return;
        }
        wasActive = true;
        ticks++;

        if (!player.getAbilities().flying) {
            clearInput(client);
            if (player.getAbilities().mayfly) {
                player.getAbilities().flying = true;
                player.connection.send(new ServerboundPlayerAbilitiesPacket(
                        player.getAbilities()));
                client.options.keyJump.setDown(true);
                return;
            }
            // Ask Minecraft's normal movement input to jump. No chat
            // commands are emitted; server flight permissions are required.
            client.options.keyJump.setDown(true);
            return;
        }

        if (target != null && !client.level.getBlockState(target).is(BlockTags.SAND)) {
            if (ticks - lastMineTick < 60) {
                progressTick = ticks;
                failStreak = 0;
                pauseTicks = module.humanize.isEnabled()
                        ? (int) Math.round(Math.random() * module.reaction.getValue())
                        : 2 + (int) (Math.random() * 3);
            }
            miningTarget = null;
            miningTicks = 0;
            scanCooldown = 0;
            emptyScans = 0;
            noSandFound = false;
            target = null;
            aimingTarget = false;
            path = List.of();
            pathIndex = 0;
            lastBreaking = null;
            client.gameMode.stopDestroyBlock();
        }

        if (pauseTicks > 0) {
            pauseTicks--;
            clearInput(client);
            player.setDeltaMovement(player.getDeltaMovement().scale(0.5));
            return;
        }

        // Watchdog: no flight and no broken block for 10 s means we are stuck
        // (unreachable sand, no route...). Fly somewhere else and search again.
        if (player.position().distanceToSqr(progressAnchor) > 36.0) {
            progressAnchor = player.position();
            progressTick = ticks;
        }
        if (ticks - progressTick > 100) {
            progressTick = ticks;
            forcedExplore = 120;
            blacklistAndReset(client);
            maybeDebug(player, module, "STUCK: flying on to search elsewhere");
        }
        boolean human = module.humanize.isEnabled();
        RotationSmoother.humanize = human;
        if (!human) {
            RotationSmoother.speedFactor = 1.0;
        } else if (target != null && !target.equals(humanTarget)) {
            // Every block gets its own aim speed and its own bend of the path.
            humanTarget = target.immutable();
            RotationSmoother.speedFactor =
                    1.0 - Math.random() * module.aimSpread.getValue() / 100.0;
            curvePhase = Math.random() * Math.PI * 2.0;
            curveAmount = (Math.random() * 0.8 + 0.2) * module.curve.getValue() / 100.0 * 0.6;
        }
        if (!human) {
            curveAmount = 0.0;
        }
        if (escapeTrap(client, player, module)) {
            progressTick = ticks;
            return;
        }
        if (ShovelRepair.busy()) {
            clearInput(client);
            progressTick = ticks;
            return;
        }
        if (GlassSeller.busy()) {
            clearInput(client);
            player.setDeltaMovement(Vec3.ZERO);
            progressTick = ticks;
            return;
        }
        if (unstickTicks > 0) {
            unstickTicks--;
            clearInput(client);
            player.setDeltaMovement(unstickDir.scale(0.45));
            return;
        }
        blockedTicks = player.horizontalCollision || player.verticalCollision
                ? blockedTicks + 1 : 0;
        if (blockedTicks > 12 && !aimingTarget) {
            blockedTicks = 0;
            double yaw = Math.toRadians(player.getYRot());
            unstickDir = freeDirection(client, player, -Math.sin(yaw), Math.cos(yaw));
            unstickTicks = 14;
            blacklistAndReset(client);
            return;
        }
        if (forcedExplore > 0) {
            forcedExplore--;
            explore(client, player, module);
            return;
        }

        if (target == null && scanCooldown-- <= 0) {
            scanCooldown = SCAN_INTERVAL;
            selectTarget(client, player, module);
        }
        if (target == null) {
            if (noSandFound || emptyScans >= 6) {
                explore(client, player, module);
            } else {
                clearInput(client);
                player.setDeltaMovement(Vec3.ZERO);
            }
            return;
        }
        emptyScans = 0;
        exploreYaw = Double.NaN;

        if (path.isEmpty() || pathIndex >= path.size()) {
            path = planPath(client, player, target);
            lastPlanTick = ticks;
            pathIndex = path.isEmpty() ? 0 : Math.min(1, path.size() - 1);
            if (path.isEmpty()) {
                blacklist.put(target.immutable(), ticks + BLACKLIST_TICKS);
                maybeDebug(player, module, "no path to " + target);
                target = null;
                aimingTarget = false;
                clearInput(client);
                return;
            }
        }

        Vec3 eye = player.getEyePosition();
        // Try several points of the block, not only its center. A single
        // center ray often hits a neighbour, which left the module hovering
        // at the access point forever (path=0/1, 0.0 bps).
        // A block that does not break within the limit (under ice, protected...)
        // is given up together with the 10x10 area around it.
        if (!target.equals(nearTarget)) {
            nearTarget = target.immutable();
            nearTicks = 0;
        }
        if (eye.distanceTo(Vec3.atCenterOf(target)) < 6.0
                && ++nearTicks > module.blockLimit.getValue() * 20.0) {
            maybeDebug(player, module, "IGNORE 10x10 around " + target.toShortString());
            ignored.put(target.immutable(), ticks + 6000L);
            client.gameMode.stopDestroyBlock();
            blacklistAndReset(client);
            return;
        }
        Vec3 aim = findAimPoint(client, player, eye, target);
        if (aim != null && eye.distanceTo(aim) <= REACH) {
            aimingTarget = true;
            lastMineTick = ticks;
            finalWait = 0;
            if (!target.equals(miningTarget)) {
                miningTarget = target.immutable();
                miningTicks = 0;
            }
            mine(client, player, module, aim);
            return;
        }
        aimingTarget = false;
        if (ticks - Math.max(targetSince, lastMineTick) > 1200) {
            maybeDebug(player, module, "timeout " + target);
            blacklistAndReset(client);
            return;
        }

        // The player may be pushed through a narrow opening or the world may
        // change while approaching. Rebuild the remaining route from the
        // actual position instead of continuing to steer at a stale waypoint.
        if (!path.isEmpty() && pathIndex < path.size()
                && ticks - lastPlanTick >= 12
                && !clearBetween(client, player, player.position(), navPoint(client, player, path.get(pathIndex)))) {
            List<BlockPos> refreshed = flyOver(client, player, target);
            if (refreshed.isEmpty()) refreshed = planPath(client, player, target);
            lastPlanTick = ticks;
            if (!refreshed.isEmpty()) {
                path = refreshed;
                pathIndex = Math.min(1, refreshed.size() - 1);
            }
        }
        // A narrow opening needs cardinal alignment. If inertia or a small
        // collision keeps the player from advancing, replan from its live
        // position instead of repeatedly steering at the same blocked cell.
        if (progressPosition == null || player.position().distanceTo(progressPosition) > 0.35) {
            progressPosition = player.position();
            noProgressTicks = 0;
        } else if (++noProgressTicks >= 50 && ticks - lastPlanTick >= 12) {
            List<BlockPos> refreshed = flyOver(client, player, target);
            if (refreshed.isEmpty()) refreshed = planPath(client, player, target);
            lastPlanTick = ticks;
            if (!refreshed.isEmpty()) {
                path = refreshed;
                pathIndex = Math.min(1, refreshed.size() - 1);
            }
            progressPosition = player.position();
            noProgressTicks = 0;
        }

        // Velocity based flight lands exactly on every waypoint, so a small
        // radius is enough and the player can no longer orbit a node.
        Vec3 waypointPoint = navPoint(client, player, path.get(pathIndex));
        while (pathIndex + 1 < path.size() && reachedWaypoint(player, waypointPoint)) {
            pathIndex++;
            waypointPoint = navPoint(client, player, path.get(pathIndex));
        }
        while (pathIndex + 1 < path.size()) {
            Vec3 farther = navPoint(client, player, path.get(pathIndex + 1));
            if (!clearBetween(client, player, player.position(), farther)) break;
            pathIndex++;
            waypointPoint = farther;
        }
        boolean finalNode = pathIndex >= path.size() - 1;
        if (finalNode && reachedWaypoint(player, waypointPoint)) {
            // Standing at the access point but nothing can be mined from
            // here: give up on this block instead of hanging forever.
            if (++finalWait >= 40) {
                maybeDebug(player, module, "cannot mine from access " + target);
                if (++failStreak >= MAX_FAILS) {
                    abandonDeposit(client);
                } else {
                    blacklistAndReset(client);
                }
                return;
            }
        } else {
            finalWait = 0;
        }
        Vec3 sandCenter = Vec3.atCenterOf(target);
        Vec3 lookAt = player.getEyePosition().distanceTo(sandCenter) < 9.0
                ? sandCenter : waypointPoint;
        steer(client, player, waypointPoint, finalNode, lookAt,
                module.rotationSpeed.getValue().floatValue());
        maybeDebug(player, module, "APPROACH target=" + target + " path="
                + pathIndex + "/" + path.size());
    }

    /** Only the chat and the client's own menus pause the module; Esc does not. */
    static boolean pausedBy(net.minecraft.client.gui.screens.Screen screen) {
        return screen instanceof net.minecraft.client.gui.screens.ChatScreen
                || screen instanceof amnyam.plaguev2.ui.ClickGuiScreen
                || screen instanceof amnyam.plaguev2.ui.ClickGui2Screen
                || screen instanceof amnyam.plaguev2.ui.ClickGui3Screen
                || screen instanceof amnyam.plaguev2.ui.ClickGui4Screen
                || screen instanceof AutoBuy.MenuScreen
                || screen instanceof AutoSellScreen;
    }

    private static boolean insideBorder(double x, double z) {
        return Math.abs(x) <= BORDER && Math.abs(z) <= BORDER;
    }

    private static void selectTarget(Minecraft client, LocalPlayer player,
                                     AutoSandV2Module module) {
        int radius = module.searchRadius.getValue().intValue();
        BlockPos origin = player.blockPosition();
        Vec3 eye = player.getEyePosition();
        int minChunkX = (origin.getX() - radius) >> 4;
        int maxChunkX = (origin.getX() + radius) >> 4;
        int minChunkZ = (origin.getZ() - radius) >> 4;
        int maxChunkZ = (origin.getZ() + radius) >> 4;
        int minSectionY = client.level.getMinSectionY();
        List<SectionRef> sections = new ArrayList<>();
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!client.level.hasChunkAt(cx << 4, cz << 4)) continue;
                LevelChunk chunk = client.level.getChunk(cx, cz);
                LevelChunkSection[] chunkSections = chunk.getSections();
                for (int index = 0; index < chunkSections.length; index++) {
                    LevelChunkSection section = chunkSections[index];
                    if (section.hasOnlyAir() || !section.maybeHas(
                            state -> state.is(BlockTags.SAND))) continue;
                    int bx = cx << 4, by = (minSectionY + index) << 4, bz = cz << 4;
                    double lowerBound = sectionDistance(eye, bx, by, bz);
                    if (lowerBound <= radius) {
                        sections.add(new SectionRef(section, bx, by, bz, lowerBound));
                    }
                }
            }
        }
        sections.sort(Comparator.comparingDouble(SectionRef::minDistance));

        // Only EXPOSED sand is a candidate (buried blocks have no access and
        // used to fill the whole list). Max-heap keeps the 32 nearest without
        // re-sorting; a time budget spreads big areas over several scans.
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        PriorityQueue<SandCandidate> nearest = new PriorityQueue<>(
                Comparator.comparingDouble(SandCandidate::distance).reversed());
        long deadline = System.nanoTime() + 3_000_000L;
        // A world far outside the border (test world) is not limited at all.
        boolean borderActive = insideBorder(player.getX(), player.getZ());
        int index = scanCursor < sections.size() ? scanCursor : 0;
        scanCursor = 0;
        for (; index < sections.size(); index++) {
            SectionRef ref = sections.get(index);
            if (nearest.size() >= 32 && ref.minDistance() > nearest.peek().distance()) break;
            if (System.nanoTime() > deadline) {
                if (nearest.isEmpty()) scanCursor = index;
                break;
            }
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int ly = 0; ly < 16; ly++) {
                        if (!ref.section().getBlockState(lx, ly, lz).is(BlockTags.SAND)) continue;
                        pos.set(ref.x() + lx, ref.y() + ly, ref.z() + lz);
                        double distance = eye.distanceTo(Vec3.atCenterOf(pos));
                        if (distance > radius || borderActive && !insideBorder(pos.getX(), pos.getZ())
                                || nearest.size() >= 32 && distance >= nearest.peek().distance()
                                || isBlacklisted(pos) || !hasOpenFace(client, pos)
                                || underIce(client, pos)) continue;
                        nearest.add(new SandCandidate(pos.immutable(), distance));
                        if (nearest.size() > 32) nearest.poll();
                    }
                }
            }
        }
        List<SandCandidate> candidates = new ArrayList<>(nearest);
        if (candidates.isEmpty() && scanCursor > 0) return;
        noSandFound = candidates.isEmpty();
        if (noSandFound) return;
        emptyScans++;
        candidates.sort(Comparator.comparingDouble(SandCandidate::distance));

        // A block that can be dug from the current spot needs no flight at all.
        for (SandCandidate entry : candidates) {
            Vec3 aim = findAimPoint(client, player, eye, entry.pos());
            if (aim == null || eye.distanceTo(aim) > REACH - 0.15) continue;
            target = entry.pos();
            aimingTarget = false;
            path = List.of(BlockPos.containing(player.getX(), player.getY(), player.getZ()));
            pathIndex = 0;
            lastPlanTick = ticks;
            lastBreaking = null;
            targetSince = ticks;
            finalWait = 0;
            return;
        }

        // Do not let one blocked nearest block hide every other valid target.
        // Try nearby candidates until a route can actually be produced.
        int tried = 0;
        for (SandCandidate entry : candidates) {
            // Keep each client tick bounded. If this block has no route,
            // blacklist only it and try the next block in the same patch on
            // the next scheduled scan instead of running several A* searches
            // synchronously and freezing the render thread.
            if (tried++ >= 4) break;
            BlockPos candidate = entry.pos();
            List<BlockPos> route = flyOver(client, player, candidate);
            if (route.isEmpty() && entry.distance() < 24.0) {
                route = planPath(client, player, candidate);
            }
            if (route.isEmpty()) {
                maybeDebug(player, module, "SCAN no route to " + candidate.toShortString());
                blacklist.put(candidate, ticks + BLACKLIST_TICKS);
                continue;
            }
            target = candidate;
            aimingTarget = false;
            path = route;
            pathIndex = Math.min(1, route.size() - 1);
            lastPlanTick = ticks;
            lastBreaking = null;
            targetSince = ticks;
            finalWait = 0;
            return;
        }
    }

    private static double sectionDistance(Vec3 point, int x, int y, int z) {
        double dx = Math.max(Math.max(x - point.x, 0.0), point.x - (x + 16));
        double dy = Math.max(Math.max(y - point.y, 0.0), point.y - (y + 16));
        double dz = Math.max(Math.max(z - point.z, 0.0), point.z - (z + 16));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static boolean hasOpenFace(Minecraft client, BlockPos sand) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = sand.relative(direction);
            if (client.level.getBlockState(neighbor)
                    .getCollisionShape(client.level, neighbor).isEmpty()) return true;
        }
        return false;
    }

    /** A* over collision-free player cells; water has a small traversal cost. */
    private static List<BlockPos> planPath(Minecraft client, LocalPlayer player,
                                           BlockPos sand) {
        Set<BlockPos> goals = new HashSet<>();
        // Nearest access cells first; a dozen is plenty (each check casts rays).
        List<BlockPos> cells = new ArrayList<>();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = -2; dy <= 3; dy++) {
                    cells.add(sand.offset(dx, dy, dz));
                }
            }
        }
        Vec3 from = player.position();
        cells.sort(Comparator.comparingDouble((BlockPos cell) -> nodePoint(cell).distanceToSqr(from)));
        for (BlockPos access : cells) {
            if (goals.size() >= 12) break;
            if (!client.level.hasChunkAt(access) || !clearAt(client, player, nodePoint(access))) continue;
            if (canSeeSandFrom(client, player, access, sand)) goals.add(access);
        }
        if (goals.isEmpty()) return List.of();

        BlockPos start = BlockPos.containing(player.getX(), player.getY(), player.getZ());
        if (goals.contains(start)) return List.of(start);
        Vec3 current = player.position();
        List<BlockPos> nearestFirst = new ArrayList<>(goals);
        nearestFirst.sort(Comparator.comparingDouble(
                (BlockPos goal) -> nodePoint(goal).distanceToSqr(current)));
        for (BlockPos goal : nearestFirst) {
            Vec3 point = nodePoint(goal);
            if (clearBetween(client, player, current, point)) {
                return List.of(start, goal);
            }
        }
        int minX = start.getX(), maxX = start.getX();
        int minY = start.getY(), maxY = start.getY();
        int minZ = start.getZ(), maxZ = start.getZ();
        for (BlockPos goal : goals) {
            minX = Math.min(minX, goal.getX()); maxX = Math.max(maxX, goal.getX());
            minY = Math.min(minY, goal.getY()); maxY = Math.max(maxY, goal.getY());
            minZ = Math.min(minZ, goal.getZ()); maxZ = Math.max(maxZ, goal.getZ());
        }
        minX -= 10; maxX += 10; minY -= 10; maxY += 10; minZ -= 10; maxZ += 10;

        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::score));
        Map<BlockPos, Double> costs = new HashMap<>();
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
        costs.put(start, 0.0);
        open.add(new Node(start, heuristic(start, goals)));
        BlockPos reached = null;
        int expanded = 0;
        // Cardinal edges avoid diagonal corner-cutting at one-block openings.
        int[][] steps = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
        while (!open.isEmpty() && expanded++ < MAX_EXPANSIONS) {
            BlockPos currentNode = open.poll().pos();
            if (goals.contains(currentNode)) { reached = currentNode; break; }
            double currentCost = costs.getOrDefault(currentNode, Double.POSITIVE_INFINITY);
            for (int[] step : steps) {
                BlockPos next = currentNode.offset(step[0], step[1], step[2]);
                if (next.getX() < minX || next.getX() > maxX
                        || next.getY() < minY || next.getY() > maxY
                        || next.getZ() < minZ || next.getZ() > maxZ
                        || !client.level.hasChunkAt(next)
                        || !clearAt(client, player, nodePoint(next))
                        || !clearBetween(client, player, nodePoint(currentNode), nodePoint(next))) continue;
                double move = step[1] == 0 ? (step[0] != 0 && step[2] != 0 ? 1.414 : 1.0) : 1.25;
                if (client.level.getFluidState(next).is(net.minecraft.world.level.material.Fluids.WATER)) {
                    move += 0.35;
                }
                double candidate = currentCost + move;
                if (candidate + 1.0e-6 < costs.getOrDefault(next, Double.POSITIVE_INFINITY)) {
                    costs.put(next, candidate);
                    cameFrom.put(next, currentNode);
                    open.add(new Node(next, candidate + heuristic(next, goals)));
                }
            }
        }
        if (reached == null) return List.of();
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos cursor = reached; cursor != null; cursor = cameFrom.get(cursor)) {
            result.add(cursor);
            if (cursor.equals(start)) break;
        }
        if (!result.get(result.size() - 1).equals(start)) return List.of();
        Collections.reverse(result);
        return result;
    }

    /**
     * Route for flying: rise, cross at a safe height, come down next to the
     * sand. A few collision checks, works over any distance (A* did not).
     */
    private static List<BlockPos> flyOver(Minecraft client, LocalPlayer player, BlockPos sand) {
        BlockPos start = BlockPos.containing(player.getX(), player.getY(), player.getZ());
        BlockPos access = null;
        int[][] offsets = {{0, 1, 0}, {0, 2, 0}, {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1},
                {2, 1, 0}, {-2, 1, 0}, {0, 1, 2}, {0, 1, -2}};
        for (int[] o : offsets) {
            BlockPos cell = sand.offset(o[0], o[1], o[2]);
            if (client.level.hasChunkAt(cell) && clearAt(client, player, nodePoint(cell))
                    && canSeeSandFrom(client, player, cell, sand)) {
                access = cell;
                break;
            }
        }
        if (access == null) return List.of();
        Vec3 from = player.position();
        if (clearBetween(client, player, from, nodePoint(access))) return List.of(start, access);
        int base = Math.max(start.getY(), access.getY());
        for (int lift : new int[] {2, 6, 12, 24, 40}) {
            BlockPos up = new BlockPos(start.getX(), base + lift, start.getZ());
            BlockPos over = new BlockPos(access.getX(), base + lift, access.getZ());
            if (clearBetween(client, player, from, nodePoint(up))
                    && clearBetween(client, player, nodePoint(up), nodePoint(over))
                    && clearBetween(client, player, nodePoint(over), nodePoint(access))) {
                return List.of(start, up, over, access);
            }
        }
        return List.of();
    }

    /** Points of the current route for the on-screen path (empty when idle). */
    static List<Vec3> routePoints() {
        Minecraft client = Minecraft.getInstance();
        if (!wasActive || client.player == null || target == null) return List.of();
        List<Vec3> points = new ArrayList<>();
        points.add(client.player.position().add(0.0, 0.2, 0.0));
        for (int i = Math.max(0, pathIndex); i < path.size(); i++) {
            points.add(nodePoint(path.get(i)).add(0.0, 0.2, 0.0));
        }
        points.add(Vec3.atCenterOf(target).add(0.0, 0.55, 0.0));
        return points;
    }

    private static double heuristic(BlockPos from, Set<BlockPos> goals) {
        double best = Double.MAX_VALUE;
        for (BlockPos goal : goals) {
            double dx = Math.abs(from.getX() - goal.getX());
            double dy = Math.abs(from.getY() - goal.getY());
            double dz = Math.abs(from.getZ() - goal.getZ());
            double diagonal = Math.min(dx, dz);
            double estimate = diagonal * 1.414 + (Math.max(dx, dz) - diagonal) + dy * 1.25;
            best = Math.min(best, estimate);
        }
        return best;
    }

    private static boolean reachedWaypoint(LocalPlayer player, Vec3 point) {
        double dx = point.x - player.getX();
        double dz = point.z - player.getZ();
        double dy = point.y - player.getY();
        return dx * dx + dz * dz < 0.5 * 0.5 && Math.abs(dy) < 0.9;
    }

    /**
     * Path nodes are feet positions at the very bottom of a block cell, so
     * following them literally scrapes the floor (the client then drops
     * flight on ground contact). Lift the steering point as high as free
     * space allows so the player hovers instead of dragging.
     */
    private static Vec3 navPoint(Minecraft client, LocalPlayer player, BlockPos pos) {
        Vec3 base = nodePoint(pos);
        for (double lift : new double[] {0.75, 0.5, 0.25}) {
            Vec3 raised = base.add(0.0, lift, 0.0);
            if (clearAt(client, player, raised)) return raised;
        }
        return base;
    }

    private static Vec3 nodePoint(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    private static boolean canSeeSandFrom(Minecraft client, LocalPlayer player,
                                          BlockPos access, BlockPos sand) {
        Vec3 center = Vec3.atCenterOf(sand);
        Vec3 rough = nodePoint(access).add(0.0, player.getEyeHeight(), 0.0);
        // Access points must be inside mining reach, otherwise the module
        // arrives at a goal from which it can never break the block.
        if (rough.distanceTo(center) > REACH + 0.5) return false;
        Vec3 eye = navPoint(client, player, access).add(0.0, player.getEyeHeight(), 0.0);
        if (eye.distanceTo(center) > REACH - 0.35) return false;
        return findAimPoint(client, player, eye, sand) != null;
    }

    /** Returns a visible point on the sand block, or null if none is visible. */
    private static Vec3 findAimPoint(Minecraft client, LocalPlayer player,
                                     Vec3 eye, BlockPos sand) {
        Vec3 center = Vec3.atCenterOf(sand);
        if (eye.distanceTo(center) > REACH + 1.0) return null;
        double[] offsets = {0.0, -0.4, 0.4};
        for (double ox : offsets) {
            for (double oy : offsets) {
                for (double oz : offsets) {
                    Vec3 point = center.add(ox, oy, oz);
                    BlockHitResult hit = client.level.clip(new ClipContext(eye, point,
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                    if (hit.getType() == HitResult.Type.BLOCK
                            && hit.getBlockPos().equals(sand)) return point;
                }
            }
        }
        return null;
    }

    private static void blacklistAndReset(Minecraft client) {
        if (target != null) blacklist.put(target.immutable(), ticks + BLACKLIST_TICKS);
        target = null; aimingTarget = false; path = List.of(); pathIndex = 0;
        lastBreaking = null; finalWait = 0; scanCooldown = 0;
        miningTarget = null; miningTicks = 0;
        clearInput(client);
        if (client.gameMode != null) client.gameMode.stopDestroyBlock();
    }

    private static boolean clearAt(Minecraft client, LocalPlayer player, Vec3 point) {
        double dx = point.x - player.getX();
        double dy = point.y - player.getY();
        double dz = point.z - player.getZ();
        return client.level.noCollision(player, player.getBoundingBox().move(dx, dy, dz));
    }

    private static boolean clearBetween(Minecraft client, LocalPlayer player,
                                        Vec3 from, Vec3 to) {
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int samples = Math.max(1, (int) Math.ceil(length / 0.35));
        AABB body = player.getBoundingBox();
        for (int i = 1; i <= samples; i++) {
            double t = (double) i / samples;
            Vec3 point = from.add(dx * t, dy * t, dz * t);
            if (!client.level.noCollision(player,
                    body.move(point.x - player.getX(), point.y - player.getY(),
                            point.z - player.getZ()))) return false;
        }
        return true;
    }

    /**
     * Flight is driven by velocity, not by held keys. Held keys plus inertia
     * (and DragonFly's boosted flight speed) made the player overshoot every
     * waypoint and orbit it. Here the step never exceeds the remaining
     * distance, so the player lands on each node and then turns.
     */
    private static void steer(Minecraft client, LocalPlayer player, Vec3 point,
                              boolean finalNode, Vec3 lookAt, float rotationSpeed) {
        clearInput(client);
        // Start turning to the sand while still approaching, so the head is
        // already aligned when the block is reached.
        face(player, lookAt, rotationSpeed);
        if (!player.getAbilities().flying) return;

        Vec3 position = player.position();
        double dx = point.x - position.x;
        double dy = point.y - position.y;
        double dz = point.z - position.z;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance < 1.0e-3) {
            player.setDeltaMovement(Vec3.ZERO);
            return;
        }
        // Cruise speed follows the (DragonFly boosted) flying speed.
        double cruise = cruiseSpeed(player);
        double speed = finalNode
                ? Math.min(cruise, Math.max(0.06, distance * 0.35)) : cruise;
        speed = Math.min(speed, distance);
        double vy = dy / distance * speed;
        // Ground contact makes the client drop flight, so never scrape it.
        if (player.onGround()) vy = Math.max(vy, 0.25);
        // Slightly uneven tempo and inertia instead of instant velocity changes.
        speed *= 0.9 + 0.1 * Math.sin(ticks * 0.09);
        double blend = distance < Math.max(1.2, cruise * 2.5) ? 0.9 : 0.35;
        // Gentle sideways bend of the flight line, fading out near the node.
        double bend = curveAmount * Math.sin(ticks * 0.09 + curvePhase)
                * Math.min(1.0, Math.max(0.0, (distance - 2.0) / 4.0));
        if (player.horizontalCollision) bend = 0.0;
        double turnedX = dx * Math.cos(bend) - dz * Math.sin(bend);
        double turnedZ = dx * Math.sin(bend) + dz * Math.cos(bend);
        dx = turnedX;
        dz = turnedZ;
        player.setDeltaMovement(player.getDeltaMovement().lerp(new Vec3(
                dx / distance * speed, vy, dz / distance * speed), blend));
    }

    private static void mine(Minecraft client, LocalPlayer player,
                             AutoSandV2Module module, Vec3 aim) {
        clearInput(client);
        player.setDeltaMovement(Vec3.ZERO);
        if (target == null || !client.level.getBlockState(target).is(BlockTags.SAND)) return;
        int shovel = -1;
        float bestSpeed = 0.0f;
        BlockState state = client.level.getBlockState(target);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.is(ItemTags.SHOVELS)) continue;
            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpeed) { bestSpeed = speed; shovel = slot; }
        }
        if (shovel >= 0) player.getInventory().setSelectedSlot(shovel);
        face(player, aim, module.rotationSpeed.getValue().floatValue());
        Vec3 eye = player.getEyePosition();
        // Digging starts only once the head points at the block; sending the
        // first hit mid-turn is why the first block often did not break.
        if (angleError(player, aim) > 3.5f) return;
        BlockHitResult aimed = client.level.clip(new ClipContext(eye, aim,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (aimed.getType() != HitResult.Type.BLOCK
                || !aimed.getBlockPos().equals(target)) return;
        Direction direction = aimed.getDirection();
        if (!target.equals(lastBreaking)) {
            lastBreaking = target.immutable();
            client.gameMode.startDestroyBlock(target, direction);
        }
        client.gameMode.continueDestroyBlock(target, direction);
        player.swing(InteractionHand.MAIN_HAND);
        maybeDebug(player, module, "MINE " + target);
    }

    private static void face(LocalPlayer player, Vec3 point, float rotationSpeed) {
        Vec3 eye = player.getEyePosition();
        double dx = point.x - eye.x, dy = point.y - eye.y, dz = point.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float wantedYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float wantedPitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        RotationSmoother.request(player, wantedYaw, wantedPitch, rotationSpeed);
    }

    private static float angleError(LocalPlayer player, Vec3 point) {
        Vec3 eye = player.getEyePosition();
        double dx = point.x - eye.x, dy = point.y - eye.y, dz = point.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float wantedYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float wantedPitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        return Math.max(Math.abs(Mth.wrapDegrees(wantedYaw - player.getYRot())),
                Math.abs(wantedPitch - player.getXRot()));
    }

    /** Blacklists the whole deposit around the current target and moves on. */
    private static void abandonDeposit(Minecraft client) {
        if (target != null) {
            areas.add(new Area(target.immutable(), ticks + AREA_TICKS));
        }
        failStreak = 0;
        blacklistAndReset(client);
    }

    private static boolean inBlockedArea(BlockPos pos) {
        if (areas.isEmpty()) return false;
        for (Iterator<Area> it = areas.iterator(); it.hasNext(); ) {
            Area area = it.next();
            if (ticks > area.until()) { it.remove(); continue; }
            double dx = pos.getX() - area.center().getX();
            double dz = pos.getZ() - area.center().getZ();
            if (dx * dx + dz * dz <= AREA_RADIUS * AREA_RADIUS
                    && Math.abs(pos.getY() - area.center().getY()) <= 16) return true;
        }
        return false;
    }

    private static Vec3 exploreAnchor = Vec3.ZERO;
    private static long exploreCheck;
    private static int escapeTicks;
    private static Vec3 escapeDir = Vec3.ZERO;

    private static double cruiseSpeed(LocalPlayer player) {
        Module fly = ModuleManager.getInstance().getModule("DragonFly");
        if (fly instanceof amnyam.plaguev2.module.impl.DragonFlyModule dragon && fly.isEnabled()) {
            return Mth.clamp(dragon.speed.getValue() / 20.0, 0.35, 4.0);
        }
        return Mth.clamp(player.getAbilities().getFlyingSpeed() * 11.0, 0.35, 1.2);
    }

    /** A direction with free room for the whole body (ceiling included). */
    private static Vec3 freeDirection(Minecraft client, LocalPlayer player, double dirX, double dirZ) {
        Vec3[] options = {new Vec3(0, -1, 0), new Vec3(-dirX, 0, -dirZ), new Vec3(dirZ, 0, -dirX),
                new Vec3(-dirZ, 0, dirX), new Vec3(-dirX, -0.7, -dirZ).normalize(), new Vec3(0, 1, 0)};
        for (Vec3 option : options) {
            if (clearBetween(client, player, player.position(), player.position().add(option.scale(1.2)))) {
                return option;
            }
        }
        return new Vec3(-dirX, 0, -dirZ);
    }

    /**
     * No sand in the loaded chunks: fly a growing square spiral over the
     * terrain. Every tick a direction is picked in which the body really
     * fits, so ceilings and corners are steered around instead of pushed into.
     */
    private static void explore(Minecraft client, LocalPlayer player, AutoSandV2Module module) {
        clearInput(client);
        if (Double.isNaN(exploreYaw)) {
            exploreYaw = player.getYRot();
            exploreLeft = 160.0;
            exploreLegs = 0;
            exploreAnchor = player.position();
            exploreCheck = ticks;
            escapeTicks = 0;
        }
        if (insideBorder(player.getX(), player.getZ())) {
            double r = Math.toRadians(exploreYaw);
            if (!insideBorder(player.getX() - Math.sin(r) * 32.0, player.getZ() + Math.cos(r) * 32.0)) {
                exploreYaw = Math.toDegrees(Math.atan2(player.getX(), -player.getZ()));
            }
        }
        double yawRad = Math.toRadians(exploreYaw);
        double dirX = -Math.sin(yawRad);
        double dirZ = Math.cos(yawRad);

        if (ticks - exploreCheck >= 20) {
            if (player.position().distanceToSqr(exploreAnchor) < 4.0) {
                escapeDir = freeDirection(client, player, dirX, dirZ);
                escapeTicks = 16;
                exploreYaw = Mth.wrapDegrees(exploreYaw + 90.0 + Math.random() * 90.0);
            }
            exploreAnchor = player.position();
            exploreCheck = ticks;
        }
        if (escapeTicks > 0) {
            escapeTicks--;
            player.setDeltaMovement(escapeDir.scale(0.45));
            return;
        }

        double speed = Math.min(cruiseSpeed(player), 2.0);
        double desiredY = player.getY();
        int aheadX = Mth.floor(player.getX() + dirX * 12.0);
        int aheadZ = Mth.floor(player.getZ() + dirZ * 12.0);
        if (client.level.hasChunkAt(new BlockPos(aheadX, player.getBlockY(), aheadZ))) {
            desiredY = client.level.getHeight(Heightmap.Types.MOTION_BLOCKING, aheadX, aheadZ) + 6.0;
        }
        double climb = Mth.clamp((desiredY - player.getY()) * 0.2, -0.5, 0.5);
        double look = Math.max(2.5, speed * 4.0);
        Vec3 from = player.position();
        Vec3 velocity = null;
        search:
        for (double offset : new double[] {0, 35, -35, 70, -70, 110, -110, 180}) {
            double a = Math.toRadians(exploreYaw + offset);
            for (double vertical : new double[] {climb, 0.0, -0.45, 0.45}) {
                Vec3 move = new Vec3(-Math.sin(a) * speed, vertical, Math.cos(a) * speed);
                if (clearBetween(client, player, from, from.add(move.normalize().scale(look)))) {
                    velocity = move;
                    break search;
                }
            }
        }
        if (velocity == null) {
            escapeDir = freeDirection(client, player, dirX, dirZ);
            escapeTicks = 16;
            return;
        }
        player.setDeltaMovement(velocity);
        face(player, player.getEyePosition().add(velocity.x * 20.0, -1.5, velocity.z * 20.0),
                module.rotationSpeed.getValue().floatValue());

        exploreLeft -= speed;
        if (exploreLeft <= 0.0) {
            exploreYaw = Mth.wrapDegrees(exploreYaw + 90.0);
            exploreLegs++;
            exploreLeft = 160.0 * (1 + exploreLegs / 2);
        }
        maybeDebug(player, module, "SEARCH exploring, no sand in loaded chunks");
    }

    private static boolean underIce(Minecraft client, BlockPos pos) {
        for (int dy = 1; dy <= 8; dy++) {
            BlockState above = client.level.getBlockState(pos.above(dy));
            if (above.is(BlockTags.ICE)) return true;
            if (!above.isAir() && above.getFluidState().isEmpty()) return false;
        }
        return false;
    }

    /**
     * Under the ice of a river (or running out of air under any roof): break
     * the block above the head and swim up, instead of pushing into walls.
     */
    private static boolean escapeTrap(Minecraft client, LocalPlayer player,
                                      AutoSandV2Module module) {
        BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        BlockPos roof = null;
        for (int dy = 0; dy <= 6 && roof == null; dy++) {
            BlockPos cell = head.above(dy);
            BlockState state = client.level.getBlockState(cell);
            if (!state.getCollisionShape(client.level, cell).isEmpty()) roof = cell;
        }
        boolean trapped = roof != null && player.isInWater()
                && (client.level.getBlockState(roof).is(BlockTags.ICE)
                || player.getAirSupply() < 150);
        if (!trapped) {
            trappedTicks = 0;
            return false;
        }
        clearInput(client);
        maybeDebug(player, module, "ESCAPE breaking " + roof.toShortString());
        if (++trappedTicks == 1) {
            ignored.put(roof.immutable(), ticks + 6000L);
            blacklistAndReset(client);
        }
        face(player, Vec3.atCenterOf(roof), 90.0f);
        if (player.getEyePosition().distanceTo(Vec3.atCenterOf(roof)) <= REACH) {
            client.gameMode.continueDestroyBlock(roof, Direction.DOWN);
            player.swing(InteractionHand.MAIN_HAND);
        }
        // Centre under the hole and push up; after a while also try sideways.
        double side = trappedTicks > 200 ? Math.sin(trappedTicks * 0.05) * 0.2 : 0.0;
        player.setDeltaMovement((roof.getX() + 0.5 - player.getX()) * 0.2 + side, 0.3,
                (roof.getZ() + 0.5 - player.getZ()) * 0.2);
        return true;
    }

    private static boolean isBlacklisted(BlockPos pos) {
        for (Iterator<Map.Entry<BlockPos, Long>> it = ignored.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Long> entry = it.next();
            if (ticks > entry.getValue()) { it.remove(); continue; }
            if (Math.abs(pos.getX() - entry.getKey().getX()) <= 5
                    && Math.abs(pos.getZ() - entry.getKey().getZ()) <= 5) return true;
        }
        if (inBlockedArea(pos)) return true;
        Long until = blacklist.get(pos);
        if (until == null) return false;
        if (ticks > until) { blacklist.remove(pos); return false; }
        return true;
    }

    private static void maybeDebug(LocalPlayer player, AutoSandV2Module module, String text) {
        if (!module.debug.isEnabled()) return;
        String state = text.split(" ")[0];
        if (state.equals(debugState) && ticks - debugTick < 70) return;
        debugState = state;
        debugTick = ticks;
        player.displayClientMessage(Component.literal("[plague] AutoSandV2: " + text), false);
    }

    private static void clearInput(Minecraft client) {
        if (client == null) return;
        client.options.keyUp.setDown(false);
        client.options.keyDown.setDown(false);
        client.options.keyLeft.setDown(false);
        client.options.keyRight.setDown(false);
        client.options.keySprint.setDown(false);
        client.options.keyJump.setDown(false);
        client.options.keyShift.setDown(false);
    }

    private static void reset(Minecraft client) {
        clearInput(client);
        if (client != null && client.gameMode != null) client.gameMode.stopDestroyBlock();
        target = null; aimingTarget = false; path = List.of(); pathIndex = 0; lastBreaking = null;
        progressPosition = null; noProgressTicks = 0; lastPlanTick = Long.MIN_VALUE;
        blacklist.clear(); scanCooldown = 0;
        finalWait = 0; targetSince = 0; lastMineTick = 0;
        areas.clear(); miningTarget = null; miningTicks = 0; failStreak = 0;
        emptyScans = 0; noSandFound = false;
        ignored.clear(); nearTarget = null; humanTarget = null; curveAmount = 0.0;
        forcedExplore = 0; progressTick = 0; progressAnchor = Vec3.ZERO; debugState = "";
        RotationSmoother.stop();
        exploreYaw = Double.NaN;
    }
}