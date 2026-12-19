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
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

/** A scrollable map with native-resolution tiles, persistent client chunk memory, and async offline region loading. */
final class PlannerTerrain {
    private static final int TILE = 32;
    private static final int MAX_CACHED_TILES = 1024;
    private static final int TILES_PER_TICK = 12;
    private static final int VISIBLE_TILE_LIMIT = 360;
    private static final int COMPLETE_REFRESH_TICKS = 140;
    private static final int INCOMPLETE_REFRESH_TICKS = 80;
    private static final int MAX_MEMORY_CHUNKS = 8192;
    private static final int MAX_INFLIGHT_CHUNKS = 48;
    private static final int UNKNOWN = 0xff263645;
    private record Key(int x, int z, int step, int ceiling) {}
    private record Tile(ResourceLocation texture, int updated, int revision, boolean complete) {}
    record Surface(double y, int color, boolean xaero) {}

    private static final ChunkSurface EMPTY_SURFACE = new ChunkSurface(null, null, false);
    private static final Map<ClientLevel, ChunkMemory> LEVEL_MEMORY = new WeakHashMap<>();
    private static int passiveCursor;

    private record ChunkSurface(float[] y, int[] rgb, boolean live) {}

    private static final class ChunkMemory {
        final LinkedHashMap<Long, ChunkSurface> chunks = new LinkedHashMap<>(512, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Long, ChunkSurface> eldest) {
                return size() > MAX_MEMORY_CHUNKS;
            }
        };
        int revision;

        ChunkSurface get(long key) { return chunks.get(key); }

