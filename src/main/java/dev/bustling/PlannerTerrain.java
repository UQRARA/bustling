package dev.bustling;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.HolderLookup.RegistryLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.VoxelShape;

final class PlannerTerrain {
   private static final int TILE = 32;
   private static final int MAX_CACHED_TILES = 1024;
   private static final int TILES_PER_TICK = 12;
   private static final int VISIBLE_TILE_LIMIT = 360;
   private static final int COMPLETE_REFRESH_TICKS = 140;
   private static final int INCOMPLETE_REFRESH_TICKS = 80;
   private static final int MAX_MEMORY_CHUNKS = 8192;
   private static final int MAX_INFLIGHT_CHUNKS = 48;
   private static final int UNKNOWN = -14272955;
   private static final PlannerTerrain.ChunkSurface EMPTY_SURFACE = new PlannerTerrain.ChunkSurface(null, null, false);
   private static final Map<ClientLevel, PlannerTerrain.ChunkMemory> LEVEL_MEMORY = new WeakHashMap<>();
   private static int passiveCursor;
   private final Minecraft minecraft;
   private final ClientLevel level;
   private final PlannerTerrain.ChunkMemory memory;
   private final XaeroPlannerSource xaero = new XaeroPlannerSource();
   private final LinkedHashMap<PlannerTerrain.Key, PlannerTerrain.Tile> tiles = new LinkedHashMap<>(64, 0.75F, true);
   private final Set<Long> inFlightChunks = new HashSet<>();
   private final Set<Long> neededChunks = new HashSet<>();
   private int tick;
   private int serial;
   private final MutableBlockPos lookup = new MutableBlockPos();

   PlannerTerrain(Minecraft var1, ClientLevel var2) {
      this.minecraft = var1;
      this.level = var2;
      this.memory = memoryFor(var2);
   }

   private static PlannerTerrain.ChunkMemory memoryFor(ClientLevel var0) {
      return LEVEL_MEMORY.computeIfAbsent(var0, var0x -> new PlannerTerrain.ChunkMemory());
   }

   static void captureNearby(Minecraft var0) {
      ClientLevel var1 = var0.level;
      if (var1 != null && var0.player != null) {
         byte var2 = 8;
         int var3 = var2 * 2 + 1;
         int var4 = Math.floorMod(passiveCursor++, var3 * var3);
         int var5 = var0.player.chunkPosition().x + var4 % var3 - var2;
         int var6 = var0.player.chunkPosition().z + var4 / var3 - var2;
         PlannerTerrain.ChunkMemory var7 = memoryFor(var1);
         long var8 = chunkKey(var5, var6);
         PlannerTerrain.ChunkSurface var10 = var7.get(var8);
         if (var10 == null || !var10.live) {
            LevelChunk var11 = var1.getChunkSource().getChunk(var5, var6, ChunkStatus.FULL, false);
            if (var11 != null && !var11.isEmpty()) {
               var7.put(var8, captureLiveChunk(var1, var11, new MutableBlockPos()));
            }
         }
      }
   }

   void update(double var1, double var3, double var5, int var7, int var8, int var9) {
      this.tick++;
      if (this.xaero.refresh(this.level, this.tick)) {
         this.tiles.entrySet().removeIf(var1x -> {
            if (var1x.getKey().ceiling < this.level.getMaxBuildHeight() - 1) {
               return false;
            } else {
               this.minecraft.getTextureManager().release(var1x.getValue().texture);
               return true;
            }
         });
      }

      int var10 = this.memory.revision + this.xaero.serial();
      List<PlannerTerrain.Key> var11 = keys(var1, var3, var5, var7, var8, var9);
      var11.removeIf(var2 -> {
         PlannerTerrain.Tile var3x = this.tiles.get(var2);
         if (var3x == null) {
            return false;
         } else if (var3x.complete) {
            return this.tick - var3x.updated < 140;
         } else {
            return var3x.revision != var10 && this.tick - var3x.updated >= 4 ? false : this.tick - var3x.updated < 80;
         }
      });
      var11.sort((var5x, var6) -> {
         boolean var7x = this.tiles.get(var5x) == null;
         boolean var8x = this.tiles.get(var6) == null;
         if (var7x != var8x) {
            return var7x ? -1 : 1;
         } else {
            double var9x = 32 * var5x.step * 0.5;
            double var11x = var5x.x + var9x - var1;
            double var13x = var5x.z + var9x - var3;
            double var15 = 32 * var6.step * 0.5;
            double var17 = var6.x + var15 - var1;
            double var19 = var6.z + var15 - var3;
            return Double.compare(var11x * var11x + var13x * var13x, var17 * var17 + var19 * var19);
         }
      });
      this.neededChunks.clear();

      for (int var12 = 0; var12 < Math.min(12, var11.size()); var12++) {
         this.bake((PlannerTerrain.Key)var11.get(var12), var10);
      }

      this.dispatchOfflineChunkReads(var1, var3);

      while (this.tiles.size() > 1024) {
         Entry<PlannerTerrain.Key, PlannerTerrain.Tile> var13 = Compat1201.pollFirstEntry(this.tiles);
         this.minecraft.getTextureManager().release(((PlannerTerrain.Tile)var13.getValue()).texture);
      }
   }

