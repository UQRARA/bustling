package dev.bustling;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.fml.ModList;

final class CreateObstacles {
   private final Map<Integer, CreateObstacles.Sample> previous = new HashMap<>();
   private final List<CreateObstacles.Obstacle> active = new ArrayList<>();
   private Boolean installed;
   private Class<?> contraptionType;
   private Level level;
   private CreateObstacles.Geometry geometry;
   static final CreateObstacles CLIENT = new CreateObstacles();

   void clear() {
      this.previous.clear();
      this.active.clear();
      this.level = null;
   }

   boolean hasNearbyStructures() {
      return !this.active.isEmpty();
   }

   private boolean isContraption(Entity var1) {
      return this.contraptionType != null && this.contraptionType.isInstance(var1);
   }

   void begin(Level var1, Vec3 var2, long var3, double var5, boolean var7) {
      this.active.clear();
      this.scan(var1, var2, var3, var5, var7);
   }

   void scan(Level var1, Vec3 var2, long var3, double var5, boolean var7) {
      if (var7) {
         this.level = null;
      } else {
         if (this.installed == null) {
            this.installed = ModList.get().isLoaded("create");
            if (this.installed) {
               try {
                  this.contraptionType = Class.forName("com.simibubi.create.content.contraptions.AbstractContraptionEntity");
                  Method var8 = this.contraptionType.getMethod("getContraption");
                  this.geometry = new CreateObstacles.Geometry(
                     var8, var8.getReturnType().getField("bounds"), this.contraptionType.getMethod("toGlobalVector", Vec3.class, float.class)
                  );
               } catch (LinkageError | ReflectiveOperationException var25) {
                  this.geometry = null;
               }
            }
         }

         if (this.contraptionType != null) {
            this.level = var1;
            double var26 = var5 + 30.0;
            AABB var10 = new AABB(var2.x - var26, var2.y - var26, var2.z - var26, var2.x + var26, var2.y + var26, var2.z + var26);

            for (Entity var11 : var1.getEntities((Entity)null, var10, this::isContraption)) {
               if (!var11.isRemoved()) {
                  CreateObstacles.Sample var13 = this.previous.get(var11.getId());
                  if (var13 == null || var13.tick != var3 || !PathBranches.inServerScope()) {
                     CreateObstacles.Footprint var14 = this.footprint(var11);
                     AABB var15 = var14.bounds;
                     if (!(var15.getXsize() <= 0.01) && !(var15.getYsize() <= 0.01) && !(var15.getZsize() <= 0.01)) {
                        CreateObstacles.Sample var16 = this.previous.put(var11.getId(), new CreateObstacles.Sample(var14, var3));
                        AABB var17 = null;
                        if (var16 != null && var3 - var16.tick <= 2L) {
                           Vec3 var18 = var15.getCenter().subtract(var16.footprint.bounds.getCenter());
                           double var19 = var14.corner.subtract(var16.footprint.corner).subtract(var18).length();
                           double var21 = var18.length() + var19;
                           if (var21 > 0.035) {
                              double var23 = 0.6 + Math.min(1.4, var21 * 3.0);
                              var17 = var15.expandTowards(
                                    Compat1201.clamp(var18.x * 8.0, -14.0, 14.0), Compat1201.clamp(var18.y * 8.0, -6.0, 6.0), Compat1201.clamp(var18.z * 8.0, -14.0, 14.0)
                                 )
                                 .inflate(var23, 0.25, var23);
                           }
                        }

                        this.active.add(new CreateObstacles.Obstacle(var15, var17, var17 == null ? Map.<BlockPos, Boolean>of() : new HashMap<BlockPos, Boolean>()));
                     }
                  }
               }
            }

            this.previous.values().removeIf(var2x -> var3 - var2x.tick > 2L);
         }
      }
   }

   private CreateObstacles.Footprint footprint(Entity var1) {
      CreateObstacles.Geometry var2 = this.geometry;
      if (var2 != null) {
         try {
            Object var3 = var2.contraption.invoke(var1);
            Object var5;
            if (var3 != null && (var5 = var2.bounds.get(var3)) instanceof AABB) {
               AABB var4 = (AABB)var5;
               Vec3 var6 = Vec3.ZERO;
               double var7 = Double.POSITIVE_INFINITY;
               double var9 = var7;
               double var11 = var7;
               double var13 = Double.NEGATIVE_INFINITY;
               double var15 = var13;
               double var17 = var13;

               for (int var19 = 0; var19 < 8; var19++) {
                  Vec3 var20 = (Vec3)var2.global
                     .invoke(
                        var1,
                        new Vec3((var19 & 1) == 0 ? var4.minX : var4.maxX, (var19 & 2) == 0 ? var4.minY : var4.maxY, (var19 & 4) == 0 ? var4.minZ : var4.maxZ),
                        1.0F
                     );
                  if (var19 == 0) {
                     var6 = var20;
                  }

                  var7 = Math.min(var7, var20.x);
                  var9 = Math.min(var9, var20.y);
                  var11 = Math.min(var11, var20.z);
                  var13 = Math.max(var13, var20.x);
                  var15 = Math.max(var15, var20.y);
                  var17 = Math.max(var17, var20.z);
               }

               return new CreateObstacles.Footprint(new AABB(var7, var9, var11, var13, var15, var17), var6);
            }
         } catch (RuntimeException | ReflectiveOperationException var21) {
         }
      }

      AABB var22 = var1.getBoundingBox();
      return new CreateObstacles.Footprint(var22, new Vec3(var22.minX, var22.minY, var22.minZ));
   }

