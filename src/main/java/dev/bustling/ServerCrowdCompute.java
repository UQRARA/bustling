package dev.bustling;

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
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.server.permission.PermissionAPI;
import net.minecraftforge.server.permission.events.PermissionGatherEvent;
import net.minecraftforge.server.permission.nodes.PermissionNode;
import net.minecraftforge.server.permission.nodes.PermissionTypes;

/**
 * Server-authoritative crowd simulation, standard CrowdNpcEntity lifecycle,
 * hostile mob targeting, formation retaliation, and multiplayer synchronization.
 * Pure common/server code: zero client class imports so dedicated servers load cleanly.
 */
public final class ServerCrowdCompute {
    private static final float MAX_HP = 20.0f; // 10 hearts matching standard living entities
    private static final double SYNC_RANGE = 112.0;
    private static final double BODY_RADIUS = 0.30;
    private static final double ENTITY_SPAWN_RANGE = 46.0;
    private static final double ENTITY_DESPAWN_RANGE = 58.0;
    private static final int MAX_LIVE_ENTITIES_PER_LEVEL = 64;
    private static final double FEAR_RADIUS = 12.0;
    private static final ResourceKey<net.minecraft.world.damagesource.DamageType> TACZ_BULLET_DAMAGE =
            ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation("tacz", "bullet"));
    private static final Map<Integer, Long> SERVER_MONSTER_HIT_CD = new HashMap<>();

    static final PermissionNode<Boolean> PERM_SERVER_COMPUTE = new PermissionNode<>(
            "bustling", "command.servercompute", PermissionTypes.BOOLEAN,
            (player, uuid, ctx) -> player != null && player.hasPermissions(2));

    private static volatile boolean enabled;
    private static volatile boolean localSingleplayerCombat;
    private static long serverTick;
    private static final Map<String, ServerGroup> GROUPS = new HashMap<>();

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
        double escapeHeading = Double.NaN;
        long escapeHeadingUntil = Long.MIN_VALUE;
        double panicBias;
        long panicBiasUntil = Long.MIN_VALUE;
        long collisionCooldown = Long.MIN_VALUE;
        float speed;
        long nextTurnTick;
        boolean formation;
        boolean idleSpawn;
        CrowdNpcEntity entity;
        ServerTeam team;
        int slotIndex;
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
            this.yaw = yaw;
            this.heading = yaw;
            this.formation = formation;
            this.turnSide = (index & 1) == 0 ? 1 : -1;
        }
    }

    private static final class ServerTeam {
        final int first;
        final int[] members;
        final List<CrowdTeams.Slot> slots;
        final double spacing;
        final FormationTrail trail = new FormationTrail();
        double x, y, z, yaw;
        int roadIdx;
        double roadProgress;
        int roadDirection = 1;
        double laneOffset;
        List<double[]> route = List.of();
        boolean routeLoop;
        int wpIdx, wpDir = 1;
        boolean idleSpawn;

        ServerTeam(int[] members, CrowdTeams.Pattern pattern, double spacing) {
            this.first = members[0];
            this.members = members;
            this.slots = pattern.slots();
            this.spacing = spacing;
        }
    }

    private static final class ServerGroup {
        final String key;
        final String dim;
        final String id;
        CrowdData.Emitter source;
        long signature;
        double minX, maxX, minZ, maxZ, baseY;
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

    static boolean combatEntitiesActive(MinecraftServer server) {
        return false;
    }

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

    static boolean isReplayServer(MinecraftServer server) {
        return server != null && "com.moulberry.flashback.playback.ReplayServer".equals(server.getClass().getName());
    }

    static void onServerStarting(ServerStartingEvent event) {
        resetRuntime();
        if (isReplayServer(event.getServer())) {
            enabled = false;
            localSingleplayerCombat = false;
            return;
        }
        enabled = loadFlag(event.getServer());
    }

    static void onServerStopped(ServerStoppedEvent event) {
        resetRuntime();
        enabled = false;
        localSingleplayerCombat = false;
    }

    private static void resetRuntime() {
        discardAllEntities();
        GROUPS.clear();
        SERVER_MONSTER_HIT_CD.clear();
        serverTick = 0;
    }

    private static void discardAllEntities() {
        for (ServerGroup g : GROUPS.values()) {
            for (ServerActor a : g.actors.values()) {
                if (a.entity != null && a.entity.isAlive()) {
                    a.entity.discard();
                }
                a.entity = null;
            }
        }
    }

    private static Path flagFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data/bustling-servercompute.txt");
    }

    private static boolean loadFlag(MinecraftServer server) {
        try {
            Path p = flagFile(server);
            if (!Files.isRegularFile(p)) return false;
            return Files.readString(p, StandardCharsets.UTF_8).contains("enabled=true");
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static void saveFlag(MinecraftServer server, boolean val) {
        try {
            Path p = flagFile(server);
            Files.createDirectories(p.getParent());
            Files.writeString(p, "enabled=" + val + "\n", StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {}
    }

    static void handleClientRagdollToggle(ServerPlayer sender, boolean next) {
        if (sender == null) return;
        MinecraftServer server = sender.getServer();
        if (server != null && (server.isSingleplayer() || hasPermission(sender.createCommandSourceStack()))) {
            localSingleplayerCombat = next;
            if (!combatEntitiesActive(server)) {
                discardAllEntities();
            }
        }
    }

    static void setEnabled(MinecraftServer server, boolean next, CommandSourceStack source) {
        if (server == null) return;
        enabled = next;
        if (!next) {
            if (!combatEntitiesActive(server)) {
                discardAllEntities();
                GROUPS.clear();
            }
        }
        saveFlag(server, next);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.connection != null && ForgePackets.hasChannel(p, LayoutPayloads.ServerComputeState.TYPE)) {
                ForgePackets.sendToPlayer(p, new LayoutPayloads.ServerComputeState(next));
            }
        }
        source.sendSuccess(() -> Component.translatable(
                next ? "bustling.server_compute.enabled" : "bustling.server_compute.disabled"), true);
    }

    static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (isReplayServer(player.getServer())) return;
        if (player.connection != null && ForgePackets.hasChannel(player, LayoutPayloads.ServerComputeState.TYPE)) {
            ForgePackets.sendToPlayer(player, new LayoutPayloads.ServerComputeState(enabled));
        }
        if (enabled) {
            MinecraftServer server = player.getServer();
            if (server != null) syncToPlayer(server, player);
        }
    }

    static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        // Pure crowd mode: no hostile-mob targeting hooks for CrowdNpcEntity.
    }

    static void onLivingDamage(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof CrowdNpcEntity npc)) return;
        if (!(npc.level() instanceof ServerLevel level)) return;
        float newHp = npc.getHealth();
        if (newHp <= 0.001f) return; // Handled cleanly by onLivingDeath
        float dmg = event.getAmount();
        if (dmg <= 0.05f) return;
        DamageSource src = event.getSource();
        Vec3 srcPos = src.getSourcePosition();
        if (srcPos == null && src.getEntity() != null) srcPos = src.getEntity().getEyePosition();
        if (srcPos == null) srcPos = npc.position().add(0, 1.0, 1.0);
        Vec3 npcCenter = npc.position().add(0, 1.0, 0);
        Vec3 dir = npcCenter.subtract(srcPos);
        dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : dir.normalize();
        boolean explosive = src.is(DamageTypeTags.IS_EXPLOSION);
        byte bloodKind = (byte) (explosive ? 2 : (src.is(DamageTypeTags.IS_PROJECTILE) ? 1 : 0));
        int attackerId = src.getEntity() != null ? src.getEntity().getId() : -1;
        int part = (srcPos.y - npc.getY()) >= 1.38 ? 0 : 1;

        var bcast = new LayoutPayloads.CrowdHitBroadcast(
                npc.emitterDim(), npc.emitterId(), npc.actorIndex(), attackerId, part,
                dmg, explosive ? 1.4f : 0.7f, newHp, false, npc.isFormation(), false, explosive, bloodKind,
                (float) npcCenter.x, (float) npcCenter.y, (float) npcCenter.z,
                (float) srcPos.x, (float) srcPos.y, (float) srcPos.z,
                (float) dir.x, (float) dir.y, (float) dir.z);
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(npc) <= SYNC_RANGE * SYNC_RANGE
                    && sp.connection != null && ForgePackets.hasChannel(sp, LayoutPayloads.CrowdHitBroadcast.TYPE)) {
                ForgePackets.sendToPlayer(sp, bcast);
            }
        }
    }

    static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof CrowdNpcEntity npc)) return;
        if (!(npc.level() instanceof ServerLevel level)) return;
        String dim = npc.emitterDim();
        String id = npc.emitterId();
        int idx = npc.actorIndex();
        ServerGroup g = GROUPS.get(dim + ":" + id);
        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
        if (g != null) {
            g.hp.put(idx, 0f);
            g.deadDay.put(idx, worldDay);
            g.deadSites.put(idx, new DeathPos(npc.getX(), npc.getY(), npc.getZ()));
            ServerActor a = g.actors.get(idx);
            if (a != null) a.entity = null;
        }
        DamageSource src = event.getSource();
        Vec3 srcPos = src.getSourcePosition();
        if (srcPos == null && src.getEntity() != null) srcPos = src.getEntity().getEyePosition();
        if (srcPos == null) srcPos = npc.position().add(0, 1.0, 1.0);
        Vec3 npcCenter = npc.position().add(0, 1.0, 0);
        Vec3 dir = npcCenter.subtract(srcPos);
        dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 0.25, 1).normalize() : dir.normalize();
        boolean explosive = src.is(DamageTypeTags.IS_EXPLOSION);
        byte bloodKind = (byte) (explosive ? 2 : (src.is(DamageTypeTags.IS_PROJECTILE) ? 1 : 0));
        int attackerId = src.getEntity() != null ? src.getEntity().getId() : -1;
        int part = (srcPos.y - npc.getY()) >= 1.38 ? 0 : 1;

        var bcast = new LayoutPayloads.CrowdHitBroadcast(
                dim, id, idx, attackerId, part,
                12.0f, explosive ? 1.8f : 1.0f, 0f, true, npc.isFormation(), true, explosive, bloodKind,
                (float) npcCenter.x, (float) npcCenter.y, (float) npcCenter.z,
                (float) srcPos.x, (float) srcPos.y, (float) srcPos.z,
                (float) dir.x, (float) dir.y, (float) dir.z);
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(npc) <= SYNC_RANGE * SYNC_RANGE
                    && sp.connection != null && ForgePackets.hasChannel(sp, LayoutPayloads.CrowdHitBroadcast.TYPE)) {
                ForgePackets.sendToPlayer(sp, bcast);
            }
        }
    }

    static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (server == null || !enabled || isReplayServer(server)) return;

        serverTick++;
        double dt = 0.05; // Full 20 Hz simulation so client interpolation stays fluid

        List<CrowdData.Emitter> rows = ServerCrowdStore.emitters();
        Set<String> activeKeys = new HashSet<>();
        Map<String, List<InvertedZones.Zone>> zonesByDim = new HashMap<>();

        PathBranches.enterServerScope(rows, ServerCrowdStore.revision());
        try {
            for (CrowdData.Emitter row : rows) {
                if (row == null || !row.enabled || NodeGeometry.inverted(row) || NodeGeometry.openBoundary(row)
                        || InfoPoints.isPoint(row)) continue;
                if (PathBranches.owner(row) != row) continue; // Branch roads are simulated under their root network
                int count = serverCount(row);
                if (count <= 0) continue;
                String dim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
                ResourceLocation dimLoc = ResourceLocation.tryParse(dim);
                if (dimLoc == null) continue;
                ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimLoc));
                if (level == null) continue;

                String key = dim + ":" + row.id;
                activeKeys.add(key);
                ServerGroup group = GROUPS.computeIfAbsent(key, k -> new ServerGroup(k, row));
                group.source = row;
                refreshBounds(group, row);

                List<ServerPlayer> nearbyPlayers = findNearbyPlayers(level, group, SYNC_RANGE);
                if (nearbyPlayers.isEmpty()) {
                    for (ServerActor a : group.actors.values()) {
                        if (a.entity != null && a.entity.isAlive()) a.entity.discard();
                        a.entity = null;
                    }
                    continue;
                }

                List<InvertedZones.Zone> zones = zonesByDim.computeIfAbsent(dim, d -> InvertedZones.buildZones(d, rows));
                List<CrowdData.Emitter> roads = PathBranches.roads(row);
                long sig = computeSignature(row, count, roads);
                if (group.signature != sig || group.actors.isEmpty()) {
                    reseedGroup(level, group, row, roads, zones, count, sig);
                }

                long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
                expireOldDeaths(group, worldDay);

                stepGroup(level, group, roads, zones, worldDay, dt, nearbyPlayers);
                stepHostileMobsForGroup(level, group, zones, worldDay, nearbyPlayers);
                if (enabled) {
                    broadcastGroup(nearbyPlayers, group, count, worldDay);
                }
            }
        } finally {
            PathBranches.exitServerScope();
        }

        GROUPS.entrySet().removeIf(entry -> {
            if (!activeKeys.contains(entry.getKey())) {
                for (ServerActor a : entry.getValue().actors.values()) {
                    if (a.entity != null && a.entity.isAlive()) a.entity.discard();
                }
                return true;
            }
            return false;
        });
    }

    private static int maintainStandardEntities(ServerLevel level, ServerGroup g, CrowdData.Emitter row,
                                              long worldDay, List<ServerPlayer> players, int liveCount) {
        double cx = (g.minX + g.maxX) * 0.5, cz = (g.minZ + g.maxZ) * 0.5;
        double rad = Math.max(8.0, Math.hypot(g.maxX - g.minX, g.maxZ - g.minZ) * 0.5);
        int formCount = serverFormationCount(row);
        for (ServerActor a : g.actors.values()) {
            Long dead = g.deadDay.get(a.index);
            if (dead != null && dead == worldDay) {
                if (a.entity != null && a.entity.isAlive()) a.entity.discard();
                a.entity = null;
                continue;
            }
            a.formation = a.index < formCount;
            if (a.entity != null && !a.entity.isAlive()) {
                a.entity = null;
            }
            double minDistSq = Double.POSITIVE_INFINITY;
            for (ServerPlayer sp : players) {
                minDistSq = Math.min(minDistSq, sp.distanceToSqr(a.x, a.y, a.z));
            }
            if (a.entity != null) {
                if (minDistSq > ENTITY_DESPAWN_RANGE * ENTITY_DESPAWN_RANGE) {
                    a.entity.discard();
                    a.entity = null;
                    liveCount = Math.max(0, liveCount - 1);
                } else {
                    a.x = a.entity.getX();
                    a.y = a.entity.getY();
                    a.z = a.entity.getZ();
                    a.yaw = (float) Math.toRadians(-a.entity.getYHeadRot());
                    a.speed = (float) (a.entity.getDeltaMovement().horizontalDistance() * 20.0);
                    g.hp.put(a.index, a.entity.getHealth());
                }
            } else if (minDistSq <= ENTITY_SPAWN_RANGE * ENTITY_SPAWN_RANGE && liveCount < MAX_LIVE_ENTITIES_PER_LEVEL) {
                BlockPos bp = BlockPos.containing(a.x, a.y, a.z);
                if (level.hasChunkAt(bp)) {
                    CrowdNpcEntity npc = WorldItems.CROWD_NPC_TYPE.get().create(level);
                    if (npc != null) {
                        npc.moveTo(a.x, a.y, a.z, (float) (-Math.toDegrees(a.yaw)), 0f);
                        npc.bindActor(g.dim, g.id, a.index, a.formation, cx, g.baseY, cz, rad);
                        float savedHp = g.hp.getOrDefault(a.index, MAX_HP);
                        npc.setHealth(ForgeJdk.clamp(savedHp, 1.0f, MAX_HP));
                        if (level.addFreshEntity(npc)) {
                            a.entity = npc;
                            liveCount++;
                        }
                    }
                }
            }
        }
        return liveCount;
    }

    private static int serverCount(CrowdData.Emitter row) {
        if (DiffuserData.isDiffuser(row)) {
            return Math.max(0, row.count);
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

    private static List<ServerPlayer> findNearbyPlayers(ServerLevel level, ServerGroup group, double range) {
        List<ServerPlayer> list = new ArrayList<>();
        double rSq = range * range;
        for (ServerPlayer sp : level.players()) {
            double cx = ForgeJdk.clamp(sp.getX(), group.minX, group.maxX);
            double cz = ForgeJdk.clamp(sp.getZ(), group.minZ, group.maxZ);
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
            g.baseY = row.a[1];
            return;
        }
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        double sumY = 0;
        int n = 0;
        List<double[]> pts = row.isLine() ? row.path : row.polygon;
        if (pts != null) {
            for (double[] p : pts) {
                if (p == null || p.length < 3) continue;
                minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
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
                    minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
                    sumY += p[1]; n++;
                }
            }
        }
        if (row.a != null && row.a.length >= 3) {
            minX = Math.min(minX, row.a[0]); maxX = Math.max(maxX, row.a[0]);
            minZ = Math.min(minZ, row.a[2]); maxZ = Math.max(maxZ, row.a[2]);
            sumY += row.a[1]; n++;
        }
        if (row.b != null && row.b.length >= 3) {
            minX = Math.min(minX, row.b[0]); maxX = Math.max(maxX, row.b[0]);
            minZ = Math.min(minZ, row.b[2]); maxZ = Math.max(maxZ, row.b[2]);
            sumY += row.b[1]; n++;
        }
        g.minX = Double.isFinite(minX) ? minX : 0;
        g.maxX = Double.isFinite(maxX) ? maxX : 0;
        g.minZ = Double.isFinite(minZ) ? minZ : 0;
        g.maxZ = Double.isFinite(maxZ) ? maxZ : 0;
        g.baseY = n > 0 ? sumY / n : 64.0;
    }

    private static long computeSignature(CrowdData.Emitter row, int count, List<CrowdData.Emitter> roads) {
        long h = count * 31L + (row.isLine() ? 1 : 2);
        h = h * 31L + Double.doubleToLongBits(row.width);
        h = h * 31L + Double.doubleToLongBits(row.spacing);
        h = h * 31L + row.density;
        h = h * 31L + Objects.hashCode(row.appearance);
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
            h = h * 31L + Objects.hashCode(road.id) + road.count * 19L;
            if (road.path != null) for (double[] p : road.path) h = h * 31L + Arrays.hashCode(p);
        }
        h = h * 31L + SpawnPoints.signature(row);
        return h;
    }

    private static void reseedGroup(ServerLevel level, ServerGroup g, CrowdData.Emitter row,
                                    List<CrowdData.Emitter> roads, List<InvertedZones.Zone> zones, int count, long sig) {
        for (ServerActor old : g.actors.values()) {
            if (old.entity != null && old.entity.isAlive()) old.entity.discard();
        }
        g.signature = sig;
        g.actors.clear();
        g.teams.clear();
        double cx = (g.minX + g.maxX) * 0.5, cz = (g.minZ + g.maxZ) * 0.5;
        double spanX = Math.max(1.0, g.maxX - g.minX), spanZ = Math.max(1.0, g.maxZ - g.minZ);
        double majorHeading = spanX >= spanZ ? Math.PI * 0.5 : 0.0;
        double radius = NodeGeometry.bodyRadius(row);
        double laneRoom = Math.max(0.0, NodeGeometry.laneRoom(row, radius));

        // 1. Build ServerTeams matching CrowdNavigation.configureFormations
        buildServerTeams(row, g, roads, radius);
        List<double[]> areaOrigins = row.isLine() ? List.of()
                : sampleAreaOrigins(row, zones, g.minX, g.maxX, g.minZ, g.maxZ, g.baseY, Math.max(1, g.teams.size()));
        int teamOrder = 0;
        Set<Integer> assignedToTeam = new HashSet<>();
        for (ServerTeam team : g.teams) {
            for (int m : team.members) assignedToTeam.add(m);
            double gap = team.spacing;
            var spawn = SpawnPoints.assignment(row, team.first);
            double lx, ly, lz, yaw;
            int rIdx = 0;
            double rProg = 0;
            int rDir = (teamOrder & 1) == 0 ? 1 : -1;
            double lOff = rDir * laneRoom * 0.42;
            if (spawn != null) {
                lx = spawn.x(); ly = spawn.y(); lz = spawn.z(); yaw = spawn.yaw();
                team.idleSpawn = spawn.mode() == InfoPoints.SpawnMode.IDLE;
                if (spawn.mode() == InfoPoints.SpawnMode.ROUTE && !spawn.waypoints().isEmpty()) {
                    team.route = spawn.waypoints();
                    team.routeLoop = spawn.routeLoop();
                }
            } else if (row.isLine()) {
                rIdx = teamOrder % Math.max(1, roads.size());
                CrowdData.Emitter roadRow = roads.get(rIdx);
                List<double[]> pts = NodeGeometry.path(roadRow);
                double roadLen = Math.max(0.5, NodeGeometry.pathLength(roadRow));
                rProg = ((teamOrder + 0.5) / Math.max(1, g.teams.size())) * roadLen;
                double[] sp = sampleRoadPose(pts, NodeGeometry.closed(roadRow), roadLen, rProg, rDir, lOff);
                lx = sp[0]; ly = sp[1]; lz = sp[2]; yaw = sp[3];
            } else {
                double[] org = teamOrder < areaOrigins.size() ? areaOrigins.get(teamOrder) : new double[]{cx, g.baseY, cz};
                lx = org[0]; ly = org[1]; lz = org[2];
                yaw = majorHeading + (teamOrder % 2) * Math.PI;
            }
            double[] safeLead = clampInsideServerArea(row, zones, lx, ly, lz);
            lx = safeLead[0]; lz = safeLead[1];
            ly = snapFloor(level, lx, ly, lz);
            team.x = lx; team.y = ly; team.z = lz; team.yaw = yaw;
            team.roadIdx = rIdx; team.roadProgress = rProg; team.roadDirection = rDir; team.laneOffset = lOff;
            team.trail.reset(lx, lz, yaw);

            double sin = Math.sin(yaw), cos = Math.cos(yaw);
            for (int s = 0; s < team.members.length; s++) {
                int idx = team.members[s];
                var slot = team.slots.get(s);
                double mx = lx + gap * (slot.ahead() * sin + slot.across() * cos);
                double mz = lz + gap * (slot.ahead() * cos - slot.across() * sin);
                double[] safeM = clampInsideServerArea(row, zones, mx, ly, mz);
                double my = snapFloor(level, safeM[0], ly, safeM[1]);
                ServerActor actor = new ServerActor(idx, safeM[0], my, safeM[1], (float) yaw, true);
                actor.team = team;
                actor.slotIndex = s;
                actor.idleSpawn = team.idleSpawn;
                g.actors.put(idx, actor);
            }
            teamOrder++;
        }

        // 2. Spawn remaining / wander / regular actors up to FULL count (never clamped at 30!)
        for (int idx = 0; idx < count; idx++) {
            if (assignedToTeam.contains(idx)) continue;
            var spawn = SpawnPoints.assignment(row, idx);
            double ax, ay, az, yaw;
            int rIdx = 0;
            double rProg = 0;
            int rDir = (idx & 1) == 0 ? 1 : -1;
            double lOff = rDir * laneRoom * (0.25 + 0.60 * halton(idx + 7, 3));
            if (spawn != null) {
                ax = spawn.x(); ay = spawn.y(); az = spawn.z(); yaw = spawn.yaw();
            } else if (row.isLine()) {
                rIdx = Math.floorMod(idx, Math.max(1, roads.size()));
                CrowdData.Emitter roadRow = roads.get(rIdx);
                List<double[]> pts = NodeGeometry.path(roadRow);
                double roadLen = Math.max(0.5, NodeGeometry.pathLength(roadRow));
                rProg = halton(idx + 1, 2) * roadLen;
                double[] sp = sampleRoadPose(pts, NodeGeometry.closed(roadRow), roadLen, rProg, rDir, lOff);
                ax = sp[0]; ay = sp[1]; az = sp[2]; yaw = sp[3];
            } else {
                double[] p = sampleInteriorPoint(row, zones, g.minX, g.maxX, g.minZ, g.maxZ, g.baseY, idx);
                ax = p[0]; ay = p[1]; az = p[2];
                // Distinct opposing directional streams rather than chaotic jitter
                yaw = majorHeading + (rDir < 0 ? Math.PI : 0.0) + (halton(idx + 13, 5) - 0.5) * 0.35;
            }
            double[] safe = clampInsideServerArea(row, zones, ax, ay, az);
            double sy = snapFloor(level, safe[0], ay, safe[1]);
            ServerActor actor = new ServerActor(idx, safe[0], sy, safe[1], (float) yaw, false);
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
                for (int first = range.first(); first + size <= range.end(); first += size) {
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
            while (offset < remainingTotal) {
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
            double py = LayoutSurface.height(row, px, pz);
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
        int samples = ForgeJdk.clamp(teams * 8, 24, 512);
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
        double target = closed ? ((s % totalLen) + totalLen) % totalLen : ForgeJdk.clamp(s, 0.0, totalLen);
        double accum = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
            double segLen = Math.hypot(dx, dz);
            if (accum + segLen >= target || i == pts.size() - 1) {
                double t = segLen > 1e-6 ? ForgeJdk.clamp((target - accum) / segLen, 0.0, 1.0) : 0.0;
                double tx = segLen > 1e-6 ? dx / segLen : 0.0;
                double tz = segLen > 1e-6 ? dz / segLen : 1.0;
                double ftx = tx * direction, ftz = tz * direction;
                double rx = -ftz, rz = ftx; // right-hand lateral offset
                double px = a[0] + dx * t + rx * laneOffset;
                double py = a[1] + dy * t;
                double pz = a[2] + dz * t + rz * laneOffset;
                return new double[]{px, py, pz, Math.atan2(ftx, ftz)};
            }
            accum += segLen;
        }
        double[] p0 = ForgeJdk.first(pts);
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

    private static void stepGroup(ServerLevel level, ServerGroup g, List<CrowdData.Emitter> roads,
                                  List<InvertedZones.Zone> zones, long worldDay, double dt, List<ServerPlayer> players) {
        double baseSpeed = ForgeJdk.clamp(g.source.speed > 0 ? g.source.speed : 1.35, 0.65, 2.6);

        // 1. Advance non-aggroed formation teams cleanly in formation slots
        for (ServerTeam team : g.teams) {
            boolean inCombat = false;
            ServerActor lead = null;
            for (int idx : team.members) {
                ServerActor m = g.actors.get(idx);
                if (m == null) continue;
                Long d = g.deadDay.get(idx);
                if (d != null && d == worldDay) continue;
                if (m.aggroUntil >= serverTick) { inCombat = true; break; }
                if (lead == null) lead = m;
            }
            if (inCombat || lead == null || team.idleSpawn) continue;

            double teamHeading;
            if (!team.route.isEmpty()) {
                double[] wp = team.route.get(team.wpIdx);
                double wdx = wp[0] - team.x, wdz = wp[2] - team.z;
                if (Math.hypot(wdx, wdz) <= 1.2) {
                    if (team.routeLoop) team.wpIdx = (team.wpIdx + 1) % team.route.size();
                    else {
                        if (team.wpIdx + team.wpDir >= team.route.size() || team.wpIdx + team.wpDir < 0) team.wpDir = -team.wpDir;
                        team.wpIdx = ForgeJdk.clamp(team.wpIdx + team.wpDir, 0, team.route.size() - 1);
                    }
                    wp = team.route.get(team.wpIdx);
                    wdx = wp[0] - team.x; wdz = wp[2] - team.z;
                }
                teamHeading = Math.hypot(wdx, wdz) > 1e-4 ? Math.atan2(wdx, wdz) : team.yaw;
            } else if (g.source.isLine() && !roads.isEmpty()) {
                teamHeading = advanceRoadHeading(roads, team.roadIdx, team.roadProgress, team.roadDirection,
                        team.laneOffset, team.x, team.z, baseSpeed * dt,
                        (nextIdx, nextProg, nextDir) -> {
                            team.roadIdx = nextIdx; team.roadProgress = nextProg; team.roadDirection = nextDir;
                        });
            } else {
                teamHeading = lead.heading;
            }

            if (moveActorWithSlide(level, g.source, zones, lead, teamHeading, baseSpeed, dt)) {
                team.x = lead.x; team.y = lead.y; team.z = lead.z; team.yaw = lead.heading;
                team.trail.advance(team.x, team.z, team.members.length * team.spacing);
            } else if (!g.source.isLine() && team.route.isEmpty()) {
                lead.heading += Math.PI * 0.65;
            }
            for (int s = 1; s < team.members.length; s++) {
                ServerActor follower = g.actors.get(team.members[s]);
                if (follower == null) continue;
                Long d = g.deadDay.get(follower.index);
                if (d != null && d == worldDay) continue;
                var slot = team.slots.get(s);
                FormationTrail.Position pos = team.trail.slot(-slot.ahead() * team.spacing, slot.across() * team.spacing, team.spacing * 0.55);
                double tx = pos != null ? pos.x() : team.x;
                double tz = pos != null ? pos.z() : team.z;
                double dx = tx - follower.x, dz = tz - follower.z;
                double dist = Math.hypot(dx, dz);
                if (dist > 0.22) {
                    double followSpeed = Math.min(baseSpeed * 1.45, Math.max(baseSpeed * 0.85, dist * 3.0));
                    moveActorWithSlide(level, g.source, zones, follower, Math.atan2(dx, dz), followSpeed, dt);
                } else {
                    follower.yaw = (float) team.yaw;
                    follower.speed = 0f;
                }
            }
        }

        // 2. Step aggroed actors (formation & non-formation), fearful civilians, and free walkers
        for (ServerActor a : g.actors.values()) {
            Long dead = g.deadDay.get(a.index);
            if (dead != null && dead == worldDay) continue;
            if (a.entity != null && a.entity.isAlive()) continue;

            for (ServerPlayer sp : players) {
                if (!sp.isAlive() || sp.isSpectator()) continue;
                double dx = a.x - sp.getX(), dy = a.y - sp.getY(), dz = a.z - sp.getZ();
                if (Math.abs(dy) <= 1.8 && dx * dx + dz * dz < 0.72 * 0.72 && serverTick >= a.collisionCooldown) {
                    double pSpeed = sp.getDeltaMovement().horizontalDistance();
                    if (sp.isSprinting() || pSpeed > 0.24) {
                        a.collisionCooldown = serverTick + 16;
                        Vec3 dir = new Vec3(dx, 0, dz);
                        dir = dir.lengthSqr() < 1e-5 ? sp.getForward() : dir.normalize();
                        float collideDmg = (float) ForgeJdk.clamp(1.5 + pSpeed * 8.0, 1.5, 5.5);
                        applyServerHitInternal(level, g, a, sp.getId(), 1, collideDmg, (float) ForgeJdk.clamp(0.7 + pSpeed * 2.0, 0.7, 2.0),
                                false, false, (byte) 0, new Vec3(sp.getX(), sp.getY() + 1.0, sp.getZ()), dir, players);
                    }
                }
            }
            if (g.deadDay.get(a.index) != null) continue;

            if (a.aggroUntil >= serverTick) {
                Entity targetEnt = level.getEntity(a.aggroPlayerId);
                LivingEntity attacker = targetEnt instanceof LivingEntity le && le.isAlive()
                        && (!(le instanceof ServerPlayer sp) || !sp.isSpectator()) ? le : null;
                if (attacker == null) attacker = nearestPlayer(players, a.x, a.z);
                if (attacker != null && attacker.isAlive()) {
                    if (a.formation) {
                        int squadSlot = a.index & 7;
                        double latOff = ((squadSlot & 1) == 0 ? 1.0 : -1.0) * (((squadSlot + 1) / 2)) * 0.90;
                        double rawDx = attacker.getX() - a.x, rawDz = attacker.getZ() - a.z;
                        double rawDist = Math.max(0.1, Math.hypot(rawDx, rawDz));
                        double tx = attacker.getX() - (rawDz / rawDist) * latOff;
                        double tz = attacker.getZ() + (rawDx / rawDist) * latOff;
                        double dx = tx - a.x, dy = attacker.getY() - a.y, dz = tz - a.z;
                        double dist = Math.hypot(dx, dz);
                        if (rawDist <= 38.0) {
                            if (rawDist <= 2.35 && Math.abs(dy) <= 2.4 && serverTick >= a.collisionCooldown) {
                                a.collisionCooldown = serverTick + 20;
                                boolean canHurt = !(attacker instanceof ServerPlayer sp) || (!sp.isCreative() && !sp.isSpectator());
                                if (canHurt) attacker.hurt(attackDamageSource(level, false, a.x, a.y + 1.4, a.z), 2.5f);
                                double len = Math.max(1e-4, rawDist);
                                attacker.push((rawDx / len) * 0.22, 0.12, (rawDz / len) * 0.22);
                                attacker.hurtMarked = true;
                            }
                            if (dist > 1.25) moveActorWithSlide(level, g.source, zones, a, Math.atan2(dx, dz), 3.1, dt);
                            else { a.yaw = (float) Math.atan2(rawDx, rawDz); a.speed = 0f; }
                            continue;
                        }
                    } else {
                        double dx = a.x - attacker.getX(), dy = a.y - attacker.getY(), dz = a.z - attacker.getZ();
                        if (dx * dx + dy * dy + dz * dz <= 42.0 * 42.0) {
                            if (Math.hypot(dx, dz) < 1e-4) {
                                double ang = (a.index * 2.3999632297);
                                dx = Math.sin(ang); dz = Math.cos(ang);
                            }
                            if (serverTick >= a.panicBiasUntil) {
                                long seed = (a.index * 1103515245L + serverTick * 12345L) & 1023L;
                                a.panicBias = ((seed / 1023.0) - 0.5) * 1.90;
                                a.panicBiasUntil = serverTick + 22 + (a.index & 15);
                            }
                            moveActorWithSlide(level, g.source, zones, a, Math.atan2(dx, dz) + a.panicBias, 3.65, dt);
                            continue;
                        }
                    }
                }
                a.aggroUntil = Long.MIN_VALUE;
            }

            // Formation squads protect panicked civilians and intercept nearby hostile monsters on server
            if (a.formation && (serverTick & 3L) == (a.index & 3L)) {
                int protectTarget = -1;
                for (ServerActor peer : g.actors.values()) {
                    if (!peer.formation && peer.aggroUntil >= serverTick && peer.aggroPlayerId >= 0) {
                        double pdx = peer.x - a.x, pdz = peer.z - a.z;
                        if (Math.abs(peer.y - a.y) <= 5.0 && pdx * pdx + pdz * pdz <= 24.0 * 24.0) {
                            protectTarget = peer.aggroPlayerId;
                            break;
                        }
                    }
                }
                if (protectTarget < 0) {
                    AABB scanBox = new AABB(a.x - 18.0, a.y - 5.0, a.z - 18.0, a.x + 18.0, a.y + 5.0, a.z + 18.0);
                    double bestSq = 18.0 * 18.0;
                    for (Mob mob : level.getEntitiesOfClass(Mob.class, scanBox, m -> m instanceof Enemy && m.isAlive())) {
                        double dSq = mob.distanceToSqr(a.x, a.y, a.z);
                        if (dSq < bestSq) {
                            bestSq = dSq;
                            protectTarget = mob.getId();
                        }
                    }
                }
                if (protectTarget >= 0) {
                    for (int idx : a.team != null ? a.team.members : new int[]{a.index}) {
                        ServerActor tm = g.actors.get(idx);
                        if (tm != null) { tm.aggroPlayerId = protectTarget; tm.aggroUntil = serverTick + 160; }
                    }
                }
            }

            // Non-aggroed formation members already handled by step 1
            if (a.team != null) continue;
            if (a.idleSpawn) { a.speed = 0f; continue; }

            double fx = 0, fz = 0;
            boolean fearful = false;
            for (var entry : g.deadSites.entrySet()) {
                Long d = g.deadDay.get(entry.getKey());
                if (d == null || d != worldDay) continue;
                DeathPos s = entry.getValue();
                if (Math.abs(a.y - s.y()) >= 4.0) continue;
                double dx = a.x - s.x(), dz = a.z - s.z();
                double d2 = dx * dx + dz * dz;
                if (d2 >= FEAR_RADIUS * FEAR_RADIUS) continue;
                fearful = true;
                double dist = Math.max(0.35, Math.sqrt(d2));
                double w = (FEAR_RADIUS - dist) / (FEAR_RADIUS * dist);
                fx += dx * w; fz += dz * w;
            }
            if (fearful && Math.hypot(fx, fz) > 1e-5) {
                moveActorWithSlide(level, g.source, zones, a, Math.atan2(fx, fz), 3.3, dt);
                continue;
            }

            if (!a.route.isEmpty()) {
                double[] wp = a.route.get(a.wpIdx);
                double wdx = wp[0] - a.x, wdz = wp[2] - a.z;
                if (Math.hypot(wdx, wdz) <= 0.9) {
                    if (a.routeLoop) a.wpIdx = (a.wpIdx + 1) % a.route.size();
                    else {
                        if (a.wpIdx + a.wpDir >= a.route.size() || a.wpIdx + a.wpDir < 0) a.wpDir = -a.wpDir;
                        a.wpIdx = ForgeJdk.clamp(a.wpIdx + a.wpDir, 0, a.route.size() - 1);
                    }
                    wp = a.route.get(a.wpIdx);
                    wdx = wp[0] - a.x; wdz = wp[2] - a.z;
                }
                if (Math.hypot(wdx, wdz) > 1e-4) moveActorWithSlide(level, g.source, zones, a, Math.atan2(wdx, wdz), baseSpeed, dt);
                continue;
            }

            if (g.source.isLine() && !roads.isEmpty()) {
                double heading = advanceRoadHeading(roads, a.roadIdx, a.roadProgress, a.roadDirection,
                        a.laneOffset, a.x, a.z, baseSpeed * dt,
                        (nextIdx, nextProg, nextDir) -> {
                            a.roadIdx = nextIdx; a.roadProgress = nextProg; a.roadDirection = nextDir;
                        });
                moveActorWithSlide(level, g.source, zones, a, heading, baseSpeed, dt);
                continue;
            }

            // Region actor: hold steady lane heading across the polygon, smoothly turning only at boundary/obstacles
            if (!moveActorWithSlide(level, g.source, zones, a, a.heading, baseSpeed, dt)) {
                a.heading += a.turnSide * (Math.PI * 0.65);
            }
        }
    }

    @FunctionalInterface private interface RoadConsumer { void accept(int idx, double prog, int dir); }

    private static double advanceRoadHeading(List<CrowdData.Emitter> roads, int roadIdx, double progress,
                                             int dir, double laneOffset, double x, double z, double step, RoadConsumer out) {
        int rIdx = ForgeJdk.clamp(roadIdx, 0, roads.size() - 1);
        CrowdData.Emitter road = roads.get(rIdx);
        List<double[]> pts = NodeGeometry.path(road);
        if (pts == null || pts.size() < 2) return 0;
        double len = Math.max(0.5, NodeGeometry.pathLength(road));
        boolean closed = NodeGeometry.closed(road);
        double nextProg = progress + dir * step;
        int nextDir = dir;
        if (!closed) {
            if (nextProg >= len - 0.15) { nextProg = len - 0.15; nextDir = -1; }
            else if (nextProg <= 0.15) { nextProg = 0.15; nextDir = 1; }
        } else {
            nextProg = ((nextProg % len) + len) % len;
        }
        out.accept(rIdx, nextProg, nextDir);
        double look = closed ? ((nextProg + nextDir * 1.4) % len + len) % len
                : ForgeJdk.clamp(nextProg + nextDir * 1.4, 0.0, len);
        double[] tgt = sampleRoadPose(pts, closed, len, look, nextDir, laneOffset);
        double dx = tgt[0] - x, dz = tgt[2] - z;
        return Math.hypot(dx, dz) > 0.05 ? Math.atan2(dx, dz) : tgt[3];
    }

    private static boolean serverCanStand(CrowdData.Emitter row, List<InvertedZones.Zone> zones, double x, double y, double z) {
        return PathBranches.insideTravelArea(row, x, z, BODY_RADIUS)
                && !InvertedZones.blocksMovement(zones, row, x, y, z, BODY_RADIUS);
    }

    private static boolean moveActorWithSlide(ServerLevel level, CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                              ServerActor a, double targetHeading, double speed, double dt) {
        double step = speed * dt;
        double lookahead = Math.max(0.65, step * 3.0);
        int side = (a.sideUntil >= serverTick && a.turnSide != 0) ? a.turnSide : ((a.index & 1) == 0 ? 1 : -1);

        // If outside region or inside inverted exclusion zone, steer directly back inside!
        var hitZone = InvertedZones.zoneAt(zones, row, a.x, a.y, a.z, BODY_RADIUS);
        if (hitZone != null) {
            double outYaw = InvertedZones.outwardHeading(hitZone, a.x, a.z, a.index);
            double tx = a.x + Math.sin(outYaw) * step, tz = a.z + Math.cos(outYaw) * step;
            double nextY = tryWalkFloor(level, a.x, a.y, a.z, tx, tz);
            if (Double.isFinite(nextY) && PathBranches.insideTravelArea(row, tx, tz, BODY_RADIUS)) {
                a.x = tx; a.y = nextY; a.z = tz;
                a.heading = outYaw; a.yaw = (float) outYaw; a.speed = (float) speed;
                return true;
            }
        }
        boolean startedInside = PathBranches.insideTravelArea(row, a.x, a.z, BODY_RADIUS);
        if (!startedInside) {
            double[] proj = PathBranches.project(row, a.x, a.z, BODY_RADIUS);
            if (proj != null) {
                double dx = proj[0] - a.x, dz = proj[1] - a.z;
                double dist = Math.hypot(dx, dz);
                if (dist > 1e-4) {
                    double inYaw = Math.atan2(dx, dz);
                    double tx = a.x + Math.sin(inYaw) * Math.min(step, dist);
                    double tz = a.z + Math.cos(inYaw) * Math.min(step, dist);
                    double nextY = tryWalkFloor(level, a.x, a.y, a.z, tx, tz);
                    if (Double.isFinite(nextY)) {
                        a.x = tx; a.y = nextY; a.z = tz;
                        a.heading = inYaw; a.yaw = (float) inYaw; a.speed = (float) speed;
                        return true;
                    }
                }
            }
        }

        if (serverTick <= a.escapeHeadingUntil && Double.isFinite(a.escapeHeading)) {
            if (!serverHasLookahead(level, row, zones, a.x, a.y, a.z, targetHeading, step, lookahead)) {
                double[] latchTry = {a.escapeHeading, a.escapeHeading + side * 0.25, a.escapeHeading - side * 0.25};
                for (double hTry : latchTry) {
                    double tx = a.x + Math.sin(hTry) * step;
                    double tz = a.z + Math.cos(hTry) * step;
                    double nextY = tryWalkFloor(level, a.x, a.y, a.z, tx, tz);
                    if (Double.isFinite(nextY) && serverCanStand(row, zones, tx, nextY, tz)) {
                        a.x = tx; a.y = nextY; a.z = tz;
                        a.escapeHeading = hTry;
                        a.heading = hTry; a.yaw = (float) hTry; a.speed = (float) speed;
                        return true;
                    }
                }
            }
        }

        double[] scan = {
                0, side * 0.48, -side * 0.48,
                side * 0.96, side * 1.44, side * 1.92, side * 2.40,
                -side * 0.96, -side * 1.44, -side * 1.92, -side * 2.40,
                Math.PI
        };
        for (double off : scan) {
            double hTry = targetHeading + off;
            double tx = a.x + Math.sin(hTry) * step;
            double tz = a.z + Math.cos(hTry) * step;
            double nextY = tryWalkFloor(level, a.x, a.y, a.z, tx, tz);
            if (!Double.isFinite(nextY) || !serverCanStand(row, zones, tx, nextY, tz)) continue;
            double px = tx + Math.sin(hTry) * (lookahead - step);
            double pz = tz + Math.cos(hTry) * (lookahead - step);
            double pY = tryWalkFloor(level, tx, nextY, tz, px, pz);
            if (!Double.isFinite(pY) || !serverCanStand(row, zones, px, pY, pz)) continue;
            if (Math.abs(off) >= 0.45 && Math.abs(off) < 3.0) {
                a.turnSide = off >= 0 ? 1 : -1;
                a.sideUntil = serverTick + 36;
            }
            a.escapeHeading = hTry;
            a.escapeHeadingUntil = serverTick + 24;
            a.x = tx; a.y = nextY; a.z = tz;
            a.heading = hTry; a.yaw = (float) hTry; a.speed = (float) speed;
            return true;
        }
        double[] tight = {side * 1.50, side * 1.05, side * 2.00, -side * 1.50, -side * 1.05, -side * 2.00, Math.PI, side * 0.55, -side * 0.55, 0};
        for (double off : tight) {
            double hTry = targetHeading + off;
            double tx = a.x + Math.sin(hTry) * (step * 0.75);
            double tz = a.z + Math.cos(hTry) * (step * 0.75);
            double nextY = tryWalkFloor(level, a.x, a.y, a.z, tx, tz);
            if (Double.isFinite(nextY) && serverCanStand(row, zones, tx, nextY, tz)) {
                a.escapeHeading = hTry;
                a.escapeHeadingUntil = serverTick + 20;
                a.x = tx; a.y = nextY; a.z = tz;
                a.heading = hTry; a.yaw = (float) hTry; a.speed = (float) speed;
                return true;
            }
        }
        a.turnSide = -side;
        a.sideUntil = serverTick + 36;
        a.escapeHeading = targetHeading - side * 2.0;
        a.escapeHeadingUntil = serverTick + 14;
        a.speed = 0f;
        return false;
    }

    private static boolean serverHasLookahead(ServerLevel level, CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                              double x, double y, double z, double heading, double step, double lookahead) {
        double tx = x + Math.sin(heading) * step;
        double tz = z + Math.cos(heading) * step;
        double nextY = tryWalkFloor(level, x, y, z, tx, tz);
        if (!Double.isFinite(nextY) || !serverCanStand(row, zones, tx, nextY, tz)) return false;
        double px = tx + Math.sin(heading) * (lookahead - step);
        double pz = tz + Math.cos(heading) * (lookahead - step);
        double pY = tryWalkFloor(level, tx, nextY, tz, px, pz);
        return Double.isFinite(pY) && serverCanStand(row, zones, px, pY, pz);
    }

    private static double snapFloor(ServerLevel level, double x, double y, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z), by = (int) Math.floor(y);
        for (int dy = 2; dy >= -4; dy--) {
            BlockPos pos = new BlockPos(bx, by + dy, bz);
            if (!level.hasChunkAt(pos)) continue;
            var below = level.getBlockState(pos.below());
            if (below.getCollisionShape(level, pos.below()).isEmpty()) continue;
            var at = level.getBlockState(pos).getCollisionShape(level, pos);
            var above = level.getBlockState(pos.above()).getCollisionShape(level, pos.above());
            if (at.isEmpty() && above.isEmpty()) {
                return pos.getY() - 1.0 + below.getCollisionShape(level, pos.below()).max(net.minecraft.core.Direction.Axis.Y);
            }
        }
        return y;
    }

    private static double tryWalkFloor(ServerLevel level, double fx, double fy, double fz, double tx, double tz) {
        int bx = (int) Math.floor(tx), bz = (int) Math.floor(tz), baseY = (int) Math.floor(fy + 0.1);
        for (int dy = 1; dy >= -2; dy--) {
            BlockPos feet = new BlockPos(bx, baseY + dy, bz);
            if (!level.hasChunkAt(feet)) return Double.NaN;
            BlockPos ground = feet.below();
            var groundShape = level.getBlockState(ground).getCollisionShape(level, ground);
            if (groundShape.isEmpty()) continue;
            double floorY = ground.getY() + groundShape.max(net.minecraft.core.Direction.Axis.Y);
            if (Math.abs(floorY - fy) > 1.15) continue;
            AABB box = new AABB(tx - 0.25, floorY + 0.05, tz - 0.25, tx + 0.25, floorY + 1.75, tz + 0.25);
            if (level.noCollision(box)) return floorY;
        }
        return Double.NaN;
    }

    private static ServerPlayer findPlayerById(List<ServerPlayer> players, int id) {
        for (ServerPlayer sp : players) if (sp.getId() == id) return sp;
        return null;
    }

    private static ServerPlayer nearestPlayer(List<ServerPlayer> players, double x, double z) {
        ServerPlayer best = null;
        double bestSq = Double.POSITIVE_INFINITY;
        for (ServerPlayer sp : players) {
            if (!sp.isAlive() || sp.isSpectator()) continue;
            double d = (sp.getX() - x) * (sp.getX() - x) + (sp.getZ() - z) * (sp.getZ() - z);
            if (d < bestSq) { bestSq = d; best = sp; }
        }
        return best;
    }

    private static void broadcastGroup(List<ServerPlayer> players, ServerGroup g, int totalCount, long worldDay) {
        var syncActors = new ArrayList<LayoutPayloads.SyncActor>(g.actors.size());
        for (ServerActor a : g.actors.values()) {
            Long d = g.deadDay.get(a.index);
            if (d != null && d == worldDay) continue;
            syncActors.add(new LayoutPayloads.SyncActor(
                    a.index, a.x, a.y, a.z, a.yaw, a.speed,
                    a.hurtUntil >= serverTick, a.aggroUntil >= serverTick, a.aggroPlayerId));
        }
        var syncDeaths = new ArrayList<LayoutPayloads.SyncDeath>(g.deadSites.size());
        for (var entry : g.deadSites.entrySet()) {
            Long d = g.deadDay.get(entry.getKey());
            if (d == null || d != worldDay) continue;
            DeathPos p = entry.getValue();
            syncDeaths.add(new LayoutPayloads.SyncDeath(entry.getKey(), p.x(), p.y(), p.z()));
        }
        var packet = new LayoutPayloads.CrowdComputeSync(g.dim, g.id, totalCount, worldDay, syncActors, syncDeaths);
        for (ServerPlayer sp : players) {
            if (sp.connection != null && ForgePackets.hasChannel(sp, LayoutPayloads.CrowdComputeSync.TYPE)) {
                ForgePackets.sendToPlayer(sp, packet);
            }
        }
    }

    private static void syncToPlayer(MinecraftServer server, ServerPlayer player) {
        String dim = player.serverLevel().dimension().location().toString();
        long day = Math.floorDiv(player.serverLevel().getDayTime(), 24000L);
        PathBranches.enterServerScope(ServerCrowdStore.emitters(), ServerCrowdStore.revision());
        try {
            for (ServerGroup g : GROUPS.values()) {
                if (!dim.equals(g.dim) || g.source == null) continue;
                broadcastGroup(List.of(player), g, serverCount(g.source), day);
            }
        } finally {
            PathBranches.exitServerScope();
        }
    }

    static void handleClientHit(ServerPlayer sender, LayoutPayloads.CrowdHitRequest req) {
        if (!enabled || sender == null || !sender.isAlive() || sender.isSpectator()) return;
        ServerLevel level = sender.serverLevel();
        String dim = level.dimension().location().toString();
        if (!dim.equals(req.dim())) return;
        ServerGroup g = GROUPS.get(dim + ":" + req.emitterId());
        if (g == null) return;
        ServerActor a = g.actors.get(req.actorIndex());
        if (a == null) return;
        if (a.entity != null && a.entity.isAlive()) {
            // If bound to a live standard CrowdNpcEntity, hurt it directly via vanilla DamageSource
            a.entity.hurt(level.damageSources().playerAttack(sender), ForgeJdk.clamp(req.damage(), 0.25f, 80.0f));
            return;
        }
        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);
        Long dead = g.deadDay.get(a.index);
        if (dead != null && dead == worldDay) return;
        if (sender.distanceToSqr(a.x, a.y, a.z) > 128.0 * 128.0) return;

        Vec3 dir = new Vec3(req.dirX(), req.dirY(), req.dirZ());
        if (dir.lengthSqr() < 1e-6) dir = new Vec3(0, 0, 1);
        else dir = dir.normalize();
        Vec3 src = new Vec3(req.srcX(), req.srcY(), req.srcZ());
        float damage = ForgeJdk.clamp(req.damage(), 0.25f, 80.0f);
        float kb = ForgeJdk.clamp(req.kbFactor(), 0.1f, 8.0f);
        List<ServerPlayer> players = findNearbyPlayers(level, g, SYNC_RANGE);
        applyServerHitInternal(level, g, a, sender.getId(), req.partOrdinal(), damage, kb,
                req.allowDismember(), req.explosive(), req.bloodKind(), src, dir, players);
    }

    /** Server-authoritative crowd walker melee or TaCZ gunfire strike for both singleplayer and multiplayer servers. */
    static void handleWalkerStrike(ServerPlayer sender, LayoutPayloads.CrowdStrikeRequest req) {
        if (sender == null || !sender.isAlive() || req == null) return;
        ServerLevel level = sender.serverLevel();
        String dim = level.dimension().location().toString();
        if (!dim.equals(req.dim())) return;
        Entity target = level.getEntity(req.targetEntityId());
        if (!(target instanceof LivingEntity le) || !le.isAlive()) return;
        Vec3 muzzle = new Vec3(req.muzzleX(), req.muzzleY(), req.muzzleZ());
        if (!Double.isFinite(muzzle.x) || !Double.isFinite(muzzle.y) || !Double.isFinite(muzzle.z)) return;
        if (sender.distanceToSqr(le) > 96.0 * 96.0 && sender.distanceToSqr(muzzle) > 96.0 * 96.0) return;
        if (le.distanceToSqr(muzzle) > 48.0 * 48.0) return;

        if (enabled) {
            ServerGroup g = GROUPS.get(dim + ":" + req.emitterId());
            if (g != null) {
                long day = Math.floorDiv(level.getDayTime(), 24000L);
                Long dead = g.deadDay.get(req.actorIndex());
                if (dead != null && dead == day) return;
            }
        }

        float dmg = ForgeJdk.clamp(req.damage(), 0f, 30.0f);
        float kbX = Float.isFinite(req.kbX()) ? ForgeJdk.clamp(req.kbX(), -1.5f, 1.5f) : 0f;
        float kbY = Float.isFinite(req.kbY()) ? ForgeJdk.clamp(req.kbY(), -0.5f, 0.8f) : 0f;
        float kbZ = Float.isFinite(req.kbZ()) ? ForgeJdk.clamp(req.kbZ(), -1.5f, 1.5f) : 0f;
        if (le instanceof ServerPlayer sp && (sp.isCreative() || sp.isSpectator())) return;

        if (!(le instanceof ServerPlayer) && le.invulnerableTime > 12) {
            le.invulnerableTime = 12;
        }
        if (dmg > 0.01f) {
            le.hurt(attackDamageSource(level, req.isGun(), muzzle.x, muzzle.y, muzzle.z), dmg);
        }
        if (Math.abs(kbX) > 1e-4f || Math.abs(kbY) > 1e-4f || Math.abs(kbZ) > 1e-4f) {
            le.push(kbX, kbY, kbZ);
            le.hurtMarked = true;
        }
    }

    /** Relays crowd gunfire muzzle/tracer/bullet-hole FX to other nearby players in multiplayer. */
    static void handleWalkerGunFx(ServerPlayer sender, LayoutPayloads.CrowdGunFxRequest req) {
        if (sender == null || req == null) return;
        MinecraftServer server = sender.getServer();
        if (server != null && server.isSingleplayer()) return;
        ServerLevel level = sender.serverLevel();
        String dim = level.dimension().location().toString();
        if (!dim.equals(req.dim())) return;
        if (sender.distanceToSqr(req.muzzleX(), req.muzzleY(), req.muzzleZ()) > 96.0 * 96.0) return;

        var bcast = new LayoutPayloads.CrowdGunFxBroadcast(
                req.dim(), req.emitterId(), req.actorIndex(),
                req.muzzleX(), req.muzzleY(), req.muzzleZ(),
                req.endX(), req.endY(), req.endZ(),
                req.hasBlockHit(), req.blockPos(), req.hitFaceOrdinal());
        for (ServerPlayer sp : level.players()) {
            if (sp == sender || sp.connection == null || !ForgePackets.hasChannel(sp, LayoutPayloads.CrowdGunFxBroadcast.TYPE)) continue;
            if (sp.distanceToSqr(req.muzzleX(), req.muzzleY(), req.muzzleZ()) <= SYNC_RANGE * SYNC_RANGE) {
                ForgePackets.sendToPlayer(sp, bcast);
            }
        }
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
    private static void stepHostileMobsForGroup(ServerLevel level, ServerGroup g, List<InvertedZones.Zone> zones, long worldDay, List<ServerPlayer> players) {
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
                    Long dead = g.deadDay.get(a.index);
                    if (dead != null && dead == worldDay) continue;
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
                                Arrow arrow = new Arrow(level, mob);
                                double vx = targetCenter.x - eye.x;
                                double vz = targetCenter.z - eye.z;
                                double vy = targetCenter.y - eye.y + Math.hypot(vx, vz) * 0.18;
                                arrow.shoot(vx, vy, vz, 1.55f, 4.0f);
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
                Long dead = g.deadDay.get(a.index);
                if (dead != null && dead == worldDay) continue;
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

    private static float explosionRadius(net.minecraft.world.level.Explosion explosion) {
        if (explosion == null) return 4.0f;
        for (String name : new String[]{"f_46017_", "radius"}) {
            try {
                java.lang.reflect.Field f = net.minecraft.world.level.Explosion.class.getDeclaredField(name);
                f.setAccessible(true);
                return f.getFloat(explosion);
            } catch (Throwable ignored) {}
        }
        return 4.0f;
    }

    static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!enabled) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        String dim = level.dimension().location().toString();
        Vec3 center = event.getExplosion().getPosition();
        float power = Math.max(1.5f, explosionRadius(event.getExplosion()));
        double radius = Math.max(3.0, power * 2.1);
        double rSq = radius * radius;
        float dmgBase = Math.max(12.0f, power * 6.5f);
        long worldDay = Math.floorDiv(level.getDayTime(), 24000L);

        for (ServerGroup g : GROUPS.values()) {
            if (!dim.equals(g.dim)) continue;
            List<ServerPlayer> nearby = findNearbyPlayers(level, g, SYNC_RANGE);
            for (ServerActor a : g.actors.values()) {
                if (a.entity != null && a.entity.isAlive()) continue; // Vanilla Explosion.explode already damages living entities!
                Long dead = g.deadDay.get(a.index);
                if (dead != null && dead == worldDay) continue;
                Vec3 pos = new Vec3(a.x, a.y + 0.9, a.z);
                double dSq = pos.distanceToSqr(center);
                if (dSq > rSq) continue;
                double dist = Math.max(0.4, Math.sqrt(dSq));
                double falloff = 1.0 - dist / radius;
                Vec3 dir = pos.subtract(center);
                dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : dir.normalize();
                float dmg = (float) (dmgBase * falloff + 8.0);
                float kb = (float) (1.5 * falloff + 0.8);
                applyServerHitInternal(level, g, a, -1, 1, dmg, kb, true, true, (byte) 2, center, dir, nearby);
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
            long until = serverTick + 320;
            for (ServerActor nearby : g.actors.values()) {
                double dx = nearby.x - a.x, dz = nearby.z - a.z;
                if (Math.abs(nearby.y - a.y) <= 4.0 && (nearby.formation == a.formation || dx * dx + dz * dz <= 121.0)) {
                    if (dx * dx + dz * dz <= 256.0) {
                        nearby.aggroPlayerId = attackerId;
                        nearby.aggroUntil = until;
                        groupAggro = true;
                    }
                }
            }
        }

        var bcast = new LayoutPayloads.CrowdHitBroadcast(
                g.dim, g.id, a.index, attackerId, partOrdinal, damage, kbFactor, nextHp, fatal,
                groupAggro, allowDismember, explosive, bloodKind,
                (float) a.x, (float) (a.y + 0.9), (float) a.z,
                (float) src.x, (float) src.y, (float) src.z,
                (float) dir.x, (float) dir.y, (float) dir.z);
        for (ServerPlayer sp : notifyPlayers) {
            if (sp.connection != null && ForgePackets.hasChannel(sp, LayoutPayloads.CrowdHitBroadcast.TYPE)) {
                ForgePackets.sendToPlayer(sp, bcast);
            }
        }
    }
}
