package dev.bustling;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.WalkAnimationState;

public final class MobMotion {
   private static final Map<String, Map<Integer, MobMotion.Slot>> INSTANCES = new HashMap<>();
   private static long lastPrune = Long.MIN_VALUE;
   private static Object world;
   private static final Map<Entity, MobMotion.Clock> CLOCKS = new WeakHashMap<>();
   private static final Map<Class<?>, MobMotion.Npc> ADAPTERS = new WeakHashMap<>();
   private static final Map<Class<?>, Method> EYES = new WeakHashMap<>();
   private static final String NPC_VISUAL = "BustlingCustomNpcVisual";
   private static final String NPC_DISPLAY_ONLY = "BustlingNpcDisplayOnly";
   private static final String OVERLAY = "GlowTexture";
   private static final String GLOW = "OverlayGlowing";
   private static final Map<Class<?>, MobMotion.WalkState> WALKS = new WeakHashMap<>();

   private MobMotion() {
   }

   public static void clear() {
      world = null;
      CLOCKS.clear();
      INSTANCES.clear();
      lastPrune = Long.MIN_VALUE;
      MobLibrary.clearProtos();
   }

   public static void dropGroup(String var0) {
      Map<Integer, MobMotion.Slot> var1 = INSTANCES.remove(var0);
      if (var1 != null) {
         for (MobMotion.Slot var2 : var1.values()) {
            CLOCKS.remove(var2.entity);
         }
      }
   }

   private static void context() {
      ClientLevel var0 = Minecraft.getInstance().level;
      if (world != var0) {
         world = var0;
         CLOCKS.clear();
         INSTANCES.clear();
         MobLibrary.clearProtos();
         lastPrune = Long.MIN_VALUE;
      }

      if (var0 != null) {
         long var1 = Minecraft.getInstance().level.getGameTime();
         if (var1 % 100L == 0L && lastPrune != var1) {
            lastPrune = var1;

            for (Map<Integer, MobMotion.Slot> var3 : INSTANCES.values()) {
               var3.values().removeIf(var2 -> var1 - var2.seen > 200L);
            }

            INSTANCES.values().removeIf(Map::isEmpty);
         }
      }
   }

   public static Entity instance(String var0, int var1, String var2, String var3) {
      context();
      Map var4 = INSTANCES.computeIfAbsent(var0, var0x -> new HashMap<>());
      String var5 = var3 == null ? "" : var3;
      MobMotion.Slot var6 = (MobMotion.Slot)var4.get(var1);
      if (var6 != null && var6.type.equals(var2) && var6.nbt.equals(var5)) {
         var6.seen = Minecraft.getInstance().level.getGameTime();
         return var6.entity;
      } else {
         Entity var7 = var5.isBlank() ? MobLibrary.spawn(var2) : MobLibrary.spawnFrom(var2, var5);
         if (var7 != null) {
            var4.put(var1, new MobMotion.Slot(var2, var5, var7));
         }

         return var7;
      }
   }

   private static MobMotion.Npc npc(Entity var0) {
      return ADAPTERS.computeIfAbsent(var0.getClass(), MobMotion.Npc::new);
   }

   public static CompoundTag capture(Entity var0, CompoundTag var1) {
      context();
      MobMotion.Npc var2 = npc(var0);
      if (!var2.supported) {
         CompoundTag var10 = var1.copy();

         String[] var15;
         for (String var12 : var15 = new String[]{"UUID", "Pos", "Motion", "Rotation", "Passengers", "Leash", "Brain", "PortalCooldown", "Dimension"}) {
            var10.remove(var12);
         }

         return var10;
      } else {
         CompoundTag var3 = new CompoundTag();

         String[] var7;
         for (String var4 : var7 = new String[]{"Color", "Size", "Variant", "IsBaby", "HandItems", "ArmorItems"}) {
            if (var1.contains(var4)) {
               var3.put(var4, var1.get(var4).copy());
            }
         }

         CompoundTag var11;
         try {
            var11 = (CompoundTag)var2.write.invoke(var0);
            if (var11 == null) {
               throw new IllegalStateException("Empty NPC visual snapshot");
            }
         } catch (IllegalStateException | ReflectiveOperationException var9) {
            var11 = var2.display.snapshot(var0, var1);
            if (var1.contains("NpcModelData", 10)) {
               var11.put("ModelData", var1.getCompound("NpcModelData").copy());
            }

            var3.putBoolean("BustlingNpcDisplayOnly", true);
         }

         var2.display.captureLayers(var0, var11, var1);
         var3.put("BustlingCustomNpcVisual", var11);

         try {
            var3.putInt("BustlingNpcAnimation", var2.current.getInt(var0));
            var3.putInt("BustlingAnimationElapsed", Math.max(0, var0.tickCount - var2.start.getInt(var0)));
            if (var2.getAnimation != null) {
               var3.putInt("BustlingNpcAnimationType", ((Number)var2.getAnimation.invoke(var2.ais.get(var0))).intValue());
            }
         } catch (ReflectiveOperationException var8) {
         }

         return var3;
      }
   }

