package dev.bustling;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

final class CrowdBarrier {
   private static final ThreadLocal<CrowdBarrier.Cache> CACHE = ThreadLocal.withInitial(CrowdBarrier.Cache::new);

   private CrowdBarrier() {
   }

   static void clear() {
      CrowdBarrier.Cache var0 = CACHE.get();
      var0.heights.clear();
      var0.level = null;
      var0.tick = Long.MIN_VALUE;
   }

   static void invalidate(BlockPos var0) {
      CACHE.get().heights.remove(var0.asLong());
   }

   static List<VoxelShape> envelopes(Level var0, AABB var1) {
      if (var0 == null) {
         return List.of();
      } else {
         CrowdBarrier.Cache var2 = CACHE.get();
         long var3 = var0.getGameTime();
         if (var2.level != var0 || var2.tick != var3) {
            var2.heights.clear();
            var2.level = var0;
            var2.tick = var3;
         }

         ArrayList var5 = null;
         MutableBlockPos var6 = new MutableBlockPos();

         for (int var7 = (int)Math.floor(var1.minX); var7 < Math.ceil(var1.maxX); var7++) {
            for (int var8 = (int)Math.floor(var1.minZ); var8 < Math.ceil(var1.maxZ); var8++) {
               for (int var9 = (int)Math.floor(var1.minY) - 1; var9 < Math.ceil(var1.maxY); var9++) {
                  double var10 = var9 + height(var0, var2, var6.set(var7, var9, var8));
                  if (!(var10 <= var9) && !(var10 <= var1.minY)) {
                     if (var5 == null) {
                        var5 = new ArrayList();
                     }

                     var5.add(Shapes.create(var7, var9, var8, var7 + 1, var10, var8 + 1));
                  }
               }
            }
         }

         return var5 == null ? List.of() : (List<VoxelShape>)(List<?>)var5;
      }
   }

   private static double height(Level var0, CrowdBarrier.Cache var1, BlockPos var2) {
      long var3 = var2.asLong();
      double var5 = var1.heights.get(var3);
      if (var5 >= 0.0) {
         return var5;
      } else {
         BlockState var7 = var0.getBlockState(var2);
         boolean var8 = var7.is(BlockTags.FENCES)
            || var7.is(BlockTags.WALLS)
            || var7.getBlock() instanceof FenceGateBlock && !(Boolean)var7.getValue(FenceGateBlock.OPEN);
         VoxelShape var9 = var8 ? var7.getCollisionShape(var0, var2) : Shapes.empty();
         double var10 = var9.isEmpty() ? 0.0 : var9.max(Axis.Y);
         var1.heights.put(var3, var10);
         return var10;
      }
   }

   private static final class Cache {
      final Long2DoubleOpenHashMap heights = new Long2DoubleOpenHashMap();
      Level level;
      long tick = Long.MIN_VALUE;

      Cache() {
         this.heights.defaultReturnValue(-1.0);
      }
   }
}