   private static List<PlannerTerrain.Key> keys(double var0, double var2, double var4, int var6, int var7, int var8) {
      byte var9 = 1;

      while (var4 * var9 < 0.84 || (var6 / (32 * var9 * var4) + 2.0) * (var7 / (32 * var9 * var4) + 2.0) > 360.0) {
         var9 *= 2;
      }

      int var10 = 32 * var9;
      int var11 = Math.floorDiv((int)Math.floor(var0 - var6 / (2.0 * var4)), var10) * var10;
      int var12 = Math.floorDiv((int)Math.floor(var2 - var7 / (2.0 * var4)), var10) * var10;
      ArrayList var13 = new ArrayList();

      for (int var14 = var12; var14 < var2 + var7 / (2.0 * var4); var14 += var10) {
         for (int var15 = var11; var15 < var0 + var6 / (2.0 * var4); var15 += var10) {
            var13.add(new PlannerTerrain.Key(var15, var14, var9, var8));
         }
      }

      return var13;
   }

   private void bake(PlannerTerrain.Key var1, int var2) {
      NativeImage var3 = new NativeImage(32, 32, false);
      boolean var4 = true;

      for (int var5 = 0; var5 < 1024; var5++) {
         int var6 = var5 % 32;
         int var7 = var5 / 32;
         int var8 = var1.x + var6 * var1.step + var1.step / 2;
         int var9 = var1.z + var7 * var1.step + var1.step / 2;
         PlannerTerrain.Surface var10 = this.sample(var8, var9, var1.ceiling, false);
         if (var10 == null) {
            var4 = false;
         }

         int var11 = var10 == null ? -14272955 : blueprint(var10.color);
         var3.setPixelRGBA(var6, var7, var11 & -16711936 | var11 >> 16 & 0xFF | (var11 & 0xFF) << 16);
      }

      PlannerTerrain.Tile var12 = this.tiles.get(var1);
      ResourceLocation var13 = var12 == null ? Compat1201.rl("bustling", "planner/tile_" + this.serial++) : var12.texture;
      DynamicTexture var14 = new DynamicTexture(var3);
      this.minecraft.getTextureManager().register(var13, var14);
      var14.setFilter(false, false);
      this.tiles.put(var1, new PlannerTerrain.Tile(var13, this.tick, var2, var4));
   }

   PlannerTerrain.Surface sample(int var1, int var2, int var3) {
      return this.sample(var1, var2, var3, true);
   }

   private PlannerTerrain.Surface sample(int var1, int var2, int var3, boolean var4) {
      boolean var5 = var3 < this.level.getMaxBuildHeight() - 1;
      int var6 = var1 >> 4;
      int var7 = var2 >> 4;
      LevelChunk var8 = this.level.getChunkSource().getChunk(var6, var7, ChunkStatus.FULL, false);
      if (var8 != null && !var8.isEmpty()) {
         if (!var5 && !var4) {
            long var14 = chunkKey(var6, var7);
            PlannerTerrain.ChunkSurface var15 = this.memory.get(var14);
            if (var15 == null || !var15.live) {
               this.memory.put(var14, captureLiveChunk(this.level, var8, this.lookup));
            }
         }

         return this.sampleLoadedColumn(var8, var1, var2, var3, var4);
      } else if (var5) {
         return null;
      } else {
         long var9 = chunkKey(var6, var7);
         PlannerTerrain.ChunkSurface var11 = this.memory.get(var9);
         if (var11 != null) {
            if (var11 == EMPTY_SURFACE) {
               return null;
            } else {
               int var16 = (var2 & 15) << 4 | var1 & 15;
               float var13 = var11.y[var16];
               return Float.isNaN(var13) ? null : new PlannerTerrain.Surface(var13, var11.rgb[var16], false);
            }
         } else {
            PlannerTerrain.Surface var12 = this.fromXaero(var1, var2);
            if (var12 != null) {
               return var12;
            } else {
               if (!var4 && this.minecraft.getSingleplayerServer() != null && !this.inFlightChunks.contains(var9) && this.neededChunks.size() < 2048) {
                  this.neededChunks.add(var9);
               }

               return null;
            }
         }
      }
   }

