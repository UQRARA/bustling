package dev.bustling;
import net.minecraftforge.event.TickEvent;

import dev.bustling.CrowdNavigation.ActiveActor;
import dev.bustling.CrowdRagdolls.ActorClip;
import dev.bustling.CrowdRagdolls.BloodKind;
import dev.bustling.CrowdRagdolls.HitCandidate;
import dev.bustling.CrowdRagdolls.PartType;
import dev.bustling.OpenWeaponCombat.ProjStats;
import dev.bustling.OpenWeaponCombat.ProjTrace;
import dev.bustling.OpenWeaponCombat.RelaySegment;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;

final class OpenWeaponCombatClient {
   private static final int MAX_TRACES = 2048;
   private static final int MAX_HITS_PER_PROJECTILE = 16;
   private static final Map<Integer, ProjTrace> CLIENT_TRACES = new HashMap<>();
   private static final Set<Integer> CLIENT_TERMINATED = new HashSet<>();
   private static final Map<Integer, Set<String>> CLIENT_HIT_HISTORY = new HashMap<>();
   private static final Map<Integer, Long> CLIENT_HIT_HISTORY_TICK = new HashMap<>();
   private static long lastLocalProjectileTick = Long.MIN_VALUE;

   private static boolean initialized;

   private OpenWeaponCombatClient() {
   }

