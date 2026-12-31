package dev.bustling;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;

final class CrowdSeat {
   private static final int MAX_BLOCKS = 64;
   static final float SITTING = -3.0F;
   static final float SLEEPING = -4.0F;
   private static Map<String, CrowdSeat.Height> blocks = new LinkedHashMap<>();
   private static int chance = 20;

   private CrowdSeat() {
   }

   static boolean enabled() {
      return !blocks.isEmpty() && chance > 0;
   }

   static int chance() {
      return chance;
   }

   static String blockIds(CrowdSeat.Height var0) {
      return String.join(",", blocks.keySet().stream().filter(var1 -> blocks.get(var1) == var0).toList());
   }

   static void load(String var0, String var1, String var2, int var3) {
      LinkedHashMap var4 = new LinkedHashMap();
      if (var1 == null && var2 == null) {
         read(var4, var0, null);
      } else {
         if (var1 != null) {
            read(var4, var1, CrowdSeat.Height.FULL);
         }

         if (var2 != null) {
            read(var4, var2, CrowdSeat.Height.HALF);
         }
      }

      blocks = var4;
      setChance(var3);
   }

   static void read(Map<String, CrowdSeat.Height> var0, String var1, CrowdSeat.Height var2) {
      String[] var6;
      for (String var3 : var6 = var1.split("[,\\s]+")) {
         if (!var3.isEmpty() && var3.length() <= 160) {
            ResourceLocation var7 = ResourceLocation.tryParse(var3);
            if (var7 != null && var7.toString().length() <= 160 && (var0.size() < 64 || var0.containsKey(var7.toString()))) {
               CrowdSeat.Height var8 = var2;
               if (var2 == null) {
                  Block var9 = (Block)BuiltInRegistries.BLOCK.get(var7);
                  var8 = !var7.getPath().endsWith("_stairs") && !var7.getPath().endsWith("_slab") ? defaultHeight(var9) : CrowdSeat.Height.HALF;
               }

               var0.put(var7.toString(), var8);
            }
         }
      }
   }

   static CrowdSeat.Height defaultHeight(Block var0) {
      return !(var0 instanceof SlabBlock) && !(var0 instanceof StairBlock) ? CrowdSeat.Height.FULL : CrowdSeat.Height.HALF;
   }

   static List<String> configuredBlocks() {
      return List.copyOf(blocks.keySet());
   }

   static CrowdSeat.Height height(String var0) {
      return blocks.get(var0);
   }

   static void setChance(int var0) {
      chance = Compat1201.clamp((long)var0, 0, 100);
   }

   static boolean add(Block var0) {
      String var1 = BuiltInRegistries.BLOCK.getKey(var0).toString();
      if (blocks.size() < 64 && !blocks.containsKey(var1)) {
         blocks.put(var1, defaultHeight(var0));
         return true;
      } else {
         return false;
      }
   }

   static void remove(String var0) {
      blocks.remove(var0);
   }

   static void toggleHeight(String var0) {
      blocks.computeIfPresent(var0, (var0x, var1) -> var1 == CrowdSeat.Height.HALF ? CrowdSeat.Height.FULL : CrowdSeat.Height.HALF);
   }

   static CrowdSeat.Spot spot(Level var0, BlockPos var1) {
      return enabled() ? spot(var0, var1, blocks) : null;
   }

   static CrowdSeat.Spot spot(Level var0, BlockPos var1, Map<String, CrowdSeat.Height> var2) {
      if (!var0.hasChunkAt(var1)) {
         return null;
      } else {
         BlockState var3 = var0.getBlockState(var1);
         CrowdSeat.Height var4 = (CrowdSeat.Height)var2.get(BuiltInRegistries.BLOCK.getKey(var3.getBlock()).toString());
         if (var4 == null) {
            return null;
         } else {
            double var5 = var1.getX() + 0.5;
            double var7 = var1.getY() + var4.blocks;
            double var9 = var1.getZ() + 0.5;
            double var11 = Double.NaN;
            if (var4 == CrowdSeat.Height.HALF && var3.getBlock() instanceof StairBlock && var3.getValue(StairBlock.HALF) == Half.BOTTOM) {
               Direction var13 = ((Direction)var3.getValue(StairBlock.FACING)).getOpposite();
               var5 += var13.getStepX() * 0.36;
               var9 += var13.getStepZ() * 0.36;
               var11 = Math.atan2(var13.getStepX(), var13.getStepZ());
            }

            return new CrowdSeat.Spot(var1, var4, var5, var7, var9, var11);
         }
      }
   }

   static enum Height {
      HALF(0.5),
      FULL(1.0);

      final double blocks;

      private Height(double var3) {
         this.blocks = var3;
      }
   }

   record Spot(BlockPos block, CrowdSeat.Height height, double x, double y, double z, double facing) {
   }
}
