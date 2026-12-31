package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.WalkAnimationState;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.LogicalSide;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Client-side colliding ragdoll & corpse physics, equipment-adjusted walker HP,
 * damage-scaled knockback, Realistic Cruelty blood hooks, YSM/mob collapses,
 * TaCZ ballistic hits & dismemberment, and next-day respawns.
 */
public final class CrowdRagdolls {
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath("bustling", "textures/entity/white.png");

    private static final float MAX_HP = CrowdLoadouts.CIVILIAN_BASE_HP;
    private static final float HEAD_OVERFLOW_THRESHOLD = 10.0f;
    private static final float LIMB_OVERFLOW_THRESHOLD = 8.0f;
    private static final float CORE_OVERFLOW_THRESHOLD = 22.0f;
    private static final double SABLE_HIT_SPEED_THRESHOLD = 0.20; // blocks/tick (~4.0 m/s)
    private static final int MAX_RAGDOLLS = 64;
    private static final int MAX_PROXIES = 64;
    private static final int MAX_SHARDS = 160;
    private static final int RAGDOLL_LIFETIME = 220;
    private static final int KNOCKDOWN_RECOVERY_TICKS = 50;
    private static final int SHARD_LIFETIME = 180;
    private static final int SHRINK_TICKS = 22;
    private static final int SUBSTEPS = 3;
    private static final float SUB_DT = 0.05f / SUBSTEPS;
    private static final float GRAVITY = 26.0f;
    private static final double MELEE_REACH = 3.5;

    private static final int N_PELVIS = 0, N_CHEST = 1, N_HEAD = 2, N_LHAND = 3, N_RHAND = 4, N_LFOOT = 5, N_RFOOT = 6;
    private static final int NODE_COUNT = 7;

    private static final int BIT_HEAD = 1 << 0;
    private static final int BIT_TORSO = 1 << 1;
    private static final int BIT_LARM = 1 << 2;
    private static final int BIT_RARM = 1 << 3;
    private static final int BIT_LLEG = 1 << 4;
    private static final int BIT_RLEG = 1 << 5;
    private static final int ALL_PARTS = BIT_HEAD | BIT_TORSO | BIT_LARM | BIT_RARM | BIT_LLEG | BIT_RLEG;

    private enum BloodKind {
        MELEE, PROJECTILE, EXPLOSION
    }

    private enum PartType {
        HEAD(BIT_HEAD, 0.22f, 4.0f),
        TORSO(BIT_TORSO, 0.22f, -6.0f),
        LEFT_ARM(BIT_LARM, 0.14f, -4.0f),
        RIGHT_ARM(BIT_RARM, 0.14f, -4.0f),
        LEFT_LEG(BIT_LLEG, 0.15f, -6.0f),
        RIGHT_LEG(BIT_RLEG, 0.15f, -6.0f);

        final int bit;
        final float radius;
        final float centerOffsetPx;

        PartType(int bit, float radius, float centerOffsetPx) {
            this.bit = bit;
            this.radius = radius;
            this.centerOffsetPx = centerOffsetPx;
        }
    }

    private record Appearance(ResourceLocation texture, boolean slim, boolean layered, int tintColor) {}

    private static final class Ragdoll {
        final CrowdData.Emitter emitter;
        final int actorIndex;
        final Appearance appearance;
        final ItemStack[] equipment;
        final float scale;
        final float[] x = new float[NODE_COUNT], y = new float[NODE_COUNT], z = new float[NODE_COUNT];
        final float[] ox = new float[NODE_COUNT], oy = new float[NODE_COUNT], oz = new float[NODE_COUNT];
        final float[] px = new float[NODE_COUNT], py = new float[NODE_COUNT], pz = new float[NODE_COUNT];
        final float[] radii = new float[NODE_COUNT];
        final Vector3f faceFwd = new Vector3f(0, 0, 1);
        int attachedMask = ALL_PARTS;
        int age;
        int hurtFlash;
        float limbDamage;
        boolean fatal;
        int attackerId = -1;
        boolean groupAggro;

        Ragdoll(CrowdData.Emitter emitter, int actorIndex, Appearance appearance, float scale,
                double baseX, double baseY, double baseZ, double vx, double vz, float yaw, boolean fatal) {
            this.emitter = emitter;
            this.actorIndex = actorIndex;
            this.equipment = CrowdEquipmentRender.snapshot(emitter,actorIndex);
            this.appearance = appearance;
            this.scale = scale;
            this.fatal = fatal;
            float fx = (float) Math.sin(yaw);
            float fz = (float) Math.cos(yaw);
            faceFwd.set(fx, 0, fz);
            float lx = fz, lz = -fx;
            initNode(N_PELVIS, baseX, baseY + 0.78 * scale, baseZ, 0.16f * scale);
            initNode(N_CHEST, baseX, baseY + 1.38 * scale, baseZ, 0.18f * scale);
            initNode(N_HEAD, baseX, baseY + 1.72 * scale, baseZ, 0.21f * scale);
            initNode(N_LHAND, baseX + lx * 0.34 * scale, baseY + 0.82 * scale, baseZ + lz * 0.34 * scale, 0.11f * scale);
            initNode(N_RHAND, baseX - lx * 0.34 * scale, baseY + 0.82 * scale, baseZ - lz * 0.34 * scale, 0.11f * scale);
            initNode(N_LFOOT, baseX + lx * 0.13 * scale, baseY + 0.08 * scale, baseZ + lz * 0.13 * scale, 0.12f * scale);
            initNode(N_RFOOT, baseX - lx * 0.13 * scale, baseY + 0.08 * scale, baseZ - lz * 0.13 * scale, 0.12f * scale);
            for (int i = 0; i < NODE_COUNT; i++) {
                ox[i] = x[i] - (float) (vx * SUB_DT);
                oz[i] = z[i] - (float) (vz * SUB_DT);
                px[i] = x[i];
                py[i] = y[i];
                pz[i] = z[i];
            }
        }

        private void initNode(int i, double nx, double ny, double nz, float r) {
            x[i] = ox[i] = px[i] = (float) nx;
            y[i] = oy[i] = py[i] = (float) ny;
            z[i] = oz[i] = pz[i] = (float) nz;
            radii[i] = r;
        }

        void syncPrev() {
            System.arraycopy(x, 0, px, 0, NODE_COUNT);
            System.arraycopy(y, 0, py, 0, NODE_COUNT);
            System.arraycopy(z, 0, pz, 0, NODE_COUNT);
        }
    }

    /** Colliding corpse / knockdown physics wrapper for YSM models and vanilla/mod mobs. */
    private static final class ProxyCorpse {
        final CrowdData.Emitter emitter;
        final int actorIndex;
        final Entity entity;
        final ItemStack[] equipment;
        final float scale;
        final float height;
        final float radius;
        final boolean isYsm;
        final boolean isMount;
        final CrowdTeams.Mount mount;
        boolean fatal;
        int attackerId = -1;
        boolean groupAggro;
        float x, y, z, px, py, pz, vx, vy, vz;
        float yaw, fallPitch, fallRoll, prevFallPitch, prevFallRoll;
        final float fallYaw;
        final float targetRoll;
        int age;
        int hurtFlash;

        ProxyCorpse(CrowdData.Emitter emitter, int actorIndex, Entity entity, float scale, float height, float radius,
                    boolean isYsm, boolean fatal, double x, double y, double z,
                    double vx, double vy, double vz, float yaw, Vec3 impactDir) {
            this(emitter, actorIndex, entity, scale, height, radius, isYsm, false, null, fatal,
                    x, y, z, vx, vy, vz, yaw, impactDir);
        }

        ProxyCorpse(CrowdData.Emitter emitter, int actorIndex, Entity entity, float scale, float height, float radius,
                    boolean isYsm, boolean isMount, CrowdTeams.Mount mount, boolean fatal, double x, double y, double z,
                    double vx, double vy, double vz, float yaw, Vec3 impactDir) {
            this.emitter = emitter;
            this.actorIndex = actorIndex;
            this.equipment = isMount ? null : CrowdEquipmentRender.snapshot(emitter, actorIndex);
            this.entity = entity;
            this.scale = scale;
            this.height = height;
            this.radius = Math.max(0.24f, radius);
            this.isYsm = isYsm;
            this.isMount = isMount;
            this.mount = mount;
            this.fatal = fatal;
            this.x = this.px = (float) x;
            this.y = this.py = (float) y;
            this.z = this.pz = (float) z;
            this.vx = (float) vx;
            this.vy = (float) vy;
            this.vz = (float) vz;
            this.yaw = yaw;
            float hitAngle = (float) Math.atan2(impactDir.x, impactDir.z);
            this.fallYaw = Double.isFinite(hitAngle) ? hitAngle : yaw;
            if (isMount) {
                float side = RNG.nextBoolean() ? 1.0f : -1.0f;
                this.targetRoll = TerrainHazards.isMechanicalMount(mount)
                        ? side * (0.55f + RNG.nextFloat() * 0.25f)
                        : side * (float) (Math.PI * 0.5);
            } else {
                this.targetRoll = (RNG.nextFloat() - 0.5f) * 0.55f;
            }
            this.hurtFlash = isMount ? 7 : 6;
        }

        void syncPrev() {
            px = x; py = y; pz = z;
            prevFallPitch = fallPitch;
            prevFallRoll = fallRoll;
        }
    }

    private static final class SeveredPart {
        final PartType type;
        final Appearance appearance;
        final float scale;
        float x, y, z, px, py, pz, vx, vy, vz;
        float rx, ry, rz, prx, pry, prz, avx, avy, avz;
        int age;
        int hurtFlash;

        SeveredPart(PartType type, Appearance appearance, float scale, float x, float y, float z,
                    float vx, float vy, float vz, float rx, float ry, float rz, float avx, float avy, float avz) {
            this.type = type;
            this.appearance = appearance;
            this.scale = scale;
            this.x = this.px = x;
            this.y = this.py = y;
            this.z = this.pz = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.rx = this.prx = rx;
            this.ry = this.pry = ry;
            this.rz = this.prz = rz;
            this.avx = avx;
            this.avy = avy;
            this.avz = avz;
            this.hurtFlash = 5;
        }

        void syncPrev() {
            px = x; py = y; pz = z;
            prx = rx; pry = ry; prz = rz;
        }
    }

    private static final long FEAR_SITE_TTL_TICKS = 600L;
    private record DeathSite(double x, double y, double z, long tick) {}
    private record BulletTrace(Vec3 pos, int seenTicks, Set<Object> hitTargets) {}
    private static final class PendingShot {
        final Vec3 eye, dir;
        final long gameTime;
        boolean checked, resolved;
        PendingShot(Vec3 eye, Vec3 dir, long gameTime) {
            this.eye = eye; this.dir = dir; this.gameTime = gameTime;
        }
    }
    private static final Object ALREADY_RESOLVED = new Object();
    private record MuzzleFlashFx(double x, double y, double z, ResourceLocation texture, float scale, float rotDeg, long expiresMs) {}
    private static final class EntityHurtFlash {
        final Entity entity;
        int ticks;
        EntityHurtFlash(Entity entity, int ticks) {
            this.entity = entity;
            this.ticks = ticks;
        }
    }

    private static final List<Ragdoll> RAGDOLLS = new ArrayList<>();
    private static final List<ProxyCorpse> PROXIES = new ArrayList<>();
    private static final List<SeveredPart> SHARDS = new ArrayList<>();
    private static final List<EntityHurtFlash> HURT_ENTITY_FLASHES = new ArrayList<>();
    private static final Map<CrowdData.Emitter, Set<Integer>> RAGDOLLED_KEYS = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Map<Integer, Float>> HEALTH = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Map<Integer, Float>> MOUNT_HEALTH = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Map<Integer, Long>> DEAD_MOUNT_DAY = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Map<Integer, float[]>> PART_DAMAGE = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Map<Integer, Long>> DEAD_DAY = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Map<Integer, DeathSite>> DEAD_SITES = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Long> FIRST_SEEN_MS = new IdentityHashMap<>();
    private static final Map<String, Long> SABLE_COOLDOWN = new HashMap<>();
    private static final Map<String, Long> LAST_HIT_TICK = new HashMap<>();
    private static final Map<Integer, Long> MONSTER_HIT_COOLDOWN = new HashMap<>();
    private static final List<Mob> FRAME_HOSTILES = new ArrayList<>();
    private static final Map<Integer, BulletTrace> BULLETS = new HashMap<>();
    private static final Map<Integer, Set<String>> PROJECTILE_HITS = new HashMap<>();
    private static final Map<UUID, Long> CROWD_FIRED_PROJ = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Deque<PendingShot> PENDING_SHOTS = new ArrayDeque<>();
    private static final List<MuzzleFlashFx> MUZZLE_FLASHES = new ArrayList<>();
    private static final List<CrowdNavigation.ActiveActor> TICK_ACTORS = new ArrayList<>(256);
    private static long tickActorsStamp = Long.MIN_VALUE;
    private static final List<Projectile> SCRATCH_PROJS = new ArrayList<>(32);
    private static final List<AABB> SCRATCH_COLLIDERS = new ArrayList<>(32);
    private static final List<VoxelShape> SCRATCH_SHAPES = new ArrayList<>(16);
    private static final BlockPos.MutableBlockPos SCRATCH_POS = new BlockPos.MutableBlockPos();
    private static final RandomSource RNG = RandomSource.createThreadSafe();

    private static PlayerModel<?> wideModel;
    private static PlayerModel<?> slimModel;
    private static ClientLevel activeWorld;
    private static long activeDay = Long.MIN_VALUE;
    private static TaczApi taczApi;
    private static BloodApi bloodApi;
    private static boolean hooksInstalled;

    private CrowdRagdolls() {}

    private static final Field WALK_SPEED_OLD = findDeclaredField(WalkAnimationState.class, "speedOld");
    private static final Field WALK_SPEED = findDeclaredField(WalkAnimationState.class, "speed");
    private static final Field WALK_POSITION = findDeclaredField(WalkAnimationState.class, "position");
    private static final Field HORSE_EAT = findDeclaredField(AbstractHorse.class, "eatAnim");
    private static final Field HORSE_EAT_O = findDeclaredField(AbstractHorse.class, "eatAnimO");
    private static final Field HORSE_STAND = findDeclaredField(AbstractHorse.class, "standAnim");
    private static final Field HORSE_STAND_O = findDeclaredField(AbstractHorse.class, "standAnimO");
    private static final Field HORSE_MOUTH = findDeclaredField(AbstractHorse.class, "mouthAnim");
    private static final Field HORSE_MOUTH_O = findDeclaredField(AbstractHorse.class, "mouthAnimO");

    private static Field findDeclaredField(Class<?> cls, String name) {
        try {
            Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static float getFloatField(Field f, Object obj) {
        if (f == null || obj == null) return 0f;
        try { return f.getFloat(obj); } catch (Throwable ignored) { return 0f; }
    }

    private static void setFloatField(Field f, Object obj, float val) {
        if (f == null || obj == null) return;
        try { f.setFloat(obj, val); } catch (Throwable ignored) {}
    }

    /** Zeroes all limb walk animation fields (speedOld, speed, position) so dead mount/mob corpses never twitch. */
    static void freezeWalkAnimation(WalkAnimationState state) {
        if (state == null) return;
        setFloatField(WALK_SPEED_OLD, state, 0f);
        setFloatField(WALK_SPEED, state, 0f);
        setFloatField(WALK_POSITION, state, 0f);
        state.setSpeed(0f);
        if (WALK_SPEED_OLD == null) {
            state.update(0f, 1f);
            state.update(0f, 1f);
        }
    }

    static void install() {
        CrowdNavigation.ragdollCheck = CrowdRagdolls::isRagdolled;
        CrowdRoster.clientMountDeadCheck = CrowdRagdolls::isMountDeadToday;
        CrowdNavigation.aggroStrikeHook = CrowdRagdolls::onAggroStrike;
        CrowdNavigation.fearHook = CrowdRagdolls::computeFear;
        CrowdNavigation.targetLookupHook = CrowdRagdolls::locateCombatTarget;
        CrowdNavigation.hostileScanHook = CrowdRagdolls::nearestHostileMob;
        CrowdNavigation.hostileListHook = CrowdRagdolls::collectNearbyHostiles;
        CrowdNavigation.gunCheckHook = CrowdEquipmentRender::hasTaczGun;
        CrowdNavigation.rangedWeaponHook = CrowdEquipmentRender::hasRangedWeapon;
        CrowdNavigation.gunFireHook = CrowdRagdolls::onWalkerGunFire;
        CrowdNavigation.gunReloadHook = CrowdRagdolls::onWalkerGunReload;
        CrowdNavigation.lineOfSightHook = CrowdRagdolls::hasTargetLineOfSight;
        WorldSystem.onRagdollDisabled = CrowdRagdolls::onRagdollDisabled;
    }

    static void onLoadComplete(FMLLoadCompleteEvent event) {
        if (hooksInstalled) return;
        hooksInstalled = true;
        installTaczHooks();
        installBloodHooks();
    }

    static boolean combatActive() {
        return WorldSystem.enabled && WorldSystem.ragdollCombat;
    }

    private static boolean ragdollPhysicsActive() {
        return WorldSystem.enabled && WorldSystem.ragdollCombat;
    }

    private static void onRagdollDisabled() {
        clear();
    }

    private static void clearPhysicsOnly() {
        RAGDOLLS.clear();
        PROXIES.clear();
        SHARDS.clear();
        clearEntityHurtFlashes();
        RAGDOLLED_KEYS.clear();
        PART_DAMAGE.clear();
    }

    static boolean isRagdolled(CrowdData.Emitter emitter, int index) {
        if (!combatActive() || emitter == null) return false;
        var indices = RAGDOLLED_KEYS.get(emitter);
        if (indices != null && indices.contains(index)) return true;
        return isDeadToday(emitter, index);
    }

    static int deadCount(CrowdData.Emitter emitter) {
        if (!combatActive() || emitter == null || NodeGeometry.inverted(emitter)) return 0;
        Map<Integer, Long> map = DEAD_DAY.get(emitter);
        if (map == null || map.isEmpty()) return 0;
        int limit = CrowdRoster.requested(emitter);
        int count = 0;
        for (var entry : map.entrySet()) {
            if (entry.getKey() < limit && entry.getValue() == activeDay) count++;
        }
        return count;
    }

    static int aliveCount(CrowdData.Emitter emitter, int total) {
        if (total <= 0) return 0;
        return Math.max(0, total - deadCount(emitter));
    }

    static int activeCorpseCount() {
        return RAGDOLLS.size() + PROXIES.size();
    }

    static int activeShardCount() {
        return SHARDS.size();
    }

    static String formatRespawnCountdown(Level level) {
        if (level == null) return "00:00";
        long remTicks = 24000L - Math.floorMod(level.getDayTime(), 24000L);
        long secs = Math.max(0L, (remTicks + 19L) / 20L);
        return formatDuration(secs);
    }

    private static String formatDuration(long totalSecs) {
        long s = Math.max(0L, totalSecs);
        long h = s / 3600L;
        long m = (s % 3600L) / 60L;
        long rem = s % 60L;
        return h > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, rem)
                : String.format(Locale.ROOT, "%02d:%02d", m, rem);
    }

    private static List<CrowdNavigation.ActiveActor> tickActors(ClientLevel level) {
        if (level == null) return List.of();
        long now = level.getGameTime();
        if (tickActorsStamp != now) {
            tickActorsStamp = now;
            TICK_ACTORS.clear();
            CrowdNavigation.collectActiveActors(level, TICK_ACTORS::add);
        }
        return TICK_ACTORS;
    }

    public static void clear() {
        RAGDOLLS.clear();
        PROXIES.clear();
        SHARDS.clear();
        clearEntityHurtFlashes();
        RAGDOLLED_KEYS.clear();
        HEALTH.clear();
        MOUNT_HEALTH.clear();
        DEAD_MOUNT_DAY.clear();
        PART_DAMAGE.clear();
        DEAD_DAY.clear();
        DEAD_SITES.clear();
        FIRST_SEEN_MS.clear();
        SABLE_COOLDOWN.clear();
        LAST_HIT_TICK.clear();
        MONSTER_HIT_COOLDOWN.clear();
        FRAME_HOSTILES.clear();
        BULLETS.clear();
        PROJECTILE_HITS.clear();
        CROWD_FIRED_PROJ.clear();
        PENDING_SHOTS.clear();
        MUZZLE_FLASHES.clear();
        TICK_ACTORS.clear();
        tickActorsStamp = Long.MIN_VALUE;
        SCRATCH_PROJS.clear();
        SCRATCH_COLLIDERS.clear();
        SCRATCH_SHAPES.clear();
        activeWorld = null;
        activeDay = Long.MIN_VALUE;
    }

    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!combatActive() || mc.level == null || mc.player == null) {
            if (activeWorld != null || !RAGDOLLS.isEmpty() || !PROXIES.isEmpty() || !SHARDS.isEmpty()
                    || !HURT_ENTITY_FLASHES.isEmpty() || !FRAME_HOSTILES.isEmpty()
                    || !DEAD_DAY.isEmpty() || !HEALTH.isEmpty() || !MOUNT_HEALTH.isEmpty() || !DEAD_MOUNT_DAY.isEmpty() || !DEAD_SITES.isEmpty()
                    || !FIRST_SEEN_MS.isEmpty() || !LAST_HIT_TICK.isEmpty() || !CROWD_FIRED_PROJ.isEmpty()
                    || !PENDING_SHOTS.isEmpty() || !BULLETS.isEmpty() || !MUZZLE_FLASHES.isEmpty()) {
                clear();
            }
            return;
        }
        if (activeWorld != mc.level) {
            clear();
            activeWorld = mc.level;
        }
        if (mc.isPaused() || !mc.level.tickRateManager().runsNormally()) return;
        if (!ragdollPhysicsActive() && (!RAGDOLLS.isEmpty() || !PROXIES.isEmpty() || !SHARDS.isEmpty())) {
            clearPhysicsOnly();
        }
        long perfStart = System.nanoTime();
        tickActorsStamp = Long.MIN_VALUE;
        long nowGameTick = mc.level.getGameTime();
        if (!LAST_HIT_TICK.isEmpty() && (nowGameTick & 63L) == 0L) {
            LAST_HIT_TICK.values().removeIf(t -> nowGameTick - t > 40L);
        }

        // Next-day respawn: reset any deaths recorded on a previous Minecraft day
        long day = currentDay(mc.level);
        if (day != activeDay) {
            activeDay = day;
            expireOldDeaths(day);
        } else if (!DEAD_DAY.isEmpty() || !DEAD_MOUNT_DAY.isEmpty()) {
            expireOldDeaths(day);
        }

        if (!WorldSystem.isCompatDisabled("tacz")) {
            sweepTaczBullets(mc);
            flushPendingShots(mc);
        } else {
            BULLETS.clear();
            PENDING_SHOTS.clear();
        }
        if (!WorldSystem.isCompatDisabled("sable") && !WorldSystem.serverComputeActive) {
            sweepSableCollisions(mc);
        }
        refreshHostiles(mc);
        if (!WorldSystem.serverComputeActive) {
            sweepProjectileImpacts(mc);
        } else if (!PROJECTILE_HITS.isEmpty()) {
            PROJECTILE_HITS.clear();
        }
        if (mc.getSingleplayerServer() != null && !WorldSystem.serverComputeActive) {
            sweepHostileMobAttacks(mc);
            steerHostileMobsTowardCrowds(mc);
        }

        // Update PlayerModel death ragdolls (death-only; non-fatal hits never spawn ragdolls)
        for (Iterator<Ragdoll> it = RAGDOLLS.iterator(); it.hasNext(); ) {
            Ragdoll r = it.next();
            r.age++;
            if (r.hurtFlash > 0) r.hurtFlash--;
            if (r.fatal) {
                var siteMap = DEAD_SITES.computeIfAbsent(r.emitter, ignored -> new HashMap<>());
                DeathSite prev = siteMap.get(r.actorIndex);
                long stamp = prev != null ? prev.tick() : (mc.level != null ? mc.level.getGameTime() : 0L);
                siteMap.put(r.actorIndex, new DeathSite(r.x[N_PELVIS], r.y[N_PELVIS], r.z[N_PELVIS], stamp));
            }
            if (r.age >= RAGDOLL_LIFETIME || (r.attachedMask == 0 && r.age >= RAGDOLL_LIFETIME - 20)) {
                unmarkRagdollKey(r.emitter, r.actorIndex);
                it.remove();
            }
        }

