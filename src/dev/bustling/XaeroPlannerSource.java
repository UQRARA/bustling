package dev.bustling;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Optional bridge to Xaero's decoded World Map cache. The cache's own loader handles region format versions. */
final class XaeroPlannerSource {
    private static final int SURFACE = Integer.MAX_VALUE;
    private static final int MAX_REQUESTS_PER_PASS = 16;
    private static final int EXPIRY_TICKS = 100;
    record Column(BlockState state, int y, int overlayY) {}
    private record Tile(Object blocks, Object texture) {}

    private static final class Api {
        final Method currentSession, usable, processor, level, world, dimension, worldId, multiworld;
        final Method detected, region, saveLoad, loaded, request, chunk, tile, tileLoaded, pixel, state, height, topHeight;
        final Method texture, textureTop, textureHeight;

        Api() throws ReflectiveOperationException {
            Class<?> session = Class.forName("xaero.map.WorldMapSession");
            Class<?> regionType = Class.forName("xaero.map.region.MapRegion");
            Class<?> chunkType = Class.forName("xaero.map.region.MapTileChunk");
            Class<?> tileType = Class.forName("xaero.map.region.MapTile");
            Class<?> blockType = Class.forName("xaero.map.region.MapBlock");
            currentSession = session.getMethod("getCurrentSession");
            usable = session.getMethod("isUsable");
            processor = session.getMethod("getMapProcessor");
            Class<?> processorType = processor.getReturnType();
            level = processorType.getMethod("getWorld");
            world = processorType.getMethod("getMapWorld");
            dimension = world.getReturnType().getMethod("getCurrentDimensionId");
            worldId = processorType.getMethod("getCurrentWorldId");
            multiworld = processorType.getMethod("getCurrentMWId");
            detected = processorType.getMethod("regionDetectionExists", int.class, int.class, int.class);
            region = processorType.getMethod("getLeafMapRegion", int.class, int.class, int.class, boolean.class);
            saveLoad = processorType.getMethod("getMapSaveLoad");
            request = saveLoad.getReturnType().getMethod("requestLoad", regionType, String.class, boolean.class);
            loaded = regionType.getMethod("isLoaded");
            chunk = regionType.getMethod("getChunk", int.class, int.class);
            tile = chunkType.getMethod("getTile", int.class, int.class);
            tileLoaded = tileType.getMethod("isLoaded");
            pixel = tileType.getMethod("getBlock", int.class, int.class);
            state = blockType.getMethod("getState");
            height = blockType.getMethod("getHeight");
            topHeight = blockType.getMethod("getTopHeight");
            texture = chunkType.getMethod("getLeafTexture");
            var textureType = texture.getReturnType();
            textureTop = textureType.getMethod("getTopHeight", int.class, int.class);
            textureHeight = textureType.getMethod("getHeight", int.class, int.class);
        }
    }

    private record Scope(Object processor, String world, String multiworld) {}
    private final Map<Long, Tile> tiles = new HashMap<>();
    private final Map<Long, Integer> requested = new HashMap<>();
    private Api api;
    private Scope scope;
    private int requests;
    private int tick;
    private int loadedSerial;

    XaeroPlannerSource() {
        try {
            api = new Api();
        } catch (ClassNotFoundException absent) {
            // The vanilla terrain view remains available.
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            api = null;
        }
    }

    boolean refresh(ClientLevel level, int now) {
        Scope old = scope;
        scope = null;
        requests = 0;
        this.tick = now;
        tiles.clear();
        requested.values().removeIf(time -> time <= now);
        if (api != null && !WorldSystem.isCompatDisabled("xaeroworldmap")) {
            try {
                Object session = api.currentSession.invoke(null);
                if (session != null && Boolean.TRUE.equals(api.usable.invoke(session))) {
                    Object processor = api.processor.invoke(session);
                    if (processor != null && api.level.invoke(processor) == level
                            && level.dimension().equals(api.dimension.invoke(api.world.invoke(processor)))) {
                        String worldId = (String) api.worldId.invoke(processor);
                        String mw = (String) api.multiworld.invoke(processor);
                        if (worldId != null) scope = new Scope(processor, worldId, mw);
                    }
                }
            } catch (ReflectiveOperationException | LinkageError incompatible) {
                disable(incompatible);
            }
        }
        if (java.util.Objects.equals(old, scope)) return false;
        requested.clear();
        return true;
    }

    int serial() { return loadedSerial; }

    Column column(int x, int z) {
        if (scope == null) return null;
        int tileX = x >> 4, tileZ = z >> 4;
        long tileKey = key(tileX, tileZ);
        try {
            Tile tile;
            if (tiles.containsKey(tileKey)) tile = tiles.get(tileKey);
            else {
                tile = tile(tileX, tileZ);
                if (tiles.size() < 16384) tiles.put(tileKey, tile);
            }
            if (tile == null) return null;
            if (tile.blocks != null) {
                Object pixel = api.pixel.invoke(tile.blocks, x & 15, z & 15);
                BlockState state = pixel == null ? null : (BlockState) api.state.invoke(pixel);
                if (state != null && !state.isAir()) {
                    return new Column(state, (Integer) api.height.invoke(pixel), (Integer) api.topHeight.invoke(pixel));
                }
            }
            if (tile.texture == null) return null;
            int top = (Integer) api.textureTop.invoke(tile.texture, x & 63, z & 63);
            int height = (Integer) api.textureHeight.invoke(tile.texture, x & 63, z & 63);
            if (height == Short.MAX_VALUE) return null;
            return new Column(null, height, top == Short.MAX_VALUE ? height : top);
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            disable(incompatible);
            return null;
        }
    }

    private Tile tile(int tileX, int tileZ) throws ReflectiveOperationException {
        int chunkX = tileX >> 2, chunkZ = tileZ >> 2;
        int regionX = chunkX >> 3, regionZ = chunkZ >> 3;
        Object processor = scope.processor;
        Object region = api.region.invoke(processor, SURFACE, regionX, regionZ, false);
        long regionKey = key(regionX, regionZ);
        if ((region == null || !Boolean.TRUE.equals(api.loaded.invoke(region))) && requests < MAX_REQUESTS_PER_PASS
                && !requested.containsKey(regionKey) && Boolean.TRUE.equals(api.detected.invoke(processor, SURFACE, regionX, regionZ))) {
            if (region == null) region = api.region.invoke(processor, SURFACE, regionX, regionZ, true);
            if (region != null) {
                api.request.invoke(api.saveLoad.invoke(processor), region, "Bustling planner", true);
                requested.put(regionKey, tick + EXPIRY_TICKS);
                requests++;
            }
        }
        if (region == null || !Boolean.TRUE.equals(api.loaded.invoke(region))) return null;
        if (requested.remove(regionKey) != null) loadedSerial++;
        Object chunk = api.chunk.invoke(region, chunkX & 7, chunkZ & 7);
        if (chunk == null) return null;
        Object tile = api.tile.invoke(chunk, tileX & 3, tileZ & 3);
        Object raw = tile != null && Boolean.TRUE.equals(api.tileLoaded.invoke(tile)) ? tile : null;
        return new Tile(raw, api.texture.invoke(chunk));
    }

    private static long key(int x, int z) { return (long) x << 32 | Integer.toUnsignedLong(z); }

    private void disable(Throwable failure) {
        api = null;
        scope = null;
        tiles.clear();
        System.getLogger("Bustling").log(System.Logger.Level.DEBUG, "World Map cache unavailable", failure);
    }
}
