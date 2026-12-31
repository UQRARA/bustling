package dev.bustling;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

final class CrowdBed {
   private CrowdBed() {
   }

   static boolean isNight(Level var0) {
      if (var0 == null) {
         return false;
      } else {
         long var1 = Math.floorMod(var0.getDayTime(), 24000L);
         return var0.isNight() || var1 >= 12542L && var1 <= 23458L;
      }
   }

   static CrowdBed.BedSpot spot(Level var0, BlockPos var1) {
      if (var0 != null && var1 != null && var0.hasChunkAt(var1)) {
         BlockState var2 = var0.getBlockState(var1);
         if (var2.getBlock() instanceof BedBlock && !(Boolean)var2.getValue(BedBlock.OCCUPIED)) {
            Direction var3 = (Direction)var2.getValue(BedBlock.FACING);
            BedPart var4 = (BedPart)var2.getValue(BedBlock.PART);
            BlockPos var5 = var4 == BedPart.HEAD ? var1 : var1.relative(var3);
            BlockPos var6 = var4 == BedPart.FOOT ? var1 : var1.relative(var3.getOpposite());
            if (var0.hasChunkAt(var5) && var0.hasChunkAt(var6)) {
               BlockState var7 = var0.getBlockState(var5);
               BlockState var8 = var0.getBlockState(var6);
               if (var7.getBlock() instanceof BedBlock && var8.getBlock() instanceof BedBlock) {
                  if (var7.getBlock() != var8.getBlock()
                     || var7.getValue(BedBlock.PART) != BedPart.HEAD
                     || var8.getValue(BedBlock.PART) != BedPart.FOOT
                     || var7.getValue(BedBlock.FACING) != var3
                     || var8.getValue(BedBlock.FACING) != var3) {
                     return null;
                  } else if ((Boolean)var7.getValue(BedBlock.OCCUPIED) || (Boolean)var8.getValue(BedBlock.OCCUPIED)) {
                     return null;
                  } else if (var0.getBlockState(var5.above()).getCollisionShape(var0, var5.above()).isEmpty()
                     && var0.getBlockState(var6.above()).getCollisionShape(var0, var6.above()).isEmpty()) {
                     double var9 = var6.getX() + 0.5 - var3.getStepX() * 0.3;
                     double var11 = var6.getZ() + 0.5 - var3.getStepZ() * 0.3;
                     double var13 = var5.getY() + 0.5625;
                     double var15 = Math.atan2(-var3.getStepX(), -var3.getStepZ());
                     return new CrowdBed.BedSpot(var5.immutable(), var6.immutable(), var9, var13, var11, var15);
                  } else {
                     return null;
                  }
               } else {
                  return null;
               }
            } else {
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   record BedSpot(BlockPos head, BlockPos foot, double x, double y, double z, double facing) {
   }
}
