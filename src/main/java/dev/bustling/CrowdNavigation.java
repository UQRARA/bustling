package dev.bustling;
import net.minecraftforge.event.TickEvent;

import com.google.gson.Gson;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Local collision-shape navigation. No real entities are created or ticked. */
public final class CrowdNavigation {
    private static final Map<String, Group> GROUPS = new HashMap<>();
    private static ClientLevel world;
    private static final List<LayoutBounds> LAYOUT_BOUNDS = new ArrayList<>();
    private static final List<LayoutBounds> ACTIVE_LAYOUTS = new ArrayList<>(), PASSIVE_LAYOUTS = new ArrayList<>();
    private static final Map<CrowdData.Emitter, SablePlots.Frame> PLOT_FRAMES = new IdentityHashMap<>();
    private static long boundsRevision = Long.MIN_VALUE;
    private record LayoutBounds(CrowdData.Emitter row, double minX, double minY, double minZ,
                                double maxX, double maxY, double maxZ, double margin, boolean unboundedY) {
        boolean contains(Vec3 player) {
            double x = player.x, y = player.y, z = player.z;
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin
                    && (unboundedY || (y >= minY - 3 && y <= maxY + 3)) && PathBranches.inside(row, x, z, 0);
        }

        boolean reachesActiveArea(Vec3 player) {
            double x = Math.max(0, Math.max(minX - player.x, player.x - maxX) - margin);
            double z = Math.max(0, Math.max(minZ - player.z, player.z - maxZ) - margin);
            double radius = WorldSystem.activeRadius;
            return x * x + z * z <= radius * radius;
        }
    }
    private static long simulationTick;
    private static final int ACTIVITY_VIEW_HOLD_TICKS = 10;
    private static boolean cameraActivity;
    private static int queryBudget, initBudget, queriesLeft, initLeft, passiveInitLeft, sharingGroups=1;
    private static Group geometryGroup;
    private static CrowdData.Emitter domain;
    private static boolean avoidPoints, freeRouteActive;
    private static SablePlots.Frame plotFrame;
    private static final Map<Integer, Vec3> PLOT_PLAYERS = new HashMap<>();
    private static final int MAX_QUERIES_PER_TICK=384;
    private static final int TARGETS_PER_TICK = 2048;
    private static int targetsLeft, routeSearchesLeft;
    private static final double[] SWEEP = new double[192], FORMATION_SWEEP = new double[192];
    private static final List<CrowdSampler.Ghost> TICK_TARGETS = new ArrayList<>();
    private static double frameTime;
    private static final CrowdSpacing SPACING = new CrowdSpacing();
    private static final List<CrowdSpacing.Body> NEIGHBORS = new ArrayList<>(), SHOVE_CANDIDATES = new ArrayList<>();
    private static final Map<CrowdSpacing.Body, Agent> WALKERS = new IdentityHashMap<>();
    private static final Set<BlockPos> OCCUPIED_BEDS = new HashSet<>();
    private static final CrowdSpacing.Traffic TRAFFIC = new CrowdSpacing.Traffic();
    private static final double[] PRESSURE = new double[2];
    private static final double[] YIELD = new double[2];
    private static final double[] TACTICAL_GOAL = new double[5];
    private static final double[] TACTICAL_SEP = new double[2];
    private static final int MAX_SPLIT_TARGETS = 16;
    private static final int[] SPLIT_IDS = new int[MAX_SPLIT_TARGETS];
    private static final double[] SPLIT_X = new double[MAX_SPLIT_TARGETS];
    private static final double[] SPLIT_Z = new double[MAX_SPLIT_TARGETS];
    private static final double[] SPLIT_PRIO = new double[MAX_SPLIT_TARGETS];
    private static final int[] SPLIT_LOAD = new int[MAX_SPLIT_TARGETS];
    private static final int[] SPLIT_SHIELD = new int[MAX_SPLIT_TARGETS];
    private static final List<Integer> SPLIT_HOSTILE_IDS = new ArrayList<>(16);
    private static final Map<Integer, TargetRoster> TARGET_ROSTERS = new HashMap<>();
    private static long rosterBuiltTick = Long.MIN_VALUE;
    private static volatile int activeCommandTargetId = -1;
    private static volatile long activeCommandUntil = Long.MIN_VALUE;
    private static final double[] RALLY_SLOT = new double[2];
    private static final double[] OUTER_ACTION = new double[5];
    private static final double[] CAV_STATE = new double[6];
    private static final double[] CAV_LANE = new double[4];
    private static final int MAX_COMBAT_HOTSPOTS = 16;
    private static final double[] HOTSPOT_X = new double[MAX_COMBAT_HOTSPOTS];
    private static final double[] HOTSPOT_Y = new double[MAX_COMBAT_HOTSPOTS];
    private static final double[] HOTSPOT_Z = new double[MAX_COMBAT_HOTSPOTS];
    private static final double[] EVAC_DIR = new double[2];
    private static int hotspotCount;
    private static long hotspotTick = Long.MIN_VALUE;

    /** Lazily builds up to 16 active combat hotspot centroids once per tick so non-formation civilians evacuate battlefields. */
    private static void ensureCombatHotspots(long tick) {
        if (hotspotTick == tick) return;
        hotspotTick = tick;
        hotspotCount = 0;
        if (!WorldSystem.ragdollCombat && !hasActiveCommand()) return;
        for (Group g : GROUPS.values()) {
            CrowdData.Emitter src = g.source;
            if (src == null || !src.enabled) continue;
            for (var entry : g.agents.entrySet()) {
                int idx = entry.getKey();
                Agent a = entry.getValue();
                if (a == null || a.hidden || !a.active || !a.retaliateAggro
                        || a.aggroPlayer < 0 || !isAggroed(a, tick) || isRagdolled(src, idx)) continue;
                boolean merged = false;
                for (int i = 0; i < hotspotCount; i++) {
                    double dx = a.x - HOTSPOT_X[i], dz = a.z - HOTSPOT_Z[i];
                    if (Math.abs(a.y - HOTSPOT_Y[i]) <= 6.0 && dx * dx + dz * dz <= 64.0) {
                        HOTSPOT_X[i] = HOTSPOT_X[i] * 0.75 + a.x * 0.25;
                        HOTSPOT_Y[i] = HOTSPOT_Y[i] * 0.75 + a.y * 0.25;
                        HOTSPOT_Z[i] = HOTSPOT_Z[i] * 0.75 + a.z * 0.25;
                        merged = true;
                        break;
                    }
                }
                if (!merged && hotspotCount < MAX_COMBAT_HOTSPOTS) {
                    HOTSPOT_X[hotspotCount] = a.x;
                    HOTSPOT_Y[hotspotCount] = a.y;
                    HOTSPOT_Z[hotspotCount] = a.z;
                    hotspotCount++;
                }
            }
        }
    }

    private static final class TargetRoster {
        final List<Long> meleeIds = new ArrayList<>();
        final List<Long> shieldMeleeIds = new ArrayList<>();
        final List<Long> rangedIds = new ArrayList<>();
        int footMeleeCount;
        double meleeSumX, meleeSumZ;
        double rangedSumX, rangedSumZ;
        double smoothFacing = Double.NaN;
        long facingTick = Long.MIN_VALUE;

        void resetCounts() {
            meleeIds.clear();
            shieldMeleeIds.clear();
            rangedIds.clear();
            footMeleeCount = 0;
            meleeSumX = meleeSumZ = 0.0;
            rangedSumX = rangedSumZ = 0.0;
        }

        static int rankOf(List<Long> ids, long bodyId) {
            for (int i = 0, n = ids.size(); i < n; i++) {
                if (ids.get(i) == bodyId) return i;
            }
            return 0;
        }
    }
    private static final double[] DIRECT_TURN = {0};
    private static final double[] CLEAR_LEADER_TURNS = {1.08, 1.56, .52, 0, -1.08, -1.56};
    private static final double[] SHOVE_TURNS = {1.08, 1.55, .52, 0, -.52, -1.08, -1.55};
    private static final double[] FIXED_YIELD_TURNS = {Math.PI / 2, -Math.PI / 2, 1.05, -1.05, 2.1, -2.1};
    private static final double[] PASS_TURNS = {0, .90, -.90, Math.PI / 2, -Math.PI / 2};
    private static final double[] TRAFFIC_STEPS = {.78, .34};
    private static final double MEETING_CLEARANCE = .50;
    private static final double[] AVOID_TURNS = {0, .45, -.45, .9, -.9, Math.PI / 2, -Math.PI / 2};
    private static final double[] AVOID_TURNS_LEFT = {0, -.45, .45, -.9, .9, -Math.PI / 2, Math.PI / 2};
    private static final double[] POINT_AVOID_TURNS = {.45, -.45, .9, -.9, Math.PI / 2, -Math.PI / 2};
    private static final double[] POINT_AVOID_TURNS_LEFT = {-.45, .45, -.9, .9, -Math.PI / 2, Math.PI / 2};
    private static final double[] BOUNDARY_TURNS = {0, .38, .9, Math.PI / 2};
    private static final double[] FORMATION_TURNS = {Math.PI, Math.PI - .45, -Math.PI + .45, Math.PI / 2, -Math.PI / 2};
    private static final double[] APPROACH_SIDESTEPS = {.24, 0, -.32};
    private record TileKey(int x,int z,long y,long r,long h){}
    private static final Map<TileKey,Boolean> FLAT_FRAC=new HashMap<>();
    private static final Long2BooleanOpenHashMap FLAT_INT = new Long2BooleanOpenHashMap(1024);
    private static final long[] FLAT_RH_KEYS = new long[64];
    private static int flatRhCount;
    private static final Long2BooleanOpenHashMap OPEN_COLUMNS = new Long2BooleanOpenHashMap(2048);
    private static int colOriginX, colOriginZ;
    private static boolean colOriginSet;
    private static final Map<Integer, Dwell> PLAYER_DWELL = new HashMap<>();
    private static int dwellMode;
    private record Dwell(LayoutBounds layout, long revision, long since) {}
    private record Sight(int player, long tick, Vec3 from, Vec3 to, boolean clear) {}
    private record ObjectWeight(String id, String data, double weight) {}
    private static final class Group {
        final Map<Integer, Agent> agents = new HashMap<>();
        final Map<Integer, Long> failedUntil = new HashMap<>();
        final List<CrowdSampler.Ghost> targets = new ArrayList<>();
        final List<CrowdSampler.Ghost> retiring = new ArrayList<>();
        final BitSet delayedArrivals = new BitSet();
        long allocationRevision = Long.MIN_VALUE;
        long activityViewUntil = Long.MIN_VALUE;
        int sampledCount = -1, seededCount;
        long plannedTick = Long.MIN_VALUE, geometryRevision = Long.MIN_VALUE;
        CrowdData.Emitter geometrySource;
        List<String> groundFilter;
        Set<String> groundIds = Set.of();
        int groundMode;
        double minimumY, maximumY;
        double pathLength;
        boolean pathLoop;
        final List<CrowdSampler.Ghost> planned = new ArrayList<>();
        final BitSet remote = new BitSet();
        List<double[]> areaOrigins = List.of();
        CrowdData.Emitter source; long shapeSignature=Long.MIN_VALUE;
        long seen, queryTick=Long.MIN_VALUE;int queryCount,initializations,activeCount;
        CrowdSampler.Ghost[] output=new CrowdSampler.Ghost[0];
        byte[] priority = new byte[0];
        List<CrowdTeams.Team> teamSettings = List.of();
        List<ObjectWeight> objectWeights = List.of();
        boolean objectTeamsActive;
        int rosterFormationCount;
        final List<Formation> formations = new ArrayList<>();
        Formation[] teamIndex = new Formation[0];
        byte[] teamSlot = new byte[0];
        // #4 Silent Jurisdiction Universal Bridge home-area retention & combat-clearance tracking
        int inHomePeaceful, outsidePeaceful, bridgeBonus;
        long combatClearedUntil = Long.MIN_VALUE;
        long bridgeCheckTick = Long.MIN_VALUE;
        final Map<Integer, Long> serverRetiringUntil = new HashMap<>();
    }
    private static final class Agent {
        final CrowdExcursion away = new CrowdExcursion();
        SyncedActor externalSample;
        double lastPositionTime = Double.NaN;
        final SnapshotMotion externalMotion = new SnapshotMotion();
        double x,y,z,fx,fy,fz,yaw;
        long tick=Long.MIN_VALUE, seen, indexedTick = Long.MIN_VALUE;
        long activityViewUntil = Long.MIN_VALUE;
        CrowdSpacing.Body body;
        Group owner;
        long shovedAt = Long.MIN_VALUE;
        double cadence = 1;
        boolean finalSet;
        long nextLook;
        final double[] output=new double[3];
        double[] track, lengths;
        int trackCount,scratchCount;
        double renderX,renderY,renderZ,renderYaw,gait,move,clock=Double.NaN,transitionStart,transitionDuration,fromYaw,toYaw;
        boolean displayed,stepMotion,active,standing,falling,hidden,floating,remote,freeRoute;
        double gazeYaw = Double.NaN;
        CrowdData.Emitter formationFocus;
        boolean facingPlayer, escapeRunning;
        int retreatPlayer = -1;
        int interactionTarget = -1, interactionMode, approachSide, noticingPlayer = -1;
        double approachSlide;
        Sight sight;
        BlockPos sampledSeat;
        CrowdSeat.Spot seat;
        CrowdDetour.Point seatOrigin;
        double seatLift;
        long sittingAt, sittingUntil, seatRetry;
        BlockPos sampledBed;
        CrowdBed.BedSpot bed;
        CrowdDetour.Point bedOrigin;
        long sleepingAt, sleepingUntil, bedRetry;
        CrowdPace.Style interactionStyle;
        double runEffort, runBlend, footstepPhase;
        final MotionPose motionPose = new MotionPose();
        double playerX, playerZ, pursuit, escapeReaction, escapeEffort;
        double fallSpeed,lookFrom,lookTo,lookStart,lookDuration;CrowdSampler.Ghost frozen;
        CrowdFlow.State flow;int turnSide=1;long sideUntil;
        SableObstacles.Bypass bypass;
        int crowdWait;
        final CrowdRelief relief = new CrowdRelief();
        long pathTurnReady;
        double pathTurning = Double.NaN;
        int bridgeOutsideTicks;
        final PointInfluence.Visit pointVisit = new PointInfluence.Visit();
        String escapingPoint;
        CrowdData.Emitter pointRoute;
        double pointDestinationX, pointDestinationZ;
        int pointMisses, pointWait;
        double pointBestDistance;
        long pointProgressTick;
        long pointBypassRetry;
        long pointRecoveryUntil;
        double goalX = Double.NaN, goalZ, goalDistance;
        long goalProgressTick;
        final Detour detour = new Detour();
        double across, ahead, trailAcross, trailBehind;
        boolean formationEvading, returningToPath;
        long shoulderUntil;
        double shoulderLimit;
        int crowdPassSide;
        long crowdPassUntil;
        int invertedSide;
        long invertedSideUntil;
        int waypointIndex, waypointDir = 1;
        int aggroPlayer = -1;
        long outsideSince = -1;
        long aggroUntil = Long.MIN_VALUE;
        double escapeHeading = Double.NaN;
        long escapeHeadingUntil = Long.MIN_VALUE;
        double panicBias;
        long panicBiasUntil = Long.MIN_VALUE;
        long attackCooldown = Long.MIN_VALUE;
        long swingUntil = Long.MIN_VALUE;
        long aimUntil = Long.MIN_VALUE;
        long hurtUntil = Long.MIN_VALUE;
        boolean retaliateAggro;
        int magAmmo = -1;
        int magCapacity;
        int reloadDuration = 50;
        double nextShot;
        long reloadUntil = Long.MIN_VALUE;
        long fireReadyTick = Long.MIN_VALUE;
        boolean hadLos;
        double lastEscapeX = Double.NaN, lastEscapeZ = Double.NaN;
        long escapeStallTick = Long.MIN_VALUE;
        int tacticalStall;
        byte tacticalState;
        long tacticalCommitUntil = Long.MIN_VALUE;
        long nextTacticalThink = Long.MIN_VALUE;
        double lockedGoalX = Double.NaN, lockedGoalZ = Double.NaN;
        double lastTargetX = Double.NaN, lastTargetZ = Double.NaN;
        long shieldGuardUntil = Long.MIN_VALUE;
        long shieldDisabledUntil = Long.MIN_VALUE;
        long counterAttackUntil = Long.MIN_VALUE;
        int counterTargetId = -1;
        int lastTacticalRole = -1;
        long targetCommitUntil = Long.MIN_VALUE;
        boolean commandedAttack;
        int commandedTargetId = -1;
        long rallyUntil = Long.MIN_VALUE;
        double rallyX = Double.NaN, rallyY = Double.NaN, rallyZ = Double.NaN, rallyFaceYaw = Double.NaN;
        int rallySlotRank, rallySlotTotal;
        int cavState = CombatTactics.CAV_APPROACH;
        double cavChargeHeading = Double.NaN;
        double cavSpeed = 3.6;
        long cavStateUntil = Long.MIN_VALUE;
        long cavDustTick = Long.MIN_VALUE;
        long feintFlourishCycle = -1L;
        long postCombatAlertUntil = Long.MIN_VALUE;
        long formationStopHoldUntil = Long.MIN_VALUE;
        final CrowdPanic panic = new CrowdPanic();
        final CrowdFear fear = new CrowdFear();
    }

    static final class MotionPose {
        float turn, seat, sleep, water, panic, crouch;
    }

    static boolean inFormation(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        if (WorldSystem.serverComputeActive) return CrowdRoster.formationMember(row, index);
        var group = groupOf(row);
        return group != null && assigned(group, index) != null;
    }

    static double animationTime() { return frameTime; }

    static MotionPose motionPose(CrowdData.Emitter row, int index) {
        if (row == null) return null;
        var group = groupOf(row);
        var actor = group == null ? null : group.agents.get(index);
        return actor == null || !actor.active ? null : actor.motionPose;
    }
    private static final class Detour {
        List<CrowdDetour.Point> route = List.of();
        int at, blocked;
        long retryAt;
        void reset() { route = List.of(); at = blocked = 0; }
    }

    private static final class Formation {
        long alertRetry;
        final int first, spawnOrder;
        final int[] members;
        final List<CrowdTeams.Slot> slots;
        final CrowdSampler.Ghost[] seeds;
        final int[] outputIndices, queueRanks;
        final FormationTrail trail = new FormationTrail();
        final double[] nextX, nextY, nextZ;
        final Detour detour = new Detour();
        final double leaderAcross;
        final double centerAcross, centerAhead;
        final double halfWidth, leftReach;
        CrowdSampler.Ghost origin;
        CrowdFlow.State flow;
        Passage passage;
        List<CrowdDetour.Point> arcRoute = List.of();
        int arcAt;
        double movingUntil;
        double pace = 1;
        long columnUntil = Long.MIN_VALUE, nextWidthProbe;
        double roomLeft = Double.POSITIVE_INFINITY, roomRight = Double.POSITIVE_INFINITY;
        boolean blockedByMember;
        double x, y, z, yaw, gap, routeHeading, seedHeading;
        final Double configuredSpacing;
        final CrowdTeams.Extent extent;
        long retryAt, plannedAt, turnReady, priority;
        long activityViewUntil = Long.MIN_VALUE;
        long leaderStoppedTick = Long.MIN_VALUE;
        long leaderCheckBackAt = Long.MIN_VALUE;
        int attempts, meetingBlocked;
        int waypointIndex, waypointDir = 1;
        Formation passing, blockedByTeam, yieldingTo;
        double passingHeading, passingSide, yieldHeading;

        Formation(int[] members, CrowdTeams.Pattern pattern, int spawnOrder, Double configuredSpacing) {
            this.members = members;
            this.spawnOrder = spawnOrder;
            this.configuredSpacing = configuredSpacing;
            first = members[0];
            slots = CrowdTeams.leaderSlots(pattern);
            leaderAcross = Compat1201.first(pattern.slots()).across();
            double sumAcross = 0, sumAhead = 0;
            for (var slot : slots) {
                sumAcross += slot.across();
                sumAhead += slot.ahead();
            }
            centerAcross = slots.isEmpty() ? 0 : sumAcross / slots.size();
            centerAhead = slots.isEmpty() ? 0 : sumAhead / slots.size();
            halfWidth = pattern.extent().across();
            leftReach = -slots.stream().mapToDouble(CrowdTeams.Slot::across).min().orElse(0);
            extent = CrowdTeams.extent(slots);
            int count = slots.size();
            seeds = new CrowdSampler.Ghost[count];
            outputIndices = new int[count];
            queueRanks = new int[count];
            nextX = new double[count];
            nextY = new double[count];
            nextZ = new double[count];
        }
    }

    private record Passage(boolean looseSpawn) {}

    @FunctionalInterface
    interface AggroStrikeHook {
        void onStrike(CrowdData.Emitter row, int actorIndex, int targetEntityId, double dirX, double dirZ, float damage);
    }

    @FunctionalInterface
    interface FearHook {
        boolean flee(CrowdData.Emitter emitter, double x, double y, double z, CrowdFear.Field field);
    }

    @FunctionalInterface
    interface TargetLookupHook {
        boolean locate(int entityId, double[] outXyz);
    }

    @FunctionalInterface
    interface HostileScanHook {
        int nearestHostile(CrowdData.Emitter row, double x, double y, double z, double range);
    }

    @FunctionalInterface
    interface HostileListHook {
        void collectHostiles(CrowdData.Emitter row, double x, double y, double z, double range, List<Integer> outIds);
    }

    @FunctionalInterface
    interface GunCheckHook {
        boolean hasGun(CrowdData.Emitter row, int index);
    }

    @FunctionalInterface
    interface GunFireHook {
        int fire(CrowdData.Emitter row, int index, double srcX, double srcY, double srcZ, int targetEntityId, int[] outMagMeta);
    }

    @FunctionalInterface
    interface GunReloadHook {
        void onReload(CrowdData.Emitter row, int index, double srcX, double srcY, double srcZ);
    }

    @FunctionalInterface
    interface LineOfSightHook {
        boolean hasLos(double srcX, double srcY, double srcZ, int targetEntityId);
    }

    static volatile java.util.function.BiPredicate<CrowdData.Emitter, Integer> ragdollCheck;
    static volatile AggroStrikeHook aggroStrikeHook;
    static volatile FearHook fearHook;
    static volatile TargetLookupHook targetLookupHook;
    static volatile HostileScanHook hostileScanHook;
    static volatile HostileListHook hostileListHook;
    static volatile GunCheckHook gunCheckHook;
    static volatile GunCheckHook rangedWeaponHook;
    static volatile GunFireHook gunFireHook;
    static volatile GunReloadHook gunReloadHook;
    static volatile LineOfSightHook lineOfSightHook;
    static volatile java.util.function.LongConsumer perfTickHook;
    private static int cachedActiveCount, cachedSpawnedCount;
    private static final CrowdFear.Field FEAR_RESULT = new CrowdFear.Field();
    private static final double[] TARGET_XYZ = new double[3];
    private static final int[] MAG_META = new int[3];
    private static final Map<String, ServerGroupSnapshot> SERVER_SNAPSHOTS = new HashMap<>();
    private static long serverSpawnGraceUntil = Long.MIN_VALUE;
    private static boolean lastServerComputeActive;

    record SyncedActor(int index, double x, double y, double z, float yaw, float speed, boolean hurt, boolean aggro, int aggroTarget, boolean panic) {
        SyncedActor(int index, double x, double y, double z, float yaw, float speed, boolean hurt, boolean aggro, int aggroTarget) {
            this(index,x,y,z,yaw,speed,hurt,aggro,aggroTarget,false);
        }

        boolean samePose(SyncedActor other) {
            return other != null && x == other.x && y == other.y && z == other.z && yaw == other.yaw
                    && speed == other.speed && hurt == other.hurt && aggro == other.aggro && aggroTarget == other.aggroTarget && panic == other.panic;
        }
    }
    private record ServerGroupSnapshot(long clientTick, int totalCount, long worldDay, Map<Integer, SyncedActor> alive,
                                       List<SyncedDeathSite> deathSites) {}
    record SyncedDeathSite(int index, double x, double y, double z) {}

    static void clearServerSnapshots() {
        SERVER_SNAPSHOTS.clear();
    }

    static int serverAllocatedTotal() {
        int sum = 0;
        for (ServerGroupSnapshot s : SERVER_SNAPSHOTS.values()) {
            if (simulationTick - s.clientTick() <= 40) {
                sum += s.totalCount();
            }
        }
        return sum;
    }

    static int serverAllocatedCount(CrowdData.Emitter emitter) {
        if (emitter == null) return 0;
        ServerGroupSnapshot snap = SERVER_SNAPSHOTS.get(groupKey(emitter));
        if (snap == null || simulationTick - snap.clientTick() > 40) return 0;
        return snap.totalCount();
    }

    static void applyServerSnapshot(String dim, String id, int totalCount, long worldDay, boolean full,
                                    List<SyncedActor> aliveList, List<SyncedDeathSite> deathSites) {
        if (dim == null || id == null) return;
        String key = (dim.isBlank() ? "minecraft:overworld" : dim) + ":" + id;
        if (totalCount <= 0 && aliveList.isEmpty() && deathSites.isEmpty()) {
            SERVER_SNAPSHOTS.remove(key);
            Group g = GROUPS.get(key);
            if (g != null) {
                g.agents.clear();
                g.targets.clear();
                g.retiring.clear();
                g.delayedArrivals.clear();
                g.sampledCount = -1;
                g.activeCount = 0;
                CrowdPresence.clearEmitter(g.source);
            }
            return;
        }
        var previous = SERVER_SNAPSHOTS.get(key);
        if (!full && (previous == null || previous.worldDay() != worldDay || previous.totalCount() != totalCount)) return;
        Map<Integer, SyncedActor> alive = full ? new HashMap<>() : previous.alive();
        if (!full) deathSites = previous.deathSites();
        for (SyncedActor sa : aliveList) {
            if (sa == null) continue;
            var old = previous == null ? null : previous.alive().get(sa.index());
            alive.put(sa.index(), sa.samePose(old) ? old : sa);
        }
        SERVER_SNAPSHOTS.put(key, new ServerGroupSnapshot(simulationTick, totalCount, worldDay, alive, deathSites));
    }

    static boolean isRagdolled(CrowdData.Emitter e, int index) {
        return ragdollCheck != null && ragdollCheck.test(e, index);
    }

    record ActiveActor(CrowdData.Emitter emitter, int index, double x, double y, double z,
                       double vx, double vz, float yaw, float height, float radius) {}

    private static boolean drawable(CrowdData.Emitter row, Agent a, CrowdSampler.Ghost ghost) {
        if (a.hidden) return false;
        if (WorldSystem.serverComputeActive && a.externalSample != null) return true;
        return a.freeRoute || a.away.active || PathBranches.insideTravelArea(row,a.renderX,a.renderZ,radius(ghost));
    }

    static void collectActiveActors(ClientLevel level, java.util.function.Consumer<ActiveActor> out) {
        if (!WorldSystem.enabled || world != level || level == null) return;
        for (Group group : GROUPS.values()) {
            var row = group.source;
            if (row == null || !row.enabled || row.subLevel != null) continue;
            for (var ghost : group.planned) {
                if (ghost == null || isRagdolled(row, ghost.idx())) continue;
                Agent a = group.agents.get(ghost.idx());
                double x, y, z, vx = 0, vz = 0;
                float yaw;
                boolean remote = group.remote.get(ghost.idx());
                if (a != null && !remote) {
                    if (!drawable(row,a,ghost)) continue;
                    x = a.renderX; y = renderY(a); z = a.renderZ;
                    yaw = (float)(Double.isFinite(a.gazeYaw) ? a.gazeYaw : a.renderYaw);
                    vx = (a.fx - a.x) * 4.0;
                    vz = (a.fz - a.z) * 4.0;
                } else if (remote) {
                    x = ghost.x(); y = ghost.y(); z = ghost.z(); yaw = ghost.yaw();
                } else {
                    continue;
                }
                float size = CrowdSizes.renderedSize(ghost, row);
                float r = Math.max(.24f, size * .21f);
                out.accept(new ActiveActor(row, ghost.idx(), x, y, z, vx, vz, yaw, size, r));
            }
        }
    }

    @FunctionalInterface
    interface MountedActorConsumer {
        void accept(double x, double y, double z, CrowdTeams.Mount mount);
    }

    /** Zero-allocation iteration over active mounted actors only; skips unmounted layouts in O(1). */
    static void forEachMountedActiveActor(ClientLevel level, MountedActorConsumer out) {
        if (!WorldSystem.enabled || world != level || level == null) return;
        for (Group group : GROUPS.values()) {
            var row = group.source;
            if (row == null || !row.enabled || row.subLevel != null || !CrowdRoster.hasAnyMount(row)) continue;
            for (var ghost : group.planned) {
                if (ghost == null || isRagdolled(row, ghost.idx())) continue;
                CrowdTeams.Mount mount = CrowdRoster.mount(row, ghost.idx());
                if (mount == null) continue;
                Agent a = group.agents.get(ghost.idx());
                boolean remote = group.remote.get(ghost.idx());
                if (a != null && !remote) {
                    if (!drawable(row, a, ghost)) continue;
                    out.accept(a.renderX, renderY(a), a.renderZ, mount);
                } else if (remote) {
                    out.accept(ghost.x(), ghost.y(), ghost.z(), mount);
                }
            }
        }
    }

    /** O(1) direct active-actor lookup by (emitter, index) without collecting all actors in the world. */
    static ActiveActor findActiveActor(ClientLevel level, CrowdData.Emitter row, int index) {
        if (!WorldSystem.enabled || world != level || level == null || row == null || !row.enabled || row.subLevel != null) return null;
        if (isRagdolled(row, index)) return null;
        Group group = groupOf(row);
        if (group == null) return null;
        CrowdSampler.Ghost ghost = null;
        for (var g : group.planned) {
            if (g != null && g.idx() == index) { ghost = g; break; }
        }
        if (ghost == null) return null;
        Agent a = group.agents.get(index);
        double x, y, z, vx = 0, vz = 0;
        float yaw;
        boolean remote = group.remote.get(index);
        if (a != null && !remote) {
            if (!drawable(row, a, ghost)) return null;
            x = a.renderX; y = renderY(a); z = a.renderZ;
            yaw = (float) (Double.isFinite(a.gazeYaw) ? a.gazeYaw : a.renderYaw);
            vx = (a.fx - a.x) * 4.0;
            vz = (a.fz - a.z) * 4.0;
        } else if (remote) {
            x = ghost.x(); y = ghost.y(); z = ghost.z(); yaw = ghost.yaw();
        } else {
            return null;
        }
        float size = CrowdSizes.renderedSize(ghost, row);
        float r = Math.max(.24f, size * .21f);
        return new ActiveActor(row, index, x, y, z, vx, vz, yaw, size, r);
    }

    static void clearAgentForRagdoll(CrowdData.Emitter emitter, int index) {
        if (emitter == null) return;
        Group group = groupOf(emitter);
        if (group != null) group.agents.remove(index);
    }

    static boolean applyImpactShove(CrowdData.Emitter emitter, int index, double dirX, double dirZ, double distance) {
        return applyImpactShove(emitter, index, dirX, dirZ, distance, true);
    }

    static boolean applyImpactShove(CrowdData.Emitter emitter, int index, double dirX, double dirZ, double distance, boolean markHurt) {
        if (emitter == null) return false;
        Group group = groupOf(emitter);
        if (group == null) return false;
        Agent a = group.agents.get(index);
        if (a == null || world == null) return false;
        double len = Math.hypot(dirX, dirZ);
        if (len < 1e-6) return false;
        double nx = dirX / len, nz = dirZ / len;
        double r = a.body != null ? a.body.radius : .30;
        double h = a.body != null ? a.body.height : 1.8;
        if (markHurt) a.hurtUntil = Math.max(a.hurtUntil, simulationTick + 8);
        a.sittingUntil = 0;
        a.sleepingUntil = 0;
        a.seat = null;
        a.bed = null;
        double time = simulationTick / 20.0;
        display(a, time);
        a.x = a.renderX;
        a.y = a.renderY;
        a.z = a.renderZ;
        double step = Compat1201.clamp(distance, 0.20, 0.85);
        var prevDomain = domain;
        var prevGroup = geometryGroup;
        try {
            domain = emitter;
            geometryGroup = group;
            boolean wasInside = PathBranches.insideTravelArea(emitter, a.x, a.z, r);
            for (double scale = 1.0; scale >= 0.30; scale -= 0.35) {
                double tx = a.x + nx * step * scale;
                double tz = a.z + nz * step * scale;
                if (wasInside && !PathBranches.insideTravelArea(emitter, tx, tz, r)) continue;
                double floor = trace(a.x, a.y, a.z, tx, tz, r, h, emitter.ground, a, true);
                if (Double.isFinite(floor)) {
                    a.fx = tx;
                    a.fy = floor;
                    a.fz = tz;
                    a.shovedAt = simulationTick;
                    transition(a, time, Compat1201.clamp(step * scale / 0.16, 2.2, 5.5));
                    a.transitionDuration = Compat1201.clamp(step * scale / Compat1201.clamp(step * scale / 0.16, 2.2, 5.5), 0.12, 0.22);
                    a.toYaw = a.fromYaw;
                    Formation team = assigned(group, index);
                    if (team != null && index == team.first) {
                        team.movingUntil = Math.max(team.movingUntil, time + a.transitionDuration);
                    }
                    SPACING.reserve(a.body, tx, tz);
                    return true;
                }
            }
            return false;
        } finally {
            domain = prevDomain;
            geometryGroup = prevGroup;
        }
    }

    static long currentSimulationTick() { return simulationTick; }

    private static int witnessCursor;

    private static int pickScopeTarget(CrowdData.Emitter emitter, Agent a, int fallbackId) {
        if (emitter == null || a == null || world == null) return fallbackId;
        String scope = WantedTracker.CLIENT.scopeFor(emitter, a.x, a.z);
        int picked = WantedTracker.CLIENT.pickTarget(scope, world, a.x, a.y, a.z, a.aggroPlayer, simulationTick, null);
        return picked >= 0 ? picked : fallbackId;
    }

    static boolean triggerGroupAggro(CrowdData.Emitter emitter, int index, int playerId) {
        return triggerGroupAggro(emitter, index, playerId, 1.0f);
    }

    static boolean triggerGroupAggro(CrowdData.Emitter emitter, int index, int playerId, float damage) {
        if (!WorldSystem.ragdollCombat || emitter == null) return false;
        Group group = GROUPS.get(groupKey(emitter));
        if (group == null) return false;
        Agent hitAgent = group.agents.get(index);
        double refX = hitAgent != null ? hitAgent.x : (emitter.a != null ? emitter.a[0] : 0);
        double refZ = hitAgent != null ? hitAgent.z : (emitter.a != null ? emitter.a[2] : 0);
        String scope = WantedTracker.CLIENT.scopeFor(emitter, refX, refZ);
        if (playerId >= 0) {
            WantedTracker.CLIENT.reportOffense(scope, playerId, playerTarget(playerId), damage, simulationTick);
        }
        boolean isDistrict = JurisdictionZones.isJurisdictionScope(scope);
        boolean formation = inFormation(emitter, index);
        boolean combatUnit = formation || unitCanRetaliate(emitter, index);
        long until = simulationTick + 200;
        boolean matchedTeam = false;
        if (combatUnit) {
            for (var range : CrowdRoster.teams(emitter)) {
                if (index >= range.first() && index < range.end()) {
                    matchedTeam = true;
                    for (int i = range.first(); i < range.end(); i++) {
                        Agent m = group.agents.get(i);
                        if (formation || unitCanRetaliate(emitter, i)) {
                            boolean selfDefend = (i == index) && shouldBreakLockForAttacker(m, playerId);
                            markRetaliateAgent(m, selfDefend ? playerId : pickScopeTarget(emitter, m, playerId), until, selfDefend);
                        } else {
                            markPanicAgent(m, i, playerId, until);
                        }
                    }
                    break;
                }
            }
            if (!matchedTeam) {
                boolean selfDefend = shouldBreakLockForAttacker(hitAgent, playerId);
                markRetaliateAgent(hitAgent, selfDefend ? playerId : pickScopeTarget(emitter, hitAgent, playerId), until, selfDefend);
                matchedTeam = true;
            }
        } else if (hitAgent != null) {
            // Civilians & flee units: short-duration local panic (10s), decoupled from long 60s district wanted lock.
            markPanicAgent(hitAgent, index, playerId, until);
            matchedTeam = true;
            for (var entry : group.agents.entrySet()) {
                Agent other = entry.getValue();
                if (other == null) continue;
                int otherIdx = entry.getKey();
                if (inFormation(emitter, otherIdx)) continue;
                double dx = other.x - hitAgent.x, dz = other.z - hitAgent.z;
                if (Math.abs(other.y - hitAgent.y) <= 4.0 && dx * dx + dz * dz <= 16.0 * 16.0) {
                    if (unitCanRetaliate(emitter, otherIdx)) {
                        markRetaliateAgent(other, pickScopeTarget(emitter, other, playerId), until);
                    } else {
                        markPanicAgent(other, otherIdx, playerId, until);
                    }
                }
            }
        }
        // District-wide armed rally (all armed formations + explicit RANGED/MELEE units in same district) OR nearby 30m rally.
        if (playerId >= 0) {
            for (Group otherGroup : GROUPS.values()) {
                if (otherGroup.source == null || !emitter.dim.equals(otherGroup.source.dim)) continue;
                for (Formation team : otherGroup.formations) {
                    Agent lead = otherGroup.agents.get(team.first);
                    double tx = lead != null ? lead.x : (team.flow != null ? team.x : Double.NaN);
                    double tz = lead != null ? lead.z : (team.flow != null ? team.z : Double.NaN);
                    if (!Double.isFinite(tx)) continue;
                    boolean sameDistrict = isDistrict && scope.equals(WantedTracker.CLIENT.scopeFor(otherGroup.source, tx, tz));
                    double dx = tx - refX, dz = tz - refZ;
                    if (sameDistrict || (!combatUnit && dx * dx + dz * dz <= 30.0 * 30.0)) {
                        for (int member : team.members) {
                            Agent m = otherGroup.agents.get(member);
                            markRetaliateAgent(m, pickScopeTarget(otherGroup.source, m, playerId), until);
                        }
                        matchedTeam = true;
                    }
                }
                for (var entry : otherGroup.agents.entrySet()) {
                    int idx = entry.getKey();
                    if (inFormation(otherGroup.source, idx) || !unitCanRetaliate(otherGroup.source, idx)) continue;
                    Agent m = entry.getValue();
                    if (m == null) continue;
                    boolean sameDistrict = isDistrict && scope.equals(WantedTracker.CLIENT.scopeFor(otherGroup.source, m.x, m.z));
                    double dx = m.x - refX, dz = m.z - refZ;
                    if (sameDistrict || (!combatUnit && dx * dx + dz * dz <= 30.0 * 30.0)) {
                        markRetaliateAgent(m, pickScopeTarget(otherGroup.source, m, playerId), until);
                        matchedTeam = true;
                    }
                }
            }
        }
        return matchedTeam;
    }

    private static boolean shouldBreakLockForAttacker(Agent a, int attackerId) {
        if (a == null || attackerId < 0 || a.aggroPlayer < 0 || a.aggroPlayer == attackerId) return false;
        if (a.commandedAttack && a.aggroPlayer == a.commandedTargetId) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        if (!resolveTargetPosition(mc, a.aggroPlayer)) return true;
        double curDist = Math.hypot(TARGET_XYZ[0] - a.x, TARGET_XYZ[2] - a.z);
        if (!resolveTargetPosition(mc, attackerId)) return false;
        double atkDist = Math.hypot(TARGET_XYZ[0] - a.x, TARGET_XYZ[2] - a.z);
        return CombatTactics.shouldBreakTargetLock(curDist, atkDist, true, true, simulationTick, a.targetCommitUntil);
    }

    private static void markRetaliateAgent(Agent a, int playerId, long until) {
        markRetaliateAgent(a, playerId, until, false);
    }

    private static void markRetaliateAgent(Agent a, int playerId, long until, boolean forceOverride) {
        if (a == null) return;
        // Preserve active commander focus-attack orders and committed live targets so hits never cause lock flicker!
        if (!forceOverride && a.retaliateAggro && isAggroed(a, simulationTick) && a.aggroPlayer >= 0 && a.aggroPlayer != playerId) {
            if (a.commandedAttack && a.aggroPlayer == a.commandedTargetId) {
                return;
            }
            if (simulationTick < a.targetCommitUntil && resolveTargetPosition(Minecraft.getInstance(), a.aggroPlayer)) {
                a.aggroUntil = playerTarget(a.aggroPlayer) ? Long.MAX_VALUE : Math.max(a.aggroUntil, until);
                return;
            }
        }
        boolean switched = !isAggroed(a, simulationTick) || a.aggroPlayer != playerId;
        if (switched) {
            a.hadLos = false;
            a.outsideSince = -1;
            a.fireReadyTick = simulationTick + 14;
            int salt = a.body != null ? (int) (a.body.id * 13L) : playerId * 7;
            a.targetCommitUntil = simulationTick + CombatTactics.MIN_TARGET_COMMIT_TICKS + Math.floorMod(salt, 36);
        }
        a.retaliateAggro = true;
        a.aggroPlayer = playerId;
        a.aggroUntil = playerTarget(playerId) ? Long.MAX_VALUE : Math.max(a.aggroUntil, until);
        a.sittingUntil = 0;
        a.sleepingUntil = 0;
        a.seat = null;
        a.bed = null;
        a.standing = false;
        a.escapeRunning = true;
    }

    private static void markPanicAgent(Agent a, int index, int playerId, long until) {
        if (a == null) return;
        if (a.aggroPlayer != playerId || !isAggroed(a, simulationTick)) a.outsideSince = -1;
        a.retaliateAggro = false;
        a.aggroPlayer = playerId;
        a.aggroUntil = until;
        a.sittingUntil = 0;
        a.sleepingUntil = 0;
        a.seat = null;
        if (a.bed != null) OCCUPIED_BEDS.remove(a.bed.head());
        a.bed = null;
        a.standing = false;
        a.escapeRunning = true;
        double hash = (((index * 73856093L) ^ simulationTick) & 1023L) / 1023.0;
        a.panicBias = (hash - 0.5) * 1.95;
        a.panicBiasUntil = simulationTick + 20 + (index & 15);
    }

    static int spawnedCount(CrowdData.Emitter emitter) {
        if (emitter == null) return 0;
        Group group = GROUPS.get(groupKey(emitter));
        if (group == null) return 0;
        int count = 0;
        for (var entry : group.agents.entrySet()) {
            Agent a = entry.getValue();
            if (a != null && !a.hidden && !isRagdolled(emitter, entry.getKey())) count++;
        }
        return count;
    }

    static float aggroSwing(CrowdData.Emitter row, int index) {
        if (row == null) return 0f;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || simulationTick > a.swingUntil) return 0f;
        double exactTick = frameTime > 0 ? frameTime * 20.0 : simulationTick;
        if (exactTick > a.swingUntil) return 0f;
        return Compat1201.clamp((float)((a.swingUntil - exactTick) / 12.0), 0f, 1f);
    }

    static long swingUntil(CrowdData.Emitter row, int index) {
        if (row == null) return Long.MIN_VALUE;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        return a == null ? Long.MIN_VALUE : a.swingUntil;
    }

    static boolean isHoldingGun(CrowdData.Emitter row, int index) {
        return row != null && gunCheckHook != null && gunCheckHook.hasGun(row, index);
    }

    static boolean hasAnyRangedWeapon(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        return (rangedWeaponHook != null && rangedWeaponHook.hasGun(row, index))
                || (gunCheckHook != null && gunCheckHook.hasGun(row, index));
    }

    static CrowdTeams.CombatRole unitCombatRole(CrowdData.Emitter row, int index) {
        return CrowdRoster.effectiveCombatRole(row, index, hasAnyRangedWeapon(row, index));
    }

    static boolean unitCanRetaliate(CrowdData.Emitter row, int index) {
        CrowdTeams.CombatRole explicit = CrowdRoster.combatRole(row, index);
        if (explicit == CrowdTeams.CombatRole.FLEE) return false;
        if (explicit == CrowdTeams.CombatRole.RANGED || explicit == CrowdTeams.CombatRole.MELEE) return true;
        return inFormation(row, index);
    }

    static boolean hasMeleeShield(CrowdData.Emitter row, int index) {
        return row != null && unitCombatRole(row, index) == CrowdTeams.CombatRole.MELEE
                && CrowdLoadouts.hasOffhandShield(row, index);
    }

    static boolean isBlockingShield(CrowdData.Emitter row, int index) {
        if (row == null || !hasMeleeShield(row, index)) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || a.hidden) return false;
        boolean vigilant = simulationTick <= a.postCombatAlertUntil;
        if (!WorldSystem.ragdollCombat && !a.commandedAttack && !isRallied(a, simulationTick) && !vigilant) return false;
        return simulationTick <= a.shieldGuardUntil && simulationTick >= a.shieldDisabledUntil;
    }

    static boolean isCombatAlert(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || a.hidden) return false;
        return (a.retaliateAggro && isAggroed(a, simulationTick)) || simulationTick <= a.postCombatAlertUntil;
    }

    static boolean isPostCombatVigilant(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || a.hidden) return false;
        return !(a.retaliateAggro && isAggroed(a, simulationTick)) && simulationTick <= a.postCombatAlertUntil;
    }

    static boolean isCavalryCharging(CrowdData.Emitter row, int index) {
        if (row == null || !isMounted(row, index)) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        return a != null && !a.hidden && a.retaliateAggro && isAggroed(a, simulationTick)
                && a.cavState == CombatTactics.CAV_GALLOP && a.cavSpeed >= 4.8;
    }

    /**
     * Reusable per-frame pose snapshot populated in a single Group+Agent lookup for {@link CrowdPlayerAnimation},
     * eliminating ~15 redundant map probes per rendered walker per frame.
     */
    static final class RenderPoseState {
        MotionPose transition;
        boolean hurt;
        boolean inFormation;
        float aggroSwing;
        boolean holdingGun;
        boolean reloadingGun;
        boolean aimingRanged;
        boolean blockingShield;
        boolean combatAlert;
        boolean postCombat;
        boolean cavalryCharging;
        boolean activeAnim;
    }

    static void sampleRenderPose(CrowdData.Emitter row, int index, CrowdSampler.Ghost ghost,
                                 boolean shadow, boolean mounted, RenderPoseState out) {
        out.transition = null;
        out.hurt = false;
        out.inFormation = false;
        out.aggroSwing = 0f;
        out.holdingGun = false;
        out.reloadingGun = false;
        out.aimingRanged = false;
        out.blockingShield = false;
        out.combatAlert = false;
        out.postCombat = false;
        out.cavalryCharging = false;
        out.activeAnim = row == null || (WorldSystem.serverComputeActive && ghost.move() > 0);
        if (row == null) return;
        Group group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        long tick = simulationTick;
        out.inFormation = (group != null && index >= 0 && index < group.teamIndex.length && group.teamIndex[index] != null)
                || inFormation(row, index);
        if (!out.activeAnim) {
            if (row.subLevel == null && !WorldSystem.viewPrioritizedActivity()) {
                out.activeAnim = WorldSystem.active(ghost.x(), ghost.y(), ghost.z());
            } else {
                out.activeAnim = WorldSystem.enabled && WorldSystem.activeEnabled && a != null && a.active
                        && (row.subLevel != null || WorldSystem.viewPrioritizedActivity()
                        || WorldSystem.active(a.renderX, a.renderY, a.renderZ));
            }
        }
        if (a == null) return;
        out.transition = a.motionPose;
        if (a.hidden) return;
        out.hurt = !shadow && tick <= a.hurtUntil;
        if (tick <= a.swingUntil) {
            double exactTick = frameTime > 0 ? frameTime * 20.0 : tick;
            if (exactTick <= a.swingUntil) {
                out.aggroSwing = Compat1201.clamp((float) ((a.swingUntil - exactTick) / 12.0), 0f, 1f);
            }
        }
        boolean aggroed = a.retaliateAggro && isAggroed(a, tick);
        boolean vigilant = tick <= a.postCombatAlertUntil;
        out.combatAlert = aggroed || vigilant;
        out.postCombat = !aggroed && vigilant;
        // The aim window is shared by firearms, bows, crossbows and thrown weapons.
        // Keep the TaCZ-specific reload state separate from the shared target pose.
        out.holdingGun = gunCheckHook != null && gunCheckHook.hasGun(row, index);
        boolean fighting = WorldSystem.ragdollCombat || a.commandedAttack;
        out.reloadingGun = out.holdingGun && fighting && tick < a.reloadUntil;
        out.aimingRanged = fighting && !out.reloadingGun && tick <= a.aimUntil;
        if (!out.holdingGun) {
            out.blockingShield = tick <= a.shieldGuardUntil && tick >= a.shieldDisabledUntil
                    && (fighting || isRallied(a, tick) || vigilant) && hasMeleeShield(row, index);
            if (mounted && aggroed && a.cavState == CombatTactics.CAV_GALLOP && a.cavSpeed >= 4.8) {
                out.cavalryCharging = true;
            }
        }
    }

    static boolean isHurt(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        return a != null && !a.hidden && simulationTick <= a.hurtUntil;
    }

    static void markHurt(CrowdData.Emitter row, int index, int ticks) {
        if (row == null || ticks <= 0) return;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a != null) a.hurtUntil = Math.max(a.hurtUntil, simulationTick + ticks);
    }

    static boolean hasActiveCommand() {
        return activeCommandTargetId >= 0 && simulationTick <= activeCommandUntil;
    }

    static boolean isCommandedTarget(int entityId) {
        return entityId >= 0 && entityId == activeCommandTargetId && simulationTick <= activeCommandUntil;
    }

    private static boolean isDispatchableArmed(CrowdData.Emitter row, int index) {
        if (row == null || !row.enabled || isRagdolled(row, index)) return false;
        if (unitCombatRole(row, index) == CrowdTeams.CombatRole.FLEE) return false;
        return CrowdLoadouts.isSquadActor(row, index) || unitCanRetaliate(row, index);
    }

    /** Snapshot of an armed unit currently marching to or holding a rally point. */
    record RalliedUnitInfo(CrowdData.Emitter emitter, int index, double x, double y, double z,
                           double slotX, double slotZ) {}

    static void collectRalliedUnits(ClientLevel level, java.util.function.Consumer<RalliedUnitInfo> out) {
        if (level == null || !WorldSystem.enabled) return;
        String dim = level.dimension().location().toString();
        for (Group g : GROUPS.values()) {
            CrowdData.Emitter src = g.source;
            if (src == null || !src.enabled || !dim.equals(src.dim)) continue;
            for (var entry : g.agents.entrySet()) {
                int idx = entry.getKey();
                Agent a = entry.getValue();
                if (a == null || a.hidden || !isRallied(a, simulationTick) || isRagdolled(src, idx)) continue;
                boolean shield = hasMeleeShield(src, idx);
                boolean ranged = unitCombatRole(src, idx) == CrowdTeams.CombatRole.RANGED;
                boolean mounted = isMounted(src, idx);
                CombatTactics.computeRallySlot(a.rallySlotRank, Math.max(1, a.rallySlotTotal),
                        shield, ranged, mounted, a.rallyX, a.rallyZ, a.rallyFaceYaw, RALLY_SLOT);
                out.accept(new RalliedUnitInfo(src, idx, a.renderX, renderY(a), a.renderZ, RALLY_SLOT[0], RALLY_SLOT[1]));
            }
        }
    }

    private static void resetCavalryState(Agent a) {
        a.cavState = CombatTactics.CAV_APPROACH;
        a.cavSpeed = 3.6;
        a.cavChargeHeading = Double.NaN;
        a.cavStateUntil = Long.MIN_VALUE;
        a.tacticalStall = 0;
    }

    static void clearDispatchOrders() {
        activeCommandTargetId = -1;
        activeCommandUntil = Long.MIN_VALUE;
        for (Group g : GROUPS.values()) {
            for (Agent a : g.agents.values()) {
                if (a == null) continue;
                if (a.commandedAttack) {
                    a.commandedAttack = false;
                    a.commandedTargetId = -1;
                    a.aggroUntil = Long.MIN_VALUE;
                    a.aggroPlayer = -1;
                    a.retaliateAggro = false;
                    a.aimUntil = Long.MIN_VALUE;
                    a.lockedGoalX = a.lockedGoalZ = Double.NaN;
                    resetCavalryState(a);
                }
                if (a.rallyUntil >= simulationTick) {
                    a.rallyUntil = Long.MIN_VALUE;
                    a.rallyX = a.rallyY = a.rallyZ = Double.NaN;
                    a.detour.reset();
                    resetCavalryState(a);
                }
            }
        }
    }

    /**
     * Dispatches all nearby armed/squad units to gather in a disciplined tactical formation at {@code (rx, ry, rz)}.
     */
    static int dispatchRally(ClientLevel level, double rx, double ry, double rz, double faceYaw, double maxRadius) {
        if (level == null || !WorldSystem.enabled) return 0;
        Minecraft mc = Minecraft.getInstance();
        String dim = level.dimension().location().toString();
        double px = mc.player != null ? mc.player.getX() : rx;
        double pz = mc.player != null ? mc.player.getZ() : rz;
        CrowdData.Emitter playerDistrict = JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, px, pz);
        CrowdData.Emitter targetDistrict = JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, rx, rz);
        double maxSq = maxRadius * maxRadius;
        double distDistrictSq = (maxRadius * 1.5) * (maxRadius * 1.5);

        record Candidate(CrowdData.Emitter src, Group g, int idx, Agent a, int sortBucket, double distSq) {}
        List<Candidate> picked = new ArrayList<>();
        Set<Agent> seenAgents = Collections.newSetFromMap(new IdentityHashMap<>());

        for (Group g : GROUPS.values()) {
            CrowdData.Emitter src = g.source;
            if (src == null || !src.enabled || !dim.equals(src.dim)) continue;
            for (var entry : g.agents.entrySet()) {
                int idx = entry.getKey();
                Agent a = entry.getValue();
                if (a == null || a.hidden || !seenAgents.add(a) || !isDispatchableArmed(src, idx)) continue;
                double dTargetSq = (a.x - rx) * (a.x - rx) + (a.z - rz) * (a.z - rz);
                double dPlayerSq = (a.x - px) * (a.x - px) + (a.z - pz) * (a.z - pz);
                boolean inRange = dTargetSq <= maxSq || dPlayerSq <= maxSq;
                if (!inRange && (playerDistrict != null || targetDistrict != null)) {
                    CrowdData.Emitter unitDistrict = JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, a.x, a.z);
                    if (unitDistrict != null && (unitDistrict == playerDistrict || unitDistrict == targetDistrict)
                            && Math.min(dTargetSq, dPlayerSq) <= distDistrictSq) {
                        inRange = true;
                    }
                }
                if (!inRange) continue;
                int bucket = hasMeleeShield(src, idx) ? 0
                        : (unitCombatRole(src, idx) == CrowdTeams.CombatRole.RANGED ? 2 : 1);
                picked.add(new Candidate(src, g, idx, a, bucket, dTargetSq));
            }
        }
        if (picked.isEmpty()) return 0;
        picked.sort((c1, c2) -> {
            int cmp = Integer.compare(c1.sortBucket(), c2.sortBucket());
            return cmp != 0 ? cmp : Double.compare(c1.distSq(), c2.distSq());
        });
        activeCommandTargetId = -1;
        activeCommandUntil = Long.MIN_VALUE;
        int total = picked.size();
        long until = simulationTick + 1200L; // Hold rally point for 60s
        for (int i = 0; i < total; i++) {
            Candidate c = picked.get(i);
            Agent a = c.a();
            a.commandedAttack = false;
            a.commandedTargetId = -1;
            a.aggroUntil = Long.MIN_VALUE;
            a.aggroPlayer = -1;
            a.retaliateAggro = false;
            a.aimUntil = Long.MIN_VALUE;
            a.sittingUntil = 0;
            a.sleepingUntil = 0;
            a.seat = null;
            if (a.bed != null) OCCUPIED_BEDS.remove(a.bed.head());
            a.bed = null;
            a.standing = false;
            a.active = true;
            a.rallyUntil = until;
            a.rallyX = rx;
            a.rallyY = ry;
            a.rallyZ = rz;
            a.rallyFaceYaw = faceYaw;
            a.rallySlotRank = i;
            a.rallySlotTotal = total;
            a.tacticalState = CombatTactics.STATE_MOVE;
            a.lockedGoalX = a.lockedGoalZ = Double.NaN;
            resetCavalryState(a);
            if (a.away.start(a.x, a.z)) a.detour.reset();
            a.detour.reset();
        }
        return total;
    }

    /**
     * Dispatches all nearby armed/squad units to focus-attack ANY living entity regardless of faction.
     */
    static int dispatchAttackTarget(ClientLevel level, int targetEntityId, double tx, double ty, double tz, double maxRadius) {
        if (level == null || !WorldSystem.enabled || targetEntityId < 0) return 0;
        Minecraft mc = Minecraft.getInstance();
        String dim = level.dimension().location().toString();
        double px = mc.player != null ? mc.player.getX() : tx;
        double pz = mc.player != null ? mc.player.getZ() : tz;
        CrowdData.Emitter playerDistrict = JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, px, pz);
        CrowdData.Emitter targetDistrict = JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, tx, tz);
        double maxSq = maxRadius * maxRadius;
        double distDistrictSq = (maxRadius * 1.5) * (maxRadius * 1.5);

        int count = 0;
        long until = simulationTick + 1200L; // 60s sustained attack order
        for (Group g : GROUPS.values()) {
            CrowdData.Emitter src = g.source;
            if (src == null || !src.enabled || !dim.equals(src.dim)) continue;
            for (var entry : g.agents.entrySet()) {
                int idx = entry.getKey();
                Agent a = entry.getValue();
                if (a == null || a.hidden || !isDispatchableArmed(src, idx)) continue;
                double dTargetSq = (a.x - tx) * (a.x - tx) + (a.z - tz) * (a.z - tz);
                double dPlayerSq = (a.x - px) * (a.x - px) + (a.z - pz) * (a.z - pz);
                boolean inRange = dTargetSq <= maxSq || dPlayerSq <= maxSq;
                if (!inRange && (playerDistrict != null || targetDistrict != null)) {
                    CrowdData.Emitter unitDistrict = JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, a.x, a.z);
                    if (unitDistrict != null && (unitDistrict == playerDistrict || unitDistrict == targetDistrict)
                            && Math.min(dTargetSq, dPlayerSq) <= distDistrictSq) {
                        inRange = true;
                    }
                }
                if (!inRange) continue;
                a.rallyUntil = Long.MIN_VALUE;
                a.rallyX = a.rallyY = a.rallyZ = Double.NaN;
                resetCavalryState(a);
                a.sittingUntil = 0;
                a.sleepingUntil = 0;
                a.seat = null;
                if (a.bed != null) OCCUPIED_BEDS.remove(a.bed.head());
                a.bed = null;
                a.standing = false;
                a.active = true;
                a.commandedAttack = true;
                a.commandedTargetId = targetEntityId;
                a.aggroPlayer = targetEntityId;
                a.retaliateAggro = true;
                a.outsideSince = -1;
                a.aggroUntil = until;
                a.targetCommitUntil = until;
                a.tacticalState = CombatTactics.STATE_MOVE;
                a.lockedGoalX = a.lockedGoalZ = Double.NaN;
                a.lastTargetX = a.lastTargetZ = Double.NaN;
                if (a.away.start(a.x, a.z)) a.detour.reset();
                a.detour.reset();
                count++;
            }
        }
        if (count > 0) {
            activeCommandTargetId = targetEntityId;
            activeCommandUntil = until;
        }
        return count;
    }

    enum ShieldBlockResult { NONE, BLOCKED, AXE_BROKEN }

    /**
     * Attempts a frontal offhand-shield block for a melee shield-bearer and primes an immediate riposte
     * counterattack upon a successful parry.
     */
    static ShieldBlockResult tryShieldBlock(CrowdData.Emitter row, int index, int attackerId,
                                            double hitDirX, double hitDirZ, boolean axeBreak, boolean explosive) {
        if (row == null || explosive || !WorldSystem.ragdollCombat || !hasMeleeShield(row, index)) {
            return ShieldBlockResult.NONE;
        }
        var group = GROUPS.get(groupKey(row));
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || a.hidden || simulationTick < a.shieldDisabledUntil) return ShieldBlockResult.NONE;
        double curYaw = Double.isFinite(a.renderYaw) ? a.renderYaw : a.yaw;
        boolean inFront = CombatTactics.isFrontShieldArc(curYaw, hitDirX, hitDirZ);
        if (!inFront) {
            // Allow reflexive guard-turn only if already locked onto this attacker within close duel distance
            boolean reflexive = isAggroed(a, simulationTick) && a.aggroPlayer == attackerId
                    && (Math.sin(curYaw) * (-hitDirX) + Math.cos(curYaw) * (-hitDirZ)) >= -0.35;
            if (!reflexive) return ShieldBlockResult.NONE;
        }
        // Snap facing squarely into the blow so shield meets weapon/arrow cleanly
        if (hitDirX * hitDirX + hitDirZ * hitDirZ > 1e-6) {
            double toAttackerYaw = Math.atan2(-hitDirX, -hitDirZ);
            a.renderYaw = a.fromYaw = a.toYaw = CrowdFlow.rotate(curYaw, toAttackerYaw, 1.4);
            a.lookDuration = 0;
        }
        if (axeBreak) {
            a.shieldDisabledUntil = simulationTick + 80;
            a.shieldGuardUntil = Long.MIN_VALUE;
            a.counterAttackUntil = Long.MIN_VALUE;
            return ShieldBlockResult.AXE_BROKEN;
        }
        // Successful shield block: raise guard firmly & queue instant riposte counterattack!
        a.shieldGuardUntil = simulationTick + 26;
        a.counterTargetId = attackerId;
        a.counterAttackUntil = simulationTick + 20;
        a.attackCooldown = Math.min(a.attackCooldown, simulationTick + 4);
        if (attackerId >= 0) {
            a.aggroPlayer = attackerId;
            a.retaliateAggro = true;
            a.aggroUntil = Math.max(a.aggroUntil, simulationTick + 160);
        }
        return ShieldBlockResult.BLOCKED;
    }

    /** Snapshot of an engaged combat unit's live target lock for tool-held tactical overlay rendering. */
    record LockedTargetInfo(CrowdData.Emitter emitter, int index, double x, double y, double z,
                            int targetId, int roleCode, boolean shieldBlocking, boolean formation) {}

    /** Collects all living combat-locked squad/retaliating actors in the active client dimension. */
    static void collectLockedTargets(ClientLevel level, java.util.function.Consumer<LockedTargetInfo> out) {
        if (level == null || !WorldSystem.enabled || (!WorldSystem.ragdollCombat && !hasActiveCommand())) return;
        String dim = level.dimension().location().toString();
        for (Group g : GROUPS.values()) {
            CrowdData.Emitter src = g.source;
            if (src == null || !src.enabled || !dim.equals(src.dim)) continue;
            for (var entry : g.agents.entrySet()) {
                int idx = entry.getKey();
                Agent a = entry.getValue();
                if (a == null || a.hidden || !a.active || !a.retaliateAggro
                        || a.aggroPlayer < 0 || !isAggroed(a, simulationTick) || isRagdolled(src, idx)) continue;
                boolean isForm = assigned(g, idx) != null || CrowdRoster.formationMember(src, idx);
                int roleCode = a.lastTacticalRole;
                if (roleCode < 0) {
                    CrowdTeams.CombatRole cr = unitCombatRole(src, idx);
                    if (cr == CrowdTeams.CombatRole.RANGED) roleCode = -2;
                    else if (hasMeleeShield(src, idx)) roleCode = CombatTactics.ROLE_SHIELD_VANGUARD;
                    else roleCode = CombatTactics.ROLE_FRONT_PIN;
                }
                boolean shieldUp = hasMeleeShield(src, idx) && simulationTick <= a.shieldGuardUntil
                        && simulationTick >= a.shieldDisabledUntil;
                out.accept(new LockedTargetInfo(src, idx, a.renderX, renderY(a), a.renderZ,
                        a.aggroPlayer, roleCode, shieldUp, isForm));
            }
        }
    }

    static boolean isAimingGun(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || (!WorldSystem.ragdollCombat && !a.commandedAttack)) return false;
        if (!isHoldingGun(row, index)) return false;
        if (unitCombatRole(row, index) != CrowdTeams.CombatRole.RANGED) return false;
        if (simulationTick < a.reloadUntil) return false;
        return simulationTick <= a.aimUntil || isAggroed(a, simulationTick);
    }

    static boolean targetInRegionRange(CrowdData.Emitter row, double x, double z) {
        if (row == null || NodeGeometry.openBoundary(row)) return true;
        return PathBranches.insideTravelArea(row, x, z, -0.5);
    }

    static boolean isFiringGun(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || (!WorldSystem.ragdollCombat && !a.commandedAttack)) return false;
        return simulationTick <= a.swingUntil && gunCheckHook != null && gunCheckHook.hasGun(row, index);
    }

    static boolean isReloadingGun(CrowdData.Emitter row, int index) {
        if (row == null) return false;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || (!WorldSystem.ragdollCombat && !a.commandedAttack)) return false;
        return simulationTick < a.reloadUntil;
    }

    static long reloadRemainingTicks(CrowdData.Emitter row, int index) {
        if (row == null) return 0L;
        var group = groupOf(row);
        Agent a = group == null ? null : group.agents.get(index);
        if (a == null || (!WorldSystem.ragdollCombat && !a.commandedAttack)) return 0L;
        return simulationTick < a.reloadUntil ? Math.max(1L, a.reloadUntil - simulationTick) : 0L;
    }

    private static boolean isAggroed(Agent a, long tick) {
        return a != null && a.aggroUntil >= tick && (WorldSystem.ragdollCombat || a.commandedAttack);
    }

    private static boolean isRallied(Agent a, long tick) {
        return a != null && a.rallyUntil >= tick && Double.isFinite(a.rallyX) && Double.isFinite(a.rallyZ);
    }

    private static boolean isFormationAggroed(Group group, Formation team, long tick) {
        if (group == null || team == null) return false;
        for (int member : team.members) {
            if (isAggroed(group.agents.get(member), tick)) return true;
        }
        return false;
    }

    private static boolean isFormationRallied(Group group, Formation team, long tick) {
        if (group == null || team == null) return false;
        for (int member : team.members) {
            if (isRallied(group.agents.get(member), tick)) return true;
        }
        return false;
    }

    private CrowdNavigation(){}
    /** Releases local simulation state when the world system is switched off. */
    public static void clear() {
        activeCommandTargetId = -1;
        activeCommandUntil = Long.MIN_VALUE;
        hotspotTick = Long.MIN_VALUE;
        hotspotCount = 0;
        SPLIT_HOSTILE_IDS.clear();
        WantedTracker.CLIENT.clear();
        GROUPS.clear();
        GROUPS_BY_ROW.clear();
        LAYOUT_BOUNDS.clear();
        boundsRevision = Long.MIN_VALUE;
        FLAT_FRAC.clear();
        FLAT_INT.clear();
        flatRhCount = 0;
        OPEN_COLUMNS.clear();
        colOriginSet = false;
        CrowdGround.clear();
        CrowdBarrier.clear();
        CrowdDoors.clear();
        OCCUPIED_BEDS.clear();
        PointInfluence.clear();
        InvertedZones.clear();
        avoidPoints = false;
        PLAYER_DWELL.clear();
        dwellMode = 0;
        SPACING.clear();
        WALKERS.clear();
        SHOVE_CANDIDATES.clear();
        NEIGHBORS.clear();
        TARGET_ROSTERS.clear();
        rosterBuiltTick = Long.MIN_VALUE;
        CrowdFlow.clear();
        CrowdWater.clear();
        SableObstacles.CLIENT.clear();
        CreateObstacles.CLIENT.clear();
        geometryGroup = null;
        domain = null;
        world = null;
        simulationTick = 0;
        TICK_TARGETS.clear();
        frameTime = 0;
        SERVER_SNAPSHOTS.clear();
        cachedActiveCount = 0;
        cachedSpawnedCount = 0;
        if (ClientCrowdStore.spawnStateFile() == null) {
            SAVED_SPAWNS.clear();
            spawnStateFile = null;
        }
    }
    public static boolean hasActive(CrowdData.Emitter e){if(!WorldSystem.enabled)return false;Group g=groupOf(e);return g!=null&&g.activeCount>0;}
    public static boolean isActive(CrowdData.Emitter e,int index){
        if (!WorldSystem.enabled || !WorldSystem.activeEnabled) return false;
        Group group = groupOf(e);
        Agent actor = group == null ? null : group.agents.get(index);
        return actor != null && actor.active && (e.subLevel != null || WorldSystem.viewPrioritizedActivity()
                || WorldSystem.active(actor.renderX, actor.renderY, actor.renderZ));
    }
    static boolean activeAnimation(double x, double y, double z, CrowdData.Emitter emitter, CrowdSampler.Ghost ghost) {
        if (WorldSystem.serverComputeActive && ghost.move() > 0) return true;
        return emitter.subLevel == null && !WorldSystem.viewPrioritizedActivity()
                ? WorldSystem.active(x, y, z) : isActive(emitter, ghost.idx());
    }
    static double formationCadence(CrowdData.Emitter row, int index) {
        var group = groupOf(row);
        var actor = group == null ? null : group.agents.get(index);
        return actor == null ? 1 : actor.cadence;
    }

    static void animateWalk(net.minecraft.world.entity.WalkAnimationState legs, float speed, float smoothing,
                            CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        double sizeBoost = CrowdSizes.gaitMultiplier(row, ghost.idx());
        legs.update((float)Math.min(1, speed * formationCadence(row, ghost.idx()) * sizeBoost), smoothing);
    }

    static boolean grounded(CrowdData.Emitter emitter, int index) {
        Group group = groupOf(emitter);
        Agent actor = group == null ? null : group.agents.get(index);
        return actor == null || !actor.falling;
    }

    private static void beginTick(ClientLevel level) {
        if (world != level) {
            savePersistentState();
            String dimPrefix = level.dimension().location() + ":";
            Map<String, ServerGroupSnapshot> preserved = null;
            if (!SERVER_SNAPSHOTS.isEmpty()) {
                for (var entry : SERVER_SNAPSHOTS.entrySet()) {
                    if (entry.getKey().startsWith(dimPrefix)) {
                        if (preserved == null) preserved = new HashMap<>();
                        ServerGroupSnapshot s = entry.getValue();
                        preserved.put(entry.getKey(), new ServerGroupSnapshot(0L, s.totalCount(), s.worldDay(), s.alive(), s.deathSites()));
                    }
                }
            }
            clear();
            if (preserved != null) SERVER_SNAPSHOTS.putAll(preserved);
            world = level;
            serverSpawnGraceUntil = simulationTick + 50;
            CrowdDoors.clientDoorSync = (pos, open) -> {
                var mc = Minecraft.getInstance();
                var connection = mc.getConnection();
                if (connection != null && ForgePackets.hasClientChannel(LayoutPayloads.DoorToggle.TYPE)) {
                    ForgePackets.sendToServer(new LayoutPayloads.DoorToggle(pos, open));
                }
            };
        }
        if (WorldSystem.serverComputeActive != lastServerComputeActive) {
            lastServerComputeActive = WorldSystem.serverComputeActive;
            GROUPS.clear();
            GROUPS_BY_ROW.clear();
            if (lastServerComputeActive) serverSpawnGraceUntil = simulationTick + 50;
            else SERVER_SNAPSHOTS.clear();
        }
        ensureSpawnStateLoaded();
        // Server time packets can update the world's clock between planning and rendering.
        long tick = ++simulationTick;
        queryBudget = MAX_QUERIES_PER_TICK * WorldSystem.navigationBudget;
        initBudget = 32 * WorldSystem.navigationBudget;
        queriesLeft = queryBudget;
        initLeft = initBudget;
        passiveInitLeft = 2;
        targetsLeft = TARGETS_PER_TICK;
        routeSearchesLeft = 2 + WorldSystem.navigationBudget;
        FLAT_FRAC.clear();
        FLAT_INT.clear();
        flatRhCount = 0;
        OPEN_COLUMNS.clear();
        colOriginSet = false;
        CrowdGround.clear();
        CrowdBarrier.clear();
        SableObstacles.CLIENT.begin(level);
        SPACING.clear();
        WALKERS.clear();
        NEIGHBORS.clear();
        OCCUPIED_BEDS.clear();
        boolean localDoors = !WorldSystem.serverComputeActive;
        for (Group group : GROUPS.values()) {
            if (tick - group.seen > 2 || group.source == null || !group.source.enabled) continue;
            for (Agent actor : group.agents.values()) {
                if (actor.hidden || actor.remote || tick - actor.seen > 2) continue;
                if (actor.bed != null) OCCUPIED_BEDS.add(actor.bed.head());
                if (localDoors) CrowdDoors.keepOpenNearby(level, tick, actor.renderX, actor.renderY, actor.renderZ, actor.body.radius);
                if (actor.active) display(actor, tick / 20.0);
                if (!WorldSystem.serverComputeActive || WorldSystem.ragdollCombat) registerBody(actor);
            }
        }
        if (localDoors && tick % 10 == 0) CrowdDoors.autoClose(level, tick, pos -> isDoorOccupied(tick, pos));
        if (tick % 100 == 0) {
            if (GROUPS.values().removeIf(group -> tick - group.seen > 200 && !keepsSpawnState(group))) {
                GROUPS_BY_ROW.clear();
                for (Group g : GROUPS.values()) {
                    if (g.source != null) GROUPS_BY_ROW.put(g.source, g);
                }
            }
            for (Group group : GROUPS.values()) {
                group.agents.entrySet().removeIf(entry -> tick - entry.getValue().seen > 200
                        && !isSpawnPersistent(group, entry.getKey()));
            }
        }
        if (tick % 200 == 0) savePersistentState();
    }

    private static void updateDwell(long tick) {
        int mode = WorldSystem.activeEnabled && WorldSystem.avoidPlayers ? Integer.signum(WorldSystem.playerRadius) : 0;
        if (dwellMode != mode) PLAYER_DWELL.clear();
        dwellMode = mode;
        if (mode == 0) return;
        for (Player player : world.players()) {
            var old = PLAYER_DWELL.get(player.getId());
            if (old != null && old.revision == boundsRevision && containsPlayer(old.layout, player)) continue;
            LayoutBounds match = null;
            for (var layout : LAYOUT_BOUNDS) {
                if (!containsPlayer(layout, player)) continue;
                if (match == null) match = layout;
                if (old != null && groupKey(old.layout.row).equals(groupKey(layout.row))) {
                    match = layout;
                    break;
                }
            }
            if (match == null) PLAYER_DWELL.remove(player.getId());
            else PLAYER_DWELL.put(player.getId(), new Dwell(match, boundsRevision,
                    old != null && groupKey(old.layout.row).equals(groupKey(match.row)) ? old.since : tick));
        }
        if (tick % 100 == 0) PLAYER_DWELL.keySet().removeIf(id -> !(world.getEntity(id) instanceof Player));
    }

    private static boolean containsPlayer(LayoutBounds layout, Player player) {
        var frame = PLOT_FRAMES.get(layout.row);
        if (layout.row.subLevel != null && frame == null) return false;
        return layout.contains(frame == null ? player.position() : frame.toPlot(player.position()));
    }

    private static Vec3 playerPosition(Player player) {
        if (plotFrame == null) return player.position();
        return PLOT_PLAYERS.computeIfAbsent(player.getId(), ignored -> plotFrame.toPlot(player.position()));
    }

    static double dwellProgress(Minecraft mc) {
        if (mc.level != world || mc.player == null || !WorldSystem.enabled || !WorldSystem.activeEnabled
                || !WorldSystem.avoidPlayers || dwellMode == 0 || dwellMode != Integer.signum(WorldSystem.playerRadius)) return -1;
        var dwell = PLAYER_DWELL.get(mc.player.getId());
        if (dwell == null) return -1;
        long age = simulationTick - dwell.since;
        int duration = PlayerApproach.dwellTicks(dwellMode);
        return age > duration + 26 ? -1 : Math.min(1, age / (double)duration);
    }
    private static final Map<CrowdData.Emitter, Group> GROUPS_BY_ROW = new IdentityHashMap<>();

    private static String groupKey(CrowdData.Emitter emitter) {
        return emitter.dim + ":" + emitter.id;
    }

    /** Zero-allocation O(1) identity group lookup for per-frame render & animation hot paths. */
    private static Group groupOf(CrowdData.Emitter emitter) {
        if (emitter == null) return null;
        Group g = GROUPS_BY_ROW.get(emitter);
        if (g != null) return g;
        g = GROUPS.get(groupKey(emitter));
        if (g != null) GROUPS_BY_ROW.put(emitter, g);
        return g;
    }

    private static Group group(CrowdData.Emitter emitter) {
        Group g = GROUPS_BY_ROW.get(emitter);
        if (g != null) return g;
        g = GROUPS.computeIfAbsent(groupKey(emitter), ignored -> new Group());
        GROUPS_BY_ROW.put(emitter, g);
        return g;
    }
    static boolean terrainLoaded(ClientLevel level, double x, double z) {
        return level.getChunkSource().hasChunk((int)Math.floor(x) >> 4, (int)Math.floor(z) >> 4);
    }

    private static boolean loaded(double x, double z, double r) {
        return loaded(x - r, z - r, x + r, z + r);
    }

    private static boolean loaded(double minX, double minZ, double maxX, double maxZ) {
        var chunks = world.getChunkSource();
        int west = (int)Math.floor(minX) >> 4, east = (int)Math.floor(maxX) >> 4;
        int north = (int)Math.floor(minZ) >> 4, south = (int)Math.floor(maxZ) >> 4;
        for (int x = west; x <= east; x++) {
            for (int z = north; z <= south; z++) {
                if (!chunks.hasChunk(x, z)) return false;
            }
        }
        return true;
    }
    private static int remainingQueries(){
        if(geometryGroup==null)return queriesLeft;
        if(geometryGroup.queryTick!=simulationTick){geometryGroup.queryTick=simulationTick;geometryGroup.queryCount=0;geometryGroup.initializations=0;}
        return Math.min(queriesLeft,Math.max(0,Math.max(8,queryBudget/Math.max(1,sharingGroups))-geometryGroup.queryCount));
    }
    private static Iterable<VoxelShape> query(AABB box){
        if(remainingQueries()<=0)return null;
        queriesLeft--;
        if (geometryGroup != null) geometryGroup.queryCount++;
        var blocks = world.getBlockCollisions(null, box);
        var barriers = CrowdBarrier.envelopes(world, box);
        if (barriers.isEmpty()) return blocks;
        blocks.forEach(barriers::add);
        return barriers;
    }
    private static boolean covered(List<AABB> surfaces,double loX,double loZ,double hiX,double hiZ){
        List<Double> xs=new ArrayList<>();xs.add(loX);xs.add(hiX);
        for(AABB b:surfaces){if(b.minX>loX&&b.minX<hiX)xs.add(b.minX);if(b.maxX>loX&&b.maxX<hiX)xs.add(b.maxX);}
        Collections.sort(xs);
        for(int i=1;i<xs.size();i++){
            double left=xs.get(i-1),right=xs.get(i);if(right-left<1e-9)continue;double x=(left+right)*.5;
            List<AABB> bands=new ArrayList<>();for(AABB b:surfaces)if(b.minX<=x&&b.maxX>=x)bands.add(b);
            bands.sort(Comparator.comparingDouble(b->b.minZ));double end=loZ;
            for(AABB b:bands){if(b.maxZ<=end)continue;if(b.minZ>end+1e-8)break;end=Math.max(end,b.maxZ);}
            if(end<hiZ-1e-8)return false;
        }return true;
    }
    private static long packColumnKey(int x, int z, int feet, int top) {
        if (!colOriginSet) {
            colOriginX = x;
            colOriginZ = z;
            colOriginSet = true;
        }
        int dx = x - colOriginX;
        int dz = z - colOriginZ;
        int span = top - feet;
        if (dx < -131072 || dx > 131071 || dz < -131072 || dz > 131071
                || feet < -2048 || feet > 2047 || span < 0 || span > 63) {
            return Long.MIN_VALUE;
        }
        return (((long) (dx + 131072) & 0x3FFFFL) << 36)
                | (((long) (dz + 131072) & 0x3FFFFL) << 18)
                | (((long) (feet + 2048) & 0xFFFL) << 6)
                | ((long) span & 0x3FL);
    }

    private static int flatFootprintSlot(double r, double h) {
        long sig = Double.doubleToLongBits(r) * 31L + Double.doubleToLongBits(h);
        for (int i = 0; i < flatRhCount; i++) {
            if (FLAT_RH_KEYS[i] == sig) return i;
        }
        if (flatRhCount < FLAT_RH_KEYS.length) {
            int slot = flatRhCount++;
            FLAT_RH_KEYS[slot] = sig;
            return slot;
        }
        return -1;
    }

    private static boolean openColumn(int x, int z, int feet, int top) {
        long key = packColumnKey(x, z, feet, top);
        if (key != Long.MIN_VALUE && OPEN_COLUMNS.containsKey(key)) {
            return OPEN_COLUMNS.get(key);
        }
        var pos = new BlockPos.MutableBlockPos(x, feet - 1, z);
        if (!terrainLoaded(world, pos.getX(), pos.getZ())) {
            if (key != Long.MIN_VALUE) OPEN_COLUMNS.put(key, false);
            return false;
        }
        var support = world.getBlockState(pos);
        boolean safe = !support.getBlock().hasDynamicShape()
                && support.isCollisionShapeFullBlock(world, pos)
                && support.getFluidState().isEmpty()
                && !support.is(BlockTags.LEAVES)
                && !TerrainHazards.isHazardBlock(support);
        for (int y = feet; safe && y <= top; y++) {
            var state = world.getBlockState(pos.setY(y));
            safe = state.is(Blocks.AIR) || state.is(Blocks.CAVE_AIR) || state.is(Blocks.VOID_AIR);
        }
        if (key != Long.MIN_VALUE) OPEN_COLUMNS.put(key, safe);
        return safe;
    }

    private static boolean openTile(int x, int z, double y, double radius, double height) {
        int feet = (int)Math.floor(y);
        if (y != feet) return false;
        // Include the same adjacent cells a vanilla collision query can consult for oversized shapes.
        int margin = (int)Math.ceil(radius) + 1;
        int top = (int)Math.floor(y + height) + 1;
        for (int ix = x - margin; ix <= x + margin; ix++) {
            for (int iz = z - margin; iz <= z + margin; iz++) {
                if (!openColumn(ix, iz, feet, top)) return false;
            }
        }
        return true;
    }

    private static boolean tile(int x,int z,double y,double r,double h,boolean create){
        int iy = (int) Math.floor(y);
        long intKey = Long.MIN_VALUE;
        if (y == iy) {
            int rhSlot = flatFootprintSlot(r, h);
            if (rhSlot >= 0) {
                intKey = packColumnKey(x, z, iy, iy + rhSlot);
            }
        }
        TileKey fracKey = null;
        if (intKey != Long.MIN_VALUE) {
            if (FLAT_INT.containsKey(intKey)) return FLAT_INT.get(intKey);
        } else {
            fracKey = new TileKey(x, z, Double.doubleToLongBits(y), Double.doubleToLongBits(r), Double.doubleToLongBits(h));
            Boolean known = FLAT_FRAC.get(fracKey);
            if (known != null) return known;
        }
        if (!create) return false;
        if (openTile(x, z, y, r, h)) {
            if (intKey != Long.MIN_VALUE) FLAT_INT.put(intKey, true);
            else FLAT_FRAC.put(fracKey, true);
            return true;
        }
        if(remainingQueries()<2||!loaded(x+.5,z+.5,r+.5))return false;
        double lx=x-r,lz=z-r,hx=x+1+r,hz=z+1+r;
        Iterable<VoxelShape> body=query(new AABB(lx,y+.025,lz,hx,y+h,hz));if(body==null)return false;
        if(body.iterator().hasNext()){
            if (intKey != Long.MIN_VALUE) FLAT_INT.put(intKey, false);
            else FLAT_FRAC.put(fracKey, false);
            return false;
        }
        Iterable<VoxelShape> support=query(new AABB(lx,y-.03,lz,hx,y+.001,hz));if(support==null)return false;
        List<AABB> faces=new ArrayList<>();for(VoxelShape shape:support)for(AABB b:shape.toAabbs())if(Math.abs(b.maxY-y)<1e-7)faces.add(b);
        boolean safe=covered(faces,lx,lz,hx,hz) && !TerrainHazards.hasHazard(world, x + .5, y, z + .5, r + .5, h);
        if (intKey != Long.MIN_VALUE) FLAT_INT.put(intKey, safe);
        else FLAT_FRAC.put(fracKey, safe);
        return safe;
    }
    private static boolean flat(double x,double y,double z,double tx,double tz,double r,double h,boolean create){
        int lx=(int)Math.floor(Math.min(x,tx)),hx=(int)Math.floor(Math.max(x,tx)),lz=(int)Math.floor(Math.min(z,tz)),hz=(int)Math.floor(Math.max(z,tz));
        if(hx-lx>3||hz-lz>3)return false;
        for(int ix=lx;ix<=hx;ix++)for(int iz=lz;iz<=hz;iz++)if(!tile(ix,iz,y,r,h,create))return false;
        return true;
    }
    private static boolean corridor(double x,double y,double z,double tx,double tz,double r,double h){
        if(flat(x,y,z,tx,tz,r,h,false))return true;
        if(!loaded(x,z,r)||!loaded(tx,tz,r))return false;
        Iterable<VoxelShape> shapes=query(new AABB(Math.min(x,tx)-r,y+.025,Math.min(z,tz)-r,Math.max(x,tx)+r,y+h,Math.max(z,tz)+r));
        return shapes!=null&&!shapes.iterator().hasNext();
    }
    private static boolean clear(double x,double y,double z,double r,double h){
        return corridor(x,y,z,x,z,r,h);
    }

    private static AABB bodyBox(double x, double y, double z, double radius, double height) {
        return new AABB(x - radius, y + .025, z - radius, x + radius, y + height, z + radius);
    }

    private static UUID ownStructure() { return domain == null ? null : domain.subLevel; }

    private static boolean blockedByStructures(double x, double y, double z, double nx, double ny, double nz,
                                          double radius, double height) {
        boolean create = plotFrame == null && CreateObstacles.CLIENT.hasNearbyStructures();
        boolean sable = SableObstacles.CLIENT.enabled();
        if (!create && !sable) return false;
        AABB body = bodyBox(x, y, z, radius, height);
        return create && CreateObstacles.CLIENT.blocks(body, nx - x, ny - y, nz - z)
                || sable && SableObstacles.CLIENT.blocks(ownStructure(), plotFrame, body, nx - x, ny - y, nz - z);
    }

    private static boolean canSteer(double x, double y, double z, double radius, double height) {
        if (WorldSystem.avoidBlocks || InvertedZones.nearby(domain, x, y, z, radius + 2.0)) return true;
        boolean create = plotFrame == null && CreateObstacles.CLIENT.hasNearbyStructures();
        boolean sable = SableObstacles.CLIENT.enabled();
        if (!create && !sable) return false;
        var range = bodyBox(x, y, z, radius, height).inflate(1);
        return create && CreateObstacles.CLIENT.nearby(range)
                || sable && SableObstacles.CLIENT.nearby(ownStructure(), plotFrame, range);
    }
    private static double landFloor(double x,double y,double z,double r,double h,boolean ground,double climb){
        if(!ground)return clear(x,y,z,r,h)?y:Double.NaN;
        if(!loaded(x,z,r))return Double.NaN;
        if(flat(x,y,z,x,z,r,h,false))return y;
        double best=Double.NEGATIVE_INFINITY;
        double drop=Math.max(1,climb);
        AABB probe=new AABB(x-r,y-drop-.05,z-r,x+r,y+climb+.01,z+r);
        Iterable<VoxelShape> shapes=query(probe);if(shapes==null)return Double.NaN;
        for(VoxelShape shape:shapes)for(AABB b:shape.toAabbs()){
            if (b.minY >= y + h - .001) continue;
            if(b.maxY<=y+climb+.001 && b.maxY>=y-drop-.001 && b.maxX>x-r && b.minX<x+r && b.maxZ>z-r && b.minZ<z+r)
                best=Math.max(best,b.maxY);
        }
        return Double.isFinite(best) && !LevelNavigation.isLeavesSupport(world, x, best, z, r)
                && !TerrainHazards.hasHazard(world, x, best, z, r, h)
                && (climb < 1.4 || !TerrainHazards.isFenceOrWallSupport(world, x, best, z, r))
                && clear(x, best, z, r, h) ? best : Double.NaN;
    }
    private static boolean hasGroundFilter(CrowdData.Emitter emitter) {
        return emitter != null && emitter.groundBlocks != null && !emitter.groundBlocks.isEmpty();
    }

    private static boolean groundAllowed(CrowdData.Emitter emitter, double x, double y, double z, double radius, boolean swimming) {
        if (!hasGroundFilter(emitter)) return true;
        return CrowdGround.allowed(world, geometryGroup.groundIds, emitter.groundMode == 1, x, y, z, radius, swimming);
    }

    private static double spawnHeight(double x, double y, double z, double radius, double height) {
        if (!PathBranches.inside(domain, x, z, radius) || remainingQueries() < 2) return Double.NaN;
        queriesLeft -= 2;
        geometryGroup.queryCount += 2;
        double floor = LevelNavigation.spawnFloor(world, domain, null, geometryGroup.groundIds,
                x, y, z, radius, height);
        if (!Double.isFinite(floor) && InfoPoints.isSpawn(domain)) {
            floor = LevelNavigation.findGroundDown(world, domain, geometryGroup.groundIds, x, y, z, radius, height, 64);
            if (!Double.isFinite(floor)) {
                CrowdData.Emitter dist = JurisdictionZones.independentSpawnDistrict(CrowdData.EMITTERS, domain);
                if (dist != null && dist.a != null && Double.isFinite(dist.a[1])) {
                    floor = LevelNavigation.spawnFloor(world, domain, null, geometryGroup.groundIds,
                            x, dist.a[1], z, radius, height);
                    if (!Double.isFinite(floor)) {
                        floor = LevelNavigation.findGroundDown(world, domain, geometryGroup.groundIds,
                                x, dist.a[1] + 4.0, z, radius, height, 32);
                    }
                }
            }
        }
        return Double.isFinite(floor) && !TerrainHazards.hasHazard(world, x, floor, z, radius, height)
                && !blockedByStructures(x, floor, z, x, floor, z, radius, height)
                && !InvertedZones.blocksSpawn(domain, x, floor, z, radius) ? floor : Double.NaN;
    }
    private static void append(Agent a,double x,double y,double z){if(a==null||(a.scratchCount+1)*3>SWEEP.length)return;int i=a.scratchCount++*3;SWEEP[i]=x;SWEEP[i+1]=y;SWEEP[i+2]=z;}
    private static boolean vertical(double x,double y,double z,double ny,double r,double h){
        Iterable<VoxelShape> shapes=query(new AABB(x-r,Math.min(y,ny)+.025,z-r,x+r,Math.max(y,ny)+h,z+r));
        return shapes!=null&&!shapes.iterator().hasNext();
    }

    private record LandSweep(List<AABB> boxes, double radius, double height) {
        static LandSweep load(double x, double y, double z, double tx, double tz, double radius, double height,
                              double climb, int steps) {
            double minX = Math.min(x, tx) - radius, minZ = Math.min(z, tz) - radius;
            double maxX = Math.max(x, tx) + radius, maxZ = Math.max(z, tz) + radius;
            if (!loaded(minX, minZ, maxX, maxZ)) return null;
            double minY = y - steps * Math.max(1, climb) - .05, maxY = y + steps * climb + height;
            var bounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
            Iterable<VoxelShape> shapes = query(bounds);
            if (shapes == null) return null;
            List<AABB> boxes = new ArrayList<>();
            for (VoxelShape shape : shapes) boxes.addAll(shape.toAabbs());
            return new LandSweep(boxes, radius, height);
        }

        double floor(double x, double y, double z, double climb) {
            double low = y - Math.max(1, climb) - .001, high = y + climb + .001;
            double top = Double.NEGATIVE_INFINITY;
            for (AABB box : boxes) {
                if (box.minY >= y + height - .001) continue;
                if (box.maxY >= low && box.maxY <= high && box.maxY > top
                        && box.maxX > x - radius && box.minX < x + radius
                        && box.maxZ > z - radius && box.minZ < z + radius) top = box.maxY;
            }
            return top;
        }

        boolean clear(double x, double z, double tx, double tz, double bottom, double top) {
            // Sweep the center against each expanded collision box, avoiding false hits at diagonal corners.
            for (AABB box : boxes) {
                if (box.maxY <= bottom + .025 || box.minY >= top + height) continue;
                double minX = box.minX - radius + 1e-7, maxX = box.maxX + radius - 1e-7;
                double minZ = box.minZ - radius + 1e-7, maxZ = box.maxZ + radius - 1e-7;
                if (PlannerDashes.clip(x, z, tx, tz, minX, minZ, maxX, maxZ) != null) return false;
            }
            return true;
        }
    }

    /** Produces a collision-checked continuous trajectory, including vertical step phases. */
    /** Produces a collision-checked continuous trajectory, opening doors/gates if they block an active step. */
    private static double traceOpeningDoors(double x, double y, double z, double tx, double tz, double r, double h,
                                            boolean ground, Agent capture, boolean avoiding) {
        double result = trace(x, y, z, tx, tz, r, h, ground, capture, avoiding);
        if (!Double.isFinite(result) && remainingQueries() > 0 && world != null && !Double.isFinite(CrowdWater.surface(world, x, y, z))) {
            BlockPos door = CrowdDoors.openableClosedInPath(world, x, y, z, r, h, tx, tz);
            if (door != null && CrowdDoors.tryOpen(world, simulationTick, door)) {
                FLAT_FRAC.clear();
                FLAT_INT.clear();
                flatRhCount = 0;
                OPEN_COLUMNS.clear();
                colOriginSet = false;
                result = trace(x, y, z, tx, tz, r, h, ground, capture, avoiding);
            }
        }
        return result;
    }

    private static boolean isDoorOccupied(long tick, BlockPos pos) {
        double cx = pos.getX() + .5, cz = pos.getZ() + .5;
        for (Group group : GROUPS.values()) {
            if (tick - group.seen > 4 || group.source == null || !group.source.enabled) continue;
            for (Agent actor : group.agents.values()) {
                if (actor.hidden || actor.remote || tick - actor.seen > 4) continue;
                if (Math.abs(actor.renderY - pos.getY()) > 2.2) continue;
                double dx = actor.renderX - cx, dz = actor.renderZ - cz;
                double reach = actor.body.radius + 1.05;
                if (dx * dx + dz * dz <= reach * reach) return true;
            }
        }
        return false;
    }

    private static double trace(double x,double y,double z,double tx,double tz,double r,double h,boolean ground,Agent capture){
        return trace(x, y, z, tx, tz, r, h, ground, capture, false);
    }

    private static double trace(double x,double y,double z,double tx,double tz,double r,double h,boolean ground,Agent capture,
                                boolean avoiding){
        SableObstacles.CLIENT.startSweep();
        ground |= hasGroundFilter(domain);
        if(capture!=null)capture.scratchCount=0;
        if (InvertedZones.blocksStep(domain, x, y, z, tx, tz, r)) return Double.NaN;
        if (avoidPoints && PointInfluence.blocks(domain, x, y, z, tx, tz, r)) return Double.NaN;
        int steps=Math.max(1,(int)Math.ceil(Math.hypot(tx-x,tz-z)/.10));if(steps>24)return Double.NaN;
        double ox=x,oz=z;append(capture,x,y,z);
        double water = CrowdWater.surface(world, x, y, z);
        if(ground && !Double.isFinite(water) && !Double.isFinite(CrowdWater.surface(world,tx,y,tz))
                && (domain==null||freeRouteActive||PathBranches.travelSegment(domain,x,z,tx,tz,r,avoiding)) && flat(x,y,z,tx,tz,r,h,true)){
            if (hasGroundFilter(domain)) {
                for (int i = 1; i <= steps; i++) {
                    double fraction = (double)i / steps;
                    if (!groundAllowed(domain, x + (tx - x) * fraction, y, z + (tz - z) * fraction, r, false)) {
                        return Double.NaN;
                    }
                }
            }
            if (blockedByStructures(x, y, z, tx, y, tz, r, h) || TerrainHazards.hasHazard(world, tx, y, tz, r, h)) return Double.NaN;
            append(capture,tx,y,tz);return y;
        }
        double climb = DiffuserData.climb(domain);
        LandSweep land = null;
        for(int i=1;i<=steps;i++){
            double nx=ox+(tx-ox)*i/steps,nz=oz+(tz-oz)*i/steps;
            if(domain!=null&&!freeRouteActive&&!PathBranches.travelSegment(domain,x,z,nx,nz,r,avoiding))return Double.NaN;
            double nextWater = CrowdWater.surface(world, nx, y, nz);
            boolean dry = ground && !Double.isFinite(water) && !Double.isFinite(nextWater);
            double ny;
            if (dry) {
                if (land == null) land = LandSweep.load(x, y, z, tx, tz, r, h, climb, steps - i + 1);
                if (land == null) return Double.NaN;
                ny = land.floor(nx, y, nz, climb);
                if (!Double.isFinite(ny)) return Double.NaN;
                if (LevelNavigation.isLeavesSupport(world, nx, ny, nz, r)
                        || (climb >= 1.4 && TerrainHazards.isFenceOrWallSupport(world, nx, ny, nz, r))
                        || TerrainHazards.hasHazard(world, nx, ny, nz, r, h)) return Double.NaN;
                double horizontalY = Math.max(y, ny);
                if (!land.clear(x, z, nx, nz, horizontalY, horizontalY)) return Double.NaN;
                if (ny > y && !land.clear(x, z, x, z, y, ny)
                        || ny < y && !land.clear(nx, nz, nx, nz, ny, y)) return Double.NaN;
            } else if (Double.isFinite(nextWater)) {
                double floatY = CrowdWater.floatingFeet(world, nx, nz, nextWater, h);
                if (clear(nx, floatY, nz, r, h)) {
                    ny = floatY;
                } else {
                    double bankRef = Double.isFinite(water) ? Math.max(y, water - 0.15) : Math.max(y, nextWater);
                    double shore = landFloor(nx, bankRef, nz, r, h, ground, Math.max(climb, 0.75));
                    if (Double.isFinite(shore)) {
                        ny = shore;
                    } else {
                        double skimY = Math.min(nextWater + 0.15, Math.max(y, nextWater - 0.15));
                        if (clear(nx, skimY, nz, r, h)) ny = skimY;
                        else return Double.NaN;
                    }
                }
                if (TerrainHazards.hasHazard(world, nx, ny, nz, r, h)) return Double.NaN;
            } else {
                double reference = Double.isFinite(water) ? Math.max(y, water - 0.15) : y;
                double effClimb = Double.isFinite(water) ? Math.max(climb, 0.75) : climb;
                ny = landFloor(nx, reference, nz, r, h, ground, effClimb);
                if (!Double.isFinite(ny)) return Double.NaN;
            }
            if (!dry) land = null;
            if ((!freeRouteActive || PathBranches.inside(domain, nx, nz, r))
                    && !groundAllowed(domain, nx, ny, nz, r, Double.isFinite(nextWater))) return Double.NaN;
            double upper = Math.max(y, ny);
            if (ny > y && blockedByStructures(x, y, z, x, ny, z, r, h)
                    || blockedByStructures(x, upper, z, nx, upper, nz, r, h)
                    || ny < y && blockedByStructures(nx, y, nz, nx, ny, nz, r, h)) return Double.NaN;
            if(Math.abs(ny-y)>1e-6){
                if(!dry && (!vertical(ny>y?x:nx,y,ny>y?z:nz,ny,r,h)||!corridor(x,Math.max(y,ny),z,nx,nz,r,h)))return Double.NaN;
                if(ny>y)append(capture,x,ny,z);else append(capture,nx,y,nz);
            }
            append(capture,nx,ny,nz);x=nx;y=ny;z=nz;water=nextWater;
        }return y;
    }
    private static double radius(CrowdSampler.Ghost g){return radius(domain, g);}
    private static double radius(CrowdData.Emitter row, CrowdSampler.Ghost g){
        float size = CrowdSizes.renderedSize(g, row);
        double base = Math.max(.18, Math.min(1.2, .30 * size / 1.875));
        return row == null ? base : TerrainHazards.mountRadius(CrowdRoster.mount(row, g.idx()), base);
    }
    private static double height(CrowdSampler.Ghost g){return height(domain, g);}
    private static double height(CrowdData.Emitter row, CrowdSampler.Ghost g){
        float size = CrowdSizes.renderedSize(g, row);
        double base = Math.max(.4, Math.min(6, size));
        return row == null ? base : TerrainHazards.mountHeight(CrowdRoster.mount(row, g.idx()), base);
    }
    private static double muzzleY(CrowdData.Emitter row, int index, double y) {
        return y + 1.48 + (row == null ? 0.0 : TerrainHazards.mountRiderYOffset(CrowdRoster.mount(row, index)));
    }
    private static Agent agent(Group group,CrowdSampler.Ghost ghost,boolean ground,boolean active){
        Agent a=group.agents.get(ghost.idx());
        if(a!=null)return a;
        boolean delayed = group.delayedArrivals.get(ghost.idx()) || CrowdPresence.deferNaturalVisibility();
        long now=simulationTick;
        remainingQueries(); // Initialize the group's per-tick counters before checking the spawn quota.
        if(group.failedUntil.getOrDefault(ghost.idx(),Long.MIN_VALUE)>now || initLeft<=0 || (!active&&passiveInitLeft<=0) || group.initializations>=Math.max(1,initBudget/sharingGroups))return null;
        double seedX = ghost.x(), seedY = ghost.y(), seedZ = ghost.z();
        double r=radius(ghost),h=height(ghost);
        var spawn = SpawnPoints.assignment(domain, ghost.idx());
        if (delayed && !CrowdPresence.outsideSpawnView(seedX, seedY, seedZ, ghost.size(), plotFrame)) {
            // #5: Never pop in inside player camera view; for non-fixed-spawn walkers try alternate off-camera seeds inside layout
            boolean foundOffCamera = false;
            if (spawn == null) {
                for (int attempt = 1; attempt <= 6; attempt++) {
                    double[] alt = PathBranches.spawn(domain, ghost.idx() + 997 * attempt + (int) (now / 20), r);
                    if (alt == null) continue;
                    double ay = (domain.isLine() || InfoPoints.isSpawn(domain)) ? alt[1] : LayoutSurface.height(domain, alt[0], alt[2]);
                    if (!Double.isFinite(ay) || InvertedZones.blocksSpawn(domain, alt[0], ay, alt[2], r)) continue;
                    if (CrowdPresence.outsideSpawnView(alt[0], ay, alt[2], ghost.size(), plotFrame)) {
                        seedX = alt[0];
                        seedY = ay;
                        seedZ = alt[2];
                        foundOffCamera = true;
                        break;
                    }
                }
            }
            if (!foundOffCamera) return null;
        }
        initLeft--;if(!active)passiveInitLeft--;group.initializations++;
        var saved = restoredActor(group, domain, ghost.idx(), spawn);
        if (saved != null && !InvertedZones.blocksSpawn(domain, saved.x, saved.y, saved.z, r)) {
            if (!loaded(saved.x, saved.z, r)) return null;
            double sy = spawnHeight(saved.x, saved.y, saved.z, r, h);
            boolean mustGround = domain.ground || InfoPoints.isSpawn(domain);
            if (!Double.isFinite(sy) && mustGround) {
                sy = LevelNavigation.findGroundDown(world, domain, geometryGroup.groundIds, saved.x, saved.y + 1.0, saved.z, r, h, 10);
            }
            if (!Double.isFinite(sy) && !mustGround) sy = saved.y;
            if (!Double.isFinite(sy)) {
                consumeSavedActor(group, ghost.idx());
            } else {
            var body = new CrowdSpacing.Body(((long)domain.id.hashCode() << 32) ^ ghost.idx());
            body.radius = r;
            body.height = h;
            a = new Agent();
            a.owner = group;
            a.body = body;
            a.interactionStyle = CrowdPace.style(ghost.idx());
            a.floating = Double.isFinite(CrowdWater.surface(world, saved.x, sy, saved.z));
            a.x = a.fx = saved.x;
            a.y = a.fy = sy;
            a.z = a.fz = saved.z;
            a.yaw = a.renderYaw = a.fromYaw = a.toYaw = saved.yaw;
            a.flow = PathBranches.create(domain, ghost.idx());
            PathBranches.attach(domain, a.flow, saved.x, sy, saved.z);
            a.flow.heading = saved.yaw;
            a.waypointIndex = Math.max(0, Math.min(spawn.waypoints().isEmpty() ? 0 : spawn.waypoints().size() - 1, saved.wpIdx));
            a.waypointDir = saved.wpDir < 0 ? -1 : 1;
            a.freeRoute = spawn.mode() == InfoPoints.SpawnMode.ROUTE && !spawn.waypoints().isEmpty();
            a.turnSide = (ghost.idx() & 1) == 0 ? 1 : -1;
            group.agents.put(ghost.idx(), a);
            consumeSavedActor(group, ghost.idx());
            return a;
            }
        }
        double[] projected = spawn != null ? new double[]{seedX, seedZ}
                : PathBranches.project(domain, seedX, seedZ, r);
        if(projected==null){group.failedUntil.put(ghost.idx(),now+40);return null;}
        if (spawn == null && InvertedZones.blocksSpawn(domain, projected[0], seedY, projected[1], r)) {
            double[] escaped = InvertedZones.escapePoint(domain, projected[0], seedY, projected[1], r);
            if (PathBranches.inside(domain, escaped[0], escaped[1], r)) projected = escaped;
        }
        double x=projected[0],z=projected[1],y=spawnHeight(x,seedY,z,r,h);
        var body = new CrowdSpacing.Body(((long)domain.id.hashCode() << 32) ^ ghost.idx());
        body.radius = r;
        body.height = h;
        if (Double.isFinite(y) && (!outsideAttractionRing(x, y, z) || !SPACING.canPlace(body, x, y, z, NEIGHBORS))) y = Double.NaN;
        if (!Double.isFinite(y)) {
            // Give new actors a free slot without relaxing their area's swept body checks.
            int rings = active ? 5 : 2;
            double increment = Math.max(.35, r);
            double phase = ghost.idx() * 2.3999632297;
            boolean viewLimited = false;
            outer: for (int ring = 1; ring <= rings; ring++) {
                for (int j = 0; j < 8; j++) {
                    double angle = phase + j * Math.PI / 4;
                    double xx = x + ring * increment * Math.cos(angle);
                    double zz = z + ring * increment * Math.sin(angle);
                    if (!outsideAttractionRing(xx, seedY, zz) || !SPACING.canPlace(body, xx, seedY, zz, NEIGHBORS)) continue;
                    double yy = spawnHeight(xx, seedY, zz, r, h);
                    if (Double.isFinite(yy) && outsideAttractionRing(xx, yy, zz) && SPACING.canPlace(body, xx, yy, zz, NEIGHBORS)) {
                        if (delayed && !CrowdPresence.outsideSpawnView(xx, yy, zz, ghost.size(), plotFrame)) {
                            viewLimited = true;
                            if (remainingQueries() == 0) break outer;
                            continue;
                        }
                        x=xx;z=zz;y=yy;
                        break outer;
                    }
                    if (remainingQueries() == 0) break outer;
                }
            }
            if (!Double.isFinite(y) && viewLimited) return null;
        }
        if(!Double.isFinite(y)){
            group.failedUntil.put(ghost.idx(),now+(remainingQueries()==0?2:active?8:40)+(ghost.idx()&7));
            return null;
        }
        if (delayed && !CrowdPresence.outsideSpawnView(x, y, z, ghost.size(), plotFrame)) return null;
        group.delayedArrivals.clear(ghost.idx());
        group.failedUntil.remove(ghost.idx());
        a=new Agent();
        a.owner = group;
        a.body = body;
        a.interactionStyle = CrowdPace.style(ghost.idx());
        a.floating = Double.isFinite(CrowdWater.surface(world, x, y, z));
        a.x=x;a.y=y;a.z=z;a.yaw=ghost.yaw();a.flow=PathBranches.create(domain,ghost.idx());PathBranches.attach(domain,a.flow,x,y,z);
        if (spawn != null) {
            a.yaw = a.flow.heading = spawn.yaw();
            a.waypointIndex = 0;
            a.waypointDir = 1;
        } else {
            a.yaw=a.flow.heading;
        }
        a.turnSide=(ghost.idx()&1)==0?1:-1;group.agents.put(ghost.idx(),a);return a;
    }
    static int activeCalculatedCount() {
        return WorldSystem.enabled ? cachedActiveCount : 0;
    }

    static int totalSpawnedCount() {
        return WorldSystem.enabled ? cachedSpawnedCount : 0;
    }

    /** Plans movement once per client game tick. The renderer only interpolates these trajectories. */
    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        boolean inReplay = ServerCrowdCompute.isReplayServer(mc.getSingleplayerServer());
        if (!inReplay) LayoutPayloads.ClientOps.updateInfluence(mc, simulationTick);
        if (!WorldSystem.enabled || mc.level == null || mc.player == null) {
            cachedActiveCount = 0;
            cachedSpawnedCount = 0;
            return;
        }
        if (mc.isPaused()) {
            if (!inReplay) {
                cachedActiveCount = 0;
                cachedSpawnedCount = 0;
            }
            return;
        }
        long perfStart = System.nanoTime();
        beginTick(mc.level);
        if (WorldSystem.ragdollCombat && !WorldSystem.serverComputeActive) {
            if ((simulationTick & 7L) == 0L) {
                WantedTracker.CLIENT.prune(simulationTick);
                if (mc.player != null && (!mc.player.isAlive() || mc.player.isSpectator())) {
                    WantedTracker.CLIENT.clearTarget(mc.player.getId());
                }
            }
            if ((simulationTick % 5L) == 0L) {
                sampleClientWantedSight(mc);
            }
        }
        cameraActivity = WorldSystem.activeEnabled && WorldSystem.viewPrioritizedActivity() && CrowdPresence.hasActivityView(mc.level);
        long tick = simulationTick;
        double time = tick / 20.0;
        Vec3 camera = mc.gameRenderer.getMainCamera().isInitialized()
                ? mc.gameRenderer.getMainCamera().getPosition() : mc.player.getEyePosition();
        CreateObstacles.CLIENT.begin(mc.level, camera, simulationTick, WorldSystem.activeRadius, WorldSystem.isCompatDisabled("create"));
        refreshBounds(mc.level);
        PointInfluence.refresh(mc.level, boundsRevision);
        InvertedZones.refresh(mc.level, boundsRevision);
        PLOT_FRAMES.clear();
        for (var bounds : LAYOUT_BOUNDS) {
            var frame = SablePlots.frame(world, bounds.row, false);
            if (frame != null) PLOT_FRAMES.put(bounds.row, frame);
        }
        updateDwell(tick);
        int groups = LAYOUT_BOUNDS.size();
        int first = groups == 0 ? 0 : Math.floorMod(tick, groups);
        ACTIVE_LAYOUTS.clear();
        PASSIVE_LAYOUTS.clear();
        for (int i = 0; i < groups; i++) {
            LayoutBounds bounds = LAYOUT_BOUNDS.get((first + i) % groups);
            var frame = PLOT_FRAMES.get(bounds.row);
            if (bounds.row.subLevel != null && frame == null) continue;
            boolean active = WorldSystem.activeEnabled && (cameraActivity ? activeLayoutInView(bounds, frame, tick)
                    : bounds.reachesActiveArea(frame == null ? mc.player.position() : frame.toPlot(mc.player.position())));
            if (!active && !(WorldSystem.serverComputeActive
                    && SERVER_SNAPSHOTS.containsKey(groupKey(bounds.row)))
                    && !inRange(bounds, frame == null ? camera : frame.toPlot(camera))) {
                // #5: Never abruptly vanish a layout's visible walkers while player is looking at them
                if (!(CrowdPresence.deferNaturalVisibility() && CrowdPresence.hasVisible(bounds.row)
                        && inRetireRange(bounds, frame == null ? camera : frame.toPlot(camera)))) {
                    continue;
                }
            }
            (active ? ACTIVE_LAYOUTS : PASSIVE_LAYOUTS).add(bounds);
        }
        // Passive layouts may initialize actors with leftover queries, but do not take an active share.
        sharingGroups = Math.max(1, ACTIVE_LAYOUTS.size());
        try {
            for (var layout : ACTIVE_LAYOUTS) planLayout(layout.row, camera, tick, time);
            for (var layout : PASSIVE_LAYOUTS) planLayout(layout.row, camera, tick, time);
        } finally {
            ACTIVE_LAYOUTS.clear();
            PASSIVE_LAYOUTS.clear();
            TICK_TARGETS.clear();
            geometryGroup = null;
            domain = null;
            plotFrame = null;
            PLOT_PLAYERS.clear();
            PLOT_FRAMES.clear();
            int act = 0, spn = 0;
            for (Group g : GROUPS.values()) {
                if (tick - g.seen > 2 || g.source == null || !g.source.enabled) continue;
                act += g.activeCount;
                for (Agent a : g.agents.values()) {
                    if (a != null && !a.hidden) spn++;
                }
            }
            cachedActiveCount = act;
            cachedSpawnedCount = spn;
            if (perfTickHook != null) perfTickHook.accept(System.nanoTime() - perfStart);
        }
    }

    private static boolean activeLayoutInView(LayoutBounds bounds, SablePlots.Frame frame, long tick) {
        var group = GROUPS.get(groupKey(bounds.row));
        if (group != null && tick <= group.activityViewUntil) return true;
        double spread = bounds.row.isLine() ? bounds.row.width * .5 + PathBranches.shoulderWidth(bounds.row) : 0;
        var box = new AABB(bounds.minX - spread, bounds.minY - 2, bounds.minZ - spread,
                bounds.maxX + spread, bounds.maxY + 4, bounds.maxZ + spread);
        return CrowdPresence.inActivityView(box, frame, WorldSystem.activeRadius * .09, true);
    }

    private static void planLayout(CrowdData.Emitter emitter, Vec3 camera, long tick, double time) {
        Group group = group(emitter);
        if (group.plannedTick == tick) return;
        group.plannedTick = tick;
        group.planned.clear();
        group.remote.clear();
        prepareGeometry(group, emitter);
        group.seen = tick;
        if (group.source != null && group.source != emitter) {
            serverSpawnGraceUntil = Math.max(serverSpawnGraceUntil, tick + 15);
            group.sampledCount = -1;
        }
        group.source = emitter;
        group.allocationRevision = WorldSystem.allocationRevision();
        plotFrame = PLOT_FRAMES.get(emitter);
        PLOT_PLAYERS.clear();
        TICK_TARGETS.clear();
        Vec3 localCamera = plotFrame == null ? camera : plotFrame.toPlot(camera);
        if (WorldSystem.serverComputeActive) {
            String key = groupKey(emitter);
            ServerGroupSnapshot snap = SERVER_SNAPSHOTS.get(key);
            domain = emitter;
            geometryGroup = group;
            group.activeCount = 0;
            if (snap != null && tick - snap.clientTick() <= 40) {
                planFromServerSnapshot(emitter, group, localCamera, time, tick, snap, TICK_TARGETS);
                group.planned.addAll(TICK_TARGETS);
            } else {
                if (snap != null) SERVER_SNAPSHOTS.remove(key);
                group.agents.clear();
                group.targets.clear();
                group.retiring.clear();
                group.delayedArrivals.clear();
                group.sampledCount = -1;
                CrowdPresence.clearEmitter(emitter);
            }
            return;
        }
        collect(emitter, group, localCamera, TICK_TARGETS);
        if (!TICK_TARGETS.isEmpty()) plan(emitter, group, time, TICK_TARGETS);
        group.planned.addAll(TICK_TARGETS);
    }

    static void beginFrame(float partial) {
        frameTime = (simulationTick + Compat1201.clamp((double)partial, 0, 1)) / 20.0;
    }

    public static void sample(CrowdData.Emitter emitter, double rendererTime, List<CrowdSampler.Ghost> out) {
        if (!WorldSystem.enabled || world != Minecraft.getInstance().level || world == null) return;
        Group group = GROUPS.get(groupKey(emitter));
        if (group != null && group.source == emitter && group.plannedTick == simulationTick) {
            if (!WorldSystem.serverComputeActive) {
                out.addAll(group.planned);
                return;
            }
            for (var ghost : group.planned) {
                var actor = group.agents.get(ghost.idx());
                if (actor == null || actor.externalSample == null || actor.remote || !actor.active) {
                    out.add(ghost);
                    continue;
                }
                if (frameTime > actor.clock) display(actor, frameTime);
                out.add(pose(actor, ghost));
            }
        }
    }

    private static void prepareGeometry(Group group, CrowdData.Emitter emitter) {
        long revision = WorldSystem.allocationRevision();
        if (group.geometryRevision == revision && group.geometrySource == emitter) return;
        group.geometryRevision = revision;
        group.geometrySource = emitter;
        long signature = PathBranches.signature(emitter);
        long spawnSignature = SpawnPoints.signature(emitter);
        if (spawnSignature != 0) signature = signature * 31 + spawnSignature;
        int formationCount = CrowdRoster.formationCount(emitter);
        var settings = CrowdTeams.of(emitter).stream().map(CrowdTeams.Team::movement).toList();
        if (!settings.isEmpty()) signature = signature * 31 + Double.doubleToLongBits(emitter.spacing);
        // Include mount specs in geometry signature so equipping/changing mounts rebuilds formation radii & gaps cleanly!
        for (var range : CrowdRoster.teams(emitter)) {
            if (range.team() != null && range.team().mount() != null) {
                signature = signature * 31 + Objects.hashCode(range.team().mount());
            }
        }
        boolean usesObjects = !AppearanceModes.isWhite(emitter) && settings.stream().anyMatch(CrowdTeams.Team::byObject);
        var weights = !usesObjects || emitter.mobs == null ? List.<ObjectWeight>of() : emitter.mobs.stream()
                .map(row -> new ObjectWeight(row.id, row.nbt, row.weight)).toList();
        if (group.shapeSignature != signature || !Objects.equals(group.groundFilter, emitter.groundBlocks)
                || group.groundMode != emitter.groundMode || !group.teamSettings.equals(settings)
                || group.objectTeamsActive != usesObjects || group.rosterFormationCount != formationCount
                || !group.objectWeights.equals(weights)) {
            snapshotGroupSpawnState(group);
            group.targets.clear();
            group.retiring.clear();
            group.delayedArrivals.clear();
            group.agents.clear();
            group.failedUntil.clear();
            group.sampledCount = -1;
            group.seededCount = 0;
            group.shapeSignature = signature;
            group.groundFilter = emitter.groundBlocks == null ? null : new ArrayList<>(emitter.groundBlocks);
            group.groundIds = group.groundFilter == null ? Set.of() : new HashSet<>(group.groundFilter);
            group.groundMode = emitter.groundMode;
            group.objectTeamsActive = usesObjects;
            group.rosterFormationCount = formationCount;
            group.objectWeights = weights;
            group.pathLength = emitter.isLine() ? NodeGeometry.pathLength(emitter) : 0;
            group.pathLoop = emitter.isLine() && NodeGeometry.closed(emitter);
            configureFormations(emitter, group, settings);
            group.minimumY = Math.min(emitter.a[1], emitter.b[1]);
            group.maximumY = Math.max(emitter.a[1], emitter.b[1]);
            if (emitter.polygon != null) {
                for (var node : emitter.polygon) {
                    group.minimumY = Math.min(group.minimumY, node[1]);
                    group.maximumY = Math.max(group.maximumY, node[1]);
                }
            }
        }
        CrowdFlow.prepare(emitter);
    }

    private static double formationGap(CrowdData.Emitter row, Formation team, double radius) {
        return CrowdTeams.gapFor(row.spacing, team.configuredSpacing, radius);
    }

    private static void configureFormations(CrowdData.Emitter row, Group group, List<CrowdTeams.Team> settings) {
        group.teamSettings = settings;
        group.formations.clear();
        group.teamIndex = new Formation[0];
        group.teamSlot = new byte[0];
        for (var range : CrowdRoster.teams(row)) {
            var team = range.team();
            if (team.mode() == CrowdTeams.Mode.WANDER) continue;
            if (!team.byObject()) {
                addFormations(row, group, team.mode(), team.spacing(), team.mount(), memberIndices(range.first(), range.end() - range.first()));
                continue;
            }
            int size = team.sizePerCopy();
            double radius = TerrainHazards.mountRadius(team.mount(), NodeGeometry.bodyRadius(row));
            double gap = CrowdTeams.gapFor(row.spacing, team.spacing(), radius);
            double lateral = NodeGeometry.laneRoom(row, radius) / gap;
            var pattern = row.isLine() ? CrowdTeams.fittedPattern(team.mode(), size, lateral) : CrowdTeams.pattern(team.mode(), size);
            for (int first = range.first(); first + size <= range.end(); first += size) {
                addFormation(group, pattern, team.spacing(), memberIndices(first, size));
            }
        }
        for (var team : group.formations) team.priority = ((long)row.id.hashCode() << 32) | team.first;
        group.areaOrigins = row.isLine() ? List.of()
                : CrowdTeams.spreadArea(row, group.formations.size(), NodeGeometry.bodyRadius(row));
    }

    private static int[] memberIndices(int first, int count) {
        int[] indices = new int[count];
        for (int i = 0; i < count; i++) indices[i] = first + i;
        return indices;
    }

    private static void addFormations(CrowdData.Emitter row, Group group, CrowdTeams.Mode requested, Double configuredSpacing,
                                      CrowdTeams.Mount mount, int[] indices) {
        double radius = TerrainHazards.mountRadius(mount, NodeGeometry.bodyRadius(row));
        double gap = CrowdTeams.gapFor(row.spacing, configuredSpacing, radius);
        double lateral = row.isLine() ? NodeGeometry.laneRoom(row, radius) / gap : Double.POSITIVE_INFINITY;
        double axial = row.isLine() ? Math.max(0, group.pathLength * .44 - .15) / gap : Double.POSITIVE_INFINITY;
        for (int offset = 0; offset < indices.length;) {
            int remaining = indices.length - offset;
            var mode = requested;
            int size = row.isLine() ? CrowdTeams.fit(mode, remaining, lateral, axial) : Math.min(remaining, CrowdTeams.MAX_MEMBERS);
            if (row.isLine() && size == 1 && remaining > 1) {
                mode = CrowdTeams.Mode.COLUMN;
                size = CrowdTeams.fit(mode, remaining, lateral, axial);
            }
            int minShape = mode == CrowdTeams.Mode.DIAMOND ? 4 : mode == CrowdTeams.Mode.WEDGE ? 3 : 2;
            if (row.isLine() && remaining == size + 1 && size > minShape) {
                int smaller = CrowdTeams.fit(mode, size - 1, lateral, axial);
                if (smaller >= minShape) size = smaller;
            }
            addFormation(group, CrowdTeams.pattern(mode, size), configuredSpacing, Arrays.copyOfRange(indices, offset, offset + size));
            offset += size;
        }
    }

    private static void addFormation(Group group, CrowdTeams.Pattern pattern, Double configuredSpacing, int[] indices) {
        int end = indices[indices.length - 1] + 1;
        if (end > group.teamIndex.length) {
            int capacity = Math.max(end, Math.max(16, group.teamIndex.length * 2));
            group.teamIndex = Arrays.copyOf(group.teamIndex, capacity);
            group.teamSlot = Arrays.copyOf(group.teamSlot, capacity);
        }
        var formation = new Formation(indices, pattern, group.formations.size(), configuredSpacing);
        group.formations.add(formation);
        for (int i = 0; i < indices.length; i++) {
            group.teamIndex[indices[i]] = formation;
            group.teamSlot[indices[i]] = (byte)i;
        }
    }

    private static Formation assigned(Group group, int index) {
        return index >= 0 && index < group.teamIndex.length ? group.teamIndex[index] : null;
    }

    private static void refreshBounds(ClientLevel level) {
        long revision = WorldSystem.allocationRevision();
        if (boundsRevision == revision) return;
        boundsRevision = revision;
        LAYOUT_BOUNDS.clear();
        String dimension = level.dimension().location().toString();
        for (var row : CrowdData.EMITTERS) {
            if (row == null || !row.enabled || CrowdRoster.requested(row) <= 0 || NodeGeometry.openBoundary(row)
                    || row.dim != null && !row.dim.isBlank() && !dimension.equals(row.dim)) continue;
            if (row.isLine() && (row.path == null || row.path.size() < 2)) continue;
            if (row.subLevel != null && !DiffuserData.isDiffuser(row)) continue;
            if (row.subLevel == null && !SablePlots.validSpace(level, row, null)) continue;
            double minX, minY, minZ, maxX, maxY, maxZ, margin = 0;
            boolean unboundedY = false;
            if (DiffuserData.isDiffuser(row)) {
                double x = row.a[0], y = row.a[1], z = row.a[2], r = row.diffuserRadius;
                minX = x - r; maxX = x + r; minY = y; maxY = y; minZ = z - r; maxZ = z + r;
                unboundedY = true;
            } else if (InfoPoints.isSpawn(row)) {
                double[] b = JurisdictionZones.freeSpawnBounds(CrowdData.EMITTERS, row);
                double y = row.a[1];
                minX = b[0]; maxX = b[2]; minY = y; maxY = y; minZ = b[1]; maxZ = b[3];
                unboundedY = true;
            } else {
                minX = Math.min(row.a[0], row.b[0]); maxX = Math.max(row.a[0], row.b[0]);
                minY = Math.min(row.a[1], row.b[1]); maxY = Math.max(row.a[1], row.b[1]);
                minZ = Math.min(row.a[2], row.b[2]); maxZ = Math.max(row.a[2], row.b[2]);
                if (row.isLine()) margin = Math.max(margin, row.width * .5);
                for (var road : PathBranches.roads(row)) {
                    if (road.isLine()) margin = Math.max(margin, road.width * .5);
                    var points = road.isLine() ? road.path : road.polygon;
                    if (points == null) continue;
                    for (var point : points) {
                        minX = Math.min(minX, point[0]); maxX = Math.max(maxX, point[0]);
                        minY = Math.min(minY, point[1]); maxY = Math.max(maxY, point[1]);
                        minZ = Math.min(minZ, point[2]); maxZ = Math.max(maxZ, point[2]);
                    }
                }
            }
            var bridge = JurisdictionZones.bridgeDistrict(CrowdData.EMITTERS, row);
            if (bridge != null && bridge.polygon != null && bridge.polygon.size() >= 3) {
                unboundedY = true;
                for (var p : bridge.polygon) {
                    minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
                    minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
                }
            }
            for (var wp : CrowdData.EMITTERS) {
                if (wp == null || !wp.enabled || !InfoPoints.isWaypoint(wp) || wp.a == null) continue;
                if (wp.dim != null && !wp.dim.isBlank() && !dimension.equals(wp.dim)) continue;
                boolean matches = SpawnPoints.chainOwner(wp) == row
                        || (bridge != null && bridge.polygon != null && JurisdictionZones.pointInPolygonXZ(bridge.polygon, wp.a[0], wp.a[2]));
                if (matches) {
                    minX = Math.min(minX, wp.a[0]); maxX = Math.max(maxX, wp.a[0]);
                    minY = Math.min(minY, wp.a[1]); maxY = Math.max(maxY, wp.a[1]);
                    minZ = Math.min(minZ, wp.a[2]); maxZ = Math.max(maxZ, wp.a[2]);
                }
            }
            LAYOUT_BOUNDS.add(new LayoutBounds(row, minX, minY, minZ, maxX, maxY, maxZ, margin, unboundedY));
        }
    }

    private static boolean inRange(LayoutBounds bounds, Vec3 camera) {
        var emitter = bounds.row;
        double pad = Math.max(2, Math.max(emitter.width, emitter.spread)) + WorldSystem.playerInfluenceRadius() + 2;
        double x = Math.max(0, Math.max(bounds.minX - camera.x, camera.x - bounds.maxX) - pad);
        double z = Math.max(0, Math.max(bounds.minZ - camera.z, camera.z - bounds.maxZ) - pad);
        double draw = WorldSystem.visibleRadius;
        return x * x + z * z <= draw * draw;
    }

    private static boolean inRetireRange(LayoutBounds bounds, Vec3 camera) {
        var emitter = bounds.row;
        double pad = Math.max(2, Math.max(emitter.width, emitter.spread)) + WorldSystem.playerInfluenceRadius() + 2;
        double x = Math.max(0, Math.max(bounds.minX - camera.x, camera.x - bounds.maxX) - pad);
        double z = Math.max(0, Math.max(bounds.minZ - camera.z, camera.z - bounds.maxZ) - pad);
        double draw = WorldSystem.visibleRadius + 56.0;
        return x * x + z * z <= draw * draw;
    }

    private static int updateClientBridgeReplenishment(CrowdData.Emitter e, Group group, int baseCount) {
        if (baseCount <= 0 || !BridgeHomePolicy.isBridgedHome(CrowdData.EMITTERS, e)) {
            group.bridgeBonus = 0;
            group.inHomePeaceful = 0;
            group.outsidePeaceful = 0;
            return baseCount;
        }
        long tick = simulationTick;
        if (group.bridgeCheckTick != Long.MIN_VALUE && tick - group.bridgeCheckTick < 20L) {
            return baseCount + Math.max(0, group.bridgeBonus);
        }
        group.bridgeCheckTick = tick;
        double r = NodeGeometry.bodyRadius(e);
        int inHome = 0, outHome = 0, killed = 0, panicked = 0;
        for (var entry : group.agents.entrySet()) {
            int idx = entry.getKey();
            Agent a = entry.getValue();
            if (isRagdolled(e, idx)) {
                killed++;
                group.combatClearedUntil = Math.max(group.combatClearedUntil, tick + BridgeHomePolicy.COMBAT_CLEAR_COOLDOWN_TICKS);
                continue;
            }
            if (a == null || a.hidden) continue;
            if (a.panic.active || isAggroed(a, tick) || a.away.active) {
                panicked++;
                group.combatClearedUntil = Math.max(group.combatClearedUntil, tick + BridgeHomePolicy.COMBAT_CLEAR_COOLDOWN_TICKS);
                continue;
            }
            if (PathBranches.insideHome(e, a.x, a.z, r)) {
                inHome++;
                a.bridgeOutsideTicks = 0;
            } else {
                outHome++;
                a.bridgeOutsideTicks += 20;
            }
        }
        group.inHomePeaceful = inHome;
        group.outsidePeaceful = outHome;

        CrowdData.Emitter district = JurisdictionZones.bridgeDistrict(CrowdData.EMITTERS, e);
        double scopeX = e.a != null ? e.a[0] : 0;
        double scopeZ = e.a != null ? e.a[2] : 0;
        String scope = JurisdictionZones.scopeKey(CrowdData.EMITTERS, e, scopeX, scopeZ);
        boolean wantedActive = WantedTracker.CLIENT.hasAnyWanted(scope, tick);
        boolean combatCleared = tick <= group.combatClearedUntil || wantedActive || killed > 0 || panicked > 0;

        int districtPop = 0;
        if (district != null) {
            for (Group other : GROUPS.values()) {
                if (other.source == null || !other.source.enabled) continue;
                if (JurisdictionZones.bridgeDistrict(CrowdData.EMITTERS, other.source) == district) {
                    districtPop += Math.max(other.activeCount, other.sampledCount < 0 ? 0 : other.sampledCount);
                }
            }
        }
        int headroom = BridgeHomePolicy.districtHeadroom(district, districtPop);
        int desiredBonus = BridgeHomePolicy.computeReplenishTarget(
                baseCount, inHome, outHome, killed, panicked, combatCleared, wantedActive, headroom);
        group.bridgeBonus = BridgeHomePolicy.stepSmoothBonus(group.bridgeBonus, desiredBonus, combatCleared);
        return baseCount + Math.max(0, group.bridgeBonus);
    }

    private static void collect(CrowdData.Emitter e, Group group, Vec3 camera, List<CrowdSampler.Ghost> out) {
        int baseCount = WorldSystem.count(e);
        int count = updateClientBridgeReplenishment(e, group, baseCount);
        double distance = WorldSystem.visibleRadius;
        long revision = WorldSystem.allocationRevision();
        // #5: Seamless off-camera staging during normal walking/idle; immediate updates when player edits in UI/tools
        boolean seamless = CrowdPresence.deferNaturalVisibility();
        if (!seamless) {
            group.delayedArrivals.clear();
            for (CrowdSampler.Ghost target : group.retiring) {
                if (target.idx() >= count) removeActor(group, target.idx());
            }
            group.retiring.clear();
        }
        group.allocationRevision = revision;
        group.source=e;
        if (!group.targets.isEmpty()) {
            CrowdSampler.Ghost first = Compat1201.first(group.targets);
            if (first.alpha() != (float)e.alpha || first.color() != e.color) {
                group.targets.clear();
                group.retiring.clear();
                group.delayedArrivals.clear();
                group.sampledCount = -1;
                group.seededCount = 0;
            }
        }
        if (count < group.sampledCount) {
            group.delayedArrivals.clear(count, group.sampledCount);
            int end = group.targets.size();
            while (end > 0 && group.targets.get(end - 1).idx() >= count) end--;
            for (int i = end; i < group.targets.size(); i++) {
                CrowdSampler.Ghost candidate = group.targets.get(i);
                if (seamless && CrowdPresence.keep(e, candidate.idx())) group.retiring.add(candidate);
                else removeActor(group, candidate.idx());
            }
            group.targets.subList(end, group.targets.size()).clear();
            group.seededCount = Math.min(group.seededCount, count);
        } else if (count > group.sampledCount) {
            if (seamless) {
                int from = Math.max(0, group.sampledCount);
                group.delayedArrivals.set(from, count);
            }
            for (CrowdSampler.Ghost target : group.retiring) {
                if (target.idx() < count) group.delayedArrivals.clear(target.idx());
            }
            group.retiring.removeIf(target -> target.idx() < count);
        }
        double radius = NodeGeometry.bodyRadius(e);
        int end = Math.min(count, group.seededCount + Math.min(targetsLeft, 512));
        while (group.seededCount < end) {
            int index = group.seededCount++;
            targetsLeft--;
            Formation team = assigned(group, index);
            var assignedSpawn = team == null ? SpawnPoints.assignment(e, index) : null;
            double[] seed = assignedSpawn != null ? new double[]{assignedSpawn.x(), assignedSpawn.y(), assignedSpawn.z()}
                    : team == null ? PathBranches.spawn(e, index, radius)
                    : formationSeed(e, group, team, index, radius);
            if (seed != null) {
                double y = assignedSpawn != null ? assignedSpawn.y()
                        : (e.isLine() || InfoPoints.isSpawn(e)) ? seed[1] : LayoutSurface.height(e, seed[0], seed[2]);
                if (assignedSpawn == null && team == null && InvertedZones.blocksSpawn(e, seed[0], y, seed[2], radius)) {
                    double[] escaped = InvertedZones.escapePoint(e, seed[0], y, seed[2], radius);
                    if (PathBranches.inside(e, escaped[0], escaped[1], radius)) {
                        seed[0] = escaped[0];
                        seed[seed.length - 1] = escaped[1];
                        y = (e.isLine() || InfoPoints.isSpawn(e)) ? seed[1] : LayoutSurface.height(e, seed[0], seed[2]);
                    }
                }
                float yaw = assignedSpawn != null ? (float)assignedSpawn.yaw()
                        : team == null ? 0 : (float)team.seedHeading;
                var ghost = new CrowdSampler.Ghost(seed[0], y, seed[2], yaw, (float)e.alpha,
                        (float)e.size, e.color, index, 0, 0);
                group.targets.add(ghost);
                if (team != null && index == team.first) team.origin = ghost;
            }
        }
        group.sampledCount = count;
        group.retiring.removeIf(target -> {
            if (CrowdPresence.keep(e, target.idx())) return false;
            removeActor(group, target.idx());
            return true;
        });
        if (cameraActivity) {
            for (var team : group.formations) {
                if (formationInActivityView(group, team, camera)) {
                    team.activityViewUntil = group.activityViewUntil = simulationTick + ACTIVITY_VIEW_HOLD_TICKS;
                }
            }
        }
        for (var target : group.targets) {
            Formation team = assigned(group, target.idx());
            var existing = group.agents.get(target.idx());
            double x = existing == null ? target.x() : existing.renderX;
            double y = existing == null ? target.y() : existing.renderY;
            double z = existing == null ? target.z() : existing.renderZ;
            if (existing == null && team == null) {
                var saved = restoredActor(group, e, target.idx(), SpawnPoints.assignment(e, target.idx()));
                if (saved != null) { x = saved.x; y = saved.y; z = saved.z; }
            }
            if (team != null && team.origin != null) {
                if (team.flow == null) {
                    var savedTeam = restoredTeam(group, e, team.first, SpawnPoints.assignment(e, team.first));
                    if (savedTeam != null) {
                        x = savedTeam.x; y = savedTeam.y; z = savedTeam.z;
                    } else {
                        x = team.origin.x(); y = team.origin.y(); z = team.origin.z();
                    }
                } else {
                    x = team.x; y = team.y; z = team.z;
                }
            }
            double view = distance + 8;
            double dx = x - camera.x, dz = z - camera.z;
            double distanceSquared = dx * dx + dz * dz;
            if (distanceSquared > view * view) {
                boolean activeInView = cameraActivity && (team == null
                        ? existing != null && simulationTick <= existing.activityViewUntil || actorInActivityView(x, y, z, target, distanceSquared)
                        : simulationTick <= team.activityViewUntil);
                if (!activeInView) continue;
            }
            if (!loaded(x, z, radius)) {
                remoteActor(group, target, existing);
            } else {
                if (existing != null) existing.remote = false;
                out.add(target);
            }
        }
        for (var target : group.retiring) {
            var actor = group.agents.get(target.idx());
            if (actor != null && !loaded(actor.renderX, actor.renderZ, radius)) remoteActor(group, target, actor);
            else out.add(target);
        }
    }

    private static boolean actorInActivityView(double x, double y, double z, CrowdSampler.Ghost ghost, double distanceSquared) {
        double margin = Compat1201.clamp(Math.sqrt(distanceSquared) * .09, 1, WorldSystem.activeRadius * .12);
        return CrowdPresence.inActivityView(bodyBox(x, y, z, radius(ghost), height(ghost)), plotFrame, margin, false);
    }

    private static boolean formationInActivityView(Group group, Formation team, Vec3 camera) {
        var origin = team.origin;
        if (origin == null) return false;
        if (!group.agents.containsKey(team.first)) {
            double x = team.flow == null ? origin.x() : team.x;
            double y = team.flow == null ? origin.y() : team.y;
            double z = team.flow == null ? origin.z() : team.z;
            return actorInActivityView(x, y, z, origin, camera.distanceToSqr(x, y, z));
        }
        for (int index : team.members) {
            var actor = group.agents.get(index);
            if (actor == null || actor.remote) continue;
            double x = actor.renderX, y = actor.renderY, z = actor.renderZ;
            if (actorInActivityView(x, y, z, origin, camera.distanceToSqr(x, y, z))) return true;
        }
        return false;
    }

    private static double[] formationSeed(CrowdData.Emitter row, Group group, Formation team, int index, double radius) {
        double gap = formationGap(row, team, radius);
        if (index == team.first) {
            var spawn = SpawnPoints.assignment(row, team.first);
            if (spawn != null) {
                double h = spawn.yaw();
                team.seedHeading = h;
                double sx = spawn.x() - (team.centerAcross * Math.cos(h) + team.centerAhead * Math.sin(h)) * gap;
                double sz = spawn.z() - (team.centerAhead * Math.cos(h) - team.centerAcross * Math.sin(h)) * gap;
                double[] projected = PathBranches.project(row, sx, sz, radius);
                return projected != null ? new double[]{projected[0], spawn.y(), projected[1]}
                        : new double[]{spawn.x(), spawn.y(), spawn.z()};
            }
            if (row.isLine()) {
                var flow = pathSpawn(row, group, team, radius, gap, 0);
                double[] at = PathBranches.at(row, flow, flow.progress);
                double[] next = PathBranches.at(row, flow, flow.progress + flow.direction * .4);
                team.seedHeading = Math.atan2(next[0] - at[0], next[2] - at[2]);
                return at;
            }
            team.seedHeading = (row.b[0] - row.a[0] > row.b[2] - row.a[2] ? Math.PI / 2 : 0)
                    + (team.spawnOrder % 2) * Math.PI;
            return group.areaOrigins.get(team.spawnOrder);
        }
        if (team.origin == null) return row.a;
        var slot = team.slots.get(group.teamSlot[index]);
        double sin = Math.sin(team.seedHeading), cos = Math.cos(team.seedHeading);
        double x = team.origin.x() + gap * (slot.ahead() * sin + slot.across() * cos);
        double z = team.origin.z() + gap * (slot.ahead() * cos - slot.across() * sin);
        double[] inside = PathBranches.project(row, x, z, radius);
        return inside == null ? new double[]{team.origin.x(), team.origin.y(), team.origin.z()}
                : new double[]{inside[0], team.origin.y(), inside[1]};
    }

    private static void remoteActor(Group group, CrowdSampler.Ghost seed, Agent actor) {
        if (actor == null && group.delayedArrivals.get(seed.idx())) {
            if (!CrowdPresence.outsideSpawnView(seed.x(), seed.y(), seed.z(), seed.size(), plotFrame)) return;
            group.delayedArrivals.clear(seed.idx());
        }
        if (actor != null) {
            if (actor.hidden) return;
            if (!actor.remote) freeze(actor, simulationTick / 20.0);
            actor.remote = true;
            actor.active = false;
            actor.seen = simulationTick;
        }
        group.remote.set(seed.idx());
        if (actor != null || (domain != null && !domain.ground && !InfoPoints.isSpawn(domain))) {
            group.planned.add(actor == null ? seed : pose(actor, seed));
        }
    }

    private static void removeActor(Group group, int index) {
        group.agents.remove(index);
        group.failedUntil.remove(index);
    }

    private static void discardActor(Group group, int index, Agent actor, long tick) {
        SPACING.remove(actor.body);
        group.agents.remove(index);
        group.failedUntil.put(index, tick + 20 + (index & 7));
    }
    private static boolean releaseDoor(Agent a, double radius, double height, boolean ground) {
        Vec3 safe = CrowdDoors.release(world,domain,a.x,a.y,a.z,radius,height,ground,a.floating);
        if (safe == null) return false;
        a.x = a.renderX = safe.x;
        a.z = a.renderZ = safe.z;
        holdPosition(a);
        a.hidden = a.falling = false;
        a.fallSpeed = 0;
        return true;
    }

    /** Revalidates support independently of horizontal walking; no stale height survives block removal. */
    private static boolean settle(Agent a,double radius,double height,boolean ground,double time,double dt){
        ground |= hasGroundFilter(domain);
        double water = CrowdWater.surface(world, a.x, a.y, a.z);
        a.floating = Double.isFinite(water);
        if (a.floating) {
            a.falling = false;
            a.fallSpeed = 0;
            double feet = CrowdWater.floatingFeet(world, a.x, a.z, water, height);
            if (!clear(a.x, a.y, a.z, radius, height)) {
                if (remainingQueries() > 0 && !releaseDoor(a,radius,height,ground)) a.hidden = true;
                return false;
            }
            a.hidden = false;
            if (Math.abs(feet - a.y) < .001) return true;
            double nextY = a.y + Compat1201.clamp(feet - a.y, -CrowdWater.RISE_SPEED * dt, CrowdWater.RISE_SPEED * dt);
            if (!vertical(a.x, a.y, a.z, nextY, radius, height)
                    || blockedByStructures(a.x, a.y, a.z, a.x, nextY, a.z, radius, height)) return false;
            a.scratchCount = 0;
            append(a, a.x, a.y, a.z);
            append(a, a.x, nextY, a.z);
            a.fx = a.x;
            a.fy = nextY;
            a.fz = a.z;
            transition(a, time, CrowdWater.RISE_SPEED);
            a.transitionDuration = dt;
            return false;
        }
        if (!ground) {
            a.hidden = a.falling = false;
            a.fallSpeed = 0;
            if (clear(a.x,a.y,a.z,radius,height)) return true;
            if (remainingQueries() > 0) releaseDoor(a,radius,height,false);
            return false;
        }
        if(flat(a.x,a.y,a.z,a.x,a.z,radius,height,true)){a.hidden=false;a.falling=false;a.fallSpeed=0;return true;}
        if(!loaded(a.x,a.z,radius)||remainingQueries()<2)return false;
        double velocity=Math.min(12,a.fallSpeed+9.8*dt),drop=Math.min(1.8,Math.max(.04,velocity*dt));
        Iterable<VoxelShape> shapes=query(new AABB(a.x-radius,a.y-drop-.03,a.z-radius,a.x+radius,a.y+height,a.z+radius));
        if(shapes==null)return false;double support=Double.NEGATIVE_INFINITY,escape=a.y;boolean blocked=false;
        for(VoxelShape shape:shapes)for(AABB box:shape.toAabbs()){
            if(box.maxX<=a.x-radius||box.minX>=a.x+radius||box.maxZ<=a.z-radius||box.minZ>=a.z+radius)continue;
            if(box.maxY>a.y+.025&&box.minY<a.y+height-.001){
                blocked=true;
                if (box.minY < a.y + Math.min(height * 0.65, 1.1)) escape=Math.max(escape,box.maxY);
            }
            if(box.maxY<=a.y+.025&&box.maxY>=a.y-drop-.001)support=Math.max(support,box.maxY);
        }
        if(blocked){
            if (releaseDoor(a,radius,height,ground)) return false;
            // A newly placed block may engulf an actor. Only accept a clear nearby top; hide sealed bodies.
            if(escape>a.y&&escape<=a.y+DiffuserData.climb(domain)+.001
                    && !TerrainHazards.hasHazard(world, a.x, escape, a.z, radius, height)
                    && clear(a.x,escape,a.z,radius,height)){
                a.y=a.fy=a.renderY=escape;a.x=a.fx=a.renderX;a.z=a.fz=a.renderZ;a.trackCount=0;a.stepMotion=false;
                a.hidden=false;a.falling=false;a.fallSpeed=0;return true;
            }
            a.hidden=true;a.falling=false;a.fallSpeed=0;return false;
        }
        a.hidden=false;
        if(Double.isFinite(support)&&Math.abs(support-a.y)<.026){a.falling=false;a.fallSpeed=0;return true;}
        double destination=Double.isFinite(support)?support:a.y-drop;
        if(!Double.isFinite(destination)||destination>=a.y-.001)return false;
        if (blockedByStructures(a.x, a.y, a.z, a.x, destination, a.z, radius, height)) return false;
        // The swept query already found the highest top below the feet and all body overlaps.
        a.scratchCount=0;append(a,a.x,a.y,a.z);append(a,a.x,destination,a.z);
        a.fx=a.x;a.fy=destination;a.fz=a.z;transition(a,time,Math.max(.1,velocity));
        a.transitionDuration=Math.max(.05,Math.min(.15,dt));a.fallSpeed=Double.isFinite(support)?0:velocity;
        a.falling=!Double.isFinite(support);return false;
    }
    private static void freeze(Agent a,double time){
        a.fx=a.x=a.renderX;a.fy=a.y=a.renderY;a.fz=a.z=a.renderZ;a.trackCount=0;a.stepMotion=false;a.lookDuration=0;
        a.facingPlayer=false;a.move=0;a.clock=time;a.fallSpeed=0;
        a.runEffort = 0;
        a.runBlend = 0;
        a.retreatPlayer = -1;
        a.interactionTarget = -1;
        a.interactionMode = 0;
        a.noticingPlayer = -1;
        a.approachSlide = 0;
        a.sight = null;
        a.pursuit = 0;
        a.escapeRunning = false;
        a.crowdWait = 0;
        a.pathTurning = Double.NaN;
        a.bypass = null;
        a.goalX = Double.NaN;
        a.detour.reset();
        a.crowdPassSide = 0;
        a.crowdPassUntil = 0;
        a.invertedSide = 0;
        a.invertedSideUntil = 0;
    }
    private static CrowdSampler.Ghost pose(Agent a,CrowdSampler.Ghost source){
        return new CrowdSampler.Ghost(a.renderX,renderY(a),a.renderZ,(float)(Double.isFinite(a.gazeYaw) ? a.gazeYaw : a.renderYaw),source.alpha(),source.size(),source.color(),source.idx(),(float)a.gait,locomotion(a));
    }
    private static boolean seated(Agent actor) {
        return simulationTick >= actor.sittingAt && simulationTick < actor.sittingUntil;
    }

    private static boolean sleeping(Agent actor) {
        return simulationTick >= actor.sleepingAt && simulationTick < actor.sleepingUntil;
    }

    private static double renderY(Agent actor) {
        float seatFactor = actor.active ? actor.motionPose.seat : seated(actor) ? 1 : 0;
        float sleepFactor = actor.active ? actor.motionPose.sleep : sleeping(actor) ? 1 : 0;
        return actor.renderY + actor.seatLift * Math.max(seatFactor, sleepFactor);
    }

    private static float locomotion(Agent actor) {
        if (sleeping(actor)) return CrowdSeat.SLEEPING;
        if (seated(actor)) return CrowdSeat.SITTING;
        return actor.floating ? CrowdWater.movement(actor.move) : CrowdPace.movement(actor.move, actor.runBlend);
    }
    private static void idleLook(Agent a,int index,long tick,double time){
        if(a.nextLook==0)a.nextLook=tick+80+Math.floorMod(index*73,141);
        if(tick<a.nextLook)return;
        long phase=Math.floorDiv(tick,100)+index*31L;double turn=Math.sin(phase*2.3999632297)*.9;
        a.lookFrom=a.renderYaw;a.lookTo=a.renderYaw+turn;a.lookStart=time;a.lookDuration=.75;
        a.nextLook=tick+100+Math.floorMod(index*47+(int)phase,181);
    }
    private static boolean interactionArea(Agent actor, int reach) {
        return interactionArea(actor.renderX, actor.renderZ, reach);
    }

    private static boolean interactionArea(double x, double z, int reach) {
        double rangeSquared = (double)reach * reach;
        for (Player player : world.players()) {
            var position = playerPosition(player);
            double dx = x - position.x, dz = z - position.z;
            if (dx * dx + dz * dz <= rangeSquared) return true;
        }
        return false;
    }

    private static void registerBody(Agent actor) {
        if (actor.indexedTick == simulationTick) return;
        actor.indexedTick = simulationTick;
        var body = actor.body;
        if (body.formation == null) WALKERS.put(body, actor);
        SPACING.add(body, actor.renderX, actor.renderY, actor.renderZ, body.radius, body.height, actor.fx, actor.fz);
    }

    private static boolean outsideAttractionRing(double x, double y, double z) {
        if (!WorldSystem.avoidPlayers || WorldSystem.playerRadius >= 0) return true;
        for (Player player : world.players()) {
            var position = playerPosition(player);
            if (Math.abs(y - position.y) >= 3) continue;
            double dx = x - position.x, dz = z - position.z;
            if (dx * dx + dz * dz < PlayerApproach.HOLD_DISTANCE * PlayerApproach.HOLD_DISTANCE - 1e-8) return false;
        }
        return true;
    }

    public static void adjust(CrowdData.Emitter e, double rendererTime, List<CrowdSampler.Ghost> ghosts) {
        if (ghosts.isEmpty()) return;
        Group group = group(e);
        double time = Math.max(simulationTick / 20.0, frameTime);
        for (int i = 0; i < ghosts.size(); i++) {
            CrowdSampler.Ghost seed = ghosts.get(i);
            if (group.remote.get(seed.idx())) continue;
            Agent actor = group.agents.get(seed.idx());
            if (actor == null) continue;
            if (actor.active) display(actor, time);
            ghosts.set(i, actor.active || actor.frozen == null ? pose(actor, seed) : actor.frozen);
        }
    }

    private static void plan(CrowdData.Emitter e, Group group, double time, List<CrowdSampler.Ghost> ghosts) {
        Minecraft mc = Minecraft.getInstance();
        domain = e;
        geometryGroup = group;
        group.activeCount = 0;
        long tick = simulationTick;
        int n = ghosts.size();
        int influence = WorldSystem.playerInfluenceRadius();
        if (group.output.length < n) {
            group.output = new CrowdSampler.Ghost[n];
            group.priority = new byte[n];
        }
        Vec3 viewer = playerPosition(mc.player);
        double activeRadius = Compat1201.clamp(WorldSystem.activeRadius, 1, WorldSystem.MAX_ACTIVE_RADIUS);
        if (!group.formations.isEmpty()) planFormations(e, group, time, ghosts, viewer, activeRadius, influence);
        for (int i = 0; i < n; i++) {
            var target = ghosts.get(i);
            var assignedTeam = assigned(group, target.idx());
            if (assignedTeam != null) {
                group.priority[i] = -1;
                continue;
            }
            Agent existing = group.agents.get(target.idx());
            double x = existing == null ? target.x() : existing.renderX;
            double y = existing == null ? target.y() : existing.renderY;
            double z = existing == null ? target.z() : existing.renderZ;
            double dx = x - viewer.x, dy = y - viewer.y, dz = z - viewer.z;
            boolean priorityMovement = existing != null && (existing.shovedAt >= tick - 3 || existing.away.active
                    || isAggroed(existing, tick) || isRallied(existing, tick)
                    || existing.pointRecoveryUntil >= tick && PointInfluence.aversionAt(e, x, y, z) != null);
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            boolean active = distanceSquared <= activeRadius * activeRadius;
            if (cameraActivity) {
                boolean inView = actorInActivityView(x, y, z, target, distanceSquared);
                if (inView) {
                    group.activityViewUntil = tick + ACTIVITY_VIEW_HOLD_TICKS;
                    if (existing != null) existing.activityViewUntil = group.activityViewUntil;
                }
                active = inView || existing != null && tick <= existing.activityViewUntil;
            }
            if (!WorldSystem.activeEnabled || !priorityMovement && !active) group.priority[i] = 3;
            else if (existing != null && !outsideAttractionRing(x, y, z)) group.priority[i] = 0;
            else group.priority[i] = (byte)(dx * dx + dy * dy + dz * dz <= 144 ? 1 : 2);
        }
        int start = Math.floorMod(tick * 73, n);
        // Reserve the first opportunities for retreating and nearby actors, then serve the outer range and passive spawns.
        for(int pass=0;pass<4;pass++)for(int ordinal=0;ordinal<n;ordinal++){
            int read=(start+ordinal)%n;CrowdSampler.Ghost g=ghosts.get(read);
            if(group.priority[read]!=pass)continue;
            boolean active = pass != 3;
            group.output[read]=null;
            if (isRagdolled(e, g.idx())) continue;
            Agent a=agent(group,g,e.ground,active);if(a==null)continue;a.seen=tick;
            if(!a.finalSet){a.fx=a.x;a.fy=a.y;a.fz=a.z;a.finalSet=true;display(a,time);}
            if (hasGroundFilter(e) && (CrowdGround.occupied(world, bodyBox(a.renderX, a.renderY, a.renderZ, a.body.radius, a.body.height))
                    || a.trackCount > 0 && CrowdGround.occupied(world, bodyBox(a.fx, a.fy, a.fz, a.body.radius, a.body.height))
                    || !active && !groundAllowed(e, a.renderX, a.renderY, a.renderZ, a.body.radius, a.floating))) {
                discardActor(group, g.idx(), a, tick);
                continue;
            }
            var spawn = SpawnPoints.assignment(e, g.idx());
            a.freeRoute = spawn != null && spawn.mode() == InfoPoints.SpawnMode.ROUTE && !spawn.waypoints().isEmpty();
            a.standing = spawn != null ? spawn.mode() == InfoPoints.SpawnMode.IDLE : WorldSystem.standing(e, g.idx());
            if(!active){
                if(a.active||a.frozen==null){display(a,time);freeze(a,time);a.frozen=pose(a,g);}a.active=false;a.tick=tick;
                if (!a.hidden) { registerBody(a); SPACING.reserve(a.body, a.fx, a.fz); }
                if(!a.hidden)group.output[read]=g;continue;
            }
            if(!a.active){
                freeze(a,time);a.tick=Long.MIN_VALUE;a.frozen=null;
            }
            if (!a.hidden) registerBody(a);
            a.active=true;
            display(a,time);boolean finishing=(a.stepMotion || a.shovedAt >= tick - 3) && motionPending(a,time);
            double r=radius(g),h=height(g);
            var standingThreat = a.standing && e.subLevel == null && SableObstacles.CLIENT.enabled()
                    ? SableObstacles.CLIENT.approaching(bodyBox(a.renderX, a.renderY, a.renderZ, r, h)) : null;
            var createThreat = plotFrame == null && CreateObstacles.CLIENT.hasNearbyStructures()
                    ? CreateObstacles.CLIENT.threat(bodyBox(a.renderX, a.renderY, a.renderZ, r, h)) : null;
            int period = a.standing && a.pointRecoveryUntil < tick && a.escapingPoint == null
                    && !a.pointVisit.activeForStanding(tick) && !a.falling && !(a.floating && a.stepMotion) ? 10 : 2;
            boolean nearFear = WorldSystem.ragdollCombat && !isAggroed(a, tick) && fearHook != null
                    && fearHook.flee(e, a.renderX, a.renderY, a.renderZ, FEAR_RESULT);
            if (createThreat != null || standingThreat != null || isAggroed(a, tick) || isRallied(a, tick) || nearFear
                    || a.standing && (pass == 0 || influence > 0 && interactionArea(a, influence))) period = 2;
            long age = a.tick == Long.MIN_VALUE ? period + 1L : tick - a.tick;
            boolean ready = age > period || age == period && Math.floorMod(tick + g.idx(), period) == 0;
            if (!finishing && ready) {
                if (remainingQueries() > 0 || flat(a.renderX,a.renderY,a.renderZ,a.renderX,a.renderZ,r,h,true)) {
                    double elapsed = a.tick == Long.MIN_VALUE ? period / 20.0 : (tick - a.tick) / 20.0;
                    double dt = Compat1201.clamp(elapsed, .05, .15);
                    a.x=a.renderX;a.y=a.renderY;a.z=a.renderZ;
                    a.runEffort = 0;
                    a.panic.active = a.panic.crouching = false;
                    if(settle(a,r,h,e.ground,time,dt)){
                        if (!groundAllowed(e, a.x, a.y, a.z, r, a.floating)) {
                            discardActor(group, g.idx(), a, tick);
                            continue;
                        }
                        registerBody(a);
                        if (!a.away.active && !isAggroed(a, tick) && assigned(group, g.idx()) == null && hostileScanHook != null
                                && WorldSystem.ragdollCombat
                                && ((tick + g.idx()) & 3) == 0) {
                            boolean armed = unitCanRetaliate(e, g.idx());
                            int mobId = hostileScanHook.nearestHostile(e, a.x, a.y, a.z, armed ? 15.0 : 8.5);
                            if (mobId >= 0) {
                                if (armed) markRetaliateAgent(a, mobId, tick + 120);
                                else markPanicAgent(a, g.idx(), mobId, tick + 80);
                            }
                        }
                        boolean fearful = WorldSystem.ragdollCombat && !isAggroed(a, tick) && fearHook != null
                                && fearHook.flee(e, a.x, a.y, a.z, FEAR_RESULT)
                                && a.fear.react(FEAR_RESULT, tick, g.idx(), a.flow.heading, e.isLine());
                        // #6: Non-formation unarmed civilians proactively evacuate active battlefields (14m flee / 22m bypass)
                        int battlefieldAvoid = 0;
                        if (!fearful && !isAggroed(a, tick) && !isRallied(a, tick)
                                && assigned(group, g.idx()) == null && !unitCanRetaliate(e, g.idx())
                                && !CrowdLoadouts.isSquadActor(e, g.idx())) {
                            ensureCombatHotspots(tick);
                            if (hotspotCount > 0) {
                                battlefieldAvoid = CombatTactics.battlefieldAvoidance(
                                        a.body.id, a.x, a.y, a.z, HOTSPOT_X, HOTSPOT_Y, HOTSPOT_Z, hotspotCount,
                                        a.flow.heading, EVAC_DIR);
                            }
                        }
                        if (createThreat != null || standingThreat != null || isAggroed(a, tick) || isRallied(a, tick) || fearful || battlefieldAvoid >= 2) {
                            a.sittingUntil = 0; a.sleepingUntil = 0; a.seat = null;
                            if (a.bed != null) OCCUPIED_BEDS.remove(a.bed.head());
                            a.bed = null;
                        }
                        if (!a.away.active && !isAggroed(a, tick) && !isRallied(a, tick) && !fearful && battlefieldAvoid == 0 && standingThreat == null && (createThreat == null || a.bed != null)
                                && a.seat == null && sleepInBed(e, a, g.idx(), influence, time)) {
                            a.tick = tick;
                            group.output[read] = g;
                            group.activeCount++;
                            continue;
                        }
                        if (!a.away.active && !isAggroed(a, tick) && !isRallied(a, tick) && !fearful && battlefieldAvoid == 0 && standingThreat == null && (createThreat == null || a.seat != null)
                                && sitAtSeat(e, a, g.idx(), influence, time)) {
                            a.tick = tick;
                            group.output[read] = g;
                            group.activeCount++;
                            continue;
                        }
                        if (isAggroed(a,tick) || isRallied(a, tick) || fearful || battlefieldAvoid > 0 || a.away.active) {
                            if (isAggroed(a, tick) || fearful || battlefieldAvoid >= 2) {
                                group.combatClearedUntil = Math.max(group.combatClearedUntil, tick + BridgeHomePolicy.COMBAT_CLEAR_COOLDOWN_TICKS);
                            }
                            boolean busy;
                            freeRouteActive = true;
                            try {
                                if (isAggroed(a,tick) || fearful) {
                                    if (a.away.start(a.x,a.z)) { a.detour.reset(); a.panic.reset(); }
                                    boolean moved = fearful
                                            ? fleeFromDeath(e,a,g.idx(),r,h,a.fear.dx(),a.fear.dz(),a.fear.intensity,time,dt)
                                            : a.retaliateAggro ? chaseAndAttackPlayer(mc,e,a,g.idx(),r,h,tick,time,dt)
                                            : panicFleeFromPlayer(mc,e,a,g.idx(),r,h,tick,time,dt);
                                    busy = moved || fearful || isAggroed(a,tick);
                                    if (!moved) holdPosition(a);
                                } else if (battlefieldAvoid > 0) {
                                    if (a.away.start(a.x, a.z)) { a.detour.reset(); a.panic.reset(); }
                                    double evSpeed = battlefieldAvoid >= 2
                                            ? Compat1201.clamp(CrowdSpeed.pace(e, g.idx()) * 1.55, 3.4, 4.2)
                                            : Compat1201.clamp(CrowdSpeed.pace(e, g.idx()) * 1.15, 2.1, 2.7);
                                    a.runEffort = battlefieldAvoid >= 2 ? 0.88 : 0.35;
                                    boolean moved = escapeSteer(e, a, g.idx(), r, h, EVAC_DIR[0], EVAC_DIR[1], 0.0, evSpeed, time, dt);
                                    busy = true;
                                    if (!moved) holdPosition(a);
                                } else if (isRallied(a, tick)) {
                                    if (a.away.start(a.x, a.z)) { a.detour.reset(); a.panic.reset(); }
                                    boolean moved = stepRallyUnit(e, a, g.idx(), r, h, tick, time, dt);
                                    busy = moved || isRallied(a, tick);
                                    if (!moved) holdPosition(a);
                                } else busy = false;
                                if (!busy) busy = returnHome(e,a,time,dt);
                            } finally { freeRouteActive = false; }
                            if (busy) {
                                SPACING.reserve(a.body,a.fx,a.fz);
                                a.x = a.fx; a.y = a.fy; a.z = a.fz;
                                a.tick = tick;
                                if (!a.hidden) { group.output[read] = g; group.activeCount++; }
                                continue;
                            }
                        }
                        int previousTarget = a.retreatPlayer;
                        Player nearest = interactionPlayer(mc, a, g.idx(), influence);
                        var aversion = PointInfluence.aversionAt(e, a.x, a.y, a.z);
                        if (aversion == null && a.escapingPoint != null) {
                            a.escapingPoint = null;
                            a.detour.reset();
                            if (e.isLine()) PathBranches.attach(e, a.flow, a.x, a.y, a.z);
                            else a.flow.stuck = 21;
                        }
                        if (nearest != null && a.pointRoute != null) clearPointRoute(a);
                        SPACING.nearby(a.body, a.x, a.y, a.z, 1.6, NEIGHBORS);
                        double overlap = CrowdSpacing.pressure(a.body, NEIGHBORS, a.x, a.z, PRESSURE,
                                nearest == null && fixedWalker(a));
                        boolean approaching = nearest != null && WorldSystem.playerRadius < 0;
                        boolean retreating = nearest != null && !approaching && a.interactionStyle != CrowdPace.Style.WALK;
                        updateEscapePace(a, nearest, previousTarget, influence, elapsed);
                        int target = nearest == null ? -1 : nearest.getId();
                        Vec3 targetPosition = nearest == null ? null : playerPosition(nearest);
                        if (a.interactionTarget != target || a.interactionMode != dwellMode || approaching
                                && Math.hypot(targetPosition.x - a.playerX, targetPosition.z - a.playerZ) > .08) {
                            a.approachSlide = 0;
                            a.approachSide = 0;
                        }
                        a.interactionTarget = target;
                        a.interactionMode = dwellMode;
                        a.facingPlayer = nearest != null && !a.floating
                                && !isMounted(e, g.idx())
                                && CrowdPace.facesPlayer(a.interactionStyle, approaching, a.escapeRunning);
                        if (targetPosition != null) {
                            a.playerX = targetPosition.x;
                            a.playerZ = targetPosition.z;
                            a.lookDuration = 0;
                            a.noticingPlayer = -1;
                        }
                        boolean insideStructure = blockedByStructures(a.x, a.y, a.z, a.x, a.y, a.z, r, h);
                        var threat = e.subLevel == null && !a.standing
                                ? SableObstacles.CLIENT.approaching(bodyBox(a.x, a.y, a.z, r, h)) : standingThreat;
                        var invertedZone = InvertedZones.zoneAt(e, a.x, a.y, a.z, r);
                        boolean prevFreeRoute = freeRouteActive;
                        freeRouteActive = a.freeRoute;
                        try {
                            boolean madeRoom = createThreat != null && avoidCreate(e, a, createThreat, time, dt)
                                    || threat != null && avoidStructure(e, a, threat, r, h, time, dt);
                            if (invertedZone != null && !madeRoom) madeRoom = leaveInverted(e, a, invertedZone, g.idx(), r, h, time, dt);
                            if (insideStructure && !madeRoom) madeRoom = leaveStructure(e, a, r, h, time, dt);
                            if (!madeRoom && threat == null && !insideStructure) {
                                if (nearest == null && aversion != null && (!a.standing || a.pointVisit.activeForStanding(tick)
                                        || a.escapingPoint != null || a.pointRecoveryUntil >= tick)) {
                                    madeRoom = leaveAversion(e, a, aversion, g.idx(), time, dt);
                                }
                                if (!madeRoom) madeRoom = yieldToFormation(e, a, r, h, time, dt);
                                if (!madeRoom && nearest == null && assigned(group, g.idx()) == null
                                        && !unitCanRetaliate(e, g.idx()) && !isMounted(e, g.idx())) {
                                    madeRoom = yieldToArmedOrCavalry(e, a, r, h, time, dt);
                                }
                                if (!madeRoom && approaching) madeRoom = makeRoomForPlayer(e, a, g.idx(), r, h, time, dt);
                            }
                            if (insideStructure && !madeRoom) a.hidden = true;
                            if (!madeRoom && threat == null && !insideStructure && nearest == null && a.bypass == null && !a.freeRoute) {
                                madeRoom = returnToPath(e, a, r, h, time, dt);
                            }
                            if (threat == null && !insideStructure && !madeRoom
                                    && (overlap < .003 || !recoverSpacing(e, a, r, h, time, dt, overlap, approaching, retreating))) {
                                if (approaching || retreating) {
                                    moveRelativeToPlayer(e, a, g.idx(), r, h, time, dt, influence, approaching);
                                } else if (nearest != null || !noticeWaitingPlayer(mc, a, g.idx(), influence, time)) {
                                    avoidPoints = nearest == null;
                                    try {
                                        moveWithFlow(e, a, g.idx(), nearest, influence, r, h, tick, time, dt);
                                    } finally {
                                        avoidPoints = false;
                                    }
                                }
                            }
                        } finally {
                            freeRouteActive = prevFreeRoute;
                        }
                        if (a.transitionStart == time) {
                            if (!a.stepMotion) a.transitionDuration = Math.max(a.transitionDuration, Math.min(.25, elapsed));
                            if (e.isLine()) PathBranches.moved(e, a.flow, a.fx, a.fz, Math.hypot(a.fx - a.x, a.fz - a.z));
                        }
                        if (approaching && (aversion != null || PointInfluence.aversionAt(e, a.fx, a.fy, a.fz) != null)) {
                            a.pointRecoveryUntil = tick + 160;
                        }
                        SPACING.reserve(a.body, a.fx, a.fz);
                        a.x=a.fx;a.y=a.fy;a.z=a.fz;
                    }
                    if (remainingQueries() > 0 || a.transitionStart == time) a.tick=tick;
                }
            }
            if(!a.hidden){group.output[read]=g;group.activeCount++;}
        }
        int write=0;for(int i=0;i<n;i++){if(group.output[i]!=null)ghosts.set(write++,group.output[i]);group.output[i]=null;}ghosts.subList(write,n).clear();
        if(tick%100==0){int count=Math.max(WorldSystem.count(e), group.sampledCount);group.agents.keySet().removeIf(i->i>=count&&!CrowdPresence.keep(e,i));}
    }

    private static boolean yieldToFormation(CrowdData.Emitter row, Agent actor, double r, double h, double time, double dt) {
        if (fixedWalker(actor)) return false;
        var yield = CrowdSpacing.yieldForFormation(actor.body, NEIGHBORS, actor.x, actor.z);
        if (yield == null) return false;
        double heading = Math.atan2(yield.dx(), yield.dz());
        double step = Compat1201.clamp(row.speed, .8, 1.75) * dt;
        // Only commit a sidestep if there is a shoulder. Small sideways moves inside a doorway just alternate.
        for (double direction : new double[]{heading, heading - .30, heading + .30}) {
            double x = actor.x + Math.sin(direction) * .54, z = actor.z + Math.cos(direction) * .54;
            if (Double.isFinite(trace(actor.x, actor.y, actor.z, x, z, r, h, row.ground, null, true))
                    && stepAside(row, actor, direction, r, h, time, dt, step)) return true;
        }
        double forwardX = yield.forwardX(), forwardZ = yield.forwardZ();
        if (Math.hypot(forwardX, forwardZ) < .1) return false;
        double correction = Compat1201.clamp(yield.across(), -.28, .28);
        double ahead = Math.atan2(forwardX - forwardZ * correction, forwardZ + forwardX * correction);
        return stepAside(row, actor, ahead, r, h, time, dt, step)
                || stepAside(row, actor, Math.atan2(forwardX, forwardZ), r, h, time, dt, step);
    }

    /** 5A Civilian politeness yield: unarmed pedestrians step politely aside & glance when mounted cavalry or formations pass within 3.5m. */
    private static boolean yieldToArmedOrCavalry(CrowdData.Emitter row, Agent actor, double r, double h, double time, double dt) {
        if (fixedWalker(actor) || NEIGHBORS.isEmpty()) return false;
        CrowdSpacing.Body threat = null;
        double bestDistSq = 3.5 * 3.5;
        for (int i = 0, n = NEIGHBORS.size(); i < n; i++) {
            CrowdSpacing.Body b = NEIGHBORS.get(i);
            if (b == null || b == actor.body) continue;
            if (b.formation == null && b.radius < 0.55) continue;
            if (Math.abs(actor.y - b.y) > 2.2) continue;
            double dx = b.x - actor.x, dz = b.z - actor.z;
            double dSq = dx * dx + dz * dz;
            if (dSq > bestDistSq || dSq < 0.04) continue;
            // Only yield if the passing rider/squad is moving roughly toward our corridor
            double bvx = b.targetX - b.x, bvz = b.targetZ - b.z;
            double bvLen = Math.hypot(bvx, bvz);
            if (bvLen < 0.04 && Math.hypot(b.intentX, b.intentZ) < 0.25) continue;
            double fwdX = bvLen >= 0.04 ? bvx / bvLen : b.intentX;
            double fwdZ = bvLen >= 0.04 ? bvz / bvLen : b.intentZ;
            double toMeX = -dx, toMeZ = -dz;
            double ahead = toMeX * fwdX + toMeZ * fwdZ;
            if (ahead < -0.25) continue;
            bestDistSq = dSq;
            threat = b;
        }
        if (threat == null) return false;
        double outX = actor.x - threat.x, outZ = actor.z - threat.z;
        double outLen = Math.hypot(outX, outZ);
        if (outLen < 1e-4) return false;
        // Pick road-edge lateral step perpendicular to passing unit
        double bvx = threat.targetX - threat.x, bvz = threat.targetZ - threat.z;
        double bvLen = Math.hypot(bvx, bvz);
        double fx = bvLen >= 0.04 ? bvx / bvLen : threat.intentX;
        double fz = bvLen >= 0.04 ? bvz / bvLen : threat.intentZ;
        double fLen = Math.hypot(fx, fz);
        double sideHeading;
        if (fLen > 0.1) {
            fx /= fLen; fz /= fLen;
            double rightX = fz, rightZ = -fx;
            double side = (outX * rightX + outZ * rightZ) >= 0 ? 1.0 : -1.0;
            sideHeading = Math.atan2(rightX * side * 0.8 + (outX / outLen) * 0.4,
                    rightZ * side * 0.8 + (outZ / outLen) * 0.4);
        } else {
            sideHeading = Math.atan2(outX, outZ);
        }
        double step = Compat1201.clamp(row.speed, 0.9, 1.8) * dt;
        if (stepAside(row, actor, sideHeading, r, h, time, dt, step)) {
            double glanceYaw = Math.atan2(threat.x - actor.fx, threat.z - actor.fz);
            actor.lookFrom = actor.renderYaw;
            actor.lookTo = actor.renderYaw + CombatTactics.wrapAngle(glanceYaw - actor.renderYaw) * 0.65;
            actor.lookStart = time;
            actor.lookDuration = 0.28;
            return true;
        }
        return false;
    }

    private static boolean stepAside(CrowdData.Emitter row, Agent actor, double direction, double r, double h,
                                     double time, double dt, double step) {
        double dx = Math.sin(direction) * step, dz = Math.cos(direction) * step;
        if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) return false;
        double x = actor.x + dx, z = actor.z + dz;
        double floor = traceOpeningDoors(actor.x, actor.y, actor.z, x, z, r, h, row.ground, actor, true);
        if (!Double.isFinite(floor)) return false;
        actor.fx = x; actor.fy = floor; actor.fz = z;
        actor.flow.heading = direction;
        actor.facingPlayer = false;
        actor.lookDuration = 0;
        actor.detour.reset();
        transition(actor, time, step / dt);
        return true;
    }

    // During a reaction only the layout fence is relaxed. Physical collision,
    // ground selection and exclusion zones still go through the normal trace.
    private static boolean returnHome(CrowdData.Emitter row, Agent a, double time, double dt) {
        var home = a.away;
        double r = a.body.radius, h = a.body.height;
        if (!home.returning) {
            home.returning = true;
            home.returnStuckTicks = 0;
            a.detour.reset();
            a.detour.retryAt = simulationTick;
            a.facingPlayer = false;
        }
        var spawnAssign = SpawnPoints.assignment(row, (int) a.body.id);
        boolean idlePost = (InfoPoints.isSpawn(row) && InfoPoints.spawnMode(row) == InfoPoints.SpawnMode.IDLE)
                || (spawnAssign != null && spawnAssign.mode() == InfoPoints.SpawnMode.IDLE);
        boolean reached = idlePost
                ? (Math.hypot(a.x - home.x, a.z - home.z) <= 0.75)
                : home.back(row, a.x, a.z, r);
        if (reached) {
            home.clear();
            a.detour.reset();
            if (row.isLine()) PathBranches.attach(row, a.flow, a.x, a.y, a.z);
            return false;
        }
        // Patrolling/walking crowds return to nearest boundary point; IDLE guard posts walk back to post.
        double[] nearest = idlePost ? null : PathBranches.project(row, a.x, a.z, r);
        double gx = nearest != null ? nearest[0] : home.x;
        double gz = nearest != null ? nearest[1] : home.z;
        double dx = gx - a.x, dz = gz - a.z;
        double speed = a.body.formation == null ? 2.15 : 3.1;
        SPACING.nearby(a.body,a.x,a.y,a.z,1.35,NEIGHBORS);
        if (followDetour(row,a,r,h,time,dt,speed)) { home.returnStuckTicks = 0; return true; }
        if (stepAside(row,a,Math.atan2(dx,dz),r,h,time,dt,Math.min(speed*dt,Math.hypot(dx,dz)))) { home.returnStuckTicks = 0; return true; }
        if (simulationTick >= a.detour.retryAt && routeSearchesLeft > 0 && remainingQueries() > 4) {
            routeSearchesLeft--;
            a.detour.retryAt = simulationTick + 10 + (a.body.id & 7);
            a.detour.route = CrowdDetour.find(new CrowdDetour.Point(a.x,a.y,a.z),gx,gz,
                    (from,x,z) -> trace(from.x(),from.y(),from.z(),x,z,r,h,row.ground,null),
                    () -> remainingQueries() > 0);
            a.detour.at = 0;
            if (followDetour(row,a,r,h,time,dt,speed)) { home.returnStuckTicks = 0; return true; }
        }
        if (++home.returnStuckTicks >= 40) {
            double sy = spawnHeight(gx, a.y, gz, r, h);
            if (Double.isFinite(sy)) {
                a.x = a.fx = a.renderX = gx;
                a.y = a.fy = a.renderY = sy;
                a.z = a.fz = a.renderZ = gz;
                home.clear();
                a.detour.reset();
                if (row.isLine()) PathBranches.attach(row, a.flow, a.x, a.y, a.z);
                return false;
            }
            home.returnStuckTicks = 20;
        }
        holdPosition(a);
        return true;
    }

    private static boolean returnToPath(CrowdData.Emitter row, Agent actor, double r, double h, double time, double dt) {
        var detour = actor.detour;
        if (PathBranches.inside(row, actor.x, actor.z, r)) {
            if (actor.returningToPath) {
                actor.returningToPath = false;
                detour.reset();
                if (row.isLine()) PathBranches.attach(row, actor.flow, actor.x, actor.y, actor.z);
            }
            return false;
        }
        if (!actor.returningToPath) {
            actor.returningToPath = true;
            detour.reset();
            detour.retryAt = simulationTick;
        }
        if (actor.shovedAt >= simulationTick - 16 && fixedWalker(actor)) {
            holdPosition(actor);
            return true;
        }
        double speed = Compat1201.clamp(row.speed, .7, 1.7);
        if (followDetour(row, actor, r, h, time, dt, speed)) return true;
        var target = PathBranches.project(row, actor.x, actor.z, r + .12);
        if (target != null) {
            double distance = Math.hypot(target[0] - actor.x, target[1] - actor.z);
            double heading = Math.atan2(target[0] - actor.x, target[1] - actor.z);
            if (stepAside(row, actor, heading, r, h, time, dt, Math.min(speed * dt, distance))) return true;
        }
        if (simulationTick >= detour.retryAt && routeSearchesLeft > 0 && remainingQueries() >= 4) {
            routeSearchesLeft--;
            detour.retryAt = simulationTick + 16 + (actor.body.id & 7);
            detour.route = CrowdDetour.escape(new CrowdDetour.Point(actor.x, actor.y, actor.z),
                    point -> PathBranches.inside(row, point.x(), point.z(), r) ? 0 : 1,
                    (from, x, z) -> trace(from.x(), from.y(), from.z(), x, z, r, h, row.ground, null),
                    () -> remainingQueries() > 0);
            if (followDetour(row, actor, r, h, time, dt, speed)) return true;
        }
        holdPosition(actor);
        return true;
    }

    private static boolean sitAtSeat(CrowdData.Emitter row, Agent actor, int index, int influence, double time) {
        boolean allowed = CrowdSeat.enabled() && CrowdRoster.mount(row, index) == null
                && !actor.floating && !actor.standing && row.ground
                && !InvertedZones.inside(row, actor.x, actor.y, actor.z, actor.body.radius)
                && PointInfluence.aversionAt(row, actor.x, actor.y, actor.z) == null
                && !(influence > 0 && interactionArea(actor, Math.min(3, influence)));
        if (actor.seat != null) {
            boolean intact = actor.seat.equals(CrowdSeat.spot(world, actor.seat.block()));
            if (intact && (simulationTick < actor.sittingAt || allowed && actor.sittingUntil > simulationTick)) {
                holdPosition(actor);
                SPACING.reserve(actor.body, actor.fx, actor.fz);
                return true;
            }
            if (leaveSeat(actor, time)) return true;
            if (intact && allowed) {
                actor.sittingUntil = simulationTick + 8;
                holdPosition(actor);
                SPACING.reserve(actor.body, actor.fx, actor.fz);
                return true;
            }
            actor.seat = null;
            actor.seatOrigin = null;
            actor.sittingUntil = 0;
        }
        if (!allowed) return false;
        var below = BlockPos.containing(actor.x, actor.y - .10, actor.z);
        if (below.equals(actor.sampledSeat) || simulationTick < actor.seatRetry) return false;
        actor.sampledSeat = below;
        if (!world.getFluidState(BlockPos.containing(actor.x, actor.y + .08, actor.z)).isEmpty()) return false;
        CrowdSeat.Spot target = null;
        double best = 1.2 * 1.2;
        for (int vertical = -1; vertical <= 1; vertical++) {
            for (int sx = -1; sx <= 1; sx++) for (int sz = -1; sz <= 1; sz++) {
                var spot = CrowdSeat.spot(world, below.offset(sx, vertical, sz));
                if (spot == null || Math.abs(spot.y() - actor.y) > 1.05
                        || !offSeatColumn(spot.block(), actor.x, actor.z, actor.body.radius)) continue;
                double dx = spot.x() - actor.x, dz = spot.z() - actor.z, dy = spot.y() - actor.y;
                double distance = dx * dx + dz * dz + dy * dy * .5;
                if (distance >= best) continue;
                target = spot;
                best = distance;
            }
        }
        if (target == null || ThreadLocalRandom.current().nextInt(100) >= CrowdSeat.chance()) return false;
        double x = target.x(), z = target.z();
        SPACING.nearby(actor.body, actor.x, actor.y, actor.z, NEIGHBORS);
        if (!SPACING.permits(actor.body, NEIGHBORS, actor.x, actor.z, x - actor.x, z - actor.z)) return false;
        double floor = trace(actor.x, actor.y, actor.z, x, z, actor.body.radius, actor.body.height, true, actor);
        if (!Double.isFinite(floor) || floor < target.block().getY() - .08 || floor > target.block().getY() + 1.55) return false;
        if (Double.isFinite(target.facing()) && floor > target.y() + .10) return false;
        actor.seat = target;
        actor.seatOrigin = new CrowdDetour.Point(actor.x, actor.y, actor.z);
        double anchor = target.height() == CrowdSeat.Height.HALF ? target.y() : Math.max(target.y(), floor);
        actor.seatLift = anchor - floor;
        actor.fx = x; actor.fy = floor; actor.fz = z;
        actor.lookDuration = 0;
        actor.facingPlayer = false;
        actor.sittingAt = simulationTick + 7;
        actor.sittingUntil = actor.sittingAt + ThreadLocalRandom.current().nextInt(200, 401);
        actor.seatRetry = actor.sittingUntil + 60;
        transition(actor, time, 0);
        actor.transitionDuration = .30;
        if (Double.isFinite(target.facing())) actor.toYaw = CrowdFlow.rotate(actor.fromYaw, target.facing(), Math.PI);
        actor.stepMotion = true;
        SPACING.reserve(actor.body, x, z);
        return true;
    }

    private static boolean sleepInBed(CrowdData.Emitter row, Agent actor, int index, int influence, double time) {
        var spawn = SpawnPoints.assignment(row, index);
        boolean nightAllowed = CrowdRoster.mount(row, index) == null && !actor.floating && !actor.standing && row.ground
                && (spawn == null || spawn.mode() != InfoPoints.SpawnMode.IDLE)
                && CrowdBed.isNight(world)
                && !InvertedZones.inside(row, actor.x, actor.y, actor.z, actor.body.radius)
                && PointInfluence.aversionAt(row, actor.x, actor.y, actor.z) == null
                && !(influence > 0 && interactionArea(actor, Math.min(3, influence)));
        if (actor.bed != null) {
            boolean intact = actor.bed.equals(CrowdBed.spot(world, actor.bed.head()));
            if (intact && (simulationTick < actor.sleepingAt || nightAllowed && actor.sleepingUntil > simulationTick)) {
                holdPosition(actor);
                SPACING.reserve(actor.body, actor.fx, actor.fz);
                return true;
            }
            if (leaveBed(actor, time)) return true;
            if (intact && nightAllowed) {
                actor.sleepingUntil = simulationTick + 10;
                holdPosition(actor);
                SPACING.reserve(actor.body, actor.fx, actor.fz);
                return true;
            }
            OCCUPIED_BEDS.remove(actor.bed.head());
            actor.bed = null;
            actor.bedOrigin = null;
            actor.sleepingUntil = 0;
        }
        if (!nightAllowed) return false;
        var below = BlockPos.containing(actor.x, actor.y - .10, actor.z);
        if (below.equals(actor.sampledBed) || simulationTick < actor.bedRetry) return false;
        actor.sampledBed = below;
        if (!world.getFluidState(BlockPos.containing(actor.x, actor.y + .08, actor.z)).isEmpty()) return false;
        CrowdBed.BedSpot target = null;
        double best = 2.6 * 2.6;
        for (int vertical = -1; vertical <= 1; vertical++) {
            for (int sx = -2; sx <= 2; sx++) for (int sz = -2; sz <= 2; sz++) {
                var spot = CrowdBed.spot(world, below.offset(sx, vertical, sz));
                if (spot == null || OCCUPIED_BEDS.contains(spot.head())
                        || Math.abs(spot.y() - actor.y) > 1.25
                        || !offBed(spot, actor.x, actor.z, actor.body.radius)) continue;
                double dx = spot.x() - actor.x, dz = spot.z() - actor.z, dy = spot.y() - actor.y;
                double distance = dx * dx + dz * dz + dy * dy * .5;
                if (distance >= best) continue;
                target = spot;
                best = distance;
            }
        }
        if (target == null) return false;
        double x = target.x(), z = target.z();
        SPACING.nearby(actor.body, actor.x, actor.y, actor.z, NEIGHBORS);
        if (!SPACING.permits(actor.body, NEIGHBORS, actor.x, actor.z, x - actor.x, z - actor.z)) return false;
        double floor = traceOpeningDoors(actor.x, actor.y, actor.z, x, z, actor.body.radius, actor.body.height, true, actor, false);
        if (!Double.isFinite(floor) || floor < target.head().getY() - .08 || floor > target.head().getY() + 1.55) return false;
        OCCUPIED_BEDS.add(target.head());
        actor.bed = target;
        actor.bedOrigin = new CrowdDetour.Point(actor.x, actor.y, actor.z);
        actor.seatLift = Math.max(target.y(), floor) - floor;
        actor.fx = x; actor.fy = floor; actor.fz = z;
        actor.lookDuration = 0;
        actor.facingPlayer = false;
        actor.sleepingAt = simulationTick + 7;
        actor.sleepingUntil = actor.sleepingAt + ThreadLocalRandom.current().nextInt(1200, 3600);
        actor.bedRetry = actor.sleepingUntil + 120;
        transition(actor, time, 0);
        actor.transitionDuration = .35;
        actor.toYaw = CrowdFlow.rotate(actor.fromYaw, target.facing(), Math.PI);
        actor.stepMotion = true;
        SPACING.reserve(actor.body, x, z);
        return true;
    }

    private static boolean offBed(CrowdBed.BedSpot bed, double x, double z, double r) {
        return offSeatColumn(bed.head(), x, z, r) && offSeatColumn(bed.foot(), x, z, r);
    }

    private static boolean leaveBed(Agent a, double time) {
        var bed = a.bed;
        double r = a.body.radius;
        SPACING.nearby(a.body, a.x, a.y, a.z, 2.0, NEIGHBORS);
        var origin = a.bedOrigin;
        if (origin != null && bedExit(a, bed, origin.x(), origin.z(), r, time)) return true;
        double reach = .58 + r;
        for (BlockPos block : new BlockPos[]{bed.foot(), bed.head()}) {
            double cx = block.getX() + .5, cz = block.getZ() + .5;
            for (int side = 0; side < 4; side++) {
                double direction = side * Math.PI / 2;
                double x = cx + Math.sin(direction) * reach, z = cz + Math.cos(direction) * reach;
                if (bedExit(a, bed, x, z, r, time)) return true;
            }
        }
        return false;
    }

    private static boolean bedExit(Agent a, CrowdBed.BedSpot bed, double x, double z, double r, double time) {
        if (!offBed(bed, x, z, r) || !SPACING.permits(a.body, NEIGHBORS, a.x, a.z, x - a.x, z - a.z)) return false;
        double floor = traceOpeningDoors(a.x, a.y, a.z, x, z, r, a.body.height, true, a, false);
        if (!Double.isFinite(floor) || floor > a.y + Math.max(0.55, DiffuserData.climb(domain)) + 0.05
                || CrowdBed.spot(world, BlockPos.containing(x, floor - .08, z)) != null) return false;
        OCCUPIED_BEDS.remove(bed.head());
        a.fx = x; a.fy = floor; a.fz = z;
        a.flow.heading = Math.atan2(x - a.x, z - a.z);
        a.sleepingUntil = 0;
        a.bed = null;
        a.bedOrigin = null;
        a.bedRetry = simulationTick + 120;
        a.detour.reset();
        if (domain.isLine()) PathBranches.attach(domain, a.flow, x, floor, z);
        transition(a, time, 1.9);
        a.transitionDuration = Math.max(.24, a.transitionDuration);
        a.stepMotion = true;
        SPACING.reserve(a.body, x, z);
        return true;
    }

    private static boolean offSeatColumn(BlockPos seat, double x, double z, double r) {
        return x + r <= seat.getX() || x - r >= seat.getX() + 1
                || z + r <= seat.getZ() || z - r >= seat.getZ() + 1;
    }

    private static boolean leaveSeat(Agent a, double time) {
        var block = a.seat.block();
        double r = a.body.radius;
        SPACING.nearby(a.body, a.x, a.y, a.z, 1.5, NEIGHBORS);
        var origin = a.seatOrigin;
        if (origin != null && seatExit(a, block, origin.x(), origin.z(), r, time)) return true;
        double centerX = block.getX() + .5, centerZ = block.getZ() + .5;
        double reach = .56 + r;
        double facing = Double.isFinite(a.seat.facing()) ? a.seat.facing() : a.flow.heading;
        int first = (int)Math.round(facing / (Math.PI / 2));
        for (int side : new int[]{0, 1, -1, 2}) {
            double direction = (first + side) * Math.PI / 2;
            double x = centerX + Math.sin(direction) * reach, z = centerZ + Math.cos(direction) * reach;
            if (seatExit(a, block, x, z, r, time)) return true;
        }
        return false;
    }

    private static boolean seatExit(Agent a, BlockPos block, double x, double z, double r, double time) {
        if (!offSeatColumn(block, x, z, r) || !SPACING.permits(a.body, NEIGHBORS, a.x, a.z, x - a.x, z - a.z)) return false;
        double floor = trace(a.x, a.y, a.z, x, z, r, a.body.height, true, a);
        if (!Double.isFinite(floor) || floor > a.y + Math.max(0.55, DiffuserData.climb(domain)) + 0.05
                || CrowdSeat.spot(world, BlockPos.containing(x, floor - .08, z)) != null) return false;
        a.fx = x; a.fy = floor; a.fz = z;
        a.flow.heading = Math.atan2(x - a.x, z - a.z);
        a.sittingUntil = 0;
        a.seat = null;
        a.seatOrigin = null;
        a.seatRetry = simulationTick + 60;
        a.detour.reset();
        if (domain.isLine()) PathBranches.attach(domain, a.flow, x, floor, z);
        transition(a, time, 1.9);
        a.transitionDuration = Math.max(.24, a.transitionDuration);
        a.stepMotion = true;
        SPACING.reserve(a.body, x, z);
        return true;
    }

    private static boolean avoidCreate(CrowdData.Emitter row, Agent actor, AABB shape, double time, double dt) {
        var body = actor.body;
        double heading = CreateObstacles.escapeHeading(bodyBox(actor.x, actor.y, actor.z, body.radius, body.height), shape);
        double speed = actor.floating ? CrowdWater.SWIM_SPEED : CrowdPace.repulsionSpeed(row.speed, .25, 3);
        double distance = speed * dt;
        for (double turn : AVOID_TURNS) {
            double direction = heading + turn;
            double dx = Math.sin(direction) * distance, dz = Math.cos(direction) * distance;
            if (!CrowdSpacing.permits(body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double x = actor.x + dx, z = actor.z + dz;
            double floor = trace(actor.x, actor.y, actor.z, x, z, body.radius, body.height, row.ground, actor, true);
            if (!Double.isFinite(floor)) continue;
            actor.fx = x; actor.fy = floor; actor.fz = z;
            actor.facingPlayer = false;
            actor.lookDuration = 0;
            actor.flow.heading = direction;
            actor.runEffort = actor.floating ? 0 : .65;
            transition(actor, time, speed);
            return true;
        }
        return false;
    }

    private static Agent actingLeader(CrowdData.Emitter row, Group group, Formation team, int members) {
        Agent first = group.agents.get(team.first);
        if (first != null && !isRagdolled(row, team.first)) return first;
        int limit = Math.min(members, team.members.length);
        for (int s = 0; s < limit; s++) {
            int idx = team.members[s];
            if (isRagdolled(row, idx)) continue;
            Agent candidate = group.agents.get(idx);
            if (candidate != null) return candidate;
        }
        return null;
    }

    private static void planFormations(CrowdData.Emitter row, Group group, double time, List<CrowdSampler.Ghost> ghosts,
                                       Vec3 viewer, double activeRadius, int influence) {
        for (var team : group.formations) Arrays.fill(team.seeds, null);
        for (int i = 0; i < ghosts.size(); i++) {
            var ghost = ghosts.get(i);
            var team = assigned(group, ghost.idx());
            if (team == null) continue;
            int slot = group.teamSlot[ghost.idx()];
            team.seeds[slot] = ghost;
            team.outputIndices[slot] = i;
            group.output[i] = null;
        }
        int start = Math.floorMod(simulationTick, group.formations.size());
        boolean combatMode = WorldSystem.ragdollCombat;
        for (int i = 0; i < group.formations.size(); i++) {
            var team = group.formations.get((start + i) % group.formations.size());
            if (team.origin == null) continue;
            int members = 0;
            int leadSlot = -1;
            for (int s = 0; s < team.seeds.length; s++) {
                if (team.seeds[s] != null) {
                    members = s + 1;
                    if (leadSlot < 0 && !isRagdolled(row, team.members[s])) leadSlot = s;
                }
            }
            if (leadSlot < 0) continue;
            int leadIdx = team.members[leadSlot];
            if (combatMode && simulationTick >= team.alertRetry && !isFormationAggroed(group, team, simulationTick)
                    && !teamAway(group,team,members)) {
                int alertTarget = -1;
                long alertDeadline = simulationTick + 160;
                Agent lead = group.agents.get(leadIdx);
                double sx = lead != null ? lead.x : team.seeds[leadSlot].x();
                double sy = lead != null ? lead.y : team.seeds[leadSlot].y();
                double sz = lead != null ? lead.z : team.seeds[leadSlot].z();
                // Protect nearby panicked civilians in the group first
                for (Agent civ : group.agents.values()) {
                    if (civ == null || civ.retaliateAggro || civ.outsideSince >= 0 || !isAggroed(civ, simulationTick) || civ.aggroPlayer < 0) continue;
                    double dx = civ.x - sx, dz = civ.z - sz;
                    if (Math.abs(civ.y - sy) <= 5.0 && dx * dx + dz * dz <= 24.0 * 24.0) {
                        alertTarget = civ.aggroPlayer;
                        alertDeadline = civ.aggroUntil;
                        break;
                    }
                }
                if (alertTarget < 0 && hostileScanHook != null) {
                    boolean anyGun = false;
                    if (gunCheckHook != null) {
                        for (int s = 0; s < members; s++) {
                            if (team.seeds[s] != null && !isRagdolled(row, team.members[s])
                                    && gunCheckHook.hasGun(row, team.members[s])) { anyGun = true; break; }
                        }
                    }
                    alertTarget = hostileScanHook.nearestHostile(row, sx, sy, sz, anyGun ? 24.0 : 18.0);
                }
                if (alertTarget >= 0) {
                    long until = alertDeadline;
                    for (int member : team.members) {
                        if (!isRagdolled(row, member)) markRetaliateAgent(group.agents.get(member), alertTarget, until);
                    }
                } else {
                    // Throttle peaceful formation alert scans to ~5Hz staggered across squads
                    team.alertRetry = simulationTick + 4 + (team.first & 3);
                }
            }
            if (isFormationAggroed(group, team, simulationTick) || isFormationRallied(group, team, simulationTick) || teamAway(group,team,members)) {
                freeRouteActive = true;
                try {
                    if (isFormationAggroed(group,team,simulationTick)
                            && tacticalAdvanceFormation(row,group,team,members,time,activeRadius,viewer)) continue;
                    if (isFormationRallied(group,team,simulationTick)
                            && rallyAdvanceFormation(row,group,team,members,time)) continue;
                    if (teamAway(group,team,members)) {
                        returnFormation(row,group,team,members,time);
                        continue;
                    }
                } finally { freeRouteActive = false; }
            }
            double pivotX = team.flow == null ? team.origin.x() : team.x;
            double pivotY = team.flow == null ? team.origin.y() : team.y;
            double pivotZ = team.flow == null ? team.origin.z() : team.z;
            boolean finishing = time + 1e-8 < team.movingUntil;
            boolean active = WorldSystem.activeEnabled && (cameraActivity ? simulationTick <= team.activityViewUntil
                    : viewer.distanceToSqr(pivotX, pivotY, pivotZ) <= activeRadius * activeRadius);
            if (!spawnFormation(row, group, team, members, active, time)) {
                if (actingLeader(row, group, team, members) == null) continue;
            }
            var teamSpawn = SpawnPoints.assignment(row, team.first);
            boolean formationFreeRoute = teamSpawn != null && teamSpawn.mode() == InfoPoints.SpawnMode.ROUTE
                    && !teamSpawn.waypoints().isEmpty();
            Agent leaderActor = actingLeader(row, group, team, members);
            boolean leaderSupported = false;
            for (int slot = 0; slot < members; slot++) {
                if (team.seeds[slot] == null || isRagdolled(row, team.members[slot])) continue;
                Agent actor = group.agents.get(team.members[slot]);
                if (actor == null) continue;
                display(actor, time);
                boolean actorMoving = actor.trackCount > 0 && time + 1e-8 < actor.transitionStart + actor.transitionDuration;
                if (!actorMoving && active && remainingQueries() > 0) {
                    actor.x = actor.renderX; actor.y = actor.renderY; actor.z = actor.renderZ;
                    boolean supported = settle(actor, actor.body.radius, actor.body.height, row.ground, time, .1);
                    if (actor == leaderActor) leaderSupported = supported;
                }
                actor.seen = simulationTick;
                actor.standing = false;
                actor.freeRoute = formationFreeRoute;
                actor.active = active || finishing || cameraActivity && actorMoving;
                actor.formationFocus = active && !actor.floating
                        ? PointInfluence.interestFocus(row, team.members[slot], actor.renderX, actor.renderY, actor.renderZ) : null;
                if (!actor.active) actor.frozen = pose(actor, team.seeds[slot]);
                if (!actor.hidden) registerBody(actor);
            }
            if (active) team.plannedAt = simulationTick;
            if (active) {
                freeRouteActive = formationFreeRoute;
                try {
                    if (team.passage == null && plotFrame == null && formationNeedsRoom(group, team, members)) {
                        team.passage = new Passage(false);
                        team.detour.reset();
                        team.passing = null;
                    }
                    if (team.passage != null) escapeAndRegroup(row, group, team, members, time);
                    if (team.passage == null) {
                        if (!finishing && leaderSupported) advanceFormation(row, group, team, members, time, influence);
                        followFormation(row, group, team, members, time);
                    }
                } finally {
                    freeRouteActive = false;
                }
            }
            for (int slot = 0; slot < members; slot++) {
                if (team.seeds[slot] == null || isRagdolled(row, team.members[slot])) continue;
                Agent actor = group.agents.get(team.members[slot]);
                if (actor == null || actor.hidden) continue;
                group.output[team.outputIndices[slot]] = team.seeds[slot];
                if (actor.active) group.activeCount++;
            }
        }
    }

    /** Collects all live hostile &amp; wanted combat targets near (cx, cy, cz) into SPLIT_* scratch buffers. */
    private static int collectCandidateTargets(Minecraft mc, CrowdData.Emitter row,
                                               double cx, double cy, double cz, int seedTargetId, double range) {
        int count = 0;
        if (mc == null || mc.level == null) return 0;
        String scope = WantedTracker.CLIENT.scopeFor(row, cx, cz);

        // 1. Seed target if alive and in valid engagement range (commanded focus target bypasses faction & wanted!)
        if (seedTargetId >= 0 && resolveTargetPosition(mc, seedTargetId)) {
            if (isCommandedTarget(seedTargetId)) {
                double dCmd = Math.hypot(TARGET_XYZ[0] - cx, TARGET_XYZ[2] - cz);
                if (dCmd <= 180.0) {
                    SPLIT_IDS[0] = seedTargetId;
                    SPLIT_X[0] = TARGET_XYZ[0];
                    SPLIT_Z[0] = TARGET_XYZ[2];
                    SPLIT_PRIO[0] = 10.0;
                    return 1;
                }
            }
            boolean validSeed = playerTarget(seedTargetId)
                    ? WantedTracker.CLIENT.isWanted(scope, seedTargetId, simulationTick)
                    : (Math.hypot(TARGET_XYZ[0] - cx, TARGET_XYZ[2] - cz) <= 38.0 && Math.abs(TARGET_XYZ[1] - cy) <= 10.0);
            if (validSeed) {
                SPLIT_IDS[count] = seedTargetId;
                SPLIT_X[count] = TARGET_XYZ[0];
                SPLIT_Z[count] = TARGET_XYZ[2];
                SPLIT_PRIO[count] = playerTarget(seedTargetId) ? 3.5 : 0.0;
                count++;
            }
        }

        // 2. All other wanted players active in this scope
        for (int pid : WantedTracker.CLIENT.activeWantedPlayers(simulationTick)) {
            if (count >= MAX_SPLIT_TARGETS || containsId(SPLIT_IDS, count, pid)) continue;
            if (!WantedTracker.CLIENT.isWanted(scope, pid, simulationTick)) continue;
            if (!resolveTargetPosition(mc, pid)) continue;
            if (Math.hypot(TARGET_XYZ[0] - cx, TARGET_XYZ[2] - cz) > 38.0) continue;
            SPLIT_IDS[count] = pid;
            SPLIT_X[count] = TARGET_XYZ[0];
            SPLIT_Z[count] = TARGET_XYZ[2];
            SPLIT_PRIO[count] = 3.5;
            count++;
        }

        // 3. All nearby living hostile mobs (enables multi-mob & mob+player force splitting!)
        if (hostileListHook != null && count < MAX_SPLIT_TARGETS) {
            hostileListHook.collectHostiles(row, cx, cy, cz, range, SPLIT_HOSTILE_IDS);
            for (int i = 0, n = SPLIT_HOSTILE_IDS.size(); i < n && count < MAX_SPLIT_TARGETS; i++) {
                int mid = SPLIT_HOSTILE_IDS.get(i);
                if (containsId(SPLIT_IDS, count, mid)) continue;
                if (!resolveTargetPosition(mc, mid)) continue;
                net.minecraft.world.entity.Entity mobEnt = mc.level.getEntity(mid);
                double prio = (mobEnt instanceof net.minecraft.world.entity.monster.RangedAttackMob) ? 1.5 : 0.0;
                SPLIT_IDS[count] = mid;
                SPLIT_X[count] = TARGET_XYZ[0];
                SPLIT_Z[count] = TARGET_XYZ[2];
                SPLIT_PRIO[count] = prio;
                count++;
            }
        }
        return count;
    }

    private static boolean containsId(int[] ids, int count, int id) {
        for (int i = 0; i < count; i++) if (ids[i] == id) return true;
        return false;
    }

    private static int indexOfId(int[] ids, int count, int id) {
        for (int i = 0; i < count; i++) if (ids[i] == id) return i;
        return -1;
    }

    /**
     * Maintains tactical formation cohesion and deploys multi-target force-splitting, vanguard shield-walls,
     * flanking/pincer maneuvers, and crescent firing lines in Ragdoll Combat mode.
     */
    private static boolean tacticalAdvanceFormation(CrowdData.Emitter row, Group group, Formation team,
                                                    int members, double time, double activeRadius, Vec3 viewer) {
        Minecraft mc = Minecraft.getInstance();
        double pivotX = team.flow == null ? team.origin.x() : team.x;
        double pivotY = team.flow == null ? team.origin.y() : team.y;
        double pivotZ = team.flow == null ? team.origin.z() : team.z;

        // Find ANY live target locked by any alive member (don't abort combat if only member #0's split target died!)
        int targetId = -1;
        long deadline = simulationTick + 160;
        for (int s = 0; s < members; s++) {
            Agent a = group.agents.get(team.members[s]);
            if (isAggroed(a, simulationTick) && a.aggroPlayer >= 0 && resolveTargetPosition(mc, a.aggroPlayer)) {
                targetId = a.aggroPlayer;
                deadline = Math.max(deadline, a.aggroUntil);
                break;
            }
        }
        // Fallback: if all existing member targets just died, scan for remaining hostile/wanted targets nearby
        int candCount = collectCandidateTargets(mc, row, pivotX, pivotY, pivotZ, targetId, 26.0);
        if (candCount == 0) {
            exitFormationCombat(row, group, team, members);
            return false;
        }
        if (targetId < 0 || !containsId(SPLIT_IDS, candCount, targetId)) {
            targetId = SPLIT_IDS[0];
        }
        if (!resolveTargetPosition(mc, targetId)) {
            exitFormationCombat(row, group, team, members);
            return false;
        }
        double tx = TARGET_XYZ[0], ty = TARGET_XYZ[1], tz = TARGET_XYZ[2];
        double dxTeam = tx - pivotX, dzTeam = tz - pivotZ;
        double distTeam = Math.hypot(dxTeam, dzTeam);
        Agent anchor = group.agents.get(team.members[0]);
        boolean player = playerTarget(targetId);
        boolean commanded = isCommandedTarget(targetId);
        if (commanded) {
            if (anchor != null) anchor.outsideSince = -1;
            deadline = Math.max(deadline, activeCommandUntil);
        } else if (player) {
            if (anchor != null) anchor.outsideSince = -1;
            deadline = Long.MAX_VALUE;
        } else {
            boolean outside = distTeam > 38 || Math.abs(ty - pivotY) > 10;
            if (anchor != null) {
                if (!outside) anchor.outsideSince = -1;
                else if (anchor.outsideSince < 0) anchor.outsideSince = simulationTick;
            }
            if (outside && candCount == 1 && (anchor == null || simulationTick - anchor.outsideSince >= 20)) {
                exitFormationCombat(row, group, team, members);
                return false;
            }
        }

        boolean finishing = time + 1e-8 < team.movingUntil;
        boolean active = WorldSystem.activeEnabled && (cameraActivity ? simulationTick <= team.activityViewUntil
                : viewer.distanceToSqr(pivotX, pivotY, pivotZ) <= activeRadius * activeRadius);
        if (!spawnFormation(row, group, team, members, active, time)) {
            int present = 0;
            while (present < members && group.agents.containsKey(team.members[present])) present++;
            if (present == 0) return false;
            members = present;
        }
        if (team.flow == null) return false;
        if (team.passage != null) {
            team.passage = null;
            for (int s = 0; s < members; s++) {
                Agent a = group.agents.get(team.members[s]);
                if (a != null) {
                    a.formationEvading = false;
                    a.body.cohesive = true;
                }
            }
        }

        int rangedCount = 0, meleeCount = 0, fleeCount = 0;
        CrowdTeams.CombatRole[] slotRoles = new CrowdTeams.CombatRole[members];
        for (int s = 0; s < members; s++) {
            if (isRagdolled(row, team.members[s])) continue;
            CrowdTeams.CombatRole r = unitCombatRole(row, team.members[s]);
            slotRoles[s] = r;
            if (r == CrowdTeams.CombatRole.RANGED) rangedCount++;
            else if (r == CrowdTeams.CombatRole.FLEE) fleeCount++;
            else meleeCount++;
        }
        boolean mixedRoles = (rangedCount > 0 && meleeCount > 0) || (rangedCount == 0 && meleeCount == 0);
        boolean squadRanged = rangedCount > 0 && meleeCount == 0;

        Agent actingLead = null;
        boolean leaderSupported = false;
        Agent anyAlive = null;
        for (int slot = 0; slot < members; slot++) {
            Agent actor = group.agents.get(team.members[slot]);
            if (actor == null) continue;
            boolean dead = isRagdolled(row, team.members[slot]);
            display(actor, time);
            boolean actorMoving = actor.trackCount > 0 && time + 1e-8 < actor.transitionStart + actor.transitionDuration;
            boolean supported = false;
            if (!actorMoving && remainingQueries() > 0) {
                actor.x = actor.renderX; actor.y = actor.renderY; actor.z = actor.renderZ;
                supported = settle(actor, actor.body.radius, actor.body.height, row.ground, time, .1);
            }
            if (dead) continue;
            if (anyAlive == null) anyAlive = actor;
            if (actingLead == null && slotRoles[slot] != CrowdTeams.CombatRole.FLEE) {
                actingLead = actor;
                leaderSupported = supported || actorMoving;
            }
            actor.seen = simulationTick;
            actor.standing = false;
            actor.active = true;
            actor.hidden = false;
            actor.facingPlayer = false;
            actor.lookDuration = 0;
            actor.gazeYaw = Double.NaN;
            if (actor.away.start(actor.x, actor.z)) actor.detour.reset();
            if (actor.aggroPlayer < 0 || !containsId(SPLIT_IDS, candCount, actor.aggroPlayer)) {
                actor.aggroPlayer = targetId;
                actor.targetCommitUntil = Long.MIN_VALUE;
            }
            actor.retaliateAggro = slotRoles[slot] != CrowdTeams.CombatRole.FLEE;
            actor.aggroUntil = playerTarget(actor.aggroPlayer) ? Long.MAX_VALUE : Math.max(deadline, simulationTick + 120);
            if (!actor.hidden) registerBody(actor);
        }
        if (anyAlive == null) return false;
        if (actingLead == null) actingLead = anyAlive;

        // Multi-target force splitting: cleanly divide squad across multiple enemies instead of dogpiling one!
        if (candCount >= 2) {
            int aliveCombat = Math.max(1, meleeCount + rangedCount);
            int maxPerTarget = Math.max(2, Math.min(4, (aliveCombat + candCount - 1) / candCount));
            Arrays.fill(SPLIT_LOAD, 0, candCount, 0);
            Arrays.fill(SPLIT_SHIELD, 0, candCount, 0);
            boolean[] assignedSlot = new boolean[members];

            // Pass 1: ALWAYS honor committed live targets (zero mid-window eviction/flicker!)
            for (int slot = 0; slot < members; slot++) {
                int idx = team.members[slot];
                Agent actor = group.agents.get(idx);
                if (actor == null || actor.hidden || isRagdolled(row, idx) || slotRoles[slot] == CrowdTeams.CombatRole.FLEE) continue;
                int ci = indexOfId(SPLIT_IDS, candCount, actor.aggroPlayer);
                if (ci >= 0 && simulationTick < actor.targetCommitUntil) {
                    SPLIT_LOAD[ci]++;
                    if (hasMeleeShield(row, idx)) SPLIT_SHIELD[ci]++;
                    assignedSlot[slot] = true;
                }
            }
            // Pass 2: Assign shield-bearers first (spread shields across fronts), then remaining melee/ranged
            for (int pass = 0; pass < 2; pass++) {
                for (int slot = 0; slot < members; slot++) {
                    if (assignedSlot[slot]) continue;
                    int idx = team.members[slot];
                    Agent actor = group.agents.get(idx);
                    if (actor == null || actor.hidden || isRagdolled(row, idx) || slotRoles[slot] == CrowdTeams.CombatRole.FLEE) continue;
                    boolean isShield = hasMeleeShield(row, idx);
                    if ((pass == 0) != isShield) continue;
                    int chosen = CombatTactics.selectSplitTargetIndex(
                            SPLIT_IDS, SPLIT_X, SPLIT_Z, SPLIT_PRIO, SPLIT_LOAD, SPLIT_SHIELD,
                            candCount, actor.x, actor.z, actor.aggroPlayer, isShield, maxPerTarget);
                    if (chosen >= 0) {
                        int nextTarget = SPLIT_IDS[chosen];
                        if (actor.aggroPlayer != nextTarget) {
                            actor.aggroPlayer = nextTarget;
                            actor.lockedGoalX = actor.lockedGoalZ = Double.NaN;
                            actor.tacticalState = CombatTactics.STATE_MOVE;
                        }
                        actor.targetCommitUntil = simulationTick + CombatTactics.MIN_TARGET_COMMIT_TICKS + Math.floorMod(idx * 11, 36);
                        actor.aggroUntil = playerTarget(nextTarget) ? Long.MAX_VALUE : Math.max(deadline, simulationTick + 120);
                        SPLIT_LOAD[chosen]++;
                        if (isShield) SPLIT_SHIELD[chosen]++;
                        assignedSlot[slot] = true;
                    }
                }
            }
        }
        if (!team.trail.isInitialized()) {
            team.trail.reset(actingLead.x, actingLead.z, actingLead.renderYaw);
        }
        if (Math.hypot(team.x - actingLead.x, team.z - actingLead.z) > .25) {
            team.x = actingLead.x;
            team.y = actingLead.y;
            team.z = actingLead.z;
        }
        team.plannedAt = simulationTick;

        double targetHeading = distTeam > 1e-4 ? Math.atan2(dxTeam, dzTeam) : team.yaw;
        double wheelYaw = CrowdFlow.rotate(team.yaw, targetHeading, 0.36);
        team.columnUntil = 0;
        boolean teamHasLos = lineOfSightHook == null || lineOfSightHook.hasLos(pivotX, muzzleY(row, actingLead == null ? team.first : (int) actingLead.body.id, pivotY), pivotZ, targetId);
        if (!teamHasLos) {
            for (int s = 0; s < members; s++) {
                Agent actor = group.agents.get(team.members[s]);
                if (actor != null && !actor.hidden && !isRagdolled(row, team.members[s]) && actor.aggroPlayer >= 0
                        && lineOfSightHook.hasLos(actor.x, muzzleY(row, team.members[s], actor.y), actor.z, actor.aggroPlayer)) {
                    teamHasLos = true;
                    break;
                }
            }
        }
        if (!commanded && candCount == 1 && actingLead.away.lost(targetId, simulationTick, teamHasLos)) {
            exitFormationCombat(row, group, team, members);
            return false;
        }

        // Tactical engagement deployment: break from parade march into split targets, shield wall, flanks & crescent arc
        double deployRange = commanded ? 180.0 : (squadRanged ? 24.0 : 18.0);
        if (mixedRoles || candCount >= 2 || teamHasLos || distTeam <= deployRange) {
            boolean prevFreeRoute = freeRouteActive;
            freeRouteActive = true;
            try {
                for (int slot = 0; slot < members; slot++) {
                    int idx = team.members[slot];
                    Agent actor = group.agents.get(idx);
                    if (actor == null || actor.hidden || isRagdolled(row, idx)) continue;
                    CrowdTeams.CombatRole role = slotRoles[slot] == null ? unitCombatRole(row, idx) : slotRoles[slot];
                    int mTarget = actor.aggroPlayer >= 0 ? actor.aggroPlayer : targetId;
                    double mtx = tx, mty = ty, mtz = tz;
                    if (mTarget != targetId) {
                        if (resolveTargetPosition(mc, mTarget)) {
                            mtx = TARGET_XYZ[0]; mty = TARGET_XYZ[1]; mtz = TARGET_XYZ[2];
                        } else {
                            mTarget = targetId;
                            actor.aggroPlayer = targetId;
                        }
                    }
                    stepMemberByCombatRole(mc, row, actor, idx, slot, role, mTarget, mtx, mty, mtz, time, 0.10);
                    group.output[team.outputIndices[slot]] = team.seeds[slot];
                    if (actor.active) group.activeCount++;
                }
            } finally {
                freeRouteActive = prevFreeRoute;
            }
            if (actingLead != null) {
                team.x = actingLead.x;
                team.y = actingLead.y;
                team.z = actingLead.z;
                team.yaw = actingLead.renderYaw;
            }
            return true;
        }

        // Uniform RANGED or MELEE squad (with any FLEE members peeling away independently):
        // - RANGED: advance into firing range (~14m), NEVER rush melee, back away if target closes < 8.5m!
        // - MELEE: rush directly into melee range (~1.45m) and brawl!
        double standoff = squadRanged ? (!teamHasLos ? 2.5 : 13.5) : (teamHasLos ? 1.45 : 0.85);
        var detour = team.detour;
        if (teamHasLos && distTeam <= standoff + 1.5 && !detour.route.isEmpty()) detour.reset();
        if (!finishing && leaderSupported && remainingQueries() > 1) {
            boolean leadAnimating = actingLead.trackCount > 0 && time + 1e-8 < actingLead.transitionStart + actingLead.transitionDuration;
            if (!leadAnimating) {
                boolean prevFreeRoute = freeRouteActive;
                freeRouteActive = true;
                try {
                    if (distTeam > standoff + 0.55) {
                        double marchSpeed = !teamHasLos ? 2.65 : (squadRanged ? 2.35 : 3.05);
                        boolean moved = false;
                        while (detour.at < detour.route.size()) {
                            var wp = detour.route.get(detour.at);
                            double wdx = wp.x() - team.x, wdz = wp.z() - team.z;
                            double wd = Math.hypot(wdx, wdz);
                            if (wd <= .28) {
                                detour.at++;
                                continue;
                            }
                            double wpHeading = Math.atan2(wdx, wdz);
                            if (stepFormationLeader(row, team, actingLead, time, wpHeading, wpHeading, Math.min(marchSpeed, wd * 8.0), true, true)
                                    == FormationStep.MOVED) {
                                moved = true;
                                detour.blocked = 0;
                            } else if (++detour.blocked >= 3) {
                                detour.reset();
                            }
                            break;
                        }
                        if (!moved && detour.route.isEmpty()) {
                            double[] steerAngles = !teamHasLos
                                    ? new double[]{0.0, 0.45, -0.45, 0.90, -0.90, 1.35, -1.35}
                                    : new double[]{0.0, 0.45, -0.45, 0.90, -0.90};
                            for (int aIdx = 0; aIdx < steerAngles.length; aIdx++) {
                                double tryHeading = targetHeading + steerAngles[aIdx];
                                if (stepFormationLeader(row, team, actingLead, time, tryHeading, tryHeading, marchSpeed, aIdx > 0, true)
                                        == FormationStep.MOVED) {
                                    moved = true;
                                    detour.blocked = 0;
                                    break;
                                }
                            }
                            if (!moved && moveLeaderAroundTraffic(row, team, actingLead, time, targetHeading, marchSpeed)) {
                                moved = true;
                                detour.blocked = 0;
                            }
                            if (!moved) {
                                detour.blocked++;
                                if (detour.blocked >= 2 && simulationTick >= detour.retryAt && routeSearchesLeft > 0) {
                                    routeSearchesLeft--;
                                    detour.retryAt = simulationTick + 10 + (team.first & 7);
                                    double r = actingLead.body.radius, h = actingLead.body.height;
                                    detour.route = CrowdDetour.find(new CrowdDetour.Point(team.x, actingLead.y, team.z), tx, tz,
                                            (from,x,z) -> trace(from.x(),from.y(),from.z(),x,z,r,h,row.ground,null),
                                            () -> remainingQueries() > 0);
                                    detour.at = 0;
                                }
                                holdPosition(actingLead);
                                team.yaw = wheelYaw;
                            }
                        } else if (!moved) {
                            holdPosition(actingLead);
                            team.yaw = wheelYaw;
                        }
                    } else if (teamHasLos && squadRanged && distTeam < 8.5) {
                        double retreatHeading = targetHeading + Math.PI;
                        if (stepFormationLeader(row, team, actingLead, time, retreatHeading, retreatHeading, 2.05, true, true)
                                != FormationStep.MOVED) {
                            holdPosition(actingLead);
                            team.yaw = wheelYaw;
                        }
                    } else {
                        holdPosition(actingLead);
                        team.yaw = wheelYaw;
                    }
                } finally {
                    freeRouteActive = prevFreeRoute;
                }
            }
        }
        // Mark any FLEE members as formationEvading so followFormation doesn't pull them back toward danger
        for (int s = 0; s < members; s++) {
            Agent a = group.agents.get(team.members[s]);
            if (a != null) a.formationEvading = slotRoles[s] == CrowdTeams.CombatRole.FLEE;
        }
        followFormation(row, group, team, members, time);

        for (int slot = 0; slot < members; slot++) {
            int idx = team.members[slot];
            Agent actor = group.agents.get(idx);
            if (actor == null || actor.hidden || isRagdolled(row, idx)) continue;
            CrowdTeams.CombatRole role = slotRoles[slot] == null ? unitCombatRole(row, idx) : slotRoles[slot];
            if (role == CrowdTeams.CombatRole.FLEE) {
                stepMemberByCombatRole(mc, row, actor, idx, slot, role, targetId, tx, ty, tz, time, 0.10);
                group.output[team.outputIndices[slot]] = team.seeds[slot];
                if (actor.active) group.activeCount++;
                continue;
            }
            double mdx = tx - actor.x, mdy = ty - actor.y, mdz = tz - actor.z;
            double mDistXZ = Math.hypot(mdx, mdz);
            double aimYaw = mDistXZ > 1e-4 ? Math.atan2(mdx, mdz) : wheelYaw;
            if (shouldFaceCombatTarget(row, idx, actor, aimYaw, time, false)) {
                faceFormationMember(actor, aimYaw);
            }

            if (role == CrowdTeams.CombatRole.RANGED) {
                if (hasAnyRangedWeapon(row, idx)) {
                    processGunnerAttack(row, actor, idx, slot, targetId, mDistXZ, mdy, simulationTick);
                }
            } else if (mDistXZ <= 3.35 && Math.abs(mdy) <= 2.8 && simulationTick >= actor.attackCooldown
                    && (lineOfSightHook == null || lineOfSightHook.hasLos(actor.x, muzzleY(row, idx, actor.y), actor.z, targetId))) {
                actor.attackCooldown = simulationTick + 18;
                actor.swingUntil = simulationTick + 12;
                double ddx = mDistXZ > 1e-4 ? mdx / mDistXZ : 0.0;
                double ddz = mDistXZ > 1e-4 ? mdz / mDistXZ : 1.0;
                if (aggroStrikeHook != null) {
                    aggroStrikeHook.onStrike(row, idx, targetId, ddx, ddz, 3.5f);
                }
            }
            group.output[team.outputIndices[slot]] = team.seeds[slot];
            if (actor.active) group.activeCount++;
        }
        return true;
    }

    /** Steers & attacks for an individual combat unit according to its explicit [RANGED / MELEE / FLEE] role. */
    private static void stepMemberByCombatRole(Minecraft mc, CrowdData.Emitter row, Agent actor, int index, int slot,
                                               CrowdTeams.CombatRole role, int targetId,
                                               double tx, double ty, double tz, double time, double dt) {
        stepTacticalUnit(mc, row, actor, index, slot, role, targetId, tx, ty, tz, simulationTick, time, dt, true);
    }

    private static double resolveTargetHeading(Minecraft mc, int targetId) {
        if (mc == null || mc.level == null || targetId < 0) return Double.NaN;
        net.minecraft.world.entity.Entity ent = mc.level.getEntity(targetId);
        if (ent instanceof net.minecraft.world.entity.LivingEntity le && le.isAlive()) {
            return CombatTactics.minecraftYawToHeading(le.getYHeadRot());
        }
        return Double.NaN;
    }

    private static TargetRoster rosterFor(Minecraft mc, int targetId) {
        if (rosterBuiltTick != simulationTick) {
            rosterBuiltTick = simulationTick;
            for (TargetRoster r : TARGET_ROSTERS.values()) r.resetCounts();
            for (Group g : GROUPS.values()) {
                CrowdData.Emitter src = g.source;
                if (src == null) continue;
                for (var entry : g.agents.entrySet()) {
                    int idx = entry.getKey();
                    Agent a = entry.getValue();
                    if (a == null || a.hidden || a.body == null || !a.retaliateAggro
                            || !isAggroed(a, simulationTick) || a.aggroPlayer < 0 || isRagdolled(src, idx)) continue;
                    CrowdTeams.CombatRole role = unitCombatRole(src, idx);
                    if (role == CrowdTeams.CombatRole.FLEE) continue;
                    TargetRoster r = TARGET_ROSTERS.computeIfAbsent(a.aggroPlayer, k -> new TargetRoster());
                    if (role == CrowdTeams.CombatRole.RANGED) {
                        r.rangedIds.add(a.body.id);
                        r.rangedSumX += a.x;
                        r.rangedSumZ += a.z;
                    } else {
                        if (CrowdLoadouts.hasOffhandShield(src, idx)) {
                            r.shieldMeleeIds.add(a.body.id);
                        } else {
                            r.meleeIds.add(a.body.id);
                        }
                        // Count ONLY unmounted foot melee units near the target so pure cavalry squads never self-lock in standby!
                        if (!isMounted(src, idx)) {
                            if (resolveTargetPosition(mc, a.aggroPlayer)) {
                                double fdx = a.x - TARGET_XYZ[0], fdz = a.z - TARGET_XYZ[2];
                                if (fdx * fdx + fdz * fdz <= 6.5 * 6.5) r.footMeleeCount++;
                            } else {
                                r.footMeleeCount++;
                            }
                        }
                        r.meleeSumX += a.x;
                        r.meleeSumZ += a.z;
                    }
                }
            }
            for (TargetRoster r : TARGET_ROSTERS.values()) {
                if (r.shieldMeleeIds.size() > 1) r.shieldMeleeIds.sort(Long::compare);
                if (r.meleeIds.size() > 1) r.meleeIds.sort(Long::compare);
                // Place offhand shield-bearers at the very front of melee rank ordering (vanguard shield wall!)
                if (!r.shieldMeleeIds.isEmpty()) {
                    r.meleeIds.addAll(0, r.shieldMeleeIds);
                }
                if (r.rangedIds.size() > 1) r.rangedIds.sort(Long::compare);
            }
            TARGET_ROSTERS.entrySet().removeIf(e -> e.getValue().meleeIds.isEmpty()
                    && e.getValue().rangedIds.isEmpty() && simulationTick - e.getValue().facingTick > 100);
        }
        TargetRoster roster = TARGET_ROSTERS.computeIfAbsent(targetId, k -> new TargetRoster());
        if (roster.facingTick != simulationTick) {
            roster.facingTick = simulationTick;
            double liveHeading = resolveTargetHeading(mc, targetId);
            if (Double.isFinite(liveHeading)) {
                if (!Double.isFinite(roster.smoothFacing)) {
                    roster.smoothFacing = liveHeading;
                } else if (Math.abs(CombatTactics.wrapAngle(liveHeading - roster.smoothFacing)) > 0.38) {
                    // Calm enemy-facing adaptation: ignore small camera glances so flankers don't twitch
                    roster.smoothFacing = CrowdFlow.rotate(roster.smoothFacing, liveHeading, 0.025);
                }
            }
        }
        return roster;
    }

    /** Smoothly eases a stationary combatant's yaw toward target at full frame rate; turns alertly when threats are close. */
    private static void smoothTurnToTarget(Agent actor, double heading, double time, boolean mounted, boolean closeThreat) {
        if (actor == null || !Double.isFinite(heading)) return;
        double cur = Double.isFinite(actor.renderYaw) ? actor.renderYaw : actor.fromYaw;
        double diff = Math.abs(CombatTactics.wrapAngle(heading - cur));
        double deadband = closeThreat ? 0.05 : 0.08;
        if (diff < deadband) return;
        double retargetTol = closeThreat ? 0.11 : 0.16;
        if (actor.lookDuration > 0 && time < actor.lookStart + actor.lookDuration
                && Math.abs(CombatTactics.wrapAngle(heading - actor.lookTo)) < retargetTol) {
            return;
        }
        actor.lookFrom = cur;
        actor.lookTo = cur + CombatTactics.wrapAngle(heading - cur);
        actor.lookStart = time;
        double turnSpeed = closeThreat ? (mounted ? 4.0 : 6.2) : (mounted ? 2.8 : 4.2);
        actor.lookDuration = Compat1201.clamp(diff / turnSpeed, closeThreat ? 0.10 : 0.14,
                closeThreat ? (mounted ? 0.38 : 0.24) : (mounted ? 0.55 : 0.38));
        actor.fromYaw = cur;
        actor.toYaw = actor.lookTo;
    }

    /**
     * Unified tactical combat controller for formation &amp; solo units:
     * uses per-unit state hysteresis, staggered human reaction timers, committed waypoints,
     * asymmetric overlap yield, and smooth frame-interpolated turning so units fight tactically
     * (Pin / Pincer / Rear-Flank / Crescent Firing Line) without robotic twitching or flip-flopping.
     */
    private static boolean stepTacticalUnit(Minecraft mc, CrowdData.Emitter row, Agent actor, int index, int slot,
                                            CrowdTeams.CombatRole role, int targetId,
                                            double tx, double ty, double tz, long tick, double time, double dt,
                                            boolean respectMotionPending) {
        boolean moving = respectMotionPending && motionPending(actor, time);
        double dx = tx - actor.x, dy = ty - actor.y, dz = tz - actor.z;
        double distXZ = Math.hypot(dx, dz);
        double dirX = distXZ > 1e-4 ? dx / distXZ : 0.0;
        double dirZ = distXZ > 1e-4 ? dz / distXZ : 1.0;
        double r = actor.body.radius, h = actor.body.height;

        if (role == CrowdTeams.CombatRole.FLEE) {
            actor.aimUntil = 0;
            actor.retaliateAggro = false;
            actor.runEffort = 0.95;
            if (!moving && remainingQueries() > 1) {
                if (tick >= actor.panicBiasUntil) {
                    long seed = (index * 1103515245L + tick * 12345L) & 1023L;
                    actor.panicBias = ((seed / 1023.0) - 0.5) * 1.1;
                    actor.panicBiasUntil = tick + 24 + (index & 15);
                }
                double fleeX = distXZ > 1e-4 ? -dirX : Math.sin(index * 2.399963);
                double fleeZ = distXZ > 1e-4 ? -dirZ : Math.cos(index * 2.399963);
                double fleeSpeed = Compat1201.clamp(CrowdSpeed.pace(row, index) * 1.65, 3.2, 4.5);
                return escapeSteer(row, actor, index, r, h, fleeX, fleeZ, actor.panicBias, fleeSpeed, time, dt);
            }
            return true;
        }

        actor.facingPlayer = false;
        actor.gazeYaw = Double.NaN;
        double faceYaw = distXZ > 1e-4 ? Math.atan2(dirX, dirZ) : actor.renderYaw;
        boolean mounted = isMounted(row, index);
        TargetRoster roster = rosterFor(mc, targetId);
        long uid = actor.body.id;
        boolean targetShifted = !Double.isFinite(actor.lastTargetX)
                || Math.hypot(tx - actor.lastTargetX, tz - actor.lastTargetZ) > 2.2;

        if (role == CrowdTeams.CombatRole.RANGED) {
            actor.lastTacticalRole = -2;
            actor.shieldGuardUntil = Long.MIN_VALUE;
            boolean hasWeapon = hasAnyRangedWeapon(row, index);
            boolean hasLos = lineOfSightHook == null || lineOfSightHook.hasLos(actor.x, muzzleY(row, index, actor.y), actor.z, targetId);
            if (hasWeapon && distXZ <= 28.0) {
                processGunnerAttack(row, actor, index, slot, targetId, distXZ, dy, tick);
            }
            boolean moved = false;
            if (!moving && remainingQueries() > 1) {
                SPACING.nearbyIncludingFormation(actor.body, actor.x, actor.y, actor.z, NEIGHBORS);
                int laneSide = (hasLos && tick >= actor.tacticalCommitUntil)
                        ? CombatTactics.firingLaneBlockedSide(actor.body, NEIGHBORS, actor.x, actor.z, tx, tz) : 0;

                int rCount = Math.max(1, roster.rangedIds.size());
                int rRank = TargetRoster.rankOf(roster.rangedIds, uid);
                double anchor = !roster.rangedIds.isEmpty()
                        ? Math.atan2(roster.rangedSumX / rCount - tx, roster.rangedSumZ / rCount - tz)
                        : Math.atan2(actor.x - tx, actor.z - tz);
                CombatTactics.computeRangedGoal(uid, actor.x, actor.z, mounted, tx, tz, anchor,
                        rRank, rCount, !roster.meleeIds.isEmpty(), laneSide, actor.tacticalStall, TACTICAL_GOAL);
                double retreatTrigger = TACTICAL_GOAL[2];
                double retreatExit = TACTICAL_GOAL[3];
                double maxFire = TACTICAL_GOAL[4];

                // Refresh committed crescent destination on staggered per-unit timer (zero lockstep twitching)
                if (!Double.isFinite(actor.lockedGoalX) || targetShifted || tick >= actor.nextTacticalThink || laneSide != 0) {
                    actor.lockedGoalX = TACTICAL_GOAL[0];
                    actor.lockedGoalZ = TACTICAL_GOAL[1];
                    actor.lastTargetX = tx;
                    actor.lastTargetZ = tz;
                    actor.nextTacticalThink = tick + 16 + Math.floorMod(index * 7, 15);
                }
                double gx = actor.lockedGoalX, gz = actor.lockedGoalZ;
                double toGoalX = gx - actor.x, toGoalZ = gz - actor.z;
                double toGoalDist = Math.hypot(toGoalX, toGoalZ);

                // Hysteresis state machine: eliminates 8.5m back-and-forth 180-degree flip-flopping!
                if (actor.tacticalState == CombatTactics.STATE_KITE) {
                    if (distXZ >= retreatExit || (tick >= actor.tacticalCommitUntil && distXZ >= retreatTrigger + 1.8) || !hasLos) {
                        actor.tacticalState = CombatTactics.STATE_HOLD;
                        actor.tacticalCommitUntil = tick + 16 + Math.floorMod(index * 5, 10);
                    }
                } else if (actor.tacticalState == CombatTactics.STATE_MOVE) {
                    if (hasLos && distXZ < retreatTrigger && (distXZ < 4.5 || tick >= actor.fireReadyTick)) {
                        actor.tacticalState = CombatTactics.STATE_KITE;
                        actor.tacticalCommitUntil = tick + 18 + Math.floorMod(index * 5, 10);
                    } else if (hasLos && distXZ <= maxFire - 2.2 && toGoalDist <= 2.2 && laneSide == 0) {
                        actor.tacticalState = CombatTactics.STATE_HOLD;
                        actor.tacticalCommitUntil = tick + 18 + Math.floorMod(index * 5, 12);
                    }
                } else { // STATE_HOLD
                    if (hasLos && distXZ < retreatTrigger && (distXZ < 4.5 || tick >= actor.fireReadyTick)) {
                        actor.tacticalState = CombatTactics.STATE_KITE;
                        actor.tacticalCommitUntil = tick + 18 + Math.floorMod(index * 5, 10);
                    } else if (!hasLos || distXZ > maxFire || (tick >= actor.tacticalCommitUntil && (laneSide != 0 || toGoalDist > 4.0))) {
                        actor.tacticalState = CombatTactics.STATE_MOVE;
                        actor.tacticalCommitUntil = tick + 14 + Math.floorMod(index * 3, 10);
                    }
                }

                double speedVar = 1.0 + CombatTactics.unitVariance(uid, 71) * 0.08;
                if (actor.tacticalState == CombatTactics.STATE_KITE) {
                    actor.detour.reset();
                    double retX = toGoalDist > 1.0 ? (toGoalX / toGoalDist) * 0.72 - dirX * 0.28 : -dirX;
                    double retZ = toGoalDist > 1.0 ? (toGoalZ / toGoalDist) * 0.72 - dirZ * 0.28 : -dirZ;
                    moved = escapeSteer(row, actor, index, r, h, retX, retZ, 0.0, (mounted ? 2.85 : 2.30) * speedVar, time, dt);
                } else if (actor.tacticalState == CombatTactics.STATE_MOVE) {
                    double rSpeed = (mounted ? 2.75 : 2.35) * speedVar;
                    double navX = (!hasLos && distXZ > 14.0) ? tx : gx;
                    double navZ = (!hasLos && distXZ > 14.0) ? tz : gz;
                    if (!actor.detour.route.isEmpty() && (!hasLos || toGoalDist > 2.2)) {
                        moved = followDetour(row, actor, r, h, time, dt, rSpeed);
                    }
                    if (!moved) {
                        double mx = (!hasLos && distXZ > 14.0) ? dirX : (toGoalDist > 0.3 ? toGoalX / toGoalDist : dirX);
                        double mz = (!hasLos && distXZ > 14.0) ? dirZ : (toGoalDist > 0.3 ? toGoalZ / toGoalDist : dirZ);
                        moved = escapeSteer(row, actor, index, r, h, mx, mz, 0.0, rSpeed, time, dt);
                    }
                    if (!moved || (!hasLos && actor.tacticalStall >= 3)) {
                        boolean det = stepCombatDetour(row, actor, index, r, h, navX, navZ, rSpeed, tick, time, dt);
                        if (det) moved = true;
                    }
                } else {
                    actor.detour.reset();
                    // Planted firing stance: only yield calmly if heavily clipped AND higher-ID (zero mutual ping-pong!)
                    double yieldPen = tick >= actor.tacticalCommitUntil
                            ? CombatTactics.asymmetricOverlapPush(actor.body, NEIGHBORS, actor.x, actor.z, TACTICAL_SEP) : 0.0;
                    if (yieldPen > 0.16 && Math.hypot(TACTICAL_SEP[0], TACTICAL_SEP[1]) > 0.05) {
                        moved = escapeSteer(row, actor, index, r, h, TACTICAL_SEP[0], TACTICAL_SEP[1], 0.0, 1.65, time, dt);
                        actor.tacticalCommitUntil = tick + 16;
                    } else {
                        holdPosition(actor);
                        moved = true;
                    }
                }
                if (!moved) actor.tacticalStall = Math.min(20, actor.tacticalStall + 2);
                else actor.tacticalStall = Math.max(0, actor.tacticalStall - 1);
            } else {
                moved = true;
            }
            if (!motionPending(actor, time)) {
                smoothTurnToTarget(actor, faceYaw, time, mounted, distXZ <= 8.5);
            }
            return moved;
        }

        // MELEE: Cavalry Lance Charge (mounted) + Shield Vanguard + Pin/Pincer/Rear-Flank + Active Outer Reserves
        actor.aimUntil = 0;
        boolean hasShield = CrowdLoadouts.hasOffhandShield(row, index);
        if (hasShield && distXZ <= 11.0 && tick >= actor.shieldDisabledUntil) {
            actor.shieldGuardUntil = Math.max(actor.shieldGuardUntil, tick + 12);
        }
        boolean hasMeleeLos = lineOfSightHook == null || lineOfSightHook.hasLos(actor.x, muzzleY(row, index, actor.y), actor.z, targetId);

        // #4 & #2 Heavy Cavalry Outer Standby + Lane-Scouted Lance Charge + Rapid Post-Charge Withdrawal
        if (mounted && actor.tacticalStall < 8 && Math.abs(dy) <= 3.8 && (hasMeleeLos || distXZ <= 22.0)) {
            if (!moving && remainingQueries() > 1) {
                SPACING.nearbyIncludingFormation(actor.body, actor.x, actor.y, actor.z, NEIGHBORS);
                // Pass unmounted foot melee count only so pure cavalry squads never mistake fellow riders for an infantry wall!
                CombatTactics.evaluateCavalryLane(actor.body, NEIGHBORS, actor.x, actor.z, tx, tz, roster.footMeleeCount, CAV_LANE);
                boolean laneClear = CAV_LANE[0] > 0.5;
                boolean hasOpenFlank = CAV_LANE[1] > 0.5;
                double openApproachAngle = CAV_LANE[2];

                int prevCavState = actor.cavState;
                double curCavHead = Double.isFinite(actor.cavChargeHeading) ? actor.cavChargeHeading : actor.renderYaw;
                CombatTactics.stepCavalryCharge(uid, actor.cavState, curCavHead, actor.cavSpeed,
                        tick >= actor.cavStateUntil, actor.x, actor.z, tx, tz, dt,
                        laneClear, hasOpenFlank, openApproachAngle, CAV_STATE);
                int nextCavState = (int) CAV_STATE[0];
                double nextCavHead = CAV_STATE[1];
                double nextCavSpeed = CAV_STATE[2];
                boolean chargeImpact = CAV_STATE[3] > 0.5;
                double dustIntensity = CAV_STATE[4];
                double dmgMult = CAV_STATE[5];

                if (nextCavState != prevCavState) {
                    if (nextCavState == CombatTactics.CAV_GALLOP) {
                        actor.cavStateUntil = tick + 65;
                    } else if (nextCavState == CombatTactics.CAV_OVERSHOOT) {
                        actor.cavStateUntil = tick + 28 + Math.floorMod(index * 5, 11);
                    } else {
                        actor.cavStateUntil = Long.MIN_VALUE;
                    }
                }
                actor.cavState = nextCavState;
                actor.cavChargeHeading = nextCavHead;
                actor.cavSpeed = nextCavSpeed;
                actor.lastTacticalRole = (nextCavState == CombatTactics.CAV_STANDBY)
                        ? CombatTactics.ROLE_CAVALRY_STANDBY : CombatTactics.ROLE_CAVALRY_CHARGE;

                if (chargeImpact && Math.abs(dy) <= 3.0 && hasMeleeLos && tick >= actor.attackCooldown) {
                    actor.attackCooldown = tick + 24;
                    actor.swingUntil = tick + 14;
                    float chargeDmg = (float) Compat1201.clamp(3.5 * dmgMult, 7.5, 9.5);
                    if (aggroStrikeHook != null) {
                        aggroStrikeHook.onStrike(row, index, targetId, Math.sin(nextCavHead), Math.cos(nextCavHead), chargeDmg);
                    }
                    // Immediately withdraw along momentum out to 11m+ open ground for next charge!
                    actor.cavState = CombatTactics.CAV_OVERSHOOT;
                    actor.cavStateUntil = tick + 30 + Math.floorMod(index * 5, 10);
                } else if (distXZ <= 3.45 && Math.abs(dy) <= 2.8 && hasMeleeLos && tick >= actor.attackCooldown
                        && actor.cavState != CombatTactics.CAV_OVERSHOOT && actor.cavState != CombatTactics.CAV_STANDBY) {
                    actor.attackCooldown = tick + 18;
                    actor.swingUntil = tick + 12;
                    if (aggroStrikeHook != null) {
                        aggroStrikeHook.onStrike(row, index, targetId, dirX, dirZ, 4.0f);
                    }
                    actor.cavState = CombatTactics.CAV_OVERSHOOT;
                    actor.cavStateUntil = tick + 26 + Math.floorMod(index * 5, 10);
                }

                if (actor.cavState == CombatTactics.CAV_STANDBY && nextCavSpeed < 0.15) {
                    actor.runEffort = 0.0;
                    holdPosition(actor);
                    if (!motionPending(actor, time)) {
                        smoothTurnToTarget(actor, faceYaw, time, true, false);
                    }
                    actor.tacticalStall = Math.max(0, actor.tacticalStall - 1);
                } else {
                    actor.runEffort = (actor.cavState == CombatTactics.CAV_GALLOP || nextCavSpeed >= 4.8) ? 1.0
                            : (actor.cavState == CombatTactics.CAV_STANDBY ? 0.38 : 0.68);
                    boolean cavMoved = escapeSteer(row, actor, index, r, h, Math.sin(nextCavHead), Math.cos(nextCavHead),
                            0.0, Math.max(2.2, nextCavSpeed), time, dt);
                    if (cavMoved) {
                        actor.tacticalStall = Math.max(0, actor.tacticalStall - 1);
                        if (dustIntensity >= 0.40 && mc != null && mc.level != null && tick - actor.cavDustTick >= 2) {
                            actor.cavDustTick = tick;
                            double backX = actor.x - Math.sin(nextCavHead) * 0.75;
                            double backZ = actor.z - Math.cos(nextCavHead) * 0.75;
                            mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.POOF,
                                    backX, actor.y + 0.08, backZ,
                                    -Math.sin(nextCavHead) * 0.06, 0.03 + dustIntensity * 0.04, -Math.cos(nextCavHead) * 0.06);
                        }
                    } else {
                        // Blocked by wall/terrain: brake smoothly, deflect heading away from wall, and set overshoot timer
                        actor.cavSpeed = Math.max(2.6, actor.cavSpeed * 0.62);
                        actor.cavState = distXZ < 7.0 ? CombatTactics.CAV_OVERSHOOT : CombatTactics.CAV_STANDBY;
                        actor.cavStateUntil = tick + 26;
                        actor.cavChargeHeading = CombatTactics.wrapAngle(nextCavHead + ((index & 1) == 0 ? 1.35 : -1.35));
                        actor.tacticalStall = Math.min(20, actor.tacticalStall + 2);
                        double detX = distXZ < 7.0 ? (actor.x - dirX * 6.0) : tx;
                        double detZ = distXZ < 7.0 ? (actor.z - dirZ * 6.0) : tz;
                        if (!stepCombatDetour(row, actor, index, r, h, detX, detZ, 3.8, tick, time, dt)) {
                            holdPosition(actor);
                        }
                    }
                }
            }
            return true;
        }

        double strikeReach = mounted ? 3.45 : 3.15;
        boolean riposteReady = hasShield && tick <= actor.counterAttackUntil
                && (actor.counterTargetId < 0 || actor.counterTargetId == targetId);
        double effectiveReach = riposteReady ? (strikeReach + 0.45) : strikeReach;
        if (distXZ <= effectiveReach && Math.abs(dy) <= 2.8 && hasMeleeLos && tick >= actor.attackCooldown) {
            actor.attackCooldown = tick + (riposteReady ? 14 : 16);
            actor.swingUntil = tick + 12;
            // #2: Square body yaw cleanly onto target on every melee strike (never slash sideways!)
            actor.fromYaw = CrowdFlow.rotate(actor.fromYaw, faceYaw, 0.90);
            actor.toYaw = faceYaw;
            float dmg = riposteReady ? 4.8f : 3.5f;
            if (riposteReady) {
                actor.counterAttackUntil = Long.MIN_VALUE;
                // Brief post-riposte recovery so combat has natural Block -> Counter-Slash -> Raise Shield cadence
                actor.shieldDisabledUntil = Math.max(actor.shieldDisabledUntil, tick + 12);
            }
            if (aggroStrikeHook != null) {
                aggroStrikeHook.onStrike(row, index, targetId, dirX, dirZ, dmg);
            }
        }
        if (distXZ <= 1.5 && Math.abs(dy) > 2.8) {
            if (!moving) holdPosition(actor);
            if (!motionPending(actor, time)) smoothTurnToTarget(actor, faceYaw, time, mounted, true);
            return true;
        }
        boolean moved = false;
        int tacticalRole = hasShield ? CombatTactics.ROLE_SHIELD_VANGUARD : CombatTactics.ROLE_FRONT_PIN;
        if (!moving && remainingQueries() > 1) {
            SPACING.nearbyIncludingFormation(actor.body, actor.x, actor.y, actor.z, NEIGHBORS);
            int mCount = Math.max(1, roster.meleeIds.size());
            int mRank = TargetRoster.rankOf(roster.meleeIds, uid);
            int shieldCount = roster.shieldMeleeIds.size();
            double anchor = !roster.meleeIds.isEmpty()
                    ? Math.atan2(roster.meleeSumX / mCount - tx, roster.meleeSumZ / mCount - tz)
                    : Math.atan2(actor.x - tx, actor.z - tz);
            // Zero artificial orbit oscillation so outer-ring reserves stand grounded and steady!
            CombatTactics.computeMeleeGoal(uid, actor.x, actor.z, mounted, hasShield, shieldCount,
                    tx, tz, roster.smoothFacing, anchor, mRank, mCount, actor.tacticalStall, 0.0, TACTICAL_GOAL);
            double ringRadius = TACTICAL_GOAL[2];
            tacticalRole = (int) TACTICAL_GOAL[3];

            // #1 Active outer reserves: guard friendly ranged line OR perform staggered feint presses (never idle statues!)
            boolean feintActive = false;
            if (tacticalRole == CombatTactics.ROLE_OUTER_RING) {
                int innerCap = mounted ? CombatTactics.INNER_MOUNTED_CAPACITY : CombatTactics.INNER_FOOT_CAPACITY;
                int outerIdx = Math.max(0, mRank - innerCap);
                boolean hasRangedAllies = !roster.rangedIds.isEmpty();
                double rcx = hasRangedAllies ? (roster.rangedSumX / roster.rangedIds.size()) : tx;
                double rcz = hasRangedAllies ? (roster.rangedSumZ / roster.rangedIds.size()) : tz;
                CombatTactics.computeOuterReserveAction(uid, outerIdx, tick,
                        TACTICAL_GOAL[0], TACTICAL_GOAL[1], tx, tz, hasRangedAllies, rcx, rcz, OUTER_ACTION);
                TACTICAL_GOAL[0] = OUTER_ACTION[0];
                TACTICAL_GOAL[1] = OUTER_ACTION[1];
                tacticalRole = (int) OUTER_ACTION[2];
                feintActive = OUTER_ACTION[3] > 0.5;
                if (feintActive) {
                    long cycleId = (long) OUTER_ACTION[4];
                    if (actor.feintFlourishCycle != cycleId) {
                        actor.feintFlourishCycle = cycleId;
                        actor.swingUntil = Math.max(actor.swingUntil, tick + 10);
                    }
                } else if (tacticalRole == CombatTactics.ROLE_RANGED_GUARD && Math.hypot(tx - rcx, tz - rcz) <= 6.5) {
                    // Enemy rushed the archers: ranged bodyguard immediately intercepts!
                    TACTICAL_GOAL[0] = tx + (rcx - tx) * 0.35;
                    TACTICAL_GOAL[1] = tz + (rcz - tz) * 0.35;
                }
            }
            actor.lastTacticalRole = tacticalRole;

            boolean outerReserve = tacticalRole == CombatTactics.ROLE_OUTER_RING;
            boolean rangedGuard = tacticalRole == CombatTactics.ROLE_RANGED_GUARD;
            boolean flankingArc = !outerReserve && !rangedGuard && actor.tacticalState == CombatTactics.STATE_MOVE
                    && Math.hypot(actor.lockedGoalX - actor.x, actor.lockedGoalZ - actor.z) < 1.35;
            if (!Double.isFinite(actor.lockedGoalX) || targetShifted || flankingArc || feintActive
                    || (!outerReserve && tick >= actor.nextTacticalThink)
                    || (outerReserve && tick >= actor.nextTacticalThink && Math.hypot(TACTICAL_GOAL[0] - actor.x, TACTICAL_GOAL[1] - actor.z) > 2.2)) {
                actor.lockedGoalX = TACTICAL_GOAL[0];
                actor.lockedGoalZ = TACTICAL_GOAL[1];
                actor.lastTargetX = tx;
                actor.lastTargetZ = tz;
                actor.nextTacticalThink = tick + (outerReserve ? 20 : (hasShield ? 8 : 12)) + Math.floorMod(index * 7, 11);
            }
            double gx = actor.lockedGoalX, gz = actor.lockedGoalZ;
            double toGoalX = gx - actor.x, toGoalZ = gz - actor.z;
            double toGoalDist = Math.hypot(toGoalX, toGoalZ);

            // #2 Calm too-close backstep: never hug inside enemy chest and slash sideways!
            double tooCloseDist = hasShield ? CombatTactics.MELEE_TOO_CLOSE_SHIELD : CombatTactics.MELEE_TOO_CLOSE_FOOT;
            if (!mounted && hasMeleeLos && distXZ < tooCloseDist && distXZ > 0.05) {
                actor.detour.reset();
                actor.runEffort = 0.25;
                moved = escapeSteer(row, actor, index, r, h, -dirX, -dirZ, 0.0, 1.85, time, dt);
                if (moved) {
                    actor.fromYaw = CrowdFlow.rotate(actor.fromYaw, faceYaw, 0.85);
                    actor.toYaw = faceYaw;
                    actor.tacticalStall = Math.max(0, actor.tacticalStall - 1);
                    return true;
                }
            }

            // Hysteresis state machine: inner fighters hold duel stance; outer reserves press feints & hold alert!
            boolean inDuelZone = !outerReserve && !rangedGuard
                    && distXZ <= (mounted ? 3.05 : (hasShield ? 2.30 : 2.55)) && hasMeleeLos;
            if (actor.tacticalState == CombatTactics.STATE_HOLD) {
                boolean enemyEscaped = (!outerReserve && !rangedGuard)
                        ? (distXZ > (hasShield ? strikeReach : strikeReach + 0.55) || (!hasMeleeLos && distXZ > 2.0))
                        : (feintActive || toGoalDist > (rangedGuard ? 2.2 : 2.85) || (!hasMeleeLos && distXZ > 4.5));
                boolean sectorDrifted = !outerReserve && !rangedGuard && tick >= actor.tacticalCommitUntil
                        && toGoalDist > (hasShield ? 1.85 : (inDuelZone ? 2.55 : 2.15));
                if (enemyEscaped || sectorDrifted) {
                    actor.tacticalState = CombatTactics.STATE_MOVE;
                    actor.tacticalCommitUntil = tick + 10 + Math.floorMod(index * 3, 8);
                }
            } else { // STATE_MOVE
                double settleDist = (outerReserve || rangedGuard) ? (feintActive ? 0.45 : 1.05) : 0.90;
                if (toGoalDist <= settleDist || (inDuelZone && toGoalDist <= (hasShield ? 1.25 : 1.55))) {
                    actor.tacticalState = CombatTactics.STATE_HOLD;
                    actor.tacticalCommitUntil = tick + (outerReserve ? 20 : 16) + Math.floorMod(index * 5, 14);
                }
            }

            if (actor.tacticalState == CombatTactics.STATE_MOVE) {
                double steerX, steerZ;
                if (!hasMeleeLos && distXZ > ringRadius + 2.5 && actor.tacticalStall >= 4) {
                    steerX = dirX;
                    steerZ = dirZ;
                } else if (toGoalDist > 0.25) {
                    steerX = toGoalX / toGoalDist;
                    steerZ = toGoalZ / toGoalDist;
                } else {
                    steerX = dirX;
                    steerZ = dirZ;
                }
                actor.runEffort = (outerReserve && !feintActive && toGoalDist < 1.8) ? 0.35 : 0.92;
                double basePace = CrowdSpeed.pace(row, index);
                double speedVar = 1.0 + CombatTactics.unitVariance(uid, 89) * 0.10;
                double roleBoost = (tacticalRole == CombatTactics.ROLE_SHIELD_VANGUARD) ? 1.72
                        : (tacticalRole == CombatTactics.ROLE_REAR_FLANK
                            || tacticalRole == CombatTactics.ROLE_LEFT_PINCER
                            || tacticalRole == CombatTactics.ROLE_RIGHT_PINCER) ? 1.62 : 1.52;
                double speed = Compat1201.clamp(basePace * roleBoost * speedVar, mounted ? 3.5 : 3.1, mounted ? 5.1 : 4.7);
                if (outerReserve && toGoalDist < 2.0) {
                    speed = Math.min(speed, feintActive ? 2.75 : 2.25);
                }
                double detX = (!hasMeleeLos && actor.tacticalStall >= 4) ? tx : gx;
                double detZ = (!hasMeleeLos && actor.tacticalStall >= 4) ? tz : gz;
                if (!actor.detour.route.isEmpty() && (!hasMeleeLos || toGoalDist > 2.2)) {
                    moved = followDetour(row, actor, r, h, time, dt, speed);
                }
                if (!moved) {
                    moved = escapeSteer(row, actor, index, r, h, steerX, steerZ, 0.0, speed, time, dt);
                }
                if (!moved || (!hasMeleeLos && actor.tacticalStall >= 4)) {
                    boolean det = stepCombatDetour(row, actor, index, r, h, detX, detZ, speed, tick, time, dt);
                    if (det) moved = true;
                }
                // #2: Keep unmounted fighters squared squarely onto target whenever close (<= 4.6m / 6.0m shield) OR mid-swing!
                if (moved && !mounted && (distXZ <= (hasShield ? 6.0 : 4.6) || tick <= actor.swingUntil)) {
                    actor.toYaw = CrowdFlow.rotate(actor.fromYaw, faceYaw, 6.2 * actor.transitionDuration);
                }
            } else {
                actor.detour.reset();
                double yieldPen = tick >= actor.tacticalCommitUntil
                        ? CombatTactics.asymmetricOverlapPush(actor.body, NEIGHBORS, actor.x, actor.z, TACTICAL_SEP) : 0.0;
                if (yieldPen > 0.16 && Math.hypot(TACTICAL_SEP[0], TACTICAL_SEP[1]) > 0.05) {
                    moved = escapeSteer(row, actor, index, r, h, TACTICAL_SEP[0], TACTICAL_SEP[1], 0.0, 1.75, time, dt);
                    if (moved && !mounted && distXZ <= 5.0) {
                        actor.toYaw = CrowdFlow.rotate(actor.fromYaw, faceYaw, 6.2 * actor.transitionDuration);
                    }
                    actor.tacticalCommitUntil = tick + 16;
                } else {
                    holdPosition(actor);
                    moved = true;
                }
            }
            if (!moved) actor.tacticalStall = Math.min(20, actor.tacticalStall + 2);
            else actor.tacticalStall = Math.max(0, actor.tacticalStall - 1);
        } else {
            moved = true;
        }
        // Alert facing: whenever stationary near an enemy (or holding vanguard/outer ring), stay squared up onto threat!
        if (!motionPending(actor, time)) {
            smoothTurnToTarget(actor, faceYaw, time, mounted, distXZ <= 8.5);
        }
        return moved;
    }

    /** #1 Combat detour fallback: routes engaged units cleanly around walls, fences, and doors instead of stalling idle. */
    private static boolean stepCombatDetour(CrowdData.Emitter row, Agent actor, int index, double r, double h,
                                            double gx, double gz, double speed, long tick, double time, double dt) {
        if (!actor.detour.route.isEmpty() && followDetour(row, actor, r, h, time, dt, speed)) {
            return true;
        }
        if (tick < actor.detour.retryAt || routeSearchesLeft <= 0 || remainingQueries() < 4) return false;
        routeSearchesLeft--;
        actor.detour.retryAt = tick + 10 + (index & 7);
        actor.detour.route = CrowdDetour.find(new CrowdDetour.Point(actor.x, actor.y, actor.z), gx, gz,
                (from, x, z) -> trace(from.x(), from.y(), from.z(), x, z, r, h, row.ground, null),
                () -> remainingQueries() > 0);
        actor.detour.at = 0;
        actor.detour.blocked = 0;
        return !actor.detour.route.isEmpty() && followDetour(row, actor, r, h, time, dt, speed);
    }

    private static boolean teamAway(Group group, Formation team, int members) {
        for (int i=0;i<members;i++) {
            Agent a = group.agents.get(team.members[i]);
            if (a != null && a.away.active && !isRagdolled(group.source,team.members[i])) return true;
        }
        return false;
    }

    private static void returnFormation(CrowdData.Emitter row, Group group, Formation team, int members, double time) {
        for (int i=0;i<members;i++) {
            int index = team.members[i];
            Agent a = group.agents.get(index);
            if (a == null || isRagdolled(row,index)) continue;
            a.seen = simulationTick;
            display(a,time);
            if (a.away.active && !motionPending(a,time) && remainingQueries() > 0) {
                a.x = a.renderX; a.y = a.renderY; a.z = a.renderZ;
                if (settle(a,a.body.radius,a.body.height,row.ground,time,.05)) {
                    if (!returnHome(row,a,time,.05)) holdPosition(a);
                    SPACING.reserve(a.body,a.fx,a.fz);
                }
            }
            if (!a.hidden) {
                group.output[team.outputIndices[i]] = team.seeds[i];
                group.activeCount++;
            }
        }
        if (!teamAway(group,team,members)) exitFormationCombat(row,group,team,members);
    }

    /** Cleanly hands a combat-engaged formation back to its patrol trail without snapping or detaching. */
    private static void exitFormationCombat(CrowdData.Emitter row, Group group, Formation team, int members) {
        team.alertRetry = simulationTick + 40;
        Agent lead = group.agents.get(team.first);
        if (lead != null) {
            team.x = lead.x;
            team.y = lead.y;
            team.z = lead.z;
        } else if (team.flow == null) {
            for (int s = 0; s < members; s++) {
                Agent a = group.agents.get(team.members[s]);
                if (a != null) {
                    lead = a;
                    team.x = a.x;
                    team.y = a.y;
                    team.z = a.z;
                    break;
                }
            }
        }
        for (int s = 0; s < members; s++) {
            int idx = team.members[s];
            Agent a = group.agents.get(idx);
            if (a != null) {
                boolean wasArmedFighting = a.retaliateAggro && isAggroed(a, simulationTick);
                a.aggroUntil = Long.MIN_VALUE;
                a.outsideSince = -1;
                a.aggroPlayer = -1;
                a.aimUntil = Long.MIN_VALUE;
                a.retaliateAggro = false;
                a.formationEvading = false;
                a.hadLos = false;
                a.tacticalStall = 0;
                a.tacticalState = CombatTactics.STATE_HOLD;
                a.tacticalCommitUntil = Long.MIN_VALUE;
                a.nextTacticalThink = Long.MIN_VALUE;
                a.lockedGoalX = a.lockedGoalZ = Double.NaN;
                a.lastTargetX = a.lastTargetZ = Double.NaN;
                a.counterAttackUntil = Long.MIN_VALUE;
                a.counterTargetId = -1;
                a.lastTacticalRole = -1;
                a.targetCommitUntil = Long.MIN_VALUE;
                a.commandedAttack = false;
                a.commandedTargetId = -1;
                a.cavState = CombatTactics.CAV_APPROACH;
                a.cavSpeed = 3.6;
                a.cavChargeHeading = Double.NaN;
                a.cavStateUntil = Long.MIN_VALUE;
                // 5C: 8s post-combat vigilance afterglow (half-raised shields & alert scanning)
                if (wasArmedFighting) {
                    a.postCombatAlertUntil = simulationTick + 160L;
                    if (hasMeleeShield(row, idx)) {
                        a.shieldGuardUntil = Math.max(a.shieldGuardUntil, simulationTick + 160L);
                    } else {
                        a.shieldGuardUntil = Long.MIN_VALUE;
                    }
                } else {
                    a.shieldGuardUntil = Long.MIN_VALUE;
                }
            }
        }
        team.detour.reset();
        team.arcRoute = List.of();
        team.arcAt = 0;
        team.columnUntil = Long.MIN_VALUE;
        team.routeHeading = team.yaw;
        if (team.flow != null || lead != null) {
            team.trail.reset(team.x, team.z, team.yaw);
        }
        if (row.isLine() && team.flow != null) {
            PathBranches.attach(row, team.flow, team.x, team.y, team.z);
        }
    }

    /** Drives a rallied formation cleanly to its assigned tactical rally slots and holds alert. */
    private static boolean rallyAdvanceFormation(CrowdData.Emitter row, Group group, Formation team,
                                                 int members, double time) {
        boolean anyRallied = false;
        Agent lead = null;
        for (int slot = 0; slot < members; slot++) {
            int idx = team.members[slot];
            Agent a = group.agents.get(idx);
            if (a == null || isRagdolled(row, idx)) continue;
            a.seen = simulationTick;
            a.standing = false;
            a.active = true;
            display(a, time);
            if (!a.hidden) registerBody(a);
            if (isRallied(a, simulationTick)) {
                anyRallied = true;
                if (lead == null) lead = a;
                boolean moving = a.trackCount > 0 && time + 1e-8 < a.transitionStart + a.transitionDuration;
                if (!moving) {
                    boolean shield = hasMeleeShield(row, idx);
                    boolean ranged = unitCombatRole(row, idx) == CrowdTeams.CombatRole.RANGED;
                    boolean mounted = isMounted(row, idx);
                    CombatTactics.computeRallySlot(a.rallySlotRank, Math.max(1, a.rallySlotTotal),
                            shield, ranged, mounted, a.rallyX, a.rallyZ, a.rallyFaceYaw, RALLY_SLOT);
                    double holdKeep = mounted ? 2.05 : 1.35;
                    if (a.tacticalState == CombatTactics.STATE_HOLD
                            && Math.hypot(RALLY_SLOT[0] - a.renderX, RALLY_SLOT[1] - a.renderZ) <= holdKeep) {
                        // Already settled at rally slot: keep alert without burning collision queries needed by marching units
                        double faceYaw = Double.isFinite(a.rallyFaceYaw) ? a.rallyFaceYaw : a.renderYaw;
                        if (shield && simulationTick >= a.shieldDisabledUntil) {
                            a.shieldGuardUntil = Math.max(a.shieldGuardUntil, simulationTick + 10);
                        }
                        if (!motionPending(a, time)) smoothTurnToTarget(a, faceYaw, time, mounted, false);
                        SPACING.reserve(a.body, a.fx, a.fz);
                    } else if (remainingQueries() > 0) {
                        a.x = a.renderX; a.y = a.renderY; a.z = a.renderZ;
                        if (settle(a, a.body.radius, a.body.height, row.ground, time, 0.10)) {
                            if (a.away.start(a.x, a.z)) a.detour.reset();
                            stepRallyUnit(row, a, idx, a.body.radius, a.body.height, simulationTick, time, 0.10);
                            SPACING.reserve(a.body, a.fx, a.fz);
                            a.x = a.fx; a.y = a.fy; a.z = a.fz;
                        }
                    }
                }
            }
            if (!a.hidden) {
                group.output[team.outputIndices[slot]] = team.seeds[slot];
                group.activeCount++;
            }
        }
        if (lead != null) {
            team.x = lead.x;
            team.y = lead.y;
            team.z = lead.z;
            team.yaw = lead.renderYaw;
            team.plannedAt = simulationTick;
        }
        return anyRallied;
    }

    /** Moves an armed unit briskly to its non-overlapping rally slot and holds disciplined guard on arrival. */
    private static boolean stepRallyUnit(CrowdData.Emitter row, Agent a, int index,
                                         double r, double h, long tick, double time, double dt) {
        if (!isRallied(a, tick)) return false;
        boolean shield = hasMeleeShield(row, index);
        boolean ranged = unitCombatRole(row, index) == CrowdTeams.CombatRole.RANGED;
        boolean mounted = isMounted(row, index);
        CombatTactics.computeRallySlot(a.rallySlotRank, Math.max(1, a.rallySlotTotal),
                shield, ranged, mounted, a.rallyX, a.rallyZ, a.rallyFaceYaw, RALLY_SLOT);
        double gx = RALLY_SLOT[0];
        double gz = RALLY_SLOT[1];
        double dx = gx - a.x, dz = gz - a.z;
        double dist = Math.hypot(dx, dz);
        double faceYaw = Double.isFinite(a.rallyFaceYaw)
                ? a.rallyFaceYaw
                : (Math.hypot(gx - a.rallyX, gz - a.rallyZ) > 0.2 ? Math.atan2(gx - a.rallyX, gz - a.rallyZ) : a.renderYaw);

        // Arrived at rally slot: stand disciplined & steady facing outward/commander direction
        // Mounted cavalry uses a wider hold envelope so horses settle cleanly without shoving over 1.5m slots
        double holdDist = a.tacticalState == CombatTactics.STATE_HOLD
                ? (mounted ? 2.05 : 1.35)
                : (mounted ? 1.50 : 0.90);
        if (dist <= holdDist) {
            a.tacticalState = CombatTactics.STATE_HOLD;
            a.tacticalStall = 0;
            a.detour.reset();
            a.runEffort = 0;
            if (shield && tick >= a.shieldDisabledUntil) {
                a.shieldGuardUntil = Math.max(a.shieldGuardUntil, tick + 10);
            }
            holdPosition(a);
            if (!motionPending(a, time)) {
                smoothTurnToTarget(a, faceYaw, time, mounted, false);
            }
            return true;
        }

        a.tacticalState = CombatTactics.STATE_MOVE;
        double basePace = CrowdSpeed.pace(row, index);
        double speed = Compat1201.clamp(basePace * (dist > 4.0 ? 1.68 : 1.35), mounted ? 3.4 : 2.8, mounted ? 5.0 : 4.5);
        a.runEffort = dist > 3.5 ? 0.92 : 0.45;
        if (followDetour(row, a, r, h, time, dt, speed)) {
            a.tacticalStall = Math.max(0, a.tacticalStall - 1);
            return true;
        }
        // Proactively pathfind around walls/fences when stalled instead of pacing sideways in escapeSteer
        if (dist > 2.2 && a.tacticalStall >= 3 && tick >= a.detour.retryAt && routeSearchesLeft > 0 && remainingQueries() >= 4) {
            routeSearchesLeft--;
            a.detour.retryAt = tick + 14 + (index & 7);
            a.detour.route = CrowdDetour.find(new CrowdDetour.Point(a.x, a.y, a.z), gx, gz,
                    (from, x, z) -> trace(from.x(), from.y(), from.z(), x, z, r, h, row.ground, null),
                    () -> remainingQueries() > 0);
            a.detour.at = 0;
            if (followDetour(row, a, r, h, time, dt, speed)) {
                a.tacticalStall = 0;
                return true;
            }
        }
        double prevDist = dist;
        if (escapeSteer(row, a, index, r, h, dx / dist, dz / dist, 0.0, speed, time, dt)) {
            double nextDist = Math.hypot(gx - a.fx, gz - a.fz);
            a.tacticalStall = nextDist < prevDist - 0.12 ? Math.max(0, a.tacticalStall - 1) : Math.min(12, a.tacticalStall + 1);
            return true;
        }
        a.tacticalStall = Math.min(12, a.tacticalStall + 2);
        if (tick >= a.detour.retryAt && routeSearchesLeft > 0 && remainingQueries() >= 4) {
            routeSearchesLeft--;
            a.detour.retryAt = tick + 10 + (index & 7);
            a.detour.route = CrowdDetour.find(new CrowdDetour.Point(a.x, a.y, a.z), gx, gz,
                    (from, x, z) -> trace(from.x(), from.y(), from.z(), x, z, r, h, row.ground, null),
                    () -> remainingQueries() > 0);
            a.detour.at = 0;
            if (followDetour(row, a, r, h, time, dt, speed)) {
                a.tacticalStall = 0;
                return true;
            }
        }
        holdPosition(a);
        return true;
    }

    /** Handles TaCZ reaction delay, data-driven cadence and reloads for crowd gunners. */
    private static boolean processGunnerAttack(CrowdData.Emitter row, Agent actor, int index, int slot,
                                               int targetId, double mDistXZ, double mdy, long tick) {
        if ((!WorldSystem.ragdollCombat && !actor.commandedAttack)
                || (!CrowdLoadouts.isSquadActor(row, index) && unitCombatRole(row, index) != CrowdTeams.CombatRole.RANGED && !actor.commandedAttack)) return false;
        if (tick < actor.reloadUntil) {
            actor.aimUntil = 0;
            return true;
        }
        if (actor.magAmmo == 0) {
            actor.magAmmo = actor.magCapacity > 0 ? actor.magCapacity : 20;
            actor.nextShot = tick;
        }
        // Keep aiming posture while actively engaging or closing in on cover
        actor.aimUntil = tick + 18;
        double my = muzzleY(row, index, actor.y);
        boolean hasLos = lineOfSightHook == null || lineOfSightHook.hasLos(actor.x, my, actor.z, targetId);
        if (!hasLos) {
            actor.hadLos = false;
            return false;
        }
        if (!actor.hadLos) {
            actor.hadLos = true;
            // Reaction/acquisition delay so peeking players are never instant-killed
            actor.fireReadyTick = Math.max(actor.fireReadyTick, tick + 14 + (slot & 3) * 4);
        }
        if (mDistXZ <= 28.0 && Math.abs(mdy) <= 10.0
                && tick >= actor.fireReadyTick && tick >= actor.attackCooldown) {
            MAG_META[0] = 24;
            MAG_META[1] = 50;
            MAG_META[2] = 120;
            int rpmCd = gunFireHook != null
                    ? gunFireHook.fire(row, index, actor.x, my, actor.z, targetId, MAG_META) : -1;
            if (rpmCd > 0) {
                actor.magCapacity = Math.max(1, MAG_META[0]);
                actor.reloadDuration = Math.max(1, MAG_META[1]);
                if (actor.magAmmo < 0 || actor.magAmmo > actor.magCapacity) actor.magAmmo = actor.magCapacity - 1;
                else actor.magAmmo = Math.max(0, actor.magAmmo - 1);
                if (actor.magAmmo == 0) {
                    actor.reloadUntil = tick + actor.reloadDuration;
                    actor.aimUntil = 0;
                    if (gunReloadHook != null) {
                        gunReloadHook.onReload(row, index, actor.x, my, actor.z);
                    }
                } else {
                    // Carry fractional ticks forward without accumulating catch-up shots during pauses.
                    if (actor.nextShot <= tick - 1) actor.nextShot = tick;
                    actor.nextShot += Math.max(1.0, 1200.0 / MAG_META[2]);
                    actor.attackCooldown = (long)Math.ceil(actor.nextShot - 1e-8);
                    actor.swingUntil = tick + Math.min(4, rpmCd);
                }
            } else {
                actor.attackCooldown = tick + 8;
            }
        }
        return true;
    }

    private static boolean formationNeedsRoom(Group group, Formation team, int members) {
        boolean create = CreateObstacles.CLIENT.hasNearbyStructures();
        boolean sable = SableObstacles.CLIENT.enabled();
        if (!create && !sable) return false;
        for (int i = 0; i < members; i++) {
            var actor = group.agents.get(team.members[i]);
            if (actor == null || isRagdolled(group.source, team.members[i])) continue;
            var box = bodyBox(actor.x, actor.y, actor.z, actor.body.radius, actor.body.height);
            if (create && CreateObstacles.CLIENT.threat(box) != null) return true;
            if (sable && SableObstacles.CLIENT.approaching(box) != null) return true;
        }
        return false;
    }

    private static boolean spawnFormation(CrowdData.Emitter row, Group group, Formation team, int count,
                                          boolean active, double time) {
        int missing = 0;
        int aliveSeeds = 0;
        double maxRadius = NodeGeometry.bodyRadius(row);
        for (int i = 0; i < count; i++) {
            if (team.seeds[i] == null || isRagdolled(row, team.members[i])) continue;
            aliveSeeds++;
            maxRadius = Math.max(maxRadius, radius(row, team.seeds[i]));
            if (!group.agents.containsKey(team.members[i])) missing++;
        }
        if (missing == 0) return aliveSeeds > 0;
        if (team.passage != null) {
            if (team.passage.looseSpawn) return spawnLooseFormation(row, group, team, count, active, time);
            if (missing < aliveSeeds) return false;
            team.passage = null;
            team.flow = null;
        }
        if (time + 1e-8 < team.movingUntil) return false;
        if (simulationTick < team.retryAt || initLeft < missing || !active && passiveInitLeft <= 0 || remainingQueries() <= 1) return false;
        boolean fresh = team.flow == null;
        double radius = maxRadius;
        double gap = fresh ? formationGap(row, team, radius) : team.gap;
        double x = team.x, y = team.y, z = team.z, heading = team.yaw;
        var attempt = team.attempts;
        CrowdFlow.State flow = team.flow;
        if (fresh) {
            var spawn = SpawnPoints.assignment(row, team.first);
            var savedTeam = restoredTeam(group, row, team.first, spawn);
            if (savedTeam != null) {
                if (!savedTeamChunksLoaded(savedTeam, radius)) return false;
                if (restoreSavedFormation(row, group, team, count, active, time, gap, spawn, savedTeam)) {
                    return true;
                }
            }
            if (spawn != null) {
                flow = PathBranches.create(row, team.first);
                heading = spawn.yaw() + (InfoPoints.isSpawn(row) && team.spawnOrder > 0 ? team.spawnOrder * 2.399963229728653 : 0.0);
                double spawnGap = attempt == 0 ? gap : Math.min(gap, CrowdTeams.gap(0.9, radius));
                double cos = Math.cos(heading), sin = Math.sin(heading);
                x = spawn.x() - (team.centerAcross * cos + team.centerAhead * sin) * spawnGap;
                z = spawn.z() - (team.centerAhead * cos - team.centerAcross * sin) * spawnGap;
                y = spawn.y();
                if (!PathBranches.inside(row, x, z, radius)) {
                    double[] projected = PathBranches.project(row, x, z, radius);
                    if (projected != null) { x = projected[0]; z = projected[1]; }
                    else { x = spawn.x(); z = spawn.z(); }
                }
                if (row.isLine()) PathBranches.attach(row, flow, x, y, z);
                team.waypointIndex = 0;
                team.waypointDir = 1;
                if (spawn.mode() == InfoPoints.SpawnMode.ROUTE && spawn.waypoints().size() > 1) {
                    double[] wp0 = Compat1201.first(spawn.waypoints());
                    if (Math.hypot(wp0[0] - x, wp0[2] - z) < Math.max(.85, radius + .35)) team.waypointIndex = 1;
                }
            } else {
                flow = row.isLine() ? pathSpawn(row, group, team, radius, gap, attempt) : PathBranches.create(row, team.first);
                if (row.isLine()) {
                    var anchor = PathBranches.at(row, flow, flow.progress);
                    x = anchor[0]; y = anchor[1]; z = anchor[2];
                    PathBranches.attach(row, flow, x, y, z);
                } else {
                    double distance = attempt == 0 ? 0 : .65 * (1 + ((attempt - 1) / 6) % 12);
                    double angle = attempt * 2.399963229728653;
                    x = team.origin.x() + Math.cos(angle) * distance;
                    z = team.origin.z() + Math.sin(angle) * distance;
                    y = InfoPoints.isSpawn(row) ? team.origin.y() : LayoutSurface.height(row, x, z);
                }
                var velocity = row.isLine() ? PathBranches.velocity(row, flow, x, z, radius) : null;
                heading = velocity == null ? team.seedHeading
                        : Math.hypot(velocity[0], velocity[1]) > .01 ? Math.atan2(velocity[0], velocity[1]) : flow.heading;
            }
        }
        double checkGap = attempt == 0 ? gap : Math.min(gap, CrowdTeams.gap(0.9, radius));
        if (!checkFormationSpawn(row, group, team, count, x, y, z, heading, checkGap, active)) {
            team.attempts++;
            team.retryAt = simulationTick + (remainingQueries() == 0 ? 2 : active ? 4 : 20);
            if (remainingQueries() > 0 && ((fresh && team.attempts >= 4) || (!fresh && team.attempts >= 2))) {
                if (fresh) {
                    var spawn = SpawnPoints.assignment(row, team.first);
                    if (spawn != null) {
                        x = spawn.x(); y = spawn.y(); z = spawn.z();
                    }
                    team.x = x; team.y = y; team.z = z; team.yaw = team.routeHeading = heading; team.gap = gap; team.flow = flow;
                    team.trail.reset(x, z, heading);
                    team.passage = new Passage(true);
                }
                return spawnLooseFormation(row, group, team, count, active, time);
            }
            return false;
        }
        if (fresh) {
            team.x = x; team.y = y; team.z = z; team.yaw = team.routeHeading = heading; team.gap = gap; team.flow = flow;
            team.trail.reset(x, z, heading);
            team.pace = 1;
            team.columnUntil = Long.MIN_VALUE;
            team.blockedByMember = false;
            team.movingUntil = time;
        }
        initLeft -= missing;
        if (!active) passiveInitLeft--;
        for (int i = 0; i < count; i++) {
            int index = team.members[i];
            if (team.seeds[i] == null || isRagdolled(row, index) || group.agents.containsKey(index)) continue;
            var ghost = team.seeds[i];
            var actor = new Agent();
            actor.owner = group;
            actor.body = formationBody(row, team, ghost);
            formationGait(actor);
            actor.x = actor.fx = team.nextX[i]; actor.y = actor.fy = team.nextY[i]; actor.z = actor.fz = team.nextZ[i];
            actor.yaw = heading;
            actor.floating = Double.isFinite(CrowdWater.surface(world, actor.x, actor.y, actor.z));
            actor.interactionStyle = CrowdPace.Style.WALK;
            actor.flow = i == 0 ? team.flow : PathBranches.create(row, index);
            actor.finalSet = true;
            actor.across = team.slots.get(i).across() * gap;
            actor.ahead = team.slots.get(i).ahead() * gap;
            actor.trailBehind = -actor.ahead;
            actor.trailAcross = actor.across;
            group.agents.put(index, actor);
            group.delayedArrivals.clear(index);
            display(actor, time);
            registerBody(actor);
        }
        return true;
    }

    private static CrowdFlow.State pathSpawn(CrowdData.Emitter row, Group group, Formation team,
                                              double radius, double gap, int attempt) {
        var flow = PathBranches.create(row, team.first);
        double room = NodeGeometry.laneRoom(row, radius);
        double shapeRoom = gap * team.halfWidth;
        flow.lane *= room > 0 ? Math.max(0, room - shapeRoom) / room : 0;
        flow.lane = flow.lane * (1 - .28 * (attempt % 3)) - team.leaderAcross * gap;
        long seed = ((long)row.id.hashCode() << 32) ^ team.first;
        double sample = CrowdTeams.spreadProgress(PathBranches.formationLength(row), team.spawnOrder,
                group.formations.size(), attempt, seed);
        var road = PathBranches.positionFormation(row, flow, sample);
        double length = NodeGeometry.pathLength(road);
        double position = flow.progress;
        if (!NodeGeometry.closed(road)) {
            double rear = Math.min(length * .88, team.extent.ahead() * gap + .12);
            double front = Math.min(length * .08, .16);
            // Face into the empty portion of the path near each end instead of clamping all the groups to one point.
            if (flow.direction > 0 && position < rear && position <= length - rear) flow.direction = -1;
            else if (flow.direction < 0 && position > length - rear && position >= rear) flow.direction = 1;
            position = flow.direction > 0 ? Compat1201.clamp(position, rear, length - front)
                    : Compat1201.clamp(position, front, length - rear);
        }
        flow.progress = position;
        return flow;
    }

    private static void formationGait(Agent actor) {
        actor.cadence = CrowdTeams.cadence(actor.body.id);
        actor.gait = CrowdTeams.gaitOffset(actor.body.id);
        actor.footstepPhase = actor.gait % Math.PI;
    }

    private static boolean spawnLooseFormation(CrowdData.Emitter row, Group group, Formation team, int count,
                                               boolean active, double time) {
        if (!team.trail.isInitialized()) team.trail.reset(team.x, team.z, team.yaw);
        var spawn = SpawnPoints.assignment(row, team.first);
        for (int i = 0; i < count; i++) {
            var ghost = team.seeds[i];
            if (ghost == null || isRagdolled(row, ghost.idx()) || group.agents.containsKey(ghost.idx())) continue;
            var actor = agent(group, ghost, row.ground, active);
            if (actor == null && spawn != null) {
                double ang = (i + team.spawnOrder * 5 + 1) * 2.399963229728653;
                double spread = i == 0 && team.spawnOrder == 0 ? 0.0 : Math.min(3.2, 0.72 + Math.sqrt(i + team.spawnOrder) * 0.55);
                double fx = spawn.x() + Math.sin(ang) * spread;
                double fz = spawn.z() + Math.cos(ang) * spread;
                if (!PathBranches.inside(row, fx, fz, radius(ghost))) {
                    double[] clamped = PathBranches.project(row, fx, fz, radius(ghost));
                    if (clamped != null) { fx = clamped[0]; fz = clamped[1]; }
                    else { fx = spawn.x(); fz = spawn.z(); }
                }
                var fallback = new CrowdSampler.Ghost(fx, spawn.y(), fz, (float)spawn.yaw(),
                        ghost.alpha(), ghost.size(), ghost.color(), ghost.idx(), 0, 0);
                group.failedUntil.remove(ghost.idx());
                actor = agent(group, fallback, row.ground, active);
            }
            if (actor == null) return false;
            actor.across = team.slots.get(i).across() * team.gap;
            actor.ahead = team.slots.get(i).ahead() * team.gap;
            actor.trailBehind = -actor.ahead;
            actor.trailAcross = actor.across;
            actor.body.leader = i == 0;
            actor.body.formation = team;
            formationGait(actor);
            actor.fx = actor.x; actor.fy = actor.y; actor.fz = actor.z;
            actor.finalSet = true;
            display(actor, time);
            registerBody(actor);
        }
        return true;
    }

    private static CrowdSpacing.Body formationBody(CrowdData.Emitter row, Formation team, CrowdSampler.Ghost ghost) {
        var body = new CrowdSpacing.Body(((long)row.id.hashCode() << 32) ^ ghost.idx());
        body.radius = radius(row, ghost);
        body.height = height(row, ghost);
        body.formation = team;
        body.leader = ghost.idx() == team.first;
        body.cohesive = true;
        return body;
    }

    private static boolean checkFormationSpawn(CrowdData.Emitter row, Group group, Formation team, int count,
                                               double x, double y, double z, double heading, double gap, boolean active) {
        double sin = Math.sin(heading), cos = Math.cos(heading);
        for (int i = 0; i < count; i++) {
            int index = team.members[i];
            if (team.seeds[i] == null || isRagdolled(row, index) || group.agents.containsKey(index)) continue;
            var ghost = team.seeds[i];
            var slot = team.slots.get(i);
            var trailing = team.flow == null ? null : team.trail.slot(-slot.ahead() * gap, slot.across() * gap, gap * .55);
            double px = trailing == null ? x + gap * (slot.across() * cos + slot.ahead() * sin) : trailing.x();
            double pz = trailing == null ? z + gap * (slot.ahead() * cos - slot.across() * sin) : trailing.z();
            var body = formationBody(row, team, ghost);
            double py = spawnHeight(px, y, pz, body.radius, body.height);
            if (!Double.isFinite(py) || !outsideAttractionRing(px, py, pz) || !SPACING.canPlace(body, px, py, pz, NEIGHBORS)
                    || group.delayedArrivals.get(index) && !CrowdPresence.outsideSpawnView(px, py, pz, ghost.size(), plotFrame)) return false;
            team.nextX[i] = px; team.nextY[i] = py; team.nextZ[i] = pz;
        }
        return true;
    }

    private static void advanceFormation(CrowdData.Emitter row, Group group, Formation team, int members, double time, int influence) {
        avoidPoints = !row.isLine();
        try {
            steerFormation(row, group, team, members, time, influence);
        } finally {
            avoidPoints = false;
        }
    }

    private static void steerFormation(CrowdData.Emitter row, Group group, Formation team, int members, double time, int influence) {
        if (remainingQueries() <= 1) return;
        Agent lead = actingLeader(row, group, team, members);
        if (lead == null) return;
        var spawn = SpawnPoints.assignment(row, team.first);
        if (spawn != null && spawn.mode() == InfoPoints.SpawnMode.IDLE) {
            lead.body.intentX = lead.body.intentZ = 0;
            team.blockedByMember = false;
            return;
        }
        double pace = CrowdSpeed.pace(row, team.first) * CrowdSizes.paceMultiplier(row, team.first);
        if (pace <= .01) return;
        if (team.yieldingTo != null && (simulationTick - team.yieldingTo.plannedAt > 6
                || Math.hypot(team.x - team.yieldingTo.x, team.z - team.yieldingTo.z) > 6)) {
            team.yieldingTo = null;
        }
        boolean waypointRoute = spawn != null && spawn.mode() == InfoPoints.SpawnMode.ROUTE;
        double[] routeTarget = null;
        double[] velocity;
        if (waypointRoute) {
            double waypointReach = spawn.waypoints().size() > 1
                    ? Math.max(.85, Math.min(2.0, lead.body.radius + .4 + team.halfWidth * team.gap * .45))
                    : Math.max(.7, lead.body.radius + .35);
            double[] target = advanceFormationWaypoint(team, spawn, waypointReach);
            if (target == null) {
                lead.body.intentX = lead.body.intentZ = 0;
                team.blockedByMember = false;
                return;
            }
            routeTarget = target;
            double dx = target[0] - team.x, dz = target[2] - team.z, dist = Math.hypot(dx, dz);
            velocity = dist > 1e-6 ? new double[]{dx / dist * pace, dz / dist * pace} : new double[]{0, 0};
            team.routeHeading = Math.atan2(velocity[0], velocity[1]);
        } else if (InfoPoints.isSpawn(row)) {
            velocity = freeSpawnFormationVelocity(row, team, lead, pace, influence);
        } else {
            velocity = row.isLine() ? PathBranches.velocity(row, team.flow, team.x, team.z, lead.body.radius)
                    : areaFormationVelocity(row, team, lead, pace, influence);
        }
        double limit = CrowdSpeed.ranged(row) ? CrowdSpeed.MAX : 2.2;
        double speed = Math.min(lead.floating ? CrowdWater.SWIM_SPEED : limit,
                row.isLine() && !waypointRoute ? pace : Math.hypot(velocity[0], velocity[1]));
        if (Math.hypot(velocity[0], velocity[1]) < .035 || speed < .035) {
            lead.body.intentX = lead.body.intentZ = 0;
            team.blockedByMember = false;
            return;
        }

        var detour = team.detour;
        double routeHeading = Math.atan2(velocity[0], velocity[1]);
        if (team.yieldingTo != null && Math.cos(routeHeading - team.yieldHeading) < -.35) {
            team.yieldingTo = null;
            team.meetingBlocked = 0;
        }
        if (team.arcRoute.isEmpty() && detour.route.isEmpty() && team.yieldingTo == null
                && Math.abs(CrowdFlow.rotate(0, routeHeading - team.yaw, Math.PI)) > (waypointRoute ? .78 : 2.15)) {
            planFormationArcTurn(row, team, lead, routeHeading);
        }
        if (!team.arcRoute.isEmpty()) {
            while (team.arcAt < team.arcRoute.size()) {
                var point = team.arcRoute.get(team.arcAt);
                double adx = point.x() - team.x, adz = point.z() - team.z;
                if (Math.hypot(adx, adz) <= .28) {
                    team.arcAt++;
                    continue;
                }
                double arcHeading = Math.atan2(adx, adz);
                if (stepFormationLeader(row, team, lead, time, arcHeading, arcHeading, speed * team.pace, false)
                        == FormationStep.MOVED) {
                    return;
                }
                team.arcRoute = List.of();
                team.arcAt = 0;
                break;
            }
            if (team.arcAt >= team.arcRoute.size()) {
                team.arcRoute = List.of();
                team.arcAt = 0;
            }
        }
        double heading = routeHeading;
        speed *= team.pace;
        while (detour.at < detour.route.size()) {
            var point = detour.route.get(detour.at);
            double dx = point.x() - team.x, dz = point.z() - team.z;
            double distance = Math.hypot(dx, dz);
            if (distance <= .14) {
                detour.at++;
                continue;
            }
            speed = Math.min(speed, distance * 8);
            heading = Math.atan2(dx, dz);
            break;
        }
        boolean detouring = detour.at < detour.route.size();
        if (!detouring && !detour.route.isEmpty()) detour.reset();
        if (members > 1 && simulationTick >= team.nextWidthProbe) {
            team.nextWidthProbe = simulationTick + 5;
            surveyFormationRoom(row, group, team, lead, members, heading);
        }
        if (!detouring && team.yieldingTo == null && !PathBranches.turning(team.flow)) {
            double sidestep = passingDirection(team, lead, heading);
            if (sidestep != 0) {
                // Fold into single-file column when either this formation OR the passing opponent is mounted/wide!
                boolean opponentWide = team.passing != null && team.passing.gap >= 2.0;
                if (members > 1 && (lead.body.radius >= 0.55 || team.gap >= 2.0 || opponentWide)) {
                    narrowFormation(group, team, lead, members, heading);
                }
                if (tryPassFormation(row, team, lead, time, sidestep, speed)) {
                    detour.blocked = team.meetingBlocked = 0;
                    return;
                }
            }
        }
        var result = stepFormationLeader(row, team, lead, time, heading, heading, speed, false);
        if (result == FormationStep.CROWD) {
            boolean allowSidestep = team.yieldingTo == null
                    && (team.blockedByTeam == null || team.meetingBlocked >= 2);
            if (allowSidestep && moveLeaderAroundTraffic(row, team, lead, time, heading, speed)) {
                team.meetingBlocked = 0;
                return;
            }
            if (members > 1 && team.blockedByTeam != null && (lead.body.radius >= 0.55 || team.gap >= 2.0)) {
                narrowFormation(group, team, lead, members, heading);
            }
            yieldAtMeeting(row, team, lead);
            return;
        }
        team.meetingBlocked = 0;
        if (result == FormationStep.MOVED) {
            detour.blocked = 0;
            return;
        }
        if (remainingQueries() == 0) return;
        if (!waypointRoute && !row.isLine() && !detouring && lead.pointVisit.aim == null) {
            double nx = team.x + Math.sin(routeHeading) * speed * .1;
            double nz = team.z + Math.cos(routeHeading) * speed * .1;
            if (!PathBranches.segment(row, team.x, team.z, nx, nz, lead.body.radius)) {
                if (InfoPoints.isSpawn(row) && team.flow != null) team.flow.stuck = 11;
                turnBlockedFormation(row, team, lead, routeHeading);
                return;
            }
        }
        if (++detour.blocked >= 4 && detouring) {
            detour.reset();
            detour.blocked = 4;
        }
        if (detour.blocked < 2 || simulationTick < detour.retryAt || routeSearchesLeft == 0) return;
        routeSearchesLeft--;
        detour.retryAt = simulationTick + 10 + (team.first & 7);
        double gx = routeTarget != null ? routeTarget[0] : team.x + Math.sin(routeHeading) * 4.8;
        double gz = routeTarget != null ? routeTarget[2] : team.z + Math.cos(routeHeading) * 4.8;
        if (row.isLine() && !waypointRoute) {
            var target = PathBranches.at(row, team.flow, team.flow.progress + team.flow.direction * 3.4);
            gx = target[0]; gz = target[2];
        }
        double r = lead.body.radius;
        detour.route = CrowdDetour.find(new CrowdDetour.Point(team.x, lead.y, team.z), gx, gz,
                (from, x, z) -> trace(from.x(), from.y(), from.z(), x, z, r, lead.body.height, row.ground, null),
                () -> remainingQueries() > 0);
        detour.at = 0;
        if (InfoPoints.isSpawn(row) && !waypointRoute && team.flow != null && (detour.route.isEmpty() || detour.blocked >= 4)) {
            team.flow.stuck = 11;
            detour.reset();
        }
        if (detour.route.isEmpty() && detour.blocked >= 4 && !waypointRoute) turnBlockedFormation(row, team, lead, routeHeading);
    }

    private static double[] freeSpawnFormationVelocity(CrowdData.Emitter row, Formation team, Agent lead,
                                                       double pace, int influence) {
        if (team.flow == null) team.flow = PathBranches.create(row, team.first);
        double[] patrol = PathBranches.velocity(row, team.flow, team.x, team.z, lead.body.radius);
        double pLen = Math.hypot(patrol[0], patrol[1]);
        if (pLen > 1e-4) {
            team.routeHeading = Math.atan2(patrol[0], patrol[1]);
        }
        return areaFormationVelocity(row, team, lead, pace, influence);
    }

    private static double[] areaFormationVelocity(CrowdData.Emitter row, Formation team, Agent lead,
                                                   double pace, int influence) {
        double heading = team.routeHeading;
        double vx = Math.sin(heading) * pace, vz = Math.cos(heading) * pace;
        var mc = Minecraft.getInstance();
        var player = influence > 0 ? nearestPlayer(mc, lead, team.first, influence, false) : null;
        if (player != null) {
            avoidPoints = false;
            Vec3 pos = playerPosition(player);
            double dx = team.x - pos.x, dz = team.z - pos.z, distance = Math.hypot(dx, dz);
            if (distance > .001) {
                double strength = CrowdPace.repulsionSpeed(pace, distance, influence);
                if (WorldSystem.playerRadius < 0) strength *= -.9;
                vx += dx * strength / distance;
                vz += dz * strength / distance;
            }
            return new double[]{vx, vz};
        }
        var zoneHit = InvertedZones.zoneAt(row, team.x, team.y, team.z, lead.body.radius);
        if (zoneHit != null) {
            double direction = InvertedZones.outwardHeading(zoneHit, team.x, team.z, team.first);
            return new double[]{Math.sin(direction) * pace, Math.cos(direction) * pace};
        }
        Double zoneAvoid = InvertedZones.avoidHeading(row, team.x, team.y, team.z, lead.body.radius, vx, vz, team.first);
        if (zoneAvoid != null) {
            return new double[]{Math.sin(zoneAvoid) * pace, Math.cos(zoneAvoid) * pace};
        }
        var aversion = PointInfluence.aversionAt(row, team.x, team.y, team.z);
        if (aversion != null) {
            double direction = PointInfluence.outwardHeading(aversion, team.x, team.z, team.first);
            return new double[]{Math.sin(direction) * pace, Math.cos(direction) * pace};
        }
        if (!lead.floating && team.yieldingTo == null) {
            var visit = lead.pointVisit;
            var barrier = PointInfluence.avoidance(row, team.x, team.y, team.z, lead.body.radius, vx, vz);
            var aim = barrier == null
                    ? PointInfluence.destination(row, team.first, team.x, team.y, team.z, lead.body.radius,
                            simulationTick, visit, false, vx, vz)
                    : PointInfluence.bypass(barrier.point(), visit, team.first, team.x, team.z, lead.body.radius, vx, vz);
            if (aim != null) {
                double dx = aim.x() - team.x, dz = aim.z() - team.z, distance = Math.hypot(dx, dz);
                if (InfoPoints.type(aim.point()) == InfoPoints.Type.INTEREST && (distance < .8 || visit.staying())) {
                    if (!visit.staying()) visit.stop(simulationTick);
                    team.detour.reset();
                    return new double[]{0, 0};
                }
                if (distance < .48) visit.pass(simulationTick, team.first);
                else if (PathBranches.inside(row, aim.x(), aim.z(), lead.body.radius)) {
                    return new double[]{dx / distance * pace, dz / distance * pace};
                }
            }
        }
        return new double[]{vx, vz};
    }

    private static void yieldAtMeeting(CrowdData.Emitter row, Formation team, Agent lead) {
        var other = team.blockedByTeam;
        if (other == null || team.yieldingTo == other || other.yieldingTo == team
                || simulationTick < team.turnReady) return;
        double cosAlign = Math.cos(team.yaw - other.yaw);
        boolean mountedTeam = lead.body.radius >= 0.55 || team.gap >= 2.0;
        // Allow oblique-angle meetings (especially wide mounted wedges!) to break deadlocks cleanly
        if (cosAlign > (mountedTeam ? 0.55 : -.2) && team.meetingBlocked < 5) {
            team.meetingBlocked++;
            return;
        }
        boolean lowerPrio = team.priority < other.priority;
        if (lowerPrio && team.meetingBlocked < (mountedTeam ? 6 : 12)) {
            team.meetingBlocked++;
            return;
        }
        int wait = team.passing == other || other.passing == team ? (mountedTeam ? 4 : 7) : 3;
        if (++team.meetingBlocked < wait) return;
        team.yieldingTo = other;
        team.passing = null;
        team.detour.reset();
        team.turnReady = simulationTick + (mountedTeam ? 18 : 24);
        double turnDelta = cosAlign < -0.2 ? Math.PI : (((team.first & 1) == 0 ? 1.0 : -1.0) * 1.65);
        team.yieldHeading = team.yaw + turnDelta;
        if (row.isLine() && team.flow != null) PathBranches.reverse(team.flow);
        else {
            if (InfoPoints.isSpawn(row) && team.flow != null) team.flow.stuck = 11;
            team.routeHeading += turnDelta;
        }
        if (!planFormationArcTurn(row, team, lead, team.yieldHeading)) {
            turnBlockedFormation(row, team, lead, team.yaw);
        }
    }

    private static boolean planFormationArcTurn(CrowdData.Emitter row, Formation team, Agent lead, double targetHeading) {
        if (lead == null || remainingQueries() < 6) return false;
        double signedDelta = CrowdFlow.rotate(0, targetHeading - team.yaw, Math.PI);
        double delta = Math.abs(signedDelta);
        if (delta < .75) return false;
        boolean uTurn = delta > 2.55;
        double sweep = uTurn ? Math.PI : delta;
        int steps = Math.max(3, Math.min(6, (int)Math.ceil(sweep / .55)));
        double r = lead.body.radius, h = lead.body.height;
        double baseRadius = Math.max(1.15, team.halfWidth * team.gap + r + .35);
        int preferredSide = uTurn ? (team.passing != null || team.roomRight >= team.roomLeft ? 1 : -1)
                : (signedDelta >= 0 ? 1 : -1);
        int[] sides = uTurn ? new int[]{preferredSide, -preferredSide} : new int[]{preferredSide};
        for (double radius : new double[]{baseRadius, Math.max(.90, baseRadius * .70)}) {
            for (int s : sides) {
                double cx = team.x + s * radius * Math.cos(team.yaw);
                double cz = team.z - s * radius * Math.sin(team.yaw);
                double px = team.x, py = lead.y, pz = team.z;
                var points = new ArrayList<CrowdDetour.Point>(steps);
                boolean ok = true;
                for (int k = 1; k <= steps; k++) {
                    double theta = team.yaw + s * sweep * ((double)k / steps);
                    double nx = cx - s * radius * Math.cos(theta);
                    double nz = cz + s * radius * Math.sin(theta);
                    if (!freeRouteActive && !PathBranches.insideTravelArea(row, nx, nz, r)) { ok = false; break; }
                    double ny = traceOpeningDoors(px, py, pz, nx, nz, r, h, row.ground, null, false);
                    if (!Double.isFinite(ny)) { ok = false; break; }
                    points.add(new CrowdDetour.Point(nx, ny, nz));
                    px = nx; py = ny; pz = nz;
                }
                if (ok) {
                    team.arcRoute = List.copyOf(points);
                    team.arcAt = 0;
                    team.detour.reset();
                    return true;
                }
            }
        }
        return false;
    }

    private static void turnBlockedFormation(CrowdData.Emitter row, Formation team, Agent leader, double heading) {
        if (simulationTick < team.turnReady) return;
        team.turnReady = simulationTick + 20;
        double r = leader.body.radius, h = leader.body.height;
        if (row.isLine()) {
            var behind = PathBranches.at(row, team.flow, team.flow.progress - team.flow.direction * .65);
            if (Math.hypot(behind[0] - team.x, behind[2] - team.z) > .2
                    && Double.isFinite(trace(team.x, leader.y, team.z, behind[0], behind[2], r, h, row.ground, null))) {
                PathBranches.reverse(team.flow);
                team.detour.reset();
                planFormationArcTurn(row, team, leader, team.yaw + Math.PI);
            }
            return;
        }
        if (planFormationArcTurn(row, team, leader, heading + Math.PI)) {
            team.routeHeading = heading + Math.PI;
            team.detour.reset();
            return;
        }
        for (double turn : FORMATION_TURNS) {
            double candidate = heading + turn;
            double x = team.x + Math.sin(candidate) * .80, z = team.z + Math.cos(candidate) * .80;
            if (!Double.isFinite(trace(team.x, leader.y, team.z, x, z, r, h, row.ground, null))) continue;
            team.routeHeading = candidate;
            team.detour.reset();
            return;
        }
    }

    private static boolean tryPassFormation(CrowdData.Emitter row, Formation team, Agent lead, double time,
                                            double sidestep, double speed) {
        double heading = team.passingHeading;
        var result = stepFormationLeader(row, team, lead, time, heading, heading + sidestep, speed, true);
        if (result == FormationStep.MOVED) return true;
        if (result == FormationStep.TERRAIN) {
            if (stepFormationLeader(row, team, lead, time, heading, heading + sidestep * .42, speed, true) == FormationStep.MOVED
                    || stepFormationLeader(row, team, lead, time, heading, heading + sidestep * .14, speed, true) == FormationStep.MOVED) return true;
        }
        if (result == FormationStep.CROWD && stepFormationLeader(row, team, lead, time,
                heading, heading + Math.PI / 2, speed * .65, true) == FormationStep.MOVED) return true;
        return stepFormationLeader(row, team, lead, time, heading, heading, speed, true) == FormationStep.MOVED;
    }

    private static boolean moveLeaderAroundTraffic(CrowdData.Emitter row, Formation team, Agent lead, double time,
                                                   double heading, double speed) {
        double forward = trafficHeading(row, team, heading);
        for (double movement : TRAFFIC_STEPS) {
            for (double turn : PASS_TURNS) {
                if (stepFormationLeader(row, team, lead, time, forward, forward + turn, speed * movement, true)
                        == FormationStep.MOVED) return true;
                if (remainingQueries() == 0) return false;
            }
        }
        return false;
    }

    private static double trafficHeading(CrowdData.Emitter row, Formation team, double fallback) {
        if (!row.isLine() || team.flow == null) return fallback;
        var flow = team.flow;
        var from = PathBranches.at(row, flow, flow.progress);
        var next = PathBranches.at(row, flow, flow.progress + flow.direction * .45);
        double dx = next[0] - from[0], dz = next[2] - from[2];
        return dx * dx + dz * dz > .0025 ? Math.atan2(dx, dz) : fallback;
    }

    private static double passingDirection(Formation team, Agent leader, double heading) {
        boolean wideMounted = leader.body.radius >= 0.55 || team.gap >= 2.0;
        double scanDist = wideMounted ? Math.min(9.5, 3.2 + team.halfWidth * team.gap + leader.body.radius * 2.5) : 3.3;
        double keepDist = wideMounted ? Math.max(7.5, scanDist + 2.5) : 5.5;
        Formation other = team.passing;
        if (other != null) {
            double sin = Math.sin(team.passingHeading), cos = Math.cos(team.passingHeading);
            double dx = other.x - team.x, dz = other.z - team.z;
            double ahead = dx * sin + dz * cos, across = dx * cos - dz * sin;
            double ownTail = simulationTick < team.columnUntil
                    ? Math.max(team.extent.ahead() * team.gap, (team.members.length - 1) * team.gap)
                    : team.extent.ahead() * team.gap;
            double otherTail = simulationTick < other.columnUntil
                    ? Math.max(other.extent.ahead() * other.gap, (other.members.length - 1) * other.gap)
                    : other.extent.ahead() * other.gap;
            double tail = ownTail + otherTail;
            if (simulationTick - other.plannedAt <= 3 && other.flow != null && other.passage == null && Math.abs(other.y - team.y) < 2.5
                    && ahead > -tail - 1.2 && ahead < keepDist && Math.abs(across) < keepDist) {
                double progress = team.x * cos - team.z * sin;
                return Compat1201.clamp((team.passingSide - progress) * 1.5, 0, .95) + 1e-5;
            }
            team.passing = null;
        }
        double sin = Math.sin(heading), cos = Math.cos(heading);
        SPACING.nearby(leader.body, team.x, team.y, team.z, scanDist, NEIGHBORS);
        double nearest = Math.max(4.0, scanDist);
        double shift = 0;
        for (var body : NEIGHBORS) {
            if (!(body.formation instanceof Formation candidate) || candidate == team
                    || simulationTick - candidate.plannedAt > 3 || candidate.flow == null || candidate.passage != null) continue;
            double dx = candidate.x - team.x, dz = candidate.z - team.z;
            double ahead = dx * sin + dz * cos, across = dx * cos - dz * sin;
            boolean eitherWide = wideMounted || body.radius >= 0.55 || candidate.gap >= 2.0;
            if (ahead < -.45 || ahead > nearest || Math.cos(candidate.yaw - heading) > (eitherWide ? .65 : .35)) continue;
            // When mounted formations narrow into single-file during passing, required clearance is compact & clean!
            double ownWidth = eitherWide ? Math.min(team.leftReach * team.gap, 0.9) : team.leftReach * team.gap;
            double otherWidth = eitherWide ? Math.min(candidate.leftReach * candidate.gap, 0.9) : candidate.leftReach * candidate.gap;
            double gap = leader.body.radius + body.radius + .25 + ownWidth + otherWidth;
            if (Math.abs(across) >= gap) continue;
            nearest = ahead;
            team.passing = candidate;
            shift = Math.max(eitherWide ? .65 : .32, gap * .5 + across * .5);
        }
        if (team.passing == null) return 0;
        team.passingHeading = heading;
        team.passingSide = team.x * cos - team.z * sin + shift;
        return Math.min(.95, shift * 1.5);
    }

    private static void surveyFormationRoom(CrowdData.Emitter row, Group group, Formation team, Agent leader,
                                             int members, double heading) {
        if (leader == null || team.halfWidth == 0 || remainingQueries() < 6) return;
        double sin = Math.sin(heading), cos = Math.cos(heading);
        double probeDist = freeRouteActive ? .80 : 1.25;
        double x = leader.x + sin * probeDist, z = leader.z + cos * probeDist;
        double r = leader.body.radius, h = leader.body.height;
        double y = trace(leader.x, leader.y, leader.z, x, z, r, h, row.ground, null);
        if (!Double.isFinite(y)) return;
        double wantedRight = Math.min(2.25, (team.halfWidth - team.leaderAcross) * team.gap);
        double wantedLeft = Math.min(2.25, team.leftReach * team.gap);
        double width = 2 * r + .10;
        team.roomRight = roomOnSide(row, x, y, z, cos, -sin, r, h, Math.min(2.25, Math.max(width, wantedRight)));
        team.roomLeft = roomOnSide(row, x, y, z, -cos, sin, r, h, Math.min(2.25, Math.max(width, wantedLeft)));
        if (team.roomLeft + team.roomRight < width && team.arcRoute.isEmpty()) narrowFormation(group, team, leader, members, heading);
        else if (team.passing == null) team.columnUntil = Math.min(team.columnUntil, simulationTick + 5);
    }

    private static double roomOnSide(CrowdData.Emitter row, double x, double y, double z, double dx, double dz,
                                     double r, double h, double limit) {
        if (Double.isFinite(trace(x, y, z, x + dx * limit, z + dz * limit, r, h, row.ground, null))) return limit;
        double lower = 0, upper = limit;
        for (int i = 0; i < 4 && remainingQueries() > 0; i++) {
            double test = (lower + upper) * .5;
            if (Double.isFinite(trace(x, y, z, x + dx * test, z + dz * test, r, h, row.ground, null))) lower = test;
            else upper = test;
        }
        return lower;
    }

    private static void narrowFormation(Group group, Formation team, Agent lead, int members, double heading) {
        if (lead == null || members <= 1) return;
        if (simulationTick >= team.columnUntil || team.queueRanks[members - 1] == 0) {
            var order = new ArrayList<Integer>(members - 1);
            for (int i = 1; i < members; i++) order.add(i);
            double sin = Math.sin(heading), cos = Math.cos(heading);
            order.sort(Comparator.comparingDouble((Integer slot) -> {
                var actor = group.agents.get(team.members[slot]);
                if (actor == null) return Double.MAX_VALUE;
                return -(actor.x - lead.x) * sin - (actor.z - lead.z) * cos + .09 * slot;
            }));
            for (int i = 0; i < order.size(); i++) team.queueRanks[order.get(i)] = i + 1;
        }
        team.columnUntil = simulationTick + 16;
    }

    private static void escapeAndRegroup(CrowdData.Emitter row, Group group, Formation team, int members, double time) {
        boolean escaping = false;
        for (int i = 0; i < members; i++) {
            if (isRagdolled(row, team.members[i])) continue;
            var actor = group.agents.get(team.members[i]);
            if (actor == null) continue;
            var box = bodyBox(actor.x, actor.y, actor.z, actor.body.radius, actor.body.height);
            var createThreat = plotFrame == null && CreateObstacles.CLIENT.hasNearbyStructures()
                    ? CreateObstacles.CLIENT.threat(box) : null;
            var sableThreat = row.subLevel == null && SableObstacles.CLIENT.enabled()
                    ? SableObstacles.CLIENT.approaching(box) : null;
            boolean insideSable = sableThreat == null && SableObstacles.CLIENT.enabled()
                    && blockedByStructures(actor.x, actor.y, actor.z, actor.x, actor.y, actor.z, actor.body.radius, actor.body.height);
            actor.formationEvading = createThreat != null || sableThreat != null || insideSable;
            if (!actor.formationEvading) continue;
            escaping = true;
            if (motionPending(actor, time)) continue;
            SPACING.nearbyIncludingFormation(actor.body, actor.x, actor.y, actor.z, NEIGHBORS);
            boolean moved = createThreat != null && avoidCreate(row, actor, createThreat, time, .1)
                    || sableThreat != null && avoidStructure(row, actor, sableThreat, actor.body.radius, actor.body.height, time, .1)
                    || insideSable && leaveStructure(row, actor, actor.body.radius, actor.body.height, time, .1);
            if (moved) SPACING.reserve(actor.body, actor.fx, actor.fz);
        }
        if (escaping) {
            if (!team.passage.looseSpawn) followFormation(row, group, team, members, time);
            return;
        }
        var leader = actingLeader(row, group, team, members);
        if (leader == null || motionPending(leader, time)) return;
        team.passage = null;
        team.x = leader.x; team.y = leader.y; team.z = leader.z;
        team.yaw = team.routeHeading = leader.renderYaw;
        team.trail.reset(team.x, team.z, team.yaw);
        if (team.flow == null) team.flow = PathBranches.create(row, team.first);
        PathBranches.attach(row, team.flow, team.x, team.y, team.z);
        leader.flow = team.flow;
        for (int i = 0; i < members; i++) {
            var actor = group.agents.get(team.members[i]);
            if (actor == null) continue;
            actor.body.cohesive = true;
            actor.detour.reset();
        }
    }

    private enum FormationStep { MOVED, CROWD, TERRAIN }

    private static boolean motionPending(Agent actor, double time) {
        return actor.trackCount > 0 && time + 1e-8 < actor.transitionStart + actor.transitionDuration;
    }

    private static FormationStep stepFormationLeader(CrowdData.Emitter row, Formation team, Agent lead, double time,
                                                       double heading, double travel, double speed, boolean avoiding) {
        return stepFormationLeader(row, team, lead, time, heading, travel, speed, avoiding, false);
    }

    private static FormationStep stepFormationLeader(CrowdData.Emitter row, Formation team, Agent lead, double time,
                                                       double heading, double travel, double speed, boolean avoiding, boolean combat) {
        double desiredYaw = combat ? travel : heading;
        boolean leadMounted = isMounted(row, (int) lead.body.id);
        double combatTurnCap = leadMounted ? 0.38 : 0.55;
        double nextYaw = CrowdFlow.rotate(team.yaw, desiredYaw, combat ? combatTurnCap : .28);
        double turning = Math.abs(CrowdFlow.rotate(0, desiredYaw - nextYaw, Math.PI));
        double step = combat
                ? speed * .10 * Compat1201.clamp(1 - turning / 2.2, .45, 1)
                : (!team.arcRoute.isEmpty() && turning < .90
                        ? speed * .10 * Compat1201.clamp(1 - turning / .95, .30, 1)
                        : speed * .10 * Compat1201.clamp(1 - turning / .52, 0, 1));
        if (!combat && step < .005) {
            holdPosition(lead);
            turnInPlace(lead, nextYaw, time, .10);
            team.yaw = nextYaw;
            team.movingUntil = Math.max(team.movingUntil, time + .10);
            return FormationStep.MOVED;
        }
        double direction = (avoiding || combat) ? travel : nextYaw;
        if (combat && Math.abs(CrowdFlow.rotate(0, direction - lead.renderYaw, Math.PI)) > 2.15) {
            holdPosition(lead);
            double turnTarget = CrowdFlow.rotate(lead.renderYaw, direction, leadMounted ? 0.55 : 0.85);
            turnInPlace(lead, turnTarget, time, .12);
            team.yaw = turnTarget;
            team.movingUntil = Math.max(team.movingUntil, time + .12);
            return FormationStep.MOVED;
        }
        lead.body.intentX = Math.sin(direction);
        lead.body.intentZ = Math.cos(direction);
        if (Math.hypot(team.x - lead.x, team.z - lead.z) > .25) {
            team.x = lead.x;
            team.y = lead.y;
            team.z = lead.z;
        }
        double x = team.x + Math.sin(direction) * step, z = team.z + Math.cos(direction) * step;
        var result = stepFormationMember(row, team, lead, x, z, time, avoiding || combat);
        if (result != FormationStep.MOVED) return result;
        lead.facingPlayer = false;
        lead.lookDuration = 0;
        lead.toYaw = CrowdFlow.rotate(lead.fromYaw, nextYaw, combat ? combatTurnCap : .35);
        team.trail.advance(x, z, team.members.length * team.gap);
        team.x = x; team.y = lead.fy; team.z = z; team.yaw = nextYaw;
        if (team.flow != null) {
            team.flow.heading = nextYaw;
            PathBranches.moved(row, team.flow, x, z, step);
        }
        return FormationStep.MOVED;
    }

    private static void followFormation(CrowdData.Emitter row, Group group, Formation team, int members, double time) {
        boolean combatDeploy = isFormationAggroed(group, team, simulationTick);
        var leader = actingLeader(row, group, team, members);
        if (leader == null) return;
        boolean combatMelee = combatDeploy && unitCombatRole(row, (int) leader.body.id) != CrowdTeams.CombatRole.RANGED;
        boolean leaderHolding = (!motionPending(leader, time) && leader.trackCount == 0)
                || time + 1e-8 >= team.movingUntil;
        // 5A Staggered formation halt + officer subtle look-back when halted
        if (leaderHolding) {
            if (team.leaderStoppedTick == Long.MIN_VALUE) {
                team.leaderStoppedTick = simulationTick;
                team.leaderCheckBackAt = simulationTick + 32 + (team.first & 15);
            } else if (!combatDeploy && members > 1 && simulationTick >= team.leaderCheckBackAt
                    && !motionPending(leader, time)) {
                team.leaderCheckBackAt = simulationTick + 75 + Math.floorMod(team.first * 13, 35);
                double glanceSide = ((team.first + simulationTick / 80L) & 1L) == 0L ? 0.38 : -0.38;
                leader.lookFrom = leader.renderYaw;
                leader.lookTo = leader.renderYaw + glanceSide;
                leader.lookStart = time;
                leader.lookDuration = 0.45;
            }
        } else {
            team.leaderStoppedTick = Long.MIN_VALUE;
        }
        double queueGap = Math.min(team.gap, 2 * leader.body.radius + .25);
        boolean singleFile = !combatDeploy && simulationTick < team.columnUntil;
        boolean compressed = singleFile || team.roomLeft + .18 < team.leftReach * team.gap
                || team.roomRight + .18 < (team.halfWidth - team.leaderAcross) * team.gap;
        double lag = 0;
        double tCos = Math.cos(team.yaw), tSin = Math.sin(team.yaw);
        for (int i = 0; i < members; i++) {
            var actor = group.agents.get(team.members[i]);
            if (actor == null || actor == leader || actor.hidden || actor.falling || actor.formationEvading || isRagdolled(row, team.members[i])) continue;
            lag = Math.max(lag, Math.hypot(leader.renderX - actor.renderX, leader.renderZ - actor.renderZ)
                    + actor.ahead - Math.abs(actor.across));
            if (motionPending(actor, time)) continue;
            if (!combatDeploy && team.blockedByMember && yieldToLeader(row, team, leader, actor, time)) continue;

            double preferred = actor.across;
            if (combatDeploy) {
                double latScale = combatMelee ? 0.72 : 1.15;
                if (Math.abs(preferred) < 0.25) {
                    preferred = ((i & 1) == 0 ? 1.0 : -1.0) * (((i + 1) / 2)) * latScale;
                } else {
                    preferred *= combatMelee ? 0.95 : 1.45;
                }
                if (combatMelee) preferred = Compat1201.clamp(preferred, -1.85, 1.85);
            }
            if (team.leftReach < .04 && team.roomRight < queueGap && team.roomLeft >= queueGap) preferred = -preferred;
            else if (team.halfWidth - team.leaderAcross < .04 && team.roomLeft < queueGap && team.roomRight >= queueGap) preferred = -preferred;
            boolean holdingShoulder = !combatDeploy && team.passing != null && (compressed || team.halfWidth == 0
                    || row.isLine() && row.width < team.halfWidth * 2 * team.gap + 1);
            double combatCap = combatMelee ? 1.85 : 4.5;
            double across = singleFile || holdingShoulder ? 0 : Compat1201.clamp(preferred, -Math.max(team.roomLeft, combatDeploy ? combatCap : 0.0), Math.max(team.roomRight, combatDeploy ? combatCap : 0.0));
            if (!combatDeploy && simulationTick < actor.shoulderUntil) across = Compat1201.clamp(across, -actor.shoulderLimit, actor.shoulderLimit);
            double behind = singleFile && team.queueRanks[i] > 0 ? team.queueRanks[i] * queueGap
                    : (combatMelee ? ((i / 3) * 0.85 - 0.15) : combatDeploy ? ((i / 5) * 1.20) : -actor.ahead);
            if (!singleFile && !combatDeploy && Math.abs(preferred) > .1 && Math.abs(across) < queueGap * .70) {
                behind += Math.min(queueGap, Math.abs(preferred - across));
            }
            actor.trailBehind = approach(actor.trailBehind, behind, combatDeploy ? .65 : .18);
            actor.trailAcross = approach(actor.trailAcross, across, combatDeploy ? .55 : .12);
            FormationTrail.Position target;
            if (combatDeploy) {
                double tx = team.x + actor.trailAcross * tCos - actor.trailBehind * tSin;
                double tz = team.z - actor.trailBehind * tCos - actor.trailAcross * tSin;
                target = new FormationTrail.Position(tx, tz, team.yaw);
            } else {
                target = team.trail.slot(actor.trailBehind, actor.trailAcross, team.gap * .55);
                if (target == null) target = new FormationTrail.Position(team.x, team.z, team.yaw);
            }
            if (holdingShoulder) {
                // Move the rear members onto the same shoulder before the opposite leader reaches them.
                double rightX = Math.cos(team.passingHeading), rightZ = -Math.sin(team.passingHeading);
                double side = (team.x - target.x()) * rightX + (team.z - target.z()) * rightZ;
                side = Compat1201.clamp(side, -1, 1);
                target = new FormationTrail.Position(target.x() + side * rightX, target.z() + side * rightZ, target.yaw());
            }
            double distance = Math.hypot(target.x() - actor.x, target.z() - actor.z);
            long slotHaltGrace = 3L + Math.min(8L, (i * 2L) + (team.members[i] & 1L));
            boolean holdDue = leaderHolding && team.leaderStoppedTick != Long.MIN_VALUE
                    && (simulationTick - team.leaderStoppedTick) >= slotHaltGrace;
            if (leaderHolding && (distance <= (holdDue ? .32 : .09))) {
                holdPosition(actor);
                continue;
            }
            double speed;
            if (combatDeploy) {
                double leadSpeed = combatMelee ? 2.75 : 2.25;
                speed = distance > 1.0
                        ? Math.min(4.2, 2.4 + distance * 1.6)
                        : Math.max(1.15, Math.min(leadSpeed + 0.40, leadSpeed * 0.80 + distance * 2.1));
            } else {
                speed = rejoinSpeed(actor, row.speed, distance, Math.max(.48, team.gap * .35));
            }
            FormationStep result = stepTowardSlot(row, team, actor, target, time, speed * .10, team.passing != null || combatDeploy);
            if (result == FormationStep.TERRAIN && distance > .18 && remainingQueries() > 0) {
                // Keep the other flank intact when this member alone reaches a corner.
                double innerAcross = actor.trailAcross * .6;
                double innerBehind = actor.trailBehind + Math.abs(actor.trailAcross - innerAcross);
                var inside = combatDeploy
                        ? new FormationTrail.Position(
                                team.x + innerAcross * tCos - innerBehind * tSin,
                                team.z - innerBehind * tCos - innerAcross * tSin,
                                team.yaw)
                        : team.trail.slot(innerBehind, innerAcross, team.gap * .55);
                if (inside == null) inside = target;
                if (stepTowardSlot(row, team, actor, inside, time, speed * .10, team.passing != null || combatDeploy) == FormationStep.MOVED) {
                    actor.trailAcross = innerAcross;
                    actor.trailBehind = innerBehind;
                    actor.shoulderLimit = Math.abs(innerAcross);
                    actor.shoulderUntil = simulationTick + 12;
                } else if (distance > .60) recoverFormationSlot(row, team, actor, team.members[i], target, speed, time);
            } else if (result == FormationStep.CROWD && distance > (combatDeploy ? .48 : .18)) {
                if (!moveMemberAroundTraffic(row, team, actor, target.yaw(), speed, time, !combatDeploy) && distance > .70) {
                    recoverFormationSlot(row, team, actor, team.members[i], target, speed, time);
                }
            } else if (result == FormationStep.MOVED) actor.detour.reset();
        }
        // Beyond the normal depth of the formation, ease the leader's pace while every member catches up independently.
        double targetPace = lag > 2.2 ? Compat1201.clamp(1 - (lag - 2.2) * .12, .65, .88) : compressed ? .88 : 1;
        if (!team.arcRoute.isEmpty() || Math.abs(CrowdFlow.rotate(0, team.routeHeading - team.yaw, Math.PI)) > .35) {
            targetPace = Math.min(targetPace, .75);
        }
        team.pace = approach(team.pace, targetPace, .055);
    }

    private static boolean moveMemberAroundTraffic(CrowdData.Emitter row, Formation team, Agent actor, double heading,
                                                   double speed, double time, boolean updateFacing) {
        double forward = trafficHeading(row, team, heading);
        for (double movement : TRAFFIC_STEPS) {
            double step = Math.min(.24, speed * .10) * movement;
            for (double turn : PASS_TURNS) {
                double direction = forward + turn;
                double x = actor.x + Math.sin(direction) * step, z = actor.z + Math.cos(direction) * step;
                if (stepFormationMember(row, team, actor, x, z, time, true) == FormationStep.MOVED) {
                    if (updateFacing) faceFormationMember(actor, heading);
                    return true;
                }
                if (remainingQueries() == 0) return false;
            }
        }
        return false;
    }

    private static void recoverFormationSlot(CrowdData.Emitter row, Formation team, Agent actor, int index,
                                             FormationTrail.Position target, double speed, double time) {
        var detour = actor.detour;
        if (detour.at < detour.route.size() && Math.hypot(actor.goalX - target.x(), actor.goalZ - target.z()) > 1.1) detour.reset();
        if (detour.at >= detour.route.size()) {
            actor.goalX = target.x(); actor.goalZ = target.z();
            if (!findDetour(row, actor, index, actor.body.radius, actor.body.height, simulationTick, target.yaw(), true)) return;
        }
        while (detour.at < detour.route.size()) {
            var next = detour.route.get(detour.at);
            if (Math.hypot(actor.x - next.x(), actor.z - next.z()) <= .16) { detour.at++; continue; }
            var waypoint = new FormationTrail.Position(next.x(), next.z(), target.yaw());
            if (stepTowardSlot(row, team, actor, waypoint, time, speed * .10, false) != FormationStep.MOVED && ++detour.blocked > 5)
                detour.reset();
            return;
        }
        detour.reset();
    }

    private static boolean yieldToLeader(CrowdData.Emitter row, Formation team, Agent lead, Agent actor, double time) {
        double vx = lead.body.intentX, vz = lead.body.intentZ;
        if (Math.hypot(vx, vz) < .01) return false;
        double dx = actor.x - lead.x, dz = actor.z - lead.z;
        double across = dx * vz - dz * vx, ahead = dx * vx + dz * vz;
        double gap = lead.body.radius + actor.body.radius;
        boolean blocksLeader = Math.hypot(dx, dz) < gap + .40
                && CrowdSpacing.blocksStep(lead.body, actor.body, lead.x, lead.z, vx * .24, vz * .24);
        boolean inLaneAhead = ahead > .25 && ahead < 2.6 && Math.abs(across) < gap;
        if (!(blocksLeader || inLaneAhead)) return false;
        int side = Math.abs(across) < .025 ? ((actor.body.id & 1) == 0 ? 1 : -1) : across > 0 ? 1 : -1;
        double heading = Math.atan2(vx, vz);
        for (double turn : CLEAR_LEADER_TURNS) {
            double direction = heading + side * turn;
            double x = actor.x + Math.sin(direction) * .16, z = actor.z + Math.cos(direction) * .16;
            if (stepFormationMember(row, team, actor, x, z, time, true) != FormationStep.MOVED) continue;
            faceFormationMember(actor, heading);
            return true;
        }
        return false;
    }

    private static double approach(double current, double target, double step) {
        return current + Compat1201.clamp(target - current, -step, step);
    }

    private static double rejoinSpeed(Agent actor, double speed, double distance, double limit) {
        actor.runEffort = actor.floating ? 0 : Compat1201.clamp((distance - limit + .18) * 2.8, 0, 1);
        return actor.floating ? CrowdWater.SWIM_SPEED
                : Compat1201.clamp(Math.max(.65, speed * 1.16) + 1.55 * actor.runEffort, .65, 3.8);
    }

    private static FormationStep stepTowardSlot(CrowdData.Emitter row, Formation team, Agent actor,
                                                FormationTrail.Position target, double time, double step, boolean avoiding) {
        double dx = target.x() - actor.x, dz = target.z() - actor.z;
        double distance = Math.hypot(dx, dz);
        double minGap = avoiding ? .09 : .045;
        if (distance < minGap) {
            if (!avoiding && Math.abs(CrowdFlow.rotate(0, target.yaw() - actor.renderYaw, Math.PI)) > .05) {
                faceFormationMember(actor, target.yaw());
            }
            return FormationStep.MOVED;
        }
        double moveHeading = Math.atan2(dx, dz);
        double facing = moveHeading;
        if (!avoiding && distance <= .32) {
            double settle = Compat1201.clamp((.32 - distance) / .18, 0, 1);
            facing = CrowdFlow.rotate(moveHeading, target.yaw(), settle * Math.PI);
        }
        if (!avoiding && distance > .20 && Math.abs(CrowdFlow.rotate(0, moveHeading - actor.renderYaw, Math.PI)) > 1.65) {
            holdPosition(actor);
            turnInPlace(actor, moveHeading, time, .10);
            return FormationStep.MOVED;
        }
        double fraction = Math.min(1, step / distance);
        var result = stepFormationMember(row, team, actor, actor.x + dx * fraction, actor.z + dz * fraction, time, avoiding);
        if (result == FormationStep.MOVED && !avoiding) faceFormationMember(actor, facing);
        return result;
    }

    private static boolean isMounted(CrowdData.Emitter row, int index) {
        return row != null && CrowdRoster.mount(row, index) != null;
    }

    private static boolean shouldFaceCombatTarget(CrowdData.Emitter row, int index, Agent actor,
                                                  double targetYaw, double time, boolean allowFootBackpedal) {
        if (actor == null) return false;
        if (!motionPending(actor, time)) return true;
        if (isMounted(row, index)) return false;
        if (allowFootBackpedal) return true;
        double moveDx, moveDz;
        if (actor.trackCount >= 2 && actor.track != null) {
            int last = (actor.trackCount - 1) * 3;
            moveDx = actor.track[last] - actor.track[0];
            moveDz = actor.track[last + 2] - actor.track[2];
        } else {
            moveDx = actor.fx - actor.x;
            moveDz = actor.fz - actor.z;
        }
        if (moveDx * moveDx + moveDz * moveDz < 1e-6) return true;
        double moveHeading = Math.atan2(moveDx, moveDz);
        return Math.cos(moveHeading - targetYaw) > 0.55;
    }

    private static void faceFormationMember(Agent actor, double heading) {
        actor.lookDuration = 0;
        if (!Double.isFinite(heading)) return;
        double cur = Double.isFinite(actor.renderYaw) ? actor.renderYaw : actor.fromYaw;
        if (Math.abs(CombatTactics.wrapAngle(heading - cur)) < 0.06) return;
        double next = CrowdFlow.rotate(cur, heading, 0.24);
        actor.renderYaw = next;
        actor.fromYaw = next;
        actor.toYaw = next;
    }

    private static FormationStep stepFormationMember(CrowdData.Emitter row, Formation team, Agent actor,
                                                      double x, double z, double time, boolean avoiding) {
        var body = actor.body;
        boolean combatMove = freeRouteActive || actor.aggroUntil >= simulationTick || actor.away.active;
        double dx = x - actor.x, dz = z - actor.z;
        SPACING.nearbyIncludingFormation(body, actor.x, actor.y, actor.z, NEIGHBORS);
        if (body.leader) {
            team.blockedByMember = false;
            team.blockedByTeam = null;
        }
        SHOVE_CANDIDATES.clear();
        for (var other : NEIGHBORS) {
            var opponent = other.formation instanceof Formation formation ? formation : null;
            if (combatMove) {
                // Solid combat hitbox clearance: never let teammates or rival combat squads merge into one blob.
                if (other.formation == null) {
                    if (!CrowdSpacing.blocksStep(body, other, actor.x, actor.z, dx, dz, 0.92)) continue;
                    SHOVE_CANDIDATES.add(other);
                    continue;
                }
                double clear = CombatTactics.combatClearance(body, other);
                double clearSq = clear * clear;
                double curSq = (actor.x - other.x) * (actor.x - other.x) + (actor.z - other.z) * (actor.z - other.z);
                double nxtSq = (x - other.x) * (x - other.x) + (z - other.z) * (z - other.z);
                double resSq = (x - other.targetX) * (x - other.targetX) + (z - other.targetZ) * (z - other.targetZ);
                boolean violatesCur = nxtSq < clearSq && (curSq >= clearSq || nxtSq <= curSq + 0.008);
                boolean violatesRes = (Math.abs(other.targetX - other.x) > 1e-4 || Math.abs(other.targetZ - other.z) > 1e-4)
                        && resSq < clearSq && (curSq >= clearSq || resSq <= curSq + 0.008);
                if (violatesCur || violatesRes) {
                    if (other.formation == team && body.leader) team.blockedByMember = true;
                    if (body.leader && other.formation instanceof Formation opposing && opposing != team) team.blockedByTeam = opposing;
                    return FormationStep.CROWD;
                }
                continue;
            }
            boolean wideMount = body.radius >= 0.55 || other.radius >= 0.55;
            boolean squeezingPast = opponent != null && opponent != team
                    && team.yieldingTo == null && opponent.yieldingTo == null
                    && (team.passing == opponent || opponent.passing == team
                        || Math.cos(team.yaw - opponent.yaw) < (wideMount ? 0.45 : -.35));
            double clearance = squeezingPast ? (wideMount ? 0.54 : MEETING_CLEARANCE) : 1;
            if (!CrowdSpacing.blocksStep(body, other, actor.x, actor.z, dx, dz, clearance)) continue;
            if (other.formation == null) {
                var walker = WALKERS.get(other);
                boolean fixed = walker != null && fixedWalker(walker);
                double heading = fixed ? trafficHeading(row, team, team.yaw) : team.yaw;
                double rightX = Math.cos(heading), rightZ = -Math.sin(heading);
                double across = (other.x - actor.x) * rightX + (other.z - actor.z) * rightZ;
                double after = across - dx * rightX - dz * rightZ;
                boolean gainingSideRoom = fixed && avoiding && Math.abs(after) > Math.abs(across) + .015;
                if ((Math.abs(across) > (body.radius + other.radius) * MEETING_CLEARANCE || gainingSideRoom)
                        && !CrowdSpacing.blocksStep(body, other, actor.x, actor.z, dx, dz, MEETING_CLEARANCE)) continue;
                if (!avoiding && fixed) {
                    return FormationStep.CROWD;
                }
                SHOVE_CANDIDATES.add(other);
            }
            else if (other.formation == team && body.leader) {
                team.blockedByMember = true;
            }
            else {
                if (body.leader && other.formation instanceof Formation opposing) team.blockedByTeam = opposing;
                return FormationStep.CROWD;
            }
        }
        if (!combatMove && !PathBranches.insideTravelArea(row, x, z, body.radius)
                && PathBranches.insideTravelArea(row, actor.x, actor.z, body.radius)) {
            return FormationStep.TERRAIN;
        }
        double y = traceOpeningDoors(actor.x, actor.y, actor.z, x, z, body.radius, body.height, row.ground, actor, avoiding);
        if (!Double.isFinite(y)) return FormationStep.TERRAIN;
        if (!combatMove && !outsideAttractionRing(x, y, z)) return FormationStep.CROWD;
        if (!SHOVE_CANDIDATES.isEmpty()) {
            int used = Math.min(FORMATION_SWEEP.length, Math.max(0, actor.scratchCount * 3));
            System.arraycopy(SWEEP, 0, FORMATION_SWEEP, 0, used);
            for (var walker : SHOVE_CANDIDATES) {
                if (!shoveWalker(row, actor, walker, x, z, time)) return FormationStep.CROWD;
            }
            System.arraycopy(FORMATION_SWEEP, 0, SWEEP, 0, used);
        }
        actor.fx = x; actor.fy = y; actor.fz = z;
        transition(actor, time, Math.hypot(dx, dz) / .10);
        actor.transitionDuration = actor.stepMotion ? .15 : .10;
        if (combatMove) {
            actor.facingPlayer = false;
            actor.lookDuration = 0;
            actor.gazeYaw = Double.NaN;
            if (dx * dx + dz * dz > 2.5e-5) {
                double cap = isMounted(row, (int) body.id) ? 0.38 : 0.55;
                actor.toYaw = CrowdFlow.rotate(actor.fromYaw, Math.atan2(dx, dz), cap);
            }
        }
        if (body.leader) team.movingUntil = Math.max(team.movingUntil, time + actor.transitionDuration);
        SPACING.reserve(body, x, z);
        return FormationStep.MOVED;
    }

    private static boolean fixedWalker(Agent walker) {
        return walker.standing || seated(walker) || sleeping(walker) || !walker.active || walker.owner.source != null
                && CrowdSpeed.pace(walker.owner.source, (int)walker.body.id) <= .01;
    }

    private static boolean shoveWalker(CrowdData.Emitter row, Agent mover, CrowdSpacing.Body body, double nx, double nz, double time) {
        Agent walker = WALKERS.get(body);
        if (walker == null || walker.hidden || walker.falling || walker.owner.source == null
                || !Objects.equals(row.subLevel, walker.owner.source.subLevel)) return false;
        if (walker.shovedAt == simulationTick) {
            return CrowdSpacing.clearsAlongside(mover.body, body, mover.x, mover.z, nx, nz, walker.fx, walker.fz, MEETING_CLEARANCE);
        }
        boolean fixed = fixedWalker(walker);
        double angle = fixed && mover.body.formation instanceof Formation team
                ? trafficHeading(row, team, team.yaw)
                : Math.atan2(nx - mover.x, nz - mover.z);
        double across = (body.x - mover.x) * Math.cos(angle) - (body.z - mover.z) * Math.sin(angle);
        int side = Math.abs(across) < .04 ? (fixed || (body.id & 1) != 0 ? -1 : 1) : across > 0 ? 1 : -1;
        double step = fixed ? Compat1201.clamp(Math.hypot(nx - mover.x, nz - mover.z) + .26, .30, .62)
                : Compat1201.clamp(Math.hypot(nx - mover.x, nz - mover.z) + .18, .22, .45);
        SPACING.nearbyIncludingFormation(body, body.x, body.y, body.z, NEIGHBORS);
        NEIGHBORS.remove(mover.body);
        var previousDomain = domain;
        var previousGroup = geometryGroup;
        boolean previousFreeRoute = freeRouteActive;
        try {
            domain = walker.owner.source;
            geometryGroup = walker.owner;
            freeRouteActive = walker.freeRoute;
            for (int attempt = 0; attempt < 3 && remainingQueries() > 0; attempt++) {
                double length = step * (attempt == 0 ? 1 : attempt == 1 ? .55 : .25);
                double clearance = attempt == 0 ? .83 : MEETING_CLEARANCE;
                for (double turn : fixed ? FIXED_YIELD_TURNS : SHOVE_TURNS) {
                    double heading = angle + side * turn;
                    double dx = Math.sin(heading) * length, dz = Math.cos(heading) * length;
                    double x = body.x + dx, z = body.z + dz;
                    if (!CrowdSpacing.clearsAlongside(mover.body, body, mover.x, mover.z, nx, nz, x, z, clearance)
                            || !CrowdSpacing.permits(body, NEIGHBORS, body.x, body.z, dx, dz)) continue;
                    double y = trace(body.x, body.y, body.z, x, z, body.radius, body.height, domain.ground, walker, true);
                    if (!Double.isFinite(y) || !outsideAttractionRing(x, y, z)) continue;
                    walker.shovedAt = walker.tick = simulationTick;
                    walker.sittingUntil = 0;
                    walker.seat = null;
                    walker.seatOrigin = null;
                    walker.seatRetry = Math.max(walker.seatRetry, simulationTick + 30);
                    if (walker.bed != null) OCCUPIED_BEDS.remove(walker.bed.head());
                    walker.sleepingUntil = 0;
                    walker.bed = null;
                    walker.bedOrigin = null;
                    walker.bedRetry = Math.max(walker.bedRetry, simulationTick + 60);
                    walker.facingPlayer = false;
                    walker.lookDuration = 0;
                    walker.runEffort = 0;
                    walker.active = true;
                    walker.frozen = null;
                    walker.detour.reset();
                    walker.x = body.x; walker.y = body.y; walker.z = body.z;
                    walker.fx = x; walker.fy = y; walker.fz = z;
                    transition(walker, time, length / .10);
                    walker.transitionDuration = walker.stepMotion ? .23 : .10;
                    if (domain.isLine()) PathBranches.moved(domain, walker.flow, x, z, length);
                    SPACING.reserve(body, x, z);
                    return true;
                }
            }
            return false;
        } finally {
            domain = previousDomain;
            geometryGroup = previousGroup;
            freeRouteActive = previousFreeRoute;
        }
    }

    private static Player interactionPlayer(Minecraft mc, Agent actor, int index, int range) {
        if (range > 0 && WorldSystem.playerRadius > 0 && actor.interactionStyle == CrowdPace.Style.BACKPEDAL) {
            if (mc.level.getEntity(actor.retreatPlayer) instanceof Player tracked && tracked.isAlive()) {
                var position = playerPosition(tracked);
                if (Math.abs(actor.y - position.y) < 3
                        && CrowdPace.holdsRetreat(Math.hypot(actor.x - position.x, actor.z - position.z), range)
                        && canInteract(mc, actor, tracked, index, false)) return tracked;
            }
            Player nearest = nearestPlayer(mc, actor, index, range, false);
            if (nearest != null && nearest.getId() != actor.retreatPlayer) {
                var random = ThreadLocalRandom.current();
                actor.escapeReaction = random.nextDouble(.28, .60);
                actor.escapeEffort = random.nextDouble(.7, 1);
            }
            actor.retreatPlayer = nearest == null ? -1 : nearest.getId();
            return nearest;
        }
        actor.retreatPlayer = -1;
        return nearestPlayer(mc, actor, index, range, false);
    }

    private static void updateEscapePace(Agent actor, Player target, int previousTarget, int range, double elapsed) {
        if (actor.floating || target == null || actor.retreatPlayer == -1 || actor.retreatPlayer != previousTarget) {
            actor.pursuit = 0;
            actor.escapeRunning = false;
            return;
        }
        // Measure the player's approach against the same actor position for both samples.
        double oldDistance = Math.hypot(actor.x - actor.playerX, actor.z - actor.playerZ);
        var position = playerPosition(target);
        double distance = Math.hypot(actor.x - position.x, actor.z - position.z);
        actor.pursuit = CrowdPace.pursuit(actor.pursuit, oldDistance - distance, elapsed);
        actor.escapeRunning = CrowdPace.escapeRunning(actor.escapeRunning, actor.pursuit, distance, range, actor.escapeReaction);
    }

    private static Player nearestPlayer(Minecraft mc, Agent actor, int index, int range, boolean notice) {
        if (range == 0 || dwellMode == 0) return null;
        Player nearest = null;
        double nearestSquared = (double) range * range;
        for (Player player : mc.level.players()) {
            var position = playerPosition(player);
            if (Math.abs(actor.y - position.y) >= 3) continue;
            double dx = actor.x - position.x, dz = actor.z - position.z;
            double squared = dx * dx + dz * dz;
            if ((squared < nearestSquared || nearest == null && squared <= nearestSquared + 1e-8)
                    && canInteract(mc, actor, player, index, notice)) {
                nearest = player;
                nearestSquared = squared;
            }
        }
        return nearest;
    }

    private static boolean noticeWaitingPlayer(Minecraft mc, Agent actor, int index, int range, double time) {
        Player notice = nearestPlayer(mc, actor, index, range, true);
        if (notice == null) {
            if (actor.noticingPlayer != -1) {
                actor.noticingPlayer = -1;
                actor.lookDuration = 0;
            }
            return false;
        }
        holdPosition(actor);
        if (actor.noticingPlayer != notice.getId() || time >= actor.lookStart + actor.lookDuration) {
            var position = playerPosition(notice);
            double yaw = Math.atan2(position.x - actor.x, position.z - actor.z);
            actor.noticingPlayer = notice.getId();
            actor.lookFrom = actor.renderYaw;
            actor.lookTo = CrowdFlow.rotate(actor.renderYaw, yaw, Math.PI);
            actor.lookStart = time;
            actor.lookDuration = .45 + Math.floorMod(index * 19, 31) / 100.0;
        }
        return true;
    }

    private static boolean canInteract(Minecraft mc, Agent actor, Player player, int index, boolean notice) {
        boolean tracking = actor.interactionMode == dwellMode && actor.interactionTarget == player.getId();
        var dwell = PLAYER_DWELL.get(player.getId());
        long age = dwell == null ? -1 : simulationTick - dwell.since;
        int delay = notice ? PlayerApproach.noticeDelay(index, dwellMode) : PlayerApproach.dwellTicks(dwellMode);
        if (age < delay && (notice || !tracking && !PlayerApproach.perceptive(index))) return false;
        // A character that has spotted the player can run away facing forward while it still has line of sight.
        var position = playerPosition(player);
        if (!notice && !(tracking && dwellMode > 0) && !PlayerApproach.seesDirection(actor.renderYaw,
                position.x - actor.x, position.z - actor.z, tracking)) return false;
        return canSeePlayer(mc, actor, player);
    }

    private static boolean canSeePlayer(Minecraft mc, Agent actor, Player player) {
        var from = new Vec3(actor.x, actor.y + actor.body.height * .85, actor.z);
        if (plotFrame != null) from = plotFrame.toWorld(from);
        var to = player.getEyePosition();
        Sight sight = actor.sight;
        if (sight != null && sight.player == player.getId() && simulationTick - sight.tick < 3
                && sight.from.distanceToSqr(from) < .12 && sight.to.distanceToSqr(to) < .12) return sight.clear;
        boolean clear = mc.level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
                .getType() == HitResult.Type.MISS;
        actor.sight = new Sight(player.getId(), simulationTick, from, to, clear);
        return clear;
    }

    private static void holdPosition(Agent actor) {
        actor.trackCount = 0;
        actor.stepMotion = false;
        actor.fx = actor.x;
        actor.fy = actor.y;
        actor.fz = actor.z;
    }

    private static boolean leaveStructure(CrowdData.Emitter row, Agent actor, double radius, double height, double time, double dt) {
        double step = 1.8 * dt;
        for (int turn = 0; turn < 8; turn++) {
            double heading = actor.flow.heading + turn * (Math.PI * 2.0) / 8;
            double x = actor.x + Math.sin(heading) * step, z = actor.z + Math.cos(heading) * step;
            double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor, true);
            if (!Double.isFinite(y)) continue;
            actor.fx = x;
            actor.fy = y;
            actor.fz = z;
            actor.flow.heading = heading;
            transition(actor, time, step / dt);
            return true;
        }
        return false;
    }

    private static boolean avoidStructure(CrowdData.Emitter row, Agent actor, SableObstacles.Approach threat,
                                          double radius, double height, double time, double dt) {
        double speed = actor.floating ? CrowdWater.SWIM_SPEED : 1.45 + threat.urgency() * 2.45;
        double step = Math.min(.48, speed * dt);
        for (double offset : AVOID_TURNS) {
            double heading = threat.heading() + offset;
            double dx = Math.sin(heading) * step, dz = Math.cos(heading) * step;
            if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double x = actor.x + dx, z = actor.z + dz;
            double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor, true);
            if (!Double.isFinite(y)) continue;
            actor.fx = x;
            actor.fy = y;
            actor.fz = z;
            actor.facingPlayer = false;
            actor.lookDuration = 0;
            actor.flow.heading = heading;
            actor.runEffort = actor.floating ? 0 : threat.urgency();
            transition(actor, time, step / dt);
            actor.toYaw = CrowdFlow.rotate(actor.fromYaw, heading, 8 * actor.transitionDuration);
            return true;
        }
        return false;
    }

    private static boolean recoverSpacing(CrowdData.Emitter emitter, Agent actor,
                                          double radius, double height, double time, double dt, double overlap,
                                          boolean approaching, boolean retreating) {
        double heading = Math.atan2(PRESSURE[0], PRESSURE[1]);
        double step = Math.min(.20, 1.4 * dt);
        for (int pass = 0; pass < 2; pass++, step *= .45) {
            for (int direction = 0; direction < 8; direction++) {
                double angle = heading + direction * Math.PI / 4 + pass * Math.PI / 8;
                double dx = Math.sin(angle) * step, dz = Math.cos(angle) * step;
                if ((approaching || retreating) && !allowsInteractionStep(actor.x - actor.playerX,
                        actor.z - actor.playerZ, dx, dz, approaching)) continue;
                if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz, overlap)) continue;
                double x = actor.x + dx, z = actor.z + dz;
                double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor, true);
                if (Double.isFinite(y)) {
                    actor.fx = x;
                    actor.fy = y;
                    actor.fz = z;
                    transition(actor, time, 1.4);
                    actor.toYaw = actor.fromYaw;
                    return true;
                }
                if (remainingQueries() == 0) return false;
            }
        }
        return false;
    }

    private static boolean allowsInteractionStep(double x, double z, double dx, double dz, boolean approaching) {
        return approaching ? PlayerApproach.allowsStep(x, z, dx, dz) : CrowdPace.movesOutward(x, z, dx, dz);
    }

    private static boolean makeRoomForPlayer(CrowdData.Emitter emitter, Agent actor, int index, double radius,
                                              double height, double time, double dt) {
        double x = actor.x - actor.playerX, z = actor.z - actor.playerZ;
        double distance = Math.hypot(x, z);
        boolean retreat = distance < PlayerApproach.HOLD_DISTANCE - .002;
        if (!retreat && !CrowdSpacing.yieldForRetreat(actor.body, NEIGHBORS, actor.x, actor.z, actor.playerX, actor.playerZ, YIELD)) {
            return false;
        }
        double heading = retreat ? (distance < .001 ? index * 2.3999632297 : Math.atan2(x, z)) : Math.atan2(YIELD[0], YIELD[1]);
        double speed = Compat1201.clamp(emitter.speed, 1.8, 2.6);
        double length = retreat ? Math.min(speed * dt, PlayerApproach.RETREAT_DISTANCE - distance) : speed * dt;
        for (double turn : AVOID_TURNS) {
            double dx = Math.sin(heading + turn) * length, dz = Math.cos(heading + turn) * length;
            if (retreat && Math.hypot(x + dx, z + dz) < distance + .002) continue;
            if (!PlayerApproach.allowsStep(x, z, dx, dz)
                    || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double targetX = actor.x + dx, targetZ = actor.z + dz;
            double floor = trace(actor.x, actor.y, actor.z, targetX, targetZ, radius, height, emitter.ground, actor);
            if (!Double.isFinite(floor)) continue;
            actor.fx = targetX;
            actor.fy = floor;
            actor.fz = targetZ;
            transition(actor, time, speed);
            return true;
        }
        // Keep the outgoing lane free while the blocked actor retries on the following tick.
        if (!retreat) holdPosition(actor);
        return !retreat;
    }

    private static void moveRelativeToPlayer(CrowdData.Emitter emitter, Agent actor, int index,
                                             double radius, double height, double time, double dt,
                                             int range, boolean approaching) {
        holdPosition(actor);
        double offsetX = actor.x - actor.playerX, offsetZ = actor.z - actor.playerZ;
        double distance = Math.hypot(offsetX, offsetZ);
        if (approaching && distance >= PlayerApproach.HOLD_DISTANCE && distance < PlayerApproach.HOLD_DISTANCE + .025) return;
        double baseSpeed = Compat1201.clamp(emitter.speed, .8, 5);
        double walkSpeed = approaching ? baseSpeed : Math.min(3, CrowdPace.repulsionSpeed(emitter.speed, distance, range));
        double effort = actor.interactionStyle == CrowdPace.Style.RUN
                ? CrowdPace.runningEffort(approaching, distance, range) : 0;
        if (actor.escapeRunning) effort = actor.escapeEffort;
        double speed = CrowdPace.speed(walkSpeed, baseSpeed, effort);
        if (actor.floating) speed = Math.min(speed, CrowdWater.SWIM_SPEED);
        double limit = approaching ? speed * dt : Math.min(speed * dt, Math.max(0, range - distance));
        double step = approaching ? PlayerApproach.displacement(distance, limit) : limit;
        double away = distance < .001 ? index * 2.3999632297 : Math.atan2(offsetX, offsetZ);
        double pressure = approaching ? .25 : 1;
        double dxWanted = Math.sin(away) * step + PRESSURE[0] * pressure;
        double dzWanted = Math.cos(away) * step + PRESSURE[1] * pressure;
        double wanted = Math.hypot(dxWanted, dzWanted);
        double length = Math.min(limit, wanted);
        if (length < .001) return;
        if (!PathBranches.travelSegment(emitter, actor.x, actor.z, actor.x + dxWanted * length / wanted,
                actor.z + dzWanted * length / wanted, radius, !approaching)
                && followBoundary(emitter, actor, radius, height, time, dt, length, true, !approaching, effort)) return;
        double heading = Math.atan2(dxWanted, dzWanted);
        // Allow tangential escape from compression without crossing the player-side limit.
        boolean crowded = false;
        for (double turn : AVOID_TURNS) {
            double direction = heading + turn;
            double dx = Math.sin(direction) * length, dz = Math.cos(direction) * length;
            if (!allowsInteractionStep(offsetX, offsetZ, dx, dz, approaching)) continue;
            double newDistance = Math.hypot(offsetX + dx, offsetZ + dz);
            if (approaching && step < -.003 && newDistance > distance - .003) continue;
            if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) {
                crowded = true;
                continue;
            }
            double x = actor.x + dx, z = actor.z + dz;
            double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor, !approaching);
            if (Double.isFinite(y)) {
                if (turnForEscape(actor, direction, time, dt)) return;
                actor.fx = x;
                actor.fy = y;
                actor.fz = z;
                transition(actor, time, speed);
                if (approaching ? newDistance < distance - .001 : newDistance > distance + .001) {
                    actor.runEffort = effort;
                }
                if (approaching) {
                    actor.approachSlide = Math.max(0, actor.approachSlide - 4 * Math.max(0, distance - newDistance));
                } else {
                    actor.flow.heading = Math.atan2(dx, dz);
                    if (!actor.facingPlayer) {
                        actor.toYaw = CrowdFlow.rotate(actor.fromYaw, actor.flow.heading, 8 * actor.transitionDuration);
                    }
                }
                return;
            }
            if (!canSteer(actor.x, actor.y, actor.z, radius, height) || remainingQueries() == 0) break;
        }
        if (approaching && crowded && distance > PlayerApproach.HOLD_DISTANCE + .10
                && shiftAlongCrowd(emitter, actor, index, radius, height, time, dt, offsetX, offsetZ, distance, range)) return;
        if (emitter.isLine()) followBoundary(emitter, actor, radius, height, time, dt, length, true, !approaching, effort);
    }

    private static boolean shiftAlongCrowd(CrowdData.Emitter emitter, Agent actor, int index, double radius,
                                           double height, double time, double dt, double x, double z, double distance,
                                           int range) {
        double budget = 2.4 + Math.floorMod(index * 23, 17) * .12;
        double speed = Compat1201.clamp(emitter.speed * .7, .6, 1.8);
        double step = Math.min(speed * dt, budget - actor.approachSlide);
        if (step < .01) return false;
        double inwardX = -x / distance, inwardZ = -z / distance;
        int preferred = actor.approachSide == 0 ? ((index & 1) == 0 ? 1 : -1) : actor.approachSide;
        preferred = CrowdSpacing.approachSide(actor.body, NEIGHBORS, actor.x, actor.z, inwardX, inwardZ, preferred);
        for (int side = preferred; side != 0; side = side == preferred ? -preferred : 0) {
            for (double inward : APPROACH_SIDESTEPS) {
                double across = side * Math.sqrt(1 - inward * inward);
                double dx = (inwardX * inward - inwardZ * across) * step;
                double dz = (inwardZ * inward + inwardX * across) * step;
                if (Math.hypot(x + dx, z + dz) > range || !PlayerApproach.allowsStep(x, z, dx, dz)
                        || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
                double tx = actor.x + dx, tz = actor.z + dz;
                double floor = trace(actor.x, actor.y, actor.z, tx, tz, radius, height, emitter.ground, actor);
                if (Double.isFinite(floor)) {
                    actor.fx = tx;
                    actor.fy = floor;
                    actor.fz = tz;
                    actor.approachSide = side;
                    actor.approachSlide += step;
                    transition(actor, time, speed);
                    return true;
                }
                if (remainingQueries() == 0) return false;
            }
        }
        return false;
    }

    private static boolean turnForEscape(Agent actor, double direction, double time, double dt) {
        if (!actor.escapeRunning || Math.cos(direction - actor.renderYaw) >= .7) return false;
        actor.lookFrom = actor.renderYaw;
        actor.lookTo = CrowdFlow.rotate(actor.renderYaw, direction, 11 * dt);
        actor.lookStart = time;
        actor.lookDuration = dt;
        return true;
    }

    private record BoundaryNormal(double x, double z, boolean onCenterline) {}

    private static BoundaryNormal boundaryNormal(CrowdData.Emitter emitter, double x, double z) {
        if (InfoPoints.isSpawn(emitter)) {
            var d = JurisdictionZones.independentSpawnDistrict(CrowdData.EMITTERS, emitter);
            if (d == null || d.polygon == null || d.polygon.size() < 3) return null;
            return polygonBoundaryNormal(d.polygon, x, z, false);
        }
        if (DiffuserData.isDiffuser(emitter)) {
            if (!PathBranches.insideHome(emitter, x, z, 0)) {
                var d = JurisdictionZones.bridgeDistrict(CrowdData.EMITTERS, emitter);
                if (d != null && d.polygon != null && d.polygon.size() >= 3) {
                    return polygonBoundaryNormal(d.polygon, x, z, false);
                }
            }
            double dx = x - emitter.a[0], dz = z - emitter.a[2];
            double length = Math.hypot(dx, dz);
            return length > .001 ? new BoundaryNormal(dx / length, dz / length, false) : null;
        }
        boolean strip = emitter.isLine();
        if (!PathBranches.insideHome(emitter, x, z, 0)) {
            var d = JurisdictionZones.bridgeDistrict(CrowdData.EMITTERS, emitter);
            if (d != null && d.polygon != null && d.polygon.size() >= 3) {
                return polygonBoundaryNormal(d.polygon, x, z, false);
            }
        }
        boolean polygon = !strip && CrowdBounds.polygon(emitter);
        if (!strip && !polygon) {
            double left = x - Math.min(emitter.a[0], emitter.b[0]);
            double right = Math.max(emitter.a[0], emitter.b[0]) - x;
            double near = z - Math.min(emitter.a[2], emitter.b[2]);
            double far = Math.max(emitter.a[2], emitter.b[2]) - z;
            if (Math.min(left, right) <= Math.min(near, far)) return new BoundaryNormal(left < right ? -1 : 1, 0, false);
            return new BoundaryNormal(0, near < far ? -1 : 1, false);
        }

        List<double[]> points = strip ? PathBranches.nearestLine(emitter, x, z) : NodeGeometry.polygon(emitter);
        return polygonBoundaryNormal(points, x, z, strip);
    }

    private static BoundaryNormal polygonBoundaryNormal(List<double[]> points, double x, double z, boolean strip) {
        if (points == null || points.size() < 2) return null;
        double closest = Double.POSITIVE_INFINITY;
        double outwardX = 0, outwardZ = 0;
        int segments = strip ? points.size() - 1 : points.size();
        for (int i = 0; i < segments; i++) {
            double[] start = points.get(i), end = points.get((i + 1) % points.size());
            double dx = end[0] - start[0], dz = end[2] - start[2];
            double squared = dx * dx + dz * dz;
            if (squared < 1e-8) continue;
            double offsetX = x - start[0], offsetZ = z - start[2];
            double fraction = Compat1201.clamp((offsetX * dx + offsetZ * dz) / squared, 0, 1);
            offsetX -= dx * fraction;
            offsetZ -= dz * fraction;
            double distance = Math.hypot(offsetX, offsetZ);
            if (distance >= closest) continue;
            closest = distance;
            double sign = strip ? 1 : -1;
            double length = Math.sqrt(squared);
            outwardX = distance < .001 ? dz / length : offsetX / distance * sign;
            outwardZ = distance < .001 ? -dx / length : offsetZ / distance * sign;
        }
        return Double.isFinite(closest) ? new BoundaryNormal(outwardX, outwardZ, closest < .001) : null;
    }

    private static boolean followBoundary(CrowdData.Emitter emitter, Agent actor, double radius, double height,
                                          double time, double dt, double length, boolean keepPlayerDistance,
                                          boolean repelled, double effort) {
        if (remainingQueries() == 0 && !flat(actor.x, actor.y, actor.z, actor.x, actor.z, radius, height, false)) return false;
        BoundaryNormal normal = boundaryNormal(emitter, actor.x, actor.z);
        if (normal == null) return false;
        double normalX = normal.x(), normalZ = normal.z();
        // Start tangent to the strip, then bend toward its interior if a wall blocks that direction.
        double tangentX = -normalZ, tangentZ = normalX;
        double headingDot = tangentX * Math.sin(actor.flow.heading) + tangentZ * Math.cos(actor.flow.heading);
        if (emitter.isLine() && Math.abs(headingDot) < .25) {
            double[] flow = PathBranches.velocity(emitter, actor.flow, actor.x, actor.z, radius);
            headingDot = tangentX * flow[0] + tangentZ * flow[1];
        }
        int preferred = headingDot >= 0 ? 1 : -1;
        if (repelled && !actor.floating) effort = Math.max(effort, .7);
        double speed = repelled && !actor.floating ? CrowdPace.speed(length / dt, emitter.speed, effort) : length / dt;
        double step = Math.min(.45, speed * dt);
        for (double turn : BOUNDARY_TURNS) {
            if (turn > 0 && normal.onCenterline()) break;
            int sides = turn == Math.PI / 2 ? 1 : 2;
            for (int side = 0; side < sides; side++) {
                int direction = side == 0 ? preferred : -preferred;
                double dx = step * (direction * tangentX * Math.cos(turn) - normalX * Math.sin(turn));
                double dz = step * (direction * tangentZ * Math.cos(turn) - normalZ * Math.sin(turn));
                double x = actor.x + dx, z = actor.z + dz;
                if (!PathBranches.travelSegment(emitter, actor.x, actor.z, x, z, radius, repelled)
                        || keepPlayerDistance && !PlayerApproach.allowsStep(actor.x - actor.playerX, actor.z - actor.playerZ, dx, dz)
                        || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
                if (remainingQueries() == 0 && !flat(actor.x, actor.y, actor.z, x, z, radius, height, false)) continue;
                double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor, repelled);
                if (!Double.isFinite(y)) continue;
                double heading = Math.atan2(dx, dz);
                if (turnForEscape(actor, heading, time, dt)) return true;
                actor.fx = x;
                actor.fy = y;
                actor.fz = z;
                actor.flow.heading = heading;
                actor.runEffort = effort;
                if (repelled) actor.facingPlayer = false;
                transition(actor, time, step / dt);
                if (repelled && !actor.floating) actor.toYaw = CrowdFlow.rotate(actor.fromYaw, heading, 8 * actor.transitionDuration);
                return true;
            }
        }
        return false;
    }

    private static boolean leaveInverted(CrowdData.Emitter row, Agent actor, InvertedZones.Zone zone,
                                         int index, double radius, double height, double time, double dt) {
        actor.lookDuration = 0;
        double speed = Math.min(actor.floating ? CrowdWater.SWIM_SPEED : 2.35, Math.max(.9, row.speed));
        if (followDetour(row, actor, radius, height, time, dt, speed, true)) return true;
        double depth = InvertedZones.penetrationDepth(zone, actor.x, actor.z, radius);
        double heading = InvertedZones.outwardHeading(zone, actor.x, actor.z, index);
        double step = speed * dt;
        for (double offset : AVOID_TURNS) {
            double direction = heading + offset;
            double dx = Math.sin(direction) * step, dz = Math.cos(direction) * step;
            if (InvertedZones.penetrationDepth(zone, actor.x + dx, actor.z + dz, radius) >= depth - .002
                    || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double x = actor.x + dx, z = actor.z + dz;
            double floor = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor, true);
            if (!Double.isFinite(floor)) continue;
            actor.fx = x; actor.fy = floor; actor.fz = z;
            actor.flow.heading = direction;
            transition(actor, time, speed);
            return true;
        }
        var detour = actor.detour;
        if (simulationTick >= detour.retryAt && routeSearchesLeft > 0 && remainingQueries() >= 4) {
            routeSearchesLeft--;
            detour.retryAt = simulationTick + 6 + (index & 7);
            detour.route = CrowdDetour.escape(new CrowdDetour.Point(actor.x, actor.y, actor.z),
                    target -> InvertedZones.penetrationDepth(zone, target.x(), target.z(), radius),
                    (from, x, z) -> trace(from.x(), from.y(), from.z(), x, z, radius, height, row.ground, null, true),
                    () -> remainingQueries() > 0);
            detour.at = 0;
            if (followDetour(row, actor, radius, height, time, dt, speed, true)) return true;
        }
        return false;
    }

    private static boolean leaveAversion(CrowdData.Emitter row, Agent actor, CrowdData.Emitter point,
                                         int index, double time, double dt) {
        if (row.speed <= .01) return false;
        if (!point.id.equals(actor.escapingPoint)) {
            actor.escapingPoint = point.id;
            actor.detour.reset();
            actor.detour.retryAt = simulationTick;
            actor.pointVisit.pass(simulationTick, index);
        }
        actor.lookDuration = 0;
        double radius = actor.body.radius, height = actor.body.height;
        double speed = Math.min(actor.floating ? CrowdWater.SWIM_SPEED : 2.35, Math.max(.7, row.speed));
        if (followDetour(row, actor, radius, height, time, dt, speed)) return true;
        double depth = PointInfluence.aversionDepth(point, actor.x, actor.y, actor.z);
        double heading = PointInfluence.outwardHeading(point, actor.x, actor.z, index);
        double step = speed * dt;
        for (double offset : AVOID_TURNS) {
            double direction = heading + offset;
            double dx = Math.sin(direction) * step, dz = Math.cos(direction) * step;
            if (PointInfluence.aversionDepth(point, actor.x + dx, actor.y, actor.z + dz) >= depth - .004
                    || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double x = actor.x + dx, z = actor.z + dz;
            double floor = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor);
            if (!Double.isFinite(floor)) continue;
            if (Math.abs(CrowdFlow.rotate(0, direction - actor.flow.heading, Math.PI)) > .60) {
                holdPosition(actor);
                turnInPlace(actor, direction, time, dt);
                return true;
            }
            actor.fx = x; actor.fy = floor; actor.fz = z;
            actor.flow.heading = direction;
            transition(actor, time, speed);
            return true;
        }
        var detour = actor.detour;
        if (simulationTick >= detour.retryAt && routeSearchesLeft > 0 && remainingQueries() >= 4) {
            routeSearchesLeft--;
            detour.retryAt = simulationTick + 8 + (index & 7);
            detour.route = CrowdDetour.escape(new CrowdDetour.Point(actor.x, actor.y, actor.z),
                    target -> PointInfluence.aversionDepth(point, target.x(), target.y(), target.z()),
                    (from, x, z) -> trace(from.x(), from.y(), from.z(), x, z, radius, height, row.ground, null),
                    () -> remainingQueries() > 0);
            detour.at = 0;
            if (followDetour(row, actor, radius, height, time, dt, speed)) return true;
        }
        // A small layout can be covered completely by the aversion radius.
        // Resume local movement after an unsuccessful escape search rather than circling the same wall.
        return false;
    }

    private static boolean followInformationPoint(CrowdData.Emitter row, Agent a, int index,
                                                   double[] velocity, double pace, double time, double dt) {
        double r = a.body.radius;
        var visit = a.pointVisit;
        if (visit.refresh() && a.pointRoute != null) clearPointRoute(a);
        var barrier = PointInfluence.avoidance(row, a.x, a.y, a.z, r, velocity[0], velocity[1]);
        if (barrier != null && simulationTick >= a.pointBypassRetry && a.pointRoute != barrier.point()) {
            var route = PointInfluence.bypass(barrier.point(), visit, index, a.x, a.z, r, velocity[0], velocity[1]);
            if (route != null) {
                if (!PathBranches.inside(row, route.x(), route.z(), r)) {
                    visit.switchSide();
                    route = PointInfluence.bypass(barrier.point(), visit, index, a.x, a.z, r, velocity[0], velocity[1]);
                }
                if (route == null || !PathBranches.inside(row, route.x(), route.z(), r)) {
                    skipPointBypass(row, a, index);
                    holdPosition(a);
                    return true;
                }
                setPointRoute(a, route);
            }
        }
        boolean bypassing = a.pointRoute != null && InfoPoints.type(a.pointRoute) == InfoPoints.Type.AVERSION
                && Math.abs(a.pointRoute.a[1] - a.y) < 2.5;
        var aim = bypassing ? new PointInfluence.Aim(a.pointRoute, a.pointDestinationX, a.pointDestinationZ)
                : PointInfluence.destination(row, index, a.x, a.y, a.z, r, simulationTick, visit, a.standing, velocity[0], velocity[1]);
        if (aim == null) {
            if (a.pointRoute != null) clearPointRoute(a);
            return false;
        }
        if (a.pointRoute != aim.point()) setPointRoute(a, aim);
        boolean interest = InfoPoints.type(aim.point()) == InfoPoints.Type.INTEREST;
        double distance = Math.hypot(aim.x() - a.x, aim.z() - a.z);
        double centerDistance = Math.hypot(a.x - aim.point().a[0], a.z - aim.point().a[2]);
        if (interest && (visit.staying() || distance < Math.max(.45, r + .22)
                || a.pointWait > 6 && centerDistance < Math.min(3.5, InfoPoints.radius(aim.point()) * .78))) {
            if (!visit.staying()) visit.stop(simulationTick);
            holdPosition(a);
            a.lookDuration = 0;
            return true;
        }
        if (distance < .48) {
            if (!bypassing) visit.pass(simulationTick, index);
            clearPointRoute(a);
            return false;
        }
        double speed = Compat1201.clamp(pace, .1, a.floating ? CrowdWater.SWIM_SPEED : CrowdSpeed.MAX);
        if (walkToPoint(row, a, index, distance, speed, time, dt)) return true;
        if (bypassing) skipPointBypass(row, a, index);
        else {
            visit.pass(simulationTick, index);
            clearPointRoute(a);
            if (!row.isLine()) a.flow.stuck = 21;
        }
        holdPosition(a);
        return true;
    }

    private static void setPointRoute(Agent a, PointInfluence.Aim aim) {
        a.pointRoute = aim.point();
        a.pointDestinationX = aim.x();
        a.pointDestinationZ = aim.z();
        a.pointMisses = a.pointWait = 0;
        a.pointBestDistance = Double.POSITIVE_INFINITY;
        a.pointProgressTick = simulationTick;
        a.detour.reset();
        a.detour.retryAt = simulationTick;
    }

    private static void clearPointRoute(Agent a) {
        a.pointRoute = null;
        a.detour.reset();
        a.crowdPassSide = 0;
        a.crowdPassUntil = 0;
        a.invertedSide = 0;
        a.invertedSideUntil = 0;
    }

    private static void skipPointBypass(CrowdData.Emitter row, Agent a, int index) {
        clearPointRoute(a);
        a.pointBypassRetry = simulationTick + 36 + (index & 15);
        if (row.isLine()) {
            a.flow.direction = -a.flow.direction;
        } else {
            a.flow.stuck = 21;
        }
    }

    /** A persistent waypoint lets the actor search for a route before turning into an obstacle. */
    private static boolean walkToPoint(CrowdData.Emitter row, Agent a, int index, double distance,
                                       double speed, double time, double dt) {
        if (distance < a.pointBestDistance - .18) {
            a.pointBestDistance = distance;
            a.pointProgressTick = simulationTick;
        } else if (simulationTick - a.pointProgressTick > 110) {
            return false;
        }
        var route = a.detour;
        double radius = a.body.radius, height = a.body.height;
        if (followDetour(row, a, radius, height, time, dt, speed)) return true;
        double dx = (a.pointDestinationX - a.x) / distance, dz = (a.pointDestinationZ - a.z) / distance;
        double step = Math.min(speed * dt, distance);
        double x = a.x + dx * step, z = a.z + dz * step;
        double heading = Math.atan2(dx, dz);
        double angle = Math.abs(CrowdFlow.rotate(0, heading - a.flow.heading, Math.PI));
        double look = Math.min(distance, Math.max(step, .74));
        if (Double.isFinite(traceOpeningDoors(a.x, a.y, a.z, a.x + dx * look, a.z + dz * look, radius, height, row.ground, null, false))) {
            if (angle > .49) {
                turnInPlace(a, heading, time, dt);
                return true;
            }
            if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, x - a.x, z - a.z)) {
                double[] evadeTurns = a.crowdPassSide < 0 ? POINT_AVOID_TURNS_LEFT : POINT_AVOID_TURNS;
                for (double scale : new double[]{1.0, .6}) {
                    for (double offset : evadeTurns) {
                        double evadeHeading = heading + offset;
                        double edx = Math.sin(evadeHeading) * step * scale, edz = Math.cos(evadeHeading) * step * scale;
                        if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, edx, edz)) continue;
                        double ex = a.x + edx, ez = a.z + edz;
                        if (!PathBranches.insideTravelArea(row, ex, ez, radius)) continue;
                        double evadeFloor = trace(a.x, a.y, a.z, ex, ez, radius, height, row.ground, a);
                        if (!Double.isFinite(evadeFloor)) continue;
                        a.crowdPassSide = offset < 0 ? -1 : 1;
                        a.crowdPassUntil = simulationTick + 16;
                        a.pointWait = a.pointMisses = 0;
                        a.fx = ex; a.fy = evadeFloor; a.fz = ez;
                        a.flow.heading = evadeHeading;
                        a.lookDuration = 0;
                        transition(a, time, step * scale / dt);
                        if (!row.isLine()) PathBranches.moved(row, a.flow, ex, ez, step * scale);
                        return true;
                    }
                }
                holdPosition(a);
                if (++a.pointWait >= 5) sidestepNeighbor(row, a, radius, height, time, dt, step, heading);
                return a.pointWait < 30;
            }
            double floor = trace(a.x, a.y, a.z, x, z, radius, height, row.ground, a);
            if (Double.isFinite(floor)) {
                a.pointWait = a.pointMisses = 0;
                a.fx = x; a.fy = floor; a.fz = z;
                a.flow.heading = heading;
                a.lookDuration = 0;
                transition(a, time, step / dt);
                if (!row.isLine()) PathBranches.moved(row, a.flow, x, z, step);
                return true;
            }
        }
        if (simulationTick >= route.retryAt && routeSearchesLeft > 0 && remainingQueries() >= 4) {
            routeSearchesLeft--;
            route.retryAt = simulationTick + 8 + (index & 7);
            route.route = CrowdDetour.find(new CrowdDetour.Point(a.x, a.y, a.z), a.pointDestinationX, a.pointDestinationZ,
                    (from, tx, tz) -> trace(from.x(), from.y(), from.z(), tx, tz, radius, height, row.ground, null),
                    () -> remainingQueries() > 0);
            route.at = 0;
            if (!route.route.isEmpty() && followDetour(row, a, radius, height, time, dt, speed)) return true;
            if (++a.pointMisses >= 3) return false;
        }
        holdPosition(a);
        return true;
    }

    private static void moveWithFlow(CrowdData.Emitter e, Agent a, int index, Player nearest, int influence,
                                     double r, double h, long tick, double time, double dt) {
        double y = a.y;
        double sizeScale = CrowdSizes.paceMultiplier(e, index);
        double pace = CrowdSpeed.pace(e, index) * sizeScale;
        var spawn = SpawnPoints.assignment(e, index);
        boolean waypointRoute = spawn != null && spawn.mode() == InfoPoints.SpawnMode.ROUTE && !spawn.waypoints().isEmpty();
        boolean walking = !a.standing || a.pointVisit.activeForStanding(tick);
        double[] routeTarget = null;
        double[] velocity;
        if (waypointRoute && nearest == null && a.escapingPoint == null) {
            routeTarget = advanceAgentWaypoint(a, spawn, Math.max(.55, r + .25));
            if (routeTarget == null) {
                velocity = new double[]{0, 0};
            } else {
                double dx = routeTarget[0] - a.x, dz = routeTarget[2] - a.z, len = Math.hypot(dx, dz);
                velocity = len > 1e-6 ? new double[]{dx / len, dz / len} : new double[]{0, 0};
            }
        } else {
            if (!walking) velocity = new double[]{0, 0};
            else if (nearest == null && !e.isLine() && a.escapingPoint == null) {
                velocity = forwardAreaVelocity(e, a, index, y, r, h, tick);
            } else {
                velocity = PathBranches.velocity(e, a.flow, a.x, a.z, r);
            }
        }
        CrowdSpeed.applyPace(e, velocity, pace);
        if (!waypointRoute && nearest == null && a.escapingPoint == null
                && followInformationPoint(e, a, index, velocity, pace, time, dt)) return;
        boolean wander = !waypointRoute && !e.isLine() && walking && nearest == null;
        if (wander && tick - a.goalProgressTick > 25 && Double.isFinite(a.goalX)) a.flow.stuck = 21;
        if (nearest != null) {
            var position = playerPosition(nearest);
            double dx = a.x - position.x, dz = a.z - position.z;
            double distance = Math.hypot(dx, dz), proximity = distance;
            if (distance < .001) {
                double angle = index * 2.3999632297;
                dx = Math.sin(angle);
                dz = Math.cos(angle);
                distance = 1;
            }
            double strength = CrowdPace.repulsionSpeed(pace, proximity, influence);
            velocity[0] += dx / distance * strength;
            velocity[1] += dz / distance * strength;
        }
        if (nearest == null && walking && !waypointRoute && !a.standing && a.body.formation == null
                && tick > a.body.passage.until && a.escapingPoint == null && a.bypass == null && !a.floating && pace > .35) {
            if (a.relief.sample(tick,index,a.x,a.z)) {
                for (var peer : NEIGHBORS) a.relief.observe(peer.x-a.x,peer.z-a.z);
                a.relief.choose(index,(px,pz) -> Double.isFinite(trace(a.x,y,a.z,px,pz,r,h,e.ground,null)));
            }
            if (a.relief.escaping(tick)) {
                double step = Math.min(.16,pace*dt);
                double dx = step*Math.sin(a.relief.heading()), dz = step*Math.cos(a.relief.heading());
                if (CrowdSpacing.permits(a.body,NEIGHBORS,a.x,a.z,dx,dz)) {
                    double floor = trace(a.x,y,a.z,a.x+dx,a.z+dz,r,h,e.ground,a);
                    if (Double.isFinite(floor)) {
                        a.fx = a.x+dx; a.fy = floor; a.fz = a.z+dz;
                        transition(a,time,step/dt);
                        return;
                    }
                }
            }
        }
        if (nearest == null && walking && !NEIGHBORS.isEmpty() && !a.floating && a.bypass == null) {
            double raw = Math.hypot(velocity[0],velocity[1]);
            var pass = a.body.passage;
            if (raw > .05 && pass.plan(a.body, NEIGHBORS, a.x,a.z,velocity[0]/raw,velocity[1]/raw,
                    Math.min(raw*dt,.20),tick,(px,pz) -> Double.isFinite(trace(a.x,y,a.z,px,pz,r,h,e.ground,null)))) {
                double tx = a.x+pass.stepX, tz = a.z+pass.stepZ;
                holdPosition(a);
                if ((pass.stepX != 0 || pass.stepZ != 0)
                        && CrowdSpacing.permits(a.body,NEIGHBORS,a.x,a.z,pass.stepX,pass.stepZ)) {
                    double floor = trace(a.x,y,a.z,tx,tz,r,h,e.ground,a);
                    if (Double.isFinite(floor)) {
                        a.fx = tx; a.fy = floor; a.fz = tz;
                        transition(a,time,Math.hypot(pass.stepX,pass.stepZ)/dt);
                    }
                }
                return;
            }
        }
        velocity[0] += PRESSURE[0] / dt;
        velocity[1] += PRESSURE[1] / dt;
        double limit = CrowdSpeed.ranged(e) ? CrowdSpeed.MAX : 5;
        double speed = Math.min(a.floating ? CrowdWater.SWIM_SPEED : limit, Math.hypot(velocity[0], velocity[1]));
        if (!waypointRoute && nearest == null && e.isLine()) speed = PathBranches.bendSpeed(e, a.flow, speed);
        if (nearest == null) speed *= sizeScale;
        if (wander && speed > .01) {
            double distance = Math.hypot(a.flow.targetX - a.x, a.flow.targetZ - a.z);
            if (a.goalX != a.flow.targetX || a.goalZ != a.flow.targetZ || distance < a.goalDistance - .09) {
                a.goalX = a.flow.targetX;
                a.goalZ = a.flow.targetZ;
                a.goalDistance = distance;
                a.goalProgressTick = tick;
            }
            // Keep the turning radius smaller than the remaining distance to the waypoint.
            speed = Math.min(speed, Math.max(.38, distance * 2.2));
        }
        if (speed <= .01) {
            if (a.standing || waypointRoute) {
                a.trackCount = 0;
                a.stepMotion = false;
                if (spawn != null && spawn.mode() == InfoPoints.SpawnMode.IDLE) {
                    a.flow.heading = spawn.yaw();
                    if (Math.abs(CrowdFlow.rotate(0, a.renderYaw - spawn.yaw(), Math.PI)) > .02) {
                        turnInPlace(a, spawn.yaw(), time, dt);
                    }
                } else {
                    idleLook(a, index, tick, time);
                }
            }
            return;
        }
        a.lookDuration = 0;
        double desired = Math.atan2(velocity[0], velocity[1]), maxTurn = 3.5 * dt;
        double routeDesired = desired;
        InvertedZones.Steering avoidZone = null;
        if (nearest == null && !a.standing) {
            avoidZone = InvertedZones.steer(e, a.x, y, a.z, r, velocity[0], velocity[1],
                    tick <= a.invertedSideUntil ? a.invertedSide : 0, index);
            if (avoidZone != null) {
                desired = avoidZone.heading();
                a.invertedSide = avoidZone.side();
                a.invertedSideUntil = tick + 24;
                maxTurn = Math.max(maxTurn, 10 * dt);
            }
        }
        double passTurn = 0;
        if (nearest == null && !a.standing && avoidZone == null) {
            int preferredSide = tick <= a.crowdPassUntil ? a.crowdPassSide : 0;
            passTurn = TRAFFIC.steer(a.body, NEIGHBORS, a.x, a.z,
                    Math.sin(desired), Math.cos(desired), speed, preferredSide);
            speed *= TRAFFIC.paceScale();
            if (passTurn != 0 && !a.freeRoute) {
                double probe = Math.min(.85, speed * dt + r);
                if (!PathBranches.insideTravelArea(e, a.x + Math.sin(desired + passTurn) * probe,
                        a.z + Math.cos(desired + passTurn) * probe, r)) {
                    if (PathBranches.insideTravelArea(e, a.x + Math.sin(desired - passTurn) * probe,
                            a.z + Math.cos(desired - passTurn) * probe, r)) {
                        passTurn = -passTurn;
                    } else {
                        passTurn = 0;
                    }
                }
            }
            if (passTurn != 0) {
                a.crowdPassSide = passTurn < 0 ? -1 : 1;
                a.crowdPassUntil = tick + 16;
                desired += passTurn;
            }
        }
        if (nearest == null && Double.isFinite(a.pathTurning)) {
            if (Math.cos(a.flow.heading - a.pathTurning) < .97) {
                holdPosition(a);
                turnInPlace(a, a.pathTurning, time, dt);
                return;
            }
            a.pathTurning = Double.NaN;
        }
        double turnCheckHeading = PathBranches.turning(a.flow) ? routeDesired : desired;
        if (nearest == null && avoidZone == null && a.crowdWait == 0 && (PathBranches.turning(a.flow) || waypointRoute)
                && Math.abs(CrowdFlow.rotate(0, turnCheckHeading - a.flow.heading, Math.PI)) > .55) {
            a.detour.reset();
            turnInPlace(a, turnCheckHeading, time, dt);
            return;
        }
        boolean terrainChoice = !a.standing && nearest == null && hasGroundFilter(e);
        boolean canRoute = nearest == null && !a.standing && !a.floating && canSteer(a.x, y, a.z, r, h);
        if (!canRoute) a.detour.reset();
        else if (followDetour(e, a, r, h, time, dt, speed)) return;
        if (wander && !terrainChoice && avoidZone == null && Math.abs(CrowdFlow.rotate(0, desired - a.flow.heading, Math.PI)) > 1.05) {
            double reach = Compat1201.clamp(a.goalDistance, .25, .85);
            if (canRoute && !Double.isFinite(trace(a.x, y, a.z, a.x + Math.sin(desired) * reach,
                    a.z + Math.cos(desired) * reach, r, h, e.ground, null))) {
                findDetour(e, a, index, r, h, tick, desired, true);
                if (!followDetour(e, a, r, h, time, dt, speed)) holdPosition(a);
                return;
            }
            turnInPlace(a, desired, time, dt);
            return;
        }
        double step = speed * dt;
        if (a.bypass != null) {
            var hull = SableObstacles.CLIENT.find(a.bypass.id(), ownStructure(), plotFrame, bodyBox(a.x, y, a.z, r, h).inflate(6));
            if (hull != null && followStructure(e, a, hull, a.bypass, r, h, time, dt, step)) return;
            a.bypass = null;
        }
        if (!waypointRoute && !wander && !PathBranches.segment(e, a.x, a.z, a.x + Math.sin(desired) * step, a.z + Math.cos(desired) * step, r)
                && followBoundary(e, a, r, h, time, dt, step, nearest != null, nearest != null, 0)) {
            a.crowdWait = 0;
            return;
        }
        double previous = Double.NaN;
        boolean blockedByCrowd = false;
        SablePlots.Structure blockingStructure = null;
        double[] turns = !(terrainChoice || canSteer(a.x, y, a.z, r, h)) ? DIRECT_TURN
                : (tick <= a.crowdPassUntil && a.crowdPassSide < 0 ? AVOID_TURNS_LEFT : AVOID_TURNS);
        for (double turn : turns) {
            double turnAllowance = avoidZone != null ? Math.max(maxTurn, 1.35)
                    : (turn != 0 ? Math.max(maxTurn, Math.abs(turn) + .05)
                    : (passTurn != 0 ? Math.max(maxTurn, 1.15) : maxTurn));
            double heading = terrainChoice
                    ? (waypointRoute ? CrowdFlow.rotate(a.flow.heading, desired + turn, Math.max(maxTurn, .75)) : desired + turn)
                    : CrowdFlow.rotate(a.flow.heading, desired + turn, turnAllowance);
            if (Double.isFinite(previous) && Math.abs(heading - previous) < .01) continue;
            previous = heading;
            double dx = Math.sin(heading) * speed * dt, dz = Math.cos(heading) * speed * dt;
            if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, dx, dz)
                    && !(waypointRoute && nearest == null && clearWaypointStanders(e, a, dx, dz, time))) {
                blockedByCrowd = true;
                dx *= .40;
                dz *= .40;
                if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, dx, dz)) continue;
            }
            if (blockedByCrowd && turn != 0) {
                a.crowdPassSide = turn < 0 ? -1 : 1;
                a.crowdPassUntil = tick + 16;
            }
            double nx = a.x + dx, nz = a.z + dz;
            double ny = traceOpeningDoors(a.x, y, a.z, nx, nz, r, h, e.ground, a, false);
            if (Double.isFinite(ny)) {
                if (canRoute && Math.abs(CrowdFlow.rotate(0, heading - desired, Math.PI)) > .5) a.detour.blocked++;
                else a.detour.blocked = 0;
                if (canRoute && a.detour.blocked >= 3) {
                    if (findDetour(e, a, index, r, h, tick, desired, wander, routeTarget)) {
                        if (!followDetour(e, a, r, h, time, dt, speed)) holdPosition(a);
                        return;
                    }
                    if (!waypointRoute && e.isLine()) {
                        pauseOrTurnFromWall(e, a, r, h, time, dt);
                        return;
                    }
                }
                if (terrainChoice && avoidZone == null && Math.abs(CrowdFlow.rotate(0, heading - a.flow.heading, Math.PI)) > .60) {
                    turnInPlace(a, heading, time, dt);
                    return;
                }
                double distance = Math.hypot(nx - a.x, nz - a.z);
                a.fx = nx;
                a.fy = ny;
                a.fz = nz;
                a.flow.heading = heading;
                a.crowdWait = 0;
                transition(a, time, distance / dt);
                if (!e.isLine()) PathBranches.moved(e, a.flow, nx, nz, distance);
                return;
            }
            var blocker = SableObstacles.CLIENT.blocker();
            if (blockingStructure == null) blockingStructure = blocker;
            if (remainingQueries() == 0 && !flat(a.x, y, a.z, nx, nz, r, h, false)) break;
        }
        if (blockingStructure != null && beginBypass(e, a, blockingStructure, desired, r, h, time, dt, step)) return;
        if (e.isLine() && nearest != null && followBoundary(e, a, r, h, time, dt, step, true, true, 0)) return;
        if (blockedByCrowd) {
            if (!a.standing) {
                a.flow.heading = CrowdFlow.rotate(a.flow.heading, desired, maxTurn);
                if (!e.isLine()) PathBranches.moved(e, a.flow, a.x, a.z, 0);
                if (++a.crowdWait >= 2 && nearest == null) sidestepNeighbor(e, a, r, h, time, dt, step, a.flow.heading);
            }
            return;
        }
        a.crowdWait = 0;
        if (canRoute) {
            a.detour.blocked++;
            if (findDetour(e, a, index, r, h, tick, desired, wander, routeTarget) && followDetour(e, a, r, h, time, dt, speed)) return;
            if (!waypointRoute && e.isLine() && a.detour.blocked >= 3) pauseOrTurnFromWall(e, a, r, h, time, dt);
            else holdPosition(a);
            return;
        }
        if (tick >= a.sideUntil) {
            a.turnSide = (index & 1) == 0 ? 1 : -1;
            a.sideUntil = tick + 20;
        }
        double forward = CrowdFlow.rotate(a.flow.heading, desired, maxTurn);
        double fx = a.x + Math.sin(forward) * speed * dt, fz = a.z + Math.cos(forward) * speed * dt;
        boolean boundary = !PathBranches.segment(e, a.x, a.z, fx, fz, r);
        if (boundary || remainingQueries() > 0) {
            a.flow.heading = CrowdFlow.rotate(a.flow.heading, boundary ? desired : desired + a.turnSide * Math.PI / 2, maxTurn);
            if (!a.standing) PathBranches.moved(e, a.flow, a.x, a.z, 0);
        }
    }

    private static double[] forwardAreaVelocity(CrowdData.Emitter e, Agent a, int index,
                                                double y, double r, double h, long tick) {
        if (DiffuserData.isDiffuser(e) || InfoPoints.isSpawn(e)) return PathBranches.velocity(e, a.flow, a.x, a.z, r);
        var flow = a.flow;
        double dx = flow.targetX - a.x, dz = flow.targetZ - a.z;
        double dist = Math.hypot(dx, dz);
        boolean validTarget = (flow.targetX != 0 || flow.targetZ != 0)
                && Double.isFinite(flow.targetX) && Double.isFinite(flow.targetZ)
                && PathBranches.inside(e, flow.targetX, flow.targetZ, r)
                && PointInfluence.aversionAt(e, flow.targetX, y, flow.targetZ) == null
                && !InvertedZones.inside(e, flow.targetX, y, flow.targetZ, r)
                && !InvertedZones.blocksSegment(e, a.x, y, a.z, flow.targetX, flow.targetZ, r);
        boolean blocked = flow.stuck >= 4 || a.detour.blocked >= 2 || a.crowdWait >= 3;
        if (!validTarget || blocked || dist < 2.2) {
            if (!pickForwardAreaTarget(e, a, index, y, r, h, tick, blocked)) {
                flow.stuck = 21;
                return PathBranches.velocity(e, flow, a.x, a.z, r);
            }
            flow.stuck = 0;
            a.detour.blocked = 0;
            if (blocked) a.crowdWait = 0;
            dx = flow.targetX - a.x;
            dz = flow.targetZ - a.z;
            dist = Math.hypot(dx, dz);
            if (blocked && dist > .2) flow.heading = Math.atan2(dx, dz);
        }
        double speed = Compat1201.clamp(e.speed, 0, 5);
        return dist < .03 ? new double[]{0, 0} : new double[]{dx / dist * speed, dz / dist * speed};
    }

    private static boolean pickForwardAreaTarget(CrowdData.Emitter e, Agent a, int index,
                                                 double y, double r, double h, long tick, boolean blocked) {
        var flow = a.flow;
        long seed = index * 31L + tick * 7L;
        seed = (seed ^ seed >>> 30) * -4658895280553007687L;
        double drift = (((seed >>> 11) % 200) / 100.0 - 1.0) * 0.12;
        double sign = ((index + (int)(tick / 37)) & 1) == 0 ? 1.0 : -1.0;

        // #4 Silent Jurisdiction Bridge home-area retention (peaceful walkers only; fleeing/aggro never pulled back)
        boolean bridged = BridgeHomePolicy.isBridgedHome(CrowdData.EMITTERS, e);
        boolean insideHome = !bridged || PathBranches.insideHome(e, a.x, a.z, r);
        boolean pullingHome = false;
        double[] homePt = null;
        double curHomeDist = 0.0;
        if (bridged && a.owner != null && !a.panic.active && !isAggroed(a, tick) && !insideHome) {
            int baseCount = WorldSystem.count(e);
            double homeDistSq = PathBranches.homeDistanceSq(e, a.x, a.z, r);
            if (BridgeHomePolicy.shouldPullHome(index, baseCount, a.owner.outsidePeaceful, a.bridgeOutsideTicks, homeDistSq, false, false)) {
                homePt = PathBranches.projectHome(e, a.x, a.z, r);
                if (homePt != null) {
                    double hdx = homePt[0] - a.x, hdz = homePt[1] - a.z;
                    double hlen = Math.hypot(hdx, hdz);
                    if (hlen > 0.5) {
                        pullingHome = true;
                        curHomeDist = hlen;
                        double reach = Math.min(hlen + 2.0, 8.5);
                        double sin = hdx / hlen, cos = hdz / hlen;
                        double tx = a.x + sin * reach, tz = a.z + cos * reach;
                        if (clearForwardAreaRay(e, a, y, r, h, sin, cos, reach, tx, tz)) {
                            flow.targetX = tx;
                            flow.targetZ = tz;
                            a.goalProgressTick = tick;
                            return true;
                        }
                    }
                }
            }
        }
        boolean keepInsideHome = bridged && a.owner != null && !a.panic.active && !isAggroed(a, tick)
                && insideHome
                && !BridgeHomePolicy.allowLeavingHome(WorldSystem.count(e), a.owner.outsidePeaceful, false, false);

        // 1. Unobstructed open space: keep moving straight ahead if >= 5.5m clears bounds/obstacles (skipped when pulling home around an obstacle).
        if (!blocked && !pullingHome) {
            for (double offset : new double[]{drift, 0}) {
                double angle = flow.heading + offset;
                double sin = Math.sin(angle), cos = Math.cos(angle);
                for (double reach : new double[]{8.5, 5.5}) {
                    double tx = a.x + sin * reach, tz = a.z + cos * reach;
                    if (keepInsideHome && !PathBranches.insideHome(e, tx, tz, r)) continue;
                    if (!clearForwardAreaRay(e, a, y, r, h, sin, cos, reach, tx, tz)) continue;
                    flow.targetX = tx;
                    flow.targetZ = tz;
                    a.goalProgressTick = tick;
                    return true;
                }
            }
        }

        // 2. Approaching edge/corner/obstacle: pick highest-scoring open direction (toward home when returning via bridge).
        double baseAngle = pullingHome && homePt != null ? Math.atan2(homePt[0] - a.x, homePt[1] - a.z) : flow.heading;
        double[] offsets = pullingHome
                ? new double[]{.35 * sign, -.35 * sign, .75 * sign, -.75 * sign, 1.15 * sign, -1.15 * sign, 1.55 * sign, -1.55 * sign, 2.05 * sign, -2.05 * sign, 2.55 * sign, -2.55 * sign, Math.PI}
                : (blocked
                ? new double[]{.55 * sign, -.55 * sign, .95 * sign, -.95 * sign, 1.40 * sign, -1.40 * sign, 1.85 * sign, -1.85 * sign, 2.35 * sign, -2.35 * sign, Math.PI}
                : new double[]{.42 * sign, -.42 * sign, .82 * sign, -.82 * sign, 1.25 * sign, -1.25 * sign, 1.70 * sign, -1.70 * sign, 2.20 * sign, -2.20 * sign, 2.65 * sign, -2.65 * sign, Math.PI, drift, 0});
        double[] distances = {8.5, 5.5, 3.5, 1.8};
        double bestScore = Double.NEGATIVE_INFINITY;
        double bestX = 0, bestZ = 0;
        for (double offset : offsets) {
            double angle = baseAngle + offset;
            double sin = Math.sin(angle), cos = Math.cos(angle);
            for (double reach : distances) {
                double tx = a.x + sin * reach, tz = a.z + cos * reach;
                if (keepInsideHome && !PathBranches.insideHome(e, tx, tz, r)) continue;
                if (!clearForwardAreaRay(e, a, y, r, h, sin, cos, reach, tx, tz)) continue;
                double score;
                if (pullingHome && homePt != null) {
                    double nextHomeDist = Math.hypot(homePt[0] - tx, homePt[1] - tz);
                    double align = Math.cos(angle - flow.heading);
                    score = reach * 0.95 + (curHomeDist - nextHomeDist) * 0.85 + align * 1.25 - Math.abs(offset) * 0.15;
                } else {
                    // Only apply interior polygon clearance while inside home; outside home unsigned edge distance points AWAY from home!
                    double clearance = insideHome ? areaEdgeClearance(e, tx, tz) : 0.0;
                    score = reach + Math.min(clearance, 3.0) * 0.9 - Math.abs(offset) * 0.35;
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestX = tx;
                    bestZ = tz;
                }
                break;
            }
        }
        if (bestScore > Double.NEGATIVE_INFINITY) {
            flow.targetX = bestX;
            flow.targetZ = bestZ;
            a.goalProgressTick = tick;
            return true;
        }
        return false;
    }

    private static boolean clearForwardAreaRay(CrowdData.Emitter e, Agent a, double y, double r, double h,
                                               double sin, double cos, double reach, double tx, double tz) {
        double interior = r + 0.35;
        double edgeMargin = PathBranches.inside(e, a.x, a.z, interior) ? interior : r;
        if (!PathBranches.segment(e, a.x, a.z, tx, tz, edgeMargin)) return false;
        if (InvertedZones.inside(e, tx, y, tz, r) || InvertedZones.blocksSegment(e, a.x, y, a.z, tx, tz, r)) return false;
        if (PointInfluence.aversionAt(e, tx, y, tz) != null) return false;
        double probe = Math.min(reach, 2.2);
        double px = a.x + sin * probe, pz = a.z + cos * probe;
        return Double.isFinite(trace(a.x, y, a.z, px, pz, r, h, e.ground, null));
    }

    private static double areaEdgeClearance(CrowdData.Emitter e, double x, double z) {
        var polygon = NodeGeometry.polygon(e);
        if (polygon != null && polygon.size() >= 3) {
            double best = Double.POSITIVE_INFINITY;
            int n = polygon.size();
            for (int i = 0; i < n; i++) {
                double[] p0 = polygon.get(i), p1 = polygon.get((i + 1) % n);
                double dx = p1[0] - p0[0], dz = p1[2] - p0[2];
                double len2 = dx * dx + dz * dz;
                double t = len2 < 1e-8 ? 0 : Compat1201.clamp(((x - p0[0]) * dx + (z - p0[2]) * dz) / len2, 0, 1);
                best = Math.min(best, Math.hypot(x - (p0[0] + t * dx), z - (p0[2] + t * dz)));
            }
            return best;
        }
        if (e.a != null && e.b != null) {
            double left = x - Math.min(e.a[0], e.b[0]), right = Math.max(e.a[0], e.b[0]) - x;
            double near = z - Math.min(e.a[2], e.b[2]), far = Math.max(e.a[2], e.b[2]) - z;
            return Math.min(Math.min(left, right), Math.min(near, far));
        }
        return 0;
    }

    private static void pauseOrTurnFromWall(CrowdData.Emitter row, Agent actor, double radius, double height,
                                            double time, double dt) {
        holdPosition(actor);
        if (simulationTick < actor.pathTurnReady || remainingQueries() <= 1) return;
        actor.pathTurnReady = simulationTick + 30;
        var flow = actor.flow;
        // If a bridged Path walker drifted off its home road and hit a wall, re-attach to the nearest branch/point
        // and plan a detour back onto home road instead of endlessly reversing against the wall.
        if (!PathBranches.insideHome(row, actor.x, actor.z, radius)) {
            PathBranches.attach(row, flow, actor.x, actor.y, actor.z);
            double[] homePt = PathBranches.projectHome(row, actor.x, actor.z, radius);
            if (homePt != null && Math.hypot(homePt[0] - actor.x, homePt[1] - actor.z) > 0.5
                    && findDetour(row, actor, (int) actor.body.id, radius, height, simulationTick, flow.heading, false,
                    new double[]{homePt[0], actor.y, homePt[1]})) {
                return;
            }
        }
        var back = PathBranches.at(row, flow, flow.progress - flow.direction * .7);
        double dx = back[0] - actor.x, dz = back[2] - actor.z;
        if (Math.hypot(dx, dz) < .2 || !Double.isFinite(trace(actor.x, actor.y, actor.z,
                back[0], back[2], radius, height, row.ground, null))) return;
        PathBranches.reverse(flow);
        actor.detour.reset();
        actor.pathTurning = Math.atan2(dx, dz);
        turnInPlace(actor, actor.pathTurning, time, dt);
    }

    private static double[] advanceAgentWaypoint(Agent a, SpawnPoints.Assignment spawn, double reach) {
        int[] cursor = {a.waypointIndex, a.waypointDir};
        double[] next = advanceWaypointCursor(cursor, spawn.waypoints(), spawn.routeLoop(), a.x, a.y, a.z, reach, a.detour);
        a.waypointIndex = cursor[0];
        a.waypointDir = cursor[1];
        return next;
    }

    private static double[] advanceFormationWaypoint(Formation team, SpawnPoints.Assignment spawn, double reach) {
        int[] cursor = {team.waypointIndex, team.waypointDir};
        double[] next = advanceWaypointCursor(cursor, spawn.waypoints(), spawn.routeLoop(), team.x, team.y, team.z, reach, team.detour);
        team.waypointIndex = cursor[0];
        team.waypointDir = cursor[1];
        return next;
    }

    private static double[] advanceWaypointCursor(int[] cursor, List<double[]> route, boolean loop, double x, double y, double z,
                                                  double reach, Detour detour) {
        if (route == null || route.isEmpty()) return null;
        int index = Compat1201.clamp(cursor[0], 0, route.size() - 1);
        int dir = cursor[1] == 0 ? 1 : cursor[1];
        double[] current = route.get(index);
        if (Math.hypot(current[0] - x, current[2] - z) < reach && Math.abs(current[1] - y) <= 2.5) {
            if (route.size() == 1) {
                cursor[0] = 0;
                return null;
            }
            if (loop && route.size() >= 3) {
                index = (index + 1) % route.size();
                dir = 1;
            } else if (dir > 0) {
                if (index + 1 < route.size()) index++;
                else { dir = -1; index = route.size() - 2; }
            } else {
                if (index - 1 >= 0) index--;
                else { dir = 1; index = 1; }
            }
            detour.reset();
        }
        cursor[0] = index;
        cursor[1] = dir;
        return route.get(index);
    }

    private static boolean findDetour(CrowdData.Emitter row, Agent agent, int index, double radius, double height,
                                      long tick, double heading, boolean wandering) {
        return findDetour(row, agent, index, radius, height, tick, heading, wandering, null);
    }

    private static boolean findDetour(CrowdData.Emitter row, Agent agent, int index, double radius, double height,
                                      long tick, double heading, boolean wandering, double[] routeTarget) {
        var detour = agent.detour;
        if (tick < detour.retryAt || routeSearchesLeft <= 0 || remainingQueries() < 4) return false;
        routeSearchesLeft--;
        detour.retryAt = tick + 8 + (index & 7);
        double x = routeTarget != null ? routeTarget[0]
                : wandering && Double.isFinite(agent.goalX) ? agent.goalX : agent.x + Math.sin(heading) * 4.2;
        double z = routeTarget != null ? routeTarget[2]
                : wandering && Double.isFinite(agent.goalX) ? agent.goalZ : agent.z + Math.cos(heading) * 4.2;
        detour.route = CrowdDetour.find(new CrowdDetour.Point(agent.x, agent.y, agent.z), x, z,
                (from, toX, toZ) -> trace(from.x(), from.y(), from.z(), toX, toZ, radius, height, row.ground, null),
                () -> remainingQueries() > 0);
        detour.at = 0;
        if (detour.route.isEmpty() && wandering) agent.flow.stuck = 21;
        return !detour.route.isEmpty();
    }

    private static boolean followDetour(CrowdData.Emitter row, Agent agent, double radius, double height,
                                        double time, double dt, double speed) {
        return followDetour(row, agent, radius, height, time, dt, speed, false);
    }

    private static boolean followDetour(CrowdData.Emitter row, Agent agent, double radius, double height,
                                        double time, double dt, double speed, boolean avoiding) {
        var route = agent.detour;
        while (route.at < route.route.size()) {
            var point = route.route.get(route.at);
            double dx = point.x() - agent.x, dz = point.z() - agent.z;
            double distance = Math.hypot(dx, dz);
            if (distance < .1) {
                route.at++;
                continue;
            }
            double step = Math.min(distance, Math.max(.035, speed * dt));
            double nx = agent.x + dx * step / distance, nz = agent.z + dz * step / distance;
            double floor = traceOpeningDoors(agent.x, agent.y, agent.z, nx, nz, radius, height, row.ground, agent, avoiding);
            if (!Double.isFinite(floor)) {
                if (remainingQueries() == 0) { holdPosition(agent); return true; }
                route.reset();
                return false;
            }
            if (!CrowdSpacing.permits(agent.body, NEIGHBORS, agent.x, agent.z, nx - agent.x, nz - agent.z)) {
                holdPosition(agent);
                if (++route.blocked > 8) route.reset();
                return true;
            }
            double heading = Math.atan2(dx, dz);
            if (Math.abs(CrowdFlow.rotate(0, heading - agent.flow.heading, Math.PI)) > .42) {
                holdPosition(agent);
                turnInPlace(agent, heading, time, dt);
                return true;
            }
            agent.fx = nx; agent.fy = floor; agent.fz = nz;
            agent.flow.heading = heading;
            agent.crowdWait = route.blocked = 0;
            transition(agent, time, step / dt);
            if (!row.isLine()) PathBranches.moved(row, agent.flow, nx, nz, step);
            return true;
        }
        if (!route.route.isEmpty()) route.reset();
        return false;
    }

    private static boolean beginBypass(CrowdData.Emitter row, Agent actor, SablePlots.Structure hull, double heading,
                                       double radius, double height, double time, double dt, double step) {
        var footprint = SableObstacles.Footprint.of(hull, plotFrame, heading);
        double side = footprint.side(actor.x, actor.z);
        double center = (footprint.left() + footprint.right()) * .5;
        int preferred = Math.abs(side - center) < .1 ? actor.turnSide : side < center ? -1 : 1;
        return followStructure(row, actor, hull, new SableObstacles.Bypass(hull.id(), heading, preferred, 0), radius, height, time, dt, step)
                || followStructure(row, actor, hull, new SableObstacles.Bypass(hull.id(), heading, -preferred, 0), radius, height, time, dt, step);
    }

    private static boolean followStructure(CrowdData.Emitter row, Agent actor, SablePlots.Structure hull, SableObstacles.Bypass bypass,
                                           double radius, double height, double time, double dt, double step) {
        var footprint = SableObstacles.Footprint.of(hull, plotFrame, bypass.heading());
        double margin = radius + .25;
        double sideTarget = bypass.side() < 0 ? footprint.left() - margin : footprint.right() + margin;
        double along = footprint.along(actor.x, actor.z), side = footprint.side(actor.x, actor.z);
        double far = footprint.far() + margin;
        if (along >= far - .04) return false;
        var exit = footprint.point(far, sideTarget, actor.y);
        if (!PathBranches.insideTravelArea(row, exit.x, exit.z, radius)) return false;
        int stage = bypass.stage();
        if (bypass.side() * (side - sideTarget) >= -.04) stage = 1;
        Vec3 target = stage == 0 ? footprint.point(Math.min(along, footprint.near() - margin), sideTarget, actor.y) : exit;
        if (!PathBranches.insideTravelArea(row, target.x, target.z, radius)) return false;
        double dx = target.x - actor.x, dz = target.z - actor.z;
        double distance = Math.hypot(dx, dz);
        if (distance < .025) return false;
        double fraction = Math.min(1, step / distance);
        dx *= fraction; dz *= fraction;
        if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) return false;
        double x = actor.x + dx, z = actor.z + dz;
        double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor, true);
        if (!Double.isFinite(y)) return false;
        actor.bypass = new SableObstacles.Bypass(bypass.id(), bypass.heading(), bypass.side(), stage);
        actor.fx = x;
        actor.fy = y;
        actor.fz = z;
        actor.flow.heading = Math.atan2(dx, dz);
        actor.crowdWait = 0;
        transition(actor, time, distance * fraction / dt);
        return true;
    }

    private static void turnInPlace(Agent actor, double heading, double time, double dt) {
        actor.flow.heading = CrowdFlow.rotate(actor.flow.heading, heading, 5 * dt);
        actor.lookFrom = actor.renderYaw;
        actor.lookTo = CrowdFlow.rotate(actor.renderYaw, actor.flow.heading, 5 * dt);
        actor.lookStart = time;
        actor.lookDuration = dt;
    }

    private static void sidestepNeighbor(CrowdData.Emitter emitter, Agent actor, double radius,
                                         double height, double time, double dt, double step, double heading) {
        double length = Math.min(step, .16);
        // A short move to either side can release opposing walkers while preserving the route.
        int firstSide = actor.crowdPassSide != 0 ? actor.crowdPassSide : actor.turnSide;
        for (int attempt = 0; attempt < 2; attempt++) {
            int side = attempt == 0 ? firstSide : -firstSide;
            double dx = Math.cos(heading) * length * side;
            double dz = -Math.sin(heading) * length * side;
            if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double x = actor.x + dx, z = actor.z + dz;
            double floor = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor, true);
            if (!Double.isFinite(floor)) continue;
            actor.crowdPassSide = side;
            actor.crowdPassUntil = simulationTick + 16;
            actor.fx = x;
            actor.fy = floor;
            actor.fz = z;
            transition(actor, time, length / dt);
            actor.toYaw = actor.fromYaw;
            actor.crowdWait = 0;
            return;
        }
    }

    /** Last-stage sweep prevents player/separation offsets from pushing a ghost through a wall. */
    private static void display(Agent a,double time){
        if(!a.displayed){a.renderX=a.fx;a.renderY=a.fy;a.renderZ=a.fz;a.renderYaw=a.yaw;a.displayed=true;}
        double previousX=a.renderX,previousZ=a.renderZ,previousYaw=a.renderYaw;
        if(a.trackCount>=2){
            double t=Math.max(0,Math.min(1,(time-a.transitionStart)/a.transitionDuration));
            double distance=a.lengths[a.trackCount-1]*t;int segment=1;
            while(segment<a.trackCount-1&&a.lengths[segment]<distance)segment++;
            int from=(segment-1)*3,to=segment*3;double span=a.lengths[segment]-a.lengths[segment-1];
            double u=span<1e-9?1:(distance-a.lengths[segment-1])/span;u=Math.max(0,Math.min(1,u));
            a.renderX=a.track[from]+(a.track[to]-a.track[from])*u;
            a.renderY=a.track[from+1]+(a.track[to+1]-a.track[from+1])*u;
            a.renderZ=a.track[from+2]+(a.track[to+2]-a.track[from+2])*u;
            if(!a.facingPlayer){double dyaw=Math.atan2(Math.sin(a.toYaw-a.fromYaw),Math.cos(a.toYaw-a.fromYaw));a.renderYaw=a.fromYaw+dyaw*t;}
        }
        if (a.externalSample != null && a.trackCount == 2 && WorldSystem.serverComputeActive) {
            double extra = SnapshotMotion.predictionTime(time - a.transitionStart - a.transitionDuration);
            a.renderX += a.externalMotion.vx * extra;
            a.renderZ += a.externalMotion.vz * extra;
        }
        if(!a.facingPlayer&&a.lookDuration>0){double t=Math.max(0,Math.min(1,(time-a.lookStart)/a.lookDuration));double eased=t*t*(3-2*t);double ldy=Math.atan2(Math.sin(a.lookTo-a.lookFrom),Math.cos(a.lookTo-a.lookFrom));a.renderYaw=a.lookFrom+ldy*eased;}
        double moved=Math.hypot(a.renderX-previousX,a.renderZ-previousZ);
        double dt=Double.isNaN(a.clock)?0:Math.max(0,Math.min(.1,time-a.clock));
        if (a.facingPlayer && !a.panic.active && dt > 0) {
            double dx = a.playerX - a.renderX, dz = a.playerZ - a.renderZ;
            if (dx * dx + dz * dz > 1e-6) {
                double desired = Math.atan2(dx, dz);
                if (Math.abs(CombatTactics.wrapAngle(desired - a.renderYaw)) > 0.05) {
                    boolean mountedFace = a.owner != null && a.body != null && isMounted(a.owner.source, (int) a.body.id);
                    double rate = a.aggroUntil >= simulationTick ? (mountedFace ? 3.2 : 4.8) : 7.5;
                    a.renderYaw = CrowdFlow.rotate(a.renderYaw, desired, rate * dt);
                }
            }
        }
        if (dt > 1e-6) {
            lookTowardsInterest(a, dt);
            double speed = moved / dt;
            if (a.externalSample != null && WorldSystem.serverComputeActive && a.externalSample.speed() > 0
                    && time <= a.transitionStart + a.transitionDuration + SnapshotMotion.GRACE)
                speed = Math.max(speed, a.externalSample.speed());
            double target = Math.min(1, speed);
            double running = a.floating || a.falling || a.stepMotion ? 0 : a.runEffort * Math.min(1, speed / 2);
            double blend = 1 - Math.exp(-dt * 15);
            a.move += (target - a.move) * blend;
            a.runBlend += (running - a.runBlend) * blend;
            var motion = a.motionPose;
            double yawDelta = a.renderYaw - previousYaw;
            double turn = Compat1201.clamp(Math.atan2(Math.sin(yawDelta), Math.cos(yawDelta)) / dt * .20, -1, 1);
            motion.turn += (float)((turn - motion.turn) * (1 - Math.exp(-dt * 9)));
            motion.crouch += (float)(((a.panic.crouching ? 1 : 0) - motion.crouch) * (1 - Math.exp(-dt * 12)));
            motion.panic += (float)(((a.panic.active ? 1 : 0) - motion.panic) * (1 - Math.exp(-dt * 8)));
            motion.seat += (float)(((seated(a) ? 1 : 0) - motion.seat) * (1 - Math.exp(-dt * 9)));
            motion.sleep += (float)(((sleeping(a) ? 1 : 0) - motion.sleep) * (1 - Math.exp(-dt * 9)));
            motion.water += (float)(((a.floating ? 1 : 0) - motion.water) * (1 - Math.exp(-dt * 7)));
        }
        double stride = moved * Math.PI * 2 * a.cadence / (1.25 + .5 * a.runBlend);
        double dx = a.renderX - previousX, dz = a.renderZ - previousZ;
        boolean mounted = a.owner != null && a.body != null && isMounted(a.owner.source, (int) a.body.id);
        boolean steppingBackward = !mounted && !a.panic.active && a.facingPlayer
                && ((a.playerX - previousX) * dx + (a.playerZ - previousZ) * dz < -1e-7);
        a.gait += steppingBackward ? -stride : stride;
        a.footstepPhase += stride;
        if (WorldSystem.footsteps && a.active && !a.hidden && !a.falling && !a.floating
                && a.footstepPhase >= Math.PI) {
            CrowdFootsteps.play(world, a.renderX, a.renderY, a.renderZ);
        }
        if (a.footstepPhase >= Math.PI) a.footstepPhase %= Math.PI;
        a.clock=time;
    }
    private static void lookTowardsInterest(Agent actor, double dt) {
        if (actor.panic.active) {
            // Synced actors already interpolate the owner's yaw. Locally, ease
            // out of the cover pose without acquiring an interest point mid-flight.
            if (actor.externalSample != null) {
                actor.gazeYaw = Double.NaN;
            } else if (actor.panic.crouching || Double.isFinite(actor.gazeYaw)) {
                double from = Double.isFinite(actor.gazeYaw) ? actor.gazeYaw : actor.renderYaw;
                double target = actor.panic.facing(actor.renderX, actor.renderZ, actor.renderYaw);
                actor.gazeYaw = CrowdFlow.rotate(from, target, 12 * dt);
                if (!actor.panic.crouching && Math.cos(actor.gazeYaw - target) >= .9999)
                    actor.gazeYaw = Double.NaN;
            }
            return;
        }
        CrowdData.Emitter interest = actor.body.formation == null ? actor.pointRoute : actor.formationFocus;
        if (actor.facingPlayer || actor.away.active || isAggroed(actor, simulationTick)
                || interest == null || InfoPoints.type(interest) != InfoPoints.Type.INTEREST) {
            if (Double.isFinite(actor.gazeYaw)) {
                actor.gazeYaw = CrowdFlow.rotate(actor.gazeYaw, actor.renderYaw, 6 * dt);
                if (Math.cos(actor.gazeYaw - actor.renderYaw) >= .9999) actor.gazeYaw = Double.NaN;
            }
            return;
        }
        double dx = interest.a[0] - actor.renderX, dz = interest.a[2] - actor.renderZ;
        if (dx * dx + dz * dz < .001) return;
        double from = Double.isFinite(actor.gazeYaw) ? actor.gazeYaw : actor.renderYaw;
        actor.gazeYaw = CrowdFlow.rotate(from, Math.atan2(dx, dz), 6 * dt);
    }

    private static void planFromServerSnapshot(CrowdData.Emitter e, Group group, Vec3 camera, double time, long tick,
                                               ServerGroupSnapshot snap, List<CrowdSampler.Ghost> out) {
        boolean seamless = CrowdPresence.deferNaturalVisibility();
        if (!group.agents.isEmpty()) {
            var it = group.agents.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                int idx = entry.getKey();
                Agent a = entry.getValue();
                if (snap.alive().containsKey(idx)) {
                    group.serverRetiringUntil.remove(idx);
                    continue;
                }
                // #5: If a peaceful server actor is removed while visible in player's camera, hold until it leaves view
                if (seamless && a != null && !a.hidden && !isRagdolled(e, idx) && CrowdPresence.keep(e, idx)) {
                    long until = group.serverRetiringUntil.computeIfAbsent(idx, k -> tick + 100L);
                    if (tick <= until) {
                        var holdGhost = new CrowdSampler.Ghost(a.renderX, a.renderY, a.renderZ, (float) a.renderYaw,
                                (float) e.alpha, (float) e.size, e.color, idx, 0, 0);
                        out.add(pose(a, holdGhost));
                        continue;
                    }
                }
                group.serverRetiringUntil.remove(idx);
                it.remove();
            }
        }
        if (group.sampledCount < 0) {
            group.delayedArrivals.clear();
        }
        boolean grace = !seamless || tick <= serverSpawnGraceUntil;
        double view = WorldSystem.visibleRadius + 8.0;
        double viewSq = view * view;
        double bodyRadius = NodeGeometry.bodyRadius(e);
        Minecraft mc = Minecraft.getInstance();
        boolean singleplayer = mc.getSingleplayerServer() != null;
        int localPlayerId = mc.player == null ? Integer.MIN_VALUE : mc.player.getId();
        for (SyncedActor sa : snap.alive().values()) {
            int idx = sa.index();
            if (isRagdolled(e, idx)) continue;
            double cdx = sa.x() - camera.x, cdz = sa.z() - camera.z;
            if (cdx * cdx + cdz * cdz > viewSq) {
                Agent hidden = group.agents.get(idx);
                if (hidden != null) {
                    if (seamless && !hidden.hidden && CrowdPresence.keep(e, idx)) {
                        var holdGhost = new CrowdSampler.Ghost(hidden.renderX, hidden.renderY, hidden.renderZ, (float) hidden.renderYaw,
                                (float) e.alpha, (float) e.size, e.color, idx, 0, 0);
                        out.add(pose(hidden, holdGhost));
                        continue;
                    }
                    hidden.hidden = true;
                }
                group.delayedArrivals.clear(idx);
                continue;
            }
            var seedGhost = new CrowdSampler.Ghost(sa.x(), sa.y(), sa.z(), sa.yaw(),
                    (float) e.alpha, (float) e.size, e.color, idx, 0, 0);
            Agent existing = group.agents.get(idx);
            boolean localTerrain = loaded(sa.x(), sa.z(), bodyRadius);
            if (existing == null) {
                // #5: Peaceful server-computed arrivals must not pop into player camera when idle/walking
                boolean shouldDelay = seamless && !sa.aggro() && !sa.hurt() && !grace;
                if (shouldDelay && !CrowdPresence.outsideSpawnView(sa.x(), sa.y(), sa.z(), (float) e.size, plotFrame)) {
                    group.delayedArrivals.set(idx);
                    continue;
                }
                group.delayedArrivals.clear(idx);
            }
            Agent a = getOrCreateExternalAgent(e, group, seedGhost, sa.x(), sa.y(), sa.z(), sa.yaw());
            a.remote = false;
            boolean meleeSwing = false;
            if (sa.aggro() && (WorldSystem.ragdollCombat || sa.aggroTarget() >= 0)
                    && (CrowdLoadouts.isSquadActor(e, idx) || CrowdRoster.formationMember(e, idx) || unitCanRetaliate(e, idx))) {
                if (a.aggroPlayer != sa.aggroTarget()) a.hadLos = false;
                a.aggroPlayer = sa.aggroTarget();
                a.aggroUntil = tick + 40;
                if (!WorldSystem.ragdollCombat && sa.aggroTarget() >= 0) {
                    a.commandedAttack = true;
                    a.commandedTargetId = sa.aggroTarget();
                    activeCommandTargetId = sa.aggroTarget();
                    activeCommandUntil = Math.max(activeCommandUntil, tick + 40);
                } else {
                    a.commandedAttack = false;
                    a.commandedTargetId = -1;
                }
                CrowdTeams.CombatRole syncedRole = unitCombatRole(e, idx);
                a.retaliateAggro = syncedRole != CrowdTeams.CombatRole.FLEE;
                if (sa.aggroTarget() >= 0 && WorldSystem.ragdollCombat) {
                    boolean isPly = (localPlayerId >= 0 && sa.aggroTarget() == localPlayerId)
                            || (mc.level != null && mc.level.getEntity(sa.aggroTarget()) instanceof Player);
                    if (isPly || ((tick + idx) % 5L == 0L)) {
                        String scope = WantedTracker.CLIENT.scopeFor(e, sa.x(), sa.z());
                        if (!WantedTracker.CLIENT.isWanted(scope, sa.aggroTarget(), tick)) {
                            WantedTracker.CLIENT.reportOffense(scope, sa.aggroTarget(), isPly, 1.0f, tick);
                        } else {
                            WantedTracker.CLIENT.markSeen(scope, sa.aggroTarget(), tick);
                        }
                    }
                }
                if (resolveTargetPosition(mc, sa.aggroTarget())) {
                    double dx = TARGET_XYZ[0] - sa.x(), dy = TARGET_XYZ[1] - sa.y(), dz = TARGET_XYZ[2] - sa.z();
                    double distXZ = Math.hypot(dx, dz);
                    boolean inForm = a.body != null && a.body.formation != null;
                    boolean canRanged = syncedRole == CrowdTeams.CombatRole.RANGED && hasAnyRangedWeapon(e, idx);
                    boolean canMelee = syncedRole == CrowdTeams.CombatRole.MELEE
                            && (inForm || unitCanRetaliate(e, idx) || CrowdLoadouts.isSquadActor(e, idx));
                    boolean hasShield = canMelee && CrowdLoadouts.hasOffhandShield(e, idx);
                    boolean syncedMountMelee = canMelee && isMounted(e, idx);
                    if (syncedMountMelee) {
                        double fwdDot = distXZ > 0.2
                                ? (Math.sin(sa.yaw()) * dx + Math.cos(sa.yaw()) * dz) / distXZ : 1.0;
                        boolean gallopingToward = sa.speed() >= 4.6f && fwdDot > 0.45;
                        boolean standbyWatch = distXZ >= 8.5 && sa.speed() < 4.2f;
                        a.lastTacticalRole = standbyWatch
                                ? CombatTactics.ROLE_CAVALRY_STANDBY : CombatTactics.ROLE_CAVALRY_CHARGE;
                        a.cavSpeed = sa.speed();
                        a.cavState = gallopingToward ? CombatTactics.CAV_GALLOP
                                : (standbyWatch ? CombatTactics.CAV_STANDBY
                                : (sa.speed() >= 4.4f && fwdDot < 0.0 ? CombatTactics.CAV_OVERSHOOT : CombatTactics.CAV_APPROACH));
                        if (sa.speed() >= 4.6f && mc.level != null && tick - a.cavDustTick >= 2) {
                            a.cavDustTick = tick;
                            double backX = sa.x() - Math.sin(sa.yaw()) * 0.75;
                            double backZ = sa.z() - Math.cos(sa.yaw()) * 0.75;
                            mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.POOF,
                                    backX, sa.y() + 0.08, backZ,
                                    -Math.sin(sa.yaw()) * 0.05, 0.05, -Math.cos(sa.yaw()) * 0.05);
                        }
                    } else if (hasShield && distXZ <= 11.0) {
                        a.shieldGuardUntil = tick + 10;
                        a.lastTacticalRole = CombatTactics.ROLE_SHIELD_VANGUARD;
                    } else {
                        a.lastTacticalRole = canRanged ? -2 : CombatTactics.ROLE_FRONT_PIN;
                    }
                    boolean movingSample = sa.speed() > 0.10f;
                    // While moving, follow server travel yaw; when halted anywhere in combat, stay squared up onto threat!
                    boolean shouldFaceTarget = !movingSample
                            && ((canRanged && distXZ <= 28.0) || (canMelee && distXZ <= 14.0));
                    a.facingPlayer = shouldFaceTarget;
                    a.playerX = TARGET_XYZ[0];
                    a.playerZ = TARGET_XYZ[2];
                    boolean isTaczGun = isHoldingGun(e, idx);
                    boolean allowClientGun = canRanged && isTaczGun && (singleplayer || localPlayerId == sa.aggroTarget()
                            || (isNonPlayerLivingTarget(mc, sa.aggroTarget()) && isNearestLivingPlayer(mc, sa.x(), sa.z())));
                    if (allowClientGun && distXZ <= 28.0) {
                        processGunnerAttack(e, a, idx, idx & 3, sa.aggroTarget(), distXZ, dy, tick);
                    } else if (canRanged && !isTaczGun && distXZ <= 28.0) {
                        // Vanilla bow/crossbow/trident projectiles are spawned authoritatively by ServerCrowdCompute
                        a.aimUntil = tick + 18;
                    } else if (canMelee && distXZ <= (isMounted(e, idx) ? 3.1 : 2.65) && Math.abs(dy) <= 2.8 && tick >= a.attackCooldown) {
                        a.attackCooldown = tick + 18;
                        meleeSwing = true;
                    }
                } else {
                    a.facingPlayer = false;
                }
            } else {
                boolean wasSyncedCombat = a.retaliateAggro && isAggroed(a, tick);
                a.aggroUntil = Long.MIN_VALUE;
                a.aggroPlayer = -1;
                a.commandedAttack = false;
                a.commandedTargetId = -1;
                a.retaliateAggro = false;
                a.hadLos = false;
                a.facingPlayer = false;
                a.aimUntil = 0;
                a.lastTacticalRole = -1;
                a.cavState = CombatTactics.CAV_APPROACH;
                a.cavSpeed = 3.6;
                a.cavChargeHeading = Double.NaN;
                if (wasSyncedCombat) {
                    // 5C: 8s post-combat vigilance afterglow on server-synced clients too!
                    a.postCombatAlertUntil = tick + 160L;
                    if (hasMeleeShield(e, idx)) {
                        a.shieldGuardUntil = Math.max(a.shieldGuardUntil, tick + 160L);
                    } else {
                        a.shieldGuardUntil = Long.MIN_VALUE;
                    }
                } else if (tick > a.postCombatAlertUntil) {
                    a.shieldGuardUntil = Long.MIN_VALUE;
                }
            }
            if (meleeSwing) a.swingUntil = tick + 12;
            a.seen = a.tick = tick;
            a.active = true;
            a.hidden = false;
            if (a.externalSample != sa) {
                syncExternalPose(a, sa, time, tick, localTerrain);
                if (sa.hurt()) {
                    CrowdTeams.Mount m = CrowdRoster.mount(e, idx);
                    if (m != null) CrowdRagdolls.flashEntityHurt(CrowdMounts.entity(e, idx, m), 6);
                }
            }
            out.add(pose(a, seedGhost));
            group.activeCount++;
        }
        if (!snap.alive().isEmpty()) {
            group.sampledCount = Math.max(group.sampledCount, snap.totalCount());
        }
    }

    private static Agent getOrCreateExternalAgent(CrowdData.Emitter e, Group group, CrowdSampler.Ghost g,
                                                  double x, double y, double z, float yaw) {
        Agent a = group.agents.get(g.idx());
        if (a == null) {
            a = new Agent();
            a.owner = group;
            var body = new CrowdSpacing.Body(((long) e.id.hashCode() << 32) ^ g.idx());
            body.radius = radius(e, g);
            body.height = height(e, g);
            a.body = body;
            a.interactionStyle = CrowdPace.style(g.idx());
            a.flow = PathBranches.create(e, g.idx());
            a.x = a.fx = a.renderX = x;
            a.y = a.fy = a.renderY = y;
            a.z = a.fz = a.renderZ = z;
            a.yaw = a.renderYaw = a.fromYaw = a.toYaw = yaw;
            a.finalSet = true;
            a.displayed = true;
            a.turnSide = (g.idx() & 1) == 0 ? 1 : -1;
            group.agents.put(g.idx(), a);
        }
        return a;
    }

    /** Smoothly interpolates an external server/entity actor without reading shared SWEEP state. */
    private static void syncExternalPose(Agent a, SyncedActor sample, double time, long tick, boolean localTerrain) {
        double nx = sample.x(), ny = sample.y(), nz = sample.z();
        boolean sitting = sample.speed() == CrowdSeat.SITTING;
        float targetYaw = sample.yaw(), speedHint = Math.max(0, sample.speed());
        display(a, time);
        SyncedActor old = a.externalSample;
        a.externalSample = sample;
        a.panic.active = sample.panic();
        a.panic.crouching = sample.speed() == CrowdPanic.CROUCH;
        boolean sleeping = sample.speed() == CrowdSeat.SLEEPING;
        boolean changedSeat = (old != null && old.speed() == CrowdSeat.SITTING) != sitting
                || (old != null && old.speed() == CrowdSeat.SLEEPING) != sleeping;
        if (sleeping) {
            if (changedSeat) a.sleepingAt = tick + (old == null ? 0 : 5);
            a.sleepingUntil = Long.MAX_VALUE;
            a.runEffort = 0;
        } else a.sleepingUntil = 0;
        if (sitting) {
            if (changedSeat) a.sittingAt = tick + (old == null ? 0 : 4);
            a.sittingUntil = Long.MAX_VALUE;
            a.runEffort = 0;
        } else a.sittingUntil = 0;
        a.floating = localTerrain && world != null && Double.isFinite(CrowdWater.surface(world, nx, ny, nz));
        a.frozen = null;
        a.tick = tick;
        if (a.aggroUntil < tick) a.facingPlayer = false;
        a.standing = false;
        if (sample.hurt()) a.hurtUntil = tick + 4;

        boolean stopping = old != null && old.speed() > 0 && speedHint == 0;
        if (!changedSeat && old != null && !stopping && old.x() == nx && old.y() == ny && old.z() == nz) {
            // A status-only sample must not restart translation or advance its clock.
            a.flow.heading = targetYaw;
            if (targetYaw != old.yaw()) {
                a.lookFrom = a.renderYaw;
                a.lookTo = targetYaw;
                a.lookStart = time;
                a.lookDuration = .1;
            }
            return;
        }
        a.lookDuration = 0;
        double curX = a.renderX, curY = a.renderY, curZ = a.renderZ;
        double dx = nx - curX, dy = ny - curY, dz = nz - curZ;
        double dist3D = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double updateSeconds = a.externalMotion.update(time - a.lastPositionTime, nx - a.fx, nz - a.fz,
                speedHint, old == null ? 0 : Math.max(0, old.speed()), Math.hypot(dx, dz));
        if (changedSeat) {
            a.externalMotion.reset();
            updateSeconds = .28;
        }
        a.lastPositionTime = time;
        a.fx = nx;
        a.fy = ny;
        a.fz = nz;

        if (dist3D > 6.0) {
            a.externalMotion.reset();
            a.runEffort = a.runBlend = 0;
            a.x = a.renderX = nx;
            a.y = a.renderY = ny;
            a.z = a.renderZ = nz;
            a.yaw = a.renderYaw = a.fromYaw = a.toYaw = targetYaw;
            a.trackCount = 0;
            a.stepMotion = false;
            a.move = 0;
        } else if (dist3D > 1e-6) {
            if (a.track == null || a.track.length < 6) {
                a.track = new double[6];
                a.lengths = new double[2];
            }
            a.trackCount = 2;
            a.track[0] = curX; a.track[1] = curY; a.track[2] = curZ;
            a.track[3] = nx;   a.track[4] = ny;   a.track[5] = nz;
            a.lengths[0] = 0.0;
            a.lengths[1] = dist3D;
            a.stepMotion = Math.abs(dy) > 0.08;
            a.transitionStart = time;
            a.transitionDuration = updateSeconds;
            double deltaYaw = Math.atan2(Math.sin(targetYaw - a.renderYaw), Math.cos(targetYaw - a.renderYaw));
            a.fromYaw = a.renderYaw;
            a.toYaw = a.renderYaw + deltaYaw;
            a.flow.heading = a.toYaw;
            a.runEffort = Compat1201.clamp((speedHint - 2.6) * .65, 0, 1);
        } else {
            a.trackCount = 0;
            a.stepMotion = false;
            double deltaYaw = Math.atan2(Math.sin(targetYaw - a.renderYaw), Math.cos(targetYaw - a.renderYaw));
            a.fromYaw = a.renderYaw;
            a.toYaw = a.renderYaw + deltaYaw;
            a.renderYaw = a.renderYaw + deltaYaw * 0.35;
            a.flow.heading = targetYaw;
            if (speedHint <= 0) a.runEffort = 0;
        }

        a.x = a.fx;
        a.y = a.fy;
        a.z = a.fz;
        if (WorldSystem.ragdollCombat) {
            registerBody(a);
            SPACING.reserve(a.body, a.fx, a.fz);
        }
    }

    private static boolean isNonPlayerLivingTarget(Minecraft mc, int targetId) {
        if (mc == null || mc.level == null || targetId < 0) return false;
        net.minecraft.world.entity.Entity target = mc.level.getEntity(targetId);
        return target instanceof net.minecraft.world.entity.LivingEntity && !(target instanceof Player);
    }

    private static boolean isNearestLivingPlayer(Minecraft mc, double x, double z) {
        if (mc == null || mc.level == null || mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()) {
            return false;
        }
        double localDistSq = (mc.player.getX() - x) * (mc.player.getX() - x) + (mc.player.getZ() - z) * (mc.player.getZ() - z);
        int localId = mc.player.getId();
        for (Player other : mc.level.players()) {
            if (other == mc.player || !other.isAlive() || other.isSpectator()) continue;
            double dSq = (other.getX() - x) * (other.getX() - x) + (other.getZ() - z) * (other.getZ() - z);
            if (dSq + 1e-3 < localDistSq || (Math.abs(dSq - localDistSq) <= 1e-3 && other.getId() < localId)) {
                return false;
            }
        }
        return true;
    }

    private static boolean playerTarget(int id) {
        return id >= 0 && world != null && world.getEntity(id) instanceof Player;
    }

    /** O(1)-budget witness check: tests at most 4 nearby walkers every 5 ticks per wanted player. */
    private static void sampleClientWantedSight(Minecraft mc) {
        if (mc == null || mc.level == null) return;
        var wantedPlayers = WantedTracker.CLIENT.activeWantedPlayers(simulationTick);
        if (wantedPlayers.isEmpty()) return;
        String dim = mc.level.dimension().location().toString();
        for (int pid : wantedPlayers) {
            var ent = mc.level.getEntity(pid);
            if (!(ent instanceof net.minecraft.world.entity.LivingEntity living) || !living.isAlive() || living.isSpectator()) continue;
            int budget = 4;
            int skip = Math.floorMod(witnessCursor++, 7);
            int seenCount = 0;
            outer: for (Group g : GROUPS.values()) {
                if (g.source == null || !dim.equals(g.source.dim)) continue;
                for (var entry : g.agents.entrySet()) {
                    Agent a = entry.getValue();
                    if (a == null || a.hidden || isRagdolled(g.source, entry.getKey())) continue;
                    if (living.distanceToSqr(a.renderX, a.renderY, a.renderZ) > WantedTracker.SIGHT_RANGE_SQ) continue;
                    if (seenCount++ < skip) continue;
                    if (mc.level.clip(new net.minecraft.world.level.ClipContext(
                            new Vec3(a.renderX, a.renderY + 1.5, a.renderZ), living.getEyePosition(),
                            net.minecraft.world.level.ClipContext.Block.COLLIDER,
                            net.minecraft.world.level.ClipContext.Fluid.NONE, living)).getType() == HitResult.Type.MISS) {
                        WantedTracker.CLIENT.markSeenAllScopes(pid, simulationTick);
                        break outer;
                    }
                    if (--budget <= 0) break outer;
                }
            }
        }
    }

    private static boolean retainPlayerTarget(CrowdData.Emitter row, Agent actor, long tick) {
        if (actor.commandedAttack && actor.aggroPlayer == actor.commandedTargetId) {
            return tick < actor.aggroUntil;
        }
        // Civilians use short panic duration (never locked to 60s global wanted) so they return home cleanly.
        if (!actor.retaliateAggro) {
            return tick < actor.aggroUntil;
        }
        String scope = WantedTracker.CLIENT.scopeFor(row, actor.x, actor.z);
        // Preserve already-split wanted player instead of letting WantedTracker overwrite aggroPlayer every tick!
        if (actor.aggroPlayer >= 0 && WantedTracker.CLIENT.isWanted(scope, actor.aggroPlayer, tick)) {
            actor.outsideSince = -1;
            actor.aggroUntil = Long.MAX_VALUE;
            return true;
        }
        int picked = WantedTracker.CLIENT.pickTarget(scope, world, actor.x, actor.y, actor.z, actor.aggroPlayer, tick, null);
        if (picked >= 0) {
            if (actor.aggroPlayer != picked) {
                actor.aggroPlayer = picked;
                actor.lockedGoalX = actor.lockedGoalZ = Double.NaN;
                actor.tacticalState = CombatTactics.STATE_MOVE;
                int salt = actor.body != null ? (int) (actor.body.id * 13L) : picked * 7;
                actor.targetCommitUntil = tick + CombatTactics.MIN_TARGET_COMMIT_TICKS + Math.floorMod(salt, 36);
            }
            actor.outsideSince = -1;
            actor.aggroUntil = Long.MAX_VALUE;
            return true;
        }
        return false;
    }

    private static boolean resolveTargetPosition(Minecraft mc, int targetId) {
        if (targetLookupHook != null && targetLookupHook.locate(targetId, TARGET_XYZ)) {
            return true;
        }
        if (mc != null && mc.level != null && mc.level.getEntity(targetId) instanceof Player p && p.isAlive() && !p.isSpectator()) {
            Vec3 pos = playerPosition(p);
            TARGET_XYZ[0] = pos.x;
            TARGET_XYZ[1] = pos.y;
            TARGET_XYZ[2] = pos.z;
            return true;
        }
        return false;
    }

    private static boolean chaseAndAttackPlayer(Minecraft mc, CrowdData.Emitter e, Agent a, int index,
                                                double r, double h, long tick, double time, double dt) {
        // Multi-target force splitting for solo / free-spawn guards too! (Skip when locked onto explicit commander order!)
        if (!a.commandedAttack && tick >= a.targetCommitUntil && a.retaliateAggro) {
            int candCount = collectCandidateTargets(mc, e, a.x, a.y, a.z, a.aggroPlayer, 22.0);
            if (candCount >= 2) {
                long uid = a.body != null ? a.body.id : index;
                boolean isShield = hasMeleeShield(e, index);
                for (int i = 0; i < candCount; i++) {
                    TargetRoster tr = TARGET_ROSTERS.get(SPLIT_IDS[i]);
                    int load = tr == null ? 0 : (tr.meleeIds.size() + tr.rangedIds.size());
                    int sh = tr == null ? 0 : tr.shieldMeleeIds.size();
                    if (SPLIT_IDS[i] == a.aggroPlayer) {
                        if (load > 0) load--;
                        if (isShield && sh > 0) sh--;
                    }
                    SPLIT_LOAD[i] = load;
                    SPLIT_SHIELD[i] = sh;
                }
                int chosen = CombatTactics.selectSplitTargetIndex(
                        SPLIT_IDS, SPLIT_X, SPLIT_Z, SPLIT_PRIO, SPLIT_LOAD, SPLIT_SHIELD,
                        candCount, a.x, a.z, a.aggroPlayer, isShield, 3);
                if (chosen >= 0) {
                    int nextId = SPLIT_IDS[chosen];
                    if (a.aggroPlayer != nextId) {
                        a.aggroPlayer = nextId;
                        a.lockedGoalX = a.lockedGoalZ = Double.NaN;
                        a.tacticalState = CombatTactics.STATE_MOVE;
                    }
                    a.targetCommitUntil = tick + CombatTactics.MIN_TARGET_COMMIT_TICKS + Math.floorMod(index * 11, 36);
                }
            }
        }
        if (!resolveTargetPosition(mc, a.aggroPlayer)) {
            a.aggroUntil = Long.MIN_VALUE;
            a.commandedAttack = false;
            a.commandedTargetId = -1;
            a.tacticalState = CombatTactics.STATE_HOLD;
            a.targetCommitUntil = Long.MIN_VALUE;
            a.lockedGoalX = a.lockedGoalZ = Double.NaN;
            a.lastTargetX = a.lastTargetZ = Double.NaN;
            a.cavState = CombatTactics.CAV_APPROACH;
            a.cavSpeed = 3.6;
            a.cavChargeHeading = Double.NaN;
            a.postCombatAlertUntil = tick + 160L;
            if (hasMeleeShield(e, index)) a.shieldGuardUntil = Math.max(a.shieldGuardUntil, tick + 160L);
            return false;
        }
        double tx = TARGET_XYZ[0] - a.x, ty = TARGET_XYZ[1] - a.y, tz = TARGET_XYZ[2] - a.z;
        double distSq = tx * tx + ty * ty + tz * tz;
        boolean commanded = a.commandedAttack && a.aggroPlayer == a.commandedTargetId;
        boolean nonPlayerTarget = !playerTarget(a.aggroPlayer);
        boolean drop = commanded
                ? (tick >= a.aggroUntil || distSq > 180.0 * 180.0)
                : (nonPlayerTarget
                    ? (distSq > 40.0 * 40.0 || (!targetInRegionRange(e, TARGET_XYZ[0], TARGET_XYZ[2]) && distSq > 36.0))
                    : !retainPlayerTarget(e, a, tick));
        if (drop) {
            a.aggroUntil = Long.MIN_VALUE;
            a.commandedAttack = false;
            a.commandedTargetId = -1;
            a.tacticalState = CombatTactics.STATE_HOLD;
            a.lockedGoalX = a.lockedGoalZ = Double.NaN;
            a.lastTargetX = a.lastTargetZ = Double.NaN;
            a.cavState = CombatTactics.CAV_APPROACH;
            a.cavSpeed = 3.6;
            a.cavChargeHeading = Double.NaN;
            a.postCombatAlertUntil = tick + 160L;
            if (hasMeleeShield(e, index)) a.shieldGuardUntil = Math.max(a.shieldGuardUntil, tick + 160L);
            return false;
        }
        CrowdTeams.CombatRole role = unitCombatRole(e, index);
        if (role == CrowdTeams.CombatRole.FLEE) {
            return panicFleeFromPlayer(mc, e, a, index, r, h, tick, time, dt);
        }
        return stepTacticalUnit(mc, e, a, index, index & 3, role, a.aggroPlayer,
                TARGET_XYZ[0], TARGET_XYZ[1], TARGET_XYZ[2], tick, time, dt, false);
    }

    private static boolean fleeFromDeath(CrowdData.Emitter e, Agent a, int index, double r, double h,
                                         double fleeX, double fleeZ, double intensity, double time, double dt) {
        if (a.panic.hide(world,simulationTick,index,a.x,a.y,a.z,a.x-FEAR_RESULT.nearestX,
                a.y-FEAR_RESULT.nearestY+.9,a.z-FEAR_RESULT.nearestZ,!a.floating && !a.falling && CrowdRoster.mount(e,index)==null)) {
            holdPosition(a);
            return true;
        }
        double len = Math.hypot(fleeX, fleeZ);
        if (len < 1e-6) return false;
        if (simulationTick >= a.panicBiasUntil) {
            long seed = (index * 1103515245L + simulationTick * 12345L) & 1023L;
            a.panicBias = ((seed / 1023.0) - 0.5) * 1.45;
            a.panicBiasUntil = simulationTick + 24 + (index & 15);
        }
        double base = Compat1201.clamp(e.speed, .65, 2.6);
        double speed = base + (4.65 - base) * intensity;
        a.runEffort = Math.max(a.runEffort, Compat1201.clamp(intensity * 1.1, 0.0, 1.0));
        return escapeSteer(e, a, index, r, h, fleeX / len, fleeZ / len, a.panicBias, speed, time, dt);
    }

    private static boolean panicFleeFromPlayer(Minecraft mc, CrowdData.Emitter e, Agent a, int index,
                                               double r, double h, long tick, double time, double dt) {
        if (!resolveTargetPosition(mc, a.aggroPlayer)) {
            a.aggroUntil = Long.MIN_VALUE;
            return false;
        }
        double ax = a.x - TARGET_XYZ[0];
        double ay = a.y - TARGET_XYZ[1];
        double az = a.z - TARGET_XYZ[2];
        double dist3D = Math.sqrt(ax * ax + ay * ay + az * az);
        if (tick >= a.aggroUntil || dist3D > 42.0) {
            a.aggroUntil = Long.MIN_VALUE;
            return false;
        }
        if (a.panic.hide(world,tick,index,a.x,a.y,a.z,TARGET_XYZ[0],TARGET_XYZ[1]+1.55,TARGET_XYZ[2],
                !a.floating && !a.falling && CrowdRoster.mount(e,index)==null)) {
            holdPosition(a);
            return true;
        }
        if (Math.hypot(ax,az) >= 14 && !a.panic.fleeing(tick)) { holdPosition(a); return true; }
        if (Math.hypot(ax, az) < 1e-4) {
            double ang = (index * 2.3999632297);
            ax = Math.sin(ang);
            az = Math.cos(ang);
        }
        // Periodically vary scatter bias within +-54 deg so attacked crowds scatter in different directions while staying away
        if (tick >= a.panicBiasUntil) {
            long seed = (index * 1103515245L + tick * 12345L) & 1023L;
            a.panicBias = ((seed / 1023.0) - 0.5) * 1.90;
            a.panicBiasUntil = tick + 22 + (index & 15);
        }
        double speed = Compat1201.clamp(CrowdSpeed.pace(e, index) * 1.65, 3.4, 4.8);
        a.runEffort = 1.0;
        return escapeSteer(e, a, index, r, h, ax, az, a.panicBias, speed, time, dt);
    }

    /**
     * Corner-proof escape steering with sustained wall-tangent latch and forward corridor lookahead,
     * keeping NPCs moving freely around walls and out of corners instead of oscillating.
     */
    private static boolean escapeSteer(CrowdData.Emitter e, Agent a, int index, double r, double h,
                                       double awayX, double awayZ, double scatterBias,
                                       double speed, double time, double dt) {
        double len = Math.hypot(awayX, awayZ);
        if (len < 1e-6) return false;
        double desiredHeading = Math.atan2(awayX, awayZ) + scatterBias;
        var inverted = InvertedZones.steer(e, a.x, a.y, a.z, r, awayX, awayZ,
                simulationTick <= a.invertedSideUntil ? a.invertedSide : 0, index);
        if (inverted != null) {
            desiredHeading = inverted.heading();
            a.invertedSide = inverted.side();
            a.invertedSideUntil = simulationTick + 24;
        }
        double step = speed * dt;
        double lookahead = Math.max(1.05, step * 3.0);
        a.facingPlayer = false;
        a.standing = false;
        a.lookDuration = 0;
        a.escapeRunning = true;

        int side = (a.sideUntil >= simulationTick && a.turnSide != 0)
                ? a.turnSide : ((index & 1) == 0 ? 1 : -1);

        // Break corner/equilibrium clumps if a fleeing walker fails to make progress
        if (simulationTick - a.escapeStallTick >= 8) {
            if (Double.isFinite(a.lastEscapeX) && Math.hypot(a.x - a.lastEscapeX, a.z - a.lastEscapeZ) < 0.35) {
                side = -side;
                a.turnSide = side;
                a.sideUntil = simulationTick + 42;
                a.panicBias = Math.atan2(Math.sin(a.panicBias + side * 1.25), Math.cos(a.panicBias + side * 1.25));
                a.panicBiasUntil = simulationTick + 26;
                desiredHeading = Math.atan2(awayX, awayZ) + a.panicBias;
                a.escapeHeadingUntil = Long.MIN_VALUE;
            }
            a.lastEscapeX = a.x;
            a.lastEscapeZ = a.z;
            a.escapeStallTick = simulationTick;
        }
        // Include same-formation teammates in combat spacing with gentle steering blend (no harsh magnetic bounce)
        SPACING.nearbyIncludingFormation(a.body, a.x, a.y, a.z, NEIGHBORS);
        double combatOverlap = CombatTactics.separationPush(a.body, NEIGHBORS, a.x, a.z, TACTICAL_SEP);
        double yawTurnSpeed = isMounted(e, index) ? 3.8 : 5.6;
        if (combatOverlap > 0.04 || Math.hypot(TACTICAL_SEP[0], TACTICAL_SEP[1]) > 0.12) {
            double fwdX = Math.sin(desiredHeading), fwdZ = Math.cos(desiredHeading);
            double w = combatOverlap > 0.14 ? 0.90 : 0.36;
            double bx = fwdX + TACTICAL_SEP[0] * w;
            double bz = fwdZ + TACTICAL_SEP[1] * w;
            // Never let mild neighbor pressure flip desired heading backwards unless genuinely overlapping
            if (bx * bx + bz * bz > 1e-5 && (combatOverlap > 0.14 || bx * fwdX + bz * fwdZ > 0.15)) {
                desiredHeading = Math.atan2(bx, bz);
            }
        }

        // If already locked on a wall-tangent exit heading, keep gliding along it while direct path is tight
        if (simulationTick <= a.escapeHeadingUntil && Double.isFinite(a.escapeHeading)) {
            boolean directClear = hasLookaheadClearance(e, a, r, h, desiredHeading, step, lookahead);
            if (!directClear) {
                double[] latchTry = {a.escapeHeading, a.escapeHeading + side * 0.25, a.escapeHeading - side * 0.25};
                for (double hTry : latchTry) {
                    double tx = a.x + Math.sin(hTry) * step;
                    double tz = a.z + Math.cos(hTry) * step;
                    double floor = probeEscapeStep(e, a, tx, tz, r, h, true);
                    if (Double.isFinite(floor)) {
                        a.fx = tx;
                        a.fy = floor;
                        a.fz = tz;
                        a.flow.heading = hTry;
                        a.escapeHeading = hTry;
                        a.escapeHeadingUntil = simulationTick + 12;
                        transition(a, time, speed);
                        a.toYaw = CrowdFlow.rotate(a.fromYaw, hTry, yawTurnSpeed * a.transitionDuration);
                        SPACING.reserve(a.body, tx, tz);
                        return true;
                    }
                }
            }
        }

        double[] scan = {
                0,
                side * 0.48, -side * 0.48,
                side * 0.96, side * 1.44, side * 1.92, side * 2.40,
                -side * 0.96, -side * 1.44, -side * 1.92, -side * 2.40,
                Math.PI
        };

        // Pass A: Prefer directions clear across step, spacing & 1m+ lookahead (avoids piling at corners)
        for (double off : scan) {
            double hTry = desiredHeading + off;
            double tx = a.x + Math.sin(hTry) * step;
            double tz = a.z + Math.cos(hTry) * step;
            double floor = probeEscapeStep(e, a, tx, tz, r, h, true);
            if (!Double.isFinite(floor)) continue;
            double px = tx + Math.sin(hTry) * (lookahead - step);
            double pz = tz + Math.cos(hTry) * (lookahead - step);
            double farFloor = probeEscapeFloorAt(e, tx, floor, tz, px, pz, r, h);
            if (Double.isFinite(farFloor)) {
                if (Math.abs(off) >= 0.45 && Math.abs(off) < 3.0) {
                    a.turnSide = off >= 0 ? 1 : -1;
                    a.sideUntil = simulationTick + 42;
                }
                a.escapeHeading = hTry;
                a.escapeHeadingUntil = simulationTick + 24;
                a.fx = tx;
                a.fy = floor;
                a.fz = tz;
                a.flow.heading = hTry;
                transition(a, time, speed);
                a.toYaw = CrowdFlow.rotate(a.fromYaw, hTry, yawTurnSpeed * a.transitionDuration);
                SPACING.reserve(a.body, tx, tz);
                return true;
            }
        }

        // Pass B: Immediate spaced step in tight corridors
        double[] tightScan = {
                side * 1.50, side * 1.05, side * 2.00, side * 2.50,
                -side * 1.50, -side * 1.05, -side * 2.00, -side * 2.50,
                Math.PI, side * 0.55, -side * 0.55, 0
        };
        for (double off : tightScan) {
            double hTry = desiredHeading + off;
            double tx = a.x + Math.sin(hTry) * (step * 0.75);
            double tz = a.z + Math.cos(hTry) * (step * 0.75);
            double floor = probeEscapeStep(e, a, tx, tz, r, h, true);
            if (Double.isFinite(floor)) {
                if (Math.abs(off) >= 0.50 && Math.abs(off) < 3.0) {
                    a.turnSide = off >= 0 ? 1 : -1;
                    a.sideUntil = simulationTick + 42;
                }
                a.escapeHeading = hTry;
                a.escapeHeadingUntil = simulationTick + 20;
                a.fx = tx;
                a.fy = floor;
                a.fz = tz;
                a.flow.heading = hTry;
                transition(a, time, speed);
                a.toYaw = CrowdFlow.rotate(a.fromYaw, hTry, yawTurnSpeed * a.transitionDuration);
                SPACING.reserve(a.body, tx, tz);
                return true;
            }
        }

        // Only relax contact if this step strictly increases separation from overlapping bodies.
        double overlap = Math.max(combatOverlap, CrowdSpacing.pressure(a.body, NEIGHBORS, a.x, a.z, PRESSURE));
        if (overlap > 0.08) {
            double sepHeading = Math.hypot(TACTICAL_SEP[0], TACTICAL_SEP[1]) > 1e-4
                    ? Math.atan2(TACTICAL_SEP[0], TACTICAL_SEP[1]) : desiredHeading;
            for (double off : scan) {
                double hTry = sepHeading + off;
                double tx = a.x + Math.sin(hTry) * (step * 0.65);
                double tz = a.z + Math.cos(hTry) * (step * 0.65);
                if (CombatTactics.blocksCombatStep(a.body, NEIGHBORS, a.x, a.z, tx - a.x, tz - a.z,
                        a.body.radius >= 0.55 && a.aggroUntil >= simulationTick)) continue;
                double floor = probeEscapeStep(e, a, tx, tz, r, h, false);
                if (Double.isFinite(floor)) {
                    a.escapeHeading = hTry;
                    a.escapeHeadingUntil = simulationTick + 14;
                    a.fx = tx;
                    a.fy = floor;
                    a.fz = tz;
                    a.flow.heading = hTry;
                    transition(a, time, speed);
                    a.toYaw = CrowdFlow.rotate(a.fromYaw, hTry, yawTurnSpeed * a.transitionDuration);
                    SPACING.reserve(a.body, tx, tz);
                    return true;
                }
            }
        }

        // Flip committed corner turn side so next tick sweeps opposite exit without falling back to idle flow
        a.turnSide = -side;
        a.sideUntil = simulationTick + 42;
        a.escapeHeading = desiredHeading - side * 2.1;
        a.escapeHeadingUntil = simulationTick + 14;
        a.trackCount = 0;
        a.stepMotion = false;
        a.fx = a.x;
        a.fy = a.y;
        a.fz = a.z;
        return false;
    }

    private static boolean hasLookaheadClearance(CrowdData.Emitter e, Agent a, double r, double h,
                                                 double heading, double step, double lookahead) {
        double tx = a.x + Math.sin(heading) * step;
        double tz = a.z + Math.cos(heading) * step;
        double floor = probeEscapeStep(e, a, tx, tz, r, h, true);
        if (!Double.isFinite(floor)) return false;
        double px = tx + Math.sin(heading) * (lookahead - step);
        double pz = tz + Math.cos(heading) * (lookahead - step);
        return Double.isFinite(probeEscapeFloorAt(e, tx, floor, tz, px, pz, r, h));
    }

    private static double probeEscapeStep(CrowdData.Emitter e, Agent a, double tx, double tz, double r, double h, boolean checkSpacing) {
        if (checkSpacing) {
            boolean strictCombat = a.aggroUntil >= simulationTick || a.body.formation != null;
            boolean cavPartFoot = a.body.radius >= 0.55 && a.aggroUntil >= simulationTick;
            if (strictCombat && CombatTactics.blocksCombatStep(a.body, NEIGHBORS, a.x, a.z, tx - a.x, tz - a.z, cavPartFoot)) {
                return Double.NaN;
            }
            if (!strictCombat && !CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, tx - a.x, tz - a.z)) {
                return Double.NaN;
            }
        }
        if (!freeRouteActive && !PathBranches.insideTravelArea(e, tx, tz, r)
                && PathBranches.insideTravelArea(e, a.x, a.z, r)) return Double.NaN;
        double floor = traceOpeningDoors(a.x, a.y, a.z, tx, tz, r, h, e.ground, a, true);
        if (Double.isFinite(floor)) return floor;
        if (world != null && remainingQueries() <= 2) {
            double fallback = directWalkFallback(a.x, a.y, a.z, tx, tz, r, h, e);
            if (Double.isFinite(fallback)) {
                a.scratchCount = 0;
                append(a, a.x, a.y, a.z);
                append(a, tx, fallback, tz);
                return fallback;
            }
        }
        return Double.NaN;
    }

    private static double probeEscapeFloorAt(CrowdData.Emitter e, double fx, double fy, double fz,
                                             double tx, double tz, double r, double h) {
        if (!freeRouteActive && !PathBranches.insideTravelArea(e, tx, tz, r)
                && PathBranches.insideTravelArea(e, fx, fz, r)) return Double.NaN;
        double floor = trace(fx, fy, fz, tx, tz, r, h, e.ground, null, true);
        if (Double.isFinite(floor)) return floor;
        if (world != null && remainingQueries() <= 2) {
            return directWalkFallback(fx, fy, fz, tx, tz, r, h, e);
        }
        return Double.NaN;
    }

    private static double directWalkFallback(double fx, double fy, double fz, double tx, double tz,
                                             double r, double h, CrowdData.Emitter e) {
        if (world == null) return Double.NaN;
        if (InvertedZones.blocksStep(e, fx, fy, fz, tx, tz, r)) return Double.NaN;
        double climb = DiffuserData.climb(e);
        double drop = Math.max(1.0, climb);
        int bx = (int) Math.floor(tx), bz = (int) Math.floor(tz), by = (int) Math.floor(fy + 0.1);
        for (int dy = 1; dy >= -1; dy--) {
            BlockPos feet = new BlockPos(bx, by + dy, bz);
            if (!world.hasChunkAt(feet)) return Double.NaN;
            BlockPos ground = feet.below();
            var shape = world.getBlockState(ground).getCollisionShape(world, ground);
            if (shape.isEmpty()) continue;
            double floorY = ground.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
            if (floorY - fy > climb + 0.01 || fy - floorY > drop + 0.01) continue;
            if (LevelNavigation.isLeavesSupport(world, tx, floorY, tz, r)) continue;
            if (floorY > fy + 0.05 && TerrainHazards.isFenceOrWallSupport(world, tx, floorY, tz, r)) continue;
            if (TerrainHazards.jumpedOntoCeiling(world, fy, floorY, tx, tz, r, h)) continue;
            if (TerrainHazards.hasHazard(world, tx, floorY, tz, r, h)) continue;
            double mx = (fx + tx) * 0.5, mz = (fz + tz) * 0.5, hiY = Math.max(fy, floorY);
            AABB midBox = new AABB(mx - r, hiY + 0.04, mz - r, mx + r, hiY + h, mz + r);
            AABB endBox = new AABB(tx - r, floorY + 0.04, tz - r, tx + r, floorY + h, tz + r);
            if (!world.noCollision(midBox) || !world.noCollision(endBox)) continue;
            if (!CrowdBarrier.envelopes(world, midBox).isEmpty() || !CrowdBarrier.envelopes(world, endBox).isEmpty()) continue;
            if (blockedByStructures(fx, fy, fz, tx, floorY, tz, r, h)) continue;
            if ((!freeRouteActive || PathBranches.inside(e, tx, tz, r))
                    && !groundAllowed(e, tx, floorY, tz, r, false)) continue;
            return floorY;
        }
        return Double.NaN;
    }

    private static void transition(Agent a,double time,double speed){
        if (a.scratchCount < 2) {
            a.trackCount = 0;
            a.stepMotion = false;
            return;
        }
        a.trackCount = a.scratchCount;
        if (a.track == null || a.track.length < a.trackCount * 3) {
            int capacity = Math.max(4, Integer.highestOneBit(a.trackCount - 1) << 1);
            a.track = new double[capacity * 3];
            a.lengths = new double[capacity];
        }
        System.arraycopy(SWEEP, 0, a.track, 0, a.trackCount * 3);
        a.lengths[0]=0;a.stepMotion=false;double horizontal=0;
        for(int i=1;i<a.trackCount;i++){
            int k=i*3;double dx=a.track[k]-a.track[k-3],dy=a.track[k+1]-a.track[k-2],dz=a.track[k+2]-a.track[k-1];
            horizontal+=Math.hypot(dx,dz);a.lengths[i]=a.lengths[i-1]+Math.sqrt(dx*dx+dy*dy+dz*dz);a.stepMotion|=Math.abs(dy)>.001;
        }
        a.transitionStart=time;a.transitionDuration=a.stepMotion?.25:Math.max(.06,Math.min(.35,horizontal/Math.max(.1,speed)));
        a.fromYaw=a.renderYaw;double yaw=horizontal>.005?Math.atan2(a.track[(a.trackCount-1)*3]-a.track[0],a.track[(a.trackCount-1)*3+2]-a.track[2]):a.renderYaw;
        a.toYaw=CrowdFlow.rotate(a.fromYaw,yaw,3.5*a.transitionDuration);
    }
    private static final double[] REMOTE_POSITION = new double[3];

    public static double[] resolve(Minecraft mc, CrowdData.Emitter e, CrowdSampler.Ghost ghost, double x, double y, double z) {
        if (!WorldSystem.enabled || mc.level == null) return null;
        Group group = group(e);
        if (group.remote.get(ghost.idx())) {
            REMOTE_POSITION[0] = ghost.x(); REMOTE_POSITION[1] = ghost.y(); REMOTE_POSITION[2] = ghost.z();
            return REMOTE_POSITION;
        }
        Agent actor = group.agents.get(ghost.idx());
        if (actor == null || !drawable(e,actor,ghost) || isRagdolled(e, ghost.idx())) return null;
        actor.output[0] = actor.renderX;
        actor.output[1] = renderY(actor);
        actor.output[2] = actor.renderZ;
        return actor.output;
    }

    public static CrowdSampler.Ghost animated(CrowdData.Emitter emitter, CrowdSampler.Ghost original) {
        return original;
    }

    /** The legacy renderer links this method, but movement now resolves real body positions. */
    public static void separate(List<CrowdSampler.Ghost> list, double spacing, double[] outX, double[] outZ) {
        Arrays.fill(outX, 0);
        Arrays.fill(outZ, 0);
    }

    private static final Gson SPAWN_GSON = new Gson();
    private static final Map<String, SavedGroup> SAVED_SPAWNS = new HashMap<>();
    private static Path spawnStateFile;

    private static final class SavedActor {
        String spawnId;
        double sx, sz;
        int mode;
        double x, y, z, yaw;
        int wpIdx, wpDir;
    }

    private static final class SavedMember {
        int index;
        double x, y, z, yaw;
    }

    private static final class SavedTeam {
        String spawnId;
        double sx, sz;
        int mode;
        double x, y, z, yaw, routeHeading;
        int wpIdx, wpDir;
        List<SavedMember> members = new ArrayList<>();
    }

    private static final class SavedGroup {
        Map<Integer, SavedActor> actors = new HashMap<>();
        Map<Integer, SavedTeam> teams = new HashMap<>();
    }

    private static final class SavedRoot {
        Map<String, SavedGroup> groups = new HashMap<>();
    }

    private static boolean isSpawnPersistent(Group group, int index) {
        if (group.source == null || !group.source.enabled || !CrowdData.EMITTERS.contains(group.source)) return false;
        if (SpawnPoints.assignment(group.source, index) != null) return true;
        var team = assigned(group, index);
        return team != null && SpawnPoints.assignment(group.source, team.first) != null;
    }

    private static boolean keepsSpawnState(Group group) {
        if (group.source == null || !group.source.enabled || !CrowdData.EMITTERS.contains(group.source)) return false;
        return SpawnPoints.signature(group.source) != 0L;
    }

    private static boolean matchesSpawn(String spawnId, double sx, double sz, int mode, SpawnPoints.Assignment spawn) {
        return spawn != null && Objects.equals(spawnId, spawn.point().id)
                && mode == spawn.mode().ordinal()
                && Math.hypot(sx - spawn.x(), sz - spawn.z()) < 0.05;
    }

    private static SavedActor restoredActor(Group group, CrowdData.Emitter row, int index, SpawnPoints.Assignment spawn) {
        if (row == null || spawn == null) return null;
        var savedGroup = SAVED_SPAWNS.get(groupKey(row));
        if (savedGroup == null) return null;
        var saved = savedGroup.actors.get(index);
        if (saved == null || !matchesSpawn(saved.spawnId, saved.sx, saved.sz, saved.mode, spawn)) return null;
        return saved;
    }

    private static void consumeSavedActor(Group group, int index) {
        if (group.source == null) return;
        var savedGroup = SAVED_SPAWNS.get(groupKey(group.source));
        if (savedGroup != null) savedGroup.actors.remove(index);
    }

    private static SavedTeam restoredTeam(Group group, CrowdData.Emitter row, int first, SpawnPoints.Assignment spawn) {
        if (row == null || spawn == null) return null;
        var savedGroup = SAVED_SPAWNS.get(groupKey(row));
        if (savedGroup == null) return null;
        var saved = savedGroup.teams.get(first);
        if (saved == null || !matchesSpawn(saved.spawnId, saved.sx, saved.sz, saved.mode, spawn)) return null;
        return saved;
    }

    private static boolean savedTeamChunksLoaded(SavedTeam saved, double radius) {
        if (!loaded(saved.x, saved.z, radius)) return false;
        if (saved.members != null) {
            for (var member : saved.members) {
                if (!loaded(member.x, member.z, radius)) return false;
            }
        }
        return true;
    }

    private static boolean restoreSavedFormation(CrowdData.Emitter row, Group group, Formation team, int count,
                                                 boolean active, double time, double gap,
                                                 SpawnPoints.Assignment spawn, SavedTeam saved) {
        var savedGroup = SAVED_SPAWNS.get(groupKey(row));
        if (savedGroup != null) savedGroup.teams.remove(team.first);
        if (saved.members == null || saved.members.size() != count) return false;
        double radius = radius(team.seeds[0]);
        for (int i = 0; i < count; i++) {
            var member = saved.members.get(i);
            if (!loaded(member.x, member.z, radius)) return false;
        }
        var flow = PathBranches.create(row, team.first);
        if (row.isLine()) PathBranches.attach(row, flow, saved.x, saved.y, saved.z);
        team.x = saved.x;
        team.y = saved.y;
        team.z = saved.z;
        team.yaw = saved.yaw;
        team.routeHeading = saved.routeHeading;
        team.gap = gap;
        team.flow = flow;
        team.waypointIndex = Math.max(0, Math.min(spawn.waypoints().isEmpty() ? 0 : spawn.waypoints().size() - 1, saved.wpIdx));
        team.waypointDir = saved.wpDir < 0 ? -1 : 1;
        team.trail.reset(saved.x, saved.z, saved.yaw);
        team.pace = 1;
        team.columnUntil = Long.MIN_VALUE;
        team.blockedByMember = false;
        team.movingUntil = time;
        boolean mustGround = row.ground || InfoPoints.isSpawn(row);
        double[] memberY = new double[count];
        for (int i = 0; i < count; i++) {
            var member = saved.members.get(i);
            var ghost = team.seeds[i];
            double mr = radius(row, ghost), mh = height(row, ghost);
            double sy = spawnHeight(member.x, member.y, member.z, mr, mh);
            if (!Double.isFinite(sy) && mustGround) {
                sy = LevelNavigation.findGroundDown(world, row, group.groundIds, member.x, member.y + 1.0, member.z, mr, mh, 10);
            }
            if (!Double.isFinite(sy)) {
                if (mustGround) return false;
                sy = member.y;
            }
            memberY[i] = sy;
        }
        initLeft -= count;
        if (!active) passiveInitLeft--;
        for (int i = 0; i < count; i++) {
            int index = team.members[i];
            var member = saved.members.get(i);
            var ghost = team.seeds[i];
            var actor = new Agent();
            actor.owner = group;
            actor.body = formationBody(row, team, ghost);
            formationGait(actor);
            double sy = memberY[i];
            actor.x = actor.fx = member.x;
            actor.y = actor.fy = sy;
            actor.z = actor.fz = member.z;
            actor.yaw = actor.renderYaw = actor.fromYaw = actor.toYaw = member.yaw;
            actor.floating = Double.isFinite(CrowdWater.surface(world, actor.x, actor.y, actor.z));
            actor.interactionStyle = CrowdPace.Style.WALK;
            actor.flow = i == 0 ? team.flow : PathBranches.create(row, index);
            actor.finalSet = true;
            actor.across = team.slots.get(i).across() * gap;
            actor.ahead = team.slots.get(i).ahead() * gap;
            actor.trailBehind = -actor.ahead;
            actor.trailAcross = actor.across;
            actor.freeRoute = spawn.mode() == InfoPoints.SpawnMode.ROUTE && !spawn.waypoints().isEmpty();
            group.agents.put(index, actor);
            group.delayedArrivals.clear(index);
            display(actor, time);
            registerBody(actor);
        }
        return true;
    }

    private static void snapshotGroupSpawnState(Group group) {
        if (group == null || group.source == null) return;
        CrowdData.Emitter row = group.source;
        String key = groupKey(row);
        SavedGroup existing = SAVED_SPAWNS.get(key);
        var saved = new SavedGroup();
        if (existing != null) {
            saved.actors.putAll(existing.actors);
            saved.teams.putAll(existing.teams);
        }
        for (var team : group.formations) {
            var spawn = SpawnPoints.assignment(row, team.first);
            if (spawn == null || team.flow == null) continue;
            boolean complete = true;
            var members = new ArrayList<SavedMember>(team.members.length);
            for (int index : team.members) {
                var actor = group.agents.get(index);
                if (actor == null) { complete = false; break; }
                var member = new SavedMember();
                member.index = index;
                member.x = actor.renderX;
                member.y = actor.renderY;
                member.z = actor.renderZ;
                member.yaw = actor.renderYaw;
                members.add(member);
            }
            if (!complete) continue;
            var entry = new SavedTeam();
            entry.spawnId = spawn.point().id;
            entry.sx = spawn.x();
            entry.sz = spawn.z();
            entry.mode = spawn.mode().ordinal();
            entry.x = team.x;
            entry.y = team.y;
            entry.z = team.z;
            entry.yaw = team.yaw;
            entry.routeHeading = team.routeHeading;
            entry.wpIdx = team.waypointIndex;
            entry.wpDir = team.waypointDir;
            entry.members = members;
            saved.teams.put(team.first, entry);
        }
        for (var entry : group.agents.entrySet()) {
            int idx = entry.getKey();
            if (assigned(group, idx) != null) continue;
            var spawn = SpawnPoints.assignment(row, idx);
            if (spawn == null) continue;
            Agent actor = entry.getValue();
            var savedActor = new SavedActor();
            savedActor.spawnId = spawn.point().id;
            savedActor.sx = spawn.x();
            savedActor.sz = spawn.z();
            savedActor.mode = spawn.mode().ordinal();
            savedActor.x = actor.renderX;
            savedActor.y = actor.renderY;
            savedActor.z = actor.renderZ;
            savedActor.yaw = actor.renderYaw;
            savedActor.wpIdx = actor.waypointIndex;
            savedActor.wpDir = actor.waypointDir;
            saved.actors.put(idx, savedActor);
        }
        if (saved.actors.isEmpty() && saved.teams.isEmpty()) SAVED_SPAWNS.remove(key);
        else SAVED_SPAWNS.put(key, saved);
    }

    private static void ensureSpawnStateLoaded() {
        Path file = ClientCrowdStore.spawnStateFile();
        if (file == null || file.equals(spawnStateFile)) return;
        spawnStateFile = file;
        SAVED_SPAWNS.clear();
        if (!Files.exists(file)) return;
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            var root = SPAWN_GSON.fromJson(raw, SavedRoot.class);
            if (root != null && root.groups != null) SAVED_SPAWNS.putAll(root.groups);
        } catch (IOException | RuntimeException ignored) {}
    }

    static void savePersistentState() {
        for (var group : GROUPS.values()) snapshotGroupSpawnState(group);
        Path file = ClientCrowdStore.spawnStateFile();
        if (file == null) return;
        var root = new SavedRoot();
        root.groups.putAll(SAVED_SPAWNS);
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.writeString(file, SPAWN_GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException ignored) {}
    }

    private static boolean clearWaypointStanders(CrowdData.Emitter row, Agent mover, double dx, double dz, double time) {
        SHOVE_CANDIDATES.clear();
        for (var other : NEIGHBORS) {
            if (other == mover.body || !CrowdSpacing.blocksStep(mover.body, other, mover.x, mover.z, dx, dz, 1)) continue;
            if (other.formation != null) return false;
            var walker = WALKERS.get(other);
            if (walker == null || !fixedWalker(walker)) return false;
            SHOVE_CANDIDATES.add(other);
        }
        if (SHOVE_CANDIDATES.isEmpty()) return true;
        double nx = mover.x + dx, nz = mover.z + dz;
        int used = Math.min(FORMATION_SWEEP.length, Math.max(0, mover.scratchCount * 3));
        System.arraycopy(SWEEP, 0, FORMATION_SWEEP, 0, used);
        boolean shovedAll = true;
        for (var candidate : SHOVE_CANDIDATES) {
            if (!shoveWalker(row, mover, candidate, nx, nz, time)) {
                shovedAll = false;
                break;
            }
        }
        System.arraycopy(FORMATION_SWEEP, 0, SWEEP, 0, used);
        SPACING.nearby(mover.body, mover.x, mover.y, mover.z, NEIGHBORS);
        return shovedAll && CrowdSpacing.permits(mover.body, NEIGHBORS, mover.x, mover.z, dx, dz);
    }
}
