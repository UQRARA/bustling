package dev.bustling;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.shapes.CollisionContext;

final class CrowdPanic {
   static final float CROUCH = -5.0F;
   private static final double COVER_REACH = 1.65;
   private static final double DANGER_DISTANCE = 3.0;
   boolean active;
   boolean crouching;
   private boolean covered;
   private long nextProbe = Long.MIN_VALUE;
   private long fleeUntil = Long.MIN_VALUE;
   private double threatX;
   private double threatZ;
   private double shelteredX;
   private double shelteredZ;
   private double probeX;
   private double probeY;
   private double probeZ;

   void reset() {
      this.active = this.crouching = this.covered = false;
      this.nextProbe = this.fleeUntil = Long.MIN_VALUE;
   }

   boolean fleeing(long var1) {
      return var1 < this.fleeUntil;
   }

   double facing(double var1, double var3, double var5) {
      if (this.active && this.crouching) {
         double var7 = this.threatX - var1;
         double var9 = this.threatZ - var3;
         return var7 * var7 + var9 * var9 < 1.0E-6 ? var5 : Math.atan2(var7, var9);
      } else {
         return var5;
      }
   }

   boolean hide(Level var1, long var2, int var4, double var5, double var7, double var9, double var11, double var13, double var15, boolean var17) {
      this.active = true;
      this.threatX = var11;
      this.threatZ = var15;
      double var18 = var5 - var11;
      double var20 = var9 - var15;
      double var22 = Math.hypot(var18, var20);
      if (this.covered && var22 + 0.2 < Math.hypot(var5 - this.shelteredX, var9 - this.shelteredZ)) {
         this.fleeUntil = var2 + 24L;
      }

      if (var17 && !(var22 < 3.0) && var2 >= this.fleeUntil) {
         if (var2 >= this.nextProbe
            || this.covered
               && (
                  Math.abs(this.probeY - var7) > 0.1
                     || Math.abs(this.probeX - var5) + Math.abs(this.probeZ - var9) > 0.2
                     || Math.abs(var11 - this.shelteredX) + Math.abs(var15 - this.shelteredZ) > 0.5
               )) {
            this.nextProbe = var2 + 5L + (var4 & 1);
            this.probeX = var5;
            this.probeY = var7;
            this.probeZ = var9;
            Vec3 var24 = new Vec3(var5, var7 + 1.23, var9);
            double var25 = Math.min(1.0, 1.65 / var22);
            Vec3 var27 = new Vec3(var5 - var18 * var25, var24.y + (var13 - var24.y) * var25, var9 - var20 * var25);
            boolean var28 = this.covered;
            this.covered = blocked(var1, var24, var27);
            if (!this.covered) {
               Vec3 var29 = var24.add(0.0, -0.42, 0.0);
               this.covered = (blocked(var1, var29, var29.add(0.92, 0.0, 0.0)) || blocked(var1, var29, var29.add(-0.92, 0.0, 0.0)))
                  && (blocked(var1, var29, var29.add(0.0, 0.0, 0.92)) || blocked(var1, var29, var29.add(0.0, 0.0, -0.92)));
            }

            if (this.covered && !var28) {
               this.shelteredX = var11;
               this.shelteredZ = var15;
            }
         }

         return this.crouching = this.covered;
      } else {
         if (var22 < 3.0) {
            this.fleeUntil = var2 + 24L;
         }

         this.nextProbe = Long.MIN_VALUE;
         return this.crouching = this.covered = false;
      }
   }

   private static boolean blocked(Level var0, Vec3 var1, Vec3 var2) {
      if (!var0.hasChunksAt(BlockPos.containing(var1), BlockPos.containing(var2))) {
         return false;
      } else {
         BlockHitResult var3 = var0.clip(new ClipContext(var1, var2, Block.COLLIDER, Fluid.NONE, (net.minecraft.world.entity.Entity)null));
         return var3.getType() == Type.BLOCK && var3.getDirection().getAxis().isHorizontal();
      }
   }
}
