package dev.bustling;
import net.minecraftforge.event.TickEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

final class OpenWeaponCombat {
   private static final String TACZ_BULLET_CLASS = "com.tacz.guns.entity.EntityKineticBullet";
   private static final int VISUAL_BULLET_ID_THRESHOLD = -7000000;
   private static final int MAX_TRACES = 2048;
   private static final int MAX_RELAY_QUEUE = 256;
   private static final int MAX_HITS_PER_PROJECTILE = 16;
   private static final int MAX_SPLASH_TARGETS = 64;
   private static final Map<Integer, OpenWeaponCombat.ProjTrace> SERVER_TRACES = new HashMap<>();
   private static final java.util.concurrent.ArrayBlockingQueue<RelaySegment> SP_RELAY = new java.util.concurrent.ArrayBlockingQueue<>(256);
   private static final Deque<OpenWeaponCombat.PendingHitscan> PENDING_HITSCANS = new ArrayDeque<>();
   private static final ConcurrentHashMap<Class<?>, OpenWeaponCombat.ProjectileAccessor> ACCESSOR_CACHE = new ConcurrentHashMap<>();
   private static final ConcurrentHashMap<net.minecraft.world.entity.EntityType<?>,Boolean> CLASS_PROJ_CACHE=new ConcurrentHashMap<>();
   private static volatile int projRevision;
   private static final java.util.concurrent.atomic.AtomicInteger nextSynthetic=new java.util.concurrent.atomic.AtomicInteger(-900000000);
   private static final ConcurrentHashMap<Class<?>,Optional<Method>> DAMAGE=new ConcurrentHashMap<>();
   private record Fired(String dim,int owner,long tick){}
   private static final Deque<Fired> recent=new ArrayDeque<>();
   // Also remember pellets after the corresponding ShotEvent consumed the first one.
   private static final java.util.LinkedHashSet<Fired> observedShots = new java.util.LinkedHashSet<>();
   private static void expireFired(String dim,long tick) {
      recent.removeIf(p -> p.dim.equals(dim) && (tick<p.tick || tick-p.tick>2));
      observedShots.removeIf(p -> p.dim.equals(dim) && (tick<p.tick || tick-p.tick>2));
   }
   private static boolean active(ServerLevel level) {
      return (level.getServer().isSingleplayer()&&CompatState.localCombat)||ServerCrowdCompute.combatActive();
   }
   private static boolean initialized;
   private static boolean optionalHooksInstalled;

   private OpenWeaponCombat() {
   }

