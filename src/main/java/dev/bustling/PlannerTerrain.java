package dev.bustling;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** A scrollable map with native-resolution tiles and bounded rebuild work. */
final class PlannerTerrain {
    private static final int TILE = 32;
    private static final int MAX_CACHED_TILES = 238;
    private static final int TILES_PER_TICK = 4;
    private static final int UNKNOWN = 0xff263645;
    private record Key(int x, int z, int step, int ceiling) {}
    private record Tile(ResourceLocation texture, int updated, boolean complete) {}
    record Surface(double y, int color, boolean xaero) {}

    private final Minecraft minecraft;
    private final ClientLevel level;
    private final XaeroPlannerSource xaero = new XaeroPlannerSource();
    private final LinkedHashMap<Key, Tile> tiles = new LinkedHashMap<>(32, .75f, true);
    private int tick, serial;
    private final BlockPos.MutableBlockPos lookup = new BlockPos.MutableBlockPos();

    PlannerTerrain(Minecraft minecraft, ClientLevel level) {
        this.minecraft = minecraft;
        this.level = level;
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
        var visible = keys(centerX, centerZ, zoom, width, height, ceiling);
        visible.removeIf(key -> {
            Tile tile = tiles.get(key);
            return tile != null && tick - tile.updated < (tile.complete ? 140 : 30);
        });
        visible.sort(Comparator.comparingDouble(key -> {
            double size = TILE * key.step * .5;
            double x = key.x + size - centerX, z = key.z + size - centerZ;
            return x * x + z * z;
        }));
        for (int i = 0; i < Math.min(TILES_PER_TICK, visible.size()); i++) bake(visible.get(i));
        while (tiles.size() > MAX_CACHED_TILES) {
            var entries = tiles.values().iterator();
            Tile eldest = entries.next();
            entries.remove();
            minecraft.getTextureManager().release(eldest.texture);
        }
    }

    private static List<Key> keys(double x, double z, double zoom, int width, int height, int ceiling) {
        int step = 1;
        while (zoom * step < .84 || (width / (TILE * step * zoom) + 2) * (height / (TILE * step * zoom) + 2) > 178) step *= 2;
        int span = TILE * step;
        int fromX = Math.floorDiv((int)Math.floor(x - width / (2 * zoom)), span) * span;
        int fromZ = Math.floorDiv((int)Math.floor(z - height / (2 * zoom)), span) * span;
        var keys = new ArrayList<Key>();
        for (int iz = fromZ; iz < z + height / (2 * zoom); iz += span) {
            for (int ix = fromX; ix < x + width / (2 * zoom); ix += span) keys.add(new Key(ix, iz, step, ceiling));
        }
        return keys;
    }

    private void bake(Key key) {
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
        tiles.put(key, new Tile(id, tick, complete));
    }

    Surface sample(int x, int z, int ceiling) {
        return sample(x, z, ceiling, true);
    }

    private Surface sample(int x, int z, int ceiling, boolean forPlacement) {
        boolean cutaway = ceiling < level.getMaxBuildHeight() - 1;
        LevelChunk chunk = level.getChunkSource().getChunk(x >> 4, z >> 4, net.minecraft.world.level.chunk.ChunkStatus.FULL, false);
        if (chunk != null && !chunk.isEmpty()) {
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
        return cutaway ? null : fromXaero(x, z);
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
    }
}