   public static void load(Entity var0, CompoundTag var1) {
      MobMotion.Npc var2 = npc(var0);
      if (var2.supported && var1.contains("BustlingCustomNpcVisual")) {
         CompoundTag var3 = var1.getCompound("BustlingCustomNpcVisual");
         boolean var4 = var1.getBoolean("BustlingNpcDisplayOnly");

         try {
            if (!var4) {
               var2.read.invoke(var0, var3);
            }
         } catch (ReflectiveOperationException var8) {
            var4 = true;
         }

         if (var4) {
            if (var2.loadModel != null && var3.contains("ModelData", 10)) {
               try {
                  var2.loadModel.invoke(var2.model.get(var0), var3.getCompound("ModelData"));
               } catch (ReflectiveOperationException var7) {
               }
            }

            try {
               var2.display.restore(var0, var3);
            } catch (ReflectiveOperationException var6) {
            }
         }

         var2.display.restoreLayers(var0, var3, var1);

         try {
            if (var1.contains("BustlingNpcAnimation", 99)) {
               var2.set.invoke(var0, var1.getInt("BustlingNpcAnimation"));
               var2.start.setInt(var0, var0.tickCount - var1.getInt("BustlingAnimationElapsed"));
            }

            if (var2.setAnimation != null && var1.contains("BustlingNpcAnimationType", 99)) {
               var2.setAnimation.invoke(var2.ais.get(var0), var1.getInt("BustlingNpcAnimationType"));
            }
         } catch (ReflectiveOperationException var5) {
         }
      } else {
         var0.load(var1);
      }
   }

   private static boolean walkingAnimation(int var0) {
      return var0 == 3 || var0 == 4 || var0 == 5 || var0 == 6 || var0 == 7;
   }

   private static void stopWalk(Entity var0) {
      var0.setDeltaMovement(0.0, 0.0, 0.0);
      if (var0 instanceof LivingEntity var1) {
         MobMotion.WalkState var2 = WALKS.computeIfAbsent(var1.walkAnimation.getClass(), MobMotion.WalkState::new);
         if (var2.ready) {
            var2.restore(var1.walkAnimation, var1.walkAnimation.position(), 0.0F, 0.0F);
         } else {
            var1.walkAnimation.setSpeed(0.0F);
         }
      }
   }

   private static void pause(Entity var0) {
      stopWalk(var0);
      MobMotion.Npc var1 = npc(var0);
      if (var1.supported && var1.nestedEntity != null) {
         try {
            Object var2 = var1.model.get(var0);
            Object var4;
            if (var2 != null && (var4 = var1.nestedEntity.invoke(var2, var0)) instanceof Entity) {
               Entity var3 = (Entity)var4;
               if (var3 != var0) {
                  stopWalk(var3);
               }
            }
         } catch (ReflectiveOperationException var5) {
         }
      }
   }

