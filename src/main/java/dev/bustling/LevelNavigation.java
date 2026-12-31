package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class LevelNavigation {
   private static final ThreadLocal<LevelNavigation.Cache> CACHE = ThreadLocal.withInitial(LevelNavigation.Cache::new);

   private LevelNavigation() {
   }

   static void releaseCache() {
      CACHE.remove();
   }

   static void invalidateCaches() {
      LevelNavigation.Cache var0 = CACHE.get();
      var0.clear();
      var0.revision++;
      Arrays.fill(var0.chunkRevision, var0.revision);
   }

   private static int chunkSlot(int var0, int var1) {
      return var0 * 31 + var1 * 137 & 1023;
   }

   public static void blockChanged(ServerLevel var0, BlockPos var1) {
      if (ServerCrowdCompute.isEnabled() && var0.getServer().isSameThread()) {
         LevelNavigation.Cache var2 = CACHE.get();
         if (var2.level == var0) {
            var2.clear();
         }

         long var3 = ++var2.revision;

         for (int var5 = var1.getX() - 3 >> 4; var5 <= var1.getX() + 3 >> 4; var5++) {
            for (int var6 = var1.getZ() - 3 >> 4; var6 <= var1.getZ() + 3 >> 4; var6++) {
               var2.chunkRevision[chunkSlot(var5, var6)] = var3;
            }
         }
      }
   }

   static void chunkUnloaded(net.minecraft.world.level.LevelAccessor var0, net.minecraft.world.level.chunk.ChunkAccess var2) {
      if (var0 instanceof ServerLevel var1 && ServerCrowdCompute.isEnabled()) {
         ChunkPos var8 = var2.getPos();
         LevelNavigation.Cache var3 = CACHE.get();
         if (var3.level == var1) {
            var3.clear();
         }

         long var4 = ++var3.revision;

         for (int var6 = var8.x - 1; var6 <= var8.x + 1; var6++) {
            for (int var7 = var8.z - 1; var7 <= var8.z + 1; var7++) {
               var3.chunkRevision[chunkSlot(var6, var7)] = var4;
            }
         }
      }
   }

   static double actorRadius(CrowdData.Emitter var0) {
      double var1 = var0 == null ? 1.875 : Math.max(0.2, var0.size);
      return Math.max(0.18, Math.min(1.2, 0.3 * var1 / 1.875));
   }

   static double actorHeight(CrowdData.Emitter var0) {
      double var1 = var0 == null ? 1.875 : Math.max(0.2, var0.size);
      return Math.max(0.4, Math.min(6.0, var1));
   }

   static Set<String> groundIds(CrowdData.Emitter var0) {
      return var0 != null && var0.groundBlocks != null && !var0.groundBlocks.isEmpty() ? Set.copyOf(var0.groundBlocks) : Set.of();
   }

   static boolean hasGroundFilter(CrowdData.Emitter var0) {
      return var0 != null && var0.groundBlocks != null && !var0.groundBlocks.isEmpty();
   }

   static boolean groundAllowed(Level var0, CrowdData.Emitter var1, Set<String> var2, double var3, double var5, double var7, double var9, boolean var11) {
      return var1 != null && var2 != null && !var2.isEmpty() ? CrowdGround.allowed(var0, var2, var1.groundMode == 1, var3, var5, var7, var9, var11) : true;
   }

   static boolean terrainLoaded(Level var0, double var1, double var3) {
      return var0 != null && var0.getChunkSource().hasChunk(Mth.floor(var1) >> 4, Mth.floor(var3) >> 4);
   }

   static boolean loaded(Level var0, double var1, double var3, double var5) {
      return loaded(var0, var1 - var5, var3 - var5, var1 + var5, var3 + var5);
   }

   static boolean loaded(Level var0, double var1, double var3, double var5, double var7) {
      if (var0 == null) {
         return false;
      } else {
         ChunkSource var9 = var0.getChunkSource();
         int var10 = Mth.floor(var1) >> 4;
         int var11 = Mth.floor(var5) >> 4;
         int var12 = Mth.floor(var3) >> 4;
         int var13 = Mth.floor(var7) >> 4;

         for (int var14 = var10; var14 <= var11; var14++) {
            for (int var15 = var12; var15 <= var13; var15++) {
               if (!var9.hasChunk(var14, var15)) {
                  return false;
               }
            }
         }

         return true;
      }
   }

   static Iterable<VoxelShape> query(Level var0, AABB var1) {
      if (var0 == null) {
         return null;
      } else {
         Iterable var2 = var0.getBlockCollisions(null, var1);
         List var3 = CrowdBarrier.envelopes(var0, var1);
         if (var3.isEmpty()) {
            return var2;
         } else {
            ArrayList var4 = new ArrayList(var3);
            var2.forEach(var4::add);
            return var4;
         }
      }
   }

   static boolean clear(Level var0, double var1, double var3, double var5, double var7, double var9) {
      return corridor(var0, var1, var3, var5, var1, var5, var7, var9);
   }

   static boolean vertical(Level var0, double var1, double var3, double var5, double var7, double var9, double var11) {
      if (!loaded(var0, var1, var5, var9)) {
         return false;
      } else {
         Iterable var13 = query(var0, new AABB(var1 - var9, Math.min(var3, var7) + 0.025, var5 - var9, var1 + var9, Math.max(var3, var7) + var11, var5 + var9));
         return var13 != null && !var13.iterator().hasNext();
      }
   }

   static boolean corridor(Level var0, double var1, double var3, double var5, double var7, double var9, double var11, double var13) {
      if (flat(var0, var1, var3, var5, var7, var9, var11, var13, false)) {
         return true;
      } else if (loaded(var0, var1, var5, var11) && loaded(var0, var7, var9, var11)) {
         Iterable var15 = query(
            var0,
            new AABB(
               Math.min(var1, var7) - var11,
               var3 + 0.025,
               Math.min(var5, var9) - var11,
               Math.max(var1, var7) + var11,
               var3 + var13,
               Math.max(var5, var9) + var11
            )
         );
         return var15 != null && !var15.iterator().hasNext();
      } else {
         return false;
      }
   }

   private static boolean covered(List<AABB> var0, double var1, double var3, double var5, double var7) {
      ArrayList var9 = new ArrayList();
      var9.add(var1);
      var9.add(var5);

      for (AABB var11 : var0) {
         if (var11.minX > var1 && var11.minX < var5) {
            var9.add(var11.minX);
         }

         if (var11.maxX > var1 && var11.maxX < var5) {
            var9.add(var11.maxX);
         }
      }

      Collections.sort(var9);

      for (int var22 = 1; var22 < var9.size(); var22++) {
         double var23 = (Double)var9.get(var22 - 1);
         double var13 = (Double)var9.get(var22);
         if (!(var13 - var23 < 1.0E-9)) {
            double var15 = (var23 + var13) * 0.5;
            ArrayList var17 = new ArrayList();

            for (AABB var19 : var0) {
               if (var19.minX <= var15 && var19.maxX >= var15) {
                  var17.add(var19);
               }
            }

            ((List<AABB>)var17).sort(Comparator.comparingDouble(var0x -> var0x.minZ));
            double var24 = var3;

            for (AABB var21 : (List<AABB>)var17) {
               if (!(var21.maxZ <= var24)) {
                  if (var21.minZ > var24 + 1.0E-8) {
                     break;
                  }

                  var24 = Math.max(var24, var21.maxZ);
               }
            }

            if (var24 < var7 - 1.0E-8) {
               return false;
            }
         }
      }

      return true;
   }

   private static boolean openColumn(Level var0, LevelNavigation.Cache var1, int var2, int var3, int var4, int var5) {
      LevelNavigation.ColumnKey var6 = new LevelNavigation.ColumnKey(var2, var3, var4, var5);
      Boolean var7 = var1.openColumns.get(var6);
      if (var7 != null) {
         return var7;
      } else {
         MutableBlockPos var8 = new MutableBlockPos(var2, var4 - 1, var3);
         if (!terrainLoaded(var0, var8.getX(), var8.getZ())) {
            if (var1.openColumns.size() < 8192) {
               var1.openColumns.put(var6, false);
            }

            return false;
         } else {
            BlockState var9 = var0.getBlockState(var8);
            boolean var10 = var9.getFluidState().isEmpty() && !var9.getBlock().hasDynamicShape() && var9.isCollisionShapeFullBlock(var0, var8);

            for (int var11 = var4; var10 && var11 <= var5; var11++) {
               BlockState var12 = var0.getBlockState(var8.setY(var11));
               var10 = var12.is(Blocks.AIR) || var12.is(Blocks.CAVE_AIR) || var12.is(Blocks.VOID_AIR);
            }

            if (var1.openColumns.size() < 8192) {
               var1.openColumns.put(var6, var10);
            }

            return var10;
         }
      }
   }

   private static boolean dryFloor(Level var0, double var1, double var3, double var5, double var7, double var9, double var11, double var13) {
      int var15 = Mth.floor(var3);
      if (var15 != var3) {
         return false;
      } else {
         LevelNavigation.Cache var16 = CACHE.get();
         var16.sync(var0);
         int var17 = Mth.floor(Math.min(var1, var7) - var11);
         int var18 = Mth.floor(Math.max(var1, var7) + var11);
         int var19 = Mth.floor(Math.min(var5, var9) - var11);
         int var20 = Mth.floor(Math.max(var5, var9) + var11);
         int var21 = Mth.floor(var3 + var13);

         for (int var22 = var17 - 1; var22 <= var18 + 1; var22++) {
            for (int var23 = var19 - 1; var23 <= var20 + 1; var23++) {
               if (!openColumn(var0, var16, var22, var23, var15, var21)) {
                  return false;
               }
            }
         }

         return true;
      }
   }

   private static boolean openTile(Level var0, LevelNavigation.Cache var1, int var2, int var3, double var4, double var6, double var8) {
      int var10 = (int)Math.floor(var4);
      if (var4 != var10) {
         return false;
      } else {
         int var11 = (int)Math.ceil(var6) + 1;
         int var12 = (int)Math.floor(var4 + var8) + 1;

         for (int var13 = var2 - var11; var13 <= var2 + var11; var13++) {
            for (int var14 = var3 - var11; var14 <= var3 + var11; var14++) {
               if (!openColumn(var0, var1, var13, var14, var10, var12)) {
                  return false;
               }
            }
         }

         return true;
      }
   }

   private static boolean tile(Level var0, LevelNavigation.Cache var1, int var2, int var3, double var4, double var6, double var8, boolean var10) {
      LevelNavigation.TileKey var11 = new LevelNavigation.TileKey(
         var2, var3, Double.doubleToLongBits(var4), Double.doubleToLongBits(var6), Double.doubleToLongBits(var8)
      );
      Boolean var12 = var1.flat.get(var11);
      if (var12 != null) {
         return var12;
      } else if (!var10) {
         return false;
      } else if (openTile(var0, var1, var2, var3, var4, var6, var8)) {
         if (var1.flat.size() < 8192) {
            var1.flat.put(var11, true);
         }

         return true;
      } else if (!loaded(var0, var2 + 0.5, var3 + 0.5, var6 + 0.5)) {
         return false;
      } else {
         double var13 = var2 - var6;
         double var15 = var3 - var6;
         double var17 = var2 + 1 + var6;
         double var19 = var3 + 1 + var6;
         Iterable var21 = query(var0, new AABB(var13, var4 + 0.025, var15, var17, var4 + var8, var19));
         if (var21 == null) {
            return false;
         } else if (var21.iterator().hasNext()) {
            if (var1.flat.size() < 8192) {
               var1.flat.put(var11, false);
            }

            return false;
         } else {
            Iterable var22 = query(var0, new AABB(var13, var4 - 0.03, var15, var17, var4 + 0.001, var19));
            if (var22 == null) {
               return false;
            } else {
               ArrayList var23 = new ArrayList();

               for (VoxelShape var25 : (Iterable<VoxelShape>)var22) {
                  for (AABB var27 : var25.toAabbs()) {
                     if (Math.abs(var27.maxY - var4) < 1.0E-7) {
                        var23.add(var27);
                     }
                  }
               }

               boolean var28 = covered(var23, var13, var15, var17, var19);
               if (var1.flat.size() < 8192) {
                  var1.flat.put(var11, var28);
               }

               return var28;
            }
         }
      }
   }

   static boolean flat(Level var0, double var1, double var3, double var5, double var7, double var9, double var11, double var13, boolean var15) {
      if (var0 == null) {
         return false;
      } else {
         LevelNavigation.Cache var16 = CACHE.get();
         var16.sync(var0);
         int var17 = (int)Math.floor(Math.min(var1, var7));
         int var18 = (int)Math.floor(Math.max(var1, var7));
         int var19 = (int)Math.floor(Math.min(var5, var9));
         int var20 = (int)Math.floor(Math.max(var5, var9));
         if (var18 - var17 <= 3 && var20 - var19 <= 3) {
            for (int var21 = var17; var21 <= var18; var21++) {
               for (int var22 = var19; var22 <= var20; var22++) {
                  if (!tile(var0, var16, var21, var22, var3, var11, var13, var15)) {
                     return false;
                  }
               }
            }

            return true;
         } else {
            return false;
         }
      }
   }

   static boolean isLeavesSupport(Level var0, double var1, double var3, double var5, double var7) {
      if (var0 == null) {
         return false;
      } else {
         int var9 = Mth.floor(var3 - 0.05);
         int var10 = Mth.floor(var1 - var7);
         int var11 = Mth.floor(var1 + var7);
         int var12 = Mth.floor(var5 - var7);
         int var13 = Mth.floor(var5 + var7);
         MutableBlockPos var14 = new MutableBlockPos();
         boolean var15 = false;
         boolean var16 = true;

         for (int var17 = var10; var17 <= var11; var17++) {
            for (int var18 = var12; var18 <= var13; var18++) {
               var14.set(var17, var9, var18);
               if (var0.hasChunkAt(var14)) {
                  BlockState var19 = var0.getBlockState(var14);
                  if (!var19.getCollisionShape(var0, var14).isEmpty()) {
                     var15 = true;
                     if (!var19.is(BlockTags.LEAVES)) {
                        var16 = false;
                        break;
                     }
                  }
               }
            }

            if (!var16) {
               break;
            }
         }

         return var15 && var16;
      }
   }

   static double landFloor(Level var0, double var1, double var3, double var5, double var7, double var9, boolean var11, double var12) {
      if (!var11) {
         return clear(var0, var1, var3, var5, var7, var9) ? var3 : Double.NaN;
      } else if (!loaded(var0, var1, var5, var7)) {
         return Double.NaN;
      } else if (flat(var0, var1, var3, var5, var1, var5, var7, var9, false) && !isLeavesSupport(var0, var1, var3, var5, var7)) {
         return var3;
      } else {
         double var14 = Double.NEGATIVE_INFINITY;
         double var16 = Math.max(1.0, var12);
         AABB var18 = new AABB(var1 - var7, var3 - var16 - 0.05, var5 - var7, var1 + var7, var3 + var12 + 0.01, var5 + var7);
         Iterable var19 = query(var0, var18);
         if (var19 == null) {
            return Double.NaN;
         } else {
            for (VoxelShape var21 : (Iterable<VoxelShape>)var19) {
               for (AABB var23 : var21.toAabbs()) {
                  if (var23.maxY <= var3 + var12 + 0.001
                     && var23.maxY >= var3 - var16 - 0.001
                     && var23.maxX > var1 - var7
                     && var23.minX < var1 + var7
                     && var23.maxZ > var5 - var7
                     && var23.minZ < var5 + var7) {
                     var14 = Math.max(var14, var23.maxY);
                  }
               }
            }

            return Double.isFinite(var14) && !isLeavesSupport(var0, var1, var14, var5, var7) && clear(var0, var1, var14, var5, var7, var9) ? var14 : Double.NaN;
         }
      }
   }

   private static boolean barrierSupport(Level var0, double var1, double var3, double var5, double var7) {
      MutableBlockPos var9 = new MutableBlockPos();
      int var10 = Mth.floor(var3 - 1.0E-5);

      for (int var11 = Mth.floor(var1 - var7); var11 <= Mth.floor(var1 + var7 - 1.0E-6); var11++) {
         for (int var12 = Mth.floor(var5 - var7); var12 <= Mth.floor(var5 + var7 - 1.0E-6); var12++) {
            for (int var13 = var10; var13 >= var10 - 1; var13--) {
               BlockState var14 = var0.getBlockState(var9.set(var11, var13, var12));
               if (var14.is(BlockTags.FENCES) || var14.is(BlockTags.WALLS) || var14.getBlock() instanceof FenceGateBlock) {
                  VoxelShape var15 = var14.getCollisionShape(var0, var9);
                  if (!var15.isEmpty() && var13 + var15.max(Axis.Y) >= var3 - 1.0E-5) {
                     return true;
                  }
               }
            }
         }
      }

      return false;
   }

   static double spawnFloor(
      Level var0, CrowdData.Emitter var1, List<InvertedZones.Zone> var2, Set<String> var3, double var4, double var6, double var8, double var10, double var12
   ) {
      return spawnFloor(var0, var1, var2, var3, var4, var6, var8, var10, var12, var6 - 1.0, var6 + 1.0);
   }

   private static boolean hasCenterSupport(double var0, double var2, double var4, double var6, Iterable<VoxelShape> var8) {
      double var9 = Math.min(0.1, Math.max(0.05, var6 * 0.35));

      for (VoxelShape var12 : var8) {
         for (AABB var14 : var12.toAabbs()) {
            if (Math.abs(var14.maxY - var2) <= 0.03
               && var14.maxX > var0 - var9
               && var14.minX < var0 + var9
               && var14.maxZ > var4 - var9
               && var14.minZ < var4 + var9) {
               return true;
            }
         }
      }

      return false;
   }

   static double findGroundDown(
      Level var0, CrowdData.Emitter var1, Set<String> var2, double var3, double var5, double var7, double var9, double var11, int var13
   ) {
      if (var0 != null && loaded(var0, var3, var7, var9) && Double.isFinite(var5)) {
         double var14 = Math.min(var0.getMaxBuildHeight() - var11, var5 + 2.0);
         double var16 = Math.max((double)var0.getMinBuildHeight(), var5 - Math.max(2, var13));
         if (var14 < var16) {
            return Double.NaN;
         } else {
            Iterable var18 = query(var0, new AABB(var3 - var9, var16 - 0.05, var7 - var9, var3 + var9, var14 + 0.05, var7 + var9));
            if (var18 == null) {
               return Double.NaN;
            } else {
               TreeSet<Double> var19 = new TreeSet<>(Comparator.<Double>comparingDouble(var2x -> Math.abs(var2x - var5)).thenComparing(Comparator.reverseOrder()));

               for (VoxelShape var21 : (Iterable<VoxelShape>)var18) {
                  for (AABB var23 : var21.toAabbs()) {
                     if (var23.maxY >= var16
                        && var23.maxY <= var14
                        && var23.maxX > var3 - var9
                        && var23.minX < var3 + var9
                        && var23.maxZ > var7 - var9
                        && var23.minZ < var7 + var9) {
                        var19.add(var23.maxY);
                     }
                  }
               }

               for (double var26 : var19) {
                  if (hasCenterSupport(var3, var26, var7, var9, var18)
                     && !isLeavesSupport(var0, var3, var26, var7, var9)
                     && !barrierSupport(var0, var3, var26, var7, var9)
                     && groundAllowed(var0, var1, var2, var3, var26, var7, var9, false)
                     && clear(var0, var3, var26, var7, var9, var11)) {
                     return var26;
                  }
               }

               double var25 = CrowdWater.surface(var0, var3, var5, var7);
               if (Double.isFinite(var25) && var25 >= var16 && var25 <= var14) {
                  double var27 = CrowdWater.floatingFeet(var0, var3, var7, var25, var11);
                  if (groundAllowed(var0, var1, var2, var3, var27, var7, var9, true) && clear(var0, var3, var27, var7, var9, var11)) {
                     return var27;
                  }
               }

               return Double.NaN;
            }
         }
      } else {
         return Double.NaN;
      }
   }

   static double spawnFloor(
      Level var0,
      CrowdData.Emitter var1,
      List<InvertedZones.Zone> var2,
      Set<String> var3,
      double var4,
      double var6,
      double var8,
      double var10,
      double var12,
      double var14,
      double var16
   ) {
      if (var0 != null && loaded(var0, var4, var8, var10)) {
         double var18 = PathBranches.spawnReference(var1, var4, var6, var8);
         if (!Double.isFinite(var18)) {
            return Double.NaN;
         } else {
            boolean var20 = var1 != null && InfoPoints.isSpawn(var1);
            double var21 = Math.max((double)var0.getMinBuildHeight(), var1 == null ? var14 : var18 - (var20 ? 6.0 : 1.0));
            double var23 = Math.min(var0.getMaxBuildHeight() - var12, var1 == null ? var16 : var18 + (var20 ? 4.0 : 1.0));
            if (var23 < var21) {
               return Double.NaN;
            } else {
               boolean var25 = var1 == null || var1.ground || hasGroundFilter(var1) || var20;
               double var26 = CrowdWater.surface(var0, var4, var18, var8);
               if (var26 >= var21 && var26 <= var23) {
                  double var28 = CrowdWater.floatingFeet(var0, var4, var8, var26, var12);
                  if (groundAllowed(var0, var1, var3, var4, var28, var8, var10, true)
                     && clear(var0, var4, var28, var8, var10, var12)
                     && (var2 == null || !InvertedZones.blocksMovement(var2, var1, var4, var28, var8, var10))) {
                     return var28;
                  }
               }

               if (!var25) {
                  double var36 = clear(var0, var4, var18, var8, var10, var12) && !barrierSupport(var0, var4, var18, var8, var10) ? var18 : Double.NaN;
                  return !Double.isFinite(var36) || var2 != null && InvertedZones.blocksMovement(var2, var1, var4, var36, var8, var10) ? Double.NaN : var36;
               } else {
                  Iterable var35 = query(var0, new AABB(var4 - var10, var21 - 0.01, var8 - var10, var4 + var10, var23 + 0.01, var8 + var10));
                  if (var35 == null) {
                     return Double.NaN;
                  } else {
                     TreeSet<Double> var29 = new TreeSet<>(Comparator.<Double>comparingDouble(var2x -> Math.abs(var2x - var18)).thenComparingDouble(var0x -> var0x));

                     for (VoxelShape var31 : (Iterable<VoxelShape>)var35) {
                        for (AABB var33 : var31.toAabbs()) {
                           if (var33.maxY >= var21
                              && var33.maxY <= var23
                              && var33.maxX > var4 - var10
                              && var33.minX < var4 + var10
                              && var33.maxZ > var8 - var10
                              && var33.minZ < var8 + var10) {
                              var29.add(var33.maxY);
                           }
                        }
                     }

                     for (double var39 : var29) {
                        if (hasCenterSupport(var4, var39, var8, var10, var35)
                           && !isLeavesSupport(var0, var4, var39, var8, var10)
                           && !barrierSupport(var0, var4, var39, var8, var10)
                           && groundAllowed(var0, var1, var3, var4, var39, var8, var10, false)
                           && clear(var0, var4, var39, var8, var10, var12)
                           && (var2 == null || !InvertedZones.blocksMovement(var2, var1, var4, var39, var8, var10))) {
                           return var39;
                        }
                     }

                     for (int var38 = Mth.floor(var21); var38 <= Mth.floor(var23); var38++) {
                        double var40 = CrowdWater.surface(var0, var4, var38 + 0.5, var8);
                        if (Double.isFinite(var40)) {
                           double var41 = CrowdWater.floatingFeet(var0, var4, var8, var40, var12);
                           if (var40 >= var21
                              && var40 <= var23
                              && groundAllowed(var0, var1, var3, var4, var41, var8, var10, true)
                              && clear(var0, var4, var41, var8, var10, var12)
                              && (var2 == null || !InvertedZones.blocksMovement(var2, var1, var4, var41, var8, var10))) {
                              return var41;
                           }
                        }
                     }

                     return Double.NaN;
                  }
               }
            }
         }
      } else {
         return Double.NaN;
      }
   }

   private static boolean releaseDoor(Level var0, CrowdData.Emitter var1, double[] var2, boolean[] var3, double var4, double var6, boolean var8) {
      Vec3 var9 = CrowdDoors.release(var0, var1, var2[0], var2[1], var2[2], var4, var6, var8, var3[1]);
      if (var9 == null) {
         return false;
      } else {
         var2[0] = var9.x;
         var2[2] = var9.z;
         var2[3] = 0.0;
         var3[0] = var3[2] = false;
         return true;
      }
   }

   static boolean settle(Level var0, CrowdData.Emitter var1, double[] var2, boolean[] var3, double var4, double var6, double var8, boolean var10, double var11) {
      if (var0 == null) {
         return false;
      } else {
         var10 |= hasGroundFilter(var1);
         double var13 = var2[0];
         double var15 = var2[1];
         double var17 = var2[2];
         double var19 = var2[3];
         if (var10 && dryFloor(var0, var13, var15, var17, var13, var17, var4, var6)) {
            var3[0] = var3[1] = var3[2] = false;
            var2[3] = 0.0;
            return true;
         } else {
            double var21 = CrowdWater.surface(var0, var13, var15, var17);
            boolean var23 = Double.isFinite(var21);
            var3[1] = var23;
            if (var23) {
               var3[0] = false;
               var2[3] = 0.0;
               double var39 = CrowdWater.floatingFeet(var0, var13, var17, var21, var6);
               if (!clear(var0, var13, var15, var17, var4, var6)) {
                  if (releaseDoor(var0, var1, var2, var3, var4, var6, var10)) {
                     return false;
                  } else {
                     var3[2] = true;
                     return false;
                  }
               } else {
                  var3[2] = false;
                  if (Math.abs(var39 - var15) < 0.001) {
                     return true;
                  } else {
                     double var40 = var15 + Compat1201.clamp(var39 - var15, -2.4 * var11, 2.4 * var11);
                     if (!vertical(var0, var13, var15, var17, var40, var4, var6)) {
                        return false;
                     } else {
                        var2[1] = var40;
                        return false;
                     }
                  }
               }
            } else if (!var10) {
               var3[2] = !clear(var0, var13, var15, var17, var4, var6);
               if (var3[2] && releaseDoor(var0, var1, var2, var3, var4, var6, false)) {
                  return false;
               } else {
                  var3[0] = false;
                  var2[3] = 0.0;
                  return !var3[2];
               }
            } else if (flat(var0, var13, var15, var17, var13, var17, var4, var6, true)) {
               var3[2] = false;
               var3[0] = false;
               var2[3] = 0.0;
               return true;
            } else if (!loaded(var0, var13, var17, var4)) {
               return false;
            } else {
               double var24 = Math.min(12.0, var19 + 9.8 * var11);
               double var26 = Math.min(1.8, Math.max(0.04, var24 * var11));
               Iterable var28 = query(var0, new AABB(var13 - var4, var15 - var26 - 0.03, var17 - var4, var13 + var4, var15 + var6, var17 + var4));
               if (var28 == null) {
                  return false;
               } else {
                  double var29 = Double.NEGATIVE_INFINITY;
                  double var31 = var15;
                  boolean var33 = false;

                  for (VoxelShape var35 : (Iterable<VoxelShape>)var28) {
                     for (AABB var37 : var35.toAabbs()) {
                        if (!(var37.maxX <= var13 - var4 + 1.0E-7)
                           && !(var37.minX >= var13 + var4 - 1.0E-7)
                           && !(var37.maxZ <= var17 - var4 + 1.0E-7)
                           && !(var37.minZ >= var17 + var4 - 1.0E-7)) {
                           if (var37.maxY > var15 + 0.025 && var37.minY < var15 + var6 - 0.001) {
                              var33 = true;
                              var31 = Math.max(var31, var37.maxY);
                           }

                           if (var37.maxY <= var15 + 0.025 && var37.maxY >= var15 - var26 - 0.001) {
                              var29 = Math.max(var29, var37.maxY);
                           }
                        }
                     }
                  }

                  if (!var33) {
                     var3[2] = false;
                     if (Double.isFinite(var29) && Math.abs(var29 - var15) < 0.026) {
                        var2[1] = var29;
                        var3[0] = false;
                        var2[3] = 0.0;
                        return true;
                     } else {
                        double var41 = Double.isFinite(var29) ? var29 : var15 - var26;
                        if (!Double.isFinite(var41) || var41 >= var15 - 0.001) {
                           return false;
                        } else if (var41 < var0.getMinBuildHeight()) {
                           var3[0] = false;
                           var2[3] = 0.0;
                           return false;
                        } else {
                           var2[1] = var41;
                           var2[3] = Double.isFinite(var29) ? 0.0 : var24;
                           var3[0] = !Double.isFinite(var29);
                           return false;
                        }
                     }
                  } else if (releaseDoor(var0, var1, var2, var3, var4, var6, var10)) {
                     return false;
                  } else if (var31 > var15 && var31 <= var15 + var8 + 0.001 && clear(var0, var13, var31, var17, var4, var6)) {
                     var2[1] = var31;
                     var3[2] = false;
                     var3[0] = false;
                     var2[3] = 0.0;
                     return true;
                  } else {
                     var3[2] = true;
                     var3[0] = false;
                     var2[3] = 0.0;
                     return false;
                  }
               }
            }
         }
      }
   }

   static double traceOpeningDoors(
      Level var0,
      CrowdData.Emitter var1,
      List<InvertedZones.Zone> var2,
      Set<String> var3,
      double var4,
      double var6,
      double var8,
      double var10,
      double var12,
      double var14,
      double var16,
      boolean var18,
      boolean var19,
      boolean var20
   ) {
      double var21 = trace(var0, var1, var2, var3, var4, var6, var8, var10, var12, var14, var16, var18, var19, var20);
      if (!Double.isFinite(var21) && var0 instanceof ServerLevel var23 && !Double.isFinite(CrowdWater.surface(var0, var4, var6, var8))) {
         BlockPos var24 = CrowdDoors.openableClosedInPath(var0, var4, var6, var8, var14, var16, var10, var12);
         if (var24 != null && CrowdDoors.tryOpenServer(var23, var23.getGameTime(), var24)) {
            invalidateCaches();
            var21 = trace(var0, var1, var2, var3, var4, var6, var8, var10, var12, var14, var16, var18, var19, var20);
         }
      }

      return var21;
   }

   static double trace(
      Level var0,
      CrowdData.Emitter var1,
      List<InvertedZones.Zone> var2,
      Set<String> var3,
      double var4,
      double var6,
      double var8,
      double var10,
      double var12,
      double var14,
      double var16,
      boolean var18,
      boolean var19,
      boolean var20
   ) {
      if (var0 == null) {
         return Double.NaN;
      } else {
         var18 |= hasGroundFilter(var1);
         if (var2 != null && InvertedZones.blocksStep(var2, var1, var4, var6, var8, var10, var12, var14)) {
            return Double.NaN;
         } else {
            int var21 = Math.max(1, (int)Math.ceil(Math.hypot(var10 - var4, var12 - var8) / 0.1));
            if (var21 > 24) {
               return Double.NaN;
            } else {
               double var22 = var4;
               double var24 = var8;
               boolean var26 = var18 && dryFloor(var0, var4, var6, var8, var10, var12, var14, var16);
               double var27 = var26 ? Double.NaN : CrowdWater.surface(var0, var4, var6, var8);
               if (!var18
                  || !var26 && (Double.isFinite(var27) || Double.isFinite(CrowdWater.surface(var0, var10, var6, var12)))
                  || var1 != null && !var19 && !PathBranches.travelSegment(var1, var4, var8, var10, var12, var14, var20)
                  || !var26 && !flat(var0, var4, var6, var8, var10, var12, var14, var16, true)) {
                  double var45 = DiffuserData.climb(var1);
                  LevelNavigation.LandSweep var31 = null;

                  for (int var32 = 1; var32 <= var21; var32++) {
                     double var33 = var22 + (var10 - var22) * var32 / var21;
                     double var35 = var24 + (var12 - var24) * var32 / var21;
                     if (var1 != null && !var19 && !PathBranches.travelSegment(var1, var4, var8, var33, var35, var14, var20)) {
                        return Double.NaN;
                     }

                     double var37 = CrowdWater.surface(var0, var33, var6, var35);
                     boolean var39 = var18 && !Double.isFinite(var27) && !Double.isFinite(var37);
                     double var40;
                     if (var39) {
                        if (var31 == null) {
                           var31 = LevelNavigation.LandSweep.load(var0, var4, var6, var8, var10, var12, var14, var16, var45, var21 - var32 + 1);
                        }

                        if (var31 == null) {
                           return Double.NaN;
                        }

                        var40 = var31.floor(var33, var6, var35, var45);
                        if (!Double.isFinite(var40)) {
                           return Double.NaN;
                        }

                        double var42 = Math.max(var6, var40);
                        if (!var31.clear(var4, var8, var33, var35, var42, var42)) {
                           return Double.NaN;
                        }

                        if (var40 > var6 && !var31.clear(var4, var8, var4, var8, var6, var40)
                           || var40 < var6 && !var31.clear(var33, var35, var33, var35, var40, var6)) {
                           return Double.NaN;
                        }
                     } else if (Double.isFinite(var37)) {
                        var40 = CrowdWater.floatingFeet(var0, var33, var35, var37, var16);
                        if (!clear(var0, var33, var40, var35, var14, var16)) {
                           return Double.NaN;
                        }
                     } else {
                        double var46 = Double.isFinite(var27) ? Math.max(var6, var27) : var6;
                        var40 = landFloor(var0, var33, var46, var35, var14, var16, var18, var45);
                        if (!Double.isFinite(var40)) {
                           return Double.NaN;
                        }
                     }

                     if (!var39) {
                        var31 = null;
                     }

                     if (!groundAllowed(var0, var1, var3, var33, var40, var35, var14, Double.isFinite(var37))) {
                        return Double.NaN;
                     }

                     if (Math.abs(var40 - var6) > 1.0E-6
                        && !var39
                        && (
                           !vertical(var0, var40 > var6 ? var4 : var33, var6, var40 > var6 ? var8 : var35, var40, var14, var16)
                              || !corridor(var0, var4, Math.max(var6, var40), var8, var33, var35, var14, var16)
                        )) {
                        return Double.NaN;
                     }

                     var4 = var33;
                     var6 = var40;
                     var8 = var35;
                     var27 = var37;
                  }

                  return var6;
               } else {
                  if (hasGroundFilter(var1)) {
                     for (int var29 = 1; var29 <= var21; var29++) {
                        double var30 = (double)var29 / var21;
                        if (!groundAllowed(var0, var1, var3, var4 + (var10 - var4) * var30, var6, var8 + (var12 - var8) * var30, var14, false)) {
                           return Double.NaN;
                        }
                     }
                  }

                  return var6;
               }
            }
         }
      }
   }

   private static final class Cache {
      final Map<LevelNavigation.TileKey, Boolean> flat = new HashMap<>();
      final Map<LevelNavigation.SweepBounds, List<AABB>> sweeps = new HashMap<>();
      final Map<LevelNavigation.ColumnKey, Boolean> openColumns = new HashMap<>();
      final long[] chunkRevision = new long[1024];
      long revision;
      Level level;
      long tick = Long.MIN_VALUE;

      void sync(Level var1) {
         long var2 = var1.getGameTime();
         if (this.level != var1 || this.tick != var2) {
            this.clear();
            this.level = var1;
            this.tick = var2;
         }
      }

      void clear() {
         this.sweeps.clear();
         this.flat.clear();
         this.openColumns.clear();
      }
   }

   private record ColumnKey(int x, int z, int feet, int top) {
   }

   private record LandSweep(List<AABB> boxes, double radius, double height) {
      static LevelNavigation.LandSweep load(
         Level var0, double var1, double var3, double var5, double var7, double var9, double var11, double var13, double var15, int var17
      ) {
         double var18 = Math.min(var1, var7) - var11;
         double var20 = Math.min(var5, var9) - var11;
         double var22 = Math.max(var1, var7) + var11;
         double var24 = Math.max(var5, var9) + var11;
         if (!LevelNavigation.loaded(var0, var18, var20, var22, var24)) {
            return null;
         } else {
            double var26 = var3 - var17 * Math.max(1.0, var15) - 0.05;
            double var28 = var3 + var17 * var15 + var13;
            LevelNavigation.SweepBounds var30 = new LevelNavigation.SweepBounds(
               Mth.floor(var18), Mth.floor(var26), Mth.floor(var20), Mth.ceil(var22), Mth.ceil(var28), Mth.ceil(var24)
            );
            LevelNavigation.Cache var31 = LevelNavigation.CACHE.get();
            var31.sync(var0);
            List var32 = var31.sweeps.get(var30);
            if (var32 != null) {
               return new LevelNavigation.LandSweep(var32, var11, var13);
            } else {
               Iterable var33 = LevelNavigation.query(var0, new AABB(var30.x0, var30.y0, var30.z0, var30.x1, var30.y1, var30.z1));
               if (var33 == null) {
                  return null;
               } else {
                  ArrayList var36 = new ArrayList();

                  for (VoxelShape var35 : (Iterable<VoxelShape>)var33) {
                     var36.addAll(var35.toAabbs());
                  }

                  if (var31.sweeps.size() < 512) {
                     var31.sweeps.put(var30, var36);
                  }

                  return new LevelNavigation.LandSweep(var36, var11, var13);
               }
            }
         }
      }

      double floor(double var1, double var3, double var5, double var7) {
         double var9 = var3 - Math.max(1.0, var7) - 0.001;
         double var11 = var3 + var7 + 0.001;
         double var13 = Double.NEGATIVE_INFINITY;

         for (AABB var16 : this.boxes) {
            if (var16.maxY >= var9
               && var16.maxY <= var11
               && var16.maxY > var13
               && var16.maxX > var1 - this.radius
               && var16.minX < var1 + this.radius
               && var16.maxZ > var5 - this.radius
               && var16.minZ < var5 + this.radius) {
               var13 = var16.maxY;
            }
         }

         return var13;
      }

      boolean clear(double var1, double var3, double var5, double var7, double var9, double var11) {
         for (AABB var14 : this.boxes) {
            if (!(var14.maxY <= var9 + 0.025) && !(var14.minY >= var11 + this.height)) {
               double var15 = var14.minX - this.radius + 1.0E-7;
               double var17 = var14.maxX + this.radius - 1.0E-7;
               double var19 = var14.minZ - this.radius + 1.0E-7;
               double var21 = var14.maxZ + this.radius - 1.0E-7;
               if (PlannerDashes.clip(var1, var3, var5, var7, var15, var19, var17, var21) != null) {
                  return false;
               }
            }
         }

         return true;
      }
   }

   static final class StandingCell {
      int bx;
      int by;
      int bz;
      int slot;
      double x;
      double y;
      double z;
      boolean water;
      boolean flatCell;
      long version;
      long expires = Long.MIN_VALUE;

      boolean sameColumn(double var1, double var3) {
         return this.bx == Mth.floor(var1) && this.bz == Mth.floor(var3);
      }

      boolean matches(double var1, double var3, double var5, long var7) {
         return var7 < this.expires
            && var3 == this.y
            && this.sameColumn(var1, var5)
            && (this.flatCell || var1 == this.x && var5 == this.z)
            && this.version == LevelNavigation.CACHE.get().chunkRevision[this.slot];
      }

      void remember(ServerLevel var1, double var2, double var4, double var6, boolean var8, double var9, double var11, long var13, int var15) {
         this.x = var2;
         this.y = var4;
         this.z = var6;
         this.bx = Mth.floor(this.x);
         this.by = Mth.floor(this.y);
         this.bz = Mth.floor(this.z);
         this.slot = LevelNavigation.chunkSlot(this.bx >> 4, this.bz >> 4);
         this.water = var8;
         this.flatCell = !var8
            && this.by == var4
            && LevelNavigation.dryFloor(var1, this.bx + 0.5, var4, this.bz + 0.5, this.bx + 0.5, this.bz + 0.5, var9 + 0.5, var11);
         this.version = LevelNavigation.CACHE.get().chunkRevision[this.slot];
         this.expires = var13 + 12L + (var15 & 7);
      }
   }

   private record SweepBounds(int x0, int y0, int z0, int x1, int y1, int z1) {
   }

   private record TileKey(int x, int z, long y, long r, long h) {
   }
}