   static void init(IEventBus var0) {
      if (!initialized) {
         initialized = true;
         SkinPackNetwork.clientReceiver=ClientSkinPacks::receivePart;
         MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event)->{clearClient();TaczEquipment.clearSoundProxies();});
         MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, OpenWeaponCombatClient::onClientEntityJoin);
         MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, OpenWeaponCombatClient::onClientProjectileImpact);
         MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, OpenWeaponCombatClient::onClientEntityLeave);
         MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event)->{ if (event.phase == TickEvent.Phase.START) ShotProof.prime(Minecraft.getInstance()); });
         MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event)->{ if (event.phase == TickEvent.Phase.END) tickHitscanFirearm(Minecraft.getInstance()); });
      }
   }

   static Object hitStamp(Map<?,?> history,Object actor,BloodKind type){
      return type==BloodKind.PROJECTILE?null:history.get(actor);
   }
   static void clearClient() {
      TaczProfile.clearProfiles();
      clearCombatState();
   }

   private static void clearCombatState() {
      CompatState.localCombat=false;ShotProof.clear();CLIENT_TRACES.clear();
      CLIENT_HIT_HISTORY.clear();
      CLIENT_TERMINATED.clear();
      CLIENT_HIT_HISTORY_TICK.clear();
      OpenWeaponCombat.clearSpRelay();
      lastLocalProjectileTick = Long.MIN_VALUE;

   }

   private static void onClientEntityJoin(EntityJoinLevelEvent var0) {
      Level var1 = var0.getLevel();
      if (var1 != null && var1.isClientSide) {
         Entity var2 = var0.getEntity();
         if (OpenWeaponCombat.isTrackedProjectile(var2)) {
            Minecraft var3 = Minecraft.getInstance();
            if (var3.level == var1) {
               Entity var4 = OpenWeaponCombat.resolveOwner(var2);
               int var5 = var4 != null ? var4.getId() : -1;
               if (var3.player != null && var5 == var3.player.getId()) {
                  lastLocalProjectileTick = var1.getGameTime();
               }

               if (CrowdRagdolls.combatActive() && !WorldSystem.serverComputeActive) {
                  if (!CrowdRagdolls.BULLETS.containsKey(var2.getId()) && !CrowdRagdolls.CROWD_FIRED_PROJ.containsKey(var2.getUUID())) {
                     Vec3 var6 = var2.position();
                     Vec3 var7 = var2.getDeltaMovement();
                     String var8 = var1.dimension().location().toString();
                     long var9 = var1.getGameTime();
                     ProjStats var11 = OpenWeaponCombat.extractStats(var2, var7);
                     if (CLIENT_TRACES.size() >= 2048) {
                        OpenWeaponCombat.pruneOldTraces(CLIENT_TRACES, var9);
                     }

                     ProjTrace var12 = new ProjTrace(var2.getId(), var2.getUUID(), var8, var6, var7, var5, var9, var11);
                     CLIENT_TRACES.put(var2.getId(), var12);
                     if (var4 instanceof LivingEntity var13) {
                        Vec3 var14 = var13.getEyePosition();
                        double var15 = var14.distanceToSqr(var6);
                        if (var15 > 0.04 && var15 <= 36.0) {
                           sweepClientSegment(var3, var2, var12.entityId, var12.uuid, var5, var14, var6, var7, var11, true);
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private static void onClientProjectileImpact(ProjectileImpactEvent var0) {
      Projectile var1 = var0.getProjectile();
      if (var1 != null) {
         Level var2 = var1.level();
         if (var2 != null && var2.isClientSide && OpenWeaponCombat.isTrackedProjectile(var1)) {
            Minecraft var3 = Minecraft.getInstance();
            if (var3.level == var2 && CrowdRagdolls.combatActive() && !WorldSystem.serverComputeActive) {
               if (!CrowdRagdolls.BULLETS.containsKey(var1.getId()) && !CrowdRagdolls.CROWD_FIRED_PROJ.containsKey(var1.getUUID())) {
                  HitResult var4 = var0.getRayTraceResult();
                  Vec3 var5 = var4 != null ? var4.getLocation() : var1.position();
                  Vec3 var6 = var1.getDeltaMovement();
                  ProjTrace var7 = ensureClientTrace(var3.level, var1);
                  Vec3 var8 = var6.lengthSqr() > 1.0E-5 ? var6 : var7.lastVel;
                  var7.stats = OpenWeaponCombat.extractStats(var1, var8);
                  if (var5.distanceToSqr(var7.lastPos) > 1.0E-5) {
                     sweepClientSegment(var3, var1, var7.entityId, var7.uuid, var7.ownerId, var7.lastPos, var5, var8, var7.stats, true);
                  }

                  var7.lastPos = var5;
                  var7.impactSwept = true;
                  var7.lastSeenTick = var3.level.getGameTime();
               }
            }
         }
      }
   }

   private static void onClientEntityLeave(EntityLeaveLevelEvent var0) {
      Level var1 = var0.getLevel();
      if (var1 != null && var1.isClientSide) {
         Entity var2 = var0.getEntity();
         if (var2 != null) {
            ProjTrace var3=CLIENT_TRACES.get(var2.getId());
            if(var3==null||!var3.dim.equals(var1.dimension().location().toString())||!var3.uuid.equals(var2.getUUID()))return;
            CLIENT_TRACES.remove(var2.getId());
            if (var3 != null && !var3.discarded) {
               Minecraft var4 = Minecraft.getInstance();
               if (var4.level == var1 && CrowdRagdolls.combatActive() && !WorldSystem.serverComputeActive) {
                  if (!CrowdRagdolls.BULLETS.containsKey(var2.getId()) && !CrowdRagdolls.CROWD_FIRED_PROJ.containsKey(var2.getUUID())) {
                     Vec3 var5 = var2.position();
                     Vec3 var6 = var2.getDeltaMovement().lengthSqr() > 1.0E-5 ? var2.getDeltaMovement() : var3.lastVel;
                     var3.stats = OpenWeaponCombat.extractStats(var2, var6);
                     Vec3 var7 = OpenWeaponCombat.resolveFinalEndpoint(var1, var2, var3, var5, var6);
                     if (var7 != null && var7.distanceToSqr(var3.lastPos) > 1.0E-4) {
                        sweepClientSegment(var4, var2, var3.entityId, var3.uuid, var3.ownerId, var3.lastPos, var7, var6, var3.stats, false);
                     }

                     var3.discarded = true;
                  }
               }
            }
         }
      }
   }

   static void onClientTick(Minecraft var0) {
      CompatState.localCombat=var0!=null && var0.level!=null && var0.player!=null && CrowdRagdolls.combatActive() && !WorldSystem.serverComputeActive;
      if(var0==null||var0.player==null){clearClient();return;}
      if(!CrowdRagdolls.combatActive()){clearCombatState();return;}
      if (var0.level != null) {
         ClientLevel var1 = var0.level;
         long var2 = var1.getGameTime();
         long var4 = System.currentTimeMillis();
         if (WorldSystem.serverComputeActive) {
            if (!CLIENT_TRACES.isEmpty()) {
               CLIENT_TRACES.clear();
            }
         } else {
            if (!CrowdRagdolls.CROWD_FIRED_PROJ.isEmpty() && (var2 & 31L) == 0L) {
               CrowdRagdolls.CROWD_FIRED_PROJ.values().removeIf(var2x -> var4 > var2x);
            }

            if (!CLIENT_HIT_HISTORY_TICK.isEmpty() && (var2 & 31L) == 0L) {
               Iterator var6 = CLIENT_HIT_HISTORY_TICK.entrySet().iterator();

               while (var6.hasNext()) {
                  Entry var7 = (Entry)var6.next();
                  if (var2 < (Long)var7.getValue() || var2 - (Long)var7.getValue() > 100L) {
                     CLIENT_TERMINATED.remove(var7.getKey());
                     CLIENT_HIT_HISTORY.remove(var7.getKey());
                     var6.remove();
                  }
               }
            }

            String var17 = var1.dimension().location().toString();

            RelaySegment var18;
            while ((var18 = OpenWeaponCombat.pollSpRelay()) != null) {
               if (var4 - var18.timeMs() <= 2000L
                  && var17.equals(var18.dim())
                  && !CrowdRagdolls.BULLETS.containsKey(var18.entityId())
                  && (var18.uuid()==null || !CrowdRagdolls.CROWD_FIRED_PROJ.containsKey(var18.uuid()))) {
                  sweepClientSegment(var0, null, var18.entityId(), var18.uuid(), var18.ownerId(), var18.prev(), var18.end(), var18.vel(), var18.stats(), true);
               }
            }

            HashSet var8 = new HashSet();

            for (Entity var10 : var1.entitiesForRendering()) {
               if (OpenWeaponCombat.isTrackedProjectile(var10)
                  && !CrowdRagdolls.BULLETS.containsKey(var10.getId())
                  && !CrowdRagdolls.CROWD_FIRED_PROJ.containsKey(var10.getUUID())) {
                  int var11 = var10.getId();
                  var8.add(var11);
                  ProjTrace var12 = ensureClientTrace(var1, var10);
                  if (var12.ownerId < 0) {
                     Entity var13 = OpenWeaponCombat.resolveOwner(var10);
                     if (var13 != null) {
                        var12.ownerId = var13.getId();
                     }
                  }

                  Vec3 var22 = var10.position();
                  Vec3 var14 = var10.getDeltaMovement();
                  if (var14.lengthSqr() > 1.0E-5) {
                     var12.lastVel = var14;
                  }

                  Vec3 var15 = var14.lengthSqr() > 1.0E-5 ? var14 : var12.lastVel;
                  var12.lastSeenTick = var2;
                  if (var22.distanceToSqr(var12.lastPos) > 1.0E-5) {
                     sweepClientSegment(var0, var10, var11, var10.getUUID(), var12.ownerId, var12.lastPos, var22, var15, var12.stats, true);
                     var12.lastPos = var22;
                  } else if (var2 == var12.createdTick && var15.lengthSqr() > 0.02) {
                     Vec3 var16 = var22.add(var15.scale(0.35));
                     sweepClientSegment(var0, var10, var11, var10.getUUID(), var12.ownerId, var22, var16, var15, var12.stats, true);
                  }
               }
            }

            Iterator var19 = CLIENT_TRACES.entrySet().iterator();

            while (var19.hasNext()) {
               ProjTrace var20 = (ProjTrace)((Entry)var19.next()).getValue();
               if (!var8.contains(var20.entityId)) {
               // Unobserved disappearance may mean unload. Never synthesize a ray here.
                  var19.remove();
               }
            }
         }
      }
   }

   private static void tickHitscanFirearm(Minecraft var0) {
      if (var0 != null && var0.level != null && var0.screen == null && var0.player != null && CrowdRagdolls.combatActive()) {
         ClientLevel var1 = var0.level;
         long var2 = var1.getGameTime();
         ItemStack var6=var0.player.getMainHandItem();
         boolean shot=ShotProof.observe(var0.player,var6,var2);
         if(var2<lastLocalProjectileTick){lastLocalProjectileTick=Long.MIN_VALUE;}
         // Only a fresh native shot stamp or a verified ammo drop gets here. No wall-clock gate.
         if (!shot || var0.player.isSpectator() || !OpenWeapons.isHitscanFirearm(var6)) return;
         if (lastLocalProjectileTick!=Long.MIN_VALUE && var2-lastLocalProjectileTick<=2L) return;
         ResourceLocation var7 = BuiltInRegistries.ITEM.getKey(var6.getItem());
         String var8 = var7 != null ? var7.toString() : "";
         TaczProfile var9 = OpenWeapons.buildFirearmProfile(var8, var6, var6.getItem());


         Vec3 var12 = var0.player.getEyePosition(1.0F);
         Vec3 var13 = var0.player.getViewVector(1.0F).normalize();
         double var14 = 96.0;
         Vec3 var16 = var12.add(var13.scale(var14));
         BlockHitResult var17 = var1.clip(new ClipContext(var12, var16, Block.COLLIDER, Fluid.NONE, var0.player));
         if (var17.getType() != Type.MISS) {
            var14 = Math.min(var14, var12.distanceTo(var17.getLocation()));
         }

         Vec3 var18 = var12.add(var13.scale(var14));
         AABB var19 = new AABB(var12, var18).inflate(0.25);

         for (Entity var21 : var1.getEntities(var0.player, var19, var0x -> var0x.getRootVehicle()!=var0.player.getRootVehicle() && var0x.isPickable() && !var0x.isSpectator())) {
            Optional var22 = var21.getBoundingBox().clip(var12, var18);
            if (var22.isPresent()) {
               var14 = Math.min(var14, var12.distanceTo((Vec3)var22.get()));
            }
         }

         HitCandidate var23 = CrowdRagdolls.findClosestHit(var1,var12,var12.add(var13.scale(var14)),.14);
         if (var23 != null) {
            double var24 = var9.damage() * Math.max(1, var9.pellets());
            if (var23.part() == PartType.HEAD) {
               var24 = Math.min(80.0, var24 * 1.5);
            }

            CrowdRagdolls.applyImpact(
               var0, var23, var12, var13, var24, Math.max(0.45, var9.impulse() * 1.4), var24 >= 10.0, false, BloodKind.PROJECTILE
            );
         }
      }
   }

   private static ProjTrace ensureClientTrace(ClientLevel var0, Entity var1) {
      ProjTrace var2 = CLIENT_TRACES.get(var1.getId());
      if (var2 != null) {
         return var2;
      } else {
         Vec3 var3 = var1.position();
         Vec3 var4 = var1.getDeltaMovement();
         Vec3 var5 = new Vec3(var1.xo, var1.yo, var1.zo);
         if (var5.distanceToSqr(var3) < 1.0E-4 && var4.lengthSqr() > 1.0E-4) {
            var5 = var3.subtract(var4);
         }

         Entity var6 = OpenWeaponCombat.resolveOwner(var1);
         int var7 = var6 != null ? var6.getId() : -1;
         long var8 = var0.getGameTime();
         ProjTrace var10 = new ProjTrace(
            var1.getId(), var1.getUUID(), var0.dimension().location().toString(), var5, var4, var7, var8, OpenWeaponCombat.extractStats(var1, var4)
         );
         if(CLIENT_TRACES.size()>=2048)OpenWeaponCombat.pruneOldTraces(CLIENT_TRACES,var8);
         CLIENT_TRACES.put(var1.getId(),var10);
         return var10;
      }
   }

   static void sweepClientSegment(Minecraft var0, Entity var1, int var2, UUID var3, int var4, Vec3 var5, Vec3 var6, Vec3 var7, ProjStats var8, boolean var9) {
      if (CLIENT_TERMINATED.contains(var2)) return;
      if (var0.level != null && var5 != null && var6 != null && !(var5.distanceToSqr(var6) < 1.0E-6)) {
         Set var10 = CLIENT_HIT_HISTORY.get(var2);
         if (var10 == null || var10.size() < 16) {
            List var11 = CrowdRagdolls.tickActors(var0.level);
            if (!var11.isEmpty()) {
               Vec3 var12 = var6;
               BlockHitResult var13 = var0.level.clip(new ClipContext(var5, var6, Block.COLLIDER, Fluid.NONE, (Entity)(var1 != null ? var1 : var0.player)));
               if (var13.getType() != Type.MISS) {
                  var12 = var13.getLocation();
               }

               if (!(var12.distanceToSqr(var5) < 1.0E-6)) {
                  double var14 = OpenWeapons.config().projectileHitRadiusPadding;
                  double var16 = Math.min(var5.x, var12.x) - 1.8 - var14;
                  double var18 = Math.max(var5.x, var12.x) + 1.8 + var14;
                  double var20 = Math.min(var5.y, var12.y) - 3.6;
                  double var22 = Math.max(var5.y, var12.y) + 1.2;
                  double var24 = Math.min(var5.z, var12.z) - 1.8 - var14;
                  double var26 = Math.max(var5.z, var12.z) + 1.8 + var14;
                  ActiveActor var28 = null;
                  Vec3 var29 = null;
                  AABB var30 = null;
                  double var31 = Double.POSITIVE_INFINITY;
                  int var33 = 0;

                  for (int var34 = var11.size(); var33 < var34; var33++) {
                     ActiveActor var35 = (ActiveActor)var11.get(var33);
                     if (!(var35.x() < var16)
                        && !(var35.x() > var18)
                        && !(var35.z() < var24)
                        && !(var35.z() > var26)
                        && !(var35.y() < var20)
                        && !(var35.y() > var22)) {
                        String var36 = var35.emitter().id + "#" + var35.index();
                        if (var10 == null || !var10.contains(var36)) {
                           ActorClip var37 = CrowdRagdolls.clipActorWithMount(var35, var5, var12, var14);
                           if (var37 != null && var37.distSq() < var31) {
                              var31 = var37.distSq();
                              var28 = var35;
                              var29 = var37.hitPos();
                              var30 = var37.box();
                           }
                        }
                     }
                  }

                  if (var28 != null) {
                     // Mark first, before damage, explosions or asynchronous server disposal can re-enter.
                  if (var8.discardOnHit()) {
                     CLIENT_TERMINATED.add(var2);
                     ProjTrace trace = CLIENT_TRACES.get(var2);
                     if (trace != null && (var3==null || var3.equals(trace.uuid))) trace.discarded=true;
                  }
                  String var43 = var28.emitter().id + "#" + var28.index();
                     CLIENT_HIT_HISTORY.computeIfAbsent(var2, var0x -> new HashSet<>()).add(var43);
                     CLIENT_HIT_HISTORY_TICK.put(var2, var0.level.getGameTime());
                     Vec3 var44 = var12.subtract(var5);
                     if (var44.lengthSqr() < 1.0E-6) {
                        var44 = var7;
                     }

                     var44 = var44.lengthSqr() < 1.0E-6 ? new Vec3(0.0, 0.0, 1.0) : var44.normalize();
                     double var46 = (var29.y - var28.y()) / Math.max(0.5, (double)var28.height());
                     PartType var47 = var46 >= 0.78
                        ? PartType.HEAD
                        : (var46 <= 0.36 ? (ThreadLocalRandom.current().nextBoolean() ? PartType.LEFT_LEG : PartType.RIGHT_LEG) : PartType.TORSO);
                     double var38 = var8.damage();
                     if (var47 == PartType.HEAD) {
                        var38 = Math.min(80.0, var38 * Math.max(1.0, (double)var8.headMult()));
                     }

                     boolean var40 = var8.allowDismember() || var38 >= 10.0;
                     HitCandidate var41 = new HitCandidate(var28, null, null, var47, var29, var30, 0.0);
                     CrowdRagdolls.applyImpactLocal(
                        var0, var41, var5, var44, var38, var8.kb(), var40, var8.explosive(), BloodKind.PROJECTILE, var4, false, Float.NaN, false
                     );
                     if (var8.explosive() && var8.expRadius() > 0.5F) {
                        CrowdRagdolls.explodeAt(var0, var29, Math.max(2.5F, var8.expRadius()), Math.max((float)var38, var8.expDamage()));
                     }

                     if (var9 && var8.discardOnHit() && var3 != null) {
                        IntegratedServer var42 = var0.getSingleplayerServer();
                        if (var42 != null) {
                           var42.execute(() -> {
                              for (ServerLevel var3x : var42.getAllLevels()) {
                                 Entity var4x = var3x.getEntity(var3);
                                 if (var4x != null && var4x.isAlive()) {
                                    OpenWeaponCombat.markServerTraceDiscarded(var4x.getId());
                                    var4x.discard();
                                    break;
                                 }
                              }
                           });
                        }
                     }
                  }
               }
            }
         }
      }
   }
}
