package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

final class SableObstacles {
   private static final double EPSILON = 1.0E-6;
   private static final double MOTION_THRESHOLD = 0.045;
   private static final Matrix3dc IDENTITY = new Matrix3d();
   private final Map<Long, List<SablePlots.Structure>> SECTIONS = new HashMap<>();
   private final Map<AABB, List<AABB>> SHAPES = new HashMap<>();
   private final Map<UUID, SablePlots.Structure> NEARBY = new LinkedHashMap<>();
   private Level level;
   private SablePlots.Structure blocker;
   static final SableObstacles CLIENT = new SableObstacles();

   void begin(Level var1) {
      this.clear();
      if (SablePlots.collisionAvailable()) {
         this.level = var1;
      }
   }

   void clear() {
      this.level = null;
      this.SECTIONS.clear();
      this.SHAPES.clear();
      this.NEARBY.clear();
      this.blocker = null;
   }

   boolean enabled() {
      return this.level != null;
   }

   void startSweep() {
      this.blocker = null;
   }

   SablePlots.Structure blocker() {
      return this.blocker;
   }

   boolean nearby(UUID var1, SablePlots.Frame var2, AABB var3) {
      return this.level != null && this.collect(var1, var2 == null ? var3 : var2.worldBounds(var3));
   }

   boolean blocks(UUID var1, SablePlots.Frame var2, AABB var3, double var4, double var6, double var8) {
      if (this.level == null) {
         return false;
      } else {
         AABB var10 = var3.expandTowards(var4, var6, var8);
         AABB var11 = var2 == null ? var10 : var2.worldBounds(var10);
         if (!this.collect(var1, var11)) {
            return false;
         } else {
            SableObstacles.Box var12 = new SableObstacles.Box(var3, var2);
            Vec3 var13 = var2 == null ? new Vec3(var4, var6, var8) : var2.toWorld(var3.getCenter().add(var4, var6, var8)).subtract(var12.center);

            for (SablePlots.Structure var14 : this.NEARBY.values()) {
               SablePlots.Frame var16 = var14.frame();
               AABB var17 = var16.plotBounds(var11);
               AABB var18 = new AABB(
                  Mth.floor(var17.minX), Mth.floor(var17.minY), Mth.floor(var17.minZ), Math.ceil(var17.maxX), Math.ceil(var17.maxY), Math.ceil(var17.maxZ)
               );

               for (AABB var19 : this.SHAPES.computeIfAbsent(var18, this::readShapes)) {
                  if (var19.intersects(var17) && collides(var12, var13, new SableObstacles.Box(var19, var16))) {
                     this.blocker = var14;
                     return true;
                  }
               }
            }

            return false;
         }
      }
   }

   SablePlots.Structure find(UUID var1, UUID var2, SablePlots.Frame var3, AABB var4) {
      return this.nearby(var2, var3, var4) ? this.NEARBY.get(var1) : null;
   }

   SableObstacles.CollisionHit highSpeedHit(UUID var1, SablePlots.Frame var2, AABB var3, double var4) {
      if (this.level != null && var3 != null) {
         AABB var6 = var2 == null ? var3.inflate(1.1) : var2.worldBounds(var3.inflate(1.1));
         if (!this.collect(var1, var6)) {
            return null;
         } else {
            SableObstacles.Box var7 = new SableObstacles.Box(var3, var2);

            for (SablePlots.Structure var8 : this.NEARBY.values()) {
               double var10 = speed(var8);
               if (!(var10 < var4)) {
                  SablePlots.Frame var12 = var8.frame();
                  AABB var13 = var12.plotBounds(var6.inflate(0.6));
                  AABB var14 = new AABB(
                     Mth.floor(var13.minX), Mth.floor(var13.minY), Mth.floor(var13.minZ), Math.ceil(var13.maxX), Math.ceil(var13.maxY), Math.ceil(var13.maxZ)
                  );
                  Vec3 var15 = var8.motion();

                  for (AABB var16 : this.SHAPES.computeIfAbsent(var14, this::readShapes)) {
                     if (var16.intersects(var13)) {
                        SableObstacles.Box var18 = new SableObstacles.Box(var16, var12);
                        if (collides(var7, var15.scale(-1.0), var18) || var16.intersects(var12.plotBounds(var3.inflate(0.12)))) {
                           Vec3 var19 = var7.center.subtract(var18.center);
                           var19 = new Vec3(var19.x, 0.0, var19.z);
                           if (var19.lengthSqr() < 1.0E-4) {
                              var19 = new Vec3(1.0, 0.0, 0.0);
                           } else {
                              var19 = var19.normalize();
                           }

                           Vec3 var20 = var15.lengthSqr() >= 1.0E-4
                              ? var15.scale(20.0).add(var19.scale(Math.max(1.5, var8.edgeSpeed() * 14.0)))
                              : var19.scale(Math.max(4.0, var10 * 20.0));
                           return new SableObstacles.CollisionHit(var8, var20, var10);
                        }
                     }
                  }
               }
            }

            return null;
         }
      } else {
         return null;
      }
   }

