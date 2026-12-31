package dev.bustling;

import java.util.EnumSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;

public final class CrowdNpcEntity extends PathfinderMob {
   private static final EntityDataAccessor<String> DATA_DIM = SynchedEntityData.defineId(CrowdNpcEntity.class, EntityDataSerializers.STRING);
   private static final EntityDataAccessor<String> DATA_EMITTER_ID = SynchedEntityData.defineId(CrowdNpcEntity.class, EntityDataSerializers.STRING);
   private static final EntityDataAccessor<Integer> DATA_ACTOR_INDEX = SynchedEntityData.defineId(CrowdNpcEntity.class, EntityDataSerializers.INT);
   private static final EntityDataAccessor<Boolean> DATA_FORMATION = SynchedEntityData.defineId(CrowdNpcEntity.class, EntityDataSerializers.BOOLEAN);
   private Vec3 panicFromPos;
   private long panicUntilTick = Long.MIN_VALUE;
   private double anchorX;
   private double anchorY;
   private double anchorZ;
   private double anchorRadius = 16.0;
   private boolean hasAnchor;

   public CrowdNpcEntity(EntityType<? extends PathfinderMob> var1, Level var2) {
      super(var1, var2);
      this.xpReward = 0;
      this.setPersistenceRequired();
   }

   public static Builder createAttributes() {
      return Mob.createMobAttributes()
         .add(Attributes.MAX_HEALTH, 20.0)
         .add(Attributes.MOVEMENT_SPEED, 0.3)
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

   public void bindActor(String var1, String var2, int var3, boolean var4, double var5, double var7, double var9, double var11) {
      this.entityData.set(DATA_DIM, var1 == null ? "minecraft:overworld" : var1);
      this.entityData.set(DATA_EMITTER_ID, var2 == null ? "" : var2);
      this.entityData.set(DATA_ACTOR_INDEX, var3);
      this.entityData.set(DATA_FORMATION, var4);
      this.anchorX = var5;
      this.anchorY = var7;
      this.anchorZ = var9;
      this.anchorRadius = Math.max(4.0, var11);
      this.hasAnchor = true;
   }

   public String emitterDim() {
      return (String)this.entityData.get(DATA_DIM);
   }

   public String emitterId() {
      return (String)this.entityData.get(DATA_EMITTER_ID);
   }

   public int actorIndex() {
      return (Integer)this.entityData.get(DATA_ACTOR_INDEX);
   }

   public boolean isFormation() {
      return (Boolean)this.entityData.get(DATA_FORMATION);
   }

   protected void registerGoals() {
      this.goalSelector.addGoal(0, new FloatGoal(this));
      this.goalSelector.addGoal(1, new CrowdNpcEntity.PanicScatterGoal(this, 1.5));
      this.goalSelector.addGoal(2, new CrowdNpcEntity.FormationMeleeGoal(this, 1.42));
      this.goalSelector.addGoal(4, new CrowdNpcEntity.ReturnAnchorGoal(this, 1.0));
      this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.9));
      this.targetSelector.addGoal(1, new CrowdNpcEntity.FormationHurtByTargetGoal(this));
      this.targetSelector.addGoal(2, new CrowdNpcEntity.FormationMonsterTargetGoal(this));
   }

   public boolean hurt(DamageSource var1, float var2) {
      boolean var3 = super.hurt(var1, var2);
      if (!this.level().isClientSide && var3 && this.isAlive()) {
         Vec3 var4 = var1.getSourcePosition();
         if (var4 == null && var1.getEntity() != null) {
            var4 = var1.getEntity().position();
         }

         if (!this.isFormation() && var4 != null) {
            this.triggerPanicScatter(var4);

            for (CrowdNpcEntity var7 : this.level().getEntitiesOfClass(CrowdNpcEntity.class, this.getBoundingBox().inflate(11.0, 4.0, 11.0))) {
               if (var7 != this && var7.isAlive() && !var7.isFormation()) {
                  var7.triggerPanicScatter(var4);
               }
            }
         } else {
            Entity var6;
            if (this.isFormation() && (var6 = var1.getEntity()) instanceof LivingEntity) {
               LivingEntity var5 = (LivingEntity)var6;
               if (!(var5 instanceof CrowdNpcEntity)) {
                  this.setTarget(var5);
                  this.alertFormationPeers(var5);
               }
            }
         }
      }

      return var3;
   }

   public void triggerPanicScatter(Vec3 var1) {
      this.panicFromPos = var1;
      this.panicUntilTick = this.tickCount + 300;
      this.setTarget(null);
   }

   private void alertFormationPeers(LivingEntity var1) {
      String var2 = this.emitterId();

      for (CrowdNpcEntity var3 : this.level().getEntitiesOfClass(CrowdNpcEntity.class, this.getBoundingBox().inflate(18.0, 6.0, 18.0))) {
         if (var3.isAlive() && var3.isFormation() && var2.equals(var3.emitterId()) && (var3.getTarget() == null || !var3.getTarget().isAlive())) {
            var3.setTarget(var1);
         }
      }
   }

   public void tick() {
      if (!this.level().isClientSide) {
         this.discard();
      } else {
         super.tick();
      }
   }

   public boolean shouldDropExperience() {
      return false;
   }

   protected void dropAllDeathLoot(ServerLevel var1, DamageSource var2) {
   }

   public boolean removeWhenFarAway(double var1) {
      return false;
   }

   public boolean isPushable() {
      return true;
   }

   public boolean isSilent() {
      return true;
   }

   public void addAdditionalSaveData(CompoundTag var1) {
      super.addAdditionalSaveData(var1);
      var1.putString("EmitterDim", this.emitterDim());
      var1.putString("EmitterId", this.emitterId());
      var1.putInt("ActorIndex", this.actorIndex());
      var1.putBoolean("Formation", this.isFormation());
   }

   public void readAdditionalSaveData(CompoundTag var1) {
      super.readAdditionalSaveData(var1);
      if (var1.contains("EmitterId")) {
         this.entityData.set(DATA_DIM, var1.getString("EmitterDim"));
         this.entityData.set(DATA_EMITTER_ID, var1.getString("EmitterId"));
         this.entityData.set(DATA_ACTOR_INDEX, var1.getInt("ActorIndex"));
         this.entityData.set(DATA_FORMATION, var1.getBoolean("Formation"));
      }
   }

   public SpawnGroupData finalizeSpawn(ServerLevelAccessor var1, DifficultyInstance var2, MobSpawnType var3, SpawnGroupData var4, net.minecraft.nbt.CompoundTag var5) {
      return super.finalizeSpawn(var1, var2, var3, var4, var5);
   }

   private static final class FormationHurtByTargetGoal extends HurtByTargetGoal {
      private final CrowdNpcEntity npc;

      FormationHurtByTargetGoal(CrowdNpcEntity var1) {
         super(var1, new Class[]{CrowdNpcEntity.class});
         this.npc = var1;
      }

      public boolean canUse() {
         return this.npc.isFormation() && super.canUse();
      }
   }

   private static final class FormationMeleeGoal extends Goal {
      private final CrowdNpcEntity npc;
      private final double speed;
      private int repathTicks;
      private int attackCooldown;

      FormationMeleeGoal(CrowdNpcEntity var1, double var2) {
         this.npc = var1;
         this.speed = var2;
         this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
      }

      public boolean canUse() {
         if (!this.npc.isFormation()) {
            return false;
         } else {
            LivingEntity var1 = this.npc.getTarget();
            return var1 != null && var1.isAlive() && this.npc.canAttack(var1);
         }
      }

      public boolean canContinueToUse() {
         return this.canUse();
      }

      public void start() {
         this.repathTicks = 0;
         this.attackCooldown = Math.min(this.attackCooldown, 4);
      }

      public void tick() {
         LivingEntity var1 = this.npc.getTarget();
         if (var1 != null) {
            this.npc.getLookControl().setLookAt(var1, 35.0F, 35.0F);
            double var2 = var1.getX() - this.npc.getX();
            double var4 = var1.getY() - this.npc.getY();
            double var6 = var1.getZ() - this.npc.getZ();
            double var8 = var2 * var2 + var6 * var6;
            if (--this.repathTicks <= 0 || this.npc.getNavigation().isDone()) {
               this.repathTicks = 5;
               this.npc.getNavigation().moveTo(var1, this.speed);
            }

            if (var8 > 1.44 && var8 < 20.25 && this.npc.onGround() && this.npc.getNavigation().isDone()) {
               double var10 = Math.sqrt(var8);
               this.npc.setDeltaMovement(this.npc.getDeltaMovement().add(var2 / var10 * 0.08, 0.0, var6 / var10 * 0.08));
            }

            if (this.attackCooldown > 0) {
               this.attackCooldown--;
            }

            double var17 = 2.45 + var1.getBbWidth() * 0.5;
            if (this.attackCooldown <= 0 && var8 <= var17 * var17 && Math.abs(var4) <= 2.4 && this.npc.hasLineOfSight(var1)) {
               this.attackCooldown = 16;
               this.npc.swing(InteractionHand.MAIN_HAND);
               boolean var12 = this.npc.doHurtTarget(var1);
               if (!var12
                  && this.npc.level().getDifficulty() == Difficulty.PEACEFUL
                  && var1 instanceof Player var13
                  && !var13.isCreative()
                  && !var13.isSpectator()) {
                  float var14 = (float)Math.max(1.0, this.npc.getAttributeValue(Attributes.ATTACK_DAMAGE));
                  if (var13.hurt(this.npc.damageSources().generic(), var14)) {
                     double var15 = Math.max(1.0E-4, Math.sqrt(var8));
                     var13.push(var2 / var15 * 0.35, 0.18, var6 / var15 * 0.35);
                     var13.hurtMarked = true;
                  }
               }
            }
         }
      }
   }

   private static final class FormationMonsterTargetGoal extends NearestAttackableTargetGoal<Mob> {
      private final CrowdNpcEntity npc;

      FormationMonsterTargetGoal(CrowdNpcEntity var1) {
         super(var1, Mob.class, 10, true, false, var0 -> var0 instanceof Enemy);
         this.npc = var1;
      }

      public boolean canUse() {
         return this.npc.isFormation() && super.canUse();
      }
   }

   private static final class PanicScatterGoal extends Goal {
      private final CrowdNpcEntity npc;
      private final double speed;
      private double targetX;
      private double targetY;
      private double targetZ;
      private int repathTicks;

      PanicScatterGoal(CrowdNpcEntity var1, double var2) {
         this.npc = var1;
         this.speed = var2;
         this.setFlags(EnumSet.of(Flag.MOVE));
      }

      public boolean canUse() {
         if (this.npc.isFormation()) {
            return false;
         } else if (this.npc.tickCount <= this.npc.panicUntilTick && this.npc.panicFromPos != null) {
            return true;
         } else {
            Mob var1 = (Mob)this.npc
               .level()
               .getNearestEntity(
                  Mob.class,
                  TargetingConditions.forNonCombat().range(8.5).selector(var0 -> var0 instanceof Enemy),
                  this.npc,
                  this.npc.getX(),
                  this.npc.getY(),
                  this.npc.getZ(),
                  this.npc.getBoundingBox().inflate(8.5, 3.0, 8.5)
               );
            if (var1 != null) {
               this.npc.panicFromPos = var1.position();
               this.npc.panicUntilTick = this.npc.tickCount + 80;
               return true;
            } else {
               return false;
            }
         }
      }

      public boolean canContinueToUse() {
         return !this.npc.isFormation() && this.npc.tickCount <= this.npc.panicUntilTick && this.npc.panicFromPos != null;
      }

      public void start() {
         this.repathTicks = 0;
      }

      public void tick() {
         if (--this.repathTicks <= 0 || this.npc.getNavigation().isDone()) {
            this.repathTicks = 12 + this.npc.getRandom().nextInt(10);
            Vec3 var1 = this.npc.panicFromPos;
            if (var1 != null) {
               for (int var2 = 0; var2 < 5; var2++) {
                  Vec3 var3 = DefaultRandomPos.getPosAway(this.npc, 14, 5, var1);
                  if (var3 != null && var3.distanceToSqr(var1) > this.npc.distanceToSqr(var1)) {
                     this.targetX = var3.x;
                     this.targetY = var3.y;
                     this.targetZ = var3.z;
                     if (this.npc.getNavigation().moveTo(this.targetX, this.targetY, this.targetZ, this.speed)) {
                        return;
                     }
                  }
               }

               Vec3 var4 = DefaultRandomPos.getPos(this.npc, 10, 4);
               if (var4 != null) {
                  this.npc.getNavigation().moveTo(var4.x, var4.y, var4.z, this.speed);
               }
            }
         }
      }
   }

   private static final class ReturnAnchorGoal extends Goal {
      private final CrowdNpcEntity npc;
      private final double speed;

      ReturnAnchorGoal(CrowdNpcEntity var1, double var2) {
         this.npc = var1;
         this.speed = var2;
         this.setFlags(EnumSet.of(Flag.MOVE));
      }

      public boolean canUse() {
         if (this.npc.hasAnchor && this.npc.getTarget() == null && this.npc.tickCount > this.npc.panicUntilTick) {
            double var1 = this.npc.getX() - this.npc.anchorX;
            double var3 = this.npc.getZ() - this.npc.anchorZ;
            double var5 = Math.max(8.0, this.npc.anchorRadius * 1.15);
            return var1 * var1 + var3 * var3 > var5 * var5;
         } else {
            return false;
         }
      }

      public void start() {
         this.npc.getNavigation().moveTo(this.npc.anchorX, this.npc.anchorY, this.npc.anchorZ, this.speed);
      }

      public boolean canContinueToUse() {
         return this.npc.hasAnchor && !this.npc.getNavigation().isDone() && this.npc.getTarget() == null && this.npc.tickCount > this.npc.panicUntilTick;
      }
   }
}