   private PlannerTerrain.Surface sampleLoadedColumn(LevelChunk var1, int var2, int var3, int var4, boolean var5) {
      for (int var6 = Math.min(var4, var1.getHeight(Types.WORLD_SURFACE, var2 & 15, var3 & 15)); var6 >= this.level.getMinBuildHeight(); var6--) {
         if (var1.getSection(var1.getSectionIndex(var6)).hasOnlyAir()) {
            var6 &= -16;
         } else {
            this.lookup.set(var2, var6, var3);
            BlockState var7 = var1.getBlockState(this.lookup);
            if (!var7.isAir()) {
               FluidState var8 = var7.getFluidState();
               if (var8.is(FluidTags.WATER) && var7.getCollisionShape(this.level, this.lookup).isEmpty()) {
                  float var10 = var6 >= var4 && var5 ? var8.getOwnHeight() : var8.getHeight(this.level, this.lookup);
                  return new PlannerTerrain.Surface(var6 + var10, 4549532, false);
               }

               VoxelShape var9 = var7.getCollisionShape(this.level, this.lookup);
               if (!var9.isEmpty()) {
                  return new PlannerTerrain.Surface(var6 + var9.max(Axis.Y), this.color(var7, false), false);
               }
            }
         }
      }

      return null;
   }

   private static PlannerTerrain.ChunkSurface captureLiveChunk(ClientLevel var0, LevelChunk var1, MutableBlockPos var2) {
      float[] var3 = new float[256];
      int[] var4 = new int[256];
      Arrays.fill(var3, Float.NaN);
      int var5 = var1.getPos().getMinBlockX();
      int var6 = var1.getPos().getMinBlockZ();
      int var7 = var0.getMinBuildHeight();

      for (int var8 = 0; var8 < 16; var8++) {
         for (int var9 = 0; var9 < 16; var9++) {
            int var10 = var8 << 4 | var9;
            int var11 = var5 + var9;
            int var12 = var6 + var8;

            for (int var13 = var1.getHeight(Types.WORLD_SURFACE, var9, var8); var13 >= var7; var13--) {
               if (var1.getSection(var1.getSectionIndex(var13)).hasOnlyAir()) {
                  var13 &= -16;
               } else {
                  var2.set(var11, var13, var12);
                  BlockState var14 = var1.getBlockState(var2);
                  if (!var14.isAir()) {
                     FluidState var15 = var14.getFluidState();
                     if (var15.is(FluidTags.WATER) && var14.getCollisionShape(var0, var2).isEmpty()) {
                        var3[var10] = var13 + var15.getHeight(var0, var2);
                        var4[var10] = 4549532;
                        break;
                     }

                     VoxelShape var16 = var14.getCollisionShape(var0, var2);
                     if (!var16.isEmpty()) {
                        var3[var10] = (float)(var13 + var16.max(Axis.Y));
                        int var17 = var14.getMapColor(var0, var2).col;
                        var4[var10] = var17 != 0 ? var17 : 5661034;
                        break;
                     }
                  }
               }
            }
         }
      }

      return new PlannerTerrain.ChunkSurface(var3, var4, true);
   }

   private void dispatchOfflineChunkReads(double var1, double var3) {
      if (!this.neededChunks.isEmpty() && this.inFlightChunks.size() < 48) {
         IntegratedServer var5 = this.minecraft.getSingleplayerServer();
         if (var5 != null) {
            ServerLevel var6 = var5.getLevel(this.level.dimension());
            if (var6 != null) {
               ArrayList<Long> var7 = new ArrayList<>(this.neededChunks);
               var7.sort(Comparator.comparingDouble(var4 -> {
                  double var5x = (chunkX(var4) << 4) + 8 - var1;
                  double var7x = (chunkZ(var4) << 4) + 8 - var3;
                  return var5x * var5x + var7x * var7x;
               }));
               int var8 = 48 - this.inFlightChunks.size();

               for (int var9 = 0; var9 < Math.min(var8, var7.size()); var9++) {
                  long var10 = (Long)var7.get(var9);
                  if (this.inFlightChunks.add(var10)) {
                     ChunkPos var12 = new ChunkPos(chunkX(var10), chunkZ(var10));
                     var6.getChunkSource().chunkMap.read(var12).whenCompleteAsync((var3x, var4) -> {
                        this.inFlightChunks.remove(var10);
                        if (this.minecraft.level == this.level && var4 == null) {
                           PlannerTerrain.ChunkSurface var5x = this.decodeChunkTag((Optional<CompoundTag>)var3x);
                           this.memory.put(var10, var5x != null ? var5x : EMPTY_SURFACE);
                        }
                     }, this.minecraft);
                  }
               }
            }
         }
      }
   }

