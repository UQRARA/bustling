package dev.bustling;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

final class CrowdGround {
   private static final double EPSILON = 1.0E-5;
   private static final ThreadLocal<CrowdGround.Cache> CACHE = ThreadLocal.withInitial(() -> new CrowdGround.Cache());
   private static final CrowdGround.BlockSurface EMPTY = new CrowdGround.BlockSurface("", List.of(), false);
   private static final String WATER = "minecraft:water";

   private CrowdGround() {
   }

   static void clear() {
      CrowdGround.Cache var0 = CACHE.get();
      var0.blocks.clear();
      var0.level = null;
      var0.tick = Long.MIN_VALUE;
   }

   private static CrowdGround.BlockSurface block(Level var0, BlockPos var1) {
      CrowdGround.Cache var2 = CACHE.get();
      long var3 = var0.getGameTime();
      if (var2.level != var0 || var2.tick != var3) {
         var2.blocks.clear();
         var2.level = var0;
         var2.tick = var3;
      }

      return var2.blocks.computeIfAbsent(var1.asLong(), var2x -> {
         if (!var0.hasChunkAt(var1)) {
            return EMPTY;
         } else {
            BlockState var3x = var0.getBlockState(var1);
            if (var3x.isAir()) {
               return EMPTY;
            } else {
               VoxelShape var4 = var3x.getCollisionShape(var0, var1);
               List var5 = var4.isEmpty() ? List.of() : var4.move(var1.getX(), var1.getY(), var1.getZ()).toAabbs();
               return new CrowdGround.BlockSurface(BuiltInRegistries.BLOCK.getKey(var3x.getBlock()).toString(), var5, CrowdDoors.isHandOpenable(var3x));
            }
         }
      });
   }

   static boolean allowed(Level var0, Set<String> var1, boolean var2, double var3, double var5, double var7, double var9, boolean var11) {
      if (var1 != null && !var1.isEmpty()) {
         if (var11) {
            return var1.contains("minecraft:water") ^ var2;
         } else {
            int var12 = Mth.floor(var5 - 1.0E-5);
            double var13 = Double.POSITIVE_INFINITY;
            boolean var15 = false;
            MutableBlockPos var16 = new MutableBlockPos();

            for (int var17 = Mth.floor(var3 - var9); var17 <= Mth.floor(var3 + var9); var17++) {
               for (int var18 = Mth.floor(var7 - var9); var18 <= Mth.floor(var7 + var9); var18++) {
                  for (int var19 = var12; var19 >= var12 - 1; var19--) {
                     CrowdGround.BlockSurface var20 = block(var0, var16.set(var17, var19, var18));

                     for (AABB var21 : var20.shapes) {
                        if (!(Math.abs(var21.maxY - var5) > 0.026)
                           && !(var21.minX >= var3 + var9)
                           && !(var21.maxX <= var3 - var9)
                           && !(var21.minZ >= var7 + var9)
                           && !(var21.maxZ <= var7 - var9)) {
                           double var23 = Math.max(0.0, Math.max(var21.minX - var3, var3 - var21.maxX));
                           double var25 = Math.max(0.0, Math.max(var21.minZ - var7, var7 - var21.maxZ));
                           double var27 = var23 * var23 + var25 * var25;
                           if (!(var27 > var13 + 1.0E-5)) {
                              if (var27 < var13 - 1.0E-5) {
                                 var15 = false;
                              }

                              var13 = Math.min(var13, var27);
                              var15 |= var1.contains(var20.id);
                           }
                        }
                     }
                  }
               }
            }

            return Double.isFinite(var13) && var15 != var2;
         }
      } else {
         return true;
      }
   }

   static void invalidate(BlockPos var0) {
      Map var1 = CACHE.get().blocks;
      var1.remove(var0.asLong());
      var1.remove(var0.above().asLong());
   }

   static boolean occupied(Level var0, AABB var1) {
      MutableBlockPos var2 = new MutableBlockPos();
      if (!var0.hasChunkAt(BlockPos.containing(var1.getCenter()))) {
         return false;
      } else {
         for (int var3 = Mth.floor(var1.minY) - 1; var3 <= Mth.floor(var1.maxY); var3++) {
            for (int var4 = Mth.floor(var1.minX); var4 <= Mth.floor(var1.maxX); var4++) {
               for (int var5 = Mth.floor(var1.minZ); var5 <= Mth.floor(var1.maxZ); var5++) {
                  CrowdGround.BlockSurface var6 = block(var0, var2.set(var4, var3, var5));
                  if (!var6.movable) {
                     for (AABB var7 : var6.shapes) {
                        if (var7.intersects(var1)) {
                           return true;
                        }
                     }
                  }
               }
            }
         }

         return false;
      }
   }

   private record BlockSurface(String id, List<AABB> shapes, boolean movable) {
   }

   private static final class Cache {
      final Map<Long, CrowdGround.BlockSurface> blocks = new HashMap<>();
      Level level;
      long tick = Long.MIN_VALUE;
   }
}
