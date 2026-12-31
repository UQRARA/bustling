package dev.bustling;

import java.lang.System.Logger.Level;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;

final class XaeroPlannerSource {
   private static final int SURFACE = Integer.MAX_VALUE;
   private static final int MAX_REQUESTS_PER_PASS = 16;
   private static final int EXPIRY_TICKS = 100;
   private final Map<Long, XaeroPlannerSource.Tile> tiles = new HashMap<>();
   private final Map<Long, Integer> requested = new HashMap<>();
   private XaeroPlannerSource.Api api;
   private XaeroPlannerSource.Scope scope;
   private int requests;
   private int tick;
   private int loadedSerial;

   XaeroPlannerSource() {
      try {
         this.api = new XaeroPlannerSource.Api();
      } catch (ClassNotFoundException var1) {
      } catch (LinkageError | ReflectiveOperationException var2) {
         this.api = null;
      }
   }

   boolean refresh(ClientLevel var1, int var2) {
      XaeroPlannerSource.Scope var3 = this.scope;
      this.scope = null;
      this.requests = 0;
      this.tick = var2;
      this.tiles.clear();
      this.requested.values().removeIf(var1x -> var1x <= var2);
      if (this.api != null && !WorldSystem.isCompatDisabled("xaeroworldmap")) {
         try {
            Object var4 = this.api.currentSession.invoke(null);
            if (var4 != null && Boolean.TRUE.equals(this.api.usable.invoke(var4))) {
               Object var5 = this.api.processor.invoke(var4);
               if (var5 != null && this.api.level.invoke(var5) == var1 && var1.dimension().equals(this.api.dimension.invoke(this.api.world.invoke(var5)))) {
                  String var6 = (String)this.api.worldId.invoke(var5);
                  String var7 = (String)this.api.multiworld.invoke(var5);
                  if (var6 != null) {
                     this.scope = new XaeroPlannerSource.Scope(var5, var6, var7);
                  }
               }
            }
         } catch (LinkageError | ReflectiveOperationException var8) {
            this.disable(var8);
         }
      }

      if (Objects.equals(var3, this.scope)) {
         return false;
      } else {
         this.requested.clear();
         return true;
      }
   }

   int serial() {
      return this.loadedSerial;
   }

   XaeroPlannerSource.Column column(int var1, int var2) {
      if (this.scope == null) {
         return null;
      } else {
         int var3 = var1 >> 4;
         int var4 = var2 >> 4;
         long var5 = key(var3, var4);

         try {
            XaeroPlannerSource.Tile var7;
            if (this.tiles.containsKey(var5)) {
               var7 = this.tiles.get(var5);
            } else {
               var7 = this.tile(var3, var4);
               if (this.tiles.size() < 16384) {
                  this.tiles.put(var5, var7);
               }
            }

            if (var7 == null) {
               return null;
            } else {
               if (var7.blocks != null) {
                  Object var8 = this.api.pixel.invoke(var7.blocks, var1 & 15, var2 & 15);
                  BlockState var9 = var8 == null ? null : (BlockState)this.api.state.invoke(var8);
                  if (var9 != null && !var9.isAir()) {
                     return new XaeroPlannerSource.Column(var9, (Integer)this.api.height.invoke(var8), (Integer)this.api.topHeight.invoke(var8));
                  }
               }

               if (var7.texture == null) {
                  return null;
               } else {
                  int var11 = (Integer)this.api.textureTop.invoke(var7.texture, var1 & 63, var2 & 63);
                  int var12 = (Integer)this.api.textureHeight.invoke(var7.texture, var1 & 63, var2 & 63);
                  return var12 == 32767 ? null : new XaeroPlannerSource.Column(null, var12, var11 == 32767 ? var12 : var11);
               }
            }
         } catch (LinkageError | ReflectiveOperationException var10) {
            this.disable(var10);
            return null;
         }
      }
   }

