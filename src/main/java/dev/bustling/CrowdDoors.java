package dev.bustling;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class CrowdDoors {
   static volatile BiConsumer<BlockPos, Boolean> clientDoorSync;
   private static final double MAX_INTERACT_DISTANCE_SQR = 16384.0;
   private static final Long2LongOpenHashMap COOLDOWN = new Long2LongOpenHashMap();
   private static final Map<BlockPos, Long> AUTO_OPENED = new HashMap<>();
   private static final Map<ServerLevel, Map<BlockPos, CrowdDoors.DoorTimer>> SERVER_DOORS = new WeakHashMap<>();

   static {
      COOLDOWN.defaultReturnValue(Long.MIN_VALUE);
   }

   private CrowdDoors() {
   }

   static void clear() {
      COOLDOWN.clear();
      AUTO_OPENED.clear();
   }

   static void clearServer() {
      SERVER_DOORS.clear();
   }

   static boolean isHandOpenable(BlockState var0) {
      Block var2;
      if ((var2 = var0.getBlock()) instanceof DoorBlock) {
         DoorBlock var1 = (DoorBlock)var2;
         return var1.type().canOpenByHand();
      } else {
         return var0.getBlock() instanceof FenceGateBlock;
      }
   }

   static BlockPos normalize(BlockState var0, BlockPos var1) {
      return var0.getBlock() instanceof DoorBlock && var0.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? var1.below() : var1;
   }

   static BlockPos openableClosedInPath(Level var0, double var1, double var3, double var5, double var7, double var9, double var11, double var13) {
      if (var0 == null) {
         return null;
      } else {
         double var15 = var7 + 0.2;
         int var17 = Mth.floor(Math.min(var1, var11) - var15);
         int var18 = Mth.floor(Math.max(var1, var11) + var15);
         int var19 = Mth.floor(Math.min(var5, var13) - var15);
         int var20 = Mth.floor(Math.max(var5, var13) + var15);
         int var21 = Mth.floor(var3);
         int var22 = Mth.floor(var3 + Math.max(0.8, var9 - 0.05));
         MutableBlockPos var23 = new MutableBlockPos();

         for (int var24 = var17; var24 <= var18; var24++) {
            for (int var25 = var19; var25 <= var20; var25++) {
               for (int var26 = var21; var26 <= var22; var26++) {
                  var23.set(var24, var26, var25);
                  if (var0.hasChunkAt(var23)) {
                     BlockState var27 = var0.getBlockState(var23);
                     if (isHandOpenable(var27)) {
                        boolean var28 = var27.getBlock() instanceof DoorBlock
                           ? (Boolean)var27.getValue(DoorBlock.OPEN)
                           : (Boolean)var27.getValue(FenceGateBlock.OPEN);
                        if (!var28) {
                           return normalize(var27, var23).immutable();
                        }
                     }
                  }
               }
            }
         }

         return null;
      }
   }

   static Vec3 release(Level var0, CrowdData.Emitter var1, double var2, double var4, double var6, double var8, double var10, boolean var12, boolean var13) {
      AABB var14 = new AABB(var2 - var8, var4 + 0.025, var6 - var8, var2 + var8, var4 + var10 - 0.001, var6 + var8);
      MutableBlockPos var15 = new MutableBlockPos();

      for (int var16 = Mth.floor(var14.minX); var16 <= Mth.floor(var14.maxX); var16++) {
         for (int var17 = Mth.floor(var14.minZ); var17 <= Mth.floor(var14.maxZ); var17++) {
            for (int var18 = Mth.floor(var14.minY) - 1; var18 <= Mth.floor(var14.maxY); var18++) {
               var15.set(var16, var18, var17);
               if (var0.hasChunkAt(var15)) {
                  BlockState var19 = var0.getBlockState(var15);
                  if (isHandOpenable(var19)) {
                     for (AABB var20 : var19.getCollisionShape(var0, var15).toAabbs()) {
                        AABB var22 = var20.move(var15);
                        if (var22.intersects(var14)) {
                           if (CrowdGround.occupied(var0, var14)) {
                              return null;
                           }

                           boolean var23 = var19.getBlock() instanceof DoorBlock && (Boolean)var19.getValue(DoorBlock.OPEN);
                           double var24 = var8 + 0.002;
                           double[] var26 = new double[]{
                              var22.minX - var24 - var2, var22.maxX + var24 - var2, var22.minZ - var24 - var6, var22.maxZ + var24 - var6
                           };
                           boolean var27 = PathBranches.insideTravelArea(var1, var2, var6, var8);
                           double var28 = Math.min(0.85, var8 + 0.25);
                           Vec3 var30 = new Vec3(var2, var4, var6);

                           for (int var31 = 0; var31 < 4; var31++) {
                              double var32 = var26[var31];
                              if (!(Math.abs(var32) >= var28) && (var23 || !(Math.abs(var32) > Math.abs(var26[var31 ^ 1])))) {
                                 double var34 = var31 < 2 ? var32 : 0.0;
                                 double var36 = var31 < 2 ? 0.0 : var32;
                                 double var38 = var2 + var34;
                                 double var40 = var6 + var36;
                                 if ((!var27 || PathBranches.insideTravelArea(var1, var38, var40, var8))
                                    && LevelNavigation.loaded(var0, var38, var40, var8)
                                    && !CrowdGround.occupied(var0, var14.expandTowards(var34, 0.0, var36))
                                    && !LevelNavigation.query(var0, var14.move(var34, 0.0, var36)).iterator().hasNext()
                                    && (
                                       !var12
                                          || var13
                                          || LevelNavigation.query(
                                                var0, new AABB(var38 - var8, var4 - 0.027, var40 - var8, var38 + var8, var4 + 0.025, var40 + var8)
                                             )
                                             .iterator()
                                             .hasNext()
                                    )
                                    && (
                                       !LevelNavigation.hasGroundFilter(var1)
                                          || LevelNavigation.groundAllowed(var0, var1, LevelNavigation.groundIds(var1), var38, var4, var40, var8, var13)
                                    )) {
                                    var28 = Math.abs(var32);
                                    var30 = new Vec3(var38, var4, var40);
                                 }
                              }
                           }

                           return var30;
                        }
                     }
                  }
               }
            }
         }
      }

      return null;
   }

   static boolean tryOpen(Level var0, long var1, BlockPos var3) {
      if (var0 != null && var3 != null && var0.hasChunkAt(var3)) {
         BlockState var4 = var0.getBlockState(var3);
         if (!isHandOpenable(var4)) {
            return false;
         } else {
            BlockPos var5 = normalize(var4, var3).immutable();
            AUTO_OPENED.put(var5, var1 + 60L);
            long var6 = var5.asLong();
            if (var1 < COOLDOWN.get(var6)) {
               return true;
            } else {
               COOLDOWN.put(var6, var1 + 4L);
               toggleClientAndNotify(var0, var5, true);
               return true;
            }
         }
      } else {
         return false;
      }
   }

   static void keepOpenNearby(Level var0, long var1, double var3, double var5, double var7, double var9) {
      if (!AUTO_OPENED.isEmpty()) {
         int var11 = Mth.floor(var3);
         int var12 = Mth.floor(var7);
         int var13 = Mth.floor(var5);

         for (Entry var14 : AUTO_OPENED.entrySet()) {
            BlockPos var16 = (BlockPos)var14.getKey();
            if (Math.abs(var16.getY() - var13) <= 2 && Math.abs(var16.getX() - var11) <= 1 && Math.abs(var16.getZ() - var12) <= 1) {
               double var17 = var16.getX() + 0.5 - var3;
               double var19 = var16.getZ() + 0.5 - var7;
               if (var17 * var17 + var19 * var19 <= (var9 + 1.15) * (var9 + 1.15)) {
                  var14.setValue(Math.max((Long)var14.getValue(), var1 + 40L));
               }
            }
         }
      }
   }

   static void autoClose(Level var0, long var1, Predicate<BlockPos> var3) {
      if (var0 != null && !AUTO_OPENED.isEmpty()) {
         Iterator var4 = AUTO_OPENED.entrySet().iterator();

         while (var4.hasNext()) {
            Entry var5 = (Entry)var4.next();
            BlockPos var6 = (BlockPos)var5.getKey();
            if (!var0.hasChunkAt(var6) || !isHandOpenable(var0.getBlockState(var6))) {
               COOLDOWN.remove(var6.asLong());
               var4.remove();
            } else if (var1 >= (Long)var5.getValue()) {
               if (var3.test(var6)) {
                  var5.setValue(var1 + 25L);
               } else {
                  COOLDOWN.remove(var6.asLong());
                  toggleClientAndNotify(var0, var6, false);
                  var4.remove();
               }
            }
         }
      }
   }

   static boolean tryOpenServer(ServerLevel var0, long var1, BlockPos var3) {
      if (var0 != null && var3 != null && var0.hasChunkAt(var3)) {
         BlockState var4 = var0.getBlockState(var3);
         if (!isHandOpenable(var4)) {
            return false;
         } else {
            BlockPos var5 = normalize(var4, var3).immutable();
            Map<BlockPos, CrowdDoors.DoorTimer> var6 = SERVER_DOORS.computeIfAbsent(var0, var0x -> new HashMap<>());
            CrowdDoors.DoorTimer var7 = var6.computeIfAbsent(var5, var0x -> new CrowdDoors.DoorTimer());
            var7.closeAt = var1 + 60L;
            if (var1 < var7.nextOpen) {
               return true;
            } else {
               var7.nextOpen = var1 + 4L;
               setState(var0, var5, true, true);
               return true;
            }
         }
      } else {
         return false;
      }
   }

   static void keepOpenNearbyServer(ServerLevel var0, long var1, double var3, double var5, double var7, double var9) {
      Map var11 = SERVER_DOORS.get(var0);
      if (var11 != null) {
         int var12 = Mth.floor(var3);
         int var13 = Mth.floor(var7);
         int var14 = Mth.floor(var5);

         for (Entry<BlockPos, CrowdDoors.DoorTimer> var15 : ((Map<BlockPos, CrowdDoors.DoorTimer>)var11).entrySet()) {
            BlockPos var17 = (BlockPos)var15.getKey();
            if (Math.abs(var17.getY() - var14) <= 2 && Math.abs(var17.getX() - var12) <= 1 && Math.abs(var17.getZ() - var13) <= 1) {
               double var18 = var17.getX() + 0.5 - var3;
               double var20 = var17.getZ() + 0.5 - var7;
               if (var18 * var18 + var20 * var20 <= (var9 + 1.15) * (var9 + 1.15)) {
                  CrowdDoors.DoorTimer var22 = (CrowdDoors.DoorTimer)var15.getValue();
                  var22.closeAt = Math.max(var22.closeAt, var1 + 40L);
               }
            }
         }
      }
   }

   static boolean hasPendingServerDoors() {
      return !SERVER_DOORS.isEmpty();
   }

   static void autoCloseServer(ServerLevel var0, long var1, Predicate<BlockPos> var3) {
      Map var4 = SERVER_DOORS.get(var0);
      if (var4 != null) {
         Iterator var5 = var4.entrySet().iterator();

         while (var5.hasNext()) {
            Entry var6 = (Entry)var5.next();
            BlockPos var7 = (BlockPos)var6.getKey();
            CrowdDoors.DoorTimer var8 = (CrowdDoors.DoorTimer)var6.getValue();
            if (var1 >= var8.closeAt && var0.hasChunkAt(var7)) {
               if (!isHandOpenable(var0.getBlockState(var7))) {
                  var5.remove();
               } else if (var3.test(var7)) {
                  var8.closeAt = var1 + 25L;
               } else {
                  setState(var0, var7, false, true);
                  var5.remove();
               }
            }
         }

         if (var4.isEmpty()) {
            SERVER_DOORS.remove(var0);
         }
      }
   }

   private static void toggleClientAndNotify(Level var0, BlockPos var1, boolean var2) {
      setState(var0, var1, var2, false);
      BiConsumer var3 = clientDoorSync;
      if (var3 != null) {
         var3.accept(var1, var2);
      }
   }

   static void applyServer(ServerPlayer var0, BlockPos var1, boolean var2) {
      ServerLevel var3 = var0.serverLevel();
      if (var1 != null && var3.hasChunkAt(var1)) {
         double var4 = var0.position().distanceToSqr(var1.getX() + 0.5, var1.getY() + 0.5, var1.getZ() + 0.5);
         if (!(var4 > 16384.0)) {
            setState(var3, var1, var2, true);
         }
      }
   }

   private static void invalidate(Level var0, BlockPos var1) {
      CrowdBarrier.invalidate(var1);
      CrowdGround.invalidate(var1);
      if (var0 instanceof ServerLevel var2) {
         LevelNavigation.blockChanged(var2, var1);
      }
   }

   private static void setState(Level var0, BlockPos var1, boolean var2, boolean var3) {
      if (var0.hasChunkAt(var1)) {
         BlockState var4 = var0.getBlockState(var1);
         Block var6;
         if ((var6 = var4.getBlock()) instanceof DoorBlock) {
            DoorBlock var5 = (DoorBlock)var6;
            if (var5.type().canOpenByHand()) {
               if ((Boolean)var4.getValue(DoorBlock.OPEN) != var2) {
                  var5.setOpen(null, var0, var4, var1, var2);
                  invalidate(var0, normalize(var4, var1));
               }

               return;
            }
         }

         if (var4.getBlock() instanceof FenceGateBlock && (Boolean)var4.getValue(FenceGateBlock.OPEN) != var2) {
            var0.setBlock(var1, (BlockState)var4.setValue(FenceGateBlock.OPEN, var2), 10);
            invalidate(var0, var1);
            if (var3) {
               var0.playSound(
                  null,
                  var1,
                  var2 ? SoundEvents.FENCE_GATE_OPEN : SoundEvents.FENCE_GATE_CLOSE,
                  SoundSource.BLOCKS,
                  1.0F,
                  var0.random.nextFloat() * 0.1F + 0.9F
               );
            }

            var0.gameEvent(null, var2 ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, var1);
         }
      }
   }

   private static final class DoorTimer {
      long closeAt;
      long nextOpen = Long.MIN_VALUE;
   }
}
