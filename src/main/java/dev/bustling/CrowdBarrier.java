package dev.bustling;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Give thin barriers a full footprint while retaining their actual collision height. */
final class CrowdBarrier {
    private static final class Cache {
        final Long2DoubleOpenHashMap heights = new Long2DoubleOpenHashMap();
        Level level;
        long tick = Long.MIN_VALUE;
        Cache() { heights.defaultReturnValue(-1); }
    }
    private static final ThreadLocal<Cache> CACHE = ThreadLocal.withInitial(Cache::new);

    private CrowdBarrier() {}

    static void clear() {
        Cache c = CACHE.get();
        c.heights.clear();
        c.level = null;
        c.tick = Long.MIN_VALUE;
    }

    static void invalidate(BlockPos pos) {
        CACHE.get().heights.remove(pos.asLong());
    }

    static List<VoxelShape> envelopes(Level level, AABB bounds) {
        if (level == null) return List.of();
        Cache c = CACHE.get();
        long tick = level.getGameTime();
        if (c.level != level || c.tick != tick) {
            c.heights.clear();
            c.level = level;
            c.tick = tick;
        }
        List<VoxelShape> shapes = null;
        var pos = new BlockPos.MutableBlockPos();
        for (int x = (int)Math.floor(bounds.minX); x < Math.ceil(bounds.maxX); x++) {
            for (int z = (int)Math.floor(bounds.minZ); z < Math.ceil(bounds.maxZ); z++) {
                for (int y = (int)Math.floor(bounds.minY) - 1; y < Math.ceil(bounds.maxY); y++) {
                    double top = y + height(level, c, pos.set(x, y, z));
                    if (top <= y || top <= bounds.minY) continue;
                    if (shapes == null) shapes = new ArrayList<>();
                    shapes.add(Shapes.create(x, y, z, x + 1, top, z + 1));
                }
            }
        }
        return shapes == null ? List.of() : shapes;
    }

    private static double height(Level level, Cache c, BlockPos pos) {
        long key = pos.asLong();
        double known = c.heights.get(key);
        if (known >= 0) return known;
        var state = level.getBlockState(pos);
        boolean barrier = state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)
                || state.getBlock() instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN);
        var collision = barrier ? state.getCollisionShape(level, pos) : Shapes.empty();
        double height = collision.isEmpty() ? 0 : collision.max(Direction.Axis.Y);
        c.heights.put(key, height);
        return height;
    }
}