   public static void animate(Entity var0, CrowdData.Emitter var1, CrowdSampler.Ghost var2) {
      if (WorldSystem.enabled) {
         Minecraft var3 = Minecraft.getInstance();
         if (var3.level != null) {
            context();
            if (!CrowdNavigation.activeAnimation(var2.x(), var2.y(), var2.z(), var1, var2)) {
               MobMotion.Clock var31 = CLOCKS.get(var0);
               if (var31 != null && !var31.paused) {
                  var31.paused = true;
                  pause(var0);
               }
            } else {
               MobMotion.Clock var4 = CLOCKS.computeIfAbsent(var0, var0x -> new MobMotion.Clock());
               long var5 = var3.level.getGameTime();
               if (var4.tick != var5) {
                  boolean var7 = var4.paused;
                  var4.paused = false;
                  MobMotion.Npc var8 = npc(var0);
                  long var9 = var4.tick != Long.MIN_VALUE && !var7 ? Math.max(1L, Math.min(4L, var5 - var4.tick)) : 1L;
                  double var11 = var4.tick != Long.MIN_VALUE && !var7 ? (var2.x() - var4.x) / var9 : 0.0;
                  double var13 = var4.tick != Long.MIN_VALUE && !var7 ? (var2.z() - var4.z) / var9 : 0.0;
                  double var15 = Math.hypot(var11, var13);
                  var4.x = var2.x();
                  var4.z = var2.z();
                  var0.setDeltaMovement(var11, 0.0, var13);
                  if (var4.tick == Long.MIN_VALUE && var8.supported) {
                     try {
                        var4.idle = var8.current.getInt(var0);
                     } catch (IllegalAccessException var29) {
                     }
                  }

                  var4.tick = var5;
                  var0.tickCount = var0.tickCount + (int)Math.min(2147483647L, var9);
                  if (var8.supported && var0 instanceof LivingEntity var17) {
                     CrowdNavigation.animateWalk(var17.walkAnimation, (float)Math.min(1.0, var15 * 4.0), 0.4F, var1, var2);
                  }

                  if (var8.supported) {
                     try {
                        var8.total.setLong(var0, var8.total.getLong(var0) + var9);
                        int var18 = var2.move() > 0.06F && !walkingAnimation(var4.idle) ? 0 : var4.idle;
                        if (var8.current.getInt(var0) != var18) {
                           var8.set.invoke(var0, var18);
                           var8.start.setInt(var0, var0.tickCount);
                        }

                        Object var19 = var8.model.get(var0);
                        if (var19 != null) {
                           if (var8.nestedEntity != null && var8.nestedEntity.invoke(var19, var0) instanceof Entity var21) {
                              var21.tickCount = var0.tickCount;
                              if (var8.copy != null && !var21.getClass().getName().startsWith("noppes.npcs.")) {
                                 var21.tick();
                              }

                              var21.setPos(var2.x(), var2.y(), var2.z());
                              if (var8.copy != null) {
                                 var8.copy.invoke(null, var0, var21);
                              }

                              if (var8.copy == null && var21 instanceof LivingEntity var22) {
                                 CrowdNavigation.animateWalk(var22.walkAnimation, (float)Math.min(1.0, var15 * 4.0), 0.4F, var1, var2);
                              }
                           }

                           if (var8.modelParts != null) {
                              Object var35 = var8.modelParts.get(var19);
                              if (var35 instanceof Iterable) {
                                 for (Object var39 : (Iterable)var35) {
                                    if (var39.getClass().getSimpleName().equals("ModelEyeData")) {
                                       Method var24 = EYES.get(var39.getClass());
                                       if (var24 == null) {
                                          var24 = var39.getClass().getMethod("update", LivingEntity.class);
                                          EYES.put(var39.getClass(), var24);
                                       }

                                       var24.invoke(var39, var0);
                                    }
                                 }
                              }
                           }
                        }
                     } catch (ReflectiveOperationException var30) {
                     }
                  } else if (var0 instanceof LivingEntity var32 && !var0.getClass().getName().startsWith("noppes.npcs.")) {
                     MobMotion.WalkState var33 = WALKS.computeIfAbsent(var32.walkAnimation.getClass(), MobMotion.WalkState::new);
                     float var36 = var32.walkAnimation.position();
                     float var38 = var32.walkAnimation.speed();
                     float var40 = var33.ready ? var33.old(var32.walkAnimation) : 0.0F;
                     double var41 = var0.getX();
                     double var25 = var0.getY();
                     double var27 = var0.getZ();
                     if (var33.ready) {
                        var0.tick();
                     }

                     var0.setPos(var41, var25, var27);
                     if (var33.ready) {
                        var33.restore(var32.walkAnimation, var36, var38, var40);
                     }

                     CrowdNavigation.animateWalk(var32.walkAnimation, (float)Math.min(1.0, var15 * 4.0), 0.4F, var1, var2);
                  }

                  if (var0 instanceof LivingEntity var34) {
                     var34.setYBodyRot(0.0F);
                     var34.yBodyRotO = 0.0F;
                     var34.yHeadRot = 0.0F;
                     var34.yHeadRotO = 0.0F;
                  }
               }
            }
         }
      }
   }

