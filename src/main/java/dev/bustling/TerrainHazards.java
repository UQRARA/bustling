package dev.bustling;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Shared server-safe terrain hazard filtering, ceiling/fence guards, and mount sizing metrics.
 * Contains zero client-only references so both client and dedicated server share identical safety rules.
 */
final class TerrainHazards {
    private TerrainHazards() {}

    static boolean isHazardBlock(BlockState state, FluidState fluid) {
        if (fluid != null && fluid.is(FluidTags.LAVA)) return true;
        if (state == null || state.isAir()) return false;
        if (state.is(BlockTags.FIRE)
                || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.CACTUS)
                || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POWDER_SNOW)) {
            return true;
        }
        return CampfireBlock.isLitCampfire(state);
    }

    static boolean isHazardBlock(BlockState state) {
        if (state == null) return false;
        return isHazardBlock(state, state.getFluidState());
    }

    /** True if the actor's body AABB intersects or its feet rest on a hazardous block (lava, fire, magma, campfire, berry bush, cactus, wither rose, powder snow). */
    static boolean hasHazard(Level level, double x, double y, double z, double r, double h) {
        if (level == null) return false;
        double rr = Math.max(0.02, r - 0.02);
        int minX = Mth.floor(x - rr);
        int maxX = Mth.floor(x + rr);
        int minZ = Mth.floor(z - rr);
        int maxZ = Mth.floor(z + rr);
        int supportY = Mth.floor(y - 0.08);
        int topY = Mth.floor(y + Math.max(0.5, h) - 0.05);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int by = supportY; by <= topY; by++) {
            for (int bx = minX; bx <= maxX; bx++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    pos.set(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (isHazardBlock(state)) return true;
                }
            }
        }
        return false;
    }

    static boolean isFenceOrWallBlock(BlockState state) {
        if (state == null || state.isAir()) return false;
        if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)) return true;
        if (state.getBlock() instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN)) return true;
        return false;
    }

    /**
     * True if a surface at (x, y, z) rests on a fence, wall, or closed fence gate.
     * Accounts for 1.5m fence collision height where feet at by + 1.5 sit in the air block above the fence.
     */
    static boolean isFenceOrWallSupport(Level level, double x, double y, double z, double r) {
        if (level == null) return false;
        double rr = Math.max(0.0, r - 0.03);
        int minX = Mth.floor(x - rr);
        int maxX = Mth.floor(x + rr);
        int minZ = Mth.floor(z - rr);
        int maxZ = Mth.floor(z + rr);
        int by1 = Mth.floor(y - 0.08);
        boolean atHalf = Math.abs((y - Math.floor(y)) - 0.5) < 0.08;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                pos.set(bx, by1, bz);
                BlockState s1 = level.getBlockState(pos);
                if (isFenceOrWallBlock(s1)) return true;
                if (atHalf && s1.getCollisionShape(level, pos).isEmpty()) {
                    pos.set(bx, by1 - 1, bz);
                    if (isFenceOrWallBlock(level.getBlockState(pos))) return true;
                }
            }
        }
        return false;
    }

    /**
     * Guards against stepping up onto an overhead ceiling/roof/bridge slab whose underside sits at or above
     * the actor's head height before the step (e.g., walking under a 2m eaves/bridge with climb >= 1.5).
     */
    static boolean jumpedOntoCeiling(Level level, double fromY, double toY, double tx, double tz, double r, double h) {
        if (level == null || toY <= fromY + 0.05) return false;
        double headY = fromY + Math.max(0.5, h) - 0.02;
        if (toY < headY) return false;
        AABB probe = new AABB(tx - r, fromY, tz - r, tx + r, toY + 0.05, tz + r);
        for (VoxelShape shape : LevelNavigation.query(level, probe)) {
            if (shape.isEmpty()) continue;
            for (AABB box : shape.toAabbs()) {
                if (box.maxY >= toY - 0.04 && box.maxY <= toY + 0.04 && box.minY >= headY) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final ConcurrentHashMap<String, double[]> MOUNT_METRICS_CACHE = new ConcurrentHashMap<>();

    private static double[] mountMetrics(String rawId) {
        double[] cached = MOUNT_METRICS_CACHE.get(rawId);
        if (cached != null) return cached;
        String raw = rawId.toLowerCase(Locale.ROOT);
        int colon = raw.indexOf(':');
        String id = colon >= 0 ? raw.substring(colon + 1) : raw;
        double mr;
        double baseOff;
        if (id.contains("ravager")) { mr = 0.98; baseOff = 1.45; }
        else if (id.contains("camel") || id.contains("sniffer")) { mr = 0.85; baseOff = 1.25; }
        else if (id.contains("boat") || id.contains("raft")) { mr = 0.72; baseOff = 0.25; }
        else if (id.contains("horse") || id.contains("donkey") || id.contains("mule")
                || id.contains("llama") || id.contains("hoglin") || id.contains("zoglin")
                || id.contains("polar_bear") || id.contains("panda") || id.contains("cow")
                || id.contains("mooshroom")) { mr = 0.70; baseOff = 0.95; }
        else if (id.contains("minecart")) { mr = 0.55; baseOff = 0.25; }
        else if (id.contains("strider") || id.contains("pig") || id.contains("sheep")
                || id.contains("goat") || id.contains("wolf")) { mr = 0.52; baseOff = 0.60; }
        else { mr = 0.65; baseOff = 0.85; }
        double[] metrics = new double[]{mr, baseOff};
        MOUNT_METRICS_CACHE.put(rawId, metrics);
        return metrics;
    }

    /**
     * Server-safe mount radius, height, and rider Y-offset derived purely from CrowdTeams.Mount data.
     * Cached per mount ID so hot navigation &amp; render loops incur zero String allocations.
     */
    static double mountRadius(CrowdTeams.Mount mount, double baseRadius) {
        if (mount == null || !mount.valid() || mount.id() == null) return baseRadius;
        return Math.max(baseRadius, mountMetrics(mount.id())[0]);
    }

    static double mountRiderYOffset(CrowdTeams.Mount mount) {
        if (mount == null || !mount.valid() || mount.id() == null) return 0.0;
        double base = mountMetrics(mount.id())[1];
        double extra = mount.offset() != null && Double.isFinite(mount.offset()) ? mount.offset() : 0.0;
        return Math.max(0.0, base + extra);
    }

    static double mountHeight(CrowdTeams.Mount mount, double baseHeight) {
        if (mount == null || !mount.valid() || mount.id() == null) return baseHeight;
        double riderOff = mountRiderYOffset(mount);
        return Math.max(baseHeight, baseHeight + riderOff * 0.85);
    }

    static boolean isMechanicalMount(CrowdTeams.Mount mount) {
        if (mount == null || mount.id() == null) return false;
        String raw = mount.id().toLowerCase(Locale.ROOT);
        int colon = raw.indexOf(':');
        String id = colon >= 0 ? raw.substring(colon + 1) : raw;
        return id.contains("boat") || id.contains("raft") || id.contains("minecart");
    }
}