   static double clearance(SablePlots.Structure var0) {
      if (speed(var0) < 0.045) {
         return 0.2;
      } else {
         double var1 = Math.max(var0.bounds().getXsize(), var0.bounds().getZsize());
         return 1.15 + Math.min(2.8, var1 * 0.065 + var0.edgeSpeed() * 4.0);
      }
   }

   static double speed(SablePlots.Structure var0) {
      return var0.motion().length() + var0.edgeSpeed();
   }

   SableObstacles.Approach approaching(AABB var1) {
      if (this.level != null && this.collect(null, var1.inflate(15.0, 9.0, 15.0))) {
         SableObstacles.Approach var2 = null;

         for (SablePlots.Structure var3 : this.NEARBY.values()) {
            SableObstacles.Approach var5 = approach(var1, var3);
            if (var5 != null && (var2 == null || var5.urgency > var2.urgency) && this.visibleFrom(var1, var3)) {
               var2 = var5;
            }
         }

         return var2;
      } else {
         return null;
      }
   }

   private static SableObstacles.Approach approach(AABB var0, SablePlots.Structure var1) {
      if (speed(var1) < 0.045) {
         return null;
      } else {
         Vec3 var2 = var1.motion().scale(10.0);
         if (var2.lengthSqr() > 121.0) {
            var2 = var2.normalize().scale(11.0);
         }

         double var3 = clearance(var1);
         AABB var5 = var1.bounds().expandTowards(var2).inflate(var3, 0.08, var3);
         if (!var5.intersects(var0)) {
            return null;
         } else {
            Vec3 var6 = var0.getCenter();
            AABB var7 = var5.inflate(var0.getXsize() * 0.5, 0.0, var0.getZsize() * 0.5);
            double var8 = var6.x - var7.minX;
            double var10 = var7.maxX - var6.x;
            double var12 = var6.z - var7.minZ;
            double var14 = var7.maxZ - var6.z;
            double var16 = Math.min(Math.min(var8, var10), Math.min(var12, var14));
            double var18 = var16 == var8 ? -Math.PI / 2 : (var16 == var10 ? Math.PI / 2 : (var16 == var12 ? Math.PI : 0.0));
            double var20 = Math.min(1.0, var16 * 0.45 + speed(var1) * 0.9);
            return new SableObstacles.Approach(var1, var18, var20);
         }
      }
   }

   private boolean visibleFrom(AABB var1, SablePlots.Structure var2) {
      Vec3 var3 = new Vec3(var1.getCenter().x, Mth.lerp(0.84, var1.minY, var1.maxY), var1.getCenter().z);
      AABB var4 = var2.bounds();
      Vec3 var5 = new Vec3(Compat1201.clamp(var3.x, var4.minX, var4.maxX), Compat1201.clamp(var3.y, var4.minY, var4.maxY), Compat1201.clamp(var3.z, var4.minZ, var4.maxZ));
      return this.visibleRay(var3, var5.lerp(var4.getCenter(), 0.08), var2.id()) || this.visibleRay(var3, var4.getCenter(), var2.id());
   }

   private boolean visibleRay(Vec3 var1, Vec3 var2, UUID var3) {
      BlockHitResult var4 = this.level.clip(new ClipContext(var1, var2, Block.COLLIDER, Fluid.NONE, (net.minecraft.world.entity.Entity)null));
      if (var4.getType() == Type.MISS) {
         return true;
      } else {
         Vec3 var5 = var4.getLocation();
         return var3.equals(SablePlots.plotAt(this.level, var5.x, var5.z)) || var1.distanceToSqr(var5) >= var1.distanceToSqr(var2) - 0.01;
      }
   }

   private boolean collect(UUID var1, AABB var2) {
      this.NEARBY.clear();

      for (int var3 = Mth.floor(var2.minX) >> 4; var3 <= Mth.floor(var2.maxX) >> 4; var3++) {
         for (int var4 = Mth.floor(var2.minY) >> 4; var4 <= Mth.floor(var2.maxY) >> 4; var4++) {
            for (int var5 = Mth.floor(var2.minZ) >> 4; var5 <= Mth.floor(var2.maxZ) >> 4; var5++) {
               long var6 = SectionPos.asLong(var3, var4, var5);

               for (SablePlots.Structure var8 : this.SECTIONS.computeIfAbsent(var6, this::readSection)) {
                  if (!var8.id().equals(var1) && var8.bounds().intersects(var2)) {
                     this.NEARBY.putIfAbsent(var8.id(), var8);
                  }
               }
            }
         }
      }

      return !this.NEARBY.isEmpty();
   }

   private List<SablePlots.Structure> readSection(long var1) {
      SectionPos var3 = SectionPos.of(var1);
      AABB var4 = new AABB(var3.minBlockX(), var3.minBlockY(), var3.minBlockZ(), var3.maxBlockX() + 1, var3.maxBlockY() + 1, var3.maxBlockZ() + 1);
      return SablePlots.intersecting(this.level, var4);
   }

   private List<AABB> readShapes(AABB var1) {
      ArrayList var2 = new ArrayList();

      for (VoxelShape var3 : this.level.getBlockCollisions(null, var1)) {
         var2.addAll(var3.toAabbs());
      }

      return var2;
   }