   private static final class Clock {
      long tick = Long.MIN_VALUE;
      double x;
      double z;
      int idle;
      boolean paused;
   }

   private static final class Npc {
      boolean supported;
      Method write;
      Method read;
      Method set;
      Method copy;
      Method nestedEntity;
      Method getAnimation;
      Method setAnimation;
      Method loadModel;
      Field current;
      Field start;
      Field total;
      Field model;
      Field ais;
      Field modelParts;
      MobMotion.NpcDisplay display;

      Npc(Class<?> var1) {
         try {
            if (!var1.getName().startsWith("noppes.npcs.")) {
               return;
            }

            this.write = var1.getMethod("writeSpawnData");
            this.read = var1.getMethod("readSpawnData", CompoundTag.class);
            this.set = var1.getMethod("setCurrentAnimation", int.class);
            this.current = var1.getField("currentAnimation");
            this.start = var1.getField("animationStart");
            this.total = var1.getField("totalTicksAlive");
            this.model = var1.getField("modelData");
            this.ais = var1.getField("ais");
            this.supported = true;
            this.display = new MobMotion.NpcDisplay(var1);
            this.loadModel = MobMotion.NpcDisplay.optional(this.model.getType(), "load", CompoundTag.class);

            try {
               this.getAnimation = this.ais.getType().getMethod("getAnimation");
               this.setAnimation = this.ais.getType().getMethod("setAnimation", int.class);
            } catch (ReflectiveOperationException var8) {
            }

            Method[] var5;
            for (Method var2 : var5 = this.model.getType().getMethods()) {
               if (var2.getName().equals("getEntity") && var2.getParameterCount() == 1 && var2.getParameterTypes()[0].isAssignableFrom(var1)) {
                  this.nestedEntity = var2;
                  break;
               }
            }

            try {
               this.modelParts = this.model.getType().getField("mpmParts");
            } catch (ReflectiveOperationException var7) {
            }

            try {
               this.copy = Class.forName("noppes.npcs.client.EntityUtil", false, var1.getClassLoader())
                  .getMethod("Copy", LivingEntity.class, LivingEntity.class);
            } catch (ReflectiveOperationException var6) {
            }
         } catch (ReflectiveOperationException var9) {
            this.supported = false;
         }
      }
   }

   private static final class NpcDisplay {
      private static final String[] DISPLAY_FIELDS = new String[]{
         "Name",
         "Title",
         "SkinUrl",
         "Texture",
         "CloakTexture",
         "GlowTexture",
         "OverlayGlowing",
         "UsingSkinUrl",
         "SkinUsername",
         "Size",
         "ShowName",
         "SkinColor",
         "NpcVisible",
         "NoLivingAnimation",
         "IsStatue"
      };
      final Field field;
      final Field cachedOverlay;
      final Method save;
      final Method read;
      final Method getTexture;
      final Method getGlow;
      final Method setTexture;
      final Method setGlow;

      NpcDisplay(Class<?> var1) {
         Field var2;
         try {
            var2 = var1.getField("display");
         } catch (NoSuchFieldException var6) {
            var2 = null;
         }

         this.field = var2;

         Field var3;
         try {
            var3 = var1.getField("textureGlowLocation");
         } catch (NoSuchFieldException var5) {
            var3 = null;
         }

         this.cachedOverlay = var3 != null && var3.getType() == ResourceLocation.class ? var3 : null;
         Class var4 = var2 == null ? null : var2.getType();
         this.save = optional(var4, "save", CompoundTag.class);
         this.read = optional(var4, "readToNBT", CompoundTag.class);
         this.getTexture = optional(var4, "getOverlayTexture");
         this.getGlow = optional(var4, "isOverlayGlowing");
         this.setTexture = optional(var4, "setOverlayTexture", String.class);
         this.setGlow = optional(var4, "setOverlayGlowing", boolean.class);
      }

      private static Method optional(Class<?> var0, String var1, Class<?>... var2) {
         if (var0 == null) {
            return null;
         } else {
            try {
               return var0.getMethod(var1, var2);
            } catch (NoSuchMethodException var3) {
               return null;
            }
         }
      }

