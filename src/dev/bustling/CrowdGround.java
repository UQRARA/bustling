package dev.bustling;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Resolves the block that actually supports a crowd body, including partial collision shapes. */
final class CrowdGround {
    private static final double EPSILON = 1e-5;
    private record BlockSurface(String id, List<AABB> shapes, boolean movable) {}
    private static final class Cache {
        final Map<Long, BlockSurface> blocks = new HashMap<>();
        Level level;
        long tick = Long.MIN_VALUE;
    }
    private static final ThreadLocal<Cache> CACHE = ThreadLocal.withInitial(Cache::new);
    private static final BlockSurface EMPTY = new BlockSurface("", List.of(), false);
    private static final String WATER = "minecraft:water";

    private CrowdGround() {}

    static void clear() {
        Cache c = CACHE.get();
        c.blocks.clear();
        c.level = null;
        c.tick = Long.MIN_VALUE;
    }

    private static BlockSurface block(Level world, BlockPos pos) {
        Cache c = CACHE.get();
        long tick = world.getGameTime();
        if (c.level != world || c.tick != tick) {
            c.blocks.clear();
            c.level = world;
            c.tick = tick;
        }
        return c.blocks.computeIfAbsent(pos.asLong(), ignored -> {
            if (!world.hasChunkAt(pos)) return EMPTY;
            var state = world.getBlockState(pos);
            if (state.isAir()) return EMPTY;
            var shape = state.getCollisionShape(world, pos);
            var boxes = shape.isEmpty() ? List.<AABB>of()
                    : shape.move(pos.getX(), pos.getY(), pos.getZ()).toAabbs();
            return new BlockSurface(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), boxes, CrowdDoors.isHandOpenable(state));
        });
    }

    static boolean allowed(Level world, Set<String> filter, boolean exclude,
                           double x, double y, double z, double radius, boolean swimming) {
        if (filter == null || filter.isEmpty()) return true;
        if (swimming) return filter.contains(WATER) != exclude;
        int top = Mth.floor(y - EPSILON);
        double nearest = Double.POSITIVE_INFINITY;
        boolean matched = false;
        var pos = new BlockPos.MutableBlockPos();
        for (int ix = Mth.floor(x - radius); ix <= Mth.floor(x + radius); ix++) {
            for (int iz = Mth.floor(z - radius); iz <= Mth.floor(z + radius); iz++) {
                for (int iy = top; iy >= top - 1; iy--) {
                    var block = block(world, pos.set(ix, iy, iz));
                    for (var shape : block.shapes) {
                        if (Math.abs(shape.maxY - y) > .026 || shape.minX >= x + radius || shape.maxX <= x - radius
                                || shape.minZ >= z + radius || shape.maxZ <= z - radius) continue;
                        double dx = Math.max(0, Math.max(shape.minX - x, x - shape.maxX));
                        double dz = Math.max(0, Math.max(shape.minZ - z, z - shape.maxZ));
                        double distance = dx * dx + dz * dz;
                        if (distance > nearest + EPSILON) continue;
                        if (distance < nearest - EPSILON) matched = false;
                        nearest = Math.min(nearest, distance);
                        matched |= filter.contains(block.id);
                    }
                }
            }
        }
        return Double.isFinite(nearest) && matched != exclude;
    }

    static void invalidate(BlockPos base) {
        var blocks = CACHE.get().blocks;
        blocks.remove(base.asLong());
        blocks.remove(base.above().asLong());
    }

    // Only fixed terrain can retire a filtered actor. Doors still block movement sweeps.
    static boolean occupied(Level world, AABB body) {
        var pos = new BlockPos.MutableBlockPos();
        if (!world.hasChunkAt(BlockPos.containing(body.getCenter()))) return false;
        // One block below also covers taller collision shapes such as fences and walls.
        for (int y = Mth.floor(body.minY) - 1; y <= Mth.floor(body.maxY); y++) {
            for (int x = Mth.floor(body.minX); x <= Mth.floor(body.maxX); x++) {
                for (int z = Mth.floor(body.minZ); z <= Mth.floor(body.maxZ); z++) {
                    var block = block(world, pos.set(x, y, z));
                    if (block.movable) continue;
                    for (var shape : block.shapes) {
                        if (shape.intersects(body)) return true;
                    }
                }
            }
        }
        return false;
    }
}