   boolean nearby(AABB var1) {
      for (CreateObstacles.Obstacle var2 : this.active) {
         if (var2.solid.intersects(var1)) {
            return true;
         }
      }

      return false;
   }

   AABB threat(AABB var1) {
      for (CreateObstacles.Obstacle var2 : this.active) {
         if (var2.solid.intersects(var1)) {
            return var2.solid;
         }
      }

      for (CreateObstacles.Obstacle var4 : this.active) {
         if (var4.approaching != null && var4.approaching.intersects(var1) && this.visible(var1, var4)) {
            return var4.approaching;
         }
      }

      return null;
   }

   private boolean visible(AABB var1, CreateObstacles.Obstacle var2) {
      Vec3 var3 = new Vec3(var1.getCenter().x, var1.minY + var1.getYsize() * 0.84, var1.getCenter().z);
      return var2.sight.computeIfAbsent(BlockPos.containing(var3.scale(2.0)), var3x -> {
         AABB var4 = var2.solid;
         Vec3 var5 = var4.getCenter();
         Vec3 var6 = new Vec3(Compat1201.clamp(var3.x, var4.minX, var4.maxX), Compat1201.clamp(var3.y, var4.minY, var4.maxY), Compat1201.clamp(var3.z, var4.minZ, var4.maxZ));
         return !this.visibleRay(var3, var6.lerp(var5, 0.08)) && !this.visibleRay(var3, var5) ? false : true;
      });
   }

   private boolean visibleRay(Vec3 var1, Vec3 var2) {
      BlockHitResult var3 = this.level.clip(new ClipContext(var1, var2, Block.COLLIDER, Fluid.NONE, (net.minecraft.world.entity.Entity)null));
      return var3.getType() == Type.MISS || var1.distanceToSqr(var3.getLocation()) >= var1.distanceToSqr(var2) - 0.01;
   }

   boolean blocks(AABB var1, double var2, double var4, double var6) {
      if (this.active.isEmpty()) {
         return false;
      } else {
         AABB var8 = var1.expandTowards(var2, var4, var6);
         AABB var9 = var1.move(var2, var4, var6);
         Vec3 var10 = var1.getCenter();
         Vec3 var11 = var10.add(var2, var4, var6);

         for (CreateObstacles.Obstacle var12 : this.active) {
            AABB var14 = var12.solid;
            if (var14.intersects(var8)) {
               if (!var14.intersects(var1)) {
                  AABB var15 = var14.inflate(var1.getXsize() * 0.5, var1.getYsize() * 0.5, var1.getZsize() * 0.5);
                  if (var14.intersects(var9) || var15.clip(var10, var11).isPresent()) {
                     return true;
                  }
               } else if (var14.intersects(var9) && !this.movesOutward(var10, var11, var14)) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   private boolean movesOutward(Vec3 var1, Vec3 var2, AABB var3) {
      Vec3 var4 = var3.getCenter();
      return Math.abs(var2.x - var4.x) > Math.abs(var1.x - var4.x) + 1.0E-6 || Math.abs(var2.z - var4.z) > Math.abs(var1.z - var4.z) + 1.0E-6;
   }

   static double escapeHeading(AABB var0, AABB var1) {
      double var2 = var0.maxX - var1.minX;
      double var4 = var1.maxX - var0.minX;
      double var6 = var0.maxZ - var1.minZ;
      double var8 = var1.maxZ - var0.minZ;
      double var10 = Math.min(Math.min(var2, var4), Math.min(var6, var8));
      return var10 == var2 ? -Math.PI / 2 : (var10 == var4 ? Math.PI / 2 : (var10 == var6 ? Math.PI : 0.0));
   }

   private record Footprint(AABB bounds, Vec3 corner) {
   }

   private record Geometry(Method contraption, Field bounds, Method global) {
   }

   private record Obstacle(AABB solid, AABB approaching, Map<BlockPos, Boolean> sight) {
   }

   private record Sample(CreateObstacles.Footprint footprint, long tick) {
   }
}