   static void init(IEventBus var0) {
      if (!initialized) {
         initialized = true;
         MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, OpenWeaponCombat::onEntityJoin);
         MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, OpenWeaponCombat::onProjectileImpact);
         MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, OpenWeaponCombat::onEntityLeave);
         MinecraftForge.EVENT_BUS.addListener(OpenWeaponCombat::onServerStopped);
         installOptionalModHooks();
      }
   }

   private static void onServerStopped(ServerStoppedEvent var0) {
      SERVER_TRACES.clear();
      SP_RELAY.clear();
      synchronized (PENDING_HITSCANS) {recent.clear();observedShots.clear();
         PENDING_HITSCANS.clear();
      }
   }

   static OpenWeaponCombat.RelaySegment pollSpRelay() {
      return SP_RELAY.poll();
   }

   static void clearSpRelay() {
      SP_RELAY.clear();
   }

   static void markServerTraceDiscarded(int var0) {
      OpenWeaponCombat.ProjTrace var1 = SERVER_TRACES.get(var0);
      if (var1 != null) {
         var1.discarded = true;
      }
   }

   static boolean isTaczNativeBullet(Entity var0) {
      return var0 != null && "com.tacz.guns.entity.EntityKineticBullet".equals(var0.getClass().getName());
   }

   static boolean isTrackedProjectile(Entity var0) {
      if (var0 == null || !var0.isAlive()) {
         return false;
      } else if (var0 instanceof net.minecraft.world.entity.LightningBolt
          || var0 instanceof net.minecraft.world.entity.projectile.FishingHook
          || var0 instanceof net.minecraft.world.entity.projectile.FireworkRocketEntity
          || var0 instanceof net.minecraft.world.entity.projectile.LlamaSpit
          || var0 instanceof net.minecraft.world.entity.projectile.ThrownPotion
          || var0 instanceof net.minecraft.world.entity.projectile.ThrownExperienceBottle
          || var0 instanceof net.minecraft.world.entity.projectile.ThrownEnderpearl
          
          || var0 instanceof net.minecraft.world.entity.projectile.ThrownEgg
          || var0 instanceof net.minecraft.world.entity.projectile.Snowball) {
          return false;
      } else if (!OpenWeapons.config().enabled && !(var0 instanceof Projectile)) {
         return false;
      } else if (!(var0 instanceof LivingEntity)
         && !(var0 instanceof ItemEntity)
         && !(var0 instanceof ExperienceOrb)
         && !(var0 instanceof AreaEffectCloud)
         && !(var0 instanceof Display)
         && !(var0 instanceof Marker)
         && !(var0 instanceof Boat)
         && !(var0 instanceof AbstractMinecart)) {
         if (var0.getId() <= -7000000) {
            return false;
         } else if (isTaczNativeBullet(var0) && !CompatState.off("tacz")) {
            return false;
         } else if (var0.getTags().contains("bustling:crowd_ranged")) {
            return false;
         } else if (var0 instanceof AbstractArrow var1 && var1.onGround()) {
            return false;
         } else if (isSpentCase(var0) || OpenWeapons.isBlacklistedProjectile(var0)) {
            return false;
         } else if (var0 instanceof Projectile) {
            return true;
         } else if (var0.getType().is(OpenWeapons.TAG_PROJECTILES) || var0.getType().is(OpenWeapons.TAG_C_PROJECTILES)) {
            return true;
         } else {
            return OpenWeapons.matchProjectileRule(var0) != null ? true : OpenWeapons.config().autoDetectProjectiles && isHeuristicProjectile(var0);
         }
      } else {
         return false;
      }
   }

   private static boolean isSpentCase(Entity e) {
      ResourceLocation id=BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
      if(id==null||"minecraft".equals(id.getNamespace()))return false;
      String path=id.getPath();
      return path.contains("casing")||path.contains("spent_shell")||path.contains("shell_case")||
             path.contains("cartridge_case")||e.getClass().getSimpleName().toLowerCase(Locale.ROOT).contains("casing");
   }

   private static boolean isHeuristicProjectile(Entity var0) {
      int rev=OpenWeapons.configRevision();
      if(projRevision!=rev)synchronized(OpenWeaponCombat.class){
         if(projRevision!=rev){CLASS_PROJ_CACHE.clear();projRevision=rev;}
      }
      Boolean var1 = CLASS_PROJ_CACHE.get(var0.getType());
      if (var1 != null) {
         return var1;
      } else {
         boolean var2 = false;
         var var3 = OpenWeapons.config().projectileKeywords;
         String var4 = var0.getClass().getSimpleName().toLowerCase(Locale.ROOT);
         ResourceLocation var5 = BuiltInRegistries.ENTITY_TYPE.getKey(var0.getType());
         String var6 = var5 != null ? var5.getPath().toLowerCase(Locale.ROOT) : "";
         if(var6.contains("casing")||var6.contains("spent_shell")||var4.contains("casing"))return false;

         for (String var8 : var3) {
            if (var8 != null && !var8.isEmpty() && (var4.contains(var8) || var6.contains(var8))) {
               var2 = true;
               break;
            }
         }

         if(rev==projRevision)CLASS_PROJ_CACHE.put(var0.getType(),var2);
         return var2;
      }
   }

   private static void onEntityJoin(EntityJoinLevelEvent var0) {
      if (var0.getLevel() instanceof ServerLevel var1) {
         if(!active(var1))return;
         Entity var16 = var0.getEntity();
         if (isTrackedProjectile(var16)) {
            Vec3 var3 = var16.position();
            Vec3 var4 = var16.getDeltaMovement();
            Entity var5 = resolveOwner(var16);
            int var6 = var5 != null ? var5.getId() : -1;
            String var7 = var1.dimension().location().toString();
            long var8 = var1.getGameTime();
            OpenWeaponCombat.ProjStats var10 = extractStats(var16, var4);
            // A dispenser or a normal mob arrow cannot be paired with an SBW shoot event.
            ResourceLocation projectileType = BuiltInRegistries.ENTITY_TYPE.getKey(var16.getType());
            if (var5 instanceof LivingEntity shooter && (shooter instanceof ServerPlayer
                  || projectileType != null && "superbwarfare".equals(projectileType.getNamespace())
                  || OpenWeapons.isSuperbWarfareGun(shooter.getMainHandItem().getItem())
                  || OpenWeapons.isSuperbWarfareGun(shooter.getOffhandItem().getItem()))) {
               markHitscanMatched(var7, var6, var8);
            }
            if (SERVER_TRACES.size() >= 2048) {
               pruneOldTraces(SERVER_TRACES, var8);
            }

            OpenWeaponCombat.ProjTrace var11 = new OpenWeaponCombat.ProjTrace(var16.getId(), var16.getUUID(), var7, var3, var4, var6, var8, var10);
            SERVER_TRACES.put(var16.getId(), var11);
            if (var5 instanceof LivingEntity var12) {
               Vec3 var13 = var12.getEyePosition();
               double var14 = var13.distanceToSqr(var3);
               if (var14 > 0.04 && var14 <= 36.0) {
                  sweepServerSegment(var1, var16, var11, var13, var3, var4);
               }
            }
         }
      }
   }

   private static void onProjectileImpact(ProjectileImpactEvent var0) {
      Projectile var1 = var0.getProjectile();
      if(var1!=null&&var1.level() instanceof ServerLevel var2&&active(var2)){
         if (isTrackedProjectile(var1)) {
            HitResult var8 = var0.getRayTraceResult();
            Vec3 var4 = var8 != null ? var8.getLocation() : var1.position();
            Vec3 var5 = var1.getDeltaMovement();
            OpenWeaponCombat.ProjTrace var6 = ensureServerTrace(var2, var1);
            Vec3 var7 = var5.lengthSqr() > 1.0E-5 ? var5 : var6.lastVel;
            var6.stats = extractStats(var1, var7);
            if (var4.distanceToSqr(var6.lastPos) > 1.0E-5) {
               sweepServerSegment(var2, var1, var6, var6.lastPos, var4, var7);
            }

            var6.lastPos = var4;
            var6.impactSwept = true;
            var6.lastSeenTick = var2.getGameTime();
         }
      }
   }

   private static void onEntityLeave(EntityLeaveLevelEvent var0) {
      if (var0.getLevel() instanceof ServerLevel var1) {
         Entity var7 = var0.getEntity();
         if (var7 != null) {
            ProjTrace var3=SERVER_TRACES.get(var7.getId());
            if(var3==null||!var3.dim.equals(var1.dimension().location().toString())||!var7.getUUID().equals(var3.uuid))return;
            SERVER_TRACES.remove(var7.getId(),var3);
            if (var3 != null && !var3.discarded) {
               Vec3 var4 = var7.position();
               Vec3 var5 = var7.getDeltaMovement().lengthSqr() > 1.0E-5 ? var7.getDeltaMovement() : var3.lastVel;
               var3.stats = extractStats(var7, var5);
               Vec3 var6 = resolveFinalEndpoint(var1, var7, var3, var4, var5);
               if (var6 != null && var6.distanceToSqr(var3.lastPos) > 1.0E-4) {
                  sweepServerSegment(var1, var7, var3, var3.lastPos, var6, var5);
               }

               var3.discarded = true;
            }
         }
      }
   }

   static Vec3 clipShot(Level level,Entity source,int owner,Vec3 start,Vec3 end) {
      BlockHitResult block=level.clip(new ClipContext(start,end,Block.COLLIDER,Fluid.NONE,source));
      if(block.getType()!=Type.MISS)end=block.getLocation();
      Entity shooter = owner < 0 ? null : level.getEntity(owner);
      Entity root = shooter != null ? shooter.getRootVehicle() : source instanceof LivingEntity ? source.getRootVehicle() : null;
      for(Entity e:level.getEntities(source,new AABB(start,end).inflate(.14),x->x.getId()!=owner&&x.getRootVehicle()!=root&&!x.isSpectator()&&x.isPickable())){
         var hit=e.getBoundingBox().clip(start,end);
         if(hit.isPresent())end=hit.get();
      }
      return end;
   }
   static Vec3 resolveFinalEndpoint(Level level,Entity e,ProjTrace trace,Vec3 pos,Vec3 vel) {
      if(trace.impactSwept || (e.getRemovalReason()!=null && !e.getRemovalReason().shouldDestroy()))return null;
      if(pos.distanceToSqr(trace.lastPos)<1e-4){
         if(vel.lengthSqr()<.01||e instanceof Projectile)return null;
         pos=trace.lastPos.add(vel.normalize().scale(Math.min(.75,vel.length())));
      }
      return clipShot(level,e,trace.ownerId,trace.lastPos,pos);
   }

   static void onServerTick(TickEvent.ServerTickEvent var0) {
        if (var0.phase != TickEvent.Phase.END) return;
      MinecraftServer var1 = var0.getServer();
      if (var1 != null) {
         boolean var2=ServerCrowdCompute.combatActive()&&!ServerCrowdCompute.GROUPS.isEmpty();
         boolean var3=var1.isSingleplayer() && CompatState.localCombat && !var2;
         if(var2||var3)flushServerPendingHitscans(var1);
         else { SP_RELAY.clear(); synchronized(PENDING_HITSCANS){PENDING_HITSCANS.clear();recent.clear();observedShots.clear();} }
         if (!var2 && !var3) {
            SERVER_TRACES.clear();
         } else {
            HashMap var4 = new HashMap();

            for (ServerLevel var6 : var1.getAllLevels()) {
               var4.put(var6.dimension().location().toString(), var6);
            }

            // discard() can synchronously invoke onEntityLeave and mutate SERVER_TRACES.
            for (ProjTrace var16 : new ArrayList<>(SERVER_TRACES.values())) {
               if (SERVER_TRACES.get(var16.entityId) != var16) continue;
               if (var16.discarded) {
                  SERVER_TRACES.remove(var16.entityId, var16);
                  continue;
               }
               ServerLevel var7 = (ServerLevel)var4.get(var16.dim);
               if (var7 == null) {
                  SERVER_TRACES.remove(var16.entityId, var16);
               } else {
                  long var8 = var7.getGameTime();
                  Entity var10 = var7.getEntity(var16.entityId);
                  if (var10 != null && var16.uuid.equals(var10.getUUID()) && var10.isAlive() && !(var10 instanceof AbstractArrow var11 && var11.onGround()) && var8 - var16.createdTick <= 400L) {
                     if (var16.ownerId < 0) {
                        Entity var17 = resolveOwner(var10);
                        if (var17 != null) {
                           var16.ownerId = var17.getId();
                        }
                     }

                     Vec3 var18 = var10.position();
                     Vec3 var12 = var10.getDeltaMovement();
                     if (var12.lengthSqr() > 1.0E-5) {
                        var16.lastVel = var12;
                     }

                     Vec3 var13 = var12.lengthSqr() > 1.0E-5 ? var12 : var16.lastVel;
                     var16.lastSeenTick = var8;
                     if (var18.distanceToSqr(var16.lastPos) > 1.0E-5) {
                        sweepServerSegment(var7, var10, var16, var16.lastPos, var18, var13);
                        var16.lastPos = var18;
                     } else if (var8 == var16.createdTick && var13.lengthSqr() > 0.04) {
                        Vec3 var14 = var18.add(var13.scale(0.35));
                        sweepServerSegment(var7, var10, var16, var18, var14, var13);
                     }
                  } else {
                     SERVER_TRACES.remove(var16.entityId, var16);
                  }
               }
            }
         }
      }
   }

   private static OpenWeaponCombat.ProjTrace ensureServerTrace(ServerLevel var0, Entity var1) {
      OpenWeaponCombat.ProjTrace var2 = SERVER_TRACES.get(var1.getId());
      if (var2 != null) {
         return var2;
      } else {
         Vec3 var3 = var1.position();
         Vec3 var4 = var1.getDeltaMovement();
         Vec3 var5 = new Vec3(var1.xo, var1.yo, var1.zo);
         if (var5.distanceToSqr(var3) < 1.0E-4 && var4.lengthSqr() > 1.0E-4) {
            var5 = var3.subtract(var4);
         }

         Entity var6 = resolveOwner(var1);
         int var7 = var6 != null ? var6.getId() : -1;
         long var8 = var0.getGameTime();
         OpenWeaponCombat.ProjTrace var10 = new OpenWeaponCombat.ProjTrace(
            var1.getId(), var1.getUUID(), var0.dimension().location().toString(), var5, var4, var7, var8, extractStats(var1, var4)
         );
         if(SERVER_TRACES.size()>=2048)pruneOldTraces(SERVER_TRACES,var8);
         SERVER_TRACES.put(var1.getId(), var10);
         return var10;
      }
   }

   private static void sweepServerSegment(ServerLevel var0, Entity var1, OpenWeaponCombat.ProjTrace var2, Vec3 var3, Vec3 var4, Vec3 var5) {
      if (var2.discarded) return;
      boolean entered=!PathBranches.inServerScope();
      if(entered)PathBranches.enterServerScope(ServerCrowdStore.emitters(),ServerCrowdStore.revision());
      try {
      if (var3 != null && var4 != null && !(var3.distanceToSqr(var4) < 1.0E-6)) {
         Vec3 var6 = var4;
         BlockHitResult var7 = var0.clip(new ClipContext(var3, var4, Block.COLLIDER, Fluid.NONE, var1));
         if (var7.getType() != Type.MISS) {
            var6 = var7.getLocation();
         }

         if (!(var6.distanceToSqr(var3) < 1.0E-6)) {
            if (ServerCrowdCompute.combatActive() && !ServerCrowdCompute.GROUPS.isEmpty()) {
               applyServerSegmentAgainstGroups(var0, var1, var2.ownerId, var3, var6, var5, var2.stats, var2.hitActors, var2);
            } else {
               MinecraftServer var8 = var0.getServer();
               if (var8 != null && var8.isSingleplayer() && CompatState.localCombat) {
                  SP_RELAY.offer(
                     new OpenWeaponCombat.RelaySegment(
                        var2.dim, var2.entityId, var2.uuid, var2.ownerId, var3, var6, var5, var2.stats, System.currentTimeMillis()
                     )
                  );
               }
            }
         }
      }
      } finally {if(entered)PathBranches.exitServerScope();}
   }

   private static void applyServerSegmentAgainstGroups(
      ServerLevel var0,
      Entity var1,
      int var2,
      Vec3 var3,
      Vec3 var4,
      Vec3 var5,
      OpenWeaponCombat.ProjStats var6,
      Set<String> var7,
      OpenWeaponCombat.ProjTrace var8
   ) {
      boolean entered=!PathBranches.inServerScope();
      if(entered)PathBranches.enterServerScope(ServerCrowdStore.emitters(),ServerCrowdStore.revision());
      try {
      if (var7 == null || var7.size() < 16) {
         String var9 = var0.dimension().location().toString();
         if (!var0.players().isEmpty()) {
            Entity var10 = var2 >= 0 ? var0.getEntity(var2) : resolveOwner(var1);
            if (!(var10 instanceof ServerPlayer var11 && !ServerCrowdCompute.combatPeer(var11))) {
               double var47 = OpenWeapons.config().projectileHitRadiusPadding;
               double var13 = Math.min(var3.x, var4.x) - 2.0;
               double var15 = Math.max(var3.x, var4.x) + 2.0;
               double var17 = Math.min(var3.y, var4.y) - 6.0;
               double var19 = Math.max(var3.y, var4.y) + 1.5;
               double var21 = Math.min(var3.z, var4.z) - 2.0;
               double var23 = Math.max(var3.z, var4.z) + 2.0;
               long var25 = Math.floorDiv(var0.getDayTime(), 24000L);
               ServerCrowdCompute.ServerGroup var27 = null;
               ServerCrowdCompute.ServerActor var28 = null;
               Vec3 var29 = null;
               double var30=1.8, riderOffset=0;
               double var32 = Double.POSITIVE_INFINITY;

               for (ServerCrowdCompute.ServerGroup var35 : ServerCrowdCompute.GROUPS.values()) {
                  if (var9.equals(var35.dim)
                     && var35.emptyTicks <= 0L
                     && !var35.actors.isEmpty()
                     && !(var15 < var35.minX - 2.0)
                     && !(var13 > var35.maxX + 2.0)
                     && !(var23 < var35.minZ - 2.0)
                     && !(var21 > var35.maxZ + 2.0)) {
                     double baseRadius=LevelNavigation.actorRadius(var35.source);
                     double baseHeight=LevelNavigation.actorHeight(var35.source);

                     for (ServerCrowdCompute.ServerActor var41 : var35.actors.values()) {
                        if (ServerCrowdCompute.presentActor(var35, var41, var25)
                           && !(var41.x < var13)
                           && !(var41.x > var15)
                           && !(var41.z < var21)
                           && !(var41.z > var23)
                           && !(var41.y < var17)
                           && !(var41.y > var19)) {
                           String var42 = var35.id + "#" + var41.index;
                           if (var7 == null || !var7.contains(var42)) {
                              double scale=CrowdSizes.scaleFactor(var35.source,var41.index);
                              double var36=baseRadius*scale+var47,var38=baseHeight*scale;
                              double offset=TerrainHazards.mountRiderYOffset(CrowdRoster.mount(var35.source,var41.index));
                              double bottom=var41.y+offset;
                              AABB var43 = new AABB(var41.x-var36,bottom-.05,var41.z-var36,var41.x+var36,bottom+var38+.08,var41.z+var36);
                              Vec3 var44 = var43.contains(var3) ? var3 : var43.clip(var3, var4).orElse(var43.contains(var4) ? var4 : null);
                              if (var44 != null) {
                                 double var45 = var3.distanceToSqr(var44);
                                 if (var45 < var32) {
                                    var32 = var45;
                                    var27 = var35;
                                    var28 = var41;
                                    var29 = var44;
                                    var30=var38;riderOffset=offset;
                                 }
                              }
                           }
                        }
                     }
                  }
               }

               if (var28 != null && var27 != null) {
                  if (var7 != null) {
                     var7.add(var27.id + "#" + var28.index);
                  }

                  Vec3 var48 = var4.subtract(var3);
                  if (var48.lengthSqr() < 1.0E-6) {
                     var48 = var5;
                  }

                  var48 = var48.lengthSqr() < 1.0E-6 ? new Vec3(0.0, 0.0, 1.0) : var48.normalize();
                  double var50 = (var29.y-var28.y-riderOffset) / Math.max(0.5, var30);
                  int var37 = var50 >= 0.78 ? 0 : (var50 <= 0.36 ? 4 : 1);
                  float var51 = var6.damage();
                  if (var37 == 0) {
                     var51 = Math.min(80.0F, var51 * Math.max(1.0F, var6.headMult()));
                  }

                  boolean var39 = var6.allowDismember() || var51 >= 10.0F;
                  List var52 = ServerCrowdCompute.findNearbyPlayers(var0, var27, ServerCrowdCompute.syncRange(var0.getServer()));
                  ServerCrowdCompute.applyServerHitInternal(
                     var0, var27, var28, var10 != null ? var10.getId() : var2, var37, var51, var6.kb(), var39, var6.explosive(), (byte)1, var3, var48, var52
                  );
                  if (var6.explosive() && var6.expRadius() > 0.5F) {
                     applyServerSplash(
                        var0, var9, var25, var29, var6.expRadius(), Math.max(var51, var6.expDamage()), var10 != null ? var10.getId() : var2, var27, var28
                     );
                  }

                  if (var6.discardOnHit() && var1 != null && var1.isAlive()) {
                     if (var8 != null) {
                        var8.discarded = true;
                     }

                     var1.discard();
                  }
               }
            }
         }
      }
      } finally {if(entered)PathBranches.exitServerScope();}
   }

   private static void applyServerSplash(
      ServerLevel var0,
      String var1,
      long var2,
      Vec3 var4,
      float var5,
      float var6,
      int var7,
      ServerCrowdCompute.ServerGroup var8,
      ServerCrowdCompute.ServerActor var9
   ) {
      boolean entered=!PathBranches.inServerScope();
      if(entered)PathBranches.enterServerScope(ServerCrowdStore.emitters(),ServerCrowdStore.revision());
      try {
      double var10 = Compat1201.clamp(var5, 1.5F, 12.0F);
      double var12 = var10 * var10;
      int var14 = 0;

      for (ServerCrowdCompute.ServerGroup var16 : ServerCrowdCompute.GROUPS.values()) {
         if (var14 >= 64) {
            break;
         }

         if (var1.equals(var16.dim)
            && var16.emptyTicks <= 0L
            && !var16.actors.isEmpty()
            && !(var4.x + var10 < var16.minX - 1.0)
            && !(var4.x - var10 > var16.maxX + 1.0)
            && !(var4.z + var10 < var16.minZ - 1.0)
            && !(var4.z - var10 > var16.maxZ + 1.0)) {
            List var17 = ServerCrowdCompute.findNearbyPlayers(var0, var16, ServerCrowdCompute.syncRange(var0.getServer()));

            for (ServerCrowdCompute.ServerActor var19 : var16.actors.values()) {
               if (var14 >= 64) {
                  break;
               }

               if ((var16 != var8 || var19 != var9) && ServerCrowdCompute.presentActor(var16, var19, var2)) {
                  double var20 = var19.x - var4.x;
                  double middle=var19.y+TerrainHazards.mountRiderYOffset(CrowdRoster.mount(var16.source,var19.index))+
                     .5*LevelNavigation.actorHeight(var16.source)*CrowdSizes.scaleFactor(var16.source,var19.index);
                  double var22=middle-var4.y;
                  double var24 = var19.z - var4.z;
                  double var26 = var20 * var20 + var22 * var22 + var24 * var24;
                  if (!(var26 > var12)) {
                     if(var0.clip(new ClipContext(var4,new Vec3(var19.x,middle,var19.z),Block.COLLIDER,Fluid.NONE,(net.minecraft.world.entity.Entity)null)).getType()!=Type.MISS)continue;
                     double var28 = Math.sqrt(var26);
                     float var30 = (float)(1.0 - var28 / var10);
                     if (!(var30 <= 0.05F)) {
                        Vec3 var31 = var28 > 1.0E-4
                           ? new Vec3(var20 / var28, Math.max(0.25, var22 / var28), var24 / var28).normalize()
                           : new Vec3(0.0, 1.0, 0.0);
                        ServerCrowdCompute.applyServerHitInternal(
                           var0, var16, var19, var7, 1, Math.max(2.0F, var6 * var30), 1.4F * var30 + 0.4F, true, true, (byte)2, var4, var31, var17
                        );
                        var14++;
                     }
                  }
               }
            }
         }
      }
      } finally {if(entered)PathBranches.exitServerScope();}
   }

   private static void installOptionalModHooks() {
      if (!optionalHooksInstalled) {
         optionalHooksInstalled = true;

         try {
            if (!ModList.get().isLoaded("superbwarfare")) {
               return;
            }
         } catch (Throwable var4) {
            return;
         }

         try {
            Class<?> var0;
            try {var0=Class.forName("com.atsuishio.superbwarfare.api.event.ShootEvent$Post");}
            catch(ClassNotFoundException legacy){var0=Class.forName("com.atsuishio.superbwarfare.api.event.ShootEvent");}
            Method var1 = findMethod(var0, "getShooter", "shooter");
            Method var2 = findMethod(var0, "getData", "getGunData", "data");
            if (var1 != null) {
               addReflectListener(var0, var2x -> onSuperbWarfareShoot(var2x, var1, var2));
               Bustling.LOGGER.info("[Bustling] Superb Warfare ShootEvent hitscan bridge enabled");
            }
         } catch (Throwable var3) {
         }
      }
   }

   private static <T extends Event> void addReflectListener(Class<?> var0, Consumer<Object> var1) {
      MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, (Class<T>)var0, var1::accept);
   }

   private record ComputedDamage(Method compute,java.lang.reflect.Field damage){}
   private static final ClassValue<Optional<ComputedDamage>> SBW_DATA=new ClassValue<>(){
      @Override protected Optional<ComputedDamage> computeValue(Class<?> type){
         try{
            Method compute=type.getMethod("compute");
            return Optional.of(new ComputedDamage(compute,compute.getReturnType().getField("damage")));
         }catch(ReflectiveOperationException ex){return Optional.empty();}
      }
   };
   private static Object damageValue(Object data,Method getter)throws ReflectiveOperationException {
      if(getter!=null)return getter.invoke(data);
      var a=SBW_DATA.get(data.getClass()).orElse(null);
      return a==null?null:a.damage.get(a.compute.invoke(data));
   }
   private static void onSuperbWarfareShoot(Object var0, Method var1, Method var2) {
      try {
         if (var1.invoke(var0) instanceof LivingEntity var4 && !var4.level().isClientSide) {
            if (var4.level() instanceof ServerLevel var5 && active(var5)) {
               float var15 = OpenWeapons.config().projectileBaseDamage;
               if (var2 != null) {
                  try {
                     Object var7 = var2.invoke(var0);
                     if (var7 != null) {
                        Method var8 = DAMAGE.computeIfAbsent(var7.getClass(),k->Optional.ofNullable(findMethod(k,"damage","getDamage"))).orElse(null);
                        if (damageValue(var7,var8) instanceof Number var10 && Float.isFinite(var10.floatValue()) && var10.floatValue() > 0.5F) {
                           var15 = Compat1201.clamp(var10.floatValue(), 1.0F, 80.0F);
                        }
                     }
                  } catch (Throwable var12) {
                  }
               }

               OpenWeaponCombat.PendingHitscan var16 = new OpenWeaponCombat.PendingHitscan(
                  var5.dimension().location().toString(), var4.getId(), var4.getEyePosition(), var4.getViewVector(1.0F).normalize(), var15, var5.getGameTime()
               );
               synchronized (PENDING_HITSCANS) {
                  expireFired(var16.dim,var16.gameTime);
                  for(var it=recent.iterator();it.hasNext();) {
                     Fired p=it.next();
                     if(p.dim.equals(var16.dim)&&p.owner==var16.shooterId&&var16.gameTime>=p.tick&&var16.gameTime-p.tick<=2){it.remove();return;}
                  }
                  PENDING_HITSCANS.addLast(var16);

                  while (PENDING_HITSCANS.size() > 32) {
                     Compat1201.removeFirst(PENDING_HITSCANS);
                  }
               }
            }
         }
      } catch (Throwable var14) {
      }
   }

   private static void markHitscanMatched(String var0, int var1, long var2) {
      if (var1 >= 0) {
         synchronized (PENDING_HITSCANS) {
            expireFired(var0,var2);
            Fired shot=new Fired(var0,var1,var2);
            if (!observedShots.add(shot)) return;
            if (observedShots.size()>128) Compat1201.removeFirst(observedShots);
            if (!PENDING_HITSCANS.isEmpty()) {
               for (OpenWeaponCombat.PendingHitscan var6 : PENDING_HITSCANS) {
                  if (!var6.matchedProjectile && var6.shooterId == var1 && var0.equals(var6.dim) && Math.abs(var2 - var6.gameTime) <= 2L) {
                     var6.matchedProjectile = true;
                     return;
                  }
               }
            }
            if (recent.size() >= 128) Compat1201.removeFirst(recent);
            recent.addLast(shot);
         }
      }
   }

   private static void flushServerPendingHitscans(MinecraftServer var0) {
      ArrayList<PendingHitscan> var1 = null;
      synchronized (PENDING_HITSCANS) {
         if (PENDING_HITSCANS.isEmpty()) {
            return;
         }

         Iterator var3 = PENDING_HITSCANS.iterator();

         while (var3.hasNext()) {
            OpenWeaponCombat.PendingHitscan var4 = (OpenWeaponCombat.PendingHitscan)var3.next();
            ServerLevel var5 = findServerLevel(var0, var4.dim);
            if (var5 != null && !var4.matchedProjectile) {
               long var6 = var5.getGameTime() - var4.gameTime;
               if (var6 < 0L || var6 > 8L) {
                  var3.remove();
               } else if (var6 >= 2L) {
                  var3.remove();
                  if (var1 == null) {
                     var1 = new ArrayList();
                  }

                  var1.add(var4);
               }
            } else {
               var3.remove();
            }
         }
      }

      if (var1 != null) {
         for (OpenWeaponCombat.PendingHitscan var14 : var1) {
            ServerLevel var15 = findServerLevel(var0, var14.dim);
            if (var15 != null) {
               Entity var16 = var15.getEntity(var14.shooterId);
               if (var16 != null) {
                  Vec3 var17 = var14.eye.add(var14.dir.scale(96.0));
                  BlockHitResult var7 = var15.clip(new ClipContext(var14.eye, var17, Block.COLLIDER, Fluid.NONE, var16));
                  if (var7.getType() != Type.MISS) {
                     var17 = var7.getLocation();
                  }

                  AABB var8 = new AABB(var14.eye, var17).inflate(0.15);

                  for (Entity var10 : var15.getEntities(var16, var8, var0x -> var0x.getRootVehicle()!=var16.getRootVehicle() && var0x.isPickable() && !var0x.isSpectator())) {
                     Optional var11 = var10.getBoundingBox().clip(var14.eye, var17);
                     if (var11.isPresent()) {
                        var17 = (Vec3)var11.get();
                     }
                  }

                  OpenWeaponCombat.ProjStats var18 = new OpenWeaponCombat.ProjStats(var14.damage, 1.5F, 0.7F, false, 0.0F, 0.0F, var14.damage >= 10.0F, false);
                  int var19=nextSynthetic.getAndUpdate(id->id==Integer.MIN_VALUE?-900000000:id-1);
                  if (ServerCrowdCompute.combatActive() && !ServerCrowdCompute.GROUPS.isEmpty()) {
                     applyServerSegmentAgainstGroups(var15, var16, var14.shooterId, var14.eye, var17, var14.dir, var18, null, null);
                  } else if (var0.isSingleplayer() && CompatState.localCombat) {
                     SP_RELAY.offer(
                        new OpenWeaponCombat.RelaySegment(
                           var14.dim, var19, null, var14.shooterId, var14.eye, var17, var14.dir, var18, System.currentTimeMillis()
                        )
                     );
                  }
               }
            }
         }
      }
   }

   private static ServerLevel findServerLevel(MinecraftServer var0, String var1) {
      for (ServerLevel var3 : var0.getAllLevels()) {
         if (var1.equals(var3.dimension().location().toString())) {
            return var3;
         }
      }

      return null;
   }

   static void pruneOldTraces(Map<Integer, OpenWeaponCombat.ProjTrace> var0, long var1) {
      var0.values().removeIf(trace->var1<trace.createdTick || var1-trace.lastSeenTick>100 || var1-trace.createdTick>400);
      while(var0.size()>=2048) {var it=var0.keySet().iterator();it.next();it.remove();}
   }

   static OpenWeaponCombat.ProjStats extractStats(Entity var0, Vec3 var1) {
      double var2 = var1 != null ? var1.length() : 0.0;
      if (!Double.isFinite(var2)) {
         var2 = 0.0;
      }

      float var5 = 1.5F;
      boolean var7 = false;
      float var8 = 0.0F;
      float var9 = 0.0F;
      boolean var10 = false;
      boolean var11 = true;
      float var4;
      float var6;
      if (var0 instanceof ThrownTrident) {
         var4 = 8.0F;
         var6 = 1.15F;
         var5 = 1.2F;
         var10 = true;
         var11 = false;
      } else if (var0 instanceof AbstractArrow var12) {
         double var13 = Math.max(1.5, var12.getBaseDamage());
         var4 = (float)Compat1201.clamp(Math.ceil(Math.max(1.0, var2) * var13) * (var12.isCritArrow() ? 1.35 : 1.0), 2.5, 28.0);
         var5 = 1.25F;
         var6 = (float)Compat1201.clamp(var2 * 0.45, 0.55, 1.85);
         var10 = var4 >= 10.0F;
         var11 = var12.getPierceLevel() <= 0;
      } else if(var0 instanceof net.minecraft.world.entity.projectile.SmallFireball) {
         var4=5;var6=.5f;var11=false;
      } else if (var0 instanceof net.minecraft.world.entity.projectile.LargeFireball || var0 instanceof net.minecraft.world.entity.projectile.WitherSkull) {
         var4 = 9.0F;
         var6 = 1.4F;
         var7 = true;
         var8 = 2.5F;
         var9 = 10.0F;
         var10 = true;
      } else if (var0 instanceof ThrowableItemProjectile) {
         var4 = 1.5F;
         var6 = 0.55F;
         var5 = 1.0F;
      } else {
         OpenWeaponCombat.ProjectileAccessor var22 = ACCESSOR_CACHE.computeIfAbsent(var0.getClass(), OpenWeaponCombat.ProjectileAccessor::inspect);
         float var14 = var22.readDamage(var0);
         float var15 = var22.readHeadshot(var0);
         float var16 = var22.readKnockback(var0);
         float var17 = var22.readExplosionRadius(var0);
         float var18 = var22.readExplosionDamage(var0);
         boolean var19 = var22.readExplosive(var0) || var17 > 0.25F || var18 > 0.5F;
         float var20 = var2 > 0.2
            ? (float)Compat1201.clamp(var2 * 3.5, (double)(OpenWeapons.config().projectileBaseDamage * 0.6F), 24.0)
            : OpenWeapons.config().projectileBaseDamage;
         var4 = var14 > 0.1F ? Compat1201.clamp(var14, 0.5F, 80.0F) : var20;
         var5 = var15 > 1.0F ? Compat1201.clamp(var15, 1.0F, 4.0F) : 1.5F;
         var6 = var16 >= 0.0F ? Compat1201.clamp(var16, 0.05F, 3.0F) : (float)Compat1201.clamp(Math.max(0.6, var2 * 0.35), 0.5, 1.6);
         var7 = var19;
         var8 = var17 > 0.0F ? Compat1201.clamp(var17, 0.0F, 12.0F) : (var19 ? 3.0F : 0.0F);
         var9 = var18 > 0.0F ? Compat1201.clamp(var18, 0.0F, 80.0F) : (var19 ? Math.max(var4, 12.0F) : 0.0F);
         var10 = var4 >= 10.0F || var19;
      }

      OpenWeapons.ProjectileRule var21 = OpenWeapons.matchProjectileRule(var0);
      if (var21 != null) {
         if (var21.damage != null && Float.isFinite(var21.damage)) {
            var4 = Compat1201.clamp(var21.damage, 0.25F, 80.0F);
         }

         if (var21.headshotMultiplier != null && Float.isFinite(var21.headshotMultiplier)) {
            var5 = Compat1201.clamp(var21.headshotMultiplier, 1.0F, 5.0F);
         }

         if (var21.knockback != null && Float.isFinite(var21.knockback)) {
            var6 = Compat1201.clamp(var21.knockback, 0.0F, 5.0F);
         }

         if (var21.explosive != null) {
            var7 = var21.explosive;
         }

         if (var21.explosionRadius != null && Float.isFinite(var21.explosionRadius)) {
            var8 = Compat1201.clamp(var21.explosionRadius, 0.0F, 12.0F);
         }

         if (var21.explosionDamage != null && Float.isFinite(var21.explosionDamage)) {
            var9 = Compat1201.clamp(var21.explosionDamage, 0.0F, 80.0F);
         }

         if (var21.allowDismember != null) {
            var10 = var21.allowDismember;
         }

         if (var21.discardOnHit != null) {
            var11 = var21.discardOnHit;
         }
      }

      return new OpenWeaponCombat.ProjStats(var4, var5, var6, var7, var8, var9, var10, var11);
   }

   static Entity resolveOwner(Entity var0) {
      if (var0 instanceof Projectile var2) {
         return var2.getOwner();
      } else if (var0 == null) {
         return null;
      } else {
         OpenWeaponCombat.ProjectileAccessor var1 = ACCESSOR_CACHE.computeIfAbsent(var0.getClass(), OpenWeaponCombat.ProjectileAccessor::inspect);
         return var1.readOwner(var0);
      }
   }

   private static Method findMethod(Class<?> var0, String... var1) {
      for (String var5 : var1) {
         try {
            Method var6 = var0.getMethod(var5);
            var6.setAccessible(true);
            return var6;
         } catch (NoSuchMethodException var7) {
         }
      }

      return null;
   }

   private static final class PendingHitscan {
      final String dim;
      final int shooterId;
      final Vec3 eye;
      final Vec3 dir;
      final float damage;
      final long gameTime;
      boolean matchedProjectile;

      PendingHitscan(String var1, int var2, Vec3 var3, Vec3 var4, float var5, long var6) {
         this.dim = var1;
         this.shooterId = var2;
         this.eye = var3;
         this.dir = var4;
         this.damage = var5;
         this.gameTime = var6;
      }
   }

   record ProjStats(float damage, float headMult, float kb, boolean explosive, float expRadius, float expDamage, boolean allowDismember, boolean discardOnHit) {
   }

   static final class ProjTrace {
      final int entityId;
      final UUID uuid;
      final String dim;
      Vec3 lastPos;
      Vec3 lastVel;
      int ownerId;
      long createdTick;
      long lastSeenTick;
      boolean impactSwept;
      boolean discarded;
      OpenWeaponCombat.ProjStats stats;
      final Set<String> hitActors = new HashSet<>();

      ProjTrace(int var1, UUID var2, String var3, Vec3 var4, Vec3 var5, int var6, long var7, OpenWeaponCombat.ProjStats var9) {
         this.entityId = var1;
         this.uuid = var2;
         this.dim = var3;
         this.lastPos = var4;
         this.lastVel = var5;
         this.ownerId = var6;
         this.createdTick = var7;
         this.lastSeenTick = var7;
         this.stats = var9;
      }
   }

   private static final class ProjectileAccessor {
      private final Method mDamage;
      private final Method mDamageVec;
      private final Field fDamage;
      private final Method mHeadshot;
      private final Field fHeadshot;
      private final Method mKnockback;
      private final Field fKnockback;
      private final Method mExplosive;
      private final Field fExplosive;
      private final Method mExpRadius;
      private final Field fExpRadius;
      private final Method mExpDamage;
      private final Field fExpDamage;
      private final Method mOwner;

      private ProjectileAccessor(
         Method var1,
         Method var2,
         Field var3,
         Method var4,
         Field var5,
         Method var6,
         Field var7,
         Method var8,
         Field var9,
         Method var10,
         Field var11,
         Method var12,
         Field var13,
         Method var14
      ) {
         this.mDamage = var1;
         this.mDamageVec = var2;
         this.fDamage = var3;
         this.mHeadshot = var4;
         this.fHeadshot = var5;
         this.mKnockback = var6;
         this.fKnockback = var7;
         this.mExplosive = var8;
         this.fExplosive = var9;
         this.mExpRadius = var10;
         this.fExpRadius = var11;
         this.mExpDamage = var12;
         this.fExpDamage = var13;
         this.mOwner = var14;
      }

      static OpenWeaponCombat.ProjectileAccessor inspect(Class<?> var0) {
         Method var1 = findNoArgNumeric(var0, "getDamage", "damage", "getBaseDamage", "getBulletDamage");
         Method var2 = findVec3Numeric(var0, "getDamage");
         Field var3 = findNumericField(var0, "damage", "baseDamage", "bulletDamage");
         Method var4 = findNoArgNumeric(var0, "getHeadshot", "getHeadShot", "getHeadshotMultiplier", "headshot");
         Field var5 = findNumericField(var0, "headShot", "headshot", "headshotMultiplier", "headShotMultiplier");
         Method var6 = findNoArgNumeric(var0, "getKnockback", "knockback");
         Field var7 = findNumericField(var0, "knockback", "knockBack");
         Method var8 = findNoArgBool(var0, "isExplosive", "isExplosion", "getExplosion");
         Field var9 = findBoolField(var0, "explosion", "explosive", "isExplosive", "canExplode");
         Method var10 = findNoArgNumeric(var0, "getExplosionRadius", "explosionRadius", "getBlastRadius");
         Field var11 = findNumericField(var0, "explosionRadius", "blastRadius", "explodeRadius");
         Method var12 = findNoArgNumeric(var0, "getExplosionDamage", "explosionDamage", "getBlastDamage");
         Field var13 = findNumericField(var0, "explosionDamage", "blastDamage", "explodeDamage");
         Method var14 = OpenWeaponCombat.findMethod(var0, "getOwner", "getShooter", "getEffectSource");
         return new OpenWeaponCombat.ProjectileAccessor(var1, var2, var3, var4, var5, var6, var7, var8, var9, var10, var11, var12, var13, var14);
      }

      float readDamage(Entity var1) {
         float var2 = invokeFloat(this.mDamage, var1, -1.0F);
         if (var2 > 0.0F) {
            return var2;
         } else {
            if (this.mDamageVec != null) {
               try {
                  if (this.mDamageVec.invoke(var1, var1.position()) instanceof Number var4 && Float.isFinite(var4.floatValue()) && var4.floatValue() > 0.0F) {
                     return var4.floatValue();
                  }
               } catch (Throwable var5) {
               }
            }

            return readFieldFloat(this.fDamage, var1, -1.0F);
         }
      }

      float readHeadshot(Entity var1) {
         float var2 = invokeFloat(this.mHeadshot, var1, -1.0F);
         return var2 > 0.0F ? var2 : readFieldFloat(this.fHeadshot, var1, -1.0F);
      }

      float readKnockback(Entity var1) {
         float var2 = invokeFloat(this.mKnockback, var1, -1.0F);
         return var2 >= 0.0F ? var2 : readFieldFloat(this.fKnockback, var1, -1.0F);
      }

      boolean readExplosive(Entity var1) {
         if (this.mExplosive != null) {
            try {
               if (Boolean.TRUE.equals(this.mExplosive.invoke(var1))) {
                  return true;
               }
            } catch (Throwable var3) {
            }
         }

         if (this.fExplosive != null) {
            try {
                  return Boolean.TRUE.equals(this.fExplosive.get(var1));
            } catch (Throwable var4) {
            }
         }

         return false;
      }

      float readExplosionRadius(Entity var1) {
         float var2 = invokeFloat(this.mExpRadius, var1, -1.0F);
         return var2 > 0.0F ? var2 : readFieldFloat(this.fExpRadius, var1, -1.0F);
      }

      float readExplosionDamage(Entity var1) {
         float var2 = invokeFloat(this.mExpDamage, var1, -1.0F);
         return var2 > 0.0F ? var2 : readFieldFloat(this.fExpDamage, var1, -1.0F);
      }

      Entity readOwner(Entity var1) {
         if (this.mOwner == null) {
            return null;
         } else {
            try {
               return this.mOwner.invoke(var1) instanceof Entity var3 ? var3 : null;
            } catch (Throwable var4) {
               return null;
            }
         }
      }

      private static float invokeFloat(Method var0, Object var1, float var2) {
         if (var0 == null) {
            return var2;
         } else {
            try {
               if (var0.invoke(var1) instanceof Number var4 && Float.isFinite(var4.floatValue())) {
                  return var4.floatValue();
               }
            } catch (Throwable var5) {
            }

            return var2;
         }
      }

      private static float readFieldFloat(Field var0, Object var1, float var2) {
         if (var0 == null) {
            return var2;
         } else {
            try {
               if (var0.get(var1) instanceof Number var4 && Float.isFinite(var4.floatValue())) {
                  return var4.floatValue();
               }
            } catch (Throwable var5) {
            }

            return var2;
         }
      }

      private static Method findNoArgNumeric(Class<?> var0, String... var1) {
         for (String var5 : var1) {
            for (Class var6 = var0; var6 != null && var6 != Object.class; var6 = var6.getSuperclass()) {
               try {
                  Method var7 = var6.getDeclaredMethod(var5);
                  Class var8 = var7.getReturnType();
                  if (var8 == float.class || var8 == double.class || var8 == int.class || Number.class.isAssignableFrom(var8)) {
                     var7.setAccessible(true);
                     return var7;
                  }
               } catch (NoSuchMethodException var9) {
               }
            }
         }

         return null;
      }

      private static Method findVec3Numeric(Class<?> var0, String var1) {
         for (Class var2 = var0; var2 != null && var2 != Object.class; var2 = var2.getSuperclass()) {
            try {
               Method var3 = var2.getDeclaredMethod(var1, Vec3.class);
               Class var4 = var3.getReturnType();
               if (var4 == float.class || var4 == double.class || var4 == int.class || Number.class.isAssignableFrom(var4)) {
                  var3.setAccessible(true);
                  return var3;
               }
            } catch (NoSuchMethodException var5) {
            }
         }

         return null;
      }

      private static Method findNoArgBool(Class<?> var0, String... var1) {
         for (String var5 : var1) {
            for (Class var6 = var0; var6 != null && var6 != Object.class; var6 = var6.getSuperclass()) {
               try {
                  Method var7 = var6.getDeclaredMethod(var5);
                  if (var7.getReturnType() == boolean.class || var7.getReturnType() == Boolean.class) {
                     var7.setAccessible(true);
                     return var7;
                  }
               } catch (NoSuchMethodException var8) {
               }
            }
         }

         return null;
      }

      private static Field findNumericField(Class<?> var0, String... var1) {
         for (String var5 : var1) {
            for (Class var6 = var0; var6 != null && var6 != Object.class; var6 = var6.getSuperclass()) {
               try {
                  Field var7 = var6.getDeclaredField(var5);
                  Class var8 = var7.getType();
                  if (var8 == float.class || var8 == double.class || var8 == int.class || Number.class.isAssignableFrom(var8)) {
                     var7.setAccessible(true);
                     return var7;
                  }
               } catch (NoSuchFieldException var9) {
               }
            }
         }

         return null;
      }

      private static Field findBoolField(Class<?> var0, String... var1) {
         for (String var5 : var1) {
            for (Class var6 = var0; var6 != null && var6 != Object.class; var6 = var6.getSuperclass()) {
               try {
                  Field var7 = var6.getDeclaredField(var5);
                  if (var7.getType() == boolean.class || var7.getType() == Boolean.class) {
                     var7.setAccessible(true);
                     return var7;
                  }
               } catch (NoSuchFieldException var8) {
               }
            }
         }

         return null;
      }
   }

   record RelaySegment(String dim, int entityId, UUID uuid, int ownerId, Vec3 prev, Vec3 end, Vec3 vel, OpenWeaponCombat.ProjStats stats, long timeMs) {
   }
}