   private static boolean collides(SableObstacles.Box var0, Vec3 var1, SableObstacles.Box var2) {
      Vec3 var3 = var0.center.subtract(var2.center);
      double var4 = 0.0;
      double var6 = 1.0;
      double var8 = Double.POSITIVE_INFINITY;
      double var10 = Double.POSITIVE_INFINITY;
      Vector3d var12 = new Vector3d();

      for (int var13 = 0; var13 < 15; var13++) {
         Vector3d var14 = var13 < 3
            ? var0.axes[var13]
            : (var13 < 6 ? var2.axes[var13 - 3] : var0.axes[(var13 - 6) / 3].cross(var2.axes[(var13 - 6) % 3], var12));
         if (var13 >= 6) {
            if (var14.lengthSquared() < 1.0E-12) {
               continue;
            }

            var14.normalize();
         }

         double var15 = var0.radius(var14) + var2.radius(var14) - 1.0E-6;
         double var17 = var14.dot(var3.x, var3.y, var3.z);
         double var19 = var14.dot(var1.x, var1.y, var1.z);
         var8 = Math.min(var8, var15 - Math.abs(var17));
         var10 = Math.min(var10, var15 - Math.abs(var17 + var19));
         if (Math.abs(var19) < 1.0E-6) {
            if (Math.abs(var17) >= var15) {
               return false;
            }
         } else {
            double var21 = (-var15 - var17) / var19;
            double var23 = (var15 - var17) / var19;
            var4 = Math.max(var4, Math.min(var21, var23));
            var6 = Math.min(var6, Math.max(var21, var23));
            if (var4 >= var6) {
               return false;
            }
         }
      }

      return !(var8 > 0.0) || !(var10 < var8 - 1.0E-6);
   }

   record Approach(SablePlots.Structure obstacle, double heading, double urgency) {
   }

   private static final class Box {
      final Vec3 center;
      final Vector3d[] axes;
      final double x;
      final double y;
      final double z;

      Box(AABB var1, SablePlots.Frame var2) {
         this.center = var2 == null ? var1.getCenter() : var2.toWorld(var1.getCenter());
         Matrix3dc var3 = var2 == null ? SableObstacles.IDENTITY : var2.axes();
         this.axes = new Vector3d[]{var3.getColumn(0, new Vector3d()), var3.getColumn(1, new Vector3d()), var3.getColumn(2, new Vector3d())};
         Vector3dc var4 = var2 == null ? null : var2.scale();
         this.x = var1.getXsize() * 0.5 * (var4 == null ? 1.0 : Math.abs(var4.x()));
         this.y = var1.getYsize() * 0.5 * (var4 == null ? 1.0 : Math.abs(var4.y()));
         this.z = var1.getZsize() * 0.5 * (var4 == null ? 1.0 : Math.abs(var4.z()));
      }

      double radius(Vector3d var1) {
         return this.x * Math.abs(var1.dot(this.axes[0])) + this.y * Math.abs(var1.dot(this.axes[1])) + this.z * Math.abs(var1.dot(this.axes[2]));
      }
   }

   record Bypass(UUID id, double heading, int side, int stage) {
   }

   record CollisionHit(SablePlots.Structure obstacle, Vec3 impactVelocity, double speedPerTick) {
   }

   record Footprint(double near, double far, double left, double right, double x, double z) {
      static SableObstacles.Footprint of(SablePlots.Structure var0, SablePlots.Frame var1, double var2) {
         double var4 = Math.sin(var2);
         double var6 = Math.cos(var2);
         double var8 = Double.POSITIVE_INFINITY;
         double var10 = Double.NEGATIVE_INFINITY;
         double var12 = Double.POSITIVE_INFINITY;
         double var14 = Double.NEGATIVE_INFINITY;
         AABB var16 = var0.plotBounds();

         for (int var17 = 0; var17 < 8; var17++) {
            Vec3 var18 = var0.frame()
               .toWorld(
                  new Vec3((var17 & 1) == 0 ? var16.minX : var16.maxX, (var17 & 2) == 0 ? var16.minY : var16.maxY, (var17 & 4) == 0 ? var16.minZ : var16.maxZ)
               );
            if (var1 != null) {
               var18 = var1.toPlot(var18);
            }

            double var19 = var4 * var18.x + var6 * var18.z;
            double var21 = var6 * var18.x - var4 * var18.z;
            var8 = Math.min(var8, var19);
            var10 = Math.max(var10, var19);
            var12 = Math.min(var12, var21);
            var14 = Math.max(var14, var21);
         }

         return new SableObstacles.Footprint(var8, var10, var12, var14, var4, var6);
      }

      Vec3 point(double var1, double var3, double var5) {
         return new Vec3(this.x * var1 + this.z * var3, var5, this.z * var1 - this.x * var3);
      }

      double along(double var1, double var3) {
         return this.x * var1 + this.z * var3;
      }

      double side(double var1, double var3) {
         return this.z * var1 - this.x * var3;
      }
   }
}