        void put(long key, ChunkSurface surface) {
            chunks.put(key, surface);
            revision++;
        }
    }

    private final Minecraft minecraft;
    private final ClientLevel level;
    private final ChunkMemory memory;
    private final XaeroPlannerSource xaero = new XaeroPlannerSource();
    private final LinkedHashMap<Key, Tile> tiles = new LinkedHashMap<>(64, .75f, true);
    private final Set<Long> inFlightChunks = new HashSet<>();
    private final Set<Long> neededChunks = new HashSet<>();
    private int tick, serial;
    private final BlockPos.MutableBlockPos lookup = new BlockPos.MutableBlockPos();

    PlannerTerrain(Minecraft minecraft, ClientLevel level) {
        this.minecraft = minecraft;
        this.level = level;
        this.memory = memoryFor(level);
    }

    private static ChunkMemory memoryFor(ClientLevel level) {
        return LEVEL_MEMORY.computeIfAbsent(level, ignored -> new ChunkMemory());
    }

    static void captureNearby(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;
        int radius = 8;
        int side = radius * 2 + 1;
        int idx = Math.floorMod(passiveCursor++, side * side);
        int cx = mc.player.chunkPosition().x + (idx % side) - radius;
        int cz = mc.player.chunkPosition().z + (idx / side) - radius;
        ChunkMemory mem = memoryFor(level);
        long key = chunkKey(cx, cz);
        ChunkSurface existing = mem.get(key);
        if (existing != null && existing.live) return;
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk != null && !chunk.isEmpty()) {
            mem.put(key, captureLiveChunk(level, chunk, new BlockPos.MutableBlockPos()));
        }
    }

    void update(double centerX, double centerZ, double zoom, int width, int height, int ceiling) {
        tick++;
        if (xaero.refresh(level, tick)) {
            tiles.entrySet().removeIf(entry -> {
                if (entry.getKey().ceiling < level.getMaxBuildHeight() - 1) return false;
                minecraft.getTextureManager().release(entry.getValue().texture);
                return true;
            });
        }
        int revision = memory.revision + xaero.serial();
        var visible = keys(centerX, centerZ, zoom, width, height, ceiling);
        visible.removeIf(key -> {
            Tile tile = tiles.get(key);
            if (tile == null) return false;
            if (tile.complete) return tick - tile.updated < COMPLETE_REFRESH_TICKS;
            if (tile.revision != revision && tick - tile.updated >= 4) return false;
            return tick - tile.updated < INCOMPLETE_REFRESH_TICKS;
        });
        visible.sort((a, b) -> {
            boolean aMissing = tiles.get(a) == null;
            boolean bMissing = tiles.get(b) == null;
            if (aMissing != bMissing) return aMissing ? -1 : 1;
            double sa = TILE * a.step * .5, ax = a.x + sa - centerX, az = a.z + sa - centerZ;
            double sb = TILE * b.step * .5, bx = b.x + sb - centerX, bz = b.z + sb - centerZ;
            return Double.compare(ax * ax + az * az, bx * bx + bz * bz);
        });
        neededChunks.clear();
        for (int i = 0; i < Math.min(TILES_PER_TICK, visible.size()); i++) {
            bake(visible.get(i), revision);
        }
        dispatchOfflineChunkReads(centerX, centerZ);
        while (tiles.size() > MAX_CACHED_TILES) {
            var eldestIt = tiles.entrySet().iterator(); var eldest = eldestIt.hasNext() ? eldestIt.next() : null; if (eldest != null) eldestIt.remove();
            minecraft.getTextureManager().release(eldest.getValue().texture);
        }
    }

    private static List<Key> keys(double x, double z, double zoom, int width, int height, int ceiling) {
        int step = 1;
        while (zoom * step < .84 || (width / (TILE * step * zoom) + 2) * (height / (TILE * step * zoom) + 2) > VISIBLE_TILE_LIMIT) {
            step *= 2;
        }
        int span = TILE * step;
        int fromX = Math.floorDiv((int)Math.floor(x - width / (2 * zoom)), span) * span;
        int fromZ = Math.floorDiv((int)Math.floor(z - height / (2 * zoom)), span) * span;
        var keys = new ArrayList<Key>();
        for (int iz = fromZ; iz < z + height / (2 * zoom); iz += span) {
            for (int ix = fromX; ix < x + width / (2 * zoom); ix += span) keys.add(new Key(ix, iz, step, ceiling));
        }
        return keys;
    }

    private void bake(Key key, int revision) {
        NativeImage image = new NativeImage(TILE, TILE, false);
        boolean complete = true;
        for (int index = 0; index < TILE * TILE; index++) {
            int ix = index % TILE, iz = index / TILE;
            int x = key.x + ix * key.step + key.step / 2, z = key.z + iz * key.step + key.step / 2;
            Surface surface = sample(x, z, key.ceiling, false);
            if (surface == null) complete = false;
            int argb = surface == null ? UNKNOWN : blueprint(surface.color);
            image.setPixelRGBA(ix, iz, argb & 0xff00ff00 | (argb >> 16 & 255) | (argb & 255) << 16);
        }
        Tile previous = tiles.get(key);
        ResourceLocation id = previous == null ? new ResourceLocation("bustling", "planner/tile_" + serial++) : previous.texture;
        var texture = new DynamicTexture(image);
        minecraft.getTextureManager().register(id, texture);
        texture.setFilter(false, false);
        tiles.put(key, new Tile(id, tick, revision, complete));
    }

    Surface sample(int x, int z, int ceiling) {
        return sample(x, z, ceiling, true);
    }

    private Surface sample(int x, int z, int ceiling, boolean forPlacement) {
        boolean cutaway = ceiling < level.getMaxBuildHeight() - 1;
        int cx = x >> 4, cz = z >> 4;
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk != null && !chunk.isEmpty()) {
            if (!cutaway && !forPlacement) {
                long key = chunkKey(cx, cz);
                ChunkSurface cached = memory.get(key);
                if (cached == null || !cached.live) {
                    memory.put(key, captureLiveChunk(level, chunk, lookup));
                }
            }
            return sampleLoadedColumn(chunk, x, z, ceiling, forPlacement);
        }
        if (cutaway) return null;
        long key = chunkKey(cx, cz);
        ChunkSurface cached = memory.get(key);
        if (cached != null) {
            if (cached == EMPTY_SURFACE) return null;
            int idx = (z & 15) << 4 | (x & 15);
            float y = cached.y[idx];
            return Float.isNaN(y) ? null : new Surface(y, cached.rgb[idx], false);
        }
        Surface xaeroSurface = fromXaero(x, z);
        if (xaeroSurface != null) return xaeroSurface;
        if (!forPlacement && minecraft.getSingleplayerServer() != null && !inFlightChunks.contains(key)
                && neededChunks.size() < 2048) {
            neededChunks.add(key);
        }
        return null;
    }

    private Surface sampleLoadedColumn(LevelChunk chunk, int x, int z, int ceiling, boolean forPlacement) {
        int y = Math.min(ceiling, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15));
        for (; y >= level.getMinBuildHeight(); y--) {
            if (chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir()) {
                y &= ~15;
                continue;
            }
            lookup.set(x, y, z);
            BlockState block = chunk.getBlockState(lookup);
            if (block.isAir()) continue;
            var fluid = block.getFluidState();
            if (fluid.is(FluidTags.WATER) && block.getCollisionShape(level, lookup).isEmpty()) {
                float height = y < ceiling || !forPlacement ? fluid.getHeight(level, lookup) : fluid.getOwnHeight();
                return new Surface(y + height, 0x456b9c, false);
            }
            var shape = block.getCollisionShape(level, lookup);
            if (!shape.isEmpty()) return new Surface(y + shape.max(Direction.Axis.Y), color(block, false), false);
        }
        return null;
    }

    private static ChunkSurface captureLiveChunk(ClientLevel level, LevelChunk chunk, BlockPos.MutableBlockPos pos) {
        float[] ys = new float[256];
        int[] rgbs = new int[256];
        Arrays.fill(ys, Float.NaN);
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        int minY = level.getMinBuildHeight();
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int idx = (lz << 4) | lx;
                int x = baseX + lx, z = baseZ + lz;
                for (int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz); y >= minY; y--) {
                    if (chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir()) {
                        y &= ~15;
                        continue;
                    }
                    pos.set(x, y, z);
                    BlockState block = chunk.getBlockState(pos);
                    if (block.isAir()) continue;
                    var fluid = block.getFluidState();
                    if (fluid.is(FluidTags.WATER) && block.getCollisionShape(level, pos).isEmpty()) {
                        ys[idx] = y + fluid.getHeight(level, pos);
                        rgbs[idx] = 0x456b9c;
                        break;
                    }
                    var shape = block.getCollisionShape(level, pos);
                    if (!shape.isEmpty()) {
                        ys[idx] = (float)(y + shape.max(Direction.Axis.Y));
                        int col = block.getMapColor(level, pos).col;
                        rgbs[idx] = col != 0 ? col : 0x56616a;
                        break;
                    }
                }
            }
        }
        return new ChunkSurface(ys, rgbs, true);
    }

    private void dispatchOfflineChunkReads(double centerX, double centerZ) {
        if (neededChunks.isEmpty() || inFlightChunks.size() >= MAX_INFLIGHT_CHUNKS) return;
        MinecraftServer server = minecraft.getSingleplayerServer();
        if (server == null) return;
        ServerLevel serverLevel = server.getLevel(level.dimension());
        if (serverLevel == null) return;
        List<Long> sorted = new ArrayList<>(neededChunks);
        sorted.sort(Comparator.comparingDouble(k -> {
            double wx = (chunkX(k) << 4) + 8 - centerX;
            double wz = (chunkZ(k) << 4) + 8 - centerZ;
            return wx * wx + wz * wz;
        }));
        int budget = MAX_INFLIGHT_CHUNKS - inFlightChunks.size();
        for (int i = 0; i < Math.min(budget, sorted.size()); i++) {
            long key = sorted.get(i);
            if (!inFlightChunks.add(key)) continue;
            ChunkPos pos = new ChunkPos(chunkX(key), chunkZ(key));
            serverLevel.getChunkSource().chunkMap.read(pos).whenCompleteAsync((opt, err) -> {
                inFlightChunks.remove(key);
                if (minecraft.level != level || err != null) return;
                ChunkSurface decoded = decodeChunkTag(opt);
                memory.put(key, decoded != null ? decoded : EMPTY_SURFACE);
            }, minecraft);
        }
    }

    private ChunkSurface decodeChunkTag(Optional<CompoundTag> maybeTag) {
        if (maybeTag == null || maybeTag.isEmpty()) return null;
        CompoundTag tag = maybeTag.get();
        String status = tag.getString("Status");
        if (!status.isEmpty() && !"full".equals(status) && !"minecraft:full".equals(status)) return null;
        if (!tag.contains("sections", Tag.TAG_LIST)) return null;
        ListTag sectionsTag = tag.getList("sections", Tag.TAG_COMPOUND);
        if (sectionsTag.isEmpty()) return null;

        List<CompoundTag> sections = new ArrayList<>(sectionsTag.size());
        for (int i = 0; i < sectionsTag.size(); i++) sections.add(sectionsTag.getCompound(i));
        sections.sort((a, b) -> Integer.compare(b.getByte("Y"), a.getByte("Y")));

        float[] ys = new float[256];
        int[] rgbs = new int[256];
        Arrays.fill(ys, Float.NaN);
        int remaining = 256;
        var blockLookup = BuiltInRegistries.BLOCK.asLookup();

        for (CompoundTag section : sections) {
            if (remaining == 0) break;
            if (!section.contains("block_states", Tag.TAG_COMPOUND)) continue;
            CompoundTag blockStates = section.getCompound("block_states");
            ListTag paletteTag = blockStates.getList("palette", Tag.TAG_COMPOUND);
            int pSize = paletteTag.size();
            if (pSize == 0) continue;

            boolean[] hit = new boolean[pSize];
            float[] topY = new float[pSize];
            int[] palRgb = new int[pSize];
            boolean anySolid = false;
            for (int p = 0; p < pSize; p++) {
                BlockState state = NbtUtils.readBlockState(blockLookup, paletteTag.getCompound(p));
                if (state.isAir()) continue;
                var fluid = state.getFluidState();
                if (fluid.is(FluidTags.WATER) && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) {
                    hit[p] = true;
                    topY[p] = 0.8888889f;
                    palRgb[p] = 0x456b9c;
                    anySolid = true;
                    continue;
                }
                var shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                if (!shape.isEmpty()) {
                    hit[p] = true;
                    topY[p] = (float) shape.max(Direction.Axis.Y);
                    int col = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
                    palRgb[p] = col != 0 ? col : 0x56616a;
                    anySolid = true;
                }
            }
            if (!anySolid) continue;

            int baseY = section.getByte("Y") << 4;
            if (pSize == 1 || !blockStates.contains("data", Tag.TAG_LONG_ARRAY)) {
                if (hit[0]) {
                    float surfaceY = baseY + 15 + topY[0];
                    int rgb = palRgb[0];
                    for (int idx = 0; idx < 256; idx++) {
                        if (Float.isNaN(ys[idx])) {
                            ys[idx] = surfaceY;
                            rgbs[idx] = rgb;
                            remaining--;
                        }
                    }
                }
                continue;
            }

            long[] data = blockStates.getLongArray("data");
            int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(pSize - 1));
            int perLong = 64 / bits;
            long mask = (1L << bits) - 1L;
            for (int idx = 0; idx < 256; idx++) {
                if (!Float.isNaN(ys[idx])) continue;
                for (int ly = 15; ly >= 0; ly--) {
                    int blockIdx = (ly << 8) | idx;
                    int word = blockIdx / perLong;
                    if (word >= data.length) continue;
                    int pIdx = (int) ((data[word] >>> ((blockIdx % perLong) * bits)) & mask);
                    if (pIdx >= 0 && pIdx < pSize && hit[pIdx]) {
                        ys[idx] = baseY + ly + topY[pIdx];
                        rgbs[idx] = palRgb[pIdx];
                        remaining--;
                        break;
                    }
                }
            }
        }
        return remaining < 256 ? new ChunkSurface(ys, rgbs, false) : null;
    }

    private Surface fromXaero(int x, int z) {
        XaeroPlannerSource.Column cached = xaero.column(x, z);
        if (cached == null || cached.y() < level.getMinBuildHeight() || cached.y() >= level.getMaxBuildHeight()) return null;
        lookup.set(x, cached.y(), z);
        int rgb = cached.state() == null ? 0x7a878a : color(cached.state(), true);
        if (cached.overlayY() > cached.y() || cached.state() == null) {
            int height = Math.min(level.getMaxBuildHeight() - 1, Math.max(cached.overlayY(), cached.y()));
            return new Surface(height + 1, rgb, true);
        }
        var shape = cached.state().getCollisionShape(EmptyBlockGetter.INSTANCE, lookup);
        double top = shape.isEmpty() ? 1 : shape.max(Direction.Axis.Y);
        return new Surface(cached.y() + top, rgb, true);
    }

    private int color(BlockState block, boolean cached) {
        int rgb = block.getMapColor(cached ? EmptyBlockGetter.INSTANCE : level, lookup).col;
        return rgb != 0 ? rgb : 0x56616a;
    }

    static int blueprint(int rgb) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        int lum = (r * 21 + g * 72 + b * 7) / 100;
        int grey = 48 + lum * 5 / 11;
        // Use surface colors to distinguish materials without light, height, or slope shading.
        int red = grey + (r - lum) / 3;
        int green = grey + 7 + (g - lum) / 3;
        int blue = grey + 14 + (b - lum) / 3;
        return 0xff000000 | red << 16 | green << 8 | blue;
    }

    void draw(GuiGraphics graphics, double centerX, double centerZ, double zoom, int mapX, int mapY,
              int width, int height, int ceiling) {
        List<Key> visible = keys(centerX, centerZ, zoom, width, height, ceiling);
        for (Key key : visible) {
            Tile tile = tiles.get(key);
            if (tile == null) continue;
            double x = mapX + width / 2.0 + (key.x - centerX) * zoom;
            double z = mapY + height / 2.0 + (key.z - centerZ) * zoom;
            int left = (int)Math.round(x), top = (int)Math.round(z);
            double span = TILE * key.step * zoom;
            int widthPx = (int)Math.round(x + span) - left, heightPx = (int)Math.round(z + span) - top;
            graphics.blit(tile.texture, left, top, widthPx, heightPx, 0, 0, TILE, TILE, TILE, TILE);
        }
    }

    void close() {
        for (Tile tile : tiles.values()) minecraft.getTextureManager().release(tile.texture);
        tiles.clear();
        inFlightChunks.clear();
        neededChunks.clear();
    }

    private static long chunkKey(int x, int z) { return (long) x << 32 | Integer.toUnsignedLong(z); }
    private static int chunkX(long key) { return (int) (key >> 32); }
    private static int chunkZ(long key) { return (int) key; }
}