   private XaeroPlannerSource.Tile tile(int var1, int var2) throws ReflectiveOperationException {
      int var3 = var1 >> 2;
      int var4 = var2 >> 2;
      int var5 = var3 >> 3;
      int var6 = var4 >> 3;
      Object var7 = this.scope.processor;
      Object var8 = this.api.region.invoke(var7, Integer.MAX_VALUE, var5, var6, false);
      long var9 = key(var5, var6);
      if ((var8 == null || !Boolean.TRUE.equals(this.api.loaded.invoke(var8)))
         && this.requests < 16
         && !this.requested.containsKey(var9)
         && Boolean.TRUE.equals(this.api.detected.invoke(var7, Integer.MAX_VALUE, var5, var6))) {
         if (var8 == null) {
            var8 = this.api.region.invoke(var7, Integer.MAX_VALUE, var5, var6, true);
         }

         if (var8 != null) {
            this.api.request.invoke(this.api.saveLoad.invoke(var7), var8, "Bustling planner", true);
            this.requested.put(var9, this.tick + 100);
            this.requests++;
         }
      }

      if (var8 != null && Boolean.TRUE.equals(this.api.loaded.invoke(var8))) {
         if (this.requested.remove(var9) != null) {
            this.loadedSerial++;
         }

         Object var11 = this.api.chunk.invoke(var8, var3 & 7, var4 & 7);
         if (var11 == null) {
            return null;
         } else {
            Object var12 = this.api.tile.invoke(var11, var1 & 3, var2 & 3);
            Object var13 = var12 != null && Boolean.TRUE.equals(this.api.tileLoaded.invoke(var12)) ? var12 : null;
            return new XaeroPlannerSource.Tile(var13, this.api.texture.invoke(var11));
         }
      } else {
         return null;
      }
   }

   private static long key(int var0, int var1) {
      return (long)var0 << 32 | Integer.toUnsignedLong(var1);
   }

   private void disable(Throwable var1) {
      this.api = null;
      this.scope = null;
      this.tiles.clear();
      System.getLogger("Bustling").log(Level.DEBUG, "World Map cache unavailable", var1);
   }

   private static final class Api {
      final Method currentSession;
      final Method usable;
      final Method processor;
      final Method level;
      final Method world;
      final Method dimension;
      final Method worldId;
      final Method multiworld;
      final Method detected;
      final Method region;
      final Method saveLoad;
      final Method loaded;
      final Method request;
      final Method chunk;
      final Method tile;
      final Method tileLoaded;
      final Method pixel;
      final Method state;
      final Method height;
      final Method topHeight;
      final Method texture;
      final Method textureTop;
      final Method textureHeight;

      Api() throws ReflectiveOperationException {
         Class var1 = Class.forName("xaero.map.WorldMapSession");
         Class var2 = Class.forName("xaero.map.region.MapRegion");
         Class var3 = Class.forName("xaero.map.region.MapTileChunk");
         Class var4 = Class.forName("xaero.map.region.MapTile");
         Class var5 = Class.forName("xaero.map.region.MapBlock");
         this.currentSession = var1.getMethod("getCurrentSession");
         this.usable = var1.getMethod("isUsable");
         this.processor = var1.getMethod("getMapProcessor");
         Class var6 = this.processor.getReturnType();
         this.level = var6.getMethod("getWorld");
         this.world = var6.getMethod("getMapWorld");
         this.dimension = this.world.getReturnType().getMethod("getCurrentDimensionId");
         this.worldId = var6.getMethod("getCurrentWorldId");
         this.multiworld = var6.getMethod("getCurrentMWId");
         this.detected = var6.getMethod("regionDetectionExists", int.class, int.class, int.class);
         this.region = var6.getMethod("getLeafMapRegion", int.class, int.class, int.class, boolean.class);
         this.saveLoad = var6.getMethod("getMapSaveLoad");
         this.request = this.saveLoad.getReturnType().getMethod("requestLoad", var2, String.class, boolean.class);
         this.loaded = var2.getMethod("isLoaded");
         this.chunk = var2.getMethod("getChunk", int.class, int.class);
         this.tile = var3.getMethod("getTile", int.class, int.class);
         this.tileLoaded = var4.getMethod("isLoaded");
         this.pixel = var4.getMethod("getBlock", int.class, int.class);
         this.state = var5.getMethod("getState");
         this.height = var5.getMethod("getHeight");
         this.topHeight = var5.getMethod("getTopHeight");
         this.texture = var3.getMethod("getLeafTexture");
         Class var7 = this.texture.getReturnType();
         this.textureTop = var7.getMethod("getTopHeight", int.class, int.class);
         this.textureHeight = var7.getMethod("getHeight", int.class, int.class);
      }
   }

   record Column(BlockState state, int y, int overlayY) {
   }

   private record Scope(Object processor, String world, String multiworld) {
   }

   private record Tile(Object blocks, Object texture) {
   }
}
