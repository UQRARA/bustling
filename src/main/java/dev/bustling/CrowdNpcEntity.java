package dev.bustling;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;

/**
 * Standard living entity body for crowd walkers when ragdoll/combat mode is active.
 * Provides 20 HP (10 hearts), vanilla hitboxes/iFrames, hostile mob targeting,
 * formation squad retaliation against players/mobs, and non-formation panic scattering.
 */
public final class CrowdNpcEntity extends PathfinderMob {
    private static final EntityDataAccessor<String> DATA_DIM = SynchedEntityData.defineId(
            CrowdNpcEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_EMITTER_ID = SynchedEntityData.defineId(
            CrowdNpcEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_ACTOR_INDEX = SynchedEntityData.defineId(
            CrowdNpcEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_FORMATION = SynchedEntityData.defineId(
            CrowdNpcEntity.class, EntityDataSerializers.BOOLEAN);

    private Vec3 panicFromPos;
    private long panicUntilTick = Long.MIN_VALUE;
    private double anchorX, anchorY, anchorZ, anchorRadius = 16.0;
    private boolean hasAnchor;

    public CrowdNpcEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.xpReward = 0;
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.30)
                .add(Attributes.ATTACK_DAMAGE, 3.5)
                .add(Attributes.FOLLOW_RANGE, 28.0);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_DIM, "minecraft:overworld");
        this.entityData.define(DATA_EMITTER_ID, "");
        this.entityData.define(DATA_ACTOR_INDEX, -1);
        this.entityData.define(DATA_FORMATION, false);
    }

    public void bindActor(String dim, String emitterId, int actorIndex, boolean formation,
                          double ax, double ay, double az, double radius) {
        this.entityData.set(DATA_DIM, dim == null ? "minecraft:overworld" : dim);
        this.entityData.set(DATA_EMITTER_ID, emitterId == null ? "" : emitterId);
        this.entityData.set(DATA_ACTOR_INDEX, actorIndex);
        this.entityData.set(DATA_FORMATION, formation);
        this.anchorX = ax;
        this.anchorY = ay;
        this.anchorZ = az;
        this.anchorRadius = Math.max(4.0, radius);
        this.hasAnchor = true;
    }