        // Update YSM / Mob / Mount death ProxyCorpses
        for (Iterator<ProxyCorpse> it = PROXIES.iterator(); it.hasNext(); ) {
            ProxyCorpse p = it.next();
            p.age++;
            if (p.hurtFlash > 0) p.hurtFlash--;
            if (p.fatal && !p.isMount) {
                var siteMap = DEAD_SITES.computeIfAbsent(p.emitter, ignored -> new HashMap<>());
                DeathSite prev = siteMap.get(p.actorIndex);
                long stamp = prev != null ? prev.tick() : (mc.level != null ? mc.level.getGameTime() : 0L);
                siteMap.put(p.actorIndex, new DeathSite(p.x, p.y, p.z, stamp));
            }
            if (p.age >= RAGDOLL_LIFETIME) {
                if (!p.isMount) unmarkRagdollKey(p.emitter, p.actorIndex);
                it.remove();
            }
        }

        tickEntityHurtFlashes();

        for (Iterator<SeveredPart> it = SHARDS.iterator(); it.hasNext(); ) {
            SeveredPart s = it.next();
            s.age++;
            if (s.hurtFlash > 0) s.hurtFlash--;
            if (s.age >= SHARD_LIFETIME) it.remove();
        }

        stepPhysics(mc);
        ModPerfHud.addCpuTickNs(System.nanoTime() - perfStart);
    }

    private static long currentDay(ClientLevel level) {
        return Math.floorDiv(level.getDayTime(), 24000L);
    }

    private static boolean isDeadToday(CrowdData.Emitter emitter, int index) {
        if (emitter == null || activeDay == Long.MIN_VALUE) return false;
        Map<Integer, Long> map = DEAD_DAY.get(emitter);
        Long dead = map == null ? null : map.get(index);
        return dead != null && dead == activeDay;
    }

    private static void markDeadToday(CrowdData.Emitter emitter, int index, ClientLevel level,
                                      double x, double y, double z) {
        if (emitter == null || level == null) return;
        long day = currentDay(level);
        activeDay = day;
        DEAD_DAY.computeIfAbsent(emitter, ignored -> new HashMap<>()).put(index, day);
        DEAD_SITES.computeIfAbsent(emitter, ignored -> new HashMap<>()).put(index, new DeathSite(x, y, z, level.getGameTime()));
        setHp(emitter, index, 0f);
    }

    private static boolean isMountDeadToday(CrowdData.Emitter emitter, int index) {
        if (emitter == null || activeDay == Long.MIN_VALUE) return false;
        Map<Integer, Long> map = DEAD_MOUNT_DAY.get(emitter);
        Long dead = map == null ? null : map.get(index);
        return dead != null && dead == activeDay;
    }

    private static void markMountDeadToday(CrowdData.Emitter emitter, int index, ClientLevel level) {
        if (emitter == null || level == null) return;
        long day = currentDay(level);
        activeDay = day;
        DEAD_MOUNT_DAY.computeIfAbsent(emitter, ignored -> new HashMap<>()).put(index, day);
        setMountHp(emitter, index, 0f);
    }

    private static float getMountHp(CrowdData.Emitter emitter, int index, CrowdTeams.Mount mount) {
        float max = CrowdLoadouts.mountMaxHp(mount);
        if (emitter == null) return max;
        Map<Integer, Float> map = MOUNT_HEALTH.get(emitter);
        if (map == null) return max;
        Float hp = map.get(index);
        return hp == null ? max : hp;
    }

    private static void setMountHp(CrowdData.Emitter emitter, int index, float hp) {
        if (emitter == null) return;
        MOUNT_HEALTH.computeIfAbsent(emitter, ignored -> new HashMap<>()).put(index, Math.max(0f, hp));
    }

    private static void expireOldDeaths(long day) {
        for (Iterator<Map.Entry<CrowdData.Emitter, Map<Integer, Long>>> mit = DEAD_MOUNT_DAY.entrySet().iterator(); mit.hasNext(); ) {
            var eEntry = mit.next();
            var emitter = eEntry.getKey();
            var mountDays = eEntry.getValue();
            var mHpMap = MOUNT_HEALTH.get(emitter);
            for (Iterator<Map.Entry<Integer, Long>> it = mountDays.entrySet().iterator(); it.hasNext(); ) {
                var idxEntry = it.next();
                if (idxEntry.getValue() != day) {
                    if (mHpMap != null) mHpMap.remove(idxEntry.getKey());
                    it.remove();
                }
            }
            if (mountDays.isEmpty()) mit.remove();
            if (mHpMap != null && mHpMap.isEmpty()) MOUNT_HEALTH.remove(emitter);
        }
        for (Iterator<Map.Entry<CrowdData.Emitter, Map<Integer, Long>>> eit = DEAD_DAY.entrySet().iterator(); eit.hasNext(); ) {
            var eEntry = eit.next();
            var emitter = eEntry.getKey();
            var deadDays = eEntry.getValue();
            var hpMap = HEALTH.get(emitter);
            var partMap = PART_DAMAGE.get(emitter);
            var siteMap = DEAD_SITES.get(emitter);
            for (Iterator<Map.Entry<Integer, Long>> it = deadDays.entrySet().iterator(); it.hasNext(); ) {
                var idxEntry = it.next();
                if (idxEntry.getValue() != day) {
                    int idx = idxEntry.getKey();
                    if (hpMap != null) hpMap.remove(idx);
                    if (partMap != null) partMap.remove(idx);
                    if (siteMap != null) siteMap.remove(idx);
                    it.remove();
                }
            }
            if (deadDays.isEmpty()) eit.remove();
            if (hpMap != null && hpMap.isEmpty()) HEALTH.remove(emitter);
            if (partMap != null && partMap.isEmpty()) PART_DAMAGE.remove(emitter);
            if (siteMap != null && siteMap.isEmpty()) DEAD_SITES.remove(emitter);
        }
    }

    private static boolean computeFear(CrowdData.Emitter emitter, double x, double y, double z, CrowdFear.Field field) {
        field.reset();
        if (!combatActive() || emitter == null) return false;
        Map<Integer, DeathSite> sites = DEAD_SITES.get(emitter);
        if (sites == null || sites.isEmpty()) return false;
        Map<Integer, Long> days = DEAD_DAY.get(emitter);
        if (days == null) return false;
        Minecraft mc = Minecraft.getInstance();
        long nowTick = mc.level != null ? mc.level.getGameTime() : 0L;
        for (var entry : sites.entrySet()) {
            Long day = days.get(entry.getKey());
            if (day == null || day != activeDay) continue;
            DeathSite site = entry.getValue();
            if (nowTick > 0L && nowTick - site.tick() > FEAR_SITE_TTL_TICKS) continue;
            field.add(x - site.x(), y - site.y(), z - site.z());
        }
        return field.strength > 0;
    }

    private static float[] partPool(CrowdData.Emitter emitter, int index) {
        return PART_DAMAGE.computeIfAbsent(emitter, ignored -> new HashMap<>())
                .computeIfAbsent(index, ignored -> new float[PartType.values().length]);
    }

    private static void sweepSableCollisions(Minecraft mc) {
        if (mc.level == null) return;
        if (!SableObstacles.CLIENT.enabled()) SableObstacles.CLIENT.begin(mc.level);
        if (!SableObstacles.CLIENT.enabled()) return;
        long now = mc.level.getGameTime();
        SABLE_COOLDOWN.entrySet().removeIf(e -> now - e.getValue() >= 12);

        var actors = tickActors(mc.level);
        for (CrowdNavigation.ActiveActor a : actors) {
            String key = a.emitter().id + "#" + a.index();
            Long prevTick = SABLE_COOLDOWN.get(key);
            if (prevTick != null && now - prevTick < 12) continue;
            double r = a.radius() + 0.12;
            AABB box = new AABB(a.x() - r, a.y(), a.z() - r, a.x() + r, a.y() + a.height(), a.z() + r);
            SablePlots.Frame space = a.emitter().subLevel == null ? null : SablePlots.frame(mc.level, a.emitter(), false);
            SableObstacles.CollisionHit col = SableObstacles.CLIENT.highSpeedHit(a.emitter().subLevel, space, box, SABLE_HIT_SPEED_THRESHOLD);
            if (col == null) continue;
            SABLE_COOLDOWN.put(key, now);
            double speedBps = col.speedPerTick() * 20.0;
            boolean lowSpeed = speedBps < 8.5;
            double damage = lowSpeed
                    ? Math.min(Math.clamp((speedBps - 3.5) * 0.75, 1.0, 4.0), Math.max(0.0, getHp(a.emitter(), a.index()) - 1.0))
                    : Math.clamp((speedBps - 3.0) * 1.75, 8.0, 38.0);
            Vec3 vel = col.impactVelocity();
            if (space != null) {
                Vec3 worldPos = space.toWorld(box.getCenter());
                box = new AABB(worldPos.x - r, worldPos.y - a.height() * 0.5, worldPos.z - r,
                        worldPos.x + r, worldPos.y + a.height() * 0.5, worldPos.z + r);
            }
            Vec3 dir = vel.lengthSqr() < 1e-6 ? new Vec3(0, 0.25, 1).normalize() : vel.normalize();
            Vec3 hitPos = box.getCenter();
            PartType hitPart = speedBps >= 14.5 ? PartType.TORSO
                    : PartType.values()[1 + Math.floorMod(a.index() + (int) now, PartType.values().length - 1)];
            applyImpact(mc, new HitCandidate(a, null, null, hitPart, hitPos, box, 0),
                    hitPos.subtract(dir), dir, damage, Math.max(1.35, speedBps * 0.16), !lowSpeed, speedBps >= 16.0, BloodKind.EXPLOSION);
        }

        if (!RAGDOLLS.isEmpty()) for (Ragdoll r : new ArrayList<>(RAGDOLLS)) {
            if (r.attachedMask == 0) continue;
            String key = r.emitter.id + "#" + r.actorIndex;
            Long prevTick = SABLE_COOLDOWN.get(key);
            if (prevTick != null && now - prevTick < 12) continue;
            AABB box = new AABB(r.x[N_CHEST] - 0.35, r.y[N_PELVIS] - 0.2, r.z[N_CHEST] - 0.35,
                    r.x[N_CHEST] + 0.35, r.y[N_CHEST] + 0.45, r.z[N_CHEST] + 0.35);
            SablePlots.Frame space = r.emitter.subLevel == null ? null : SablePlots.frame(mc.level, r.emitter, false);
            SableObstacles.CollisionHit col = SableObstacles.CLIENT.highSpeedHit(r.emitter.subLevel, space, box, SABLE_HIT_SPEED_THRESHOLD);
            if (col == null) continue;
            SABLE_COOLDOWN.put(key, now);
            double speedBps = col.speedPerTick() * 20.0;
            boolean lowSpeed = speedBps < 8.5;
            double damage = lowSpeed
                    ? Math.min(Math.clamp((speedBps - 3.5) * 0.65, 1.0, 3.5), Math.max(0.0, getHp(r.emitter, r.actorIndex) - 1.0))
                    : Math.clamp((speedBps - 3.0) * 1.55, 7.0, 34.0);
            Vec3 vel = col.impactVelocity();
            Vec3 dir = vel.lengthSqr() < 1e-6 ? new Vec3(0, 0.25, 1).normalize() : vel.normalize();
            Vec3 hitPos = box.getCenter();
            PartType hitPart = speedBps >= 14.5 ? PartType.TORSO : PartType.LEFT_LEG;
            applyImpact(mc, new HitCandidate(null, r, null, hitPart, hitPos, box, 0),
                    hitPos.subtract(dir), dir, damage, Math.max(1.25, speedBps * 0.14), !lowSpeed, speedBps >= 16.0, BloodKind.EXPLOSION);
        }

        if (!PROXIES.isEmpty()) for (ProxyCorpse p : new ArrayList<>(PROXIES)) {
            if (p.isMount) continue;
            String key = p.emitter.id + "#" + p.actorIndex;
            Long prevTick = SABLE_COOLDOWN.get(key);
            if (prevTick != null && now - prevTick < 12) continue;
            AABB box = new AABB(p.x - p.radius, p.y, p.z - p.radius, p.x + p.radius, p.y + Math.max(0.6f, p.height * 0.6f), p.z + p.radius);
            SablePlots.Frame space = p.emitter.subLevel == null ? null : SablePlots.frame(mc.level, p.emitter, false);
            SableObstacles.CollisionHit col = SableObstacles.CLIENT.highSpeedHit(p.emitter.subLevel, space, box, SABLE_HIT_SPEED_THRESHOLD);
            if (col == null) continue;
            SABLE_COOLDOWN.put(key, now);
            double speedBps = col.speedPerTick() * 20.0;
            boolean lowSpeed = speedBps < 8.5;
            double damage = lowSpeed
                    ? Math.min(Math.clamp((speedBps - 3.5) * 0.65, 1.0, 3.5), Math.max(0.0, getHp(p.emitter, p.actorIndex) - 1.0))
                    : Math.clamp((speedBps - 3.0) * 1.55, 7.0, 34.0);
            Vec3 vel = col.impactVelocity();
            Vec3 dir = vel.lengthSqr() < 1e-6 ? new Vec3(0, 0.25, 1).normalize() : vel.normalize();
            Vec3 hitPos = box.getCenter();
            applyImpact(mc, new HitCandidate(null, null, p, PartType.TORSO, hitPos, box, 0),
                    hitPos.subtract(dir), dir, damage, Math.max(1.25, speedBps * 0.14), !lowSpeed, speedBps >= 16.0, BloodKind.EXPLOSION);
        }
    }

    private static float getHp(CrowdData.Emitter emitter, int index) {
        if (emitter == null) return MAX_HP;
        Map<Integer, Float> map = HEALTH.get(emitter);
        if (map == null) return CrowdLoadouts.maxHp(emitter, index);
        Float hp = map.get(index);
        return hp == null ? CrowdLoadouts.maxHp(emitter, index) : hp;
    }

    private static void setHp(CrowdData.Emitter emitter, int index, float hp) {
        if (emitter == null) return;
        HEALTH.computeIfAbsent(emitter, ignored -> new HashMap<>()).put(index, Math.max(0f, hp));
    }

    private static void unmarkRagdollKey(CrowdData.Emitter emitter, int index) {
        if (emitter == null) return;
        var set = RAGDOLLED_KEYS.get(emitter);
        if (set != null) {
            set.remove(index);
            if (set.isEmpty()) RAGDOLLED_KEYS.remove(emitter);
        }
    }

    private static float findStandFloor(ClientLevel level, float x, float y, float z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int topY = (int) Math.floor(y + 0.5);
        for (int dy = 0; dy <= 3; dy++) {
            pos.set(bx, topY - dy, bz);
            var shape = level.getBlockState(pos).getCollisionShape(level, pos);
            if (!shape.isEmpty()) {
                return (float) (pos.getY() + shape.max(net.minecraft.core.Direction.Axis.Y));
            }
        }
        return y;
    }

    /** Handles client-side melee punches / weapon swings against nearby crowd walkers and ragdolls. */
    public static boolean tryMeleeAttack(Minecraft mc) {
        if (!combatActive() || mc.level == null || mc.player == null) return false;
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.ENTITY) return false;
        Player player = mc.player;
        if (player.getMainHandItem().getItem().getClass().getName().startsWith("com.tacz.")) return false;
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getViewVector(1f).normalize();
        double reach = MELEE_REACH;
        BlockHitResult blockHit = mc.level.clip(new ClipContext(eye, eye.add(dir.scale(reach)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (blockHit.getType() != HitResult.Type.MISS) {
            reach = Math.min(reach, eye.distanceTo(blockHit.getLocation()));
        }
        Vec3 end = eye.add(dir.scale(reach));

        double atkDamage = 1.0;
        var dmgAttr = player.getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmgAttr != null) atkDamage = Math.max(1.0, dmgAttr.getValue());
        boolean crit = !player.onGround() && player.fallDistance > 0.0F && !player.isInWater();
        if (crit) atkDamage *= 1.5;
        double kbFactor = player.isSprinting() ? 1.55 : 0.45;

        HitCandidate best = findClosestHit(mc.level, eye, end, 0.14);
        if (best == null) return false;

        player.swing(InteractionHand.MAIN_HAND);
        applyImpact(mc, best, eye, dir, atkDamage, kbFactor, true, false, BloodKind.MELEE);
        return true;
    }

    private static void refreshHostiles(Minecraft mc) {
        FRAME_HOSTILES.clear();
        if (mc.level == null) return;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof Mob mob && mob instanceof Enemy && mob.isAlive()) {
                FRAME_HOSTILES.add(mob);
            }
        }
    }

    private static boolean locateCombatTarget(int entityId, double[] outXyz) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || entityId < 0) return false;
        Entity e = mc.level.getEntity(entityId);
        if (e instanceof Player p) {
            if (!p.isAlive() || p.isSpectator()) return false;
            outXyz[0] = p.getX(); outXyz[1] = p.getY(); outXyz[2] = p.getZ();
            return true;
        }
        if (e instanceof LivingEntity le && le.isAlive() && !le.isSpectator()) {
            outXyz[0] = le.getX(); outXyz[1] = le.getY(); outXyz[2] = le.getZ();
            return true;
        }
        return false;
    }

    private static int nearestHostileMob(CrowdData.Emitter row, double x, double y, double z, double range) {
        Minecraft mc = Minecraft.getInstance();
        double bestSq = range * range;
        int bestId = -1;
        Vec3 srcEye = new Vec3(x, y + 1.48, z);
        for (Mob mob : FRAME_HOSTILES) {
            if (!mob.isAlive()) continue;
            double dx = mob.getX() - x, dy = mob.getY() - y, dz = mob.getZ() - z;
            if (Math.abs(dy) > 5.0) continue;
            double dSq = dx * dx + dz * dz;
            if (dSq >= bestSq) continue;
            // Always alert on hostile mobs within direct 12m proximity even if standing just across the layout border
            if (dSq > 144.0 && !CrowdNavigation.targetInRegionRange(row, mob.getX(), mob.getZ())) continue;
            if (mc.level != null && dSq > 2.25 && resolveAimSpot(mc.level, srcEye, mob, mc.player) == null) continue;
            bestSq = dSq;
            bestId = mob.getId();
        }
        return bestId;
    }

    /** Collects all nearby living hostile mobs within range for multi-target squad force-splitting. */
    private static void collectNearbyHostiles(CrowdData.Emitter row, double x, double y, double z,
                                              double range, List<Integer> outIds) {
        outIds.clear();
        Minecraft mc = Minecraft.getInstance();
        double maxSq = range * range;
        Vec3 srcEye = new Vec3(x, y + 1.48, z);
        for (Mob mob : FRAME_HOSTILES) {
            if (!mob.isAlive()) continue;
            double dx = mob.getX() - x, dy = mob.getY() - y, dz = mob.getZ() - z;
            if (Math.abs(dy) > 6.0) continue;
            double dSq = dx * dx + dz * dz;
            if (dSq > maxSq) continue;
            if (dSq > 196.0 && !CrowdNavigation.targetInRegionRange(row, mob.getX(), mob.getZ())) continue;
            if (mc.level != null && dSq > 64.0 && resolveAimSpot(mc.level, srcEye, mob, mc.player) == null) continue;
            outIds.add(mob.getId());
            if (outIds.size() >= 12) break;
        }
    }

    private static void sweepHostileMobAttacks(Minecraft mc) {
        if (FRAME_HOSTILES.isEmpty() || mc.level == null) return;
        long now = mc.level.getGameTime();
        var actors = tickActors(mc.level);
        if (actors.isEmpty()) return;
        if (MONSTER_HIT_COOLDOWN.size() > 256 && (now & 63L) == 0L) {
            MONSTER_HIT_COOLDOWN.values().removeIf(t -> now - t > 200L);
        }

        for (Mob mob : FRAME_HOSTILES) {
            if (!mob.isAlive()) continue;
            Long prev = MONSTER_HIT_COOLDOWN.get(mob.getId());
            if (prev != null && now - prev < 22) continue;
            CrowdNavigation.ActiveActor closest = null;
            double bestSq = 1.75 * 1.75;
            for (CrowdNavigation.ActiveActor a : actors) {
                if (Math.abs(a.y() - mob.getY()) > 1.85) continue;
                double dx = a.x() - mob.getX(), dz = a.z() - mob.getZ();
                double dSq = dx * dx + dz * dz;
                if (dSq < bestSq) {
                    bestSq = dSq;
                    closest = a;
                }
            }
            if (closest == null) continue;
            Vec3 src = mob.getEyePosition();
            Vec3 dst = new Vec3(closest.x(), closest.y() + closest.height() * 0.65, closest.z());
            BlockHitResult mobClip = mc.level.clip(new ClipContext(src, dst,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
            if (mobClip.getType() != HitResult.Type.MISS && mobClip.getLocation().distanceTo(dst) > 0.35) continue;
            MONSTER_HIT_COOLDOWN.put(mob.getId(), now);
            mob.swing(InteractionHand.MAIN_HAND);
            Vec3 dir = dst.subtract(src);
            dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : dir.normalize();
            AABB box = new AABB(closest.x() - closest.radius(), closest.y(), closest.z() - closest.radius(),
                    closest.x() + closest.radius(), closest.y() + closest.height(), closest.z() + closest.radius());
            applyImpactLocal(mc, new HitCandidate(closest, null, null, PartType.TORSO, dst, box, bestSq),
                    src, dir, 4.0, 0.85, false, false, BloodKind.MELEE, mob.getId(), false, Float.NaN, false);
        }
    }

    /** Handles vanilla/mod projectiles (arrows, tridents, fireballs, snowballs, etc.) hitting crowd actors locally. */
    private static void sweepProjectileImpacts(Minecraft mc) {
        if (mc.level == null) return;
        long nowMs = System.currentTimeMillis();
        if (!CROWD_FIRED_PROJ.isEmpty() && (mc.level.getGameTime() & 31L) == 0L) {
            CROWD_FIRED_PROJ.values().removeIf(exp -> exp < nowMs);
        }
        SCRATCH_PROJS.clear();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof Projectile proj) || !proj.isAlive()) continue;
            // Local and relayed TaCZ tracers are Projectile instances born inside the
            // shooter. They never enter BULLETS because their damage is settled separately.
            if (TaczEquipment.isVisualBullet(proj) || BULLETS.containsKey(proj.getId())) continue;
            if (CROWD_FIRED_PROJ.containsKey(proj.getUUID()) || proj.getTags().contains("bustling:crowd_ranged")) continue;
            if (proj instanceof AbstractArrow arr && arr.onGround()) continue;
            if (proj.getDeltaMovement().lengthSqr() < 0.015) continue;
            SCRATCH_PROJS.add(proj);
        }
        if (SCRATCH_PROJS.isEmpty()) {
            if (!PROJECTILE_HITS.isEmpty()) PROJECTILE_HITS.clear();
            return;
        }
        var actors = tickActors(mc.level);
        if (actors.isEmpty()) {
            if (!PROJECTILE_HITS.isEmpty()) PROJECTILE_HITS.clear();
            return;
        }
        Set<Integer> liveProjIds = new HashSet<>(SCRATCH_PROJS.size() * 2);
        for (int pi = 0, pn = SCRATCH_PROJS.size(); pi < pn; pi++) {
            Projectile proj = SCRATCH_PROJS.get(pi);
            liveProjIds.add(proj.getId());
            Vec3 vel = proj.getDeltaMovement();
            double speedSq = vel.lengthSqr();

            Vec3 pos = proj.position();
            Vec3 prev = new Vec3(proj.xo, proj.yo, proj.zo);
            if (prev.distanceToSqr(pos) < 1e-4) prev = pos.subtract(vel);
            Vec3 segEnd = pos.add(vel.scale(0.35));
            double minPx = Math.min(prev.x, segEnd.x) - 1.8, maxPx = Math.max(prev.x, segEnd.x) + 1.8;
            double minPy = Math.min(prev.y, segEnd.y) - 3.6, maxPy = Math.max(prev.y, segEnd.y) + 1.2;
            double minPz = Math.min(prev.z, segEnd.z) - 1.8, maxPz = Math.max(prev.z, segEnd.z) + 1.8;

            Set<String> alreadyHit = PROJECTILE_HITS.get(proj.getId());
            CrowdNavigation.ActiveActor bestActor = null;
            Vec3 bestHitPos = null;
            AABB bestBox = null;
            double bestDistSq = Double.POSITIVE_INFINITY;
            for (int ai = 0, an = actors.size(); ai < an; ai++) {
                CrowdNavigation.ActiveActor a = actors.get(ai);
                // Coarse primitive bounds reject avoids String allocation and AABB clips for 99% of actors
                if (a.x() < minPx || a.x() > maxPx || a.z() < minPz || a.z() > maxPz
                        || a.y() < minPy || a.y() > maxPy) continue;
                if (alreadyHit != null && alreadyHit.contains(a.emitter().id + "#" + a.index())) continue;
                ActorClip clip = clipActorWithMount(a, prev, segEnd, 0.22);
                if (clip == null) clip = clipActorWithMount(a, pos, pos.add(vel.scale(0.05)), 0.22);
                if (clip == null) continue;
                if (clip.distSq() < bestDistSq) {
                    bestDistSq = clip.distSq();
                    bestActor = a;
                    bestHitPos = clip.hitPos();
                    bestBox = clip.box();
                }
            }
            if (bestActor == null) continue;

            PROJECTILE_HITS.computeIfAbsent(proj.getId(), ignored -> new HashSet<>())
                    .add(bestActor.emitter().id + "#" + bestActor.index());
            Vec3 dir = vel.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : vel.normalize();
            double speed = Math.sqrt(speedSq);
            PartType hitPart = classifyActorHitPart(bestActor, bestHitPos);
            double dmg;
            double kb;
            boolean explosive = false;
            boolean allowDismember = false;
            boolean discardServer = true;
            if (proj instanceof ThrownTrident) {
                dmg = 8.0;
                kb = 1.15;
                allowDismember = hitPart == PartType.HEAD;
                discardServer = false;
            } else if (proj instanceof AbstractArrow arr) {
                double base = Math.max(1.5, arr.getBaseDamage());
                dmg = Math.clamp(Math.ceil(speed * base) * (arr.isCritArrow() ? 1.35 : 1.0), 2.5, 24.0);
                if (hitPart == PartType.HEAD) dmg = Math.min(26.0, dmg * 1.25);
                kb = Math.clamp(speed * 0.45, 0.55, 1.85);
                allowDismember = dmg >= 10.0;
                discardServer = arr.getPierceLevel() <= 0;
            } else if (proj instanceof AbstractHurtingProjectile) {
                dmg = 9.0;
                kb = 1.4;
                explosive = true;
                allowDismember = true;
            } else if (proj instanceof ThrowableItemProjectile) {
                dmg = 1.5;
                kb = 0.55;
            } else {
                dmg = Math.clamp(speed * 3.5, 2.0, 16.0);
                kb = Math.clamp(speed * 0.4, 0.5, 1.4);
            }
            Entity owner = proj.getOwner();
            int attackerId = owner != null ? owner.getId() : -1;
            applyImpactLocal(mc, new HitCandidate(bestActor, null, null, hitPart, bestHitPos, bestBox, 0),
                    prev, dir, dmg, kb, allowDismember, explosive, BloodKind.PROJECTILE,
                    attackerId, false, Float.NaN, false);
            if (discardServer) {
                var server = mc.getSingleplayerServer();
                if (server != null) {
                    UUID projId = proj.getUUID();
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            Entity srv = lvl.getEntity(projId);
                            if (srv != null) { srv.discard(); break; }
                        }
                    });
                }
            }
        }
        PROJECTILE_HITS.keySet().retainAll(liveProjIds);
    }

    /** Drives nearby Enemy mobs to actively recognize, path toward, aim, and attack Ragdoll Crowd walkers. */
    private static void steerHostileMobsTowardCrowds(Minecraft mc) {
        if (!WorldSystem.ragdollCombat || mc.level == null || FRAME_HOSTILES.isEmpty()) return;
        if ((mc.level.getGameTime() & 3L) != 0L) return;
        var server = mc.getSingleplayerServer();
        if (server == null) return;
        var actors = tickActors(mc.level);
        if (actors.isEmpty()) return;

        record MobFocus(UUID id, double x, double y, double z) {}
        List<MobFocus> focuses = new ArrayList<>();
        for (Mob mob : FRAME_HOSTILES) {
            if (!mob.isAlive()) continue;
            CrowdNavigation.ActiveActor best = null;
            double bestSq = 18.0 * 18.0;
            for (CrowdNavigation.ActiveActor a : actors) {
                if (Math.abs(a.y() - mob.getY()) > 5.0) continue;
                double dx = a.x() - mob.getX(), dz = a.z() - mob.getZ();
                double dSq = dx * dx + dz * dz;
                if (dSq < bestSq) {
                    bestSq = dSq;
                    best = a;
                }
            }
            if (best != null) {
                focuses.add(new MobFocus(mob.getUUID(), best.x(), best.y(), best.z()));
            }
        }
        if (focuses.isEmpty()) return;

        server.execute(() -> {
            for (MobFocus mf : focuses) {
                for (var lvl : server.getAllLevels()) {
                    Entity ent = lvl.getEntity(mf.id());
                    if (!(ent instanceof Mob srvMob) || !srvMob.isAlive()) continue;
                    if (srvMob.getTarget() != null && srvMob.getTarget().isAlive()) break;
                    srvMob.getLookControl().setLookAt(mf.x(), mf.y() + 1.5, mf.z(), 30.0f, 30.0f);
                    double dx = mf.x() - srvMob.getX(), dy = mf.y() - srvMob.getY(), dz = mf.z() - srvMob.getZ();
                    double distSq = dx * dx + dz * dz;
                    if (srvMob instanceof RangedAttackMob && distSq <= 13.5 * 13.5) {
                        Vec3 eye = srvMob.getEyePosition();
                        Vec3 targetCenter = new Vec3(mf.x(), mf.y() + 1.25, mf.z());
                        var clip = lvl.clip(new ClipContext(eye, targetCenter,
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, srvMob));
                        if (clip.getType() == HitResult.Type.MISS) {
                            srvMob.getNavigation().stop();
                            long lastShot = srvMob.getPersistentData().getLong("bustling_shot_tick");
                            if (srvMob.tickCount - lastShot >= 40) {
                                srvMob.getPersistentData().putLong("bustling_shot_tick", srvMob.tickCount);
                                Arrow arrow = new Arrow(lvl, srvMob, new net.minecraft.world.item.ItemStack(Items.ARROW), null);
                                double vx = targetCenter.x - eye.x;
                                double vz = targetCenter.z - eye.z;
                                double vy = targetCenter.y - eye.y + Math.hypot(vx, vz) * 0.18;
                                arrow.shoot(vx, vy, vz, 1.55f, 4.0f);
                                lvl.addFreshEntity(arrow);
                                srvMob.playSound(SoundEvents.SKELETON_SHOOT, 1.0f, 1.0f);
                            }
                        } else {
                            srvMob.getNavigation().moveTo(mf.x(), mf.y(), mf.z(), 1.15);
                        }
                    } else if (distSq > 1.3 * 1.3 || Math.abs(dy) > 1.2) {
                        srvMob.getNavigation().moveTo(mf.x(), mf.y(), mf.z(), 1.15);
                    }
                    break;
                }
            }
        });
    }

    private static Vec3 resolveAimSpot(Level level, Vec3 muzzle, LivingEntity living, Entity viewer) {
        if (level == null || living == null || !living.isAlive()) return null;
        Vec3 aimSpot = new Vec3(living.getX(), living.getY() + living.getBbHeight() * 0.72, living.getZ());
        BlockHitResult clip = level.clip(new ClipContext(muzzle, aimSpot,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer));
        if (clip.getType() == HitResult.Type.MISS || clip.getLocation().distanceTo(aimSpot) <= 0.35) {
            return aimSpot;
        }
        Vec3 eyeSpot = living.getEyePosition();
        BlockHitResult eyeClip = level.clip(new ClipContext(muzzle, eyeSpot,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer));
        if (eyeClip.getType() == HitResult.Type.MISS || eyeClip.getLocation().distanceTo(eyeSpot) <= 0.35) {
            return eyeSpot;
        }
        return null;
    }

    private static Component resolveCombatGroup(CrowdData.Emitter row, int actorIndex) {
        Component named = CrowdAttribution.group(row, actorIndex);
        if (named != null) return named;
        if (row == null) return null;
        var ranges = CrowdRoster.teams(row);
        var allTeams = CrowdTeams.of(row);
        for (int i = 0; i < ranges.size(); i++) {
            var range = ranges.get(i);
            if (actorIndex >= range.first() && actorIndex < range.end()) {
                var team = range.team();
                if (team != null && team.byObject() && team.id() != null && !team.id().isBlank()) {
                    return Component.literal(team.id());
                }
                int num = team != null && team.byObject() ? CrowdTeams.numberOf(allTeams, team) : (i + 1);
                return Component.translatableWithFallback("bustling.team.default_id", "Group %s", Math.max(1, num));
            }
        }
        return null;
    }

    private static boolean hasTargetLineOfSight(double srcX, double srcY, double srcZ, int targetEntityId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return true;
        Entity target = mc.level.getEntity(targetEntityId);
        if (!(target instanceof LivingEntity living) || !living.isAlive()) return false;
        return resolveAimSpot(mc.level, new Vec3(srcX, srcY, srcZ), living, mc.player) != null;
    }

    private static void onWalkerGunReload(CrowdData.Emitter row, int actorIndex, double srcX, double srcY, double srcZ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ItemStack gunStack = CrowdEquipmentRender.mainHandStack(row, actorIndex);
        TaczEquipment.GunSpec spec = TaczEquipment.queryCombatSpec(gunStack);
        TaczEquipment.playReloadSound(mc.level, srcX, srcY, srcZ, spec);
    }

    /**
     * Fires a crowd walker's equipped TaCZ firearm using TaCZ's native API (EntityKineticBullet,
     * BulletHoleOption, MuzzleFlash, SoundPlayManager) with no vanilla particles and toned-down knockback.
     */
    private static int onWalkerGunFire(CrowdData.Emitter row, int actorIndex, double srcX, double srcY, double srcZ,
                                       int targetEntityId, int[] outMagMeta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return -1;
        Entity target = mc.level.getEntity(targetEntityId);
        if (!(target instanceof LivingEntity living) || !living.isAlive()) return -1;
        Component resolvedGroup = resolveCombatGroup(row, actorIndex);
        final Component groupName = resolvedGroup != null ? resolvedGroup
                : (CrowdNavigation.isCommandedTarget(targetEntityId)
                    ? Component.translatableWithFallback("bustling.district_tool.dispatch_attacker", "Armed Squad")
                    : null);
        if (groupName == null) return -1;
        Vec3 muzzle = new Vec3(srcX, srcY, srcZ);
        Vec3 targetCenter = resolveAimSpot(mc.level, muzzle, living, mc.player);
        if (targetCenter == null) return -1;

        boolean isPlayerTarget = target instanceof Player;
        ItemStack gunStack = CrowdEquipmentRender.mainHandStack(row, actorIndex);
        TaczEquipment.GunSpec spec = TaczEquipment.queryCombatSpec(gunStack);
        TaczProfile profile = TaczProfile.lookup(row, actorIndex);
        if (profile == null) {
            return fireVanillaRanged(mc, row, actorIndex, gunStack, muzzle, targetCenter, target, living, groupName, outMagMeta);
        }
        int rpmTicks = Math.max(1, Math.round(1200f / profile.rpm()));
        float baseDamage = isPlayerTarget ? Math.clamp(profile.damage() * .55f, 1.5f, 3.8f)
                : Math.clamp(profile.damage() * .85f, 3f, 8f);
        int pellets = Math.min(6, profile.pellets());
        float kb = Math.clamp(profile.impulse() * .045f, 0f, .018f);
        double range = targetCenter.distanceTo(muzzle);
        double hitChance = (isPlayerTarget ? .17 : .36) * Math.clamp(1.12 - range * .029, .3, 1);
        // One probability per attack, so extra visual pellets do not multiply the hit chance.
        boolean accurate = RNG.nextDouble() < hitChance;
        if (outMagMeta != null && outMagMeta.length >= 3) {
            outMagMeta[0] = profile.capacity();
            outMagMeta[1] = profile.reloadTicks();
            outMagMeta[2] = profile.rpm();
        }

        TaczEquipment.playShootSound(mc.level, muzzle.x, muzzle.y, muzzle.z, spec);

        Vec3 aimDiff = targetCenter.subtract(muzzle);
        double aimDist = Math.max(0.5, aimDiff.length());
        Vec3 aimDir = aimDiff.scale(1.0 / aimDist);
        if (spec != null && spec.muzzleTexture() != null && MUZZLE_FLASHES.size() < 48) {
            Vec3 flashPos = muzzle.add(aimDir.scale(0.62));
            MUZZLE_FLASHES.add(new MuzzleFlashFx(
                    flashPos.x, flashPos.y, flashPos.z,
                    spec.muzzleTexture(),
                    0.5f * spec.muzzleScale(),
                    RNG.nextFloat() * 360f,
                    System.currentTimeMillis() + 50L));
        }

        float visualBlocksPerTick = spec != null && spec.speed() > 1f
                ? Math.clamp(spec.speed() / 20f, 3.0f, 9.0f) : 5.5f;
        int hitsLanded = 0;
        Vec3 lastEnd = targetCenter;
        BlockHitResult lastBlockHit = null;
        for (int pIdx = 0; pIdx < pellets; pIdx++) {
            boolean directHit = accurate && (pIdx == 0 || RNG.nextBoolean());
            Vec3 endPos;
            if (directHit) {
                endPos = targetCenter.add(
                        (RNG.nextDouble() - 0.5) * 0.35,
                        (RNG.nextDouble() - 0.5) * 0.40,
                        (RNG.nextDouble() - 0.5) * 0.35);
                hitsLanded++;
            } else {
                double yawOff = (RNG.nextBoolean() ? 1.0 : -1.0) * (0.14 + RNG.nextDouble() * 0.22);
                double pitchOff = (RNG.nextDouble() - 0.35) * 0.18;
                double baseYaw = Math.atan2(aimDir.x, aimDir.z) + yawOff;
                double basePitch = Math.asin(Math.clamp(aimDir.y, -0.99, 0.99)) + pitchOff;
                double cp = Math.cos(basePitch);
                Vec3 shotDir = new Vec3(Math.sin(baseYaw) * cp, Math.sin(basePitch), Math.cos(baseYaw) * cp).normalize();
                Vec3 missTarget = muzzle.add(shotDir.scale(Math.min(34.0, aimDist + 10.0)));
                BlockHitResult missClip = mc.level.clip(new ClipContext(muzzle, missTarget,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
                endPos = missClip.getType() != HitResult.Type.MISS ? missClip.getLocation() : missTarget;
                if (missClip.getType() == HitResult.Type.BLOCK) {
                    TaczEquipment.spawnBulletHoleParticle(mc.level, missClip, spec);
                    lastBlockHit = missClip;
                }
            }
            lastEnd = endPos;
            Vec3 seg = endPos.subtract(muzzle);
            double segLen = Math.max(0.4, seg.length());
            int travelTicks = Math.clamp((int) Math.ceil(segLen / visualBlocksPerTick), 2, 11);
            Vec3 velPerTick = seg.scale(1.0 / travelTicks);
            TaczEquipment.spawnVisualBullet(mc.level, muzzle.x, muzzle.y, muzzle.z, velPerTick, travelTicks + 1, spec);
        }

        if (mc.getSingleplayerServer() == null && LayoutPayloads.canSendGunFx(mc) && row != null) {
            LayoutPayloads.sendWalkerGunFx(row.dim, row.id, actorIndex, muzzle, lastEnd, lastBlockHit);
        }

        if (hitsLanded <= 0) return rpmTicks;
        float totalDmg = isPlayerTarget
                ? (pellets > 1 ? Math.clamp((baseDamage / pellets) * hitsLanded * 1.4f, 1.5f, 3.8f) : baseDamage)
                : (pellets > 1 ? Math.clamp((baseDamage / pellets) * hitsLanded * 1.6f, 3.0f, 8.0f) : baseDamage);
        if (target instanceof Player p) {
            if (!p.isCreative() && !p.isSpectator()) {
                if (LayoutPayloads.canSendStrike(mc) && row != null) {
                    LayoutPayloads.sendWalkerStrike(row.dim, row.id, actorIndex, targetEntityId,
                            totalDmg, (float) (aimDir.x * kb), 0f, (float) (aimDir.z * kb),
                            true, muzzle.x, muzzle.y, muzzle.z);
                } else if (mc.getSingleplayerServer() != null) {
                    var server = mc.getSingleplayerServer();
                    UUID pid = p.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(pid);
                        if (sp != null && sp.isAlive() && !sp.isCreative() && !sp.isSpectator()) {
                            if (sp.hurt(CrowdAttribution.named(sp.damageSources().generic(),groupName), totalDmg)) profile.apply(sp);
                        }
                    });
                }
            }
            return rpmTicks;
        }
        if (LayoutPayloads.canSendStrike(mc) && row != null) {
            LayoutPayloads.sendWalkerStrike(row.dim, row.id, actorIndex, targetEntityId,
                    totalDmg, (float) (aimDir.x * kb), 0f, (float) (aimDir.z * kb),
                    true, muzzle.x, muzzle.y, muzzle.z);
        } else {
            var server = mc.getSingleplayerServer();
            if (server != null) {
                UUID uid = living.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        Entity srv = lvl.getEntity(uid);
                        if (srv instanceof LivingEntity le && le.isAlive()) {
                            if (le.invulnerableTime > 12) le.invulnerableTime = 12;
                            if (le.hurt(CrowdAttribution.named(le.damageSources().generic(),groupName), totalDmg)) profile.apply(le);
                            le.push(aimDir.x * kb, 0.0, aimDir.z * kb);
                            le.hurtMarked = true;
                            break;
                        }
                    }
                });
            }
        }
        return rpmTicks;
    }

    private static int fireVanillaRanged(Minecraft mc, CrowdData.Emitter row, int actorIndex, ItemStack stack,
                                         Vec3 muzzle, Vec3 targetCenter, Entity target, LivingEntity living,
                                         Component groupName, int[] outMagMeta) {
        if (stack == null || stack.isEmpty()) return -1;
        boolean bow = stack.is(net.minecraft.world.item.Items.BOW);
        boolean xbow = stack.is(net.minecraft.world.item.Items.CROSSBOW);
        boolean trident = stack.is(net.minecraft.world.item.Items.TRIDENT);
        if (!bow && !xbow && !trident) return -1;
        int cd = xbow ? 26 : 22;
        if (outMagMeta != null && outMagMeta.length >= 3) {
            outMagMeta[0] = 64;
            outMagMeta[1] = 1;
            outMagMeta[2] = Math.round(1200f / cd);
        }
        var snd = xbow ? SoundEvents.CROSSBOW_SHOOT : (trident ? SoundEvents.TRIDENT_THROW.value() : SoundEvents.ARROW_SHOOT);
        mc.level.playLocalSound(muzzle.x, muzzle.y, muzzle.z, snd, SoundSource.NEUTRAL, 0.85f, 0.92f + RNG.nextFloat() * 0.16f, false);
        Vec3 diff = targetCenter.subtract(muzzle);
        double dist = Math.max(0.5, diff.length());
        Vec3 aimDir = diff.scale(1.0 / dist);
        // Singleplayer: launch a genuine physics Arrow with gentle arc so it flies and hits naturally
        if (mc.getSingleplayerServer() != null) {
            var server = mc.getSingleplayerServer();
            var dimKey = mc.level.dimension();
            Vec3 spawnPos = muzzle.add(aimDir.scale(Math.min(0.85, Math.max(0.25, dist * 0.45))));
            BlockHitResult clearCheck = mc.level.clip(new ClipContext(muzzle, spawnPos,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (clearCheck.getType() == HitResult.Type.BLOCK) {
                spawnPos = muzzle.lerp(clearCheck.getLocation(), 0.45);
            }
            UUID arrowUid = UUID.randomUUID();
            CROWD_FIRED_PROJ.put(arrowUid, System.currentTimeMillis() + 15_000L);
            double sx = spawnPos.x, sy = spawnPos.y, sz = spawnPos.z;
            double vx = diff.x, vy = diff.y + dist * 0.11, vz = diff.z;
            server.execute(() -> {
                var sl = server.getLevel(dimKey);
                if (sl == null) return;
                var arrow = new net.minecraft.world.entity.projectile.Arrow(net.minecraft.world.entity.EntityType.ARROW, sl);
                arrow.setUUID(arrowUid);
                arrow.addTag("bustling:crowd_ranged");
                arrow.setPos(sx, sy, sz);
                arrow.shoot(vx, vy, vz, xbow ? 2.6f : 2.1f, 3.5f);
                arrow.setBaseDamage(xbow ? 3.5 : 3.0);
                arrow.pickup = net.minecraft.world.entity.projectile.AbstractArrow.Pickup.CREATIVE_ONLY;
                sl.addFreshEntity(arrow);
            });
            return cd;
        }
        // Multiplayer: client visual trail + server-validated ranged strike
        int steps = Math.clamp((int) Math.ceil(dist / 2.2), 3, 14);
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.CRIT,
                    muzzle.x + diff.x * t, muzzle.y + diff.y * t, muzzle.z + diff.z * t, 0, 0, 0);
        }
        double hitChance = (target instanceof Player ? 0.42 : 0.65) * Math.clamp(1.15 - dist * 0.025, 0.35, 1.0);
        if (RNG.nextDouble() < hitChance && LayoutPayloads.canSendStrike(mc) && row != null) {
            if (!(target instanceof Player p) || (!p.isCreative() && !p.isSpectator())) {
                LayoutPayloads.sendWalkerStrike(row.dim, row.id, actorIndex, target.getId(),
                        xbow ? 4.0f : 3.5f, (float) (aimDir.x * 0.12), 0.02f, (float) (aimDir.z * 0.12),
                        true, muzzle.x, muzzle.y, muzzle.z);
            }
        }
        return cd;
    }

    static void applySyncedGunFx(LayoutPayloads.CrowdGunFxBroadcast msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || msg == null) return;
        CrowdData.Emitter row = findEmitter(msg.dim(), msg.emitterId());
        if (row == null) return;
        ItemStack gunStack = CrowdEquipmentRender.mainHandStack(row, msg.actorIndex());
        TaczEquipment.GunSpec spec = TaczEquipment.queryCombatSpec(gunStack);
        Vec3 muzzle = new Vec3(msg.muzzleX(), msg.muzzleY(), msg.muzzleZ());
        Vec3 end = new Vec3(msg.endX(), msg.endY(), msg.endZ());
        TaczEquipment.playShootSound(mc.level, muzzle.x, muzzle.y, muzzle.z, spec);
        Vec3 seg = end.subtract(muzzle);
        double dist = Math.max(0.4, seg.length());
        Vec3 dir = seg.scale(1.0 / dist);
        if (spec != null && spec.muzzleTexture() != null && MUZZLE_FLASHES.size() < 48) {
            Vec3 flashPos = muzzle.add(dir.scale(0.62));
            MUZZLE_FLASHES.add(new MuzzleFlashFx(
                    flashPos.x, flashPos.y, flashPos.z,
                    spec.muzzleTexture(), 0.5f * spec.muzzleScale(),
                    RNG.nextFloat() * 360f, System.currentTimeMillis() + 50L));
        }
        float vTick = spec != null && spec.speed() > 1f ? Math.clamp(spec.speed() / 20f, 3.0f, 9.0f) : 5.5f;
        int travelTicks = Math.clamp((int) Math.ceil(dist / vTick), 2, 11);
        TaczEquipment.spawnVisualBullet(mc.level, muzzle.x, muzzle.y, muzzle.z, seg.scale(1.0 / travelTicks), travelTicks + 1, spec);
        if (msg.hasBlockHit()) {
            net.minecraft.core.Direction[] dirs = net.minecraft.core.Direction.values();
            net.minecraft.core.Direction face = dirs[Math.clamp(msg.hitFaceOrdinal(), 0, dirs.length - 1)];
            TaczEquipment.spawnBulletHoleParticle(mc.level, new BlockHitResult(end, face, msg.blockPos(), false), spec);
        }
    }

    private static void onAggroStrike(CrowdData.Emitter row, int actorIndex, int targetEntityId, double dirX, double dirZ, float damage) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Entity target = mc.level.getEntity(targetEntityId);
        if (target == null || !target.isAlive()) return;
        Component resolvedGroup = resolveCombatGroup(row, actorIndex);
        final Component groupName = resolvedGroup != null ? resolvedGroup
                : (CrowdNavigation.isCommandedTarget(targetEntityId)
                    ? Component.translatableWithFallback("bustling.district_tool.dispatch_attacker", "Armed Squad")
                    : null);
        if (groupName == null) return;
        boolean heavyCharge = damage >= 6.5f;
        if (target instanceof Player p) {
            if (!p.isCreative() && !p.isSpectator()) {
                double kbH = heavyCharge ? 0.42 : 0.10;
                double kbY = heavyCharge ? 0.20 : 0.04;
                p.push(dirX * kbH, kbY, dirZ * kbH);
                p.hurtMarked = true;
                p.animateHurt(0f);
                if (heavyCharge) {
                    mc.level.playLocalSound(p.getX(), p.getY(), p.getZ(),
                            SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0f, 0.78f + RNG.nextFloat() * 0.14f, false);
                    mc.level.playLocalSound(p.getX(), p.getY(), p.getZ(),
                            SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 0.95f, 0.72f + RNG.nextFloat() * 0.12f, false);
                    for (int k = 0; k < 10; k++) {
                        double ox = (RNG.nextDouble() - 0.5) * 0.9;
                        double oy = 0.5 + RNG.nextDouble() * 1.1;
                        double oz = (RNG.nextDouble() - 0.5) * 0.9;
                        mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.CRIT,
                                p.getX() + ox, p.getY() + oy, p.getZ() + oz,
                                dirX * 0.18 + ox * 0.15, 0.12 + RNG.nextDouble() * 0.12, dirZ * 0.18 + oz * 0.15);
                    }
                    mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.POOF,
                            p.getX(), p.getY() + 0.3, p.getZ(), dirX * 0.14, 0.08, dirZ * 0.14);
                } else {
                    mc.level.playLocalSound(p.getX(), p.getY(), p.getZ(),
                            SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 0.72f, 0.9f + RNG.nextFloat() * 0.2f, false);
                }
                if (LayoutPayloads.canSendStrike(mc)) {
                    String dim = mc.level.dimension().location().toString();
                    LayoutPayloads.sendWalkerStrike(dim, row.id, actorIndex, targetEntityId,
                            damage, (float) (dirX * kbH), (float) kbY, (float) (dirZ * kbH),
                            false, p.getX() - dirX, p.getY() + 1.0, p.getZ() - dirZ);
                } else if (mc.getSingleplayerServer() != null) {
                    var server = mc.getSingleplayerServer();
                    UUID pid = p.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(pid);
                        if (sp != null && sp.isAlive() && !sp.isCreative() && !sp.isSpectator()) {
                            sp.hurt(CrowdAttribution.named(sp.damageSources().generic(),groupName), damage);
                            if (heavyCharge) {
                                sp.push(dirX * kbH, kbY, dirZ * kbH);
                                sp.hurtMarked = true;
                            }
                        }
                    });
                }
            }
            return;
        }
        if (target instanceof LivingEntity enemy) {
            double kbH = heavyCharge ? 0.38 : 0.06;
            double kbY = heavyCharge ? 0.16 : 0.02;
            if (heavyCharge) {
                mc.level.playLocalSound(enemy.getX(), enemy.getY(), enemy.getZ(),
                        SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.95f, 0.80f + RNG.nextFloat() * 0.15f, false);
                mc.level.playLocalSound(enemy.getX(), enemy.getY(), enemy.getZ(),
                        SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 0.90f, 0.75f + RNG.nextFloat() * 0.15f, false);
                for (int k = 0; k < 10; k++) {
                    double ox = (RNG.nextDouble() - 0.5) * 0.9;
                    double oy = 0.5 + RNG.nextDouble() * 1.0;
                    double oz = (RNG.nextDouble() - 0.5) * 0.9;
                    mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.CRIT,
                            enemy.getX() + ox, enemy.getY() + oy, enemy.getZ() + oz,
                            dirX * 0.18 + ox * 0.15, 0.12 + RNG.nextDouble() * 0.10, dirZ * 0.18 + oz * 0.15);
                }
            } else {
                mc.level.playLocalSound(enemy.getX(), enemy.getY(), enemy.getZ(),
                        SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 0.65f, 0.95f + RNG.nextFloat() * 0.2f, false);
            }
            if (LayoutPayloads.canSendStrike(mc)) {
                String dim = mc.level.dimension().location().toString();
                LayoutPayloads.sendWalkerStrike(dim, row.id, actorIndex, targetEntityId,
                        damage, (float) (dirX * kbH), (float) kbY, (float) (dirZ * kbH),
                        false, enemy.getX() - dirX, enemy.getY() + 1.0, enemy.getZ() - dirZ);
            } else {
                var server = mc.getSingleplayerServer();
                if (server != null) {
                    UUID uid = enemy.getUUID();
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            Entity srv = lvl.getEntity(uid);
                            if (srv instanceof LivingEntity le && le.isAlive()) {
                                if (le.invulnerableTime > 12) le.invulnerableTime = 12;
                                le.hurt(CrowdAttribution.named(le.damageSources().generic(),groupName), damage);
                                le.push(dirX * kbH, kbY, dirZ * kbH);
                                le.hurtMarked = true;
                                break;
                            }
                        }
                    });
                }
            }
        }
    }

    private record HitCandidate(CrowdNavigation.ActiveActor actor, Ragdoll ragdoll, ProxyCorpse proxy,
                                PartType part, Vec3 hitPos, AABB targetBox, double distSq) {}
    private record ActorClip(Vec3 hitPos, AABB box, double distSq) {}

    private static ActorClip clipActorWithMount(CrowdNavigation.ActiveActor a, Vec3 start, Vec3 end, double radiusPad) {
        CrowdTeams.Mount mount = CrowdRoster.mount(a.emitter(), a.index());
        if (mount == null) {
            double r = a.radius() + radiusPad;
            AABB mainBox = new AABB(a.x() - r, a.y() - 0.04, a.z() - r, a.x() + r, a.y() + a.height() * 1.03 + 0.04, a.z() + r);
            return clipSingleBox(mainBox, start, end, Double.POSITIVE_INFINITY);
        }
        // Mounted actor: split human rider upper box (no phantom air headshots!) from species-scaled lower mount hull boxes
        double riderOff = TerrainHazards.mountRiderYOffset(mount);
        double riderR = Math.min(a.radius(), 0.34) + radiusPad;
        AABB riderBox = new AABB(a.x() - riderR, a.y() + riderOff, a.z() - riderR,
                a.x() + riderR, a.y() + a.height() * 1.03 + 0.04, a.z() + riderR);
        ActorClip best = clipSingleBox(riderBox, start, end, Double.POSITIVE_INFINITY);
        double bestD2 = best == null ? Double.POSITIVE_INFINITY : best.distSq();

        double baseMountR = TerrainHazards.mountRadius(mount, 0.35);
        double fx = Math.sin(a.yaw());
        double fz = Math.cos(a.yaw());
        double mr = Math.max(0.42, baseMountR * 0.76) + radiusPad;
        double mountTop = a.y() + riderOff + 0.44;
        // Center mount hull box
        AABB centerMount = new AABB(a.x() - mr, a.y() - 0.04, a.z() - mr, a.x() + mr, mountTop, a.z() + mr);
        ActorClip cm = clipSingleBox(centerMount, start, end, bestD2);
        if (cm != null) { best = cm; bestD2 = cm.distSq(); }
        // Elongated head/rump extension for horses, camels, ravagers, boats (compact for pigs/wolves/minecarts)
        double ext = baseMountR >= 0.68 ? 0.45 : 0.22;
        AABB frontBox = new AABB(
                a.x() + fx * ext - mr * 0.92, a.y() - 0.04, a.z() + fz * ext - mr * 0.92,
                a.x() + fx * ext + mr * 0.92, mountTop, a.z() + fz * ext + mr * 0.92);
        ActorClip fc = clipSingleBox(frontBox, start, end, bestD2);
        if (fc != null) { best = fc; bestD2 = fc.distSq(); }
        AABB rearBox = new AABB(
                a.x() - fx * (ext * 0.92) - mr * 0.92, a.y() - 0.04, a.z() - fz * (ext * 0.92) - mr * 0.92,
                a.x() - fx * (ext * 0.92) + mr * 0.92, mountTop, a.z() - fz * (ext * 0.92) + mr * 0.92);
        ActorClip rc = clipSingleBox(rearBox, start, end, bestD2);
        if (rc != null) best = rc;
        return best;
    }

    private static ActorClip clipSingleBox(AABB box, Vec3 start, Vec3 end, double maxDistSq) {
        Optional<Vec3> clip = box.clip(start, end);
        if (clip.isEmpty() && box.contains(start)) clip = Optional.of(start);
        if (clip.isEmpty() && box.contains(end)) clip = Optional.of(end);
        if (clip.isEmpty()) return null;
        Vec3 hp = clip.get();
        double d2 = start.distanceToSqr(hp);
        return d2 < maxDistSq ? new ActorClip(hp, box, d2) : null;
    }

    private static HitCandidate findClosestHit(ClientLevel level, Vec3 start, Vec3 end, double radiusPad) {
        HitCandidate best = null;
        double bestDistSq = Double.POSITIVE_INFINITY;

        var actors = tickActors(level);
        for (int ai = 0, an = actors.size(); ai < an; ai++) {
            CrowdNavigation.ActiveActor a = actors.get(ai);
            ActorClip clip = clipActorWithMount(a, start, end, radiusPad);
            if (clip == null || clip.distSq() >= bestDistSq) continue;
            bestDistSq = clip.distSq();
            PartType part = classifyActorHitPart(a, clip.hitPos());
            best = new HitCandidate(a, null, null, part, clip.hitPos(), clip.box(), clip.distSq());
        }

        for (Ragdoll r : RAGDOLLS) {
            if (r.attachedMask == 0) continue;
            for (int n = 0; n < NODE_COUNT; n++) {
                PartType part = nodeToPart(n);
                if ((r.attachedMask & part.bit) == 0) continue;
                float rad = r.radii[n] + (float) (0.12 + radiusPad);
                AABB box = new AABB(r.x[n] - rad, r.y[n] - rad, r.z[n] - rad,
                        r.x[n] + rad, r.y[n] + rad, r.z[n] + rad);
                Optional<Vec3> clip = box.clip(start, end);
                if (clip.isEmpty() && box.contains(start)) clip = Optional.of(start);
                if (clip.isEmpty()) continue;
                Vec3 hp = clip.get();
                double d2 = start.distanceToSqr(hp);
                if (d2 >= bestDistSq) continue;
                bestDistSq = d2;
                best = new HitCandidate(null, r, null, part, hp, box, d2);
            }
        }

        for (ProxyCorpse p : PROXIES) {
            float rad = p.radius + (float) (0.20 + radiusPad);
            AABB box = new AABB(p.x - rad, p.y - 0.1, p.z - rad, p.x + rad, p.y + Math.max(0.55f, p.height * 0.55f), p.z + rad);
            Optional<Vec3> clip = box.clip(start, end);
            if (clip.isEmpty() && box.contains(start)) clip = Optional.of(start);
            if (clip.isEmpty()) continue;
            Vec3 hp = clip.get();
            double d2 = start.distanceToSqr(hp);
            if (d2 >= bestDistSq) continue;
            bestDistSq = d2;
            best = new HitCandidate(null, null, p, PartType.TORSO, hp, box, d2);
        }
        return best;
    }

    private static PartType classifyActorHitPart(CrowdNavigation.ActiveActor actor, Vec3 hitPos) {
        CrowdTeams.Mount mount = CrowdRoster.mount(actor.emitter(), actor.index());
        double riderOff = TerrainHazards.mountRiderYOffset(mount);
        double effH = Math.max(0.5, actor.height() - riderOff * 0.85);
        double relY = Math.clamp((hitPos.y - (actor.y() + riderOff)) / effH, 0.0, 1.0);
        if (relY >= 0.74) return PartType.HEAD;
        double fx = Math.sin(actor.yaw()), fz = Math.cos(actor.yaw());
        double lx = fz, lz = -fx;
        double side = (hitPos.x - actor.x()) * lx + (hitPos.z - actor.z()) * lz;
        if (relY < 0.41) return side >= 0 ? PartType.LEFT_LEG : PartType.RIGHT_LEG;
        double humanRad = mount != null ? Math.min(actor.radius(), 0.30) : actor.radius();
        if (Math.abs(side) > humanRad * 0.45) return side >= 0 ? PartType.LEFT_ARM : PartType.RIGHT_ARM;
        return PartType.TORSO;
    }

    private static PartType nodeToPart(int node) {
        return switch (node) {
            case N_HEAD -> PartType.HEAD;
            case N_LHAND -> PartType.LEFT_ARM;
            case N_RHAND -> PartType.RIGHT_ARM;
            case N_LFOOT -> PartType.LEFT_LEG;
            case N_RFOOT -> PartType.RIGHT_LEG;
            default -> PartType.TORSO;
        };
    }

    private static int partToNode(PartType part) {
        return switch (part) {
            case HEAD -> N_HEAD;
            case LEFT_ARM -> N_LHAND;
            case RIGHT_ARM -> N_RHAND;
            case LEFT_LEG -> N_LFOOT;
            case RIGHT_LEG -> N_RFOOT;
            case TORSO -> N_CHEST;
        };
    }

    /** Forwards vanilla and modded explosion packets from ClientExplosionMixin to ragdoll impacts. */
    public static void onClientExplosion(double x, double y, double z, float power) {
        if (!combatActive() || WorldSystem.serverComputeActive) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float radius = (float) Math.max(3.0, power * 2.1);
        float dmg = Math.max(12.0f, power * 6.5f);
        explodeAt(mc, new Vec3(x, y, z), radius, dmg);
    }

    static void applyServerDeaths(String dim, String emitterId, long worldDay, List<CrowdNavigation.SyncedDeathSite> sites) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || dim == null || emitterId == null) return;
        CrowdData.Emitter emitter = findEmitter(dim, emitterId);
        if (emitter == null) return;
        activeDay = worldDay;
        if (sites == null || sites.isEmpty()) {
            DEAD_DAY.remove(emitter);
            DEAD_SITES.remove(emitter);
            return;
        }
        Map<Integer, Long> days = DEAD_DAY.computeIfAbsent(emitter, ignored -> new HashMap<>());
        Map<Integer, DeathSite> siteMap = DEAD_SITES.computeIfAbsent(emitter, ignored -> new HashMap<>());
        Set<Integer> keep = new HashSet<>();
        long nowTick = mc.level.getGameTime();
        for (CrowdNavigation.SyncedDeathSite s : sites) {
            keep.add(s.index());
            days.put(s.index(), worldDay);
            DeathSite prev = siteMap.get(s.index());
            siteMap.put(s.index(), new DeathSite(s.x(), s.y(), s.z(), prev != null ? prev.tick() : nowTick));
            setHp(emitter, s.index(), 0f);
        }
        days.keySet().retainAll(keep);
        siteMap.keySet().retainAll(keep);
    }

    static void applySyncedHit(LayoutPayloads.CrowdHitBroadcast msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || msg == null) return;
        CrowdData.Emitter emitter = findEmitter(msg.dim(), msg.emitterId());
        if (emitter == null) return;
        PartType part = PartType.values()[Math.clamp(msg.partOrdinal(), 0, PartType.values().length - 1)];
        BloodKind bloodKind = BloodKind.values()[Math.clamp(msg.bloodKind(), 0, BloodKind.values().length - 1)];
        Vec3 sourcePos = new Vec3(msg.srcX(), msg.srcY(), msg.srcZ());
        Vec3 dir = new Vec3(msg.dirX(), msg.dirY(), msg.dirZ());
        if (dir.lengthSqr() < 1e-6) dir = new Vec3(0, 0, 1);
        else dir = dir.normalize();

        HitCandidate candidate = findTargetForSync(mc.level, emitter, msg.actorIndex(), part,
                new Vec3(msg.hitX(), msg.hitY(), msg.hitZ()));
        if (msg.damage() == 0 && !msg.fatal() && msg.attackerEntityId() < 0) {
            // Non-fatal contact bump only shoves the live walker; never spawns a ragdoll or red damage flash.
            if (candidate == null || candidate.actor() == null) return;
            var actor = candidate.actor();
            CrowdNavigation.applyImpactShove(emitter, actor.index(), dir.x, dir.z,
                    Math.clamp(0.28 + msg.kbFactor() * 0.22, 0.25, 0.85), false);
            return;
        }
        if (candidate == null) {
            if (msg.fatal()) {
                markDeadToday(emitter, msg.actorIndex(), mc.level, msg.hitX(), msg.hitY(), msg.hitZ());
            } else {
                setHp(emitter, msg.actorIndex(), msg.newHp());
            }
            AABB box = new AABB(msg.hitX() - 0.35, msg.hitY() - 0.35, msg.hitZ() - 0.35,
                    msg.hitX() + 0.35, msg.hitY() + 0.35, msg.hitZ() + 0.35);
            spawnBloodSpray(new Vec3(msg.hitX(), msg.hitY(), msg.hitZ()), box, dir, msg.damage(), bloodKind);
            return;
        }
        applyImpactLocal(mc, candidate, sourcePos, dir, msg.damage(), msg.kbFactor(),
                msg.allowDismember(), msg.explosive(), bloodKind, msg.attackerEntityId(), msg.groupAggro(), msg.newHp(), msg.fatal());
    }

    private static CrowdData.Emitter findEmitter(String dim, String id) {
        String wantedDim = dim == null || dim.isBlank() ? "minecraft:overworld" : dim;
        for (CrowdData.Emitter row : CrowdData.EMITTERS) {
            if (row == null || !id.equals(row.id)) continue;
            String rowDim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
            if (wantedDim.equals(rowDim)) return row;
        }
        return null;
    }

    private static HitCandidate findTargetForSync(ClientLevel level, CrowdData.Emitter emitter, int index, PartType part, Vec3 fallbackPos) {
        for (ProxyCorpse p : PROXIES) {
            if (p.emitter == emitter && p.actorIndex == index) {
                AABB box = new AABB(p.x - p.radius, p.y, p.z - p.radius, p.x + p.radius, p.y + p.height, p.z + p.radius);
                return new HitCandidate(null, null, p, part, fallbackPos, box, 0);
            }
        }
        for (Ragdoll r : RAGDOLLS) {
            if (r.emitter == emitter && r.actorIndex == index) {
                int n = partToNode(part);
                Vec3 hp = new Vec3(r.x[n], r.y[n], r.z[n]);
                AABB box = new AABB(hp.x - 0.3, hp.y - 0.3, hp.z - 0.3, hp.x + 0.3, hp.y + 0.3, hp.z + 0.3);
                return new HitCandidate(null, r, null, part, hp, box, 0);
            }
        }
        CrowdNavigation.ActiveActor a = CrowdNavigation.findActiveActor(level, emitter, index);
        if (a != null) {
            AABB box = new AABB(a.x() - a.radius(), a.y(), a.z() - a.radius(),
                    a.x() + a.radius(), a.y() + a.height(), a.z() + a.radius());
            return new HitCandidate(a, null, null, part, fallbackPos, box, 0);
        }
        return null;
    }

    private static void applyImpact(Minecraft mc, HitCandidate hit, Vec3 sourcePos, Vec3 rawDir,
                                    double damage, double kbFactor, boolean allowDismember,
                                    boolean explosive, BloodKind bloodKind) {
        Vec3 dir = rawDir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : rawDir.normalize();
        if (WorldSystem.serverComputeActive && LayoutPayloads.canSendHit(mc)) {
            CrowdData.Emitter emitter = hit.ragdoll() != null ? hit.ragdoll().emitter
                    : hit.proxy() != null ? hit.proxy().emitter
                    : hit.actor() != null ? hit.actor().emitter() : null;
            int idx = hit.ragdoll() != null ? hit.ragdoll().actorIndex
                    : hit.proxy() != null ? hit.proxy().actorIndex
                    : hit.actor() != null ? hit.actor().index() : -1;
            if (emitter != null && idx >= 0) {
                String dim = emitter.dim == null || emitter.dim.isBlank() ? "minecraft:overworld" : emitter.dim;
                LayoutPayloads.sendClientHit(dim, emitter.id, idx, hit.part().ordinal(),
                        (float) damage, (float) kbFactor, allowDismember, explosive, (byte) bloodKind.ordinal(),
                        sourcePos, dir);
                return;
            }
        }
        int attackerId = bloodKind != BloodKind.EXPLOSION && mc.player != null ? mc.player.getId() : -1;
        applyImpactLocal(mc, hit, sourcePos, dir, damage, kbFactor, allowDismember, explosive, bloodKind,
                attackerId, false, Float.NaN, false);
    }

    private static void applyImpactLocal(Minecraft mc, HitCandidate hit, Vec3 sourcePos, Vec3 rawDir,
                                         double damage, double kbFactor, boolean allowDismember,
                                         boolean explosive, BloodKind bloodKind,
                                         int attackerId, boolean syncedGroupAggro,
                                         float overrideHp, boolean overrideFatal) {
        Vec3 dir = rawDir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : rawDir.normalize();
        // Damage-scaled knockback velocity
        double horizSpeed = Math.clamp(1.0 + damage * 0.78 + kbFactor * 2.4 + (explosive ? 4.0 : 0.0), 1.4, 28.0);
        double upSpeed = Math.clamp(0.75 + damage * 0.20 + (explosive ? 2.4 : 0.0), 0.75, 9.2);
        Vec3 impulse = dir.scale(horizSpeed).add(0, upSpeed, 0);
        boolean hasOverrideHp = !Float.isNaN(overrideHp);
        if (!hasOverrideHp && !explosive && mc.level != null) {
            CrowdData.Emitter hitEmitter = hit.proxy() != null ? hit.proxy().emitter
                    : hit.ragdoll() != null ? hit.ragdoll().emitter
                    : hit.actor() != null ? hit.actor().emitter() : null;
            int hitIndex = hit.proxy() != null ? hit.proxy().actorIndex
                    : hit.ragdoll() != null ? hit.ragdoll().actorIndex
                    : hit.actor() != null ? hit.actor().index() : -1;
            boolean skipIframes = hit.proxy() != null && hit.proxy().isYsm;
            if (!skipIframes && hitEmitter != null && hitIndex >= 0) {
                long now = mc.level.getGameTime();
                String hitKey = hitEmitter.dim + ":" + hitEmitter.id + "#" + hitIndex;
                Long prevHit = LAST_HIT_TICK.get(hitKey);
                if (prevHit != null && now - prevHit < 10) return;
                LAST_HIT_TICK.put(hitKey, now);
            }
        }

        if (hit.proxy() != null) {
            ProxyCorpse p = hit.proxy();
            if (p.isMount) {
                p.hurtFlash = 7;
                p.vx += (float) impulse.x * 0.45f;
                p.vy += (float) Math.max(0.6, impulse.y * 0.35);
                p.vz += (float) impulse.z * 0.45f;
                if (!TerrainHazards.isMechanicalMount(p.mount)) {
                    spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) damage, bloodKind);
                }
                mc.level.playLocalSound(hit.hitPos().x, hit.hitPos().y, hit.hitPos().z,
                        mountSound(p.mount, false),
                        SoundSource.NEUTRAL, 0.78f, 0.85f + RNG.nextFloat() * 0.22f, false);
                return;
            }
            float nextHp = hasOverrideHp ? overrideHp : Math.max(0f, getHp(p.emitter, p.actorIndex) - (float) damage);
            setHp(p.emitter, p.actorIndex, nextHp);
            if ((hasOverrideHp ? overrideFatal : (nextHp <= 0.001f || p.isYsm))) {
                p.fatal = true;
                markDeadToday(p.emitter, p.actorIndex, mc.level, p.x, p.y, p.z);
            }
            p.hurtFlash = 6;
            p.vx += (float) impulse.x * 0.75f;
            p.vy += (float) Math.max(1.2, impulse.y * 0.65);
            p.vz += (float) impulse.z * 0.75f;
            spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) damage, bloodKind);
            mc.level.playLocalSound(hit.hitPos().x, hit.hitPos().y, hit.hitPos().z,
                    p.fatal ? SoundEvents.PLAYER_DEATH : SoundEvents.PLAYER_HURT,
                    SoundSource.PLAYERS, 0.75f, 0.85f + RNG.nextFloat() * 0.25f, false);
            return;
        }

        if (hit.ragdoll() != null) {
            Ragdoll r = hit.ragdoll();
            float nextHp = hasOverrideHp ? overrideHp : Math.max(0f, getHp(r.emitter, r.actorIndex) - (float) damage);
            setHp(r.emitter, r.actorIndex, nextHp);
            if (hasOverrideHp ? overrideFatal : nextHp <= 0.001f) {
                r.fatal = true;
                markDeadToday(r.emitter, r.actorIndex, mc.level, r.x[N_PELVIS], r.y[N_PELVIS], r.z[N_PELVIS]);
            }
            r.hurtFlash = 5;
            applyRagdollImpulse(r, hit.part(), impulse);
            spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) damage, bloodKind);
            mc.level.playLocalSound(hit.hitPos().x, hit.hitPos().y, hit.hitPos().z,
                    r.fatal ? SoundEvents.PLAYER_DEATH : SoundEvents.PLAYER_HURT,
                    SoundSource.PLAYERS, 0.75f, 0.85f + RNG.nextFloat() * 0.28f, false);
            if (allowDismember && combatActive()) {
                handleDismemberment(mc, r, hit.part(), impulse, sourcePos, dir, damage, explosive);
            }
            return;
        }

        CrowdNavigation.ActiveActor actor = hit.actor();
        if (actor == null) return;
        CrowdData.Emitter emitter = actor.emitter();
        int idx = actor.index();
        CrowdLoadouts.CombatStats stats = CrowdLoadouts.combatStats(emitter, idx);
        double effectiveDamage = hasOverrideHp ? damage : stats.mitigateDamage((float) damage);
        double kbScale = stats.knockbackScale();

        // Offhand Shield Blocking & Counterattack Riposte (melee shield-bearers intercept frontal attacks!)
        if (!hasOverrideHp && mc.level != null) {
            Entity atkEntity = attackerId >= 0 ? mc.level.getEntity(attackerId) : null;
            boolean isAxeMelee = bloodKind == BloodKind.MELEE && atkEntity instanceof LivingEntity le
                    && le.getMainHandItem().getItem() instanceof net.minecraft.world.item.AxeItem;
            var blockRes = CrowdNavigation.tryShieldBlock(emitter, idx, attackerId, dir.x, dir.z, isAxeMelee, explosive);
            if (blockRes == CrowdNavigation.ShieldBlockResult.BLOCKED) {
                if (attackerId >= 0) {
                    String scope = WantedTracker.CLIENT.scopeFor(emitter, actor.x(), actor.z());
                    WantedTracker.CLIENT.reportOffense(scope, attackerId, atkEntity instanceof Player,
                            (float) Math.max(1.0, effectiveDamage * 0.5), CrowdNavigation.currentSimulationTick());
                    CrowdNavigation.triggerGroupAggro(emitter, idx, attackerId, (float) Math.max(1.0, effectiveDamage * 0.5));
                }
                // Metallic clang + spark burst + tiny braced pushback + recoil on melee attacker!
                mc.level.playLocalSound(hit.hitPos().x, hit.hitPos().y, hit.hitPos().z,
                        SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 0.95f, 0.92f + RNG.nextFloat() * 0.18f, false);
                for (int sp = 0; sp < 7; sp++) {
                    mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.CRIT,
                            hit.hitPos().x + (RNG.nextDouble() - 0.5) * 0.35,
                            hit.hitPos().y + (RNG.nextDouble() - 0.5) * 0.35,
                            hit.hitPos().z + (RNG.nextDouble() - 0.5) * 0.35,
                            -dir.x * 0.25 + (RNG.nextDouble() - 0.5) * 0.2,
                            0.12 + RNG.nextDouble() * 0.18,
                            -dir.z * 0.25 + (RNG.nextDouble() - 0.5) * 0.2);
                }
                CrowdNavigation.applyImpactShove(emitter, idx, dir.x, dir.z, 0.08, false);
                return;
            } else if (blockRes == CrowdNavigation.ShieldBlockResult.AXE_BROKEN) {
                effectiveDamage *= 0.5;
                kbScale *= 0.65;
                mc.level.playLocalSound(hit.hitPos().x, hit.hitPos().y, hit.hitPos().z,
                        SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 0.95f, 0.95f, false);
            }
        }
        impulse = new Vec3(impulse.x * kbScale, impulse.y * (0.55 + 0.45 * kbScale), impulse.z * kbScale);
        if (attackerId >= 0 && mc.level != null) {
            Entity atk = mc.level.getEntity(attackerId);
            String scope = WantedTracker.CLIENT.scopeFor(emitter, actor.x(), actor.z());
            WantedTracker.CLIENT.reportOffense(scope, attackerId, atk instanceof Player, (float) effectiveDamage, CrowdNavigation.currentSimulationTick());
        }
        boolean groupAggro = syncedGroupAggro || (attackerId >= 0 && CrowdNavigation.triggerGroupAggro(emitter, idx, attackerId, (float) effectiveDamage));

        var entry = CrowdRoster.pick(emitter, idx);
        CrowdTeams.Mount mount = CrowdRoster.mount(emitter, idx);
        double mountRiderOff = TerrainHazards.mountRiderYOffset(mount);
        boolean hitMountBody = mount != null && hit.hitPos().y <= actor.y() + mountRiderOff + 0.30;
        boolean suppressVehicleBlood = hitMountBody && TerrainHazards.isMechanicalMount(mount);
        boolean spawnRagdollFx = ragdollPhysicsActive();

        // Separate mount health pool matching the identified creature's real max health (kills mount & dismounts rider)
        if (hitMountBody && !hasOverrideHp && mount != null) {
            float mountDmg = CrowdLoadouts.mitigateMountDamage(mount, (float) damage);
            float curMountHp = getMountHp(emitter, idx, mount);
            float nextMountHp = Math.max(0f, curMountHp - mountDmg);
            setMountHp(emitter, idx, nextMountHp);
            boolean mountFatal = nextMountHp <= 0.001f;
            if (!mountFatal) {
                double shoveDist = Math.clamp((0.20 + mountDmg * 0.05 + kbFactor * 0.16) * kbScale, 0.10, 0.55);
                CrowdNavigation.applyImpactShove(emitter, idx, dir.x, dir.z, shoveDist);
                flashEntityHurt(CrowdMounts.entity(emitter, idx, mount), 8);
                if (!suppressVehicleBlood) spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, mountDmg, bloodKind);
                mc.level.playLocalSound(hit.hitPos().x, hit.hitPos().y, hit.hitPos().z,
                        mountSound(mount, false), SoundSource.NEUTRAL, 0.84f, 0.88f + RNG.nextFloat() * 0.22f, false);
                return;
            }
            markMountDeadToday(emitter, idx, mc.level);
            if (spawnRagdollFx) {
                spawnMountCorpse(actor, mount, impulse, dir);
            }
            CrowdNavigation.applyImpactShove(emitter, idx, dir.x, dir.z, 0.35);
            if (!suppressVehicleBlood) spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) Math.max(8.0, mountDmg), bloodKind);
            mc.level.playLocalSound(hit.hitPos().x, hit.hitPos().y, hit.hitPos().z,
                    mountSound(mount, true), SoundSource.NEUTRAL, 0.92f, 0.82f + RNG.nextFloat() * 0.18f, false);
            return;
        }

        boolean isYsm = !AppearanceModes.isWhite(emitter)
                && ClientSkinPacks.selectSkin(emitter, idx) == null
                && entry != null
                && YsmClientModels.isModelRow(entry.id);

        // 3. YSM model hit -> death-only ragdoll; non-fatal hits stay live, shove, and flash hurt
        if (isYsm) {
            float curHp = getHp(emitter, idx);
            float nextHp = hasOverrideHp ? overrideHp : Math.max(0f, curHp - (float) effectiveDamage);
            setHp(emitter, idx, nextHp);
            boolean fatal = hasOverrideHp ? overrideFatal : (nextHp <= 0.001f);
            if (!fatal) {
                double shoveDist = Math.clamp((0.28 + effectiveDamage * 0.08 + kbFactor * 0.22) * kbScale, 0.14, 0.85);
                CrowdNavigation.applyImpactShove(emitter, idx, dir.x, dir.z, shoveDist);
                triggerActorHurtFeedback(emitter, idx, entry, mount);
                if (!suppressVehicleBlood) spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) effectiveDamage, bloodKind);
                playActorImpactSounds(mc.level, hit.hitPos(), mount, hitMountBody, false);
                return;
            }
            markDeadToday(emitter, idx, mc.level, actor.x(), actor.y(), actor.z());
            if (spawnRagdollFx) {
                ProxyCorpse p = spawnProxyCorpse(actor, entry, true, true, impulse, dir);
                if (p != null) {
                    p.attackerId = attackerId;
                    p.groupAggro = groupAggro;
                }
                if (mount != null) spawnMountCorpse(actor, mount, impulse, dir);
            }
            if (!suppressVehicleBlood) spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) Math.max(8.0, effectiveDamage), bloodKind);
            playActorImpactSounds(mc.level, hit.hitPos(), mount, hitMountBody, true);
            return;
        }

        // Accumulate per-part damage BEFORE checking knockdown / dismemberment
        float[] pool = partPool(emitter, idx);
        pool[hit.part().ordinal()] += (float) effectiveDamage;
        if (explosive && hit.part() != PartType.TORSO) {
            pool[PartType.TORSO.ordinal()] += (float) (effectiveDamage * 0.75);
        }

        // Both civilians and squads start at 20 HP before equipment bonuses.
        float curHp = getHp(emitter, idx);
        float nextHp = hasOverrideHp ? overrideHp : Math.max(0f, curHp - (float) effectiveDamage);
        setHp(emitter, idx, nextHp);
        boolean fatal = hasOverrideHp ? overrideFatal : (nextHp <= 0.001f);
        if (fatal) {
            markDeadToday(emitter, idx, mc.level, actor.x(), actor.y(), actor.z());
        }

        // Weak non-lethal hit without overflow, or physics ragdolls toggled OFF: shove or cleanly despawn without corpse physics
        if (!spawnRagdollFx) {
            if (!fatal) {
                double shoveDist = Math.clamp((0.28 + effectiveDamage * 0.08 + kbFactor * 0.22) * kbScale, 0.14, 0.85);
                CrowdNavigation.applyImpactShove(emitter, idx, dir.x, dir.z, shoveDist);
                triggerActorHurtFeedback(emitter, idx, entry, mount);
            }
            if (!suppressVehicleBlood) spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) Math.max(fatal ? 8.0 : 0.0, effectiveDamage), bloodKind);
            playActorImpactSounds(mc.level, hit.hitPos(), mount, hitMountBody, fatal);
            return;
        }
        // Non-fatal hits NEVER spawn a ragdoll; only fatal death triggers a physics ragdoll.
        if (!fatal) {
            double shoveDist = Math.clamp((0.28 + effectiveDamage * 0.08 + kbFactor * 0.22) * kbScale, 0.14, 0.85);
            CrowdNavigation.applyImpactShove(emitter, idx, dir.x, dir.z, shoveDist);
            triggerActorHurtFeedback(emitter, idx, entry, mount);
            if (!suppressVehicleBlood) spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) effectiveDamage, bloodKind);
            playActorImpactSounds(mc.level, hit.hitPos(), mount, hitMountBody, false);
            return;
        }

        // Lethal death collapse/launch (plus mount collapse corpse when mounted)
        boolean isPlayerAppearance = AppearanceModes.isWhite(emitter)
                || ClientSkinPacks.selectSkin(emitter, idx) != null
                || entry == null;
        if (!isPlayerAppearance) {
            ProxyCorpse p = spawnProxyCorpse(actor, entry, false, fatal, impulse, dir);
            if (p != null) {
                p.attackerId = attackerId;
                p.groupAggro = groupAggro;
                if (mount != null) spawnMountCorpse(actor, mount, impulse, dir);
                spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) damage, bloodKind);
                playActorImpactSounds(mc.level, hit.hitPos(), mount, hitMountBody, fatal);
                return;
            }
        }

        Ragdoll r = spawnRagdoll(actor, fatal);
        r.attackerId = attackerId;
        r.groupAggro = groupAggro;
        r.hurtFlash = 5;
        applyRagdollImpulse(r, hit.part(), impulse);
        if (mount != null) spawnMountCorpse(actor, mount, impulse, dir);

        spawnBloodSpray(hit.hitPos(), hit.targetBox(), dir, (float) damage, bloodKind);
        playActorImpactSounds(mc.level, hit.hitPos(), mount, hitMountBody, fatal);

        if (allowDismember && combatActive()) {
            handleDismemberment(mc, r, hit.part(), impulse, sourcePos, dir, damage, explosive, true);
        }
    }

    private static void applyRagdollImpulse(Ragdoll r, PartType hitPart, Vec3 impulse) {
        int hitNode = partToNode(hitPart);
        addNodeImpulse(r, hitNode, impulse.x * 1.15, impulse.y, impulse.z * 1.15);
        addNodeImpulse(r, N_CHEST, impulse.x * 0.74, impulse.y * 0.65, impulse.z * 0.74);
        addNodeImpulse(r, N_PELVIS, impulse.x * 0.54, impulse.y * 0.45, impulse.z * 0.54);
        double spin = (RNG.nextDouble() - 0.5) * Math.min(6.0, impulse.horizontalDistance() * 0.45);
        addNodeImpulse(r, N_LHAND, impulse.z * 0.25 + spin, 1.3, -impulse.x * 0.25);
        addNodeImpulse(r, N_RHAND, -impulse.z * 0.25 - spin, 1.3, impulse.x * 0.25);
    }

    private static void handleDismemberment(Minecraft mc, Ragdoll r, PartType part, Vec3 impulse,
                                            Vec3 sourcePos, Vec3 dir, double damage, boolean explosive) {
        handleDismemberment(mc, r, part, impulse, sourcePos, dir, damage, explosive, false);
    }

    private static void handleDismemberment(Minecraft mc, Ragdoll r, PartType part, Vec3 impulse,
                                            Vec3 sourcePos, Vec3 dir, double damage, boolean explosive, boolean alreadyAddedPool) {
        float[] pool = partPool(r.emitter, r.actorIndex);
        if (!alreadyAddedPool) {
            pool[part.ordinal()] += (float) damage;
            if (explosive && part != PartType.TORSO) {
                pool[PartType.TORSO.ordinal()] += (float) (damage * 0.75);
            }
        }

        // Core (TORSO): do NOT dismember unless core threshold overflows!
        if (part == PartType.TORSO) {
            if (pool[PartType.TORSO.ordinal()] >= CORE_OVERFLOW_THRESHOLD || (explosive && damage >= 18.0)) {
                shatterCoreOverflow(mc, r, impulse, sourcePos, dir);
            }
            return;
        }

        // Individual limb / head: dismembers ONLY when THIS specific part's damage overflows its threshold!
        float thresh = part == PartType.HEAD ? HEAD_OVERFLOW_THRESHOLD : LIMB_OVERFLOW_THRESHOLD;
        if ((r.attachedMask & part.bit) != 0 && pool[part.ordinal()] >= thresh) {
            detachPartWithStyle(mc, r, part, impulse, sourcePos, dir, (float) Math.max(10.0, damage));
        }

        // Massive explosion that also overflowed torso breaks core too
        if (explosive && (pool[PartType.TORSO.ordinal()] >= CORE_OVERFLOW_THRESHOLD || damage >= 22.0)) {
            shatterCoreOverflow(mc, r, impulse, sourcePos, dir);
        }

        if ((r.attachedMask & (BIT_HEAD | BIT_TORSO)) != (BIT_HEAD | BIT_TORSO)) {
            r.fatal = true;
            markDeadToday(r.emitter, r.actorIndex, mc.level, r.x[N_PELVIS], r.y[N_PELVIS], r.z[N_PELVIS]);
        }
    }

    private static Ragdoll spawnRagdoll(CrowdNavigation.ActiveActor actor, boolean fatal) {
        if (RAGDOLLS.size() >= MAX_RAGDOLLS) {
            Ragdoll oldest = RAGDOLLS.removeFirst();
            unmarkRagdollKey(oldest.emitter, oldest.actorIndex);
        }
        Appearance app = resolveAppearance(actor.emitter(), actor.index());
        double riderOff = TerrainHazards.mountRiderYOffset(CrowdRoster.mount(actor.emitter(), actor.index()));
        float riderH = (float) Math.max(0.8, actor.height() - riderOff * 0.85);
        float scale = riderH / 2.0f;
        Ragdoll r = new Ragdoll(actor.emitter(), actor.index(), app, scale,
                actor.x(), actor.y() + riderOff, actor.z(), actor.vx(), actor.vz(), actor.yaw(), fatal);
        RAGDOLLS.add(r);
        RAGDOLLED_KEYS.computeIfAbsent(actor.emitter(), ignored -> new HashSet<>()).add(actor.index());
        CrowdNavigation.clearAgentForRagdoll(actor.emitter(), actor.index());
        return r;
    }

    private static ProxyCorpse spawnProxyCorpse(CrowdNavigation.ActiveActor actor, CrowdData.Emitter.MobWeight entry,
                                                boolean isYsm, boolean fatal, Vec3 impulse, Vec3 dir) {
        String nbt = entry.nbt == null ? "" : entry.nbt;
        Entity entity = YsmClientModels.instance(actor.emitter().id, actor.index(), entry.id, nbt);
        if (isYsm && entity instanceof LivingEntity le) {
            TaczEquipment.syncCrowdPlayerState(le, false, false, false, false, 0L);
        }
        if (entity == null) {
            if (isYsm && fatal) {
                // Keep fatal YSM proxy invisible cleanly instead of substituting a Player ragdoll
                CrowdNavigation.clearAgentForRagdoll(actor.emitter(), actor.index());
            }
            return null;
        }
        if (PROXIES.size() >= MAX_PROXIES) {
            ProxyCorpse oldest = PROXIES.removeFirst();
            if (!oldest.isMount) unmarkRagdollKey(oldest.emitter, oldest.actorIndex);
        }
        float scale = CrowdSizes.scaleFactor(actor.emitter(), actor.index());
        double riderOff = TerrainHazards.mountRiderYOffset(CrowdRoster.mount(actor.emitter(), actor.index()));
        float riderH = (float) Math.max(0.8, actor.height() - riderOff * 0.85);
        ProxyCorpse p = new ProxyCorpse(
                actor.emitter(), actor.index(), entity, scale, riderH, actor.radius(),
                isYsm, false, null, fatal, actor.x(), actor.y() + riderOff, actor.z(),
                actor.vx() * 0.4 + impulse.x * 0.65, Math.max(0.8, impulse.y * 0.72), actor.vz() * 0.4 + impulse.z * 0.65,
                actor.yaw(), dir);
        PROXIES.add(p);
        RAGDOLLED_KEYS.computeIfAbsent(actor.emitter(), ignored -> new HashSet<>()).add(actor.index());
        CrowdNavigation.clearAgentForRagdoll(actor.emitter(), actor.index());
        return p;
    }

    private static void spawnMountCorpse(CrowdNavigation.ActiveActor actor, CrowdTeams.Mount mount, Vec3 impulse, Vec3 dir) {
        if (actor == null || mount == null) return;
        Entity mountEntity = CrowdMounts.entity(actor.emitter(), actor.index(), mount);
        if (mountEntity == null) return;
        if (PROXIES.size() >= MAX_PROXIES) {
            ProxyCorpse oldest = PROXIES.removeFirst();
            if (!oldest.isMount) unmarkRagdollKey(oldest.emitter, oldest.actorIndex);
        }
        float mRad = (float) Math.max(0.55, TerrainHazards.mountRadius(mount, 0.35));
        float mHeight = (float) Math.max(0.95, TerrainHazards.mountRiderYOffset(mount) + 0.45);
        ProxyCorpse p = new ProxyCorpse(
                actor.emitter(), -1 - actor.index(), mountEntity, 1.0f, mHeight, mRad,
                false, true, mount, true, actor.x(), actor.y(), actor.z(),
                actor.vx() * 0.35 + impulse.x * 0.42, Math.max(0.45, impulse.y * 0.35), actor.vz() * 0.35 + impulse.z * 0.42,
                actor.yaw(), dir);
        PROXIES.add(p);
    }

    private static void triggerActorHurtFeedback(CrowdData.Emitter emitter, int idx,
                                                 CrowdData.Emitter.MobWeight entry, CrowdTeams.Mount mount) {
        CrowdNavigation.markHurt(emitter, idx, 8);
        if (mount != null) {
            flashEntityHurt(CrowdMounts.entity(emitter, idx, mount), 8);
        }
        if (entry != null && !AppearanceModes.isWhite(emitter) && ClientSkinPacks.selectSkin(emitter, idx) == null) {
            String nbt = entry.nbt == null ? "" : entry.nbt;
            flashEntityHurt(YsmClientModels.instance(emitter.id, idx, entry.id, nbt), 8);
        }
    }

    static void flashEntityHurt(Entity entity, int ticks) {
        if (entity == null || ticks <= 0) return;
        applyEntityHurtState(entity, ticks);
        for (EntityHurtFlash f : HURT_ENTITY_FLASHES) {
            if (f.entity == entity) {
                f.ticks = Math.max(f.ticks, ticks);
                return;
            }
        }
        if (HURT_ENTITY_FLASHES.size() < 128) {
            HURT_ENTITY_FLASHES.add(new EntityHurtFlash(entity, ticks));
        }
    }

    private static void tickEntityHurtFlashes() {
        if (HURT_ENTITY_FLASHES.isEmpty()) return;
        for (Iterator<EntityHurtFlash> it = HURT_ENTITY_FLASHES.iterator(); it.hasNext(); ) {
            EntityHurtFlash f = it.next();
            f.ticks--;
            if (f.ticks <= 0) {
                applyEntityHurtState(f.entity, 0);
                it.remove();
            } else {
                applyEntityHurtState(f.entity, Math.min(8, f.ticks));
            }
        }
    }

    private static void clearEntityHurtFlashes() {
        for (EntityHurtFlash f : HURT_ENTITY_FLASHES) {
            applyEntityHurtState(f.entity, 0);
        }
        HURT_ENTITY_FLASHES.clear();
    }

    private static void applyEntityHurtState(Entity entity, int ticks) {
        if (entity instanceof LivingEntity le) {
            le.hurtTime = ticks;
            if (ticks > 0) le.hurtDuration = 10;
        } else if (entity instanceof Boat boat) {
            boat.setHurtTime(ticks);
            if (ticks > 0) boat.setHurtDir((ticks & 1) == 0 ? 1 : -1);
        } else if (entity instanceof AbstractMinecart cart) {
            cart.setHurtTime(ticks);
            if (ticks > 0) cart.setHurtDir((ticks & 1) == 0 ? 1 : -1);
        }
    }

    private static void playActorImpactSounds(ClientLevel level, Vec3 pos, CrowdTeams.Mount mount,
                                              boolean hitMountBody, boolean fatal) {
        if (level == null) return;
        if (mount != null && (hitMountBody || fatal)) {
            level.playLocalSound(pos.x, pos.y, pos.z,
                    mountSound(mount, fatal), SoundSource.NEUTRAL,
                    fatal ? 0.85f : 0.80f, 0.88f + RNG.nextFloat() * 0.22f, false);
        }
        level.playLocalSound(pos.x, pos.y, pos.z,
                fatal ? SoundEvents.PLAYER_DEATH : SoundEvents.PLAYER_HURT, SoundSource.PLAYERS,
                (mount != null && hitMountBody && !fatal) ? 0.42f : (fatal ? 0.78f : 0.74f),
                0.86f + RNG.nextFloat() * 0.26f, false);
    }

    private static SoundEvent mountSound(CrowdTeams.Mount mount, boolean fatal) {
        if (mount == null || mount.id() == null) return fatal ? SoundEvents.HORSE_DEATH : SoundEvents.HORSE_HURT;
        String raw = mount.id().toLowerCase(Locale.ROOT);
        int colon = raw.indexOf(':');
        String id = colon >= 0 ? raw.substring(colon + 1) : raw;
        if (id.contains("boat") || id.contains("raft")) return fatal ? SoundEvents.WOOD_BREAK : SoundEvents.WOOD_HIT;
        if (id.contains("minecart")) return fatal ? SoundEvents.IRON_GOLEM_DEATH : SoundEvents.IRON_GOLEM_HURT;
        if (id.contains("donkey")) return fatal ? SoundEvents.DONKEY_DEATH : SoundEvents.DONKEY_HURT;
        if (id.contains("mule")) return fatal ? SoundEvents.MULE_DEATH : SoundEvents.MULE_HURT;
        if (id.contains("skeleton_horse")) return fatal ? SoundEvents.SKELETON_HORSE_DEATH : SoundEvents.SKELETON_HORSE_HURT;
        if (id.contains("zombie_horse")) return fatal ? SoundEvents.ZOMBIE_HORSE_DEATH : SoundEvents.ZOMBIE_HORSE_HURT;
        if (id.contains("camel")) return fatal ? SoundEvents.CAMEL_DEATH : SoundEvents.CAMEL_HURT;
        if (id.contains("llama")) return fatal ? SoundEvents.LLAMA_DEATH : SoundEvents.LLAMA_HURT;
        if (id.contains("pig")) return fatal ? SoundEvents.PIG_DEATH : SoundEvents.PIG_HURT;
        if (id.contains("strider")) return fatal ? SoundEvents.STRIDER_DEATH : SoundEvents.STRIDER_HURT;
        if (id.contains("ravager")) return fatal ? SoundEvents.RAVAGER_DEATH : SoundEvents.RAVAGER_HURT;
        if (id.contains("cow") || id.contains("mooshroom")) return fatal ? SoundEvents.COW_DEATH : SoundEvents.COW_HURT;
        if (id.contains("wolf")) return fatal ? SoundEvents.WOLF_DEATH : SoundEvents.WOLF_HURT;
        if (id.contains("hoglin") || id.contains("zoglin")) return fatal ? SoundEvents.HOGLIN_DEATH : SoundEvents.HOGLIN_HURT;
        return fatal ? SoundEvents.HORSE_DEATH : SoundEvents.HORSE_HURT;
    }

    private static Appearance resolveAppearance(CrowdData.Emitter row, int index) {
        if (row == null) return new Appearance(WHITE, false, false, 0xFFECEFF4);
        var entry = CrowdRoster.pick(row, index);
        SkinLibrary.Skin skin = ClientSkinPacks.selectSkin(row, index);
        if (skin != null) {
            return new Appearance(skin.texture(), skin.slim(), ClientSkinPacks.hasPackSkin(entry), 0xFFFFFFFF);
        }
        if (AppearanceModes.isWhite(row)) {
            return new Appearance(WHITE, false, false, 0xFFEAEFF6);
        }
        return new Appearance(WHITE, false, false, 0xFFCBD4DF);
    }

    private static void addNodeImpulse(Ragdoll r, int node, double vx, double vy, double vz) {
        r.ox[node] -= (float) (vx * SUB_DT);
        r.oy[node] -= (float) (vy * SUB_DT);
        r.oz[node] -= (float) (vz * SUB_DT);
    }

    private static PartType randomAttachedLimb(Ragdoll r, boolean includeHead) {
        PartType[] candidates = includeHead
                ? new PartType[]{PartType.HEAD, PartType.LEFT_ARM, PartType.RIGHT_ARM, PartType.LEFT_LEG, PartType.RIGHT_LEG}
                : new PartType[]{PartType.LEFT_ARM, PartType.RIGHT_ARM, PartType.LEFT_LEG, PartType.RIGHT_LEG};
        int start = RNG.nextInt(candidates.length);
        for (int i = 0; i < candidates.length; i++) {
            PartType p = candidates[(start + i) % candidates.length];
            if ((r.attachedMask & p.bit) != 0) return p;
        }
        return null;
    }

    private static void shatterCoreOverflow(Minecraft mc, Ragdoll r, Vec3 baseImpulse, Vec3 sourcePos, Vec3 dir) {
        if ((r.attachedMask & BIT_TORSO) != 0) {
            detachPartWithStyle(mc, r, PartType.TORSO, baseImpulse.add(0, 3.2, 0), sourcePos, dir, 18.0f);
        }
        int extra = 2 + RNG.nextInt(3);
        for (int i = 0; i < extra; i++) {
            PartType next = randomAttachedLimb(r, true);
            if (next == null) break;
            Vec3 scatter = baseImpulse.scale(0.65).add(
                    (RNG.nextDouble() - 0.5) * 7.5, 2.4 + RNG.nextDouble() * 4.5, (RNG.nextDouble() - 0.5) * 7.5);
            detachPartWithStyle(mc, r, next, scatter, sourcePos, dir, 12.0f);
        }
        r.fatal = true;
        markDeadToday(r.emitter, r.actorIndex, mc.level, r.x[N_PELVIS], r.y[N_PELVIS], r.z[N_PELVIS]);
    }

    private static void detachPartWithStyle(Minecraft mc, Ragdoll r, PartType part, Vec3 impulse,
                                            Vec3 sourcePos, Vec3 dir, float bloodAmount) {
        if ((r.attachedMask & part.bit) == 0) return;
        r.attachedMask &= ~part.bit;
        if (SHARDS.size() >= MAX_SHARDS) SHARDS.removeFirst();

        float sx, sy, sz;
        int n = partToNode(part);
        if (part == PartType.TORSO) {
            sx = (r.x[N_CHEST] + r.x[N_PELVIS]) * 0.5f;
            sy = (r.y[N_CHEST] + r.y[N_PELVIS]) * 0.5f;
            sz = (r.z[N_CHEST] + r.z[N_PELVIS]) * 0.5f;
        } else if (part == PartType.HEAD) {
            sx = (r.x[N_HEAD] + r.x[N_CHEST]) * 0.5f;
            sy = (r.y[N_HEAD] + r.y[N_CHEST]) * 0.5f;
            sz = (r.z[N_HEAD] + r.z[N_CHEST]) * 0.5f;
        } else {
            int anchor = (part == PartType.LEFT_ARM || part == PartType.RIGHT_ARM) ? N_CHEST : N_PELVIS;
            sx = (r.x[anchor] + r.x[n]) * 0.5f;
            sy = (r.y[anchor] + r.y[n]) * 0.5f;
            sz = (r.z[anchor] + r.z[n]) * 0.5f;
        }

        // Distinct per-part physical sever kinematics & stump gore
        Vec3 side = new Vec3(-r.faceFwd.z, 0, r.faceFwd.x);
        float vx = (float) (impulse.x * 0.85 + (RNG.nextDouble() - 0.5) * 3.8);
        float vy = (float) (Math.max(2.0, impulse.y * 0.88) + RNG.nextDouble() * 2.8);
        float vz = (float) (impulse.z * 0.85 + (RNG.nextDouble() - 0.5) * 3.8);
        float avx = (RNG.nextFloat() - 0.5f) * 16f;
        float avy = (RNG.nextFloat() - 0.5f) * 16f;
        float avz = (RNG.nextFloat() - 0.5f) * 16f;
        Vec3 goreDir = dir;

        switch (part) {
            case HEAD -> {
                // Decapitation: pops head cleanly upward with fast spin & neck fountain spray
                vy += 3.2f + RNG.nextFloat() * 2.4f;
                vx *= 0.68f;
                vz *= 0.68f;
                avy = (RNG.nextBoolean() ? 1 : -1) * (16f + RNG.nextFloat() * 10f);
                goreDir = new Vec3(dir.x * 0.25, 0.95, dir.z * 0.25).normalize();
            }
            case LEFT_ARM, RIGHT_ARM -> {
                // Arm whip: spins sideways away from the struck shoulder
                double sign = part == PartType.LEFT_ARM ? 1.0 : -1.0;
                vx += (float) (side.x * sign * 3.8);
                vz += (float) (side.z * sign * 3.8);
                vy += 0.8f;
                avx *= 1.35f;
                goreDir = side.scale(sign).add(dir.scale(0.5)).normalize();
            }
            case LEFT_LEG, RIGHT_LEG -> {
                // Leg sweep: drops remaining pelvis hard onto ground while leg flies low & wide
                double sign = part == PartType.LEFT_LEG ? 1.0 : -1.0;
                vx += (float) (side.x * sign * 2.8);
                vz += (float) (side.z * sign * 2.8);
                vy = (float) (Math.max(1.1, impulse.y * 0.45) + RNG.nextDouble() * 1.6);
                addNodeImpulse(r, N_PELVIS, 0, -3.2, 0);
                goreDir = side.scale(sign).add(0, -0.35, 0).normalize();
            }
            case TORSO -> {
                // Core rupture: bursts heavily upward & outward
                vy += 1.8f;
                goreDir = new Vec3(dir.x, 0.45, dir.z).normalize();
            }
        }

        SHARDS.add(new SeveredPart(part, r.appearance, r.scale, sx, sy, sz, vx, vy, vz,
                RNG.nextFloat() * 3.14f, RNG.nextFloat() * 3.14f, RNG.nextFloat() * 3.14f, avx, avy, avz));
        AABB box = new AABB(sx - 0.35, sy - 0.35, sz - 0.35, sx + 0.35, sy + 0.35, sz + 0.35);
        spawnBloodSpray(new Vec3(sx, sy, sz), box, goreDir, Math.max(9.0f, bloodAmount * 1.15f), BloodKind.EXPLOSION);
        mc.level.playLocalSound(sx, sy, sz, SoundEvents.BONE_BLOCK_BREAK, SoundSource.PLAYERS,
                0.78f, 0.78f + RNG.nextFloat() * 0.36f, false);
    }

    private static void explodeAt(Minecraft mc, Vec3 center, float radius, float damage) {
        if (radius <= 0.1f) return;
        double rSq = radius * radius;
        var actors = tickActors(mc.level);
        for (CrowdNavigation.ActiveActor a : actors) {
            Vec3 pos = new Vec3(a.x(), a.y() + a.height() * 0.5, a.z());
            double dSq = pos.distanceToSqr(center);
            if (dSq > rSq) continue;
            double dist = Math.max(0.4, Math.sqrt(dSq));
            double falloff = 1.0 - dist / radius;
            Vec3 dir = pos.subtract(center);
            dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : dir.normalize();
            AABB box = new AABB(a.x() - a.radius(), a.y(), a.z() - a.radius(),
                    a.x() + a.radius(), a.y() + a.height(), a.z() + a.radius());
            applyImpact(mc, new HitCandidate(a, null, null, PartType.TORSO, pos, box, dSq),
                    center, dir, damage * falloff + 8.0, 1.5 * falloff + 0.8, true, true, BloodKind.EXPLOSION);
        }
        for (Ragdoll rag : new ArrayList<>(RAGDOLLS)) {
            Vec3 pos = new Vec3(rag.x[N_CHEST], rag.y[N_CHEST], rag.z[N_CHEST]);
            double dSq = pos.distanceToSqr(center);
            if (dSq > rSq) continue;
            double dist = Math.max(0.4, Math.sqrt(dSq));
            double falloff = 1.0 - dist / radius;
            Vec3 dir = pos.subtract(center);
            dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : dir.normalize();
            AABB box = new AABB(pos.x - 0.35, pos.y - 0.35, pos.z - 0.35, pos.x + 0.35, pos.y + 0.35, pos.z + 0.35);
            applyImpact(mc, new HitCandidate(null, rag, null, PartType.TORSO, pos, box, dSq),
                    center, dir, damage * falloff + 6.0, 1.2 * falloff + 0.6, true, true, BloodKind.EXPLOSION);
        }
        if (!PROXIES.isEmpty()) for (ProxyCorpse p : new ArrayList<>(PROXIES)) {
            if (p.isMount) continue;
            Vec3 pos = new Vec3(p.x, p.y + p.height * 0.4, p.z);
            double dSq = pos.distanceToSqr(center);
            if (dSq > rSq) continue;
            double dist = Math.max(0.4, Math.sqrt(dSq));
            double falloff = 1.0 - dist / radius;
            Vec3 dir = pos.subtract(center);
            dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : dir.normalize();
            AABB box = new AABB(p.x - p.radius, p.y, p.z - p.radius, p.x + p.radius, p.y + p.height, p.z + p.radius);
            applyImpact(mc, new HitCandidate(null, null, p, PartType.TORSO, pos, box, dSq),
                    center, dir, damage * falloff + 6.0, 1.2 * falloff + 0.6, true, true, BloodKind.EXPLOSION);
        }
    }

    /** Delegates strictly to Realistic Cruelty when installed and enabled; emits nothing when absent or disabled. */
    private static void spawnBloodSpray(Vec3 hitPos, AABB targetBox, Vec3 hitDir, float damageAmount, BloodKind kind) {
        if (WorldSystem.isCompatDisabled("realisticcruelty")) return;
        BloodApi api = bloodApi;
        if (api == null || (hitPos == null && targetBox == null) || damageAmount <= 0.05f) return;
        try {
            Vec3 anchor = hitPos != null ? hitPos : targetBox.getCenter();
            // Keep blood origin slightly clear of ground carpets/foliage so CollisionHandler doesn't freeze droplets midair
            if (targetBox != null) {
                anchor = new Vec3(anchor.x, Math.max(anchor.y, targetBox.minY + 0.30), anchor.z);
            } else {
                anchor = anchor.add(0, 0.14, 0);
            }
            AABB localBox = new AABB(anchor.x - 0.18, anchor.y - 0.18, anchor.z - 0.18,
                    anchor.x + 0.18, anchor.y + 0.18, anchor.z + 0.18);

            // Use HitInfo$General with unit-length clamped arc vector (reversed by HitInfo$General ctor)
            // so downward attacks on lying ragdolls never launch blood skyward!
            Vec3 base = hitDir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : hitDir.normalize();
            double horizSq = base.x * base.x + base.z * base.z;
            double hx = horizSq < 1e-5 ? (RNG.nextDouble() - 0.5) : base.x;
            double hz = horizSq < 1e-5 ? (RNG.nextDouble() - 0.5) : base.z;
            double hLen = Math.hypot(hx, hz);
            if (hLen < 1e-5) { hx = 1.0; hz = 0.0; } else { hx /= hLen; hz /= hLen; }
            double yUp = kind == BloodKind.EXPLOSION
                    ? Math.clamp(Math.abs(base.y) * 0.35 + 0.18, 0.12, 0.34)
                    : Math.clamp(base.y * 0.25 + 0.12, 0.04, 0.26);
            Vec3 sprayDir = new Vec3(hx, yUp, hz).normalize();
            Vec3 invertedUnit = sprayDir.reverse();

            Object hitInfo = api.getHitInfo.invoke(api.hitGeneral, localBox, anchor, invertedUnit);
            int color = api.goreColor();
            float clampedDmg = Math.clamp(damageAmount, 2.0f, 18.0f);
            api.particleGore.invoke(null, hitInfo, clampedDmg, color, Items.AIR);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    // ---- Physics Simulation ----

    private static void stepPhysics(Minecraft mc) {
        ClientLevel level = mc.level;
        Player player = mc.player;
        Vec3 playerCenter = player.position().add(0, player.getBbHeight() * 0.45, 0);
        Vec3 playerVel = player.getDeltaMovement();
        boolean playerMoving = playerVel.horizontalDistanceSqr() > 0.0025;

        for (Ragdoll r : RAGDOLLS) r.syncPrev();
        for (ProxyCorpse p : PROXIES) p.syncPrev();
        for (SeveredPart s : SHARDS) s.syncPrev();

        for (int sub = 0; sub < SUBSTEPS; sub++) {
            for (Ragdoll r : RAGDOLLS) {
                stepRagdollSub(level, r, playerCenter, playerVel, playerMoving);
            }
            for (int i = 0; i < RAGDOLLS.size(); i++) {
                Ragdoll a = RAGDOLLS.get(i);
                for (int j = i + 1; j < RAGDOLLS.size(); j++) {
                    Ragdoll b = RAGDOLLS.get(j);
                    separateNodes(a, N_PELVIS, b, N_PELVIS, 0.34f * Math.max(a.scale, b.scale));
                    separateNodes(a, N_CHEST, b, N_CHEST, 0.36f * Math.max(a.scale, b.scale));
                }
            }
            for (ProxyCorpse p : PROXIES) {
                stepProxySub(level, p, playerCenter, playerVel, playerMoving);
            }
            for (SeveredPart s : SHARDS) {
                stepShardSub(level, s);
            }
        }
    }

    private static void stepProxySub(ClientLevel level, ProxyCorpse p, Vec3 playerCenter, Vec3 playerVel, boolean playerMoving) {
        SCRATCH_POS.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
        boolean inWater = level.getFluidState(SCRATCH_POS).is(FluidTags.WATER);
        float drag = inWater ? 0.88f : 0.985f;
        p.vx *= drag;
        p.vy = p.vy * drag + (inWater ? 3.5f : -GRAVITY) * SUB_DT;
        p.vz *= drag;

        if (playerMoving) {
            double dx = p.x - playerCenter.x;
            double dy = p.y - playerCenter.y;
            double dz = p.z - playerCenter.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq < 0.72 && distSq > 1e-5) {
                double dist = Math.sqrt(distSq);
                p.vx += (float) (dx / dist * 0.8 + playerVel.x * 0.9);
                p.vz += (float) (dz / dist * 0.8 + playerVel.z * 0.9);
            }
        }

        float rad = p.radius;
        double dx = p.vx * SUB_DT, dy = p.vy * SUB_DT, dz = p.vz * SUB_DT;
        AABB box = new AABB(p.x - rad, p.y, p.z - rad, p.x + rad, p.y + Math.max(0.45f, p.height * 0.5f), p.z + rad);
        // Materialize VoxelShapes once instead of re-scanning block states 3x (Y/X/Z)
        SCRATCH_SHAPES.clear();
        for (VoxelShape shape : level.getBlockCollisions(null, box.expandTowards(dx, dy, dz))) {
            if (!shape.isEmpty()) SCRATCH_SHAPES.add(shape);
        }
        boolean grounded = false;
        double ndy = dy;
        for (int i = 0, n = SCRATCH_SHAPES.size(); i < n; i++) ndy = SCRATCH_SHAPES.get(i).collide(net.minecraft.core.Direction.Axis.Y, box, ndy);
        p.y += (float) ndy;
        box = box.move(0, ndy, 0);
        if (ndy != dy) {
            if (dy < 0) grounded = true;
            p.vy = Math.abs(p.vy) > 1.5f ? -p.vy * 0.25f : 0f;
        }
        double ndx = dx;
        for (int i = 0, n = SCRATCH_SHAPES.size(); i < n; i++) ndx = SCRATCH_SHAPES.get(i).collide(net.minecraft.core.Direction.Axis.X, box, ndx);
        p.x += (float) ndx;
        box = box.move(ndx, 0, 0);
        if (ndx != dx) p.vx = -p.vx * 0.30f;

        double ndz = dz;
        for (int i = 0, n = SCRATCH_SHAPES.size(); i < n; i++) ndz = SCRATCH_SHAPES.get(i).collide(net.minecraft.core.Direction.Axis.Z, box, ndz);
        p.z += (float) ndz;
        if (ndz != dz) p.vz = -p.vz * 0.30f;

        if (grounded) {
            p.vx *= 0.70f;
            p.vz *= 0.70f;
        }

        // Quadruped mounts & vehicles roll cleanly onto their side (pitch=0) instead of flipping 90deg nose-down into the floor!
        float targetPitch = p.isMount ? 0.0f : (float) (Math.PI * 0.5);
        p.fallPitch += (targetPitch - p.fallPitch) * 0.22f;
        p.fallRoll += (p.targetRoll - p.fallRoll) * 0.20f;
    }

    private static void stepRagdollSub(ClientLevel level, Ragdoll r, Vec3 playerCenter, Vec3 playerVel, boolean playerMoving) {
        float gStep = GRAVITY * SUB_DT * SUB_DT;
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < NODE_COUNT; i++) {
            SCRATCH_POS.set(Math.floor(r.x[i]), Math.floor(r.y[i]), Math.floor(r.z[i]));
            boolean inWater = level.getFluidState(SCRATCH_POS).is(FluidTags.WATER);
            float drag = inWater ? 0.88f : 0.986f;
            float vx = (r.x[i] - r.ox[i]) * drag;
            float vy = (r.y[i] - r.oy[i]) * drag;
            float vz = (r.z[i] - r.oz[i]) * drag;
            r.ox[i] = r.x[i];
            r.oy[i] = r.y[i];
            r.oz[i] = r.z[i];
            r.x[i] += vx;
            r.y[i] += vy + (inWater ? gStep * 0.25f : -gStep);
            r.z[i] += vz;
            float rad = r.radii[i] + 0.35f;
            if (r.x[i] - rad < minX) minX = r.x[i] - rad;
            if (r.x[i] + rad > maxX) maxX = r.x[i] + rad;
            if (r.y[i] - rad < minY) minY = r.y[i] - rad;
            if (r.y[i] + rad > maxY) maxY = r.y[i] + rad;
            if (r.z[i] - rad < minZ) minZ = r.z[i] - rad;
            if (r.z[i] + rad > maxZ) maxZ = r.z[i] + rad;
        }

        if (playerMoving) {
            double dx = r.x[N_PELVIS] - playerCenter.x;
            double dy = r.y[N_PELVIS] - playerCenter.y;
            double dz = r.z[N_PELVIS] - playerCenter.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq < 0.72 && distSq > 1e-5) {
                double dist = Math.sqrt(distSq);
                float push = (float) ((0.85 - dist) * 0.045);
                float px = (float) (dx / dist * push + playerVel.x * 0.06);
                float pz = (float) (dz / dist * push + playerVel.z * 0.06);
                r.x[N_PELVIS] += px; r.z[N_PELVIS] += pz;
                r.x[N_CHEST] += px; r.z[N_CHEST] += pz;
            }
        }

        // Query nearby block colliders ONCE per substep instead of 35 times (5 constraint iters x 7 nodes)
        SCRATCH_COLLIDERS.clear();
        AABB ragBox = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        for (VoxelShape shape : level.getBlockCollisions(null, ragBox)) {
            if (!shape.isEmpty()) SCRATCH_COLLIDERS.addAll(shape.toAabbs());
        }

        float s = r.scale;
        for (int iter = 0; iter < 5; iter++) {
            constrain(r, N_PELVIS, N_CHEST, 0.58f * s, true);
            if ((r.attachedMask & BIT_HEAD) != 0) {
                constrain(r, N_CHEST, N_HEAD, 0.36f * s, true);
                constrainMin(r, N_PELVIS, N_HEAD, 0.74f * s);
            }
            if ((r.attachedMask & BIT_LARM) != 0) constrain(r, N_CHEST, N_LHAND, 0.66f * s, true);
            if ((r.attachedMask & BIT_RARM) != 0) constrain(r, N_CHEST, N_RHAND, 0.66f * s, true);
            if ((r.attachedMask & BIT_LARM) != 0 && (r.attachedMask & BIT_RARM) != 0) {
                constrainMin(r, N_LHAND, N_RHAND, 0.34f * s);
            }
            if ((r.attachedMask & BIT_LLEG) != 0) constrain(r, N_PELVIS, N_LFOOT, 0.74f * s, true);
            if ((r.attachedMask & BIT_RLEG) != 0) constrain(r, N_PELVIS, N_RFOOT, 0.74f * s, true);
            if ((r.attachedMask & BIT_LLEG) != 0 && (r.attachedMask & BIT_RLEG) != 0) {
                constrainMin(r, N_LFOOT, N_RFOOT, 0.16f * s);
            }

            if (!SCRATCH_COLLIDERS.isEmpty()) {
                for (int i = 0; i < NODE_COUNT; i++) {
                    collideNodeWithCached(r, i);
                }
            }
        }
    }

    private static void constrain(Ragdoll r, int a, int b, float targetDist, boolean rigid) {
        float dx = r.x[b] - r.x[a];
        float dy = r.y[b] - r.y[a];
        float dz = r.z[b] - r.z[a];
        float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1e-5f) return;
        float diff = (dist - targetDist) / dist;
        if (!rigid && diff < 0) return;
        float w = 0.5f * diff;
        r.x[a] += dx * w; r.y[a] += dy * w; r.z[a] += dz * w;
        r.x[b] -= dx * w; r.y[b] -= dy * w; r.z[b] -= dz * w;
    }

    private static void constrainMin(Ragdoll r, int a, int b, float minDist) {
        float dx = r.x[b] - r.x[a];
        float dy = r.y[b] - r.y[a];
        float dz = r.z[b] - r.z[a];
        float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1e-5f || dist >= minDist) return;
        float w = 0.45f * (minDist - dist) / dist;
        r.x[a] -= dx * w; r.y[a] -= dy * w; r.z[a] -= dz * w;
        r.x[b] += dx * w; r.y[b] += dy * w; r.z[b] += dz * w;
    }

    private static void separateNodes(Ragdoll a, int na, Ragdoll b, int nb, float minDist) {
        float dx = b.x[nb] - a.x[na];
        float dy = b.y[nb] - a.y[na];
        float dz = b.z[nb] - a.z[na];
        float distSq = dx * dx + dy * dy + dz * dz;
        if (distSq >= minDist * minDist || distSq < 1e-6f) return;
        float dist = (float) Math.sqrt(distSq);
        float w = 0.25f * (minDist - dist) / dist;
        a.x[na] -= dx * w; a.y[na] -= dy * w; a.z[na] -= dz * w;
        b.x[nb] += dx * w; b.y[nb] += dy * w; b.z[nb] += dz * w;
    }

    private static void collideNodeWithCached(Ragdoll r, int i) {
        float rad = r.radii[i];
        double minX = r.x[i] - rad, minY = r.y[i] - rad, minZ = r.z[i] - rad;
        double maxX = r.x[i] + rad, maxY = r.y[i] + rad, maxZ = r.z[i] + rad;
        boolean grounded = false;
        for (int ci = 0, cn = SCRATCH_COLLIDERS.size(); ci < cn; ci++) {
            AABB b = SCRATCH_COLLIDERS.get(ci);
            if (maxX <= b.minX || minX >= b.maxX || maxY <= b.minY || minY >= b.maxY || maxZ <= b.minZ || minZ >= b.maxZ) {
                continue;
            }
            double oxPos = b.maxX - minX, oxNeg = maxX - b.minX;
            double oyPos = b.maxY - minY, oyNeg = maxY - b.minY;
            double ozPos = b.maxZ - minZ, ozNeg = maxZ - b.minZ;
            double mx = oxPos < oxNeg ? oxPos : -oxNeg;
            double my = oyPos < oyNeg ? oyPos : -oyNeg;
            double mz = ozPos < ozNeg ? ozPos : -ozNeg;
            double amx = Math.abs(mx), amy = Math.abs(my), amz = Math.abs(mz);
            if (amy <= amx && amy <= amz) {
                r.y[i] += (float) my;
                if (my > 0) {
                    grounded = true;
                    float vy = r.y[i] - r.oy[i];
                    if (vy < -0.02f) r.oy[i] = r.y[i] + vy * 0.20f;
                }
            } else if (amx <= amz) {
                r.x[i] += (float) mx;
                float vx = r.x[i] - r.ox[i];
                r.ox[i] = r.x[i] + vx * 0.25f;
            } else {
                r.z[i] += (float) mz;
                float vz = r.z[i] - r.oz[i];
                r.oz[i] = r.z[i] + vz * 0.25f;
            }
            minX = r.x[i] - rad; minY = r.y[i] - rad; minZ = r.z[i] - rad;
            maxX = r.x[i] + rad; maxY = r.y[i] + rad; maxZ = r.z[i] + rad;
        }
        if (grounded) {
            r.ox[i] = r.x[i] - (r.x[i] - r.ox[i]) * 0.72f;
            r.oz[i] = r.z[i] - (r.z[i] - r.oz[i]) * 0.72f;
        }
    }

    private static void stepShardSub(ClientLevel level, SeveredPart s) {
        SCRATCH_POS.set(Math.floor(s.x), Math.floor(s.y), Math.floor(s.z));
        boolean inWater = level.getFluidState(SCRATCH_POS).is(FluidTags.WATER);
        float drag = inWater ? 0.88f : 0.985f;
        s.vx *= drag;
        s.vy = s.vy * drag + (inWater ? 3.5f : -GRAVITY) * SUB_DT;
        s.vz *= drag;
        float rad = s.type.radius * s.scale;

        double dx = s.vx * SUB_DT, dy = s.vy * SUB_DT, dz = s.vz * SUB_DT;
        AABB box = new AABB(s.x - rad, s.y - rad, s.z - rad, s.x + rad, s.y + rad, s.z + rad);
        SCRATCH_SHAPES.clear();
        for (VoxelShape shape : level.getBlockCollisions(null, box.expandTowards(dx, dy, dz))) {
            if (!shape.isEmpty()) SCRATCH_SHAPES.add(shape);
        }
        boolean grounded = false;
        double ndy = dy;
        for (int i = 0, n = SCRATCH_SHAPES.size(); i < n; i++) ndy = SCRATCH_SHAPES.get(i).collide(net.minecraft.core.Direction.Axis.Y, box, ndy);
        s.y += (float) ndy;
        box = box.move(0, ndy, 0);
        if (ndy != dy) {
            if (dy < 0) grounded = true;
            s.vy = Math.abs(s.vy) > 1.4f ? -s.vy * 0.28f : 0f;
        }
        double ndx = dx;
        for (int i = 0, n = SCRATCH_SHAPES.size(); i < n; i++) ndx = SCRATCH_SHAPES.get(i).collide(net.minecraft.core.Direction.Axis.X, box, ndx);
        s.x += (float) ndx;
        box = box.move(ndx, 0, 0);
        if (ndx != dx) s.vx = -s.vx * 0.35f;

        double ndz = dz;
        for (int i = 0, n = SCRATCH_SHAPES.size(); i < n; i++) ndz = SCRATCH_SHAPES.get(i).collide(net.minecraft.core.Direction.Axis.Z, box, ndz);
        s.z += (float) ndz;
        if (ndz != dz) s.vz = -s.vz * 0.35f;

        if (grounded) {
            s.vx *= 0.74f;
            s.vz *= 0.74f;
            s.avx *= 0.70f;
            s.avy *= 0.70f;
            s.avz *= 0.70f;
        }
        s.rx += s.avx * SUB_DT;
        s.ry += s.avy * SUB_DT;
        s.rz += s.avz * SUB_DT;
    }

    // ---- Rendering ----

    static void render(RenderLevelStageEvent event) {
        if (!WorldSystem.enabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            if (combatActive() && mc.screen == null && ToolAim.holdingTool() && RenderPolicy.allowToolRender()) {
                long t0 = System.nanoTime();
                renderRegionOverheadBadges(mc, pose, cam, buffers);
                ModPerfHud.addRenderNs(System.nanoTime() - t0);
            }
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !RenderPolicy.allowRender()) return;
        long t0 = System.nanoTime();
        try {

        if (combatActive() && ragdollPhysicsActive() && (!RAGDOLLS.isEmpty() || !PROXIES.isEmpty() || !SHARDS.isEmpty())) {
            ensureModels(mc);
            if (wideModel != null && slimModel != null) {
                float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
                Set<RenderType> usedTypes = new HashSet<>();

                for (Ragdoll r : RAGDOLLS) {
                    float shrink = shrinkScale(r.age, RAGDOLL_LIFETIME, partial);
                    if (shrink <= 0.01f) continue;
                    int color = 0xFF000000 | (r.appearance.tintColor() & 0x00FFFFFF);
                    int overlay = r.hurtFlash > 0 ? OverlayTexture.pack(0f, true) : OverlayTexture.NO_OVERLAY;
                    RenderType rt = RenderType.entityCutoutNoCull(r.appearance.texture());
                    usedTypes.add(rt);
                    VertexConsumer vertices = buffers.getBuffer(rt);
                    PlayerModel<?> model = r.appearance.slim() ? slimModel : wideModel;
                    renderRagdoll(mc.level, model, pose, vertices, buffers, cam, r, partial, shrink, overlay, color);
                }

                for (SeveredPart s : SHARDS) {
                    float shrink = shrinkScale(s.age, SHARD_LIFETIME, partial);
                    if (shrink <= 0.01f) continue;
                    int color = 0xFF000000 | (s.appearance.tintColor() & 0x00FFFFFF);
                    int overlay = s.hurtFlash > 0 ? OverlayTexture.pack(0f, true) : OverlayTexture.NO_OVERLAY;
                    RenderType rt = RenderType.entityCutoutNoCull(s.appearance.texture());
                    usedTypes.add(rt);
                    VertexConsumer vertices = buffers.getBuffer(rt);
                    PlayerModel<?> model = s.appearance.slim() ? slimModel : wideModel;
                    renderShard(mc.level, model, pose, vertices, cam, s, partial, shrink, overlay, color);
                }

                for (RenderType rt : usedTypes) buffers.endBatch(rt);

                if (!PROXIES.isEmpty()) {
                    EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
                    for (ProxyCorpse p : PROXIES) {
                        renderProxyCorpse(mc.level, dispatcher, pose, buffers, cam, p, partial);
                    }
                    buffers.endBatch();
                }
            }
        }
        if (WorldSystem.shadows) {
            float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            renderMountGroundShadows(mc, pose, buffers, pt);
        }
        if (combatActive()) renderMuzzleFlashes(mc, pose, cam, buffers);
        } finally {
            ModPerfHud.addRenderNs(System.nanoTime() - t0);
        }
    }

    /** Renders full horse/mount-sized vanilla ground shadows when shader packs are disabled; zero-cost skip under Iris shaders. */
    private static void renderMountGroundShadows(Minecraft mc, PoseStack pose, MultiBufferSource.BufferSource buffers, float partialTick) {
        if (mc.level == null || CrowdDynamicLights.isIrisShaderActive()
                || !Boolean.TRUE.equals(mc.options.entityShadows().get())) {
            return;
        }
        boolean[] drewAny = {false};
        CrowdNavigation.forEachMountedActiveActor(mc.level, (x, y, z, mount) -> {
            float mountShadowSize = (float) Math.clamp(TerrainHazards.mountRadius(mount, 0.35) * 4.4, 2.8, 5.2);
            RenderPolicy.groundShadow(mc, pose, buffers, x, y, z, mountShadowSize, partialTick);
            drewAny[0] = true;
        });
        if (drewAny[0]) RenderPolicy.finish(buffers);
    }

    private static void renderMuzzleFlashes(Minecraft mc, PoseStack pose, Vec3 cam, MultiBufferSource.BufferSource buffers) {
        if (MUZZLE_FLASHES.isEmpty()) return;
        long nowMs = System.currentTimeMillis();
        MUZZLE_FLASHES.removeIf(fx -> fx.expiresMs <= nowMs);
        if (MUZZLE_FLASHES.isEmpty()) return;
        var camRot = mc.getEntityRenderDispatcher().cameraOrientation();
        Set<RenderType> used = new HashSet<>();
        for (MuzzleFlashFx fx : MUZZLE_FLASHES) {
            RenderType rt = RenderType.entityTranslucent(fx.texture);
            used.add(rt);
            VertexConsumer vc = buffers.getBuffer(rt);
            pose.pushPose();
            pose.translate(fx.x - cam.x, fx.y - cam.y, fx.z - cam.z);
            pose.mulPose(camRot);
            pose.mulPose(Axis.ZP.rotationDegrees(fx.rotDeg));
            float half = Math.max(0.12f, fx.scale * 0.45f);
            PoseStack.Pose last = pose.last();
            Matrix4f mat = last.pose();
            vc.addVertex(mat, -half, -half, 0f).setColor(255, 255, 255, 230).setUv(0f, 1f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(last, 0f, 0f, 1f);
            vc.addVertex(mat, half, -half, 0f).setColor(255, 255, 255, 230).setUv(1f, 1f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(last, 0f, 0f, 1f);
            vc.addVertex(mat, half, half, 0f).setColor(255, 255, 255, 230).setUv(1f, 0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(last, 0f, 0f, 1f);
            vc.addVertex(mat, -half, half, 0f).setColor(255, 255, 255, 230).setUv(0f, 0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(last, 0f, 0f, 1f);
            pose.popPose();
        }
        for (RenderType rt : used) buffers.endBatch(rt);
    }

    private record OverheadLabel(Component line1, Component line2, Component line3, float halfW, int accent, Matrix4f pose) {}

    private static void renderRegionOverheadBadges(Minecraft mc, PoseStack pose, Vec3 cam, MultiBufferSource.BufferSource buffers) {
        String dim = mc.level.dimension().location().toString();
        String countdown = formatRespawnCountdown(mc.level);
        long nowMs = System.currentTimeMillis();
        var labels = new ArrayList<OverheadLabel>();
        for (CrowdData.Emitter row : CrowdData.EMITTERS) {
            if (row == null || !row.enabled || NodeGeometry.inverted(row) || NodeGeometry.openBoundary(row)
                    || InfoPoints.isPoint(row)) continue;
            if (row.dim != null && !row.dim.isBlank() && !dim.equals(row.dim)) continue;
            int total = WorldSystem.count(row);
            if (total <= 0) continue;

            double[] anchor = regionBoundsAnchor(mc, row);
            if (anchor == null) continue;
            // Distance to region bounds so large regions stay visible from any edge
            double nearX = Math.clamp(cam.x, anchor[3], anchor[4]);
            double nearZ = Math.clamp(cam.z, anchor[5], anchor[6]);
            double edgeDistSq = (cam.x - nearX) * (cam.x - nearX) + (cam.z - nearZ) * (cam.z - nearZ);
            if (edgeDistSq > 72.0 * 72.0) continue;

            Vec3 pos = new Vec3(anchor[0], anchor[1] + 2.80, anchor[2]);
            SablePlots.Frame frame = row.subLevel == null ? null : SablePlots.frame(mc.level, row, false);
            if (frame != null) pos = frame.toWorld(pos);

            long firstMs = FIRST_SEEN_MS.computeIfAbsent(row, ignored -> nowMs);
            long originMs = row.bornAt > 0 ? Math.min(nowMs, row.bornAt) : firstMs;
            String elapsedText = formatDuration(Math.max(0L, (nowMs - originMs) / 1000L));

            int dead = deadCount(row);
            int alive = Math.max(0, total - dead);
            int spawned = Math.min(alive, CrowdNavigation.spawnedCount(row));
            int accent = dead == 0 ? 0xFF86CFD6 : (alive > 0 ? 0xFFE7CF87 : 0xFFE79A90);

            String title = (row.id != null && !row.id.isBlank() ? row.id + " · " : "")
                    + Texts.tr("crowd.total_alive", alive, total);
            Component line1 = Component.literal(title).withStyle(ChatFormatting.BOLD);
            Component line2 = Component.literal(dead > 0
                    ? Texts.tr("crowd.badge_recover", countdown)
                    : Texts.tr("crowd.badge_recover_full", countdown));
            Component line3 = Component.literal(spawned < alive
                    ? Texts.tr("crowd.badge_spawning", spawned, alive, elapsedText)
                    : Texts.tr("crowd.badge_spawn_time", elapsedText, countdown));

            float halfW = Math.max(mc.font.width(line1), Math.max(mc.font.width(line2), mc.font.width(line3))) * 0.5f;
            double camDist = Math.sqrt(Math.max(4.0, cam.distanceToSqr(pos)));
            float scale = (float) Math.clamp(0.030 + 0.00105 * (camDist - 4.0), 0.030, 0.064);

            pose.pushPose();
            pose.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(scale, -scale, scale);
            Matrix4f labelPose = new Matrix4f(pose.last().pose());
            pose.popPose();
            labels.add(new OverheadLabel(line1, line2, line3, halfW, accent, labelPose));
        }
        if (labels.isEmpty()) return;

        // Shader-safe translucent pill quad (COLOR_WRITE, no depth-write pollution) + crisp NORMAL text
        RenderType quadLayer = RenderType.debugStructureQuads();
        VertexConsumer quadConsumer = buffers.getBuffer(quadLayer);
        for (OverheadLabel lbl : labels) {
            float hw = lbl.halfW() + 6.0f;
            quadConsumer.addVertex(lbl.pose(), -hw, -15f, -0.1f).setColor(lbl.accent());
            quadConsumer.addVertex(lbl.pose(), -hw, -13f, -0.1f).setColor(lbl.accent());
            quadConsumer.addVertex(lbl.pose(), hw, -13f, -0.1f).setColor(lbl.accent());
            quadConsumer.addVertex(lbl.pose(), hw, -15f, -0.1f).setColor(lbl.accent());

            quadConsumer.addVertex(lbl.pose(), -hw, -13f, -0.1f).setColor(0xEE182028);
            quadConsumer.addVertex(lbl.pose(), -hw, 20f, -0.1f).setColor(0xEE182028);
            quadConsumer.addVertex(lbl.pose(), hw, 20f, -0.1f).setColor(0xEE182028);
            quadConsumer.addVertex(lbl.pose(), hw, -13f, -0.1f).setColor(0xEE182028);
        }
        buffers.endBatch(quadLayer);

        for (OverheadLabel lbl : labels) {
            float x1 = -mc.font.width(lbl.line1()) * 0.5f;
            float x2 = -mc.font.width(lbl.line2()) * 0.5f;
            float x3 = -mc.font.width(lbl.line3()) * 0.5f;
            mc.font.drawInBatch(lbl.line1(), x1, -11f, 0xFFF2EEE6, true, lbl.pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            mc.font.drawInBatch(lbl.line2(), x2, -1f, lbl.accent(), true, lbl.pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            mc.font.drawInBatch(lbl.line3(), x3, 9f, 0xFFC8D3E3, true, lbl.pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        }
        buffers.endBatch();
    }

    private static double[] regionBoundsAnchor(Minecraft mc, CrowdData.Emitter row) {
        if (DiffuserData.isDiffuser(row) && row.a != null && row.a.length >= 3) {
            double r = Math.max(1.0, row.diffuserRadius);
            double cx = row.a[0], cy = row.a[1], cz = row.a[2];
            return new double[]{cx, cy, cz, cx - r, cx + r, cz - r, cz + r};
        }
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        List<double[]> pts = row.isLine() ? row.path : row.polygon;
        if (pts != null && !pts.isEmpty()) {
            for (double[] p : pts) {
                if (p == null || p.length < 3) continue;
                minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
                maxY = Math.max(maxY, p[1]);
                minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
            }
        }
        if (!Double.isFinite(minX)) {
            if (row.a == null || row.b == null || row.a.length < 3 || row.b.length < 3) return null;
            minX = Math.min(row.a[0], row.b[0]); maxX = Math.max(row.a[0], row.b[0]);
            maxY = Math.max(row.a[1], row.b[1]);
            minZ = Math.min(row.a[2], row.b[2]); maxZ = Math.max(row.a[2], row.b[2]);
        }
        double cx = (minX + maxX) * 0.5;
        double cz = (minZ + maxZ) * 0.5;
        double surfaceY = LayoutSurface.height(row, cx, cz);
        double topY = Double.isFinite(surfaceY) ? Math.max(maxY, surfaceY) : maxY;
        if (row.subLevel == null && mc.level != null) {
            int bx = (int) Math.floor(cx), bz = (int) Math.floor(cz);
            if (mc.level.hasChunkAt(new BlockPos(bx, (int) Math.floor(topY), bz))) {
                int hm = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                if (hm > topY && hm <= topY + 6.0) topY = hm;
            }
        }
        return new double[]{cx, topY, cz, minX, maxX, minZ, maxZ};
    }

    private static float shrinkScale(int age, int lifetime, float pt) {
        float rem = lifetime - (age + pt);
        if (rem >= SHRINK_TICKS) return 1.0f;
        if (rem <= 0.0f) return 0.0f;
        float u = rem / SHRINK_TICKS;
        return u * u * (3.0f - 2.0f * u);
    }

    private static void renderProxyCorpse(ClientLevel level, EntityRenderDispatcher dispatcher, PoseStack pose,
                                          MultiBufferSource buffers, Vec3 cam, ProxyCorpse p, float pt) {
        float shrink = shrinkScale(p.age, RAGDOLL_LIFETIME, pt);
        if (shrink <= 0.01f) return;
        float sc = p.scale * shrink;
        float x = p.px + (p.x - p.px) * pt;
        float y = p.py + (p.y - p.py) * pt;
        float z = p.pz + (p.z - p.pz) * pt;
        float pitch = p.prevFallPitch + (p.fallPitch - p.prevFallPitch) * pt;
        float roll = p.prevFallRoll + (p.fallRoll - p.prevFallRoll) * pt;
        int light = LevelRenderer.getLightColor(level, BlockPos.containing(x, y + 0.35f, z));
        Entity e = p.entity;

        LivingEntity living = e instanceof LivingEntity le ? le : null;
        AbstractHorse horse = e instanceof AbstractHorse h ? h : null;
        Boat boat = e instanceof Boat b ? b : null;
        AbstractMinecart cart = e instanceof AbstractMinecart c ? c : null;
        int prevTickCount = e.tickCount;
        float prevYRot = e.getYRot(), prevYRotO = e.yRotO, prevXRot = e.getXRot(), prevXRotO = e.xRotO;
        float prevBody = 0, prevBodyO = 0, prevHead = 0, prevHeadO = 0;
        float prevWalkSpeedOld = 0f, prevWalkSpeed = 0f, prevWalkPos = 0f;
        float prevAtk = 0f, prevAtkO = 0f;
        boolean prevSwinging = false;
        int prevSwingTime = 0;
        int prevHurt = 0;
        int prevHurtDur = 0;
        int prevHorseTail = 0;
        float prevEat = 0f, prevEatO = 0f, prevStand = 0f, prevStandO = 0f, prevMouth = 0f, prevMouthO = 0f;
        int prevVehHurt = 0, prevVehDir = 1;
        boolean prevOnGround = e.onGround();
        Pose prevPose = e.getPose();
        boolean shifted = e.isShiftKeyDown();
        if (shifted) e.setShiftKeyDown(false);
        e.tickCount = 0;
        if (living != null) {
            prevBody = living.yBodyRot; prevBodyO = living.yBodyRotO;
            prevHead = living.yHeadRot; prevHeadO = living.yHeadRotO;
            prevHurt = living.hurtTime;
            prevHurtDur = living.hurtDuration;
            prevAtk = living.attackAnim; prevAtkO = living.oAttackAnim;
            prevSwinging = living.swinging; prevSwingTime = living.swingTime;
            prevWalkSpeedOld = getFloatField(WALK_SPEED_OLD, living.walkAnimation);
            prevWalkSpeed = getFloatField(WALK_SPEED, living.walkAnimation);
            prevWalkPos = getFloatField(WALK_POSITION, living.walkAnimation);
            living.yBodyRot = living.yBodyRotO = 0f;
            living.yHeadRot = living.yHeadRotO = 0f;
            living.hurtTime = p.hurtFlash > 0 ? 7 : 0;
            if (p.hurtFlash > 0) living.hurtDuration = 10;
            living.attackAnim = living.oAttackAnim = 0f;
            living.swinging = false;
            living.swingTime = 0;
            freezeWalkAnimation(living.walkAnimation);
            if (horse != null) {
                prevHorseTail = horse.tailCounter;
                prevEat = getFloatField(HORSE_EAT, horse);
                prevEatO = getFloatField(HORSE_EAT_O, horse);
                prevStand = getFloatField(HORSE_STAND, horse);
                prevStandO = getFloatField(HORSE_STAND_O, horse);
                prevMouth = getFloatField(HORSE_MOUTH, horse);
                prevMouthO = getFloatField(HORSE_MOUTH_O, horse);
                horse.tailCounter = 0;
                setFloatField(HORSE_EAT, horse, 0f);
                setFloatField(HORSE_EAT_O, horse, 0f);
                setFloatField(HORSE_STAND, horse, 0f);
                setFloatField(HORSE_STAND_O, horse, 0f);
                setFloatField(HORSE_MOUTH, horse, 0f);
                setFloatField(HORSE_MOUTH_O, horse, 0f);
            }
        } else if (boat != null) {
            prevVehHurt = boat.getHurtTime();
            prevVehDir = boat.getHurtDir();
            boat.setHurtTime(p.hurtFlash > 0 ? 7 : 0);
            if (p.hurtFlash > 0) boat.setHurtDir((p.age & 1) == 0 ? 1 : -1);
        } else if (cart != null) {
            prevVehHurt = cart.getHurtTime();
            prevVehDir = cart.getHurtDir();
            cart.setHurtTime(p.hurtFlash > 0 ? 7 : 0);
            if (p.hurtFlash > 0) cart.setHurtDir((p.age & 1) == 0 ? 1 : -1);
        }
        e.setYRot(0f); e.yRotO = 0f;
        e.setXRot(0f); e.xRotO = 0f;
        e.setOnGround(true);
        e.setPose(Pose.STANDING);

        pose.pushPose();
        try {
            double yLift = p.isMount
                    ? 0.36 * p.radius * sc * Math.min(1.0, Math.abs(roll) / (Math.PI * 0.5))
                    : 0.16 * sc * (pitch / (Math.PI * 0.5));
            pose.translate(x - cam.x, y - cam.y + yLift, z - cam.z);
            pose.mulPose(Axis.YP.rotation(p.isMount ? p.yaw : p.fallYaw));
            if (Math.abs(pitch) > 1e-4f) pose.mulPose(Axis.XP.rotation(pitch));
            if (Math.abs(roll) > 1e-4f) pose.mulPose(Axis.ZP.rotation(roll));
            if (Math.abs(sc - 1f) > 1e-4f) pose.scale(sc, sc, sc);
            // Pass 0f partialTick so dead corpses stay completely still (zero leg/tail/head twitching)
            if (p.isMount) {
                RenderPolicy.render(dispatcher, e, 0, 0, 0, 0f, 0f, pose, buffers, light);
            } else {
                CrowdEquipmentRender.corpse(living, p.equipment,
                        () -> RenderPolicy.render(dispatcher, e, 0, 0, 0, 0f, 0f, pose, buffers, light));
            }
        } finally {
            pose.popPose();
            e.tickCount = prevTickCount;
            e.setYRot(prevYRot); e.yRotO = prevYRotO;
            e.setXRot(prevXRot); e.xRotO = prevXRotO;
            e.setOnGround(prevOnGround);
            e.setPose(prevPose);
            if (shifted) e.setShiftKeyDown(true);
            if (living != null) {
                living.yBodyRot = prevBody; living.yBodyRotO = prevBodyO;
                living.yHeadRot = prevHead; living.yHeadRotO = prevHeadO;
                living.hurtTime = prevHurt;
                living.hurtDuration = prevHurtDur;
                living.attackAnim = prevAtk; living.oAttackAnim = prevAtkO;
                living.swinging = prevSwinging; living.swingTime = prevSwingTime;
                setFloatField(WALK_SPEED_OLD, living.walkAnimation, prevWalkSpeedOld);
                setFloatField(WALK_SPEED, living.walkAnimation, prevWalkSpeed);
                setFloatField(WALK_POSITION, living.walkAnimation, prevWalkPos);
                if (horse != null) {
                    horse.tailCounter = prevHorseTail;
                    setFloatField(HORSE_EAT, horse, prevEat);
                    setFloatField(HORSE_EAT_O, horse, prevEatO);
                    setFloatField(HORSE_STAND, horse, prevStand);
                    setFloatField(HORSE_STAND_O, horse, prevStandO);
                    setFloatField(HORSE_MOUTH, horse, prevMouth);
                    setFloatField(HORSE_MOUTH_O, horse, prevMouthO);
                }
            } else if (boat != null) {
                boat.setHurtTime(prevVehHurt);
                boat.setHurtDir(prevVehDir);
            } else if (cart != null) {
                cart.setHurtTime(prevVehHurt);
                cart.setHurtDir(prevVehDir);
            }
        }
    }

    private static void renderRagdoll(ClientLevel level, PlayerModel<?> model, PoseStack pose,
                                      VertexConsumer vertices, MultiBufferSource buffers, Vec3 cam, Ragdoll r, float pt, float shrink, int overlay, int color) {
        Vector3f pelvis = interp(r, N_PELVIS, pt);
        Vector3f chest = interp(r, N_CHEST, pt);
        Vector3f head = interp(r, N_HEAD, pt);
        Vector3f lHand = interp(r, N_LHAND, pt);
        Vector3f rHand = interp(r, N_RHAND, pt);
        Vector3f lFoot = interp(r, N_LFOOT, pt);
        Vector3f rFoot = interp(r, N_RFOOT, pt);

        int light = LevelRenderer.getLightColor(level, BlockPos.containing(chest.x, chest.y, chest.z));
        Vector3f spineUp = new Vector3f(chest).sub(pelvis);
        if (spineUp.lengthSquared() < 1e-6f) spineUp.set(0, 1, 0);
        else spineUp.normalize();

        Vector3f fwd = new Vector3f(r.faceFwd);
        Vector3f right = new Vector3f(spineUp).cross(fwd);
        if (right.lengthSquared() < 1e-4f) {
            right.set(1, 0, 0).cross(spineUp);
            if (right.lengthSquared() < 1e-4f) right.set(0, 0, 1).cross(spineUp);
        }
        right.normalize();
        fwd.set(right).cross(spineUp).normalize();
        r.faceFwd.lerp(fwd, 0.25f).normalize();

        Vector3f leftDir = new Vector3f(right).negate();
        float fullS = r.scale;
        Vector3f lShoulderRef = new Vector3f(chest).fma(0.32f * fullS, leftDir);
        Vector3f rShoulderRef = new Vector3f(chest).fma(-0.32f * fullS, leftDir);
        Vector3f lHipRef = new Vector3f(pelvis).fma(0.12f * fullS, leftDir);
        Vector3f rHipRef = new Vector3f(pelvis).fma(-0.12f * fullS, leftDir);

        float s = fullS * shrink;
        Vector3f torsoPos = new Vector3f(pelvis).lerp(chest, shrink);
        Vector3f lShoulder = new Vector3f(torsoPos).fma(0.32f * s, leftDir);
        Vector3f rShoulder = new Vector3f(torsoPos).fma(-0.32f * s, leftDir);
        Vector3f lHip = new Vector3f(pelvis).fma(0.12f * s, leftDir);
        Vector3f rHip = new Vector3f(pelvis).fma(-0.12f * s, leftDir);

        hideAllParts(model);
        Vector3f origin = WorldSystem.showEquipment && r.equipment != null ? torsoPos : null;
        boolean lay = r.appearance.layered();
        if ((r.attachedMask & BIT_TORSO) != 0) {
            renderOrientedLimb(origin,model.body, lay ? model.jacket : null, pose, vertices, cam,
                    torsoPos, spineUp, fwd, s, light, overlay, color);
        }
        if ((r.attachedMask & BIT_HEAD) != 0) {
            Vector3f headUp = new Vector3f(head).sub(chest);
            if (headUp.lengthSquared() < 1e-5f) headUp.set(spineUp);
            else headUp.normalize();
            renderOrientedLimb(origin,model.head, lay ? model.hat : null, pose, vertices, cam,
                    torsoPos, headUp, fwd, s, light, overlay, color);
        }
        if ((r.attachedMask & BIT_LARM) != 0) {
            Vector3f armUp = new Vector3f(lShoulderRef).sub(lHand);
            if (armUp.lengthSquared() < 1e-5f) armUp.set(spineUp);
            else armUp.normalize();
            renderOrientedLimb(origin,model.leftArm, lay ? model.leftSleeve : null, pose, vertices, cam,
                    lShoulder, armUp, fwd, s, light, overlay, color);
        }
        if ((r.attachedMask & BIT_RARM) != 0) {
            Vector3f armUp = new Vector3f(rShoulderRef).sub(rHand);
            if (armUp.lengthSquared() < 1e-5f) armUp.set(spineUp);
            else armUp.normalize();
            renderOrientedLimb(origin,model.rightArm, lay ? model.rightSleeve : null, pose, vertices, cam,
                    rShoulder, armUp, fwd, s, light, overlay, color);
        }
        if ((r.attachedMask & BIT_LLEG) != 0) {
            Vector3f legUp = new Vector3f(lHipRef).sub(lFoot);
            if (legUp.lengthSquared() < 1e-5f) legUp.set(spineUp);
            else legUp.normalize();
            renderOrientedLimb(origin,model.leftLeg, lay ? model.leftPants : null, pose, vertices, cam,
                    lHip, legUp, fwd, s, light, overlay, color);
        }
        if ((r.attachedMask & BIT_RLEG) != 0) {
            Vector3f legUp = new Vector3f(rHipRef).sub(rFoot);
            if (legUp.lengthSquared() < 1e-5f) legUp.set(spineUp);
            else legUp.normalize();
            renderOrientedLimb(origin,model.rightLeg, lay ? model.rightPants : null, pose, vertices, cam,
                    rHip, legUp, fwd, s, light, overlay, color);
        }
        if (origin != null && s > 1e-5f) {
            pose.pushPose();
            try {
                pose.translate(origin.x-cam.x,origin.y-cam.y,origin.z-cam.z);
                pose.scale(s,s,s);
                // Armor layers copy the parent bones but override part visibility.
                // Hide missing bones on the armor model as well.
                if (r.attachedMask != ALL_PARTS) {
                    for (ModelPart bone : new ModelPart[]{model.head,model.body,model.leftArm,model.rightArm,model.leftLeg,model.rightLeg})
                        if (!bone.visible) {
                            bone.setPos(0,0,0);
                            bone.xScale = bone.yScale = bone.zScale = .0001f;
                        }
                }
                model.hat.copyFrom(model.head);
                CrowdEquipmentRender.fallen(model,pose,buffers,light,r.equipment);
            } finally {
                if (r.attachedMask != ALL_PARTS) {
                    for (ModelPart bone : new ModelPart[]{model.head,model.hat,model.body,model.leftArm,model.rightArm,model.leftLeg,model.rightLeg})
                        bone.xScale = bone.yScale = bone.zScale = 1;
                }
                hideAllParts(model);
                pose.popPose();
            }
        }
    }

    private static void renderOrientedLimb(Vector3f origin, ModelPart part, ModelPart layer, PoseStack pose, VertexConsumer vertices,
                                           Vec3 cam, Vector3f pivotWorld, Vector3f upWorld, Vector3f fwdRef,
                                           float scale, int light, int overlay, int color) {
        Vector3f boneY = new Vector3f(upWorld).normalize();
        Vector3f fwdZ = new Vector3f(fwdRef).negate();
        fwdZ.fma(-fwdZ.dot(boneY), boneY);
        if (fwdZ.lengthSquared() < 1e-5f) {
            fwdZ.set(0, 0, 1);
            fwdZ.fma(-fwdZ.dot(boneY), boneY);
            if (fwdZ.lengthSquared() < 1e-5f) fwdZ.set(1, 0, 0).fma(-boneY.x, boneY);
        }
        fwdZ.normalize();
        Vector3f sideX = new Vector3f(boneY).cross(fwdZ).normalize();
        fwdZ.set(sideX).cross(boneY).normalize();

        Matrix3f basis = new Matrix3f(
                sideX.x, sideX.y, sideX.z,
                boneY.x, boneY.y, boneY.z,
                fwdZ.x, fwdZ.y, fwdZ.z);
        Quaternionf q = new Quaternionf().setFromNormalized(basis);

        pose.pushPose();
        pose.translate(pivotWorld.x - cam.x, pivotWorld.y - cam.y, pivotWorld.z - cam.z);
        pose.mulPose(q);
        pose.scale(-scale, -scale, scale);

        part.visible = true;
        part.setPos(0, 0, 0);
        part.xRot = part.yRot = part.zRot = 0;
        part.render(pose, vertices, light, overlay, color);
        if (layer != null) {
            layer.visible = true;
            layer.copyFrom(part);
            layer.render(pose, vertices, light, overlay, color);
            layer.visible = false;
        }
        part.visible = origin != null;
        pose.popPose();
        if (origin != null && scale > 1e-5f) {
            // Convert the exact skin transform to player-model units for one equipment pass.
            float factor = 16 / scale;
            part.setPos((pivotWorld.x-origin.x)*factor,(pivotWorld.y-origin.y)*factor,(pivotWorld.z-origin.z)*factor);
            Vector3f angles = q.rotateZ((float)Math.PI).getEulerAnglesZYX(new Vector3f());
            part.setRotation(angles.x,angles.y,angles.z);
        }
    }

    private static void renderShard(ClientLevel level, PlayerModel<?> model, PoseStack pose, VertexConsumer vertices,
                                    Vec3 cam, SeveredPart s, float pt, float shrink, int overlay, int color) {
        float x = s.px + (s.x - s.px) * pt;
        float y = s.py + (s.y - s.py) * pt;
        float z = s.pz + (s.z - s.pz) * pt;
        float rx = s.prx + (s.rx - s.prx) * pt;
        float ry = s.pry + (s.ry - s.pry) * pt;
        float rz = s.prz + (s.rz - s.prz) * pt;
        int light = LevelRenderer.getLightColor(level, BlockPos.containing(x, y, z));

        hideAllParts(model);
        ModelPart part = switch (s.type) {
            case HEAD -> model.head;
            case TORSO -> model.body;
            case LEFT_ARM -> model.leftArm;
            case RIGHT_ARM -> model.rightArm;
            case LEFT_LEG -> model.leftLeg;
            case RIGHT_LEG -> model.rightLeg;
        };
        ModelPart layer = !s.appearance.layered() ? null : switch (s.type) {
            case HEAD -> model.hat;
            case TORSO -> model.jacket;
            case LEFT_ARM -> model.leftSleeve;
            case RIGHT_ARM -> model.rightSleeve;
            case LEFT_LEG -> model.leftPants;
            case RIGHT_LEG -> model.rightPants;
        };

        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(Axis.YP.rotation(ry));
        pose.mulPose(Axis.XP.rotation(rx));
        pose.mulPose(Axis.ZP.rotation(rz));
        float sc = s.scale * shrink;
        pose.scale(-sc, -sc, sc);

        part.visible = true;
        part.setPos(0, s.type.centerOffsetPx, 0);
        part.xRot = part.yRot = part.zRot = 0;
        part.render(pose, vertices, light, overlay, color);
        if (layer != null) {
            layer.visible = true;
            layer.copyFrom(part);
            layer.render(pose, vertices, light, overlay, color);
            layer.visible = false;
        }
        part.visible = false;
        pose.popPose();
    }

    private static Vector3f interp(Ragdoll r, int i, float pt) {
        return new Vector3f(
                r.px[i] + (r.x[i] - r.px[i]) * pt,
                r.py[i] + (r.y[i] - r.py[i]) * pt,
                r.pz[i] + (r.z[i] - r.pz[i]) * pt);
    }

    private static void hideAllParts(PlayerModel<?> m) {
        m.head.visible = m.hat.visible = m.body.visible = m.jacket.visible
                = m.leftArm.visible = m.leftSleeve.visible = m.rightArm.visible = m.rightSleeve.visible
                = m.leftLeg.visible = m.leftPants.visible = m.rightLeg.visible = m.rightPants.visible = false;
    }

    private static void ensureModels(Minecraft mc) {
        if (wideModel == null) {
            wideModel = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
            wideModel.young = false;
        }
        if (slimModel == null) {
            slimModel = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            slimModel.young = false;
        }
    }

    // ---- Realistic Cruelty Optional Integration (Zero compile dependency) ----

    private static void installBloodHooks() {
        if (!ModList.get().isLoaded("realisticcruelty")) {
            bloodApi = null;
            return;
        }
        try {
            bloodApi = BloodApi.load();
            Bustling.LOGGER.info("[Bustling] Realistic Cruelty blood integration enabled");
        } catch (ReflectiveOperationException | LinkageError err) {
            Bustling.LOGGER.warn("Optional Realistic Cruelty blood integration unavailable", err);
            bloodApi = null;
        }
    }

    private record BloodApi(Method particleGore, Method getHitInfo,
                            Object hitGeneral, Object hitMelee, Object hitProjectile, Object hitExplosion,
                            Object defaultColorSpec, Method colorSpecGet) {
        static BloodApi load() throws ReflectiveOperationException {
            Class<?> particleHandler = Class.forName("com.xm666.realisticcruelty.handler.ParticleHandler");
            Class<?> hitInfo = Class.forName("com.xm666.realisticcruelty.network.HitInfo");
            Class<?> hitType = Class.forName("com.xm666.realisticcruelty.network.HitType");
            Class<?> cfg = Class.forName("com.xm666.realisticcruelty.Config");
            Method mGore = particleHandler.getMethod("gore", hitInfo, float.class, int.class, Item.class);
            Method mGetInfo = hitType.getMethod("getHitInfo", AABB.class, Vec3.class, Vec3.class);
            Object gen = hitType.getField("GENERAL").get(null);
            Object melee = hitType.getField("MELEE").get(null);
            Object proj = hitType.getField("PROJECTILE").get(null);
            Object exp = hitType.getField("EXPLOSION").get(null);
            Object colorSpec = cfg.getField("GORE_COLOR_DEFAULT").get(null);
            Method mGet = colorSpec != null ? colorSpec.getClass().getMethod("get") : null;
            return new BloodApi(mGore, mGetInfo, gen, melee, proj, exp, colorSpec, mGet);
        }

        int goreColor() {
            try {
                if (defaultColorSpec != null && colorSpecGet != null) {
                    Object v = colorSpecGet.invoke(defaultColorSpec);
                    if (v instanceof Number n) return n.intValue();
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
            return 0xFFBB0000;
        }
    }

    // ---- TaCZ Bullet & Event Integration (Zero compile dependency) ----

    private static void installTaczHooks() {
        if (!ModList.get().isLoaded("tacz")) return;
        try {
            taczApi = TaczApi.load();
            addReflectListener(taczApi.gunFireEvent, CrowdRagdolls::onTaczGunFire);
            addReflectListener(taczApi.ammoHitBlockEvent, CrowdRagdolls::onTaczAmmoHitBlock);
            Bustling.LOGGER.info("[Bustling] TaCZ ragdoll & dismemberment hooks enabled");
        } catch (ReflectiveOperationException | LinkageError err) {
            Bustling.LOGGER.warn("Optional TaCZ bullet ragdoll hooks unavailable", err);
            taczApi = null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends net.neoforged.bus.api.Event> void addReflectListener(Class<?> eventClass, Consumer<Object> listener) {
        NeoForge.EVENT_BUS.addListener((Class<T>) eventClass, (Consumer<T>) (Consumer<?>) listener);
    }

    private static void onTaczGunFire(Object event) {
        if (!combatActive() || WorldSystem.isCompatDisabled("tacz") || taczApi == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        try {
            Object side = taczApi.gunFireSide.invoke(event);
            if (!(side instanceof LogicalSide ls) || !ls.isClient()) return;
            Object shooter = taczApi.gunFireShooter.invoke(event);
            if (shooter != mc.player) return;
            Vec3 eye = mc.player.getEyePosition();
            Vec3 dir = mc.player.getViewVector(1f).normalize();
            PENDING_SHOTS.addLast(new PendingShot(eye, dir, mc.level.getGameTime()));
            while (PENDING_SHOTS.size() > 16) PENDING_SHOTS.removeFirst();
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    private static void onTaczAmmoHitBlock(Object event) {
        if (!combatActive() || WorldSystem.isCompatDisabled("tacz") || taczApi == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        try {
            Object levelObj = taczApi.hitBlockLevel.invoke(event);
            if (levelObj != mc.level) return;
            Object ammo = taczApi.hitBlockAmmo.invoke(event);
            Object hitRes = taczApi.hitBlockResult.invoke(event);
            if (!(ammo instanceof Entity bullet) || !(hitRes instanceof BlockHitResult bhr)
                    || !localProjectile(mc, bullet) || TaczEquipment.isVisualBullet(bullet)) return;
            Vec3 end = bhr.getLocation();
            BulletTrace trace = BULLETS.get(bullet.getId());
            Vec3 prev = trace != null ? trace.pos() : new Vec3(bullet.xo, bullet.yo, bullet.zo);
            Set<Object> hits = trace != null ? trace.hitTargets() : new HashSet<>();
            if (trace == null) {
                if (bullet.xo == 0 && bullet.yo == 0 && bullet.zo == 0) prev = bullet.position();
                firstSegment(mc,bullet,prev,end,hits);
            }
            sweepBulletSegment(mc, bullet, prev, end, hits);
            if (taczApi.bulletExplosion.getBoolean(bullet)) {
                float rad = taczApi.bulletExplosionRadius.getFloat(bullet);
                float dmg = taczApi.bulletExplosionDamage.getFloat(bullet);
                explodeAt(mc, end, Math.max(2.5f, rad), Math.max(12f, dmg));
            }
            BULLETS.remove(bullet.getId());
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    // Never submit another player's projectile under the observing client's identity.
    private static boolean localProjectile(Minecraft mc, Entity e) {
        return mc.player != null && e instanceof net.minecraft.world.entity.projectile.Projectile p
                && p.getOwner() == mc.player;
    }

    private static void sweepTaczBullets(Minecraft mc) {
        if (taczApi == null) return;
        Set<Integer> liveIds = new HashSet<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!taczApi.bulletClass.isInstance(entity) || !entity.isAlive() || !localProjectile(mc, entity)
                    || TaczEquipment.isVisualBullet(entity)) continue;
            int id = entity.getId();
            liveIds.add(id);
            Vec3 curr = entity.position();
            BulletTrace existing = BULLETS.get(id);
            Vec3 prev;
            Set<Object> hits;
            if (existing == null) {
                Vec3 start = entity.xo == 0 && entity.yo == 0 && entity.zo == 0
                        ? curr.subtract(entity.getDeltaMovement()) : new Vec3(entity.xo, entity.yo, entity.zo);
                prev = start.distanceToSqr(curr) > 0.01 ? start : curr.subtract(entity.getDeltaMovement());
                hits = new HashSet<>();
                firstSegment(mc,entity,prev,curr,hits);
            } else {
                prev = existing.pos();
                hits = existing.hitTargets();
            }
            if (curr.distanceToSqr(prev) > 1e-5) {
                sweepBulletSegment(mc, entity, prev, curr, hits);
            }
            BULLETS.put(id, new BulletTrace(curr, existing == null ? 0 : existing.seenTicks() + 1, hits));
        }
        BULLETS.keySet().removeIf(id -> !liveIds.contains(id));
    }

    // A local entity may first appear several ticks after its event. Match only its own
    // pending contact, preserving the rest of the queue and the initial unobserved segment.
    private static void firstSegment(Minecraft mc, Entity entity, Vec3 previous, Vec3 current, Set<Object> hits) {
        long now = mc.level.getGameTime();
        for (var it = PENDING_SHOTS.iterator(); it.hasNext();) {
            var pending = it.next();
            long age = now - pending.gameTime;
            if (age < 0 || age > 10) continue;
            Vec3 delta = current.subtract(pending.eye);
            if (delta.lengthSqr() > 1 && delta.normalize().dot(pending.dir) < .95) continue;
            it.remove();
            if (pending.resolved) hits.add(ALREADY_RESOLVED);
            if (previous.distanceToSqr(pending.eye) > .25 && !pending.resolved)
                sweepBulletSegment(mc,entity,pending.eye,previous,hits);
            return;
        }
    }

    private static void flushPendingShots(Minecraft mc) {
        long now = mc.level.getGameTime();
        for (var it = PENDING_SHOTS.iterator(); it.hasNext();) {
            PendingShot shot = it.next();
            long age = now - shot.gameTime;
            if (age < 0 || age > 10) { it.remove(); continue; }
            if (shot.checked || age < 3) continue;
            shot.checked = true;
            double range = Math.min(WorldSystem.visibleRadius, WorldSystem.serverComputeActive
                    ? WorldSystem.MAX_ACTIVE_RADIUS : WorldSystem.activeRadius);
            Vec3 end = shot.eye.add(shot.dir.scale(Math.max(8, range)));
            BlockHitResult blockHit = mc.level.clip(new ClipContext(shot.eye,end,
                    ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
            if (blockHit.getType() != HitResult.Type.MISS) end = blockHit.getLocation();
            // Respect real entities in front of virtual pedestrians as well as solid blocks.
            var query = new AABB(shot.eye,end).inflate(.15);
            for (Entity e : mc.level.getEntities(mc.player,query,e -> e.isPickable() && !e.isSpectator())) {
                var intersection = e.getBoundingBox().clip(shot.eye,end);
                if (intersection.isPresent()) end = intersection.get();
            }
            HitCandidate hit = findClosestHit(mc.level,shot.eye,end,.08);
            if (hit == null) continue;
            shot.resolved = true;
            double damage = hit.part() == PartType.HEAD ? 18.0 : 12.0;
            applyImpact(mc,hit,shot.eye,shot.dir,damage,1.0,true,false,BloodKind.PROJECTILE);
        }
    }

    private static void sweepBulletSegment(Minecraft mc, Entity bullet, Vec3 prev, Vec3 curr, Set<Object> hitTargets) {
        if (hitTargets.contains(ALREADY_RESOLVED)) return;
        Vec3 end = curr;
        BlockHitResult blockHit = mc.level.clip(new ClipContext(prev, curr,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bullet));
        if (blockHit.getType() != HitResult.Type.MISS) end = blockHit.getLocation();

        HitCandidate hit = findClosestHit(mc.level, prev, end, 0.12);
        if (hit == null) return;
        Object key = hit.ragdoll() != null ? hit.ragdoll()
                : hit.proxy() != null ? hit.proxy()
                : (hit.actor().emitter().id + "#" + hit.actor().index());
        if (!hitTargets.add(key)) return;

        float damage = 12.0f;
        float kb = 0.8f;
        float headMult = 1.5f;
        boolean explosive = false;
        float expRadius = 0f;
        float expDamage = 0f;
        try {
            Object dmgVal = taczApi.bulletGetDamage.invoke(bullet, hit.hitPos());
            if (dmgVal instanceof Number n) damage = n.floatValue();
            kb = taczApi.bulletKnockback.getFloat(bullet);
            headMult = taczApi.bulletHeadShot.getFloat(bullet);
            explosive = taczApi.bulletExplosion.getBoolean(bullet);
            expRadius = taczApi.bulletExplosionRadius.getFloat(bullet);
            expDamage = taczApi.bulletExplosionDamage.getFloat(bullet);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}

        if (hit.part() == PartType.HEAD) damage *= Math.max(1.2f, headMult);
        Vec3 dir = curr.subtract(prev);
        if (dir.lengthSqr() < 1e-6) dir = bullet.getDeltaMovement();
        if (dir.lengthSqr() < 1e-6) dir = new Vec3(0, 0, 1);
        dir = dir.normalize();

        applyImpact(mc, hit, prev, dir, damage, kb, true, explosive, BloodKind.PROJECTILE);

        if (explosive && expRadius > 0.2f) {
            explodeAt(mc, hit.hitPos(), Math.max(2.5f, expRadius), Math.max(damage, expDamage));
        }
    }

    private record TaczApi(Class<?> bulletClass, Class<?> gunFireEvent, Class<?> ammoHitBlockEvent,
                           Method gunFireShooter, Method gunFireSide,
                           Method hitBlockLevel, Method hitBlockResult, Method hitBlockAmmo,
                           Method bulletGetDamage, Field bulletKnockback, Field bulletExplosion,
                           Field bulletExplosionRadius, Field bulletExplosionDamage, Field bulletHeadShot) {
        static TaczApi load() throws ReflectiveOperationException {
            Class<?> bullet = Class.forName("com.tacz.guns.entity.EntityKineticBullet");
            Class<?> fireEvt = Class.forName("com.tacz.guns.api.event.common.GunFireEvent");
            Class<?> blockEvt = Class.forName("com.tacz.guns.api.event.server.AmmoHitBlockEvent");
            Field fKb = bullet.getDeclaredField("knockback"); fKb.setAccessible(true);
            Field fExp = bullet.getDeclaredField("explosion"); fExp.setAccessible(true);
            Field fExpR = bullet.getDeclaredField("explosionRadius"); fExpR.setAccessible(true);
            Field fExpD = bullet.getDeclaredField("explosionDamage"); fExpD.setAccessible(true);
            Field fHs = bullet.getDeclaredField("headShot"); fHs.setAccessible(true);
            return new TaczApi(
                    bullet, fireEvt, blockEvt,
                    fireEvt.getMethod("getShooter"), fireEvt.getMethod("getLogicalSide"),
                    blockEvt.getMethod("getLevel"), blockEvt.getMethod("getHitResult"), blockEvt.getMethod("getAmmo"),
                    bullet.getMethod("getDamage", Vec3.class),
                    fKb, fExp, fExpR, fExpD, fHs);
        }
    }
}
