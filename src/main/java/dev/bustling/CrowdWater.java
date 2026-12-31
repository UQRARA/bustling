package dev.bustling;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

final class CrowdWater {
   static final double SWIM_SPEED = 2.6;
   static final double RISE_SPEED = 2.4;
   private static final double CONTACT_HEIGHT = 0.35;
   private static final ThreadLocal<CrowdWater.Cache> CACHE = ThreadLocal.withInitial(() -> new CrowdWater.Cache());

   private CrowdWater() {
   }

   static void clear() {
      CrowdWater.Cache var0 = CACHE.get();
      var0.surfaces.clear();
      var0.level = null;
      var0.tick = Long.MIN_VALUE;
   }

   private static boolean fullWater(Level var0, BlockPos var1) {
      BlockState var2 = var0.getBlockState(var1);
      return var2.is(Blocks.WATER) && var2.getFluidState().isSource();
   }

   static double surface(Level var0, double var1, double var3, double var5) {
      if (var0 == null) {
         return Double.NaN;
      } else {
         CrowdWater.Cache var7 = CACHE.get();
         long var8 = var0.getGameTime();
         if (var7.level != var0 || var7.tick != var8) {
            var7.surfaces.clear();
            var7.level = var0;
            var7.tick = var8;
         }

         MutableBlockPos var10 = new MutableBlockPos(Mth.floor(var1), Mth.floor(var3), Mth.floor(var5));
         if (!var0.hasChunkAt(var10)) {
            return Double.NaN;
         } else {
            if (!fullWater(var0, var10)) {
               int var11 = Mth.floor(var3 - 0.35);
               if (var11 == var10.getY() || !fullWater(var0, var10.setY(var11))) {
                  return Double.NaN;
               }
            }

            long var19 = var10.asLong();
            Double var13 = var7.surfaces.get(var19);
            double var14;
            if (var13 != null) {
               var14 = var13;
            } else {
               int var16 = var10.getY();
               if (!fullWater(var0, var10.setY(var16 - 1)) && !fullWater(var0, var10.setY(var16 + 1))) {
                  if (var7.surfaces.size() < 4096) {
                     var7.surfaces.put(var19, Double.NaN);
                  }

                  return Double.NaN;
               }

               int var17 = var16;

               while (var17 < var0.getMaxBuildHeight() - 1 && fullWater(var0, var10.setY(var17 + 1))) {
                  var17++;
               }

               var14 = var17 + var0.getFluidState(var10.setY(var17)).getHeight(var0, var10);

               for (int var18 = var16; var18 <= var17 && var7.surfaces.size() < 4096; var18++) {
                  var7.surfaces.put(var10.setY(var18).asLong(), var14);
               }
            }

            return var3 <= var14 + 0.35 ? var14 : Double.NaN;
         }
      }
   }

   static double floatingFeet(Level var0, double var1, double var3, double var5, double var7) {
      double var9 = var5 - Math.min(1.4, var7 * 0.66);
      MutableBlockPos var11 = new MutableBlockPos(Mth.floor(var1), Mth.floor(var9), Mth.floor(var3));

      while (!fullWater(var0, var11) && var11.getY() + 1 < var5) {
         var9 = var11.getY() + 1;
         var11.setY(var11.getY() + 1);
      }

      return var9;
   }

   static float movement(double var0) {
      return -1.0F - (float)Compat1201.clamp(var0, 0.0, 1.0);
   }

   static boolean floating(float var0) {
      return var0 <= -1.0F && var0 >= -2.0F;
   }

   static float swimBlend(float var0) {
      return Compat1201.clamp(-var0 - 1.0F, 0.0F, 1.0F);
   }

   private static final class Cache {
      final Map<Long, Double> surfaces = new HashMap<>();
      Level level;
      long tick = Long.MIN_VALUE;
   }
}