    public String emitterDim() { return this.entityData.get(DATA_DIM); }
    public String emitterId() { return this.entityData.get(DATA_EMITTER_ID); }
    public int actorIndex() { return this.entityData.get(DATA_ACTOR_INDEX); }
    public boolean isFormation() { return this.entityData.get(DATA_FORMATION); }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new PanicScatterGoal(this, 1.50));
        this.goalSelector.addGoal(2, new FormationMeleeGoal(this, 1.42));
        this.goalSelector.addGoal(4, new ReturnAnchorGoal(this, 1.0));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.90));

        this.targetSelector.addGoal(1, new FormationHurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new FormationMonsterTargetGoal(this));
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean result = super.hurt(source, amount);
        if (!this.level().isClientSide && result && this.isAlive()) {
            Vec3 dangerPos = source.getSourcePosition();
            if (dangerPos == null && source.getEntity() != null) {
                dangerPos = source.getEntity().position();
            }
            if (!isFormation() && dangerPos != null) {
                triggerPanicScatter(dangerPos);
                // Nearby non-formation walkers panic and scatter away too
                for (CrowdNpcEntity peer : this.level().getEntitiesOfClass(CrowdNpcEntity.class,
                        this.getBoundingBox().inflate(11.0, 4.0, 11.0))) {
                    if (peer != this && peer.isAlive() && !peer.isFormation()) {
                        peer.triggerPanicScatter(dangerPos);
                    }
                }
            } else if (isFormation() && source.getEntity() instanceof LivingEntity attacker && !(attacker instanceof CrowdNpcEntity)) {
                this.setTarget(attacker);
                alertFormationPeers(attacker);
            }
        }
        return result;
    }

    public void triggerPanicScatter(Vec3 dangerPos) {
        this.panicFromPos = dangerPos;
        this.panicUntilTick = this.tickCount + 300;
        this.setTarget(null);
    }

    private void alertFormationPeers(LivingEntity attacker) {
        String id = emitterId();
        for (CrowdNpcEntity peer : this.level().getEntitiesOfClass(CrowdNpcEntity.class,
                this.getBoundingBox().inflate(18.0, 6.0, 18.0))) {
            if (peer.isAlive() && peer.isFormation() && id.equals(peer.emitterId())) {
                if (peer.getTarget() == null || !peer.getTarget().isAlive()) {
                    peer.setTarget(attacker);
                }
            }
        }
    }

    @Override
    public void tick() {
        if (!this.level().isClientSide) {
            this.discard();
            return;
        }
        super.tick();
    }

    @Override
    public boolean shouldDropExperience() { return false; }

    @Override
    protected void dropAllDeathLoot(DamageSource source) {}

    @Override
    public boolean removeWhenFarAway(double distanceSq) { return false; }

    @Override
    public boolean isPushable() { return true; }

    @Override
    public boolean isSilent() { return true; }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("EmitterDim", emitterDim());
        tag.putString("EmitterId", emitterId());
        tag.putInt("ActorIndex", actorIndex());
        tag.putBoolean("Formation", isFormation());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("EmitterId")) {
            this.entityData.set(DATA_DIM, tag.getString("EmitterDim"));
            this.entityData.set(DATA_EMITTER_ID, tag.getString("EmitterId"));
            this.entityData.set(DATA_ACTOR_INDEX, tag.getInt("ActorIndex"));
            this.entityData.set(DATA_FORMATION, tag.getBoolean("Formation"));
        }
    }

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                        MobSpawnType reason, SpawnGroupData spawnData, CompoundTag dataTag) {
        return super.finalizeSpawn(level, difficulty, reason, spawnData, dataTag);
    }

    /** Formation squad melee retaliation against players or hostile mobs. */
    private static final class FormationMeleeGoal extends Goal {
        private final CrowdNpcEntity npc;
        private final double speed;
        private int repathTicks;
        private int attackCooldown;

        FormationMeleeGoal(CrowdNpcEntity npc, double speed) {
            this.npc = npc;
            this.speed = speed;
            this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!npc.isFormation()) return false;
            LivingEntity target = npc.getTarget();
            return target != null && target.isAlive() && npc.canAttack(target);
        }

        @Override
        public boolean canContinueToUse() {
            return canUse();
        }

        @Override
        public void start() {
            repathTicks = 0;
            attackCooldown = Math.min(attackCooldown, 4);
        }

        @Override
        public void tick() {
            LivingEntity target = npc.getTarget();
            if (target == null) return;
            npc.getLookControl().setLookAt(target, 35.0f, 35.0f);

            double dx = target.getX() - npc.getX();
            double dy = target.getY() - npc.getY();
            double dz = target.getZ() - npc.getZ();
            double horizDistSq = dx * dx + dz * dz;

            if (--repathTicks <= 0 || npc.getNavigation().isDone()) {
                repathTicks = 5;
                npc.getNavigation().moveTo(target, speed);
            }
            // Gently close short-range crowding gaps if teammates block pathfinding right next to the target
            if (horizDistSq > 1.2 * 1.2 && horizDistSq < 4.5 * 4.5 && npc.onGround() && npc.getNavigation().isDone()) {
                double len = Math.sqrt(horizDistSq);
                npc.setDeltaMovement(npc.getDeltaMovement().add((dx / len) * 0.08, 0.0, (dz / len) * 0.08));
            }

            if (attackCooldown > 0) attackCooldown--;
            double reach = 2.45 + target.getBbWidth() * 0.5;
            if (attackCooldown <= 0 && horizDistSq <= reach * reach && Math.abs(dy) <= 2.4 && npc.hasLineOfSight(target)) {
                attackCooldown = 16;
                npc.swing(InteractionHand.MAIN_HAND);
                boolean hit = npc.doHurtTarget(target);
                if (!hit && npc.level().getDifficulty() == Difficulty.PEACEFUL
                        && target instanceof Player player && !player.isCreative() && !player.isSpectator()) {
                    float dmg = (float) Math.max(1.0, npc.getAttributeValue(Attributes.ATTACK_DAMAGE));
                    if (player.hurt(npc.damageSources().generic(), dmg)) {
                        double len = Math.max(1e-4, Math.sqrt(horizDistSq));
                        player.push((dx / len) * 0.35, 0.18, (dz / len) * 0.35);
                        player.hurtMarked = true;
                    }
                }
            }
        }
    }

    private static final class FormationHurtByTargetGoal extends HurtByTargetGoal {
        private final CrowdNpcEntity npc;

        FormationHurtByTargetGoal(CrowdNpcEntity npc) {
            super(npc, CrowdNpcEntity.class);
            this.npc = npc;
        }

        @Override
        public boolean canUse() {
            return npc.isFormation() && super.canUse();
        }
    }

    private static final class FormationMonsterTargetGoal extends NearestAttackableTargetGoal<Mob> {
        private final CrowdNpcEntity npc;

        FormationMonsterTargetGoal(CrowdNpcEntity npc) {
            super(npc, Mob.class, 10, true, false, e -> e instanceof Enemy);
            this.npc = npc;
        }

        @Override
        public boolean canUse() {
            return npc.isFormation() && super.canUse();
        }
    }

    /** Civilian panic: scatters in varied directions away from attackers and nearby hostile monsters. */
    private static final class PanicScatterGoal extends Goal {
        private final CrowdNpcEntity npc;
        private final double speed;
        private double targetX, targetY, targetZ;
        private int repathTicks;

        PanicScatterGoal(CrowdNpcEntity npc, double speed) {
            this.npc = npc;
            this.speed = speed;
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (npc.isFormation()) return false;
            if (npc.tickCount <= npc.panicUntilTick && npc.panicFromPos != null) return true;
            // Also flee if an enemy mob is actively closing in!
            Mob threat = npc.level().getNearestEntity(Mob.class,
                    net.minecraft.world.entity.ai.targeting.TargetingConditions.forNonCombat().range(8.5).selector(e -> e instanceof Enemy),
                    npc, npc.getX(), npc.getY(), npc.getZ(), npc.getBoundingBox().inflate(8.5, 3.0, 8.5));
            if (threat != null) {
                npc.panicFromPos = threat.position();
                npc.panicUntilTick = npc.tickCount + 80;
                return true;
            }
            return false;
        }

        @Override
        public boolean canContinueToUse() {
            return !npc.isFormation() && npc.tickCount <= npc.panicUntilTick && npc.panicFromPos != null;
        }

        @Override
        public void start() {
            repathTicks = 0;
        }

        @Override
        public void tick() {
            if (--repathTicks > 0 && !npc.getNavigation().isDone()) return;
            repathTicks = 12 + npc.getRandom().nextInt(10);
            Vec3 threat = npc.panicFromPos;
            if (threat == null) return;
            // Pick scattered destinations away from the threat so crowds disperse naturally without piling in a corner
            for (int attempt = 0; attempt < 5; attempt++) {
                Vec3 away = DefaultRandomPos.getPosAway(npc, 14, 5, threat);
                if (away != null && away.distanceToSqr(threat) > npc.distanceToSqr(threat)) {
                    targetX = away.x; targetY = away.y; targetZ = away.z;
                    if (npc.getNavigation().moveTo(targetX, targetY, targetZ, speed)) return;
                }
            }
            Vec3 fallback = DefaultRandomPos.getPos(npc, 10, 4);
            if (fallback != null) {
                npc.getNavigation().moveTo(fallback.x, fallback.y, fallback.z, speed);
            }
        }
    }

    private static final class ReturnAnchorGoal extends Goal {
        private final CrowdNpcEntity npc;
        private final double speed;

        ReturnAnchorGoal(CrowdNpcEntity npc, double speed) {
            this.npc = npc;
            this.speed = speed;
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (!npc.hasAnchor || npc.getTarget() != null || npc.tickCount <= npc.panicUntilTick) return false;
            double dx = npc.getX() - npc.anchorX, dz = npc.getZ() - npc.anchorZ;
            double limit = Math.max(8.0, npc.anchorRadius * 1.15);
            return dx * dx + dz * dz > limit * limit;
        }

        @Override
        public void start() {
            npc.getNavigation().moveTo(npc.anchorX, npc.anchorY, npc.anchorZ, speed);
        }

        @Override
        public boolean canContinueToUse() {
            return npc.hasAnchor && !npc.getNavigation().isDone() && npc.getTarget() == null && npc.tickCount > npc.panicUntilTick;
        }
    }
}