      CompoundTag snapshot(Entity var1, CompoundTag var2) {
         if (this.save != null) {
            try {
               if (this.save.invoke(this.field.get(var1), new CompoundTag()) instanceof CompoundTag var10) {
                  return var10;
               }
            } catch (ReflectiveOperationException var8) {
            }
         }

         CompoundTag var9 = new CompoundTag();

         for (String var4 : DISPLAY_FIELDS) {
            if (var2.contains(var4)) {
               var9.put(var4, var2.get(var4).copy());
            }
         }

         return var9;
      }

      void captureLayers(Entity var1, CompoundTag var2, CompoundTag var3) {
         if (!var2.contains("GlowTexture") && var3.contains("GlowTexture")) {
            var2.put("GlowTexture", var3.get("GlowTexture").copy());
         }

         if (!var2.contains("OverlayGlowing") && var3.contains("OverlayGlowing")) {
            var2.put("OverlayGlowing", var3.get("OverlayGlowing").copy());
         }

         if (this.getTexture != null) {
            try {
               if (this.getTexture.invoke(this.field.get(var1)) instanceof String var5) {
                  var2.putString("GlowTexture", var5);
               }
            } catch (ReflectiveOperationException var7) {
            }
         }

         if (this.getGlow != null) {
            try {
               if (this.getGlow.invoke(this.field.get(var1)) instanceof Boolean var9) {
                  var2.putBoolean("OverlayGlowing", var9);
               }
            } catch (ReflectiveOperationException var6) {
            }
         }
      }

      void restore(Entity var1, CompoundTag var2) throws ReflectiveOperationException {
         if (this.read != null) {
            this.read.invoke(this.field.get(var1), var2);
         }
      }

      void restoreLayers(Entity var1, CompoundTag var2, CompoundTag var3) {
         CompoundTag var4 = var2.contains("GlowTexture", 8) ? var2 : var3;
         CompoundTag var5 = var2.contains("OverlayGlowing", 99) ? var2 : var3;
         if (this.setTexture != null && var4.contains("GlowTexture", 8)) {
            try {
               String var6 = var4.getString("GlowTexture");
               if (var6.isEmpty() || ResourceLocation.tryParse(var6) != null) {
                  this.setTexture.invoke(this.field.get(var1), var6);
                  if (this.cachedOverlay != null) {
                     this.cachedOverlay.set(var1, null);
                  }
               }
            } catch (ReflectiveOperationException var8) {
            }
         }

         if (this.setGlow != null && var5.contains("OverlayGlowing", 99)) {
            try {
               this.setGlow.invoke(this.field.get(var1), var5.getBoolean("OverlayGlowing"));
            } catch (ReflectiveOperationException var7) {
            }
         }
      }
   }

   private static final class Slot {
      final String type;
      final String nbt;
      final Entity entity;
      long seen;

      Slot(String var1, String var2, Entity var3) {
         this.type = var1;
         this.nbt = var2;
         this.entity = var3;
         this.seen = Minecraft.getInstance().level.getGameTime();
      }
   }

   private static final class WalkState {
      Method positionSet;
      Method oldGet;
      Method oldSet;
      Field position;
      Field speedOld;
      boolean ready;

      WalkState(Class<?> var1) {
         try {
            this.positionSet = var1.getMethod("setPosition", float.class);
            this.oldGet = var1.getMethod("getSpeedOld");
            this.oldSet = var1.getMethod("setSpeedOld", float.class);
            this.ready = true;
         } catch (ReflectiveOperationException var3) {
            try {
               this.position = var1.getDeclaredField("position");
               this.speedOld = var1.getDeclaredField("speedOld");
               this.position.setAccessible(true);
               this.speedOld.setAccessible(true);
               this.ready = true;
            } catch (RuntimeException | ReflectiveOperationException var2) {
               this.ready = false;
            }
         }
      }

      float old(Object var1) {
         try {
            return this.oldGet != null ? ((Number)this.oldGet.invoke(var1)).floatValue() : this.speedOld.getFloat(var1);
         } catch (ReflectiveOperationException var2) {
            return 0.0F;
         }
      }

      void restore(WalkAnimationState var1, float var2, float var3, float var4) {
         try {
            if (this.positionSet != null) {
               this.positionSet.invoke(var1, var2);
               this.oldSet.invoke(var1, var4);
            } else {
               this.position.setFloat(var1, var2);
               this.speedOld.setFloat(var1, var4);
            }

            var1.setSpeed(var3);
         } catch (ReflectiveOperationException var5) {
            this.ready = false;
         }
      }
   }
}