   private PlannerTerrain.ChunkSurface decodeChunkTag(Optional<CompoundTag> var1) {
      if (var1 != null && !var1.isEmpty()) {
         CompoundTag var2 = (CompoundTag)var1.get();
         String var3 = var2.getString("Status");
         if (!var3.isEmpty() && !"full".equals(var3) && !"minecraft:full".equals(var3)) {
            return null;
         } else if (!var2.contains("sections", 9)) {
            return null;
         } else {
            ListTag var4 = var2.getList("sections", 10);
            if (var4.isEmpty()) {
               return null;
            } else {
               ArrayList<CompoundTag> var5 = new ArrayList<>(var4.size());

               for (int var6 = 0; var6 < var4.size(); var6++) {
                  var5.add(var4.getCompound(var6));
               }

               ((List<CompoundTag>)var5).sort((var0, var1x) -> Integer.compare(var1x.getByte("Y"), var0.getByte("Y")));
               float[] var30 = new float[256];
               int[] var7 = new int[256];
               Arrays.fill(var30, Float.NaN);
               int var8 = 256;
               RegistryLookup var9 = BuiltInRegistries.BLOCK.asLookup();

               for (CompoundTag var10 : (List<CompoundTag>)var5) {
                  if (var8 == 0) {
                     break;
                  }

                  if (var10.contains("block_states", 10)) {
                     CompoundTag var12 = var10.getCompound("block_states");
                     ListTag var13 = var12.getList("palette", 10);
                     int var14 = var13.size();
                     if (var14 != 0) {
                        boolean[] var15 = new boolean[var14];
                        float[] var16 = new float[var14];
                        int[] var17 = new int[var14];
                        boolean var18 = false;

                        for (int var19 = 0; var19 < var14; var19++) {
                           BlockState var20 = NbtUtils.readBlockState(var9, var13.getCompound(var19));
                           if (!var20.isAir()) {
                              FluidState var21 = var20.getFluidState();
                              if (var21.is(FluidTags.WATER) && var20.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) {
                                 var15[var19] = true;
                                 var16[var19] = 0.8888889F;
                                 var17[var19] = 4549532;
                                 var18 = true;
                              } else {
                                 VoxelShape var22 = var20.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                                 if (!var22.isEmpty()) {
                                    var15[var19] = true;
                                    var16[var19] = (float)var22.max(Axis.Y);
                                    int var23 = var20.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
                                    var17[var19] = var23 != 0 ? var23 : 5661034;
                                    var18 = true;
                                 }
                              }
                           }
                        }

                        if (var18) {
                           int var31 = var10.getByte("Y") << 4;
                           if (var14 != 1 && var12.contains("data", 12)) {
                              long[] var33 = var12.getLongArray("data");
                              int var35 = Math.max(4, 32 - Integer.numberOfLeadingZeros(var14 - 1));
                              int var37 = 64 / var35;
                              long var38 = (1L << var35) - 1L;

                              for (int var25 = 0; var25 < 256; var25++) {
                                 if (Float.isNaN(var30[var25])) {
                                    for (int var26 = 15; var26 >= 0; var26--) {
                                       int var27 = var26 << 8 | var25;
                                       int var28 = var27 / var37;
                                       if (var28 < var33.length) {
                                          int var29 = (int)(var33[var28] >>> var27 % var37 * var35 & var38);
                                          if (var29 >= 0 && var29 < var14 && var15[var29]) {
                                             var30[var25] = var31 + var26 + var16[var29];
                                             var7[var25] = var17[var29];
                                             var8--;
                                             break;
                                          }
                                       }
                                    }
                                 }
                              }
                           } else if (var15[0]) {
                              float var32 = var31 + 15 + var16[0];
                              int var34 = var17[0];

                              for (int var36 = 0; var36 < 256; var36++) {
                                 if (Float.isNaN(var30[var36])) {
                                    var30[var36] = var32;
                                    var7[var36] = var34;
                                    var8--;
                                 }
                              }
                           }
                        }
                     }
                  }
               }

               return var8 < 256 ? new PlannerTerrain.ChunkSurface(var30, var7, false) : null;
            }
         }
      } else {
         return null;
      }
   }

