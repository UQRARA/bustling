package dev.bustling;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.minecraft.world.phys.Vec3;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * Server-authoritative virtual crowd simulation,
 * hostile mob targeting, formation retaliation, and multiplayer synchronization.
 * Pure common/server code: zero client class imports so dedicated servers load cleanly.
 */
public final class ServerCrowdCompute {
    private static final boolean DEBUG_SYNC = Boolean.getBoolean("bustling.debugSync");
    private static final float MAX_HP = 20.0f; // 10 hearts matching standard living entities
    private static final double MIN_SYNC_RANGE = 96.0;
    private static final double MAX_SYNC_RANGE = 144.0;
    private static final int MIN_ACTIVE_RADIUS = 16;
    private static final int MAX_ACTIVE_RADIUS = 144;
    private static final int DEFAULT_ACTIVE_RADIUS = 64;
    private static final double BODY_RADIUS = 0.30;
    private static final int SERVER_BASE_BUDGET = 320;
    static final int PLAYER_EXIT_TICKS = 160;
    private static final int IDLE_UNLOAD_TICKS = 600;
    private static final int MAX_DETOURS_PER_TICK = 16;
    private static final CrowdFear.Field FEAR = new CrowdFear.Field();
    private static final ResourceKey<net.minecraft.world.damagesource.DamageType> TACZ_BULLET_DAMAGE =
            ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath("tacz", "bullet"));
    private static final Map<Integer, Long> SERVER_MONSTER_HIT_CD = new HashMap<>();
    private static final Map<Integer, Set<String>> SERVER_PROJ_HITS = new HashMap<>();
    private static int witnessCursor;
    private static final CrowdSpacing SERVER_SPACING = new CrowdSpacing();
    private static final List<CrowdSpacing.Body> NEIGHBORS = new ArrayList<>();
    private static final CrowdSpacing.Traffic TRAFFIC = new CrowdSpacing.Traffic();
    private static final double[] PRESSURE = new double[2];
    private static final double[] AVOID_TURNS = {0, .25, -.25, .50, -.50, .78, -.78, 1.15, -1.15};
    private static final double[] AVOID_TURNS_LEFT = {0, -.25, .25, -.50, .50, -.78, .78, -1.15, 1.15};

    static final PermissionNode<Boolean> PERM_SERVER_COMPUTE = new PermissionNode<>(
            "bustling", "command.servercompute", PermissionTypes.BOOLEAN,
            (player, uuid, ctx) -> player != null && player.hasPermissions(2));

    private static final Map<ServerLevel,Set<BlockPos>> chairs = new IdentityHashMap<>();
    private static BehaviorRules behavior = new BehaviorRules();
    private static boolean behaviorConfigured;
    private static volatile boolean enabled;
    private static volatile int activeCalcRadius = DEFAULT_ACTIVE_RADIUS;
    private static volatile boolean ragdollsEnabled;
    private static long serverTick;
    private static final Map<ServerLevel,ServerStructures> structures = new IdentityHashMap<>();
    private static int detoursThisTick;
    private static long detourDeadline = Long.MAX_VALUE;
    private static final long DETOUR_BUDGET_NS = 4_000_000L;
    private static long detourNanosLeft = DETOUR_BUDGET_NS;
    private static int spawnProbesLeft = Integer.MAX_VALUE;
    private static long spawnDeadline = Long.MAX_VALUE;
    private static double rollingMspt = 16.0;
    private static double lastPerfScale = 1.0;
    private static long lastScaleChangeTick = Long.MIN_VALUE;
    private static int lastRequestedTotal;
    private static int lastAllocatedTotal;
    private static int lastActiveGroupCount;
    private static int lastOnlinePlayerCount;
    private static double rollingComputeMs;
    private static double lastAvgComputeMs;
    private static double lastPeakComputeMs;
    private static long lastNetBytesPerSec;
    private static int lastNetPacketsPerSec;
    private static int lastSyncActorsPerSec;
    private static long tickComputeSumNs;
    private static long tickComputePeakNs;
    private static long netBytesAccum;
    private static int netPacketsAccum;
    private static int syncActorsAccum;
    private static int metricWindowTicks;
    private static long metricWindowStartNs;
    private static final Map<UUID, Boolean> ragdollPermissions = new HashMap<>();
    private static final Map<String, ServerGroup> GROUPS = new HashMap<>();

    private static final Map<UUID, Integer> INFLUENCE = new HashMap<>();
    static void setInfluence(ServerPlayer player, int signedRadius) {
        if (!participates(player)) return;
        int radius = Math.clamp(signedRadius, -30, 30);
        UUID id = player.getUUID();
        int previous = INFLUENCE.getOrDefault(id, 0);
        if (Integer.signum(previous) != Integer.signum(radius))
            for (ServerGroup g : GROUPS.values()) g.entered.remove(id);
        if (radius == 0) INFLUENCE.remove(id);
        else INFLUENCE.put(id, radius);
    }

    private record DeathPos(double x, double y, double z) {}

    private static final class ServerActor {
        final int index;
        double x, y, z;
        float yaw;
        double heading;
        int turnSide;
        long sideUntil;
        long hurtUntil = Long.MIN_VALUE;
        long aggroUntil = Long.MIN_VALUE;
        int aggroPlayerId = -1;
        long outsideSince = -1;
        int observedId = -1;
        long checkSight;
        boolean canSee;
        int followingId = -1, interactionMode;
        double lastPlayerX, lastPlayerZ, pursuit;
        boolean retreatRunning;
        double escapeHeading = Double.NaN;
        long escapeHeadingUntil = Long.MIN_VALUE;
        double panicBias;
        long panicBiasUntil = Long.MIN_VALUE;
        long collisionCooldown = Long.MIN_VALUE;
        long recoverAt = Long.MIN_VALUE;
        float speed;
        long nextTurnTick;
        boolean formation;
        boolean idleSpawn;
        boolean needsGroundSnap;
        long nextGroundProbe;
        int period = 1;
        int spawnRetry;
        boolean allowAlternateSpawn;
        long lastStep = Long.MIN_VALUE;
        double stepSeconds;
        long nextDoorScan, nextDoorHold;
        BlockPos lastSeatCell;
        CrowdSeat.Spot seat;
        CrowdBed.BedSpot bed;
        BlockPos lastBedCell;
        long bedRetry;
        final CrowdPanic panic = new CrowdPanic();
        final CrowdExcursion away = new CrowdExcursion();
        long alertRetry;
        final PointInfluence.Visit visit = new PointInfluence.Visit();
        boolean respectAversion;
        int pointBlocked;
        void interruptRest() {
            if (bed != null) bedRetry = serverTick + 100;
            bed = null;
            seat = null;
        }
        double returnX, returnZ;
        long leaveAt, canSitAt;
        final LevelNavigation.StandingCell stand = new LevelNavigation.StandingCell();
        double fallSpeed;
        boolean falling;
        boolean floating;
        boolean hidden;
        int crowdPassSide;
        long crowdPassUntil;
        int invertedSide;
        long invertedSideUntil;
        double goalX = Double.NaN, goalZ = Double.NaN;
        long goalUntil = Long.MIN_VALUE;
        int failedDetours;
        long progressCheck;
        double progressX, progressZ, progressDistance;
        final double[] settlement = new double[4];
        final boolean[] settlementFlags = new boolean[3];
        final List<CrowdDetour.Point> detour = new ArrayList<>();
        int detourIdx;
        long detourUntil = Long.MIN_VALUE;
        long detourCooldown = Long.MIN_VALUE;
        int stuckTicks;
        int crowdWait;
        final CrowdFear fear = new CrowdFear();
        final CrowdRelief relief = new CrowdRelief();
        CrowdSpacing.Body body;
        ServerTeam team;
        ServerActor nextInBucket;
        int slotIndex;
        final PathBranches.Crossing crossing = new PathBranches.Crossing();
        int roadIdx;
        double roadProgress;
        int roadDirection = 1;
        double laneOffset;
        List<double[]> route = List.of();
        boolean routeLoop;
        int wpIdx, wpDir = 1;

        ServerActor(int index, double x, double y, double z, float yaw, boolean formation) {
            this.index = index;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = (float) Math.atan2(Math.sin(yaw), Math.cos(yaw));
            this.heading = this.yaw;
            this.formation = formation;
            this.turnSide = (index & 1) == 0 ? 1 : -1;
        }
    }

    private static final class ServerTeam {
        final int first;
        int leaderIndex;
        final int[] members;
        final List<CrowdTeams.Slot> slots;
        final double spacing;
        final FormationTrail trail = new FormationTrail();
        double x, y, z, yaw;
        final PathBranches.Crossing crossing = new PathBranches.Crossing();
        int roadIdx;
        double roadProgress;
        int roadDirection = 1;
        double laneOffset;
        List<double[]> route = List.of();
        boolean routeLoop;
        int wpIdx, wpDir = 1;
        boolean idleSpawn;
        final List<double[]> detour = new ArrayList<>();
        int detourIdx;
        long detourUntil = Long.MIN_VALUE;
        long detourCooldown = Long.MIN_VALUE;
        int stuckTicks;

        ServerTeam(int[] members, CrowdTeams.Pattern pattern, double spacing) {
            this.first = members[0];
            this.members = members;
            this.leaderIndex = first;
            this.slots = CrowdTeams.leaderSlots(pattern);
            this.spacing = spacing;
        }
    }

    private static final class ServerGroup {
        final String key;
        final String dim;
        final String id;
        CrowdData.Emitter source;
        long signature = Long.MIN_VALUE;
        int seeded;
        RoadDistribution distribution;
        List<double[]> teamOrigins = List.of();
        long boundsRevision = Long.MIN_VALUE;
        double minX, maxX, minZ, maxZ, minY, maxY, baseY;
        Set<String> groundIds = Set.of();
        final EnvironmentPopulation population = new EnvironmentPopulation();
        long populationTick = Long.MIN_VALUE;
        int requestedCount;
        int formationCount;
        int targetLimit;
        int activeLimit;
        long emptyTicks;
        final Map<UUID, Long> entered = new HashMap<>();
        final Map<UUID, CrowdSyncTracker> viewers = new HashMap<>();
        final Set<UUID> syncedPlayers = new HashSet<>();
        // Packed X/Z coordinates have strongly correlated halves along rows and diagonals.
        // Mix the whole 64-bit key and avoid boxing each of the nine lookups per walker.
        final Long2ObjectOpenHashMap<ServerActor> walkingBuckets = new Long2ObjectOpenHashMap<>();
        final Map<Integer, ServerActor> actors = new HashMap<>();
        final List<ServerTeam> teams = new ArrayList<>();
        final Map<Integer, Float> hp = new HashMap<>();
        final Map<Integer, Long> deadDay = new HashMap<>();
        final Map<Integer, DeathPos> deadSites = new HashMap<>();

        ServerGroup(String key, CrowdData.Emitter source) {
            this.key = key;
            this.dim = source.dim == null || source.dim.isBlank() ? "minecraft:overworld" : source.dim;
            this.id = source.id;
            this.source = source;
        }
    }

    private ServerCrowdCompute() {}

    static boolean isEnabled() {
        return enabled;
    }

    static int activeRadius() { return activeCalcRadius; }

    static void setActiveRadius(MinecraftServer server, int radius, CommandSourceStack source) {
        int clamped = Math.clamp(radius, MIN_ACTIVE_RADIUS, MAX_ACTIVE_RADIUS);
        activeCalcRadius = clamped;
        if (server != null) saveFlag(server, enabled);
        if (source != null) {
            source.sendSuccess(() -> Component.literal("已将服务端活跃计算半径设为 " + clamped + " 格（超出该范围的个体将冻结以节省性能）"), true);
        }
    }

    static double rollingMspt() { return rollingMspt; }
    static double perfScale() { return lastPerfScale; }
    static int requestedTotal() { return lastRequestedTotal; }
    static int allocatedTotal() { return lastAllocatedTotal; }
    static int activeGroupCount() { return lastActiveGroupCount; }
    static int onlinePlayerCount() { return lastOnlinePlayerCount; }
    static double avgComputeMs() { return lastAvgComputeMs > 0.0 ? lastAvgComputeMs : rollingComputeMs; }
    static double peakComputeMs() { return lastPeakComputeMs > 0.0 ? lastPeakComputeMs : rollingComputeMs; }
    static double netKbps() { return lastNetBytesPerSec / 1024.0; }
    static int netPacketsPerSec() { return lastNetPacketsPerSec; }
    static int syncActorsPerSec() { return lastSyncActorsPerSec; }

    private static void recordNetSend(int wireBytes, int recipients, int actorCount) {
        if (recipients <= 0 || wireBytes <= 0) return;
        netBytesAccum += (long) wireBytes * recipients;
        netPacketsAccum += recipients;
        syncActorsAccum += actorCount * recipients;
    }

    private static void recordTickPerf(MinecraftServer server, long elapsedNs) {
        double sampleMs = elapsedNs / 1_000_000.0;
        rollingComputeMs = rollingComputeMs <= 0.0 ? sampleMs : (rollingComputeMs * 0.8 + sampleMs * 0.2);
        tickComputeSumNs += elapsedNs;
        if (elapsedNs > tickComputePeakNs) tickComputePeakNs = elapsedNs;
        metricWindowTicks++;
        if (server != null) {
            lastOnlinePlayerCount = server.getPlayerList().getPlayerCount();
        }
        if (metricWindowTicks >= 20) {
            lastAvgComputeMs = (tickComputeSumNs / (double) metricWindowTicks) / 1_000_000.0;
            lastPeakComputeMs = tickComputePeakNs / 1_000_000.0;
            // A 20-tick window lasts two seconds at 10 TPS. Keep CPU in ms/t,
            // but report actual traffic per elapsed second even when ticks stall.
            long now = System.nanoTime();
            double seconds = Math.max(1, now - metricWindowStartNs) * 1e-9;
            lastNetBytesPerSec = Math.round(netBytesAccum / seconds);
            lastNetPacketsPerSec = (int) Math.round(netPacketsAccum / seconds);
            lastSyncActorsPerSec = (int) Math.round(syncActorsAccum / seconds);
            metricWindowStartNs = now;
            tickComputeSumNs = 0L;
            tickComputePeakNs = 0L;
            netBytesAccum = 0L;
            netPacketsAccum = 0;
            syncActorsAccum = 0;
            metricWindowTicks = 0;
        }
    }

    static boolean combatActive() { return enabled && ragdollsEnabled; }

    static boolean hasPermission(CommandSourceStack source) {
        if (source.hasPermission(2)) return true;
        if (source.getEntity() instanceof ServerPlayer player) {
            return Boolean.TRUE.equals(PermissionAPI.getPermission(player, PERM_SERVER_COMPUTE));
        }
        return false;
    }

    static void onPermissionNodes(PermissionGatherEvent.Nodes event) {
        event.addNodes(PERM_SERVER_COMPUTE);
    }

    static void onServerStarting(ServerStartingEvent event) {
        resetRuntime();
        if (isReplayServer(event.getServer())) {
            enabled = false;
            ragdollsEnabled = false;
            return;
        }
        enabled = loadFlag(event.getServer());
        Path profile = behaviorFile(event.getServer());
        if (Files.isRegularFile(profile)) {
            try {
                behavior = BehaviorRules.parse(Files.readString(profile));
                behaviorConfigured = true;
            } catch (IOException | IllegalArgumentException e) {
                System.err.println("[Bustling] Cannot load " + profile + ": " + e.getMessage());
                behaviorConfigured = true; // do not silently overwrite a manually edited file
            }
        }
    }

    private static boolean isBlockedNaturalSpawnType(MobSpawnType type) {
        if (type == null) return false;
        return switch (type) {
            case NATURAL, CHUNK_GENERATION, SPAWNER, STRUCTURE, PATROL, EVENT, REINFORCEMENT, TRIAL_SPAWNER -> true;
            default -> false;
        };
    }

    static void onMobSpawnPlacementCheck(MobSpawnEvent.SpawnPlacementCheck event) {
        if (!isBlockedNaturalSpawnType(event.getSpawnType())) return;
        if (event.getEntityType() == null || event.getEntityType().getCategory() != MobCategory.MONSTER) return;
        ServerLevel sl = event.getLevel() instanceof ServerLevel s ? s : event.getLevel().getLevel();
        if (sl == null) return;
        BlockPos pos = event.getPos();
        if (JurisdictionZones.blocksMobSpawnAt(ServerCrowdStore.emitters(),
                sl.dimension().location().toString(), pos.getX() + 0.5, pos.getZ() + 0.5)) {
            event.setResult(MobSpawnEvent.SpawnPlacementCheck.Result.FAIL);
        }
    }

    static void onMobSpawnPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (!isBlockedNaturalSpawnType(event.getSpawnType())) return;
        Entity ent = event.getEntity();
        if (ent == null || (ent.getType().getCategory() != MobCategory.MONSTER && !(ent instanceof Enemy))) return;
        ServerLevel sl = event.getLevel() instanceof ServerLevel s ? s : event.getLevel().getLevel();
        if (sl == null) return;
        if (JurisdictionZones.blocksMobSpawnAt(ServerCrowdStore.emitters(),
                sl.dimension().location().toString(), ent.getX(), ent.getZ())) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }

    static void onMobFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!isBlockedNaturalSpawnType(event.getSpawnType())) return;
        Entity ent = event.getEntity();
        if (ent == null || (ent.getType().getCategory() != MobCategory.MONSTER && !(ent instanceof Enemy))) return;
        ServerLevel sl = event.getLevel() instanceof ServerLevel s ? s : event.getLevel().getLevel();
        if (sl == null) return;
        if (JurisdictionZones.blocksMobSpawnAt(ServerCrowdStore.emitters(),
                sl.dimension().location().toString(), event.getX(), event.getZ())) {
            event.setSpawnCancelled(true);
        }
    }

    static void onServerStopped(ServerStoppedEvent event) {
        resetRuntime();
        enabled = false;
        ragdollsEnabled = false;
    }

    private static void resetRuntime() {
        GROUPS.clear();
        chairs.clear();
        behavior = new BehaviorRules();
        behaviorConfigured = false;
        INFLUENCE.clear();
        SERVER_MONSTER_HIT_CD.clear();
        SERVER_PROJ_HITS.clear();
        WantedTracker.SERVER.clear();
        SERVER_SPACING.clear();
        CrowdDoors.clearServer();
        CrowdWater.clear();
        CrowdGround.clear();
        CrowdBarrier.clear();
        LevelNavigation.releaseCache();
        PathBranches.clearServer();
        PointInfluence.clearServer();
        PointCoverage.clearServer();
        structures.clear();
        ragdollPermissions.clear();
        serverTick = 0;
        rollingMspt = 16.0;
        lastPerfScale = 1.0;
        lastScaleChangeTick = Long.MIN_VALUE;
        lastRequestedTotal = 0;
        lastAllocatedTotal = 0;
        lastActiveGroupCount = 0;
        lastOnlinePlayerCount = 0;
        resetMetrics();
    }

    private static void resetMetrics() {
        metricWindowStartNs = 0;
        rollingComputeMs = 0.0;
        lastAvgComputeMs = 0.0;
        lastPeakComputeMs = 0.0;
        lastNetBytesPerSec = 0L;
        lastNetPacketsPerSec = 0;
        lastSyncActorsPerSec = 0;
        tickComputeSumNs = 0L;
        tickComputePeakNs = 0L;
        netBytesAccum = 0L;
        netPacketsAccum = 0;
        syncActorsAccum = 0;
        metricWindowTicks = 0;
    }

    private static Path behaviorFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data/bustling-behavior.properties");
    }

    private static void sendBehavior(ServerPlayer player) {
        if (enabled && participates(player) && player.connection.hasChannel(LayoutPayloads.BehaviorState.TYPE)
                && player.connection.hasChannel(LayoutPayloads.BehaviorEdit.TYPE)) {
            var packet = new LayoutPayloads.BehaviorState(!behaviorConfigured, behavior.encode());
            PacketDistributor.sendToPlayer(player, packet);
            recordNetSend(CrowdWireSize.behaviorWireBytes(packet), 1, 0);
        }
    }

    static void editBehavior(ServerPlayer sender, LayoutPayloads.BehaviorEdit edit) {
        if (!enabled || !participates(sender) || !hasPermission(sender.createCommandSourceStack())
                && !sender.server.isSingleplayerOwner(sender.getGameProfile())) return;
        if (edit.initial() && behaviorConfigured) { sendBehavior(sender); return; }
        try {
            var next = BehaviorRules.parse(edit.rules());
            if (behaviorConfigured && next.encode().equals(behavior.encode())) return;
            Path file = behaviorFile(sender.server);
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, next.encode(), StandardCharsets.UTF_8);
            Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            behavior = next;
            behaviorConfigured = true;
            for (var player : sender.server.getPlayerList().getPlayers()) sendBehavior(player);
        } catch (IOException | IllegalArgumentException ex) {
            System.err.println("[Bustling] Cannot update behavior rules: " + ex.getMessage());
            if (behaviorConfigured) sendBehavior(sender);
        }
    }

    private static Path flagFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data/bustling-servercompute.txt");
    }

    static boolean isReplayServer(MinecraftServer server) {
        return server != null && "com.moulberry.flashback.playback.ReplayServer".equals(server.getClass().getName());
    }

    static boolean localWorld(MinecraftServer server) {
        return server != null && !server.isDedicatedServer() && !server.isPublished() && !isReplayServer(server);
    }

    private static boolean loadFlag(MinecraftServer server) {
        activeCalcRadius = DEFAULT_ACTIVE_RADIUS;
        ragdollsEnabled = false;
        try {
            Path p = flagFile(server);
            if (!Files.isRegularFile(p)) return false;
            String raw = Files.readString(p, StandardCharsets.UTF_8);
            for (String line : raw.split("\\R")) {
                String t = line.trim();
                if (t.startsWith("radius=")) {
                    try {
                        activeCalcRadius = Math.clamp(Integer.parseInt(t.substring("radius=".length()).trim()),
                                MIN_ACTIVE_RADIUS, MAX_ACTIVE_RADIUS);
                    } catch (NumberFormatException ignored) {}
                }
            }
            boolean sync = !localWorld(server) && raw.lines().anyMatch(line -> line.trim().equals("enabled=true"));
            ragdollsEnabled = sync && raw.lines().anyMatch(line -> line.trim().equals("ragdolls=true"));
            return sync;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static void saveFlag(MinecraftServer server, boolean val) {
        try {
            Path p = flagFile(server);
            Files.createDirectories(p.getParent());
            Files.writeString(p, "enabled=" + val + "\nragdolls=" + (val && ragdollsEnabled) + "\nradius=" + activeCalcRadius + "\n", StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {}
    }

    static void handleClientRagdollToggle(ServerPlayer sender, boolean next) {
        if (!combatPeer(sender)) return;
        MinecraftServer server = sender.getServer();
        if (server == null) return;
        if (!hasPermission(sender.createCommandSourceStack()) && !server.isSingleplayerOwner(sender.getGameProfile())
                || !enabled || !sender.connection.hasChannel(LayoutPayloads.RagdollState.TYPE)) {
            sendRagdollState(sender);
            return;
        }
        setRagdollMode(server, next);
    }

    static void setRagdollMode(MinecraftServer server, boolean next) {
        ragdollsEnabled = enabled && next;
        if (!ragdollsEnabled) {
            SERVER_SPACING.clear();
            SERVER_MONSTER_HIT_CD.clear();
            SERVER_PROJ_HITS.clear();
            WantedTracker.SERVER.clear();
            for (ServerGroup g : GROUPS.values()) {
                g.hp.clear(); g.deadDay.clear(); g.deadSites.clear(); g.viewers.clear();
                for (ServerActor actor : g.actors.values()) {
                    actor.hurtUntil = actor.aggroUntil = actor.collisionCooldown = actor.recoverAt = Long.MIN_VALUE;
                    actor.aggroPlayerId = -1;
                    actor.body = null;
                }
            }
        }
        saveFlag(server, enabled);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) sendRagdollState(player);
    }

    private static void sendRagdollState(ServerPlayer player) {
        sendRagdollState(player, false);
    }

    private static void sendRagdollState(ServerPlayer player, boolean permissionChangesOnly) {
        if (combatPeer(player)) {
            boolean allowed = hasPermission(player.createCommandSourceStack()) || player.server.isSingleplayerOwner(player.getGameProfile());
            Boolean previous = ragdollPermissions.put(player.getUUID(), allowed);
            if (permissionChangesOnly && previous != null && previous == allowed) return;
            PacketDistributor.sendToPlayer(player, new LayoutPayloads.RagdollState(combatActive(), allowed));
            sendBehavior(player);
        }
    }

    static void setEnabled(MinecraftServer server, boolean next, CommandSourceStack source) {
        if (server == null) return;
        if (next && localWorld(server)) {
            source.sendFailure(Component.translatable("bustling.world.server_compute_local"));
            return;
        }
        if (!next && enabled) {
            notifyAllUnload(server);
        }
        if (enabled != next) resetMetrics();
        enabled = next;
        if (!next) {
            ragdollsEnabled = false;
            GROUPS.clear();
            INFLUENCE.clear();
            SERVER_SPACING.clear();
            SERVER_MONSTER_HIT_CD.clear();
            SERVER_PROJ_HITS.clear();
            WantedTracker.SERVER.clear();
            lastRequestedTotal = 0;
            lastAllocatedTotal = 0;
            lastActiveGroupCount = 0;
        }
        saveFlag(server, next);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (connected(p) && p.connection.hasChannel(LayoutPayloads.ServerComputeState.TYPE)) {
                PacketDistributor.sendToPlayer(p, new LayoutPayloads.ServerComputeState(next && p.connection.hasChannel(LayoutPayloads.CrowdComputeSync.TYPE)));
                sendRagdollState(p);
            }
        }
        source.sendSuccess(() -> Component.translatable(
                next ? "bustling.server_compute.enabled" : "bustling.server_compute.disabled"), true);
    }

    static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (isReplayServer(player.getServer())) return;
        if (connected(player) && player.connection.hasChannel(LayoutPayloads.ServerComputeState.TYPE)) {
            PacketDistributor.sendToPlayer(player, new LayoutPayloads.ServerComputeState(enabled && player.connection.hasChannel(LayoutPayloads.CrowdComputeSync.TYPE)));
            sendRagdollState(player);
        }
        if (enabled && participates(player)) {
            MinecraftServer server = player.getServer();
            if (server != null) syncToPlayer(server, player);
        }
    }

    private static double syncRange(MinecraftServer server) {
        double r = activeCalcRadius + 16.0;
        if (server == null) return Math.clamp(Math.max(112.0, r), MIN_SYNC_RANGE, 160.0);
        int viewChunks = server.getPlayerList().getViewDistance();
        double base = Math.clamp(viewChunks * 16.0 - 16.0, MIN_SYNC_RANGE, MAX_SYNC_RANGE);
        return Math.clamp(Math.max(base, r), MIN_SYNC_RANGE, 160.0);
    }

    private static void updatePerfScale(MinecraftServer server) {
        if (server == null || (serverTick % 10L) != 1L) return;
        double sampleMspt = server.getAverageTickTimeNanos() / 1_000_000.0;
        if (!Double.isFinite(sampleMspt) || sampleMspt <= 0.1) sampleMspt = 16.0;
        rollingMspt = rollingMspt * 0.7 + sampleMspt * 0.3;
        double targetScale;
        if (rollingMspt <= 28.0) {
            targetScale = 1.0;
        } else if (rollingMspt <= 46.0) {
            targetScale = 1.0 - ((rollingMspt - 28.0) / 18.0) * 0.50;
        } else {
            targetScale = Math.max(0.25, 0.50 - ((rollingMspt - 46.0) / 30.0) * 0.25);
        }
        targetScale = Math.clamp(targetScale, 0.25, 1.0);
        // Apply deadband + hold cooldown so transient MSPT spikes never flicker activeLimit in front of players
        boolean cooldownElapsed = lastScaleChangeTick == Long.MIN_VALUE || serverTick - lastScaleChangeTick >= 60L;
        boolean recoverFull = targetScale >= 0.999 && lastPerfScale < 1.0 && rollingMspt <= 24.0;
        if (recoverFull || (Math.abs(targetScale - lastPerfScale) >= 0.08 && cooldownElapsed)) {
            lastPerfScale = targetScale;
            lastScaleChangeTick = serverTick;
        }
    }

    private static void sendUnloadToPlayers(MinecraftServer server, ServerGroup g, Collection<UUID> playerIds, long worldDay) {
        if (server == null || playerIds.isEmpty()) return;
        var empty = new LayoutPayloads.CrowdComputeSync(g.dim, g.id, 0, worldDay, true, List.of(), List.of());
        int sent = 0;
        for (UUID uid : playerIds) {
            g.viewers.remove(uid);
            ServerPlayer sp = server.getPlayerList().getPlayer(uid);
            if (participates(sp)) {
                PacketDistributor.sendToPlayer(sp, empty);
                sent++;
            }
        }
        recordNetSend(CrowdWireSize.syncPacketWireBytes(empty), sent, 0);
    }

    private static void notifyAllUnload(MinecraftServer server) {
        if (server == null || GROUPS.isEmpty()) return;
        for (ServerGroup g : GROUPS.values()) {
            if (!g.syncedPlayers.isEmpty()) {
                sendUnloadToPlayers(server, g, new ArrayList<>(g.syncedPlayers), 0L);
                g.syncedPlayers.clear();
            }
        }
    }

    static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        WantedTracker.SERVER.clearTarget(player.getId());
        UUID uid = player.getUUID();
        ragdollPermissions.remove(uid);
        INFLUENCE.remove(uid);
        for (ServerGroup g : GROUPS.values()) {
            g.entered.remove(uid);
            g.syncedPlayers.remove(uid);
            g.viewers.remove(uid);
        }
    }

    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null || isReplayServer(server)) return;
        if (!enabled) {
            if (CrowdDoors.hasPendingServerDoors()) closePendingDoors(server);
            return;
        }

        if ((serverTick & 15L) == 0L) {
            WantedTracker.SERVER.prune(serverTick);
            if (SERVER_PROJ_HITS.size() > 128) SERVER_PROJ_HITS.clear();
        }
        if (combatActive() && (serverTick % 5L) == 0L) {
            sampleServerWantedSight(server);
        }
        long tickStartNs = System.nanoTime();
        if (metricWindowStartNs == 0)
            metricWindowStartNs = tickStartNs - server.tickRateManager().nanosecondsPerTick();
        try {
        serverTick++;
        if (serverTick % 20 == 0) {
            for (var player : server.getPlayerList().getPlayers()) sendRagdollState(player, true);
        }
        detoursThisTick = 0;
        detourDeadline = tickStartNs + 12_000_000L;
        detourNanosLeft = DETOUR_BUDGET_NS;
        spawnDeadline = tickStartNs + 3_000_000L;
        spawnProbesLeft = 16;
        double dt = 0.05;
        updatePerfScale(server);
        double range = syncRange(server);

        List<CrowdData.Emitter> rows = ServerCrowdStore.emitters();
        Set<String> activeKeys = new HashSet<>();
        Map<String, List<InvertedZones.Zone>> zonesByDim = new HashMap<>();
        List<ServerGroup> activeNearbyGroups = new ArrayList<>();
        Map<ServerGroup, ServerLevel> groupLevels = new IdentityHashMap<>();
        Map<ServerGroup, List<ServerPlayer>> groupPlayers = new IdentityHashMap<>();

        // Resolve the negotiated channels once per online player, not per layout or actor.
        // Use current connections rather than UUIDs: the same account can rejoin without the mod.
        Map<ServerLevel, List<ServerPlayer>> participants = new IdentityHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (participates(player)) {
                participants.computeIfAbsent(player.serverLevel(), k -> new ArrayList<>()).add(player);
            }
        }
        PathBranches.enterServerScope(rows, ServerCrowdStore.revision());
        try {
            PointInfluence.refresh(null, ServerCrowdStore.revision());
            for (CrowdData.Emitter row : rows) {
                if (row == null || !row.enabled || NodeGeometry.inverted(row) || NodeGeometry.openBoundary(row)
                        || (InfoPoints.isPoint(row) && !JurisdictionZones.isIndependentSpawnPoint(rows, row))
                        || JurisdictionZones.isJurisdiction(row)) continue;
                if (PathBranches.owner(row) != row) continue; // Branch roads are simulated under their root network
                int requested = serverCount(row);
                if (requested <= 0) continue;
                String dim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
                ResourceLocation dimLoc = ResourceLocation.tryParse(dim);
                if (dimLoc == null) continue;
                ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimLoc));
                if (level == null) continue;

                String key = dim + ":" + row.id;
                activeKeys.add(key);
                ServerGroup group = GROUPS.computeIfAbsent(key, k -> new ServerGroup(k, row));
                if (group.source != row || group.boundsRevision != ServerCrowdStore.revision()) {
                    group.boundsRevision = ServerCrowdStore.revision();
                    group.groundIds = LevelNavigation.groundIds(row);
                    refreshBounds(group, row);
                }
                group.source = row;
                group.requestedCount = requested;
                group.formationCount = Math.min(requested, serverFormationCount(row));

                List<ServerPlayer> nearbyPlayers = nearbyParticipants(
                        participants.getOrDefault(level, List.of()), group, range);
                if (nearbyPlayers.isEmpty()) {
                    if (group.emptyTicks == 0) {
                        group.entered.clear();
                        for (ServerActor a : group.actors.values()) {
                            if (a.aggroPlayerId >= 0) checkAggro(level, group, a);
                        }
                    }
                    if (!group.syncedPlayers.isEmpty()) {
                        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
                        sendUnloadToPlayers(server, group, new ArrayList<>(group.syncedPlayers), worldDay);
                        group.syncedPlayers.clear();
                    }
                    group.activeLimit = 0;
                    group.emptyTicks++;
                    if (group.emptyTicks >= IDLE_UNLOAD_TICKS && !group.actors.isEmpty()) {
                        group.actors.clear();
                        group.walkingBuckets.clear();
                        group.teams.clear();
                        group.signature = Long.MIN_VALUE;
                        group.seeded = 0;
                        group.teamOrigins = List.of();
                    }
                    continue;
                }

                // Notify any specific players who walked out of syncRange while other players stayed nearby
                if (!group.syncedPlayers.isEmpty()) {
                    Set<UUID> currentIds = new HashSet<>(nearbyPlayers.size());
                    for (ServerPlayer sp : nearbyPlayers) currentIds.add(sp.getUUID());
                    List<UUID> departed = new ArrayList<>();
                    for (UUID prev : group.syncedPlayers) {
                        if (!currentIds.contains(prev)) departed.add(prev);
                    }
                    if (!departed.isEmpty()) {
                        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
                        sendUnloadToPlayers(server, group, departed, worldDay);
                        group.syncedPlayers.removeAll(departed);
                    }
                }

                group.emptyTicks = 0;
                group.requestedCount = environmentalCount(level, group, requested, nearbyPlayers.getFirst());
                activeNearbyGroups.add(group);
                groupLevels.put(group, level);
                groupPlayers.put(group, nearbyPlayers);
            }

            structures.keySet().removeIf(level -> !groupLevels.containsValue(level));
            for (var level : new HashSet<>(groupLevels.values()))
                structures.computeIfAbsent(level, k -> new ServerStructures()).begin(level, serverTick, range, participants.get(level));
            allocateServerBudgets(activeNearbyGroups);
            chairs.clear();
            for (var group : activeNearbyGroups) {
                var occupied = chairs.computeIfAbsent(groupLevels.get(group), k -> new HashSet<>());
                for (var a : group.actors.values()) {
                    if (a.index >= group.activeLimit || group.deadDay.containsKey(a.index)) continue;
                    if (a.seat != null) occupied.add(a.seat.block());
                    if (a.bed != null) { occupied.add(a.bed.head()); occupied.add(a.bed.foot()); }
                }
            }

            int activationSlots = rollingComputeMs > 12 ? 1 : 4;
            for (ServerGroup group : activeNearbyGroups) {
                CrowdData.Emitter row = group.source;
                ServerLevel level = groupLevels.get(group);
                List<ServerPlayer> nearbyPlayers = groupPlayers.get(group);
                List<InvertedZones.Zone> zones = zonesByDim.computeIfAbsent(group.dim, d -> InvertedZones.buildZones(d, rows));
                List<CrowdData.Emitter> roads = PathBranches.roads(row);
                long sig = computeSignature(row, serverCount(row), roads, zones);
                if (group.signature != sig) {
                    group.viewers.clear();
                    group.actors.clear();
                    group.teams.clear();
                    group.teamOrigins = List.of();
                    group.seeded = 0;
                    group.activeLimit = 0;
                    group.signature = sig;
                    group.distribution = row.isLine() ? new RoadDistribution(roads) : null;
                }
                int target = group.targetLimit;
                if (target < group.activeLimit) for (int i = target; i < group.activeLimit; i++) {
                    ServerActor retiring = group.actors.get(i);
                    if (retiring != null) retiring.interruptRest();
                }
                group.activeLimit = Math.min(group.activeLimit, target);
                int groupBatch = group.seeded < 12 ? 1 : 2;
                int wake = Math.min(target - group.activeLimit, Math.min(groupBatch, activationSlots));
                group.activeLimit += wake;
                activationSlots -= wake;
                int activeLimit = group.activeLimit;
                if (activeLimit > group.seeded) {
                    seedActors(level, group, row, roads, zones, group.seeded, activeLimit);
                    group.seeded = activeLimit;
                }
                long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
                expireOldDeaths(group, worldDay);
                if (activeLimit > 0) {
                    stepGroup(level, group, roads, zones, worldDay, dt, nearbyPlayers, activeLimit);
                    if (combatActive()) stepHostileMobsForGroup(level, group, zones, worldDay, nearbyPlayers);
                }
                if (enabled) {
                    broadcastGroup(nearbyPlayers, group, activeLimit, worldDay);
                    for (ServerPlayer sp : nearbyPlayers) {
                        group.syncedPlayers.add(sp.getUUID());
                    }
                }
            }
            if (CrowdDoors.hasPendingServerDoors()) closePendingDoors(server);
        } finally {
            PathBranches.exitServerScope();
        }

        GROUPS.entrySet().removeIf(entry -> {
            if (!activeKeys.contains(entry.getKey())) {
                ServerGroup g = entry.getValue();
                if (!g.syncedPlayers.isEmpty()) {
                    sendUnloadToPlayers(server, g, new ArrayList<>(g.syncedPlayers), 0L);
                    g.syncedPlayers.clear();
                }
                return true;
            }
            return false;
        });
        } finally {
            recordTickPerf(server, System.nanoTime() - tickStartNs);
        }
    }

    /** Computes server-enforced crowd counts weighted by server MSPT performance across active nearby groups. */
    private static void allocateServerBudgets(List<ServerGroup> activeGroups) {
        lastActiveGroupCount = activeGroups.size();
        if (activeGroups.isEmpty()) {
            lastRequestedTotal = 0;
            lastAllocatedTotal = 0;
            return;
        }
        long totalRequested = 0;
        long totalFormations = 0;
        for (ServerGroup g : activeGroups) {
            totalRequested += g.requestedCount;
            totalFormations += g.formationCount;
        }
        lastRequestedTotal = (int)Math.min(Integer.MAX_VALUE, totalRequested);
        long perfWeighted = Math.max(activeGroups.size(), Math.round(totalRequested * lastPerfScale));
        int serverCap = Math.max(30, (int) Math.round(SERVER_BASE_BUDGET * lastPerfScale));
        int budget = (int)Math.min(totalRequested, Math.min(perfWeighted, serverCap));

        if (budget >= totalRequested) {
            for (ServerGroup g : activeGroups) {
                g.targetLimit = g.requestedCount;
            }
            lastAllocatedTotal = (int)totalRequested;
            return;
        }

        for (ServerGroup g : activeGroups) g.targetLimit = 0;
        long reserved = Math.min(budget, totalFormations);
        distributeBudget(activeGroups, reserved, totalFormations, true);
        distributeBudget(activeGroups, budget - reserved, totalRequested - totalFormations, false);
        lastAllocatedTotal = budget;
    }

    private static void distributeBudget(List<ServerGroup> groups, long budget, long total, boolean formation) {
        if (budget == 0) return;
        int unrepresented = 0;
        for (ServerGroup g : groups) {
            int weight = formation ? g.formationCount : g.requestedCount - g.formationCount;
            if (weight > 0 && g.targetLimit == 0) unrepresented++;
        }
        boolean guaranteeOne = budget >= unrepresented;
        if (guaranteeOne) {
            budget -= unrepresented;
            total -= unrepresented;
        }
        long remainder = 0;
        for (ServerGroup g : groups) {
            int weight = formation ? g.formationCount : g.requestedCount - g.formationCount;
            if (weight == 0) continue;
            if (guaranteeOne && g.targetLimit == 0) {
                g.targetLimit++;
                weight--;
            }
            if (budget > 0) {
                remainder += weight * budget;
                g.targetLimit += (int)(remainder / total);
                remainder %= total;
            }
        }
    }

    private static int environmentalCount(ServerLevel level, ServerGroup g, int baseline, ServerPlayer fallback) {
        if (g.populationTick == Long.MIN_VALUE || serverTick - g.populationTick >= 5) {
            BlockPos center = BlockPos.containing((g.minX + g.maxX) * .5, g.baseY, (g.minZ + g.maxZ) * .5);
            double target = behavior.target(level, level.hasChunkAt(center) ? center : fallback.blockPosition());
            if (g.populationTick == Long.MIN_VALUE) g.population.reset(target);
            else g.population.advance(target, serverTick - g.populationTick);
            g.populationTick = serverTick;
        }
        return g.formationCount + (int)Math.round((baseline - g.formationCount) * g.population.ratio());
    }

    private static int serverCount(CrowdData.Emitter row) {
        if (DiffuserData.isDiffuser(row)) {
            return JurisdictionZones.governedCount(ServerCrowdStore.emitters(), row, Math.max(0, row.count));
        }
        return CrowdRoster.requested(row);
    }

    private static int serverFormationCount(CrowdData.Emitter row) {
        return CrowdRoster.formationCount(row);
    }

    private static boolean hasYsmMobs(CrowdData.Emitter row) {
        if (row.mobs == null) return false;
        for (var m : row.mobs) {
            if (m != null && m.id != null && m.id.startsWith("ysm:")) return true;
        }
        return false;
    }

    // Fake players have a listener but no Netty channel to query for optional payloads.
    private static boolean connected(ServerPlayer player) {
        return player != null && player.connection != null && player.connection.getConnection().isConnected();
    }

    private static boolean participates(ServerPlayer player) {
        return connected(player)
                && player.connection.hasChannel(LayoutPayloads.ServerComputeState.TYPE)
                && player.connection.hasChannel(LayoutPayloads.CrowdComputeSync.TYPE);
    }

    private static boolean combatPeer(ServerPlayer player) {
        return participates(player)
                && player.connection.hasChannel(LayoutPayloads.RagdollState.TYPE)
                && player.connection.hasChannel(LayoutPayloads.CrowdHitBroadcast.TYPE);
    }

    // Mob projectiles created specifically by crowd combat can outlive the group or its viewers.
    // Leave ordinary vanilla projectiles and damage events alone.
    private static final String CROWD_SHOT = "bustling:crowd_shot";

    static void onCrowdProjectileImpact(ProjectileImpactEvent event) {
        if (event.getRayTraceResult() instanceof EntityHitResult hit
                && hit.getEntity() instanceof ServerPlayer player
                && event.getProjectile() instanceof Arrow arrow
                && arrow.getPersistentData().getBoolean(CROWD_SHOT)
                && (!combatActive() || !combatPeer(player))) {
            event.setCanceled(true);
            arrow.discard();
        }
    }

    private static List<ServerPlayer> findNearbyPlayers(ServerLevel level, ServerGroup group, double range) {
        return nearbyParticipants(level.players().stream().filter(ServerCrowdCompute::participates).toList(), group, range);
    }

    private static List<ServerPlayer> nearbyParticipants(List<ServerPlayer> viewers, ServerGroup group, double range) {
        if (viewers.isEmpty()) return List.of();
        List<ServerPlayer> list = new ArrayList<>();
        double rSq = range * range;
        for (ServerPlayer sp : viewers) {
            double cx = Math.clamp(sp.getX(), group.minX, group.maxX);
            double cz = Math.clamp(sp.getZ(), group.minZ, group.maxZ);
            double dx = sp.getX() - cx, dz = sp.getZ() - cz;
            if (dx * dx + dz * dz <= rSq) list.add(sp);
        }
        return list;
    }

    private static void refreshBounds(ServerGroup g, CrowdData.Emitter row) {
        if (DiffuserData.isDiffuser(row) && row.a != null && row.a.length >= 3) {
            double r = Math.max(2.0, row.diffuserRadius);
            g.minX = row.a[0] - r; g.maxX = row.a[0] + r;
            g.minZ = row.a[2] - r; g.maxZ = row.a[2] + r;
            g.minY = g.maxY = g.baseY = row.a[1];
            return;
        }
        if (InfoPoints.isSpawn(row) && row.a != null && row.a.length >= 3) {
            double[] b = JurisdictionZones.freeSpawnBounds(ServerCrowdStore.emitters(), row);
            g.minX = b[0]; g.minZ = b[1]; g.maxX = b[2]; g.maxZ = b[3];
            g.minY = g.maxY = g.baseY = row.a[1];
            return;
        }
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        double sumY = 0;
        int n = 0;
        List<double[]> pts = row.isLine() ? row.path : row.polygon;
        if (pts != null) {
            for (double[] p : pts) {
                if (p == null || p.length < 3) continue;
                minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
                minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
                minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
                sumY += p[1]; n++;
            }
        }
        if (row.isLine()) {
            for (CrowdData.Emitter road : PathBranches.roads(row)) {
                if (road == row || road.path == null) continue;
                for (double[] p : road.path) {
                    if (p == null || p.length < 3) continue;
                    minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
                    minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
                    minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
                    sumY += p[1]; n++;
                }
            }
        }
        if (row.a != null && row.a.length >= 3) {
            minX = Math.min(minX, row.a[0]); maxX = Math.max(maxX, row.a[0]);
            minY = Math.min(minY, row.a[1]); maxY = Math.max(maxY, row.a[1]);
            minZ = Math.min(minZ, row.a[2]); maxZ = Math.max(maxZ, row.a[2]);
            sumY += row.a[1]; n++;
        }
        if (row.b != null && row.b.length >= 3) {
            minX = Math.min(minX, row.b[0]); maxX = Math.max(maxX, row.b[0]);
            minY = Math.min(minY, row.b[1]); maxY = Math.max(maxY, row.b[1]);
            minZ = Math.min(minZ, row.b[2]); maxZ = Math.max(maxZ, row.b[2]);
            sumY += row.b[1]; n++;
        }
        g.minX = Double.isFinite(minX) ? minX : 0;
        g.maxX = Double.isFinite(maxX) ? maxX : 0;
        g.minZ = Double.isFinite(minZ) ? minZ : 0;
        g.maxZ = Double.isFinite(maxZ) ? maxZ : 0;
        g.baseY = n > 0 ? sumY / n : 64.0;
        g.minY = Double.isFinite(minY) ? minY : g.baseY;
        g.maxY = Double.isFinite(maxY) ? maxY : g.baseY;
    }

    private static long computeSignature(CrowdData.Emitter row, int count, List<CrowdData.Emitter> roads,
                                         List<InvertedZones.Zone> zones) {
        long h = count * 31L + (row.isLine() ? 1 : 2);
        h = h * 31L + (row.enabled ? 1L : 0L);
        h = h * 31L + Boolean.hashCode(Boolean.TRUE.equals(row.openBoundary));
        h = h * 31L + Boolean.hashCode(Boolean.TRUE.equals(row.inverted));
        h = h * 31L + Double.doubleToLongBits(row.width);
        h = h * 31L + Double.doubleToLongBits(row.spacing);
        h = h * 31L + Double.doubleToLongBits(row.speed);
        h = h * 31L + Objects.hashCode(row.speedMin) * 11L + Objects.hashCode(row.speedMax);
        h = h * 31L + row.density;
        h = h * 31L + Boolean.hashCode(row.ground);
        h = h * 31L + row.groundMode;
        h = h * 31L + Objects.hashCode(row.groundBlocks);
        h = h * 31L + Double.doubleToLongBits(row.size);
        h = h * 31L + Double.doubleToLongBits(DiffuserData.climb(row));
        h = h * 31L + Objects.hashCode(row.appearance);
        h = h * 31L + Objects.hashCode(row.spawnTarget) + Objects.hashCode(row.spawnMode) + Objects.hashCode(row.spawnCount);
        h = h * 31L + Objects.hashCode(row.waypointChain) + Objects.hashCode(row.waypointOrder) + Objects.hashCode(row.waypointClosed);
        if (row.a != null) h = h * 31L + Arrays.hashCode(row.a);
        if (row.b != null) h = h * 31L + Arrays.hashCode(row.b);
        if (row.path != null) for (double[] p : row.path) h = h * 31L + Arrays.hashCode(p);
        if (row.polygon != null) for (double[] p : row.polygon) h = h * 31L + Arrays.hashCode(p);
        if (row.mobs != null) {
            for (var m : row.mobs) {
                if (m == null) continue;
                h = h * 31L + Objects.hashCode(m.id) * 13L + Objects.hashCode(m.entryId)
                        + Double.doubleToLongBits(m.weight) + Objects.hashCode(m.nbt);
            }
        }
        if (row.teams != null) {
            for (var t : row.teams) {
                if (t == null) continue;
                h = h * 31L + Objects.hashCode(t.id()) + Objects.hashCode(t.mode()) * 7L
                        + t.members() * 17L + t.copiesCount() * 29L + Objects.hashCode(t.spacing())
                        + Objects.hashCode(t.objects());
            }
        }
        for (var road : roads) {
            h = h * 31L + Objects.hash(road.pathJunctions, road.branchAt, road.branchEndAt, road.nodeRadii);
            h = h * 31L + Objects.hashCode(road.id) + road.count * 19L + (road.enabled ? 3L : 5L);
            if (road.path != null) for (double[] p : road.path) h = h * 31L + Arrays.hashCode(p);
        }
        if (zones != null) {
            for (var z : zones) {
                h = h * 31L + Objects.hashCode(z.row != null ? z.row.id : "")
                        + Double.doubleToLongBits(z.minX) + Double.doubleToLongBits(z.maxX)
                        + Double.doubleToLongBits(z.minZ) + Double.doubleToLongBits(z.maxZ)
                        + Double.doubleToLongBits(z.minY) + Double.doubleToLongBits(z.maxY);
            }
        }
        h = h * 31L + SpawnPoints.signature(row);
        return h;
    }

    /** Finds a clear ground floor within region [minY-1, maxY+1], spiraling to adjacent ground if seed hits a tree/wall. */
    private static double[] findSpawnGroundSpot(ServerLevel level, ServerGroup g, CrowdData.Emitter row,
                                                List<InvertedZones.Zone> zones, int idx,
                                                double x, double refY, double z,
                                                double radius, double height, int retry) {
        if (spawnProbesLeft <= 0 || spawnProbesLeft < 16 && System.nanoTime() >= spawnDeadline) return null;
        spawnProbesLeft--;
        double y = LevelNavigation.spawnFloor(level, row, zones, g.groundIds,
                x, refY, z, radius, height);
        if (Double.isFinite(y) && !structureBlocks(level,row,x,y,z,radius,height,0,0,0)) return new double[]{x, y, z};
        if (!LevelNavigation.loaded(level, x, z, radius)) return null;

        double increment = Math.max(0.55, radius * 1.8);
        double phase = idx * 2.3999632297;
        // Rotate through the 40 surrounding candidates across retries instead of probing them all at login.
        for (int offset = 0; offset < 4 && spawnProbesLeft > 0 && System.nanoTime() < spawnDeadline; offset++) {
            int candidate = Math.floorMod(retry * 4 + offset, 40);
            int ring = 1 + candidate / 8;
            double angle = phase + (candidate % 8) * Math.PI * .25;
            double tx = x + Math.cos(angle) * ring * increment;
            double tz = z + Math.sin(angle) * ring * increment;
            if (!PathBranches.insideTravelArea(row, tx, tz, radius)) continue;
            double localRef = (row.isLine() || InfoPoints.isSpawn(row)) ? refY : LayoutSurface.height(row, tx, tz);
            if (!Double.isFinite(localRef)) localRef = refY;
            spawnProbesLeft--;
            double ty = LevelNavigation.spawnFloor(level, row, zones, g.groundIds,
                    tx, localRef, tz, radius, height);
            if (!Double.isFinite(ty) && retry >= 2 && (row.ground || InfoPoints.isSpawn(row))) {
                ty = LevelNavigation.findGroundDown(level, row, g.groundIds, tx, localRef + 2.0, tz, radius, height, 12);
            }
            if (Double.isFinite(ty) && !structureBlocks(level,row,tx,ty,tz,radius,height,0,0,0)) return new double[]{tx, ty, tz};
        }
        if (retry >= 1 && (row.ground || InfoPoints.isSpawn(row))) {
            double down = LevelNavigation.findGroundDown(level, row, g.groundIds, x, refY + 2.0, z, radius, height, 12);
            if (Double.isFinite(down) && !structureBlocks(level,row,x,down,z,radius,height,0,0,0)
                    && (zones == null || !InvertedZones.blocksMovement(zones, row, x, down, z, radius))) {
                return new double[]{x, down, z};
            }
        }
        return null;
    }

    private static ServerActor initServerActor(ServerLevel level, ServerGroup g, CrowdData.Emitter row,
                                             List<InvertedZones.Zone> zones, int idx,
                                             double ax, double ay, double az, float yaw, boolean formation,
                                             boolean explicitSpawn, double radius, double height) {
        double[] safe = clampInsideServerArea(row, zones, ax, ay, az);
        double refY = explicitSpawn || row.isLine() || InfoPoints.isSpawn(row) ? ay : LayoutSurface.height(row, safe[0], safe[1]);
        if (!Double.isFinite(refY)) refY = ay;
        double[] found = findSpawnGroundSpot(level, g, row, zones, idx,
                safe[0], refY, safe[1], radius, height, 0);
        double fx = found != null ? found[0] : safe[0];
        double fy = found != null ? found[1] : refY;
        double fz = found != null ? found[2] : safe[1];
        ServerActor actor = new ServerActor(idx, fx, fy, fz, yaw, formation);
        actor.needsGroundSnap = (found == null);
        actor.allowAlternateSpawn = !explicitSpawn && !row.isLine();
        actor.hidden = actor.needsGroundSnap;
        if (actor.hidden) actor.nextGroundProbe = serverTick + 1 + (idx & 7);
        actor.floating = found != null && Double.isFinite(CrowdWater.surface(level, fx, fy, fz));
        return actor;
    }

    record RoadSeed(int index, double progress) {}

    // Sample one length-weighted axis. A branch receives half the main-road
    // density per metre and an increased budget preserves all earlier poses.
    static final class RoadDistribution {
        private final double[] ends;

        RoadDistribution(List<CrowdData.Emitter> roads) {
            ends = new double[roads.size()];
            double length = 0;
            for (int i = 0; i < ends.length; i++) {
                length += NodeGeometry.pathLength(roads.get(i)) * (i == 0 ? 1 : .5);
                ends[i] = length;
            }
        }

        RoadSeed sample(double fraction) {
            double at = fraction * ends[ends.length - 1];
            int lo = 0, hi = ends.length - 1;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (at < ends[mid]) hi = mid;
                else lo = mid + 1;
            }
            return new RoadSeed(lo, lo == 0 ? at : (at - ends[lo - 1]) * 2);
        }
    }

    private static void seedActors(ServerLevel level, ServerGroup g, CrowdData.Emitter row,
                                   List<CrowdData.Emitter> roads, List<InvertedZones.Zone> zones, int start, int end) {
        double cx = (g.minX + g.maxX) * 0.5, cz = (g.minZ + g.maxZ) * 0.5;
        double spanX = Math.max(1.0, g.maxX - g.minX), spanZ = Math.max(1.0, g.maxZ - g.minZ);
        double majorHeading = spanX >= spanZ ? Math.PI * 0.5 : 0.0;
        double radius = LevelNavigation.actorRadius(row);
        double height = LevelNavigation.actorHeight(row);
        double laneRoom = Math.max(0.0, NodeGeometry.laneRoom(row, radius));
        if (row.isLine() && g.distribution == null) g.distribution = new RoadDistribution(roads);

        // 1. Build ServerTeams matching CrowdNavigation.configureFormations
        if (start == 0) {
            buildServerTeams(row, g, roads, radius);
            if (!row.isLine() && !g.teams.isEmpty())
                g.teamOrigins = sampleAreaOrigins(row, zones, g.minX, g.maxX, g.minZ, g.maxZ, g.baseY, g.teams.size());
        }
        for (int teamOrder = 0; teamOrder < g.teams.size(); teamOrder++) {
            ServerTeam team = g.teams.get(teamOrder);
            if (team.first >= end || team.members[team.members.length - 1] < start) continue;
            double gap = team.spacing;
            var spawn = SpawnPoints.assignment(row, team.first);
            if (team.first >= start) {
                double lx, ly, lz, yaw;
                int rIdx = 0;
                double rProg = 0;
                int rDir = (teamOrder & 1) == 0 ? 1 : -1;
                double lOff = rDir * laneRoom * 0.42;
                if (spawn != null) {
                    double spreadAng = teamOrder * 2.399963229728653;
                    double spreadDist = InfoPoints.isSpawn(row) && teamOrder > 0 ? Math.min(4.0, 1.2 + teamOrder * 0.65) : 0.0;
                    lx = spawn.x() + Math.sin(spreadAng) * spreadDist;
                    ly = spawn.y();
                    lz = spawn.z() + Math.cos(spreadAng) * spreadDist;
                    yaw = spawn.yaw() + (InfoPoints.isSpawn(row) && teamOrder > 0 ? spreadAng : 0.0);
                    team.idleSpawn = spawn.mode() == InfoPoints.SpawnMode.IDLE;
                    if (spawn.mode() == InfoPoints.SpawnMode.ROUTE && !spawn.waypoints().isEmpty()) {
                        team.route = spawn.waypoints();
                        team.routeLoop = spawn.routeLoop();
                    }
                } else if (row.isLine()) {
                    RoadSeed seed = g.distribution.sample((teamOrder + .5) / g.teams.size());
                    rIdx = seed.index();
                    rProg = seed.progress();
                    CrowdData.Emitter roadRow = roads.get(rIdx);
                    List<double[]> pts = NodeGeometry.path(roadRow);
                    double roadLen = Math.max(0.5, NodeGeometry.pathLength(roadRow));
                    double[] sp = sampleRoadPose(pts, NodeGeometry.closed(roadRow), roadLen, rProg, rDir, lOff);
                    lx = sp[0]; ly = sp[1]; lz = sp[2]; yaw = sp[3];
                } else {
                    double[] org = teamOrder < g.teamOrigins.size() ? g.teamOrigins.get(teamOrder) : new double[]{cx, g.baseY, cz};
                    lx = org[0]; ly = org[1]; lz = org[2];
                    yaw = majorHeading + (teamOrder % 2) * Math.PI;
                }
                double[] safeLead = clampInsideServerArea(row, zones, lx, ly, lz);
                lx = safeLead[0]; lz = safeLead[1];
                double leadRefY = (row.isLine() || InfoPoints.isSpawn(row)) ? ly : LayoutSurface.height(row, lx, lz);
                if (!Double.isFinite(leadRefY)) leadRefY = ly;
                double leadSnap = LevelNavigation.spawnFloor(level, row, zones, g.groundIds,
                        lx, leadRefY, lz, radius, height);
                if (!Double.isFinite(leadSnap) && (row.ground || InfoPoints.isSpawn(row))) {
                    leadSnap = LevelNavigation.findGroundDown(level, row, g.groundIds, lx, leadRefY + 2.0, lz, radius, height, 12);
                }
                if (Double.isFinite(leadSnap)) ly = leadSnap;
                else ly = leadRefY;
                team.x = lx; team.y = ly; team.z = lz; team.yaw = yaw;
                team.roadIdx = rIdx; team.roadProgress = rProg; team.roadDirection = rDir; team.laneOffset = lOff;
                team.trail.reset(lx, lz, yaw);
            }
            double lx = team.x, ly = team.y, lz = team.z, yaw = team.yaw;
            double sin = Math.sin(yaw), cos = Math.cos(yaw);
            for (int s = 0; s < team.members.length; s++) {
                int idx = team.members[s];
                if (idx < start || idx >= end) continue;
                var slot = team.slots.get(s);
                double mx = lx + gap * (slot.ahead() * sin + slot.across() * cos);
                double mz = lz + gap * (slot.ahead() * cos - slot.across() * sin);
                ServerActor actor = initServerActor(level, g, row, zones, idx, mx, ly, mz, (float) yaw, true, spawn != null, radius, height);
                actor.team = team;
                actor.slotIndex = s;
                actor.idleSpawn = team.idleSpawn;
                g.actors.put(idx, actor);
            }
        }

        // Preserve actor indices and poses when the effective allowance grows.
        for (int idx = start; idx < end; idx++) {
            if (g.actors.containsKey(idx)) continue;
            var spawn = SpawnPoints.assignment(row, idx);
            double ax, ay, az, yaw;
            int rIdx = 0;
            double rProg = 0;
            int rDir = halton(idx + 1, 3) < .5 ? 1 : -1;
            double lOff = rDir * laneRoom * (0.06 + 0.88 * halton(idx + 7, 5));
            if (spawn != null) {
                ax = spawn.x(); ay = spawn.y(); az = spawn.z(); yaw = spawn.yaw();
            } else if (row.isLine()) {
                RoadSeed seed = g.distribution.sample(halton(idx + 1, 2));
                rIdx = seed.index();
                rProg = seed.progress();
                CrowdData.Emitter roadRow = roads.get(rIdx);
                List<double[]> pts = NodeGeometry.path(roadRow);
                double roadLen = Math.max(0.5, NodeGeometry.pathLength(roadRow));
                double[] sp = sampleRoadPose(pts, NodeGeometry.closed(roadRow), roadLen, rProg, rDir, lOff);
                ax = sp[0]; ay = sp[1]; az = sp[2]; yaw = sp[3];
            } else if (InfoPoints.isSpawn(row)) {
                double[] p = JurisdictionZones.freeSpawnSeed(ServerCrowdStore.emitters(), row, idx, radius);
                ax = p[0]; ay = p[1]; az = p[2];
                yaw = InfoPoints.yawRadians(row) + (halton(idx + 13, 5) - 0.5) * Math.PI * 2.0;
            } else {
                double[] p = sampleInteriorPoint(row, zones, g.minX, g.maxX, g.minZ, g.maxZ, g.baseY, idx);
                ax = p[0]; ay = p[1]; az = p[2];
                yaw = majorHeading + (rDir < 0 ? Math.PI : 0.0) + (halton(idx + 13, 5) - 0.5) * 0.35;
            }
            ServerActor actor = initServerActor(level, g, row, zones, idx, ax, ay, az, (float) yaw, false, spawn != null, radius, height);
            actor.roadIdx = rIdx;
            actor.roadProgress = rProg;
            actor.roadDirection = rDir;
            actor.laneOffset = lOff;
            if (spawn != null) {
                actor.idleSpawn = spawn.mode() == InfoPoints.SpawnMode.IDLE;
                if (spawn.mode() == InfoPoints.SpawnMode.ROUTE && !spawn.waypoints().isEmpty()) {
                    actor.route = spawn.waypoints();
                    actor.routeLoop = spawn.routeLoop();
                }
            }
            g.actors.put(idx, actor);
        }
    }

    private static void buildServerTeams(CrowdData.Emitter row, ServerGroup g, List<CrowdData.Emitter> roads, double radius) {
        double pathLen = row.isLine() ? Math.max(1.0, PathBranches.formationLength(row)) : Double.POSITIVE_INFINITY;
        for (var range : CrowdRoster.teams(row)) {
            var team = range.team();
            if (team.mode() == CrowdTeams.Mode.WANDER) continue;
            if (team.byObject()) {
                int size = team.sizePerCopy();
                double gap = CrowdTeams.gapFor(row.spacing, team.spacing(), radius);
                double lateral = row.isLine() ? NodeGeometry.laneRoom(row, radius) / gap : Double.POSITIVE_INFINITY;
                var pattern = row.isLine() ? CrowdTeams.fittedPattern(team.mode(), size, lateral) : CrowdTeams.pattern(team.mode(), size);
                for (int first = range.first(); first < SERVER_BASE_BUDGET && first + size <= range.end(); first += size) {
                    int[] indices = new int[size];
                    for (int k = 0; k < size; k++) indices[k] = first + k;
                    g.teams.add(new ServerTeam(indices, pattern, gap));
                }
                continue;
            }
            int remainingTotal = range.end() - range.first();
            double gap = CrowdTeams.gapFor(row.spacing, team.spacing(), radius);
            double lateral = row.isLine() ? NodeGeometry.laneRoom(row, radius) / gap : Double.POSITIVE_INFINITY;
            double axial = row.isLine() ? Math.max(0, pathLen * .44 - .15) / gap : Double.POSITIVE_INFINITY;
            int offset = 0;
            while (offset < remainingTotal && range.first() + offset < SERVER_BASE_BUDGET) {
                int remaining = remainingTotal - offset;
                var mode = team.mode();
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
                int[] indices = new int[size];
                for (int k = 0; k < size; k++) indices[k] = range.first() + offset + k;
                g.teams.add(new ServerTeam(indices, CrowdTeams.pattern(mode, size), gap));
                offset += size;
            }
        }
    }

    private static double halton(int index, int base) {
        double f = 1.0, r = 0.0;
        int i = Math.max(1, index);
        while (i > 0) {
            f /= base;
            r += f * (i % base);
            i /= base;
        }
        return r;
    }

    private static double[] sampleInteriorPoint(CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                                double minX, double maxX, double minZ, double maxZ, double baseY, int idx) {
        double sx = Math.max(0.5, maxX - minX), sz = Math.max(0.5, maxZ - minZ);
        for (int attempt = 0; attempt < 28; attempt++) {
            int n = idx * 29 + attempt + 1;
            double px = minX + halton(n, 2) * sx;
            double pz = minZ + halton(n, 3) * sz;
            double py = InfoPoints.isSpawn(row) ? baseY : LayoutSurface.height(row, px, pz);
            if (!Double.isFinite(py)) py = baseY;
            if (PathBranches.insideTravelArea(row, px, pz, BODY_RADIUS)
                    && !InvertedZones.blocksMovement(zones, row, px, py, pz, BODY_RADIUS)) {
                return new double[]{px, py, pz};
            }
        }
        double fx = minX + halton(idx + 1, 2) * sx, fz = minZ + halton(idx + 1, 3) * sz;
        double[] clamped = clampInsideServerArea(row, zones, fx, baseY, fz);
        return new double[]{clamped[0], baseY, clamped[1]};
    }

    /** Server-safe farthest-point interior origins inside polygon and outside inverted zones. */
    private static List<double[]> sampleAreaOrigins(CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                                    double minX, double maxX, double minZ, double maxZ, double baseY, int teams) {
        if (teams <= 0) return List.of();
        int samples = Math.clamp(teams * 8, 24, 512);
        var options = new ArrayList<double[]>(samples);
        for (int i = 0; i < samples; i++) {
            options.add(sampleInteriorPoint(row, zones, minX, maxX, minZ, maxZ, baseY, i * 17));
        }
        var selected = new ArrayList<double[]>(teams);
        double[] nearest = new double[options.size()];
        Arrays.fill(nearest, Double.POSITIVE_INFINITY);
        while (selected.size() < teams && selected.size() < options.size()) {
            int best = 0;
            for (int i = 1; i < options.size(); i++) if (nearest[i] > nearest[best]) best = i;
            double[] picked = options.get(best);
            selected.add(picked);
            nearest[best] = -1.0;
            for (int i = 0; i < options.size(); i++) {
                double[] o = options.get(i);
                double dx = o[0] - picked[0], dz = o[2] - picked[2];
                nearest[i] = Math.min(nearest[i], dx * dx + dz * dz);
            }
        }
        return selected;
    }

    private static double[] clampInsideServerArea(CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                                  double x, double y, double z) {
        double rx = x, rz = z;
        if (!PathBranches.insideTravelArea(row, rx, rz, BODY_RADIUS)) {
            double[] proj = PathBranches.project(row, rx, rz, BODY_RADIUS);
            if (proj != null) { rx = proj[0]; rz = proj[1]; }
        }
        var hitZone = InvertedZones.zoneAt(zones, row, rx, y, rz, BODY_RADIUS);
        if (hitZone != null) {
            double outYaw = InvertedZones.outwardHeading(hitZone, rx, rz, 0);
            double push = InvertedZones.penetrationDepth(hitZone, rx, rz, BODY_RADIUS) + 0.35;
            double tx = rx + Math.sin(outYaw) * push;
            double tz = rz + Math.cos(outYaw) * push;
            if (PathBranches.insideTravelArea(row, tx, tz, BODY_RADIUS)) {
                rx = tx; rz = tz;
            }
        }
        return new double[]{rx, rz};
    }

    private static double[] sampleRoadPose(List<double[]> pts, boolean closed, double totalLen,
                                           double s, int direction, double laneOffset) {
        if (pts == null || pts.size() < 2) return new double[]{0, 64, 0, 0};
        double target = closed ? ((s % totalLen) + totalLen) % totalLen : Math.clamp(s, 0.0, totalLen);
        double accum = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
            double segLen = Math.hypot(dx, dz);
            if (accum + segLen >= target || i == pts.size() - 1) {
                double t = segLen > 1e-6 ? Math.clamp((target - accum) / segLen, 0.0, 1.0) : 0.0;
                double tx = segLen > 1e-6 ? dx / segLen : 0.0;
                double tz = segLen > 1e-6 ? dz / segLen : 1.0;
                double ftx = tx * direction, ftz = tz * direction;
                double rx = -tz, rz = tx; // A lane is relative to the contour, including during a U-turn.
                double px = a[0] + dx * t + rx * laneOffset;
                double py = a[1] + dy * t;
                double pz = a[2] + dz * t + rz * laneOffset;
                return new double[]{px, py, pz, Math.atan2(ftx, ftz)};
            }
            accum += segLen;
        }
        double[] p0 = pts.getFirst();
        return new double[]{p0[0], p0[1], p0[2], 0.0};
    }

    private static void expireOldDeaths(ServerGroup g, long today) {
        g.deadDay.entrySet().removeIf(e -> {
            if (e.getValue() != today) {
                g.hp.remove(e.getKey());
                g.deadSites.remove(e.getKey());
                return true;
            }
            return false;
        });
    }

    private static int simulationPeriod(List<ServerPlayer> players, ServerActor actor) {
        double closest = Double.POSITIVE_INFINITY;
        for (ServerPlayer sp : players) {
            if (sp.isAlive() && !sp.isSpectator())
                closest = Math.min(closest, sp.distanceToSqr(actor.x, actor.y, actor.z));
        }
        if (closest > (double)activeCalcRadius * activeCalcRadius) return 0;
        return closest <= 28 * 28 ? 1 : closest <= 52 * 52 ? 2 : 4;
    }

    private static long bucket(int x, int z) { return (long)x << 32 | (z & 0xffffffffL); }

    // Social steering has no hitboxes. Keep this independent of optional combat bodies.
    private static void socialPressure(ServerGroup g, ServerActor actor, double radius, double heading, double speed) {
        TRAFFIC.begin(Math.sin(heading), Math.cos(heading), speed);
        int bx = (int)Math.floor(actor.x), bz = (int)Math.floor(actor.z);
        double reach = Math.min(1.0, 2 * radius + .1);
        for (int x = bx - 2; x <= bx + 2; x++) for (int z = bz - 2; z <= bz + 2; z++) {
            int sampled = 0;
            for (var peer = g.walkingBuckets.get(bucket(x, z)); peer != null && sampled++ < 8; peer = peer.nextInBucket) {
                if (peer == actor || Math.abs(peer.y - actor.y) > 1) continue;
                double dx = actor.x - peer.x, dz = actor.z - peer.z, dist = Math.hypot(dx, dz);
                if (dist <= 2.8) TRAFFIC.observe(-dx, -dz, Math.sin(peer.heading)*peer.speed,
                        Math.cos(peer.heading)*peer.speed, 2 * radius);
                if (dist < .001 || dist >= reach) continue;
                double weight = .035 * (reach - dist) / (reach * dist);
                PRESSURE[0] += dx * weight;
                PRESSURE[1] += dz * weight;
            }
        }
    }

    private static double wrapAngle(double rad) {
        return Math.atan2(Math.sin(rad), Math.cos(rad));
    }

    private static double turnTowards(double cur, double target, double maxStep) {
        double d = wrapAngle(target - cur);
        if (Math.abs(d) <= maxStep) return wrapAngle(target);
        return wrapAngle(cur + Math.copySign(maxStep, d));
    }

    private static boolean settleServerActor(ServerLevel level, ServerGroup g, CrowdData.Emitter row,
                                             List<InvertedZones.Zone> zones, ServerActor a,
                                             double radius, double height, double climb, double dt) {
        if (a.needsGroundSnap) {
            if (serverTick < a.nextGroundProbe || spawnProbesLeft <= 0) return false;
            a.nextGroundProbe = serverTick + 8 + (a.index & 7);
            int retry = ++a.spawnRetry;
            double x = a.x, y = a.y, z = a.z;
            if (a.allowAlternateSpawn && retry % 3 == 0) {
                var alt = sampleInteriorPoint(row, zones, g.minX, g.maxX, g.minZ, g.maxZ, g.baseY, a.index + retry * 97);
                x = alt[0]; y = alt[1]; z = alt[2];
            }
            double[] found = findSpawnGroundSpot(level, g, row, zones, a.index,
                    x, y, z, radius, height, retry);
            if (found != null) {
                a.x = found[0];
                a.y = found[1];
                a.z = found[2];
                a.needsGroundSnap = false;
                a.hidden = false;
                a.falling = false;
                a.fallSpeed = 0.0;
                a.floating = Double.isFinite(CrowdWater.surface(level, a.x, a.y, a.z));
                return true;
            }
            a.hidden = true;
            return false;
        }
        if (!a.hidden && !a.falling && a.stand.matches(a.x, a.y, a.z, serverTick)) {
            a.floating = a.stand.water;
            return true;
        }
        double[] pos = a.settlement;
        pos[0] = a.x;
        pos[1] = a.y;
        pos[2] = a.z;
        pos[3] = a.fallSpeed;
        boolean[] flags = a.settlementFlags;
        flags[0] = a.falling;
        flags[1] = a.floating;
        flags[2] = a.hidden;
        boolean grounded = LevelNavigation.settle(level, row, pos, flags, radius, height, climb, row.ground, dt);
        a.x = pos[0];
        a.y = pos[1];
        a.z = pos[2];
        a.fallSpeed = pos[3];
        a.falling = flags[0];
        a.floating = flags[1];
        a.hidden = flags[2];
        if (grounded && !a.hidden && !a.falling) {
            a.stand.remember(level, a.x, a.y, a.z, a.floating, radius, height, serverTick, a.index);
        } else {
            a.stand.expires = Long.MIN_VALUE;
        }
        return grounded;
    }

    private static void registerServerSpacing(ServerGroup g, long worldDay, int activeLimit,
                                            double radius, double height) {
        SERVER_SPACING.clear();
        for (ServerActor a : g.actors.values()) {
            if (a.index >= activeLimit || a.needsGroundSnap || a.hidden) continue;
            Long dead = g.deadDay.get(a.index);
            if (dead != null && dead == worldDay) continue;
            if (a.body == null) {
                a.body = new CrowdSpacing.Body(((long) g.id.hashCode() << 32) ^ a.index);
            }
            a.body.radius = radius;
            a.body.height = height;
            a.body.formation = a.team;
            double tx = a.x + Math.sin(a.heading) * (a.speed * 0.05);
            double tz = a.z + Math.cos(a.heading) * (a.speed * 0.05);
            SERVER_SPACING.add(a.body, a.x, a.y, a.z, radius, height, tx, tz);
        }
    }

    private static void closePendingDoors(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            CrowdDoors.autoCloseServer(level, level.getGameTime(), pos -> enabled && isServerDoorOccupied(level, pos));
        }
    }

    private static boolean isServerDoorOccupied(ServerLevel level, BlockPos pos) {
        double cx = pos.getX() + .5, cz = pos.getZ() + .5;
        String dim = level.dimension().location().toString();
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        for (ServerGroup g : GROUPS.values()) {
            if (g.emptyTicks != 0 || !g.dim.equals(dim) || g.source == null || !g.source.enabled) continue;
            double reach = LevelNavigation.actorRadius(g.source) + 1.05;
            double rSq = reach * reach;
            for (ServerActor a : g.actors.values()) {
                if (a.hidden || a.needsGroundSnap || a.index >= g.activeLimit || Objects.equals(g.deadDay.get(a.index), day)) continue;
                if (Math.abs(a.y - pos.getY()) > 2.2) continue;
                double dx = a.x - cx, dz = a.z - cz;
                if (dx * dx + dz * dz <= rSq) return true;
            }
        }
        return false;
    }

    private static double seatAnchor(ServerActor a) {
        return a.seat.height() == CrowdSeat.Height.HALF ? a.seat.y() : Math.max(a.y, a.seat.y());
    }

    private static boolean offChair(BlockPos block, double x, double z, double r) {
        return x + r <= block.getX() || x - r >= block.getX()+1
                || z + r <= block.getZ() || z - r >= block.getZ()+1;
    }

    private static boolean chairMove(ServerLevel level, ServerGroup g, List<InvertedZones.Zone> zones,
                                     ServerActor a, double x, double z, double r, double h, CrowdSeat.Spot target) {
        if (!PathBranches.inside(g.source, x, z, r)) return false;
        if (PointInfluence.blocks(g.source,a.x,a.y,a.z,x,z,r)) return false;
        double floor = LevelNavigation.trace(level,g.source,zones,g.groundIds,a.x,a.y,a.z,x,z,r,h,true,false,false);
        if (!Double.isFinite(floor) || Math.abs(floor - a.y) > 1.05
                || Double.isFinite(CrowdWater.surface(level,x,floor,z))) return false;
        if (structureBlocks(level,g.source,a.x,a.y,a.z,r,h,x-a.x,floor-a.y,z-a.z)) return false;
        if (target != null && (floor < target.block().getY() - .08 || floor > target.block().getY() + 1.55
                || Double.isFinite(target.facing()) && floor > target.y() + .10)) return false;
        if (combatActive() && a.body != null && !SERVER_SPACING.canPlace(a.body,x,floor,z,NEIGHBORS)) return false;
        if (!combatActive()) {
            for (int bx = (int)Math.floor(x-r*2); bx <= (int)Math.floor(x+r*2); bx++)
                for (int bz = (int)Math.floor(z-r*2); bz <= (int)Math.floor(z+r*2); bz++)
                    for (var p = g.walkingBuckets.get(bucket(bx,bz)); p != null; p = p.nextInBucket)
                        if (p != a && Math.abs(floor-p.y) < h && Math.hypot(x-p.x,z-p.z) < r*2) return false;
        }
        if (target != null) {
            a.returnX = a.x;
            a.returnZ = a.z;
            if (Double.isFinite(target.facing())) a.heading = a.yaw = (float)target.facing();
        }
        a.x = x; a.y = floor; a.z = z;
        a.seat = target;
        a.speed = 0;
        a.stand.expires = Long.MIN_VALUE;
        a.detour.clear();
        if (combatActive() && a.body != null) SERVER_SPACING.reserve(a.body,x,z);
        return true;
    }

    private static boolean bedStep(ServerLevel level, ServerGroup g, List<InvertedZones.Zone> zones,
                                   ServerActor a, double r, double h) {
        if (a.bed != null) {
            var bed = a.bed;
            if (serverTick < a.leaveAt && CrowdBed.isNight(level)
                    && PointInfluence.aversionAt(g.source,a.x,a.y,a.z) == null && bed.equals(CrowdBed.spot(level,bed.head()))) return true;
            a.interruptRest();
            if (chairMove(level,g,zones,a,a.returnX,a.returnZ,r,h,null)) return true;
            for (int k=0;k<8;k++) {
                double x = a.x + Math.sin(k*Math.PI/4)*1.4, z = a.z + Math.cos(k*Math.PI/4)*1.4;
                if (offChair(bed.head(),x,z,r) && offChair(bed.foot(),x,z,r)
                        && chairMove(level,g,zones,a,x,z,r,h,null)) return true;
            }
            return false;
        }
        if (!g.source.ground || a.floating || CrowdRoster.mount(g.source,a.index) != null) return false;
        BlockPos cell = BlockPos.containing(a.x,a.y+.01,a.z);
        if (cell.equals(a.lastBedCell) && serverTick < a.bedRetry + 40) return false;
        a.lastBedCell = cell;
        a.bedRetry = serverTick + 4;
        var occupied = chairs.computeIfAbsent(level,k -> new HashSet<>());
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
            var bed = CrowdBed.spot(level,cell.offset(dx,0,dz));
            if (bed == null || occupied.contains(bed.foot()) || occupied.contains(bed.head())
                    || !offChair(bed.head(),a.x,a.z,r) || !offChair(bed.foot(),a.x,a.z,r)
                    || Math.hypot(bed.x()-a.x,bed.z()-a.z)>1.8) continue;
            double x = a.x, z = a.z;
            if (!chairMove(level,g,zones,a,bed.x(),bed.z(),r,h,null)) continue;
            a.returnX = x; a.returnZ = z;
            a.bed = bed;
            a.heading = a.yaw = (float)bed.facing();
            a.leaveAt = serverTick + 1200 + level.random.nextInt(2400);
            occupied.add(bed.head()); occupied.add(bed.foot());
            return true;
        }
        return false;
    }

    private static boolean pointStep(ServerLevel level, ServerGroup g, List<InvertedZones.Zone> zones, ServerActor a,
                                     double r, double speed, double dt, boolean standing, List<CrowdData.Emitter> roads) {
        var row = g.source;
        var visit = a.visit;
        visit.refresh();
        a.respectAversion = true;
        double vx = Math.sin(a.heading)*speed, vz = Math.cos(a.heading)*speed;
        var repel = PointInfluence.aversionAt(row,a.x,a.y,a.z);
        var aim = repel == null ? PointInfluence.destination(row,a.index,a.x,a.y,a.z,r,serverTick,visit,standing,vx,vz) : null;
        boolean interest = aim != null && InfoPoints.type(aim.point()) == InfoPoints.Type.INTEREST;
        if (aim != null && (visit.staying() || Math.hypot(aim.x()-a.x,aim.z()-a.z) < .42)) {
            if (!interest) { visit.pass(serverTick,a.index); return false; }
            if (!visit.staying()) visit.stop(serverTick);
            a.speed = 0;
            a.yaw = (float)turnTowards(a.yaw,Math.atan2(aim.point().a[0]-a.x,aim.point().a[2]-a.z),dt*5);
            return true;
        }
        if (repel != null) {
            double heading = PointInfluence.outwardHeading(repel,a.x,a.z,a.index);
            aim = new PointInfluence.Aim(repel,a.x+2*Math.sin(heading),a.z+2*Math.cos(heading));
        } else {
            if (aim != null) { vx = aim.x()-a.x; vz = aim.z()-a.z; }
            else if (standing) return false;
            var avoid = PointInfluence.avoidance(row,a.x,a.y,a.z,r,vx,vz);
            if (avoid != null) aim = PointInfluence.bypass(avoid.point(),visit,a.index,a.x,a.z,r,vx,vz);
        }
        if (aim == null) return false;
        double x = a.x, z = a.z;
        if (navigateActorToward(level,g,zones,a,aim.x(),aim.z(),speed,dt,null,false)) {
            a.pointBlocked = 0;
            if (row.isLine() && a.roadIdx >= 0 && a.roadIdx < roads.size()) {
                var road = roads.get(a.roadIdx);
                double length = NodeGeometry.pathLength(road);
                var pose = sampleRoadPose(NodeGeometry.path(road),NodeGeometry.closed(road),length,a.roadProgress,1,0);
                a.roadProgress = Math.clamp(a.roadProgress+(a.x-x)*Math.sin(pose[3])+(a.z-z)*Math.cos(pose[3]),0,length);
            }
        } else if (++a.pointBlocked >= 10) {
            a.pointBlocked = 0;
            if (visit.aim != null) visit.pass(serverTick,a.index);
            visit.switchSide();
            if (row.isLine()) a.roadDirection = -a.roadDirection;
            else a.goalUntil = 0;
            a.detour.clear();
        }
        return true;
    }

    private static boolean seatStep(ServerLevel level, ServerGroup g, List<InvertedZones.Zone> zones,
                                    ServerActor a, double r, double h) {
        var occupied = chairs.computeIfAbsent(level, k -> new HashSet<>());
        if (a.seat != null) {
            var block = a.seat.block();
            boolean intact = behavior.chance > 0 && PointInfluence.aversionAt(g.source,a.x,a.y,a.z) == null
                    && a.seat.equals(CrowdSeat.spot(level,block,behavior.seats));
            if (!intact && !level.hasChunkAt(block)) return true;
            if (intact && serverTick < a.leaveAt) return true;
            a.canSitAt = serverTick + 60;
            if (chairMove(level,g,zones,a,a.returnX,a.returnZ,r,h,null)) return true;
            for (int k=0; k<8; k++) {
                double theta = k * Math.PI / 4;
                double x = block.getX()+.5+Math.sin(theta)*1.2, z = block.getZ()+.5+Math.cos(theta)*1.2;
                if (offChair(block,x,z,r) && chairMove(level,g,zones,a,x,z,r,h,null)) return true;
            }
            if (intact) { a.leaveAt = serverTick + 10; return true; }
            a.interruptRest();
            return false;
        }
        if (!g.source.ground || !a.route.isEmpty() || a.floating || behavior.chance <= 0 || CrowdRoster.mount(g.source,a.index) != null) return false;
        BlockPos base = BlockPos.containing(a.x,a.y-.1,a.z);
        if (base.equals(a.lastSeatCell)) return false;
        a.lastSeatCell = base;
        if (level.random.nextInt(100) >= behavior.chance || !level.getFluidState(base.above()).isEmpty()) return false;
        CrowdSeat.Spot best = null;
        double score = 1.65;
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) for (int dy=-1;dy<=1;dy++) {
            BlockPos block = base.offset(dx,dy,dz);
            if (!offChair(block,a.x,a.z,r) || occupied.contains(block)) continue;
            var spot = CrowdSeat.spot(level,block,behavior.seats);
            if (spot == null || Math.abs(spot.y()-a.y) > 1.05) continue;
            double x = spot.x()-a.x, z = spot.z()-a.z, y = spot.y()-a.y;
            double d = x*x + z*z + y*y*.5;
            if (d < score) { score = d; best = spot; }
        }
        if (best == null || !chairMove(level,g,zones,a,best.x(),best.z(),r,h,best)) return false;
        occupied.add(best.block());
        a.leaveAt = serverTick + 207 + level.random.nextInt(201);
        return true;
    }

    private static void stepGroup(ServerLevel level, ServerGroup g, List<CrowdData.Emitter> roads,
                                  List<InvertedZones.Zone> zones, long worldDay, double tickSeconds,
                                  List<ServerPlayer> players, int activeLimit) {
        double baseSpeed = Math.clamp(g.source.speed > 0 ? g.source.speed : 1.35, 0.65, 2.6);
        double radius = LevelNavigation.actorRadius(g.source);
        double height = LevelNavigation.actorHeight(g.source);
        double climb = DiffuserData.climb(g.source);

        updateVisitors(g, players);
        g.walkingBuckets.clear();
        for (ServerActor a : g.actors.values()) {
            if (a.index >= activeLimit) continue;
            Long dead = g.deadDay.get(a.index);
            if (dead != null && dead == worldDay) continue;
            checkAggro(level, g, a);
            if (serverTick < a.recoverAt) {
                a.stepSeconds = 0;
                a.speed = 0;
                a.lastStep = serverTick;
                a.period = 0;
                continue;
            }
            a.period = simulationPeriod(players, a);
            a.stepSeconds = 0;
            if (a.period == 0) {
                a.lastStep = Long.MIN_VALUE;
                a.speed = 0;
                continue;
            }
            if (((serverTick + a.index) & (a.period - 1)) == 0) {
                int ticks = a.lastStep == Long.MIN_VALUE ? 1 : (int)Math.clamp(serverTick - a.lastStep, 1, 4);
                a.stepSeconds = ticks * tickSeconds;
                a.lastStep = serverTick;
                settleServerActor(level, g, g.source, zones, a, radius, height, climb, a.stepSeconds);
            }
            if (a.period <= 2 && !a.hidden && !a.falling && !a.needsGroundSnap)
                a.nextInBucket = g.walkingBuckets.put(bucket((int)Math.floor(a.x), (int)Math.floor(a.z)), a);
        }

        boolean combat = combatActive();
        if (combat) registerServerSpacing(g, worldDay, activeLimit, radius, height);
        Map<Long, List<ServerActor>> spatial = null;
        int dbgTotal = 0, dbgHidden = 0, dbgFalling = 0, dbgMoved = 0, dbgIdle = 0, dbgStopped = 0;

        // 1. Advance non-aggroed formation teams cleanly in formation slots
        for (ServerTeam team : g.teams) {
            if (team.first >= activeLimit) continue;
            boolean inCombat = false;
            ServerActor lead = null;
            for (int idx : team.members) {
                if (idx >= activeLimit) continue;
                ServerActor m = g.actors.get(idx);
                if (m == null) continue;
                Long d = g.deadDay.get(idx);
                if (d != null && d == worldDay) continue;
                if (m.aggroUntil >= serverTick) { inCombat = true; break; }
                if (m.away.active) { inCombat = true; break; }
                if (lead == null && serverTick >= m.recoverAt && !m.needsGroundSnap && !m.hidden && !m.falling) lead = m;
            }
            if (inCombat || lead == null || team.idleSpawn) continue;
            if (team.leaderIndex != lead.index) {
                team.leaderIndex = lead.index;
                team.x = lead.x; team.y = lead.y; team.z = lead.z;
                team.yaw = lead.heading;
                team.trail.reset(team.x, team.z, team.yaw);
                lead.detour.clear();
            }
            if (lead.period == 0) {
                for (int idx : team.members) {
                    ServerActor m = g.actors.get(idx);
                    if (m != null) m.speed = 0f;
                }
                continue;
            }

            if (lead.stepSeconds > 0) {
                double dt = lead.stepSeconds;
                boolean teamMoved = false;
                if (team.route.isEmpty() && !g.source.isLine() && (!INFLUENCE.isEmpty() || lead.followingId >= 0)
                        && interact(level, g, zones, lead, players, baseSpeed, dt)) {
                    // Only the leader steers. Followers continue to sample its trail.
                    teamMoved = lead.speed > 0;
                } else if (!team.route.isEmpty()) {
                    double[] wp = team.route.get(team.wpIdx);
                    double wdx = wp[0] - team.x, wdz = wp[2] - team.z;
                    if (Math.hypot(wdx, wdz) <= 1.2) {
                        if (team.routeLoop) team.wpIdx = (team.wpIdx + 1) % team.route.size();
                        else {
                            if (team.wpIdx + team.wpDir >= team.route.size() || team.wpIdx + team.wpDir < 0) team.wpDir = -team.wpDir;
                            team.wpIdx = Math.clamp(team.wpIdx + team.wpDir, 0, team.route.size() - 1);
                        }
                        wp = team.route.get(team.wpIdx);
                    }
                    teamMoved = navigateActorToward(level, g, zones, lead, wp[0], wp[2], baseSpeed, dt, spatial, false);
                } else if (g.source.isLine() && !roads.isEmpty()) {
                    teamMoved = walkRoad(level, g, zones, roads, lead, team.roadIdx, team.roadProgress,
                            team.roadDirection, team.laneOffset, baseSpeed, dt, (roadIndex, progress, direction) -> {
                                team.roadIdx = roadIndex; team.roadProgress = progress; team.roadDirection = direction;
                            });
                    if (shouldReverseBlockedRoad(lead, teamMoved)) team.roadDirection = -team.roadDirection;
                } else {
                    ensureWanderGoal(g, zones, lead);
                    if (Math.hypot(lead.goalX - lead.x, lead.goalZ - lead.z) <= 1.4 || serverTick >= lead.goalUntil) {
                        pickNewWanderGoal(g, zones, lead);
                    }
                    teamMoved = navigateActorToward(level, g, zones, lead, lead.goalX, lead.goalZ, baseSpeed, dt, spatial, true);
                    int rerollStuck = InfoPoints.isSpawn(g.source) ? 4 : 6;
                    if (!teamMoved && lead.stuckTicks >= rerollStuck) {
                        pickNewWanderGoal(g, zones, lead);
                    }
                }

                if (teamMoved) {
                    team.x = lead.x; team.y = lead.y; team.z = lead.z; team.yaw = lead.heading;
                    team.trail.advance(team.x, team.z, team.members.length * team.spacing);
                }
            }
            int nextSlot = 1;
            for (int index : team.members) {
                if (index >= activeLimit || index == lead.index) continue;
                ServerActor follower = g.actors.get(index);
                if (follower == null || follower.hidden || follower.falling || follower.needsGroundSnap) continue;
                Long d = g.deadDay.get(follower.index);
                if (d != null && d == worldDay) continue;
                var slot = team.slots.get(nextSlot++);
                if (follower.stepSeconds == 0) continue;
                FormationTrail.Position pos = team.trail.slot(-slot.ahead() * team.spacing, slot.across() * team.spacing, team.spacing * 0.55);
                double tx = pos != null ? pos.x() : team.x;
                double tz = pos != null ? pos.z() : team.z;
                double dx = tx - follower.x, dz = tz - follower.z;
                double dist = Math.hypot(dx, dz);
                if (dist > 0.25) {
                    double followSpeed = Math.min(baseSpeed * 1.45, Math.max(baseSpeed * 0.85, dist * 3.0));
                    navigateActorToward(level, g, zones, follower, tx, tz, followSpeed, follower.stepSeconds, null, false);
                } else {
                    follower.yaw = (float) turnTowards(follower.yaw, team.yaw, 0.35);
                    follower.heading = follower.yaw;
                    follower.speed = 0f;
                }
            }
        }

        // 2. Step aggroed actors (formation & non-formation), fearful civilians, and free walkers
        for (ServerActor a : g.actors.values()) {
            if (a.index >= activeLimit) continue;
            Long dead = g.deadDay.get(a.index);
            if (dead != null && dead == worldDay) continue;
            if (a.stepSeconds == 0) continue;
            double dt = a.stepSeconds;
            a.respectAversion = false;
            a.panic.active = a.panic.crouching = false;
            dbgTotal++;
            if (a.needsGroundSnap || a.hidden || a.falling) {
                a.interruptRest();
                if (a.falling) dbgFalling++; else dbgHidden++;
                a.speed = 0f;
                continue;
            }

            if (combat) for (ServerPlayer sp : players) {
                if (!sp.isAlive() || sp.isSpectator()) continue;
                double dx = a.x - sp.getX(), dy = a.y - sp.getY(), dz = a.z - sp.getZ();
                if (Math.abs(dy) <= 1.8 && dx * dx + dz * dz < 0.72 * 0.72 && serverTick >= a.collisionCooldown) {
                    double pSpeed = sp.getDeltaMovement().horizontalDistance();
                    if (sp.isSprinting() || pSpeed > 0.24) {
                        a.collisionCooldown = serverTick + 16;
                        Vec3 dir = new Vec3(dx, 0, dz);
                        dir = dir.lengthSqr() < 1e-5 ? sp.getForward() : dir.normalize();
                        // A bump only displaces the walker. It must never enter the damage or retaliation path.
                        float push = (float) Math.clamp(0.7 + pSpeed * 2.0, 0.7, 2.0);
                        broadcastImpact(g, a, -1, 1, 0, push, g.hp.getOrDefault(a.index, MAX_HP), false,
                                false, false, false, (byte)0, sp.position().add(0, 1, 0), dir, players);
                        break;
                    }
                }
            }
            if (serverTick < a.recoverAt || Objects.equals(g.deadDay.get(a.index), worldDay)) {
                a.interruptRest();
                continue;
            }

            boolean inCombat = combat && a.aggroUntil >= serverTick;
            if (inCombat) a.interruptRest();
            if (inCombat) {
                Entity targetEnt = level.getEntity(a.aggroPlayerId);
                LivingEntity attacker = targetEnt instanceof LivingEntity le && le.isAlive()
                        && (!(le instanceof ServerPlayer sp) || !sp.isSpectator()) ? le : null;

                if (attacker != null && attacker.isAlive()) {
                    boolean canFight = a.team != null || serverCanRetaliate(g.source, a);
                    CrowdTeams.CombatRole serverRole = canFight ? serverUnitCombatRole(g.source, a.index) : CrowdTeams.CombatRole.FLEE;
                    if (canFight && serverRole != CrowdTeams.CombatRole.FLEE) {
                        int squadSlot = a.index & 7;
                        double latOff = ((squadSlot & 1) == 0 ? 1.0 : -1.0) * (((squadSlot + 1) / 2)) * 0.90;
                        double rawDx = attacker.getX() - a.x, rawDz = attacker.getZ() - a.z;
                        double rawDist = Math.max(0.1, Math.hypot(rawDx, rawDz));
                        double tx = attacker.getX() - (rawDz / rawDist) * latOff;
                        double tz = attacker.getZ() + (rawDx / rawDist) * latOff;
                        double dy = attacker.getY() - a.y;
                        double dist = Math.hypot(tx - a.x, tz - a.z);
                        if (rawDist <= 38.0 || attacker instanceof ServerPlayer && a.outsideSince < 0) {
                            if (serverRole == CrowdTeams.CombatRole.RANGED) {
                                boolean hasLos = canReachTarget(level, g, a, attacker);
                                double aimYaw = Math.atan2(rawDx, rawDz);
                                if (!hasLos || rawDist > 18.0) {
                                    beginExcursion(a);
                                    navigateActorToward(level, g, zones, a, tx, tz, 2.35, dt, spatial, false);
                                } else if (rawDist < 8.5) {
                                    beginExcursion(a);
                                    double backX = a.x - (rawDx / rawDist) * 4.0;
                                    double backZ = a.z - (rawDz / rawDist) * 4.0;
                                    navigateActorToward(level, g, zones, a, backX, backZ, 2.1, dt, spatial, false);
                                } else {
                                    a.speed = 0f;
                                }
                                a.yaw = (float) turnTowards(a.yaw, aimYaw, 0.45);
                                a.heading = a.yaw;
                                continue;
                            }
                            if (rawDist <= 2.35 && Math.abs(dy) <= 2.4 && serverTick >= a.collisionCooldown
                                    && canReachTarget(level, g, a, attacker)) {
                                a.collisionCooldown = serverTick + 20;
                                if (attacker.hurt(CrowdAttribution.named(attackDamageSource(level, false, a.x, a.y + 1.4, a.z),
                                        CrowdAttribution.group(g.source,a.index)), 2.5f)) {
                                    attacker.push((rawDx / rawDist) * 0.08, 0.03, (rawDz / rawDist) * 0.08);
                                    attacker.hurtMarked = true;
                                }
                            }
                            if (dist > 1.25) {
                                beginExcursion(a);
                                boolean chased = navigateActorToward(level, g, zones, a, tx, tz, 3.1, dt, spatial, false);
                                if (!chased && a.stuckTicks >= 24) {
                                    // Break wall/cliff deadlocks outside the layout instead of freezing forever.
                                    clearAggro(a);
                                    a.stuckTicks = 0;
                                    a.detour.clear();
                                }
                            } else {
                                double aimYaw = Math.atan2(rawDx, rawDz);
                                a.yaw = (float) turnTowards(a.yaw, aimYaw, 0.45);
                                a.heading = a.yaw;
                                a.speed = 0f;
                            }
                            continue;
                        }
                    } else {
                        double dx = a.x - attacker.getX(), dy = a.y - attacker.getY(), dz = a.z - attacker.getZ();
                        if (dx * dx + dy * dy + dz * dz <= 42.0 * 42.0) {
                            beginExcursion(a);
                            if (a.panic.hide(level,serverTick,a.index,a.x,a.y,a.z,attacker.getX(),attacker.getEyeY(),
                                    attacker.getZ(),!a.floating && CrowdRoster.mount(g.source,a.index) == null)) {
                                a.speed = 0;
                                continue;
                            }
                            // Wait at a safe distance instead of fleeing to the edge of the simulation.
                            if (dx*dx + dz*dz >= 14*14 && !a.panic.fleeing(serverTick)) { a.speed = 0; continue; }
                            if (Math.hypot(dx, dz) < 1e-4) {
                                double ang = (a.index * 2.3999632297);
                                dx = Math.sin(ang); dz = Math.cos(ang);
                            }
                            if (serverTick >= a.panicBiasUntil) {
                                long seed = (a.index * 1103515245L + serverTick * 12345L) & 1023L;
                                a.panicBias = ((seed / 1023.0) - 0.5) * 1.15;
                                a.panicBiasUntil = serverTick + 32 + (a.index & 15);
                            }
                            double fleeAngle = Math.atan2(dx, dz) + a.panicBias;
                            double fleeGoalX = a.x + Math.sin(fleeAngle) * 10.0;
                            double fleeGoalZ = a.z + Math.cos(fleeAngle) * 10.0;
                            boolean fled = navigateActorToward(level, g, zones, a, fleeGoalX, fleeGoalZ, 3.65, dt, spatial, false);
                            if (!fled && a.stuckTicks >= 4) {
                                a.panicBias = wrapAngle(a.panicBias + ((a.index & 1) == 0 ? 1.45 : -1.45));
                                a.panicBiasUntil = serverTick + 24;
                            }
                            continue;
                        }
                    }
                }
                // Pursuit range limits movement only. A player still inside remains the target.
                if (attacker instanceof ServerPlayer) {
                    if (a.team != null) { a.speed = 0; continue; }
                } else clearAggro(a);
            }

            if (a.team != null && a.away.active) {
                returnFromExcursion(level,g,zones,a,radius,dt);
                continue;
            }
            // Formation squads protect panicked civilians and intercept nearby hostile monsters on server
            if (combat && a.team != null && serverTick >= a.alertRetry && ((serverTick + a.index) & 3L) == 0) {
                int protectTarget = -1;
                long deadline = serverTick + 160;
                for (ServerActor peer : g.actors.values()) {
                    if (!peer.formation && peer.aggroUntil >= serverTick && peer.aggroPlayerId >= 0 && peer.outsideSince < 0) {
                        double pdx = peer.x - a.x, pdz = peer.z - a.z;
                        if (Math.abs(peer.y - a.y) <= 5.0 && pdx * pdx + pdz * pdz <= 24.0 * 24.0) {
                            protectTarget = peer.aggroPlayerId;
                            deadline = peer.aggroUntil;
                            break;
                        }
                    }
                }
                if (protectTarget < 0) {
                    AABB scanBox = new AABB(a.x - 18.0, a.y - 5.0, a.z - 18.0, a.x + 18.0, a.y + 5.0, a.z + 18.0);
                    double bestSq = 18.0 * 18.0;
                    for (Mob mob : level.getEntitiesOfClass(Mob.class, scanBox, m -> m instanceof Enemy && m.isAlive())) {
                        double dSq = mob.distanceToSqr(a.x, a.y, a.z);
                        if (dSq < bestSq && PathBranches.insideTravelArea(g.source, mob.getX(), mob.getZ(), -2)
                                && canReachTarget(level,g,a,mob)) {
                            bestSq = dSq;
                            protectTarget = mob.getId();
                        }
                    }
                }
                if (protectTarget >= 0) {
                    for (int idx : a.team != null ? a.team.members : new int[]{a.index}) {
                        ServerActor tm = g.actors.get(idx);
                        if (tm != null && tm.aggroUntil < serverTick && !tm.away.returning && serverTick >= tm.alertRetry) {
                            tm.outsideSince = -1;
                            tm.aggroPlayerId = protectTarget;
                            tm.aggroUntil = deadline;
                        }
                    }
                }
            }

            // Non-aggroed formation members already handled by step 1
            if (a.team != null) continue;
            var obstacles = structures.get(level);
            if (obstacles != null && obstacles.active && g.source.subLevel == null && a.period <= 2) {
                double flee = obstacles.escape(a.x,a.y,a.z,radius,height);
                if (Double.isFinite(flee)) {
                    a.interruptRest();
                    if (navigateActorToward(level,g,zones,a,a.x + Math.sin(flee)*3,a.z + Math.cos(flee)*3,
                            Math.max(baseSpeed,2.5),dt,null,false)) continue;
                }
            }
            if (a.idleSpawn) {
                if (a.away.active) returnFromExcursion(level,g,zones,a,radius,dt);
                else { dbgIdle++; a.speed = 0f; }
                continue;
            }

            FEAR.reset();
            for (var entry : g.deadSites.entrySet()) {
                Long d = g.deadDay.get(entry.getKey());
                if (d == null || d != worldDay) continue;
                DeathPos site = entry.getValue();
                FEAR.add(a.x - site.x(), a.y - site.y(), a.z - site.z());
            }
            if (a.fear.react(FEAR, serverTick, a.index, a.heading, g.source.isLine())) {
                a.interruptRest();
                double fx = a.fear.dx(), fz = a.fear.dz();
                double fleeSpeed = baseSpeed + (3.6 - baseSpeed) * a.fear.intensity;
                beginExcursion(a);
                if (a.panic.hide(level,serverTick,a.index,a.x,a.y,a.z,a.x-FEAR.nearestX,
                        a.y-FEAR.nearestY+.9,a.z-FEAR.nearestZ,!a.floating && CrowdRoster.mount(g.source,a.index) == null)) {
                    a.speed = 0;
                    continue;
                }
                if (serverTick >= a.panicBiasUntil) a.panicBias = 0;
                double angle = Math.atan2(fx,fz) + a.panicBias;
                if (!navigateActorToward(level,g,zones,a,a.x + Math.sin(angle)*6,a.z + Math.cos(angle)*6,
                        fleeSpeed,dt,null,false) && a.stuckTicks >= 3) {
                    a.panicBias = wrapAngle(a.panicBias + ((a.index & 1) == 0 ? 1.35 : -1.35));
                    a.panicBiasUntil = serverTick + 16;
                }
                continue;
            }
            if (a.away.active) {
                returnFromExcursion(level,g,zones,a,radius,dt);
                continue;
            }

            if ((!INFLUENCE.isEmpty() || a.followingId >= 0)
                    && interact(level, g, zones, a, players, baseSpeed, dt)) {
                a.interruptRest();
                continue;
            }
            boolean mayRest = PointInfluence.aversionAt(g.source,a.x,a.y,a.z) == null;
            if (a.seat != null || mayRest && a.bed == null && !behavior.seats.isEmpty() && a.period <= 2 && serverTick >= a.canSitAt) {
                if (seatStep(level, g, zones, a, radius, height)) continue;
            }

            double walkSpeed = CrowdSpeed.ranged(g.source) ? CrowdSpeed.pace(g.source,a.index) : baseSpeed;
            if (a.route.isEmpty()) {
                if (a.bed != null || mayRest && a.period <= 2 && serverTick >= a.bedRetry && CrowdBed.isNight(level)) {
                    if (bedStep(level,g,zones,a,radius,height)) continue;
                }
                boolean standing = BehaviorRules.standing(g.source,a.index,behavior.standingPercent * .01);
                if (PointInfluence.hasPoints(g.source) && pointStep(level,g,zones,a,radius,walkSpeed,dt,standing,roads)) continue;
                if (standing) { a.speed = 0; continue; }
            }
            if (!a.route.isEmpty()) {
                double[] wp = a.route.get(a.wpIdx);
                double wdx = wp[0] - a.x, wdz = wp[2] - a.z;
                if (Math.hypot(wdx, wdz) <= 0.9) {
                    if (a.routeLoop) a.wpIdx = (a.wpIdx + 1) % a.route.size();
                    else {
                        if (a.wpIdx + a.wpDir >= a.route.size() || a.wpIdx + a.wpDir < 0) a.wpDir = -a.wpDir;
                        a.wpIdx = Math.clamp(a.wpIdx + a.wpDir, 0, a.route.size() - 1);
                    }
                    wp = a.route.get(a.wpIdx);
                }
                navigateActorToward(level, g, zones, a, wp[0], wp[2], walkSpeed, dt, spatial, false);
                continue;
            }

            if (g.source.isLine() && !roads.isEmpty()) {
                boolean moved = walkRoad(level, g, zones, roads, a, a.roadIdx, a.roadProgress,
                        a.roadDirection, a.laneOffset, walkSpeed, dt, (roadIndex, progress, direction) -> {
                            a.roadIdx = roadIndex; a.roadProgress = progress; a.roadDirection = direction;
                        });
                if (shouldReverseBlockedRoad(a, moved)) a.roadDirection = -a.roadDirection;
                continue;
            }

            // Region actor: navigate toward an interior wander goal with A* obstacle detour instead of blind bounce-spinning
            ensureWanderGoal(g, zones, a);
            if (Math.hypot(a.goalX - a.x, a.goalZ - a.z) <= 1.4 || serverTick >= a.goalUntil) {
                pickNewWanderGoal(g, zones, a);
            }
            boolean moved = navigateActorToward(level, g, zones, a, a.goalX, a.goalZ, walkSpeed, dt, spatial, true);
            if (moved) dbgMoved++; else dbgStopped++;
            if (!moved && a.stuckTicks >= 36) {
                pickNewWanderGoal(g, zones, a);
            }
        }
        if (DEBUG_SYNC && (serverTick % 60L) == 0L) {
            int realMoving = 0, realStopped = 0;
            double obsMinY = Double.POSITIVE_INFINITY, obsMaxY = Double.NEGATIVE_INFINITY;
            ServerActor sampleStuck = null;
            for (ServerActor a : g.actors.values()) {
                if (a.index >= activeLimit || a.needsGroundSnap || a.hidden) continue;
                Long d = g.deadDay.get(a.index);
                if (d != null && d == worldDay) continue;
                obsMinY = Math.min(obsMinY, a.y);
                obsMaxY = Math.max(obsMaxY, a.y);
                if (a.speed > 0.05f) realMoving++; else { realStopped++; if (sampleStuck == null) sampleStuck = a; }
            }
            System.out.println("[Bustling-Debug] step id=" + g.id
                    + " total=" + dbgTotal + " moving=" + realMoving + " stopped=" + realStopped
                    + " yRange=[" + (Double.isFinite(obsMinY) ? String.format(java.util.Locale.ROOT, "%.2f..%.2f", obsMinY, obsMaxY) : "none") + "]"
                    + " fall=" + dbgFalling + " hide=" + dbgHidden
                    + " idle=" + dbgIdle + (sampleStuck == null ? "" :
                    String.format(java.util.Locale.ROOT, " stuckSample=[idx=%d pos=(%.2f,%.2f,%.2f) h=%.2f stk=%d det=%d]",
                            sampleStuck.index, sampleStuck.x, sampleStuck.y, sampleStuck.z, sampleStuck.heading, sampleStuck.stuckTicks, sampleStuck.detour.size())));
        }
    }

    private static void ensureWanderGoal(ServerGroup g, List<InvertedZones.Zone> zones, ServerActor a) {
        if (Double.isFinite(a.goalX) && Double.isFinite(a.goalZ)) return;
        pickNewWanderGoal(g, zones, a);
    }

    private static void pickNewWanderGoal(ServerGroup g, List<InvertedZones.Zone> zones, ServerActor a) {
        double spanX = Math.max(4.0, g.maxX - g.minX);
        double spanZ = Math.max(4.0, g.maxZ - g.minZ);
        double reach = Math.clamp(Math.hypot(spanX, spanZ) * 0.42, 8.0, 24.0);
        long seed = ((long) a.index * 2654435761L) ^ (serverTick * 1103515245L) ^ (++a.nextTurnTick * 2246822519L);
        // Reject exterior targets. Projecting them onto the perimeter makes
        // long forward-biased steps converge on the edges of a region.
        double radius = LevelNavigation.actorRadius(g.source);
        for (int attempt = 0; attempt < 14; attempt++) {
            double h1 = halton((int) ((seed + attempt * 19L) & 4095L) + 1, 2);
            double h2 = halton((int) ((seed + attempt * 37L) & 4095L) + 1, 3);
            double angle = attempt < 2 ? a.heading + (h1 - .5) * 1.6 : h1 * Math.PI * 2;
            double dist = reach * (.32 + .68 * h2) * (attempt < 8 ? 1 : .55);
            double tx = a.x + Math.sin(angle) * dist, tz = a.z + Math.cos(angle) * dist;
            double inset = attempt < 8 ? Math.min(2, Math.min(spanX,spanZ)*.1) : 0;
            if (!PathBranches.inside(g.source, tx, tz, radius + inset)
                    || InvertedZones.blocksMovement(zones, g.source, tx, a.y, tz, radius)) continue;
            a.goalX = tx;
            a.goalZ = tz;
            a.goalUntil = serverTick + 260 + (a.index & 63);
            a.detour.clear();
            a.detourIdx = 0;
            a.stuckTicks = 0;
            return;
        }
        double[] fallback = sampleInteriorPoint(g.source, zones, g.minX, g.maxX, g.minZ, g.maxZ, g.baseY,
                (int) Math.abs(seed % 1024));
        a.goalX = fallback[0];
        a.goalZ = fallback[2];
        a.goalUntil = serverTick + 260;
        a.detour.clear();
        a.detourIdx = 0;
        a.stuckTicks = 0;
    }

    private static boolean shouldReverseBlockedRoad(ServerActor actor, boolean moved) {
        if (moved || actor.stuckTicks < 16 && actor.crowdWait < 14) return false;
        actor.stuckTicks = actor.crowdWait = 0;
        actor.detour.clear();
        return true;
    }

    @FunctionalInterface private interface RoadConsumer { void accept(int road, double prog, int dir); }

    private static double[] peekRoadTarget(List<CrowdData.Emitter> roads, int roadIdx, double progress,
                                           int dir, double laneOffset, double lookAhead) {
        int rIdx = Math.clamp(roadIdx, 0, roads.size() - 1);
        CrowdData.Emitter road = roads.get(rIdx);
        List<double[]> pts = NodeGeometry.path(road);
        if (pts == null || pts.size() < 2) return new double[]{0, 64, 0, 0};
        double len = Math.max(0.5, NodeGeometry.pathLength(road));
        boolean closed = NodeGeometry.closed(road);
        double look = closed ? ((progress + dir * lookAhead) % len + len) % len
                : Math.clamp(progress + dir * lookAhead, 0.0, len);
        return sampleRoadPose(pts, closed, len, look, dir, laneOffset);
    }

    private static boolean walkRoad(ServerLevel level, ServerGroup group, List<InvertedZones.Zone> zones,
                                    List<CrowdData.Emitter> roads, ServerActor actor, int roadIdx, double progress,
                                    int direction, double lane, double speed, double dt, RoadConsumer store) {
        int index = Math.clamp(roadIdx, 0, roads.size() - 1);
        var crossing = actor.team == null ? actor.crossing : actor.team.crossing;
        if (roads.size() > 1) {
            var turn = crossing.advance(group.source,index,progress,direction,actor.x,actor.z,actor.index);
            if (turn != null) {
                index = turn.index();
                progress = turn.progress();
                direction = turn.direction();
                actor.detour.clear();
                actor.stuckTicks = actor.crowdWait = 0;
            }
        }
        var road = roads.get(index);
        var points = NodeGeometry.path(road);
        double length = NodeGeometry.pathLength(road);
        if (length < 1e-5) { actor.speed = 0f; return false; }
        boolean closed = NodeGeometry.closed(road);
        double look = Math.min(2.4, closed ? length * .4 : length);
        boolean turning = roads.size() > 1 && crossing.turning();
        if (turning) look = crossing.approach(progress,direction,look);
        double targetProgress = progress + direction * look;
        var target = sampleRoadPose(points, closed, length, targetProgress, direction, turning ? 0 : lane);
        double arrival = Math.min(.18, length * .2);
        if (!turning && !closed && (targetProgress <= 0 || targetProgress >= length)
                && Math.hypot(actor.x - target[0], actor.z - target[2]) <= arrival) {
            progress = direction > 0 ? length : 0;
            direction = -direction;
            target = sampleRoadPose(points, false, length, progress + direction * look, direction, lane);
            actor.detour.clear();
        }
        double x = actor.x, z = actor.z;
        boolean moved = navigateActorToward(level, group, zones, actor, target[0], target[2], speed, dt, null, false);
        // Only displacement along the target segment advances the cursor. Sidesteps and turns
        // must not finish the road while the walker is still negotiating an obstacle.
        double along = (actor.x - x) * Math.sin(target[3]) + (actor.z - z) * Math.cos(target[3]);
        double next = progress + direction * Math.max(0, along);
        // Cutting the inside of a bend can reach the look-ahead point with progress still behind it.
        if (Math.hypot(actor.x - target[0], actor.z - target[2]) <= arrival)
            next = progress + direction * look;
        store.accept(index, closed ? ((next % length) + length) % length : Math.clamp(next, 0, length), direction);
        return moved;
    }

    private static void beginExcursion(ServerActor a) {
        if (!a.away.start(a.x,a.z)) return;
        a.panic.reset();
        a.detour.clear();
        a.crowdWait = a.stuckTicks = a.failedDetours = 0;
        a.followingId = -1;
        a.panicBiasUntil = 0;
        a.interruptRest();
    }

    private static void returnFromExcursion(ServerLevel level, ServerGroup group, List<InvertedZones.Zone> zones,
                                            ServerActor a, double radius, double dt) {
        var home = a.away;
        if (!home.returning) {
            home.returning = true;
            home.returnStuckTicks = 0;
            a.detour.clear();
            a.detourCooldown = 0;
            a.stuckTicks = a.crowdWait = a.failedDetours = 0;
        }
        boolean reached = a.idleSpawn
                ? (Math.hypot(a.x - home.x, a.z - home.z) <= 0.75)
                : home.back(group.source, a.x, a.z, radius);
        if (reached) {
            home.clear();
            a.detour.clear();
            a.speed = 0;
            if (a.team != null) a.team.leaderIndex = -1;
            return;
        }
        double[] nearest = a.idleSpawn ? null : PathBranches.project(group.source, a.x, a.z, radius);
        double gx = nearest != null ? nearest[0] : home.x;
        double gz = nearest != null ? nearest[1] : home.z;
        boolean moved = navigateActorToward(level, group, zones, a, gx, gz, a.team == null ? 2.15 : 3.1, dt, null, false);
        if (moved) {
            home.returnStuckTicks = 0;
        } else if (++home.returnStuckTicks >= 40) {
            double height = LevelNavigation.actorHeight(group.source);
            double sy = LevelNavigation.spawnFloor(level, group.source, zones, group.groundIds, gx, a.y, gz, radius, height);
            if (!Double.isFinite(sy)) sy = snapFloor(level, gx, a.y, gz);
            if (Double.isFinite(sy)) {
                a.x = gx; a.y = sy; a.z = gz;
                home.clear();
                a.detour.clear();
                a.speed = 0;
                if (a.team != null) a.team.leaderIndex = -1;
                return;
            }
            home.returnStuckTicks = 20;
        }
    }

    private static boolean navigateActorToward(ServerLevel level, ServerGroup group, List<InvertedZones.Zone> zones,
                                               ServerActor a, double targetX, double targetZ, double speed, double dt,
                                               Map<Long, List<ServerActor>> ignoredGrid, boolean flexibleGoal) {
        if (a.needsGroundSnap || a.hidden || a.falling) {
            a.speed = 0f;
            return false;
        }
        CrowdData.Emitter row = group.source;
        double radius = LevelNavigation.actorRadius(row);
        double height = LevelNavigation.actorHeight(row);
        Set<String> groundIds = a.away.returning && !PathBranches.inside(row, a.x, a.z, radius)
                ? Set.of() : group.groundIds;
        if (a.period == 1 && serverTick >= a.nextDoorHold) {
            a.nextDoorHold = serverTick + 5;
            CrowdDoors.keepOpenNearbyServer(level, level.getGameTime(), a.x, a.y, a.z, radius);
        }

        // Compute neighbors & separation pressure identical to client CrowdNavigation
        double effSpeed = a.floating ? Math.min(speed, CrowdWater.SWIM_SPEED) : speed;
        NEIGHBORS.clear();
        PRESSURE[0] = PRESSURE[1] = 0.0;
        double overlap = 0.0;
        boolean softTraffic = a.period <= 2 && a.team == null;
        if (a.period <= 2 && combatActive() && a.body != null && ignoredGrid == null && a.team == null) {
            softTraffic = false;
            SERVER_SPACING.nearby(a.body, a.x, a.y, a.z, 1.2, NEIGHBORS);
            overlap = CrowdSpacing.pressure(a.body, NEIGHBORS, a.x, a.z, PRESSURE);
        }

        else if (softTraffic) socialPressure(group, a, radius, Math.atan2(targetX - a.x, targetZ - a.z), effSpeed);
        if (a.period > 1) a.detour.clear();
        if (!a.away.active && a.period <= 2 && a.team == null && a.followingId < 0 && a.aggroUntil < serverTick
                && a.route.isEmpty() && !a.floating && a.fear.intensity <= 0 && speed > .35
                && (a.body == null || serverTick > a.body.passage.until)) {
            if (a.relief.sample(serverTick,a.index,a.x,a.z)) {
                int bx = (int)Math.floor(a.x), bz = (int)Math.floor(a.z);
                for (int ix=bx-2;ix<=bx+2;ix++) for (int iz=bz-2;iz<=bz+2;iz++) {
                    int checked = 0;
                    for (var p=group.walkingBuckets.get(bucket(ix,iz)); p!=null && checked++<12; p=p.nextInBucket)
                        if (p!=a && Math.abs(p.y-a.y)<1) a.relief.observe(p.x-a.x,p.z-a.z);
                }
                a.relief.choose(a.index, (px,pz) -> Double.isFinite(LevelNavigation.trace(level,row,zones,groundIds,
                        a.x,a.y,a.z,px,pz,radius,height,row.ground,false,false)));
            }
            if (a.relief.escaping(serverTick)) {
                a.detour.clear();
                if (moveActorWithSlide(level,row,zones,groundIds,a,a.relief.heading(),Math.min(1.6,speed),dt,radius,height,overlap))
                    return true;
            }
        }

        // Follow active 0.5m CrowdDetour route first, identical to client followDetour
        if (!a.detour.isEmpty() && serverTick <= a.detourUntil && a.detourIdx < a.detour.size()) {
            while (a.detourIdx < a.detour.size()) {
                CrowdDetour.Point wp = a.detour.get(a.detourIdx);
                double wdx = wp.x() - a.x, wdz = wp.z() - a.z;
                double wDist = Math.hypot(wdx, wdz);
                if (wDist < 0.10) {
                    a.detourIdx++;
                    continue;
                }
                double step = Math.min(wDist, Math.max(0.035, effSpeed * dt));
                double nx = a.x + wdx * step / wDist;
                double nz = a.z + wdz * step / wDist;
                double floor = traceStep(level, row, zones, groundIds, a,
                        nx, nz, radius, height, row.ground, false, false);
                if (!Double.isFinite(floor)) {
                    a.detour.clear();
                    a.detourIdx = 0;
                    break;
                }
                if (a.body != null && !NEIGHBORS.isEmpty()
                        && !CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, nx - a.x, nz - a.z, overlap)) {
                    a.speed = 0f;
                    a.stuckTicks++;
                    a.crowdWait++;
                    if (a.stuckTicks >= 8) {
                        a.detour.clear();
                        a.detourIdx = 0;
                    }
                    return false;
                }
                double dh = Math.atan2(wdx, wdz);
                if (Math.abs(wrapAngle(dh - a.heading)) > 0.52) {
                    a.heading = turnTowards(a.heading, dh, Math.max(0.32, 6.5 * dt));
                    a.yaw = (float) turnTowards(a.yaw, a.heading, 0.45);
                    a.speed = 0f;
                    return true;
                }
                a.x = nx; a.y = floor; a.z = nz;
                a.heading = dh;
                a.yaw = (float) turnTowards(a.yaw, dh, 0.45);
                a.speed = (float) (step / dt);
                a.stuckTicks = 0;
                a.crowdWait = 0;
                if (combatActive() && a.body != null) SERVER_SPACING.reserve(a.body, nx, nz);
                return true;
            }
        }

        double dx = targetX - a.x, dz = targetZ - a.z;
        double dist = Math.hypot(dx, dz);
        if (dist < 1e-4) {
            a.speed = 0f;
            return false;
        }
        if (!a.away.active && !NEIGHBORS.isEmpty() && a.period == 1 && overlap == 0 && a.followingId < 0
                && a.aggroUntil < serverTick && a.body.passage.plan(a.body, NEIGHBORS, a.x, a.z,
                dx/dist, dz/dist, effSpeed*dt, serverTick, (px,pz) -> Double.isFinite(
                LevelNavigation.trace(level, row, zones, groundIds, a.x, a.y, a.z, px, pz, radius, height, row.ground, false, false)))) {
            var pass = a.body.passage;
            double tx = a.x + pass.stepX, tz = a.z + pass.stepZ;
            a.speed = 0;
            if ((pass.stepX != 0 || pass.stepZ != 0) && CrowdSpacing.permits(a.body, NEIGHBORS,
                    a.x, a.z, pass.stepX, pass.stepZ)) {
                double floor = traceStep(level,row,zones,groundIds,a,tx,tz,radius,height,row.ground,false,false);
                if (Double.isFinite(floor)) {
                    a.x = tx; a.y = floor; a.z = tz;
                    a.speed = (float)(Math.hypot(pass.stepX,pass.stepZ) / dt);
                }
            }
            a.crowdWait = a.stuckTicks = 0;
            SERVER_SPACING.reserve(a.body,a.x,a.z);
            return true;
        }
        double vx = (dx / dist) * effSpeed + PRESSURE[0] / dt;
        double vz = (dz / dist) * effSpeed + PRESSURE[1] / dt;
        double vLen = Math.hypot(vx, vz);
        double desiredHeading = vLen > 1e-5 ? Math.atan2(vx, vz) : Math.atan2(dx, dz);
        effSpeed = a.floating ? Math.min(CrowdWater.SWIM_SPEED, vLen) : Math.min(Math.max(effSpeed, 2.6), vLen);

        if (zones != null && !zones.isEmpty()) {
            InvertedZones.Steering avoidZone = InvertedZones.steer(zones, row, a.x, a.y, a.z, radius, vx, vz,
                    serverTick <= a.invertedSideUntil ? a.invertedSide : 0, a.index);
            if (avoidZone != null) {
                desiredHeading = avoidZone.heading();
                a.invertedSide = avoidZone.side();
                a.invertedSideUntil = serverTick + 24;
            }
        }
        if (softTraffic || !NEIGHBORS.isEmpty()) {
            int prefSide = serverTick <= a.crowdPassUntil ? a.crowdPassSide : 0;
            double passTurn = softTraffic ? TRAFFIC.turn(prefSide) : TRAFFIC.steer(a.body, NEIGHBORS, a.x, a.z,
                    Math.sin(desiredHeading), Math.cos(desiredHeading), effSpeed, prefSide);
            effSpeed *= TRAFFIC.paceScale();
            if (passTurn != 0.0) {
                a.crowdPassSide = passTurn < 0 ? -1 : 1;
                a.crowdPassUntil = serverTick + 16;
                desiredHeading = wrapAngle(desiredHeading + passTurn);
            }
        }

        // Sliding along a jamb is motion, but not necessarily progress. Periodically
        // search for the opening if a stable destination is no closer after a second.
        boolean stalled = false;
        if (a.period == 1 && (flexibleGoal || a.away.returning) && dist > .75
                && serverTick >= a.progressCheck) {
            stalled = serverTick - a.progressCheck < 10 && a.progressDistance > 0
                    && Math.hypot(targetX-a.progressX,targetZ-a.progressZ) < .35
                    && dist > a.progressDistance - .25 && serverTick >= a.detourCooldown
                    && detoursThisTick < MAX_DETOURS_PER_TICK && detourNanosLeft > 0 && System.nanoTime() < detourDeadline;
            a.progressDistance = dist;
            a.progressX = targetX;
            a.progressZ = targetZ;
            a.progressCheck = serverTick + 20 + (a.index & 3);
        }
        if (stalled) a.stuckTicks = Math.max(1,a.stuckTicks);
        if (!stalled && moveActorWithSlide(level, row, zones, groundIds, a, desiredHeading, effSpeed, dt, radius, height, overlap)) {
            a.stuckTicks = 0;
            a.crowdWait = 0;
            return true;
        }
        if (a.period > 1) {
            a.stuckTicks++;
            a.speed = 0;
            return false;
        }
        boolean hadCrowdBlock = false;
        if (!NEIGHBORS.isEmpty()) {
            double checkStep = Math.max(0.15, effSpeed * dt);
            double cdx = Math.sin(desiredHeading) * checkStep, cdz = Math.cos(desiredHeading) * checkStep;
            if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, cdx, cdz, overlap)) {
                hadCrowdBlock = true;
            }
        }

        if (!stalled && hadCrowdBlock && a.team == null) {
            a.crowdWait++;
            a.stuckTicks++;
            if (trySidestepNeighbor(level, row, zones, groundIds, a, desiredHeading, effSpeed, dt, radius, height, overlap)) {
                a.crowdWait = 0;
                return true;
            }
            if (flexibleGoal && a.crowdWait >= 36) {
                a.goalX = Double.NaN;
                a.goalZ = Double.NaN;
                a.crowdWait = 0;
            }
            a.heading = turnTowards(a.heading, desiredHeading, 0.35);
            a.yaw = (float) turnTowards(a.yaw, a.heading, 0.35);
            a.speed = 0f;
            return false;
        }

        a.stuckTicks++;
        if (a.stuckTicks >= 2 && serverTick >= a.detourCooldown && detoursThisTick < MAX_DETOURS_PER_TICK
                && detourNanosLeft > 0 && System.nanoTime() < detourDeadline) {
            detoursThisTick++;
            a.detourCooldown = serverTick + 8 + (a.index & 7);
            long searchStart = System.nanoTime();
            long deadline = Math.min(detourDeadline, searchStart + detourNanosLeft);
            int[] visits = {0};
            List<CrowdDetour.Point> path = CrowdDetour.find(new CrowdDetour.Point(a.x, a.y, a.z), targetX, targetZ,
                    (from, tx, tz) -> {
                        if (a.respectAversion && PointInfluence.blocks(row,from.x(),from.y(),from.z(),tx,tz,radius))
                            return Double.NaN;
                        if (structureBlocks(level,row,from.x(),from.y(),from.z(),radius,height,tx-from.x(),0,tz-from.z()))
                            return Double.NaN;
                        return LevelNavigation.trace(level,row,zones,groundIds,from.x(),from.y(),from.z(),
                                tx,tz,radius,height,row.ground,a.away.active,false);
                    },
                    () -> visits[0]++ < 512 && System.nanoTime() < deadline);
            long finished = System.nanoTime();
            detourNanosLeft -= finished - searchStart;
            if (path.isEmpty() && finished >= deadline) {
                // A preempted search is inconclusive. Keep the goal and retry on a later budget.
                a.detourCooldown = serverTick + 2 + (a.index & 3);
                a.speed = 0;
                return false;
            }
            if (path.isEmpty() && !a.falling && a.speed == 0 && a.aggroUntil < serverTick
                    && a.hurtUntil < serverTick && overlap == 0) {
                a.failedDetours = Math.min(3, a.failedDetours + 1);
                a.detourCooldown += 4L * a.failedDetours;
            } else {
                a.failedDetours = 0;
            }
            if (!path.isEmpty()) {
                a.detour.clear();
                a.detour.addAll(path);
                a.detourIdx = 0;
                a.detourUntil = serverTick + 100;
                CrowdDetour.Point first = a.detour.get(0);
                double fdx = first.x() - a.x, fdz = first.z() - a.z;
                if (Math.hypot(fdx, fdz) > 1e-4) {
                    double dh = Math.atan2(fdx, fdz);
                    if (moveActorWithSlide(level, row, zones, groundIds, a, dh, effSpeed, dt, radius, height, overlap)) {
                        a.stuckTicks = 0;
                        return true;
                    }
                }
            }
        }

        if (flexibleGoal && a.stuckTicks >= 24 && a.failedDetours >= 2) {
            a.detour.clear();
            a.goalX = Double.NaN;
            a.goalZ = Double.NaN;
        }
        a.speed = 0f;
        return false;
    }

    private static boolean trySidestepNeighbor(ServerLevel level, CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                               Set<String> groundIds, ServerActor a,
                                               double desiredHeading, double speed, double dt,
                                               double radius, double height, double overlap) {
        double step = Math.min(0.28, Math.max(0.05, speed * dt));
        int pref = serverTick <= a.crowdPassUntil && a.crowdPassSide != 0 ? a.crowdPassSide : a.turnSide;
        double[] angles = {Math.PI * 0.5, 0.95, 2.15};
        for (double mag : angles) {
            for (int dir : new int[]{pref, -pref}) {
                double sideAngle = desiredHeading + dir * mag;
                double dx = Math.sin(sideAngle) * step, dz = Math.cos(sideAngle) * step;
                if (a.body != null && !CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, dx, dz, overlap)) continue;
                double tx = a.x + dx, tz = a.z + dz;
                double ny = traceStep(level, row, zones, groundIds, a,
                        tx, tz, radius, height, row.ground, false, false);
                if (!Double.isFinite(ny)) continue;
                a.x = tx; a.y = ny; a.z = tz;
                a.crowdPassSide = dir;
                a.crowdPassUntil = serverTick + 16;
                a.speed = (float) (Math.hypot(dx, dz) / dt);
                if (combatActive() && a.body != null) SERVER_SPACING.reserve(a.body, tx, tz);
                return true;
            }
        }
        return false;
    }

    private static boolean moveActorWithSlide(ServerLevel level, CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                              Set<String> groundIds, ServerActor a,
                                              double targetHeading, double speed, double dt,
                                              double radius, double height, double overlap) {
        double step = speed * dt;

        // If trapped inside an inverted exclusion zone or outside area bounds, step cleanly inward/outward
        var hitZone = InvertedZones.zoneAt(zones, row, a.x, a.y, a.z, radius);
        if (hitZone != null) {
            double outYaw = InvertedZones.outwardHeading(hitZone, a.x, a.z, a.index);
            double tx = a.x + Math.sin(outYaw) * step, tz = a.z + Math.cos(outYaw) * step;
            double nextY = traceStep(level, row, zones, groundIds, a,
                    tx, tz, radius, height, row.ground, false, true);
            if (Double.isFinite(nextY) && (a.away.active || PathBranches.insideTravelArea(row, tx, tz, radius))) {
                a.x = tx; a.y = nextY; a.z = tz;
                a.heading = wrapAngle(outYaw);
                a.yaw = (float) turnTowards(a.yaw, a.heading, 0.45);
                a.speed = (float) speed;
                if (combatActive() && a.body != null) SERVER_SPACING.reserve(a.body, tx, tz);
                return true;
            }
        }
        if (!a.away.active && !PathBranches.insideTravelArea(row, a.x, a.z, radius)) {
            double[] proj = PathBranches.project(row, a.x, a.z, radius);
            if (proj != null) {
                double dx = proj[0] - a.x, dz = proj[1] - a.z;
                double dist = Math.hypot(dx, dz);
                if (dist > 1e-4) {
                    double inYaw = Math.atan2(dx, dz);
                    double tx = a.x + Math.sin(inYaw) * Math.min(step, dist);
                    double tz = a.z + Math.cos(inYaw) * Math.min(step, dist);
                    double nextY = traceStep(level, row, zones, groundIds, a,
                            tx, tz, radius, height, row.ground, true, true);
                    if (Double.isFinite(nextY)) {
                        a.x = tx; a.y = nextY; a.z = tz;
                        a.heading = wrapAngle(inYaw);
                        a.yaw = (float) turnTowards(a.yaw, a.heading, 0.45);
                        a.speed = (float) speed;
                        if (combatActive() && a.body != null) SERVER_SPACING.reserve(a.body, tx, tz);
                        return true;
                    }
                }
            }
        }

        boolean reversing = Math.abs(wrapAngle(targetHeading - a.heading)) > 1.20;
        double[] turns = (serverTick <= a.crowdPassUntil && a.crowdPassSide < 0) ? AVOID_TURNS_LEFT : AVOID_TURNS;
        double maxTurn = Math.max(0.35, 3.5 * dt);
        boolean blockedByCrowd = false;
        double prev = Double.NaN;
        int alternatives = a.period == 4 ? 1 : a.period == 2 ? 3 : turns.length;
        for (int i = 0; i < alternatives; i++) {
            double turn = turns[i];
            double heading = turn == 0
                    ? (reversing ? targetHeading : turnTowards(a.heading, targetHeading, maxTurn))
                    : wrapAngle(targetHeading + turn);
            if (Double.isFinite(prev) && Math.abs(heading - prev) < 0.01) continue;
            prev = heading;
            double dx = Math.sin(heading) * step, dz = Math.cos(heading) * step;
            if (a.body != null && !NEIGHBORS.isEmpty() && !CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, dx, dz, overlap)) {
                blockedByCrowd = true;
                dx *= 0.40;
                dz *= 0.40;
                if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, dx, dz, overlap)) continue;
            }
            if (blockedByCrowd && turn != 0) {
                a.crowdPassSide = turn < 0 ? -1 : 1;
                a.crowdPassUntil = serverTick + 16;
            }
            double tx = a.x + dx, tz = a.z + dz;
            double nextY = traceStep(level, row, zones, groundIds, a,
                    tx, tz, radius, height, row.ground, false, false);
            if (!Double.isFinite(nextY)) continue;

            // Commit to a stationary turn only after the candidate step clears terrain and neighbours.
            if (reversing && Math.abs(wrapAngle(heading - a.heading)) > 1.20) {
                a.heading = turnTowards(a.heading, heading, Math.max(0.32, 6.5 * dt));
                a.yaw = (float) turnTowards(a.yaw, a.heading, 0.45);
                a.speed = 0f;
                return true;
            }
            double distMoved = Math.hypot(tx - a.x, tz - a.z);
            a.x = tx; a.y = nextY; a.z = tz;
            a.heading = heading;
            a.yaw = (float) turnTowards(a.yaw, heading, 0.45);
            a.speed = (float) (distMoved / dt);
            if (combatActive() && a.body != null) SERVER_SPACING.reserve(a.body, tx, tz);
            return true;
        }
        a.speed = 0f;
        return false;
    }

    private static boolean structureBlocks(ServerLevel level, CrowdData.Emitter row, double x, double y, double z,
                                            double r, double h, double dx, double dy, double dz) {
        var obstacles = structures.get(level);
        return obstacles != null && obstacles.active && obstacles.blocks(level,row,x,y,z,r,h,dx,dy,dz);
    }

    private static double traceStep(ServerLevel level, CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                    Set<String> ids, ServerActor a, double tx, double tz, double r, double h,
                                    boolean ground, boolean freeRoute, boolean avoiding) {
        freeRoute |= a.away.active;
        if (structureBlocks(level,row,a.x,a.y,a.z,r,h,tx-a.x,0,tz-a.z)) return Double.NaN;
        if (a.respectAversion && PointInfluence.blocks(row,a.x,a.y,a.z,tx,tz,r)) return Double.NaN;
        if (a.stand.flatCell && ids.isEmpty() && a.stand.matches(tx, a.y, tz, serverTick)
                && a.stand.sameColumn(a.x, a.z)
                && (freeRoute || PathBranches.travelSegment(row, a.x, a.z, tx, tz, r, avoiding))
                && !InvertedZones.blocksStep(zones, row, a.x, a.y, a.z, tx, tz, r)) return a.y;
        double y = LevelNavigation.trace(level, row, zones, ids, a.x, a.y, a.z, tx, tz, r, h, ground, freeRoute, avoiding);
        if (Double.isFinite(y) || a.period != 1 || serverTick < a.nextDoorScan || a.floating) return y;
        a.nextDoorScan = serverTick + 4;
        var door = CrowdDoors.openableClosedInPath(level, a.x, a.y, a.z, r, h, tx, tz);
        if (door == null || !CrowdDoors.tryOpenServer(level, level.getGameTime(), door)) return Double.NaN;
        return LevelNavigation.trace(level, row, zones, ids, a.x, a.y, a.z, tx, tz, r, h, ground, freeRoute, avoiding);
    }

    private static double snapFloor(ServerLevel level, double x, double y, double z) {
        double snapped = LevelNavigation.spawnFloor(level, null, null, Set.of(), x, y, z, BODY_RADIUS, 1.8, y - 6, y + 6);
        return Double.isFinite(snapped) ? snapped : y;
    }

    private static ServerPlayer findPlayerById(List<ServerPlayer> players, int id) {
        for (ServerPlayer sp : players) if (sp.getId() == id) return sp;
        return null;
    }

    private static boolean serverHasRangedWeapon(CrowdData.Emitter row, int index) {
        var choice = TaczProfile.choice(row, index);
        if (choice == null || choice.empty()) return false;
        String id = choice.item();
        return choice.gun() != null || id.startsWith("tacz:")
                || "minecraft:bow".equals(id) || "minecraft:crossbow".equals(id) || "minecraft:trident".equals(id);
    }

    private static CrowdTeams.CombatRole serverUnitCombatRole(CrowdData.Emitter row, int index) {
        return CrowdRoster.effectiveCombatRole(row, index, serverHasRangedWeapon(row, index));
    }

    private static boolean serverCanRetaliate(CrowdData.Emitter row, ServerActor a) {
        if (row == null || a == null) return false;
        CrowdTeams.CombatRole explicit = CrowdRoster.combatRole(row, a.index);
        if (explicit == CrowdTeams.CombatRole.FLEE) return false;
        if (explicit == CrowdTeams.CombatRole.RANGED || explicit == CrowdTeams.CombatRole.MELEE) return true;
        return a.team != null;
    }

    private static boolean canReachTarget(ServerLevel level, ServerGroup g, ServerActor a, LivingEntity target) {
        if (target instanceof ServerPlayer p) {
            if (!combatPeer(p)) return false;
            var viewer = g.viewers.get(p.getUUID());
            if (viewer == null || !viewer.hasActor(a.index) || p.isSpectator()) return false;
        }
        return level.clip(new ClipContext(new Vec3(a.x, a.y + 1.4, a.z), target.getEyePosition(),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target)).getType() == HitResult.Type.MISS;
    }

    private static void clearAggro(ServerActor a) {
        a.aggroUntil = Long.MIN_VALUE;
        a.aggroPlayerId = -1;
        a.away.unseenSince = -1;
        a.alertRetry = serverTick + 40;
        a.outsideSince = -1;
        a.detour.clear();
        if (a.team != null) a.team.leaderIndex = -1;
    }

    /** O(1)-budget sight witness: checks at most 4 nearby walkers every 5 ticks per active wanted player. */
    private static void sampleServerWantedSight(MinecraftServer server) {
        var wantedPlayers = WantedTracker.SERVER.activeWantedPlayers(serverTick);
        if (wantedPlayers.isEmpty() || GROUPS.isEmpty()) return;
        for (ServerLevel level : server.getAllLevels()) {
            String dim = level.dimension().location().toString();
            for (int pid : wantedPlayers) {
                Entity ent = level.getEntity(pid);
                if (!(ent instanceof ServerPlayer sp) || !sp.isAlive() || sp.isSpectator() || !combatPeer(sp)) continue;
                int budget = 4;
                int skip = Math.floorMod(witnessCursor++, 7);
                int seenCount = 0;
                outer: for (ServerGroup g : GROUPS.values()) {
                    if (!dim.equals(g.dim) || g.emptyTicks > 0) continue;
                    for (ServerActor a : g.actors.values()) {
                        if (a.hidden || a.needsGroundSnap) continue;
                        if (sp.distanceToSqr(a.x, a.y, a.z) > WantedTracker.SIGHT_RANGE_SQ) continue;
                        if (seenCount++ < skip) continue;
                        if (level.clip(new ClipContext(new Vec3(a.x, a.y + 1.5, a.z), sp.getEyePosition(),
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, sp)).getType() == HitResult.Type.MISS) {
                            WantedTracker.SERVER.markSeenAllScopes(pid, serverTick);
                            break outer;
                        }
                        if (--budget <= 0) break outer;
                    }
                }
            }
        }
    }

    private static void checkAggro(ServerLevel level, ServerGroup group, ServerActor a) {
        if (a.aggroPlayerId < 0) return;
        if (!combatActive()) {
            clearAggro(a);
            return;
        }
        // Civilians use short panic timer only; once expired they return to layout cleanly.
        if (a.team == null && !serverCanRetaliate(group.source, a)) {
            Entity target = level.getEntity(a.aggroPlayerId);
            if (a.aggroUntil < serverTick || !(target instanceof LivingEntity living)
                    || !living.isAlive() || living.isSpectator()
                    || (living instanceof ServerPlayer p && !combatPeer(p))) {
                clearAggro(a);
            }
            return;
        }
        // Armed formations select highest cumulative damage target from WantedTracker.
        String scope = WantedTracker.SERVER.scopeFor(group.source, a.x, a.z);
        int picked = WantedTracker.SERVER.pickTarget(scope, level, a.x, a.y, a.z, a.aggroPlayerId, serverTick,
                living -> !(living instanceof ServerPlayer p) || combatPeer(p));
        if (picked >= 0) {
            a.aggroPlayerId = picked;
            Entity target = level.getEntity(picked);
            if (target instanceof LivingEntity living && living.isAlive() && !living.isSpectator()) {
                if ((serverTick + a.index) % 10 == 0) {
                    boolean visible = living.distanceToSqr(a.x, a.y, a.z) <= WantedTracker.SIGHT_RANGE_SQ
                            && level.clip(new ClipContext(new Vec3(a.x, a.y + 1.4, a.z), living.getEyePosition(),
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, living)).getType() == HitResult.Type.MISS;
                    if (visible) WantedTracker.SERVER.markSeenAllScopes(picked, serverTick);
                }
                a.aggroUntil = serverTick + 60;
                a.outsideSince = -1;
                return;
            }
        }
        clearAggro(a);
    }

    private static void updateVisitors(ServerGroup g, List<ServerPlayer> players) {
        if (INFLUENCE.isEmpty()) { g.entered.clear(); return; }
        g.entered.keySet().removeIf(id -> players.stream().noneMatch(p -> p.getUUID().equals(id)));
        for (ServerPlayer p : players) {
            UUID id = p.getUUID();
            if (INFLUENCE.containsKey(id) && p.isAlive() && !p.isSpectator()
                    && p.getY() >= g.minY - 4 && p.getY() <= g.maxY + 4
                    && PathBranches.insideTravelArea(g.source, p.getX(), p.getZ(), 0)) {
                g.entered.putIfAbsent(id, serverTick);
            } else g.entered.remove(id);
        }
    }

    private static boolean interact(ServerLevel level, ServerGroup g, List<InvertedZones.Zone> zones,
                                    ServerActor a, List<ServerPlayer> players, double speed, double dt) {
        ServerPlayer best = null;
        int mode = 0;
        double nearest = Double.MAX_VALUE;
        for (ServerPlayer p : players) {
            int r = INFLUENCE.getOrDefault(p.getUUID(), 0);
            if (r == 0 || p.isSpectator() || !p.isAlive()) continue;
            double d2 = p.distanceToSqr(a.x, a.y, a.z);
            if (d2 > r * r || d2 >= nearest) continue;
            var entered = g.entered.get(p.getUUID());
            boolean noticed = entered != null && serverTick - entered >= PlayerApproach.noticeDelay(a.index, r);
            if (!noticed && !PlayerApproach.perceptive(a.index) && a.followingId != p.getId()
                    && !PlayerApproach.seesDirection(a.yaw, p.getX()-a.x, p.getZ()-a.z, false)) continue;
            if (a.observedId != p.getId() || serverTick >= a.checkSight) {
                a.observedId = p.getId();
                a.checkSight = serverTick + 4 + (a.index & 3);
                a.canSee = level.clip(new ClipContext(new Vec3(a.x, a.y + 1.4, a.z), p.getEyePosition(),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
            }
            if (a.canSee) { nearest = d2; best = p; mode = r; }
        }
        int id = best == null ? -1 : best.getId();
        if (id != a.followingId || Integer.signum(mode) != a.interactionMode) {
            a.detour.clear();
            a.followingId = id;
            a.pursuit = 0;
            a.retreatRunning = false;
            if (best != null) { a.lastPlayerX = best.getX(); a.lastPlayerZ = best.getZ(); }
            a.interactionMode = Integer.signum(mode);
        }
        if (best == null) return false;
        double dx = best.getX() - a.x, dz = best.getZ() - a.z;
        double distance = Math.hypot(dx, dz);
        if (mode > 0) {
            double previous = Math.hypot(a.lastPlayerX-a.x,a.lastPlayerZ-a.z);
            a.pursuit = CrowdPace.pursuit(a.pursuit,previous-distance,dt);
            a.retreatRunning = CrowdPace.escapeRunning(a.retreatRunning,a.pursuit,distance,mode,.28+(a.index&3)*.08);
            a.lastPlayerX = best.getX();
            a.lastPlayerZ = best.getZ();
            if (a.retreatRunning) speed = Math.max(speed,3.5);
        }
        double bearing = distance > .01 ? Math.atan2(dx, dz) : a.yaw;
        double travel = mode < 0 ? distance - (PlayerApproach.HOLD_DISTANCE + (a.index % 5) * .14) : -4;
        float oldYaw = a.yaw;
        if (Math.abs(travel) <= .14) a.speed = 0;
        else {
            double advance = Math.clamp(travel, -4, 4);
            double[] goal = clampInsideServerArea(g.source, zones, a.x + Math.sin(bearing)*advance,
                    a.y, a.z + Math.cos(bearing)*advance);
            if (Math.hypot(goal[0]-a.x, goal[1]-a.z) < .1) a.speed = 0;
            else navigateActorToward(level, g, zones, a, goal[0], goal[1],
                    Math.min(Math.abs(travel)/dt, speed * (PlayerApproach.perceptive(a.index) ? 1.5 : 1.12)), dt, null, false);
        }
        if (CrowdPace.facesPlayer(CrowdPace.style(a.index), mode < 0, a.retreatRunning))
            a.yaw = (float) turnTowards(oldYaw, bearing, dt * 6);
        return true;
    }

    private static void broadcastGroup(List<ServerPlayer> players, ServerGroup g, int totalCount, long worldDay) {
        var syncActors = new ArrayList<LayoutPayloads.SyncActor>(Math.min(totalCount, g.actors.size()));
        for (ServerActor a : g.actors.values()) {
            if (a.index >= totalCount || a.needsGroundSnap || a.hidden) continue;
            Long d = g.deadDay.get(a.index);
            if (d != null && d == worldDay) continue;
            syncActors.add(new LayoutPayloads.SyncActor(
                    a.index, a.x, a.bed != null ? a.bed.y() : a.seat == null ? a.y : seatAnchor(a), a.z,
                    (float)a.panic.facing(a.x,a.z,a.yaw),
                    a.panic.crouching ? CrowdPanic.CROUCH : a.bed != null ? CrowdSeat.SLEEPING : a.seat == null ? a.speed : CrowdSeat.SITTING,
                    a.hurtUntil >= serverTick, a.aggroUntil >= serverTick, a.aggroPlayerId, a.panic.active));
        }
        var syncDeaths = new ArrayList<LayoutPayloads.SyncDeath>(g.deadSites.size());
        for (var entry : g.deadSites.entrySet()) {
            if (entry.getKey() >= totalCount) continue;
            Long d = g.deadDay.get(entry.getKey());
            if (d == null || d != worldDay) continue;
            DeathPos p = entry.getValue();
            syncDeaths.add(new LayoutPayloads.SyncDeath(entry.getKey(), p.x(), p.y(), p.z()));
        }
        for (ServerPlayer sp : players) {
            if (!participates(sp)) continue;
            var tracker = g.viewers.computeIfAbsent(sp.getUUID(), ignored -> new CrowdSyncTracker());
            var packet = tracker.update(g.dim, g.id, totalCount, worldDay, serverTick,
                    sp.getX(), sp.getY(), sp.getZ(), syncActors, syncDeaths);
            if (packet == null) continue;
            PacketDistributor.sendToPlayer(sp, packet);
            recordNetSend(CrowdWireSize.syncPacketWireBytes(packet), 1, packet.actors().size());
        }
    }

    private static void syncToPlayer(MinecraftServer server, ServerPlayer player) {
        String dim = player.serverLevel().dimension().location().toString();
        long day = Math.floorDiv(player.serverLevel().getDayTime(), 24000L);
        double range = syncRange(server);
        double rangeSq = range * range;
        PathBranches.enterServerScope(ServerCrowdStore.emitters(), ServerCrowdStore.revision());
        try {
            for (ServerGroup g : GROUPS.values()) {
                if (!dim.equals(g.dim) || g.source == null) continue;
                double cx = Math.clamp(player.getX(), g.minX, g.maxX);
                double cz = Math.clamp(player.getZ(), g.minZ, g.maxZ);
                double dx = player.getX() - cx, dz = player.getZ() - cz;
                if (dx * dx + dz * dz <= rangeSq) {
                    int count = g.activeLimit;
                    g.viewers.remove(player.getUUID());
                    broadcastGroup(List.of(player), g, count, day);
                    g.syncedPlayers.add(player.getUUID());
                }
            }
        } finally {
            PathBranches.exitServerScope();
        }
    }

    private static boolean presentActor(ServerGroup group, ServerActor actor, long worldDay) {
        return group != null && group.emptyTicks == 0 && actor != null && actor.index < group.activeLimit
                && !actor.hidden && !actor.needsGroundSnap && !Objects.equals(group.deadDay.get(actor.index), worldDay);
    }

    static void handleClientHit(ServerPlayer sender, LayoutPayloads.CrowdHitRequest req) {
        if (!combatActive() || !combatPeer(sender) || !sender.isAlive() || sender.isSpectator()) return;
        ServerLevel level = sender.serverLevel();
        String dim = level.dimension().location().toString();
        if (!dim.equals(req.dim())) return;
        ServerGroup g = GROUPS.get(dim + ":" + req.emitterId());
        if (g == null) return;
        ServerActor a = g.actors.get(req.actorIndex());
        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
        if (!presentActor(g, a, worldDay) || sender.distanceToSqr(a.x, a.y, a.z) > 128.0 * 128.0) return;
        if (!Float.isFinite(req.damage()) || !Float.isFinite(req.kbFactor())
                || !Float.isFinite(req.dirX()) || !Float.isFinite(req.dirY()) || !Float.isFinite(req.dirZ())
                || !Float.isFinite(req.srcX()) || !Float.isFinite(req.srcY()) || !Float.isFinite(req.srcZ())) return;
        Vec3 dir = new Vec3(req.dirX(), req.dirY(), req.dirZ());
        if (dir.lengthSqr() < 1e-6) dir = new Vec3(0, 0, 1);
        else dir = dir.normalize();
        Vec3 src = new Vec3(req.srcX(), req.srcY(), req.srcZ());
        float damage = Math.clamp(req.damage(), 0.25f, 80.0f);
        float kb = Math.clamp(req.kbFactor(), 0.1f, 8.0f);
        List<ServerPlayer> players = findNearbyPlayers(level, g, syncRange(level.getServer()));
        applyServerHitInternal(level, g, a, req.bloodKind() == 2 ? -1 : sender.getId(), req.partOrdinal(), damage, kb,
                req.allowDismember(), req.explosive(), req.bloodKind(), src, dir, players);
    }

    /** Server-authoritative crowd walker melee or TaCZ gunfire strike for both singleplayer and multiplayer servers. */
    static void handleWalkerStrike(ServerPlayer sender, LayoutPayloads.CrowdStrikeRequest req) {
        if (!combatActive() || !combatPeer(sender) || !sender.isAlive() || req == null) return;
        ServerLevel level = sender.serverLevel();
        String dim = level.dimension().location().toString();
        if (!dim.equals(req.dim())) return;
        Entity target = level.getEntity(req.targetEntityId());
        if (!(target instanceof LivingEntity le) || !le.isAlive()) return;
        Vec3 muzzle = new Vec3(req.muzzleX(), req.muzzleY(), req.muzzleZ());
        if (!Double.isFinite(muzzle.x) || !Double.isFinite(muzzle.y) || !Double.isFinite(muzzle.z)) return;
        if (sender.distanceToSqr(le) > 96.0 * 96.0 && sender.distanceToSqr(muzzle) > 96.0 * 96.0) return;
        if (le.distanceToSqr(muzzle) > 48.0 * 48.0) return;

        var attacker = attackingMember(level, dim, req.emitterId(), req.actorIndex());
        if (attacker == null || attacker.aggroPlayerId != req.targetEntityId()) return;
        if (le instanceof ServerPlayer victim && victim != sender) return;
        if (muzzle.distanceToSqr(attacker.x, attacker.y + 1.4, attacker.z) > 9
                || !canReachTarget(level, GROUPS.get(dim + ":" + req.emitterId()), attacker, le)) return;

        if (!Float.isFinite(req.damage())) return;
        float dmg = Math.clamp(req.damage(), 0f, 30.0f);
        float kbX = Float.isFinite(req.kbX()) ? Math.clamp(req.kbX(), -1.5f, 1.5f) : 0f;
        float kbY = Float.isFinite(req.kbY()) ? Math.clamp(req.kbY(), -0.5f, 0.8f) : 0f;
        float kbZ = Float.isFinite(req.kbZ()) ? Math.clamp(req.kbZ(), -1.5f, 1.5f) : 0f;
        if (le instanceof ServerPlayer sp && (sp.isCreative() || sp.isSpectator())) return;

        TaczProfile profile = null;
        Component groupName;
        PathBranches.enterServerScope(ServerCrowdStore.emitters(), ServerCrowdStore.revision());
        try {
            var row = GROUPS.get(dim + ":" + req.emitterId()).source;
            groupName = CrowdAttribution.group(row, req.actorIndex());
            if (req.isGun()) profile = TaczProfile.lookup(row, req.actorIndex());
        } finally {
            PathBranches.exitServerScope();
        }
        if (req.isGun()) {
            if (profile == null) {
                var row = GROUPS.get(dim + ":" + req.emitterId()).source;
                if (!serverHasRangedWeapon(row, req.actorIndex())) return;
                dmg = Math.clamp(dmg, 0f, 6.0f);
            } else {
                kbX = Math.clamp(kbX, -.018f, .018f);
                kbZ = Math.clamp(kbZ, -.018f, .018f);
                kbY = 0f;
            }
        }
        if (dmg <= .01f || !le.hurt(CrowdAttribution.named(attackDamageSource(level, req.isGun(), muzzle.x, muzzle.y, muzzle.z), groupName), dmg)) return;
        if (profile != null) profile.apply(le);
        if (Math.abs(kbX) > 1e-4f || Math.abs(kbY) > 1e-4f || Math.abs(kbZ) > 1e-4f) {
            le.push(kbX, kbY, kbZ);
            le.hurtMarked = true;
        }
    }

    private static ServerActor attackingMember(ServerLevel level, String dim, String layout, int index) {
        ServerGroup group = GROUPS.get(dim + ":" + layout);
        ServerActor actor = group == null ? null : group.actors.get(index);
        return presentActor(group, actor, Math.floorDiv(level.getDayTime(), 24000L))
                && (actor.team != null || serverCanRetaliate(group.source, actor))
                && serverUnitCombatRole(group.source, actor.index) != CrowdTeams.CombatRole.FLEE
                && serverTick >= actor.recoverAt && actor.aggroUntil >= serverTick ? actor : null;
    }

    /** Relays crowd gunfire muzzle/tracer/bullet-hole FX to other nearby players in multiplayer. */
    static void handleWalkerGunFx(ServerPlayer sender, LayoutPayloads.CrowdGunFxRequest req) {
        if (!combatActive() || !combatPeer(sender) || req == null) return;
        MinecraftServer server = sender.getServer();
        if (server != null && server.isSingleplayer()) return;
        ServerLevel level = sender.serverLevel();
        String dim = level.dimension().location().toString();
        if (!dim.equals(req.dim())) return;
        if (sender.distanceToSqr(req.muzzleX(), req.muzzleY(), req.muzzleZ()) > 96.0 * 96.0) return;

        if (attackingMember(level, dim, req.emitterId(), req.actorIndex()) == null) return;
        var bcast = new LayoutPayloads.CrowdGunFxBroadcast(
                req.dim(), req.emitterId(), req.actorIndex(),
                req.muzzleX(), req.muzzleY(), req.muzzleZ(),
                req.endX(), req.endY(), req.endZ(),
                req.hasBlockHit(), req.blockPos(), req.hitFaceOrdinal());
        int sent = 0;
        for (ServerPlayer sp : level.players()) {
            if (sp == sender || !combatPeer(sp) || !sp.connection.hasChannel(LayoutPayloads.CrowdGunFxBroadcast.TYPE)) continue;
            double r = syncRange(level.getServer());
            if (sp.distanceToSqr(req.muzzleX(), req.muzzleY(), req.muzzleZ()) <= r * r) {
                PacketDistributor.sendToPlayer(sp, bcast);
                sent++;
            }
        }
        recordNetSend(CrowdWireSize.gunFxBroadcastWireBytes(bcast), sent, 0);
    }

    private static DamageSource attackDamageSource(ServerLevel level, boolean isGun, double sx, double sy, double sz) {
        Vec3 pos = new Vec3(sx, sy, sz);
        var reg = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        if (isGun) {
            var bulletHolder = reg.getHolder(TACZ_BULLET_DAMAGE);
            if (bulletHolder.isPresent()) {
                return new DamageSource(bulletHolder.get(), pos);
            }
            var projHolder = reg.getHolder(DamageTypes.ARROW);
            if (projHolder.isPresent()) {
                return new DamageSource(projHolder.get(), pos);
            }
        } else {
            var meleeHolder = reg.getHolder(DamageTypes.MOB_ATTACK);
            if (meleeHolder.isPresent()) {
                return new DamageSource(meleeHolder.get(), pos);
            }
        }
        return level.damageSources().generic();
    }

    /** Dedicated/server-compute hostile mob melee, skeleton arrow shooting, and arrow impacts on virtual actors. */
    private static void stepHostileMobsForGroup(ServerLevel level, ServerGroup g, List<InvertedZones.Zone> zones,
                                                long worldDay, List<ServerPlayer> players) {
        AABB groupBox = new AABB(g.minX - 24.0, g.baseY - 12.0, g.minZ - 24.0,
                g.maxX + 24.0, g.baseY + 16.0, g.maxZ + 24.0);
        List<Mob> hostiles = level.getEntitiesOfClass(Mob.class, groupBox, m -> m instanceof Enemy && m.isAlive());
        if (!hostiles.isEmpty()) {
            if (SERVER_MONSTER_HIT_CD.size() > 256 && (serverTick & 63L) == 0L) {
                SERVER_MONSTER_HIT_CD.values().removeIf(t -> serverTick - t > 200L);
            }
            for (Mob mob : hostiles) {
                if (!PathBranches.insideTravelArea(g.source, mob.getX(), mob.getZ(), -0.5)) continue;
                ServerActor nearest = null;
                double bestSq = 18.0 * 18.0;
                for (ServerActor a : g.actors.values()) {
                    if (!presentActor(g, a, worldDay)) continue;

                    if (Math.abs(a.y - mob.getY()) > 4.5) continue;
                    double dSq = mob.distanceToSqr(a.x, a.y, a.z);
                    if (dSq < bestSq) {
                        bestSq = dSq;
                        nearest = a;
                    }
                }
                if (nearest == null) continue;
                if (bestSq <= 1.85 * 1.85 && Math.abs(nearest.y - mob.getY()) <= 1.85) {
                    Long prev = SERVER_MONSTER_HIT_CD.get(mob.getId());
                    if (prev == null || serverTick - prev >= 22) {
                        SERVER_MONSTER_HIT_CD.put(mob.getId(), serverTick);
                        mob.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                        Vec3 src = mob.getEyePosition();
                        Vec3 dst = new Vec3(nearest.x, nearest.y + 1.0, nearest.z);
                        Vec3 dir = dst.subtract(src);
                        dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : dir.normalize();
                        applyServerHitInternal(level, g, nearest, mob.getId(), 1, 4.0f, 0.85f, false, false, (byte) 0, src, dir, players);
                    }
                } else if (mob.getTarget() == null || !mob.getTarget().isAlive()) {
                    mob.getLookControl().setLookAt(nearest.x, nearest.y + 1.5, nearest.z, 30.0f, 30.0f);
                    if (mob instanceof RangedAttackMob && bestSq <= 13.5 * 13.5) {
                        mob.getNavigation().stop();
                        long lastShot = mob.getPersistentData().getLong("bustling_shot_tick");
                        if (mob.tickCount - lastShot >= 40) {
                            Vec3 eye = mob.getEyePosition();
                            Vec3 targetCenter = new Vec3(nearest.x, nearest.y + 1.25, nearest.z);
                            var clip = level.clip(new ClipContext(eye, targetCenter,
                                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
                            if (clip.getType() == HitResult.Type.MISS) {
                                mob.getPersistentData().putLong("bustling_shot_tick", mob.tickCount);
                                Arrow arrow = new Arrow(level, mob, new ItemStack(Items.ARROW), null);
                                double vx = targetCenter.x - eye.x;
                                double vz = targetCenter.z - eye.z;
                                double vy = targetCenter.y - eye.y + Math.hypot(vx, vz) * 0.18;
                                arrow.shoot(vx, vy, vz, 1.55f, 4.0f);
                                arrow.getPersistentData().putBoolean(CROWD_SHOT, true);
                                level.addFreshEntity(arrow);
                                mob.playSound(SoundEvents.SKELETON_SHOOT, 1.0f, 1.0f);
                            }
                        }
                    } else if ((serverTick & 3L) == 0L && (bestSq > 1.3 * 1.3 || Math.abs(nearest.y - mob.getY()) > 1.2)) {
                        mob.getNavigation().moveTo(nearest.x, nearest.y, nearest.z, 1.15);
                    }
                }
            }
        }

        List<AbstractArrow> arrows = level.getEntitiesOfClass(AbstractArrow.class, groupBox,
                arr -> arr.isAlive() && arr.getDeltaMovement().lengthSqr() >= 0.04 && arr.getOwner() instanceof Enemy);
        for (AbstractArrow arrow : arrows) {
            Vec3 pos = arrow.position();
            for (ServerActor a : g.actors.values()) {
                if (!presentActor(g, a, worldDay)) continue;

                AABB box = new AABB(a.x - 0.45, a.y, a.z - 0.45, a.x + 0.45, a.y + 1.85, a.z + 0.45);
                if (!box.contains(pos)) continue;
                Vec3 vel = arrow.getDeltaMovement();
                Vec3 dir = vel.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : vel.normalize();
                int ownerId = arrow.getOwner() != null ? arrow.getOwner().getId() : -1;
                applyServerHitInternal(level, g, a, ownerId, 1, 6.0f, 0.9f, false, false, (byte) 1,
                        pos.subtract(dir), dir, players);
                arrow.discard();
                break;
            }
        }
    }

    static void onServerProjectileSweep(ServerTickEvent.Post event) {
        if (!combatActive() || GROUPS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        Set<Integer> liveProjIds = new HashSet<>();
        for (ServerLevel level : server.getAllLevels()) {
            String dim = level.dimension().location().toString();
            List<ServerPlayer> players = level.players();
            if (players.isEmpty()) continue;
            List<ServerGroup> dimGroups = new ArrayList<>();
            for (ServerGroup g : GROUPS.values()) {
                if (dim.equals(g.dim) && g.emptyTicks == 0 && !g.actors.isEmpty()) dimGroups.add(g);
            }
            if (dimGroups.isEmpty()) continue;
            long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
            for (ServerGroup g : dimGroups) {
                AABB searchBox = new AABB(g.minX - 18, g.baseY - 12, g.minZ - 18, g.maxX + 18, g.baseY + 24, g.maxZ + 18);
                List<Projectile> projectiles = level.getEntitiesOfClass(Projectile.class, searchBox,
                        p -> p.isAlive() && p.getDeltaMovement().lengthSqr() >= 0.015
                                && !(p instanceof AbstractArrow arr && arr.onGround()));
                if (projectiles.isEmpty()) continue;
                double radius = LevelNavigation.actorRadius(g.source) + 0.22;
                double height = LevelNavigation.actorHeight(g.source);
                for (Projectile proj : projectiles) {
                    liveProjIds.add(proj.getId());
                    Vec3 vel = proj.getDeltaMovement();
                    Vec3 pos = proj.position();
                    Vec3 prev = new Vec3(proj.xo, proj.yo, proj.zo);
                    if (prev.distanceToSqr(pos) < 1e-4) prev = pos.subtract(vel);
                    Vec3 segEnd = pos.add(vel.scale(0.35));
                    Set<String> hitSet = SERVER_PROJ_HITS.get(proj.getId());
                    ServerActor bestActor = null;
                    Vec3 bestHitPos = null;
                    double bestDistSq = Double.POSITIVE_INFINITY;
                    for (ServerActor a : g.actors.values()) {
                        if (!presentActor(g, a, worldDay)) continue;
                        String key = g.id + "#" + a.index;
                        if (hitSet != null && hitSet.contains(key)) continue;
                        AABB box = new AABB(a.x - radius, a.y - 0.05, a.z - radius,
                                a.x + radius, a.y + height + 0.08, a.z + radius);
                        Vec3 hitPos = box.contains(prev) ? prev : box.clip(prev, segEnd).orElse(box.contains(pos) ? pos : null);
                        if (hitPos == null) continue;
                        double dSq = prev.distanceToSqr(hitPos);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            bestActor = a;
                            bestHitPos = hitPos;
                        }
                    }
                    if (bestActor == null) continue;
                    SERVER_PROJ_HITS.computeIfAbsent(proj.getId(), ignored -> new HashSet<>()).add(g.id + "#" + bestActor.index);
                    Vec3 dir = vel.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : vel.normalize();
                    double speed = Math.sqrt(vel.lengthSqr());
                    double relY = (bestHitPos.y - bestActor.y) / Math.max(0.5, height);
                    int partOrdinal = relY >= 0.78 ? 0 : (relY <= 0.36 ? 4 : 1);
                    float dmg;
                    float kb;
                    boolean explosive = false;
                    boolean allowDismember = false;
                    boolean discard = true;
                    if (proj instanceof ThrownTrident) {
                        dmg = 8.0f; kb = 1.15f; allowDismember = partOrdinal == 0; discard = false;
                    } else if (proj instanceof AbstractArrow arr) {
                        double base = Math.max(1.5, arr.getBaseDamage());
                        dmg = (float) Math.clamp(Math.ceil(speed * base) * (arr.isCritArrow() ? 1.35 : 1.0), 2.5, 24.0);
                        if (partOrdinal == 0) dmg = Math.min(26.0f, dmg * 1.25f);
                        kb = (float) Math.clamp(speed * 0.45, 0.55, 1.85);
                        allowDismember = dmg >= 10.0f;
                        discard = arr.getPierceLevel() <= 0;
                    } else if (proj instanceof AbstractHurtingProjectile) {
                        dmg = 9.0f; kb = 1.4f; explosive = true; allowDismember = true;
                    } else if (proj instanceof ThrowableItemProjectile) {
                        dmg = 1.5f; kb = 0.55f;
                    } else {
                        dmg = (float) Math.clamp(speed * 3.5, 2.0, 16.0);
                        kb = (float) Math.clamp(speed * 0.4, 0.5, 1.4);
                    }
                    Entity owner = proj.getOwner();
                    if (owner instanceof ServerPlayer sp && !combatPeer(sp)) continue;
                    int attackerId = owner != null ? owner.getId() : -1;
                    applyServerHitInternal(level, g, bestActor, attackerId, partOrdinal, dmg, kb,
                            allowDismember, explosive, (byte) 1, prev, dir, players);
                    if (discard) proj.discard();
                }
            }
        }
        SERVER_PROJ_HITS.keySet().retainAll(liveProjIds);
    }

    static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!combatActive()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        String dim = level.dimension().location().toString();
        Vec3 center = event.getExplosion().center();
        LivingEntity owner = event.getExplosion().getIndirectSourceEntity();
        if (owner instanceof ServerPlayer player && !combatPeer(player)) return;
        float power = Math.max(1.5f, event.getExplosion().radius());
        double radius = Math.max(3.0, power * 2.1);
        double rSq = radius * radius;
        float dmgBase = Math.max(12.0f, power * 6.5f);
        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);

        for (ServerGroup g : GROUPS.values()) {
            if (!dim.equals(g.dim) || g.activeLimit <= 0) continue;
            List<ServerPlayer> nearby = findNearbyPlayers(level, g, syncRange(level.getServer()));
            if (nearby.isEmpty()) continue;
            for (ServerActor a : g.actors.values()) {
                if (!presentActor(g, a, worldDay)) continue;

                Vec3 pos = new Vec3(a.x, a.y + 0.9, a.z);
                double dSq = pos.distanceToSqr(center);
                if (dSq > rSq) continue;
                double dist = Math.max(0.4, Math.sqrt(dSq));
                double falloff = 1.0 - dist / radius;
                Vec3 dir = pos.subtract(center);
                dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : dir.normalize();
                float dmg = (float) (dmgBase * falloff + 8.0);
                float kb = (float) (1.5 * falloff + 0.8);
                applyServerHitInternal(level, g, a, owner == null ? -1 : owner.getId(), 1, dmg, kb, true, true, (byte) 2, center, dir, nearby);
            }
        }
    }

    private static void applyServerHitInternal(ServerLevel level, ServerGroup g, ServerActor a, int attackerId,
                                               int partOrdinal, float damage, float kbFactor,
                                               boolean allowDismember, boolean explosive, byte bloodKind,
                                               Vec3 src, Vec3 dir, List<ServerPlayer> notifyPlayers) {
        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
        float prevHp = g.hp.getOrDefault(a.index, MAX_HP);
        float nextHp = Math.max(0f, prevHp - damage);
        g.hp.put(a.index, nextHp);
        boolean fatal = nextHp <= 0.001f;
        if (fatal) {
            g.deadDay.put(a.index, worldDay);
            g.deadSites.put(a.index, new DeathPos(a.x, a.y, a.z));
        } else {
            a.hurtUntil = serverTick + 6;
        }

        boolean groupAggro = false;
        if (attackerId >= 0) {
            Entity atkEnt = level.getEntity(attackerId);
            boolean isPlayer = atkEnt instanceof ServerPlayer;
            String scope = WantedTracker.SERVER.scopeFor(g.source, a.x, a.z);
            WantedTracker.SERVER.reportOffense(scope, attackerId, isPlayer, damage, serverTick);
            boolean isDistrict = JurisdictionZones.isJurisdictionScope(scope);
            long civilianUntil = serverTick + 200; // 10s local panic for civilians
            for (ServerGroup candidateGroup : GROUPS.values()) {
                if (!g.dim.equals(candidateGroup.dim) || candidateGroup.source == null) continue;
                boolean sameGroup = candidateGroup == g;
                if (!sameGroup) {
                    if (!isDistrict) continue;
                    String otherScope = WantedTracker.SERVER.scopeFor(candidateGroup.source,
                            (candidateGroup.minX + candidateGroup.maxX) * 0.5, (candidateGroup.minZ + candidateGroup.maxZ) * 0.5);
                    if (!scope.equals(otherScope)) continue;
                }
                for (ServerActor nearby : candidateGroup.actors.values()) {
                    if (!presentActor(candidateGroup, nearby, worldDay)) continue;
                    if (nearby.team != null || serverCanRetaliate(candidateGroup.source, nearby)) {
                        // Armed formations rally district-wide (if inside district) or within 16m of same group.
                        double dx = nearby.x - a.x, dz = nearby.z - a.z;
                        if (!isDistrict && (Math.abs(nearby.y - a.y) > 4.0 || dx * dx + dz * dz > 256.0)) continue;
                        int picked = WantedTracker.SERVER.pickTarget(scope, level, nearby.x, nearby.y, nearby.z,
                                nearby.aggroPlayerId, serverTick, living -> !(living instanceof ServerPlayer p) || combatPeer(p));
                        nearby.outsideSince = -1;
                        nearby.aggroPlayerId = picked >= 0 ? picked : attackerId;
                        nearby.aggroUntil = serverTick + 60;
                        groupAggro = true;
                    } else if (sameGroup) {
                        // Civilians NEVER lock to district-wide 60s wanted; local 16m / 10s panic only.
                        double dx = nearby.x - a.x, dz = nearby.z - a.z;
                        if (Math.abs(nearby.y - a.y) <= 4.0 && dx * dx + dz * dz <= 16.0 * 16.0) {
                            nearby.outsideSince = -1;
                            nearby.aggroPlayerId = attackerId;
                            nearby.aggroUntil = civilianUntil;
                            groupAggro = true;
                        }
                    }
                }
            }
        }

        broadcastImpact(g, a, attackerId, partOrdinal, damage, kbFactor, nextHp, fatal, groupAggro,
                allowDismember, explosive, bloodKind, src, dir, notifyPlayers);
    }

    private static void broadcastImpact(ServerGroup g, ServerActor a, int attackerId, int partOrdinal,
                                        float damage, float kbFactor, float nextHp, boolean fatal, boolean groupAggro,
                                        boolean allowDismember, boolean explosive, byte bloodKind, Vec3 src, Vec3 dir,
                                        List<ServerPlayer> notifyPlayers) {
        var bcast = new LayoutPayloads.CrowdHitBroadcast(
                g.dim, g.id, a.index, attackerId, partOrdinal, damage, kbFactor, nextHp, fatal,
                groupAggro, allowDismember, explosive, bloodKind,
                (float) a.x, (float) (a.y + 0.9), (float) a.z,
                (float) src.x, (float) src.y, (float) src.z,
                (float) dir.x, (float) dir.y, (float) dir.z);
        if (DEBUG_SYNC) {
            System.out.println("[Bustling-Debug] Server bcast CrowdHit id=" + g.id
                    + " idx=" + a.index + " attacker=" + attackerId
                    + " dmg=" + damage + " hp=" + nextHp + " fatal=" + fatal
                    + " players=" + notifyPlayers.size());
        }
        int sent = 0;
        for (ServerPlayer sp : notifyPlayers) {
            if (combatPeer(sp)) {
                PacketDistributor.sendToPlayer(sp, bcast);
                sent++;
            }
        }
        recordNetSend(CrowdWireSize.hitBroadcastWireBytes(bcast), sent, 0);
    }
}