   private PlannerTerrain.Surface fromXaero(int var1, int var2) {
      XaeroPlannerSource.Column var3 = this.xaero.column(var1, var2);
      if (var3 != null && var3.y() >= this.level.getMinBuildHeight() && var3.y() < this.level.getMaxBuildHeight()) {
         this.lookup.set(var1, var3.y(), var2);
         int var4 = var3.state() == null ? 8030090 : this.color(var3.state(), true);
         if (var3.overlayY() <= var3.y() && var3.state() != null) {
            VoxelShape var8 = var3.state().getCollisionShape(EmptyBlockGetter.INSTANCE, this.lookup);
            double var6 = var8.isEmpty() ? 1.0 : var8.max(Axis.Y);
            return new PlannerTerrain.Surface(var3.y() + var6, var4, true);
         } else {
            int var5 = Math.min(this.level.getMaxBuildHeight() - 1, Math.max(var3.overlayY(), var3.y()));
            return new PlannerTerrain.Surface(var5 + 1, var4, true);
         }
      } else {
         return null;
      }
   }

   private int color(BlockState var1, boolean var2) {
      int var3 = var1.getMapColor((BlockGetter)(var2 ? EmptyBlockGetter.INSTANCE : this.level), this.lookup).col;
      return var3 != 0 ? var3 : 5661034;
   }

   static int blueprint(int var0) {
      int var1 = var0 >> 16 & 0xFF;
      int var2 = var0 >> 8 & 0xFF;
      int var3 = var0 & 0xFF;
      int var4 = (var1 * 21 + var2 * 72 + var3 * 7) / 100;
      int var5 = 48 + var4 * 5 / 11;
      int var6 = var5 + (var1 - var4) / 3;
      int var7 = var5 + 7 + (var2 - var4) / 3;
      int var8 = var5 + 14 + (var3 - var4) / 3;
      return 0xFF000000 | var6 << 16 | var7 << 8 | var8;
   }

   void draw(GuiGraphics var1, double var2, double var4, double var6, int var8, int var9, int var10, int var11, int var12) {
      for (PlannerTerrain.Key var14 : keys(var2, var4, var6, var10, var11, var12)) {
         PlannerTerrain.Tile var16 = this.tiles.get(var14);
         if (var16 != null) {
            double var17 = var8 + var10 / 2.0 + (var14.x - var2) * var6;
            double var19 = var9 + var11 / 2.0 + (var14.z - var4) * var6;
            int var21 = (int)Math.round(var17);
            int var22 = (int)Math.round(var19);
            double var23 = 32 * var14.step * var6;
            int var25 = (int)Math.round(var17 + var23) - var21;
            int var26 = (int)Math.round(var19 + var23) - var22;
            var1.blit(var16.texture, var21, var22, var25, var26, 0.0F, 0.0F, 32, 32, 32, 32);
         }
      }
   }

   void close() {
      for (PlannerTerrain.Tile var1 : this.tiles.values()) {
         this.minecraft.getTextureManager().release(var1.texture);
      }

      this.tiles.clear();
      this.inFlightChunks.clear();
      this.neededChunks.clear();
   }

   private static long chunkKey(int var0, int var1) {
      return (long)var0 << 32 | Integer.toUnsignedLong(var1);
   }

   private static int chunkX(long var0) {
      return (int)(var0 >> 32);
   }

   private static int chunkZ(long var0) {
      return (int)var0;
   }

   private static final class ChunkMemory {
      final LinkedHashMap<Long, PlannerTerrain.ChunkSurface> chunks = new LinkedHashMap<Long, PlannerTerrain.ChunkSurface>(512, 0.75F, true) {
         @Override
         protected boolean removeEldestEntry(Entry<Long, PlannerTerrain.ChunkSurface> var1) {
            return this.size() > 8192;
         }
      };
      int revision;

      PlannerTerrain.ChunkSurface get(long var1) {
         return this.chunks.get(var1);
      }

      void put(long var1, PlannerTerrain.ChunkSurface var3) {
         this.chunks.put(var1, var3);
         this.revision++;
      }
   }

   private record ChunkSurface(float[] y, int[] rgb, boolean live) {
   }

   private record Key(int x, int z, int step, int ceiling) {
   }

   record Surface(double y, int color, boolean xaero) {
   }

   private record Tile(ResourceLocation texture, int updated, int revision, boolean complete) {
   }
}
