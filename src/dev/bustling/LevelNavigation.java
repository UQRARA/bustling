package dev.bustling;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Shared client/server Level terrain settlement, gravity, water, collision-sweep, and path-tracing engine.
 * Matches CrowdNavigation geometry and physics with zero client-only class dependencies.
 */
public final class LevelNavigation {
    private record TileKey(int x, int z, long y, long r, long h) {}
    private record SweepBounds(int x0, int y0, int z0, int x1, int y1, int z1) {}
    private record ColumnKey(int x, int z, int feet, int top) {}

    private static final class Cache {
        final Map<TileKey, Boolean> flat = new HashMap<>();
        final Map<SweepBounds, List<AABB>> sweeps = new HashMap<>();
        final Map<ColumnKey, Boolean> openColumns = new HashMap<>();
        // Hash collisions just expire unrelated certificates. Memory is bounded per simulation thread.
        final long[] chunkRevision = new long[1024];
        long revision;
        Level level;
        long tick = Long.MIN_VALUE;

        void sync(Level current) {
            long gt = current.getGameTime();
            if (level != current || tick != gt) {
                clear();
                level = current;
                tick = gt;
            }
        }

        void clear() {
            sweeps.clear();
            flat.clear();
            openColumns.clear();
        }
    }

    private static final ThreadLocal<Cache> CACHE = ThreadLocal.withInitial(Cache::new);

    private LevelNavigation() {}

    static void releaseCache() { CACHE.remove(); }

    static void invalidateCaches() {
        Cache cache = CACHE.get();
        cache.clear();
        cache.revision++;
        java.util.Arrays.fill(cache.chunkRevision, cache.revision);
    }

    private static int chunkSlot(int cx, int cz) { return (cx * 31 + cz * 137) & 1023; }

    public static void blockChanged(ServerLevel level, BlockPos pos) {
        if (!ServerCrowdCompute.isEnabled() || !level.getServer().isSameThread()) return;
        Cache cache = CACHE.get();
        if (cache.level == level) cache.clear();
        long revision = ++cache.revision;
        // Include body clearance in neighbouring chunks when a wall or door touches the border.
        for (int cx = (pos.getX()-3)>>4; cx <= (pos.getX()+3)>>4; cx++)
            for (int cz = (pos.getZ()-3)>>4; cz <= (pos.getZ()+3)>>4; cz++)
                cache.chunkRevision[chunkSlot(cx, cz)] = revision;
    }

    static void chunkUnloaded(net.neoforged.neoforge.event.level.ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !ServerCrowdCompute.isEnabled()) return;
        var pos = event.getChunk().getPos();
        Cache cache = CACHE.get();
        if (cache.level == level) cache.clear();
        long stamp = ++cache.revision;
        for (int cx = pos.x - 1; cx <= pos.x + 1; cx++)
            for (int cz = pos.z - 1; cz <= pos.z + 1; cz++)
                cache.chunkRevision[chunkSlot(cx, cz)] = stamp;
    }

    static final class StandingCell {
        int bx, by, bz, slot;
        double x, y, z;
        boolean water, flatCell;
        long version, expires = Long.MIN_VALUE;

        boolean sameColumn(double px, double pz) { return bx == Mth.floor(px) && bz == Mth.floor(pz); }

        boolean matches(double px, double py, double pz, long tick) {
            return tick < expires && py == y && sameColumn(px, pz) && (flatCell || px == x && pz == z)
                    && version == CACHE.get().chunkRevision[slot];
        }

        void remember(ServerLevel level, double px, double py, double pz, boolean wet, double r, double h,
                      long tick, int index) {
            x = px; y = py; z = pz;
            bx = Mth.floor(x); by = Mth.floor(y); bz = Mth.floor(z);
            slot = chunkSlot(bx >> 4, bz >> 4);
            water = wet;
            flatCell = !wet && by == py && dryFloor(level, bx+.5, py, bz+.5, bx+.5, bz+.5, r+.5, h);
            version = CACHE.get().chunkRevision[slot];
            expires = tick + 12 + (index & 7);
        }
    }

    static double actorRadius(CrowdData.Emitter row) {
        double size = row == null ? 1.875 : Math.max(0.2, row.size);
        return Math.max(0.18, Math.min(1.2, 0.30 * size / 1.875));
    }

    static double actorHeight(CrowdData.Emitter row) {
        double size = row == null ? 1.875 : Math.max(0.2, row.size);
        return Math.max(0.4, Math.min(6.0, size));
    }

    static Set<String> groundIds(CrowdData.Emitter row) {
        if (row == null || row.groundBlocks == null || row.groundBlocks.isEmpty()) return Set.of();
        return Set.copyOf(row.groundBlocks);
    }

    static boolean hasGroundFilter(CrowdData.Emitter row) {
        return row != null && row.groundBlocks != null && !row.groundBlocks.isEmpty();
    }

    static boolean groundAllowed(Level level, CrowdData.Emitter row, Set<String> groundIds,
                                 double x, double y, double z, double radius, boolean swimming) {
        if (row == null || groundIds == null || groundIds.isEmpty()) return true;
        return CrowdGround.allowed(level, groundIds, row.groundMode == 1, x, y, z, radius, swimming);
    }

    static boolean terrainLoaded(Level level, double x, double z) {
        return level != null && level.getChunkSource().hasChunk(Mth.floor(x) >> 4, Mth.floor(z) >> 4);
    }

    static boolean loaded(Level level, double x, double z, double r) {
        return loaded(level, x - r, z - r, x + r, z + r);
    }

    static boolean loaded(Level level, double minX, double minZ, double maxX, double maxZ) {
        if (level == null) return false;
        var chunks = level.getChunkSource();
        int west = Mth.floor(minX) >> 4, east = Mth.floor(maxX) >> 4;
        int north = Mth.floor(minZ) >> 4, south = Mth.floor(maxZ) >> 4;
        for (int cx = west; cx <= east; cx++) {
            for (int cz = north; cz <= south; cz++) {
                if (!chunks.hasChunk(cx, cz)) return false;
            }
        }
        return true;
    }

    static Iterable<VoxelShape> query(Level level, AABB box) {
        if (level == null) return null;
        var blocks = level.getBlockCollisions(null, box);
        var barriers = CrowdBarrier.envelopes(level, box);
        if (barriers.isEmpty()) return blocks;
        var merged = new ArrayList<VoxelShape>(barriers);
        blocks.forEach(merged::add);
        return merged;
    }

    static boolean clear(Level level, double x, double y, double z, double r, double h) {
        return corridor(level, x, y, z, x, z, r, h);
    }

    static boolean vertical(Level level, double x, double y, double z, double ny, double r, double h) {
        if (!loaded(level, x, z, r)) return false;
        var shapes = query(level, new AABB(x - r, Math.min(y, ny) + .025, z - r, x + r, Math.max(y, ny) + h, z + r));
        return shapes != null && !shapes.iterator().hasNext();
    }

    static boolean corridor(Level level, double x, double y, double z, double tx, double tz, double r, double h) {
        if (flat(level, x, y, z, tx, tz, r, h, false)) return true;
        if (!loaded(level, x, z, r) || !loaded(level, tx, tz, r)) return false;
        var shapes = query(level, new AABB(Math.min(x, tx) - r, y + .025, Math.min(z, tz) - r,
                Math.max(x, tx) + r, y + h, Math.max(z, tz) + r));
        return shapes != null && !shapes.iterator().hasNext();
    }

    private static boolean covered(List<AABB> surfaces, double loX, double loZ, double hiX, double hiZ) {
        List<Double> xs = new ArrayList<>();
        xs.add(loX);
        xs.add(hiX);
        for (AABB b : surfaces) {
            if (b.minX > loX && b.minX < hiX) xs.add(b.minX);
            if (b.maxX > loX && b.maxX < hiX) xs.add(b.maxX);
        }
        Collections.sort(xs);
        for (int i = 1; i < xs.size(); i++) {
            double left = xs.get(i - 1), right = xs.get(i);
            if (right - left < 1e-9) continue;
            double x = (left + right) * .5;
            List<AABB> bands = new ArrayList<>();
            for (AABB b : surfaces) if (b.minX <= x && b.maxX >= x) bands.add(b);
            bands.sort(Comparator.comparingDouble(b -> b.minZ));
            double end = loZ;
            for (AABB b : bands) {
                if (b.maxZ <= end) continue;
                if (b.minZ > end + 1e-8) break;
                end = Math.max(end, b.maxZ);
            }
            if (end < hiZ - 1e-8) return false;
        }
        return true;
    }

    private static boolean openColumn(Level level, Cache c, int x, int z, int feet, int top) {
        ColumnKey key = new ColumnKey(x, z, feet, top);
        Boolean cached = c.openColumns.get(key);
        if (cached != null) return cached;
        var pos = new BlockPos.MutableBlockPos(x, feet - 1, z);
        if (!terrainLoaded(level, pos.getX(), pos.getZ())) {
            if (c.openColumns.size() < 8192) c.openColumns.put(key, false);
            return false;
        }
        var support = level.getBlockState(pos);
        boolean safe = support.getFluidState().isEmpty() && !support.getBlock().hasDynamicShape() && support.isCollisionShapeFullBlock(level, pos);
        for (int y = feet; safe && y <= top; y++) {
            var state = level.getBlockState(pos.setY(y));
            safe = state.is(Blocks.AIR) || state.is(Blocks.CAVE_AIR) || state.is(Blocks.VOID_AIR);
        }
        if (c.openColumns.size() < 8192) c.openColumns.put(key, safe);
        return safe;
    }

    /** Cheap certificate for the swept footprint on ordinary level ground.
     * Stairs, fluid, overhangs and dynamic shapes still take the detailed collision path.
     */
    private static boolean dryFloor(Level level, double x, double y, double z, double tx, double tz,
                                    double radius, double height) {
        int feet = Mth.floor(y);
        if (feet != y) return false;
        Cache cache = CACHE.get();
        cache.sync(level);
        int west = Mth.floor(Math.min(x, tx) - radius), east = Mth.floor(Math.max(x, tx) + radius);
        int north = Mth.floor(Math.min(z, tz) - radius), south = Mth.floor(Math.max(z, tz) + radius);
        int top = Mth.floor(y + height);
        for (int cx = west - 1; cx <= east + 1; cx++) {
            for (int cz = north - 1; cz <= south + 1; cz++) {
                if (!openColumn(level, cache, cx, cz, feet, top)) return false;
            }
        }
        return true;
    }

    private static boolean openTile(Level level, Cache c, int x, int z, double y, double radius, double height) {
        int feet = (int) Math.floor(y);
        if (y != feet) return false;
        int margin = (int) Math.ceil(radius) + 1;
        int top = (int) Math.floor(y + height) + 1;
        for (int ix = x - margin; ix <= x + margin; ix++) {
            for (int iz = z - margin; iz <= z + margin; iz++) {
                if (!openColumn(level, c, ix, iz, feet, top)) return false;
            }
        }
        return true;
    }

    private static boolean tile(Level level, Cache c, int x, int z, double y, double r, double h, boolean create) {
        TileKey key = new TileKey(x, z, Double.doubleToLongBits(y), Double.doubleToLongBits(r), Double.doubleToLongBits(h));
        Boolean known = c.flat.get(key);
        if (known != null) return known;
        if (!create) return false;
        if (openTile(level, c, x, z, y, r, h)) {
            if (c.flat.size() < 8192) c.flat.put(key, true);
            return true;
        }
        if (!loaded(level, x + .5, z + .5, r + .5)) return false;
        double lx = x - r, lz = z - r, hx = x + 1 + r, hz = z + 1 + r;
        Iterable<VoxelShape> body = query(level, new AABB(lx, y + .025, lz, hx, y + h, hz));
        if (body == null) return false;
        if (body.iterator().hasNext()) {
            if (c.flat.size() < 8192) c.flat.put(key, false);
            return false;
        }
        Iterable<VoxelShape> support = query(level, new AABB(lx, y - .03, lz, hx, y + .001, hz));
        if (support == null) return false;
        List<AABB> faces = new ArrayList<>();
        for (VoxelShape shape : support) {
            for (AABB b : shape.toAabbs()) {
                if (Math.abs(b.maxY - y) < 1e-7) faces.add(b);
            }
        }
        boolean safe = covered(faces, lx, lz, hx, hz);
        if (c.flat.size() < 8192) c.flat.put(key, safe);
        return safe;
    }

    static boolean flat(Level level, double x, double y, double z, double tx, double tz, double r, double h, boolean create) {
        if (level == null) return false;
        Cache c = CACHE.get();
        c.sync(level);
        int lx = (int) Math.floor(Math.min(x, tx)), hx = (int) Math.floor(Math.max(x, tx));
        int lz = (int) Math.floor(Math.min(z, tz)), hz = (int) Math.floor(Math.max(z, tz));
        if (hx - lx > 3 || hz - lz > 3) return false;
        for (int ix = lx; ix <= hx; ix++) {
            for (int iz = lz; iz <= hz; iz++) {
                if (!tile(level, c, ix, iz, y, r, h, create)) return false;
            }
        }
        return true;
    }

    static boolean isLeavesSupport(Level level, double x, double y, double z, double r) {
        if (level == null) return false;
        int by = Mth.floor(y - 0.05);
        int minX = Mth.floor(x - r), maxX = Mth.floor(x + r);
        int minZ = Mth.floor(z - r), maxZ = Mth.floor(z + r);
        var pos = new BlockPos.MutableBlockPos();
        boolean sawSupport = false;
        boolean allLeaves = true;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                pos.set(bx, by, bz);
                if (!level.hasChunkAt(pos)) continue;
                var state = level.getBlockState(pos);
                if (state.getCollisionShape(level, pos).isEmpty()) continue;
                sawSupport = true;
                if (!state.is(BlockTags.LEAVES)) {
                    allLeaves = false;
                    break;
                }
            }
            if (!allLeaves) break;
        }
        return sawSupport && allLeaves;
    }

    static double landFloor(Level level, double x, double y, double z, double r, double h, boolean ground, double climb) {
        if (!ground) return clear(level, x, y, z, r, h) ? y : Double.NaN;
        if (!loaded(level, x, z, r)) return Double.NaN;
        if (flat(level, x, y, z, x, z, r, h, false) && !isLeavesSupport(level, x, y, z, r)) return y;
        double best = Double.NEGATIVE_INFINITY;
        double drop = Math.max(1.0, climb);
        AABB probe = new AABB(x - r, y - drop - .05, z - r, x + r, y + climb + .01, z + r);
        Iterable<VoxelShape> shapes = query(level, probe);
        if (shapes == null) return Double.NaN;
        for (VoxelShape shape : shapes) {
            for (AABB b : shape.toAabbs()) {
                if (b.maxY <= y + climb + .001 && b.maxY >= y - drop - .001
                        && b.maxX > x - r && b.minX < x + r && b.maxZ > z - r && b.minZ < z + r) {
                    best = Math.max(best, b.maxY);
                }
            }
        }
        return Double.isFinite(best) && !isLeavesSupport(level, x, best, z, r)
                && clear(level, x, best, z, r, h) ? best : Double.NaN;
    }

    // Fences extend into the block above their origin. Check both layers across the footprint.
    // Only initial placement excludes barrier tops. Normal walking retains the actual collision height.
    private static boolean barrierSupport(Level level, double x, double y, double z, double r) {
        var pos = new BlockPos.MutableBlockPos();
        int top = Mth.floor(y - 1e-5);
        for (int bx = Mth.floor(x-r); bx <= Mth.floor(x+r-1e-6); bx++)
            for (int bz = Mth.floor(z-r); bz <= Mth.floor(z+r-1e-6); bz++)
                for (int by = top; by >= top-1; by--) {
                    var state = level.getBlockState(pos.set(bx, by, bz));
                    if (!state.is(BlockTags.FENCES) && !state.is(BlockTags.WALLS)
                            && !(state.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock)) continue;
                    var shape = state.getCollisionShape(level, pos);
                    if (!shape.isEmpty() && by + shape.max(net.minecraft.core.Direction.Axis.Y) >= y - 1e-5) return true;
                }
        return false;
    }

    static double spawnFloor(Level level, CrowdData.Emitter row, List<InvertedZones.Zone> zones, Set<String> groundIds,
                             double x, double y, double z, double r, double h) {
        return spawnFloor(level, row, zones, groundIds, x, y, z, r, h, y-1, y+1);
    }

    /** Requires at least one solid AABB under the actor's inner core footprint (blocks wall-edge air spawns). */
    private static boolean hasCenterSupport(double x, double candY, double z, double r, Iterable<VoxelShape> blocks) {
        double core = Math.min(0.10, Math.max(0.05, r * 0.35));
        for (var block : blocks) {
            for (var box : block.toAabbs()) {
                if (Math.abs(box.maxY - candY) <= 0.03
                        && box.maxX > x - core && box.minX < x + core
                        && box.maxZ > z - core && box.minZ < z + core) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Scans downward from refY for the nearest solid, clear, center-supported floor (or water). */
    static double findGroundDown(Level level, CrowdData.Emitter row, Set<String> groundIds,
                                 double x, double refY, double z, double r, double h, int maxDown) {
        if (level == null || !loaded(level, x, z, r) || !Double.isFinite(refY)) return Double.NaN;
        double top = Math.min(level.getMaxBuildHeight() - h, refY + 2.0);
        double bottom = Math.max(level.getMinBuildHeight(), refY - Math.max(2, maxDown));
        if (top < bottom) return Double.NaN;
        Iterable<VoxelShape> blocks = query(level, new AABB(x - r, bottom - .05, z - r, x + r, top + .05, z + r));
        if (blocks == null) return Double.NaN;
        var heights = new TreeSet<Double>(Comparator.<Double>comparingDouble(v -> Math.abs(v - refY))
                .thenComparing(Comparator.reverseOrder()));
        for (var block : blocks) {
            for (var box : block.toAabbs()) {
                if (box.maxY >= bottom && box.maxY <= top
                        && box.maxX > x - r && box.minX < x + r && box.maxZ > z - r && box.minZ < z + r) {
                    heights.add(box.maxY);
                }
            }
        }
        for (double cand : heights) {
            if (!hasCenterSupport(x, cand, z, r, blocks)) continue;
            if (isLeavesSupport(level, x, cand, z, r) || barrierSupport(level, x, cand, z, r)) continue;
            if (groundAllowed(level, row, groundIds, x, cand, z, r, false)
                    && clear(level, x, cand, z, r, h)) {
                return cand;
            }
        }
        double water = CrowdWater.surface(level, x, refY, z);
        if (Double.isFinite(water) && water >= bottom && water <= top) {
            double feet = CrowdWater.floatingFeet(level, x, z, water, h);
            if (groundAllowed(level, row, groundIds, x, feet, z, r, true) && clear(level, x, feet, z, r, h)) {
                return feet;
            }
        }
        return Double.NaN;
    }

    static double spawnFloor(Level level, CrowdData.Emitter row, List<InvertedZones.Zone> zones, Set<String> groundIds,
                             double x, double y, double z, double r, double h, double minY, double maxY) {
        if (level == null || !loaded(level, x, z, r)) return Double.NaN;
        double refY = PathBranches.spawnReference(row, x, y, z);
        if (!Double.isFinite(refY)) return Double.NaN;
        // Explicit off-layout terrain queries keep their own range; free/armed spawn points span uneven terrain.
        boolean wideSpawn = row != null && InfoPoints.isSpawn(row);
        double bottom = Math.max(level.getMinBuildHeight(), row == null ? minY : refY - (wideSpawn ? 6.0 : 1.0));
        double top = Math.min(level.getMaxBuildHeight() - h, row == null ? maxY : refY + (wideSpawn ? 4.0 : 1.0));
        if (top < bottom) return Double.NaN;
        boolean ground = row == null || row.ground || hasGroundFilter(row) || wideSpawn;

        double surface = CrowdWater.surface(level, x, refY, z);
        if (surface >= bottom && surface <= top) {
            double feet = CrowdWater.floatingFeet(level, x, z, surface, h);
            if (groundAllowed(level, row, groundIds, x, feet, z, r, true)
                    && clear(level, x, feet, z, r, h)
                    && (zones == null || !InvertedZones.blocksMovement(zones, row, x, feet, z, r))) {
                return feet;
            }
        }

        if (!ground) {
            double floor = clear(level, x, refY, z, r, h) && !barrierSupport(level,x,refY,z,r) ? refY : Double.NaN;
            return Double.isFinite(floor) && (zones == null || !InvertedZones.blocksMovement(zones, row, x, floor, z, r))
                    ? floor : Double.NaN;
        }

        Iterable<VoxelShape> blocks = query(level, new AABB(x - r, bottom - .01, z - r, x + r, top + .01, z + r));
        if (blocks == null) return Double.NaN;

        var heights = new TreeSet<Double>(Comparator.<Double>comparingDouble(v -> Math.abs(v - refY))
                .thenComparingDouble(v -> v));
        for (var block : blocks) {
            for (var box : block.toAabbs()) {
                if (box.maxY >= bottom && box.maxY <= top
                        && box.maxX > x - r && box.minX < x + r && box.maxZ > z - r && box.minZ < z + r) {
                    heights.add(box.maxY);
                }
            }
        }
        for (double cand : heights) {
            if (!hasCenterSupport(x, cand, z, r, blocks)) continue;
            if (isLeavesSupport(level, x, cand, z, r) || barrierSupport(level, x, cand, z, r)) continue;
            if (groundAllowed(level, row, groundIds, x, cand, z, r, false)
                    && clear(level, x, cand, z, r, h)
                    && (zones == null || !InvertedZones.blocksMovement(zones, row, x, cand, z, r))) {
                return cand;
            }
        }

        // Fallback to refY ± 1 water only if no dry ground matched inside the band
        for (int wy = Mth.floor(bottom); wy <= Mth.floor(top); wy++) {
            double w = CrowdWater.surface(level, x, wy + 0.5, z);
            if (Double.isFinite(w)) {
                double feet = CrowdWater.floatingFeet(level, x, z, w, h);
                if (w >= bottom && w <= top
                        && groundAllowed(level, row, groundIds, x, feet, z, r, true)
                        && clear(level, x, feet, z, r, h)
                        && (zones == null || !InvertedZones.blocksMovement(zones, row, x, feet, z, r))) {
                    return feet;
                }
            }
        }
        return Double.NaN;
    }

    private static boolean releaseDoor(Level level, CrowdData.Emitter row, double[] pos, boolean[] flags,
                                       double radius, double height, boolean ground) {
        var safe = CrowdDoors.release(level,row,pos[0],pos[1],pos[2],radius,height,ground,flags[1]);
        if (safe == null) return false;
        pos[0] = safe.x;
        pos[2] = safe.z;
        pos[3] = 0;
        flags[0] = flags[2] = false;
        return true;
    }

    /**
     * Exact CrowdNavigation.settle gravity / water / block-escape validation.
     * posAndFallSpeed = [x, y, z, fallSpeed] (mutated), stateFlags = [falling, floating, hidden] (mutated).
     * Returns true when grounded/buoyant and ready for horizontal stepping this tick.
     */
    static boolean settle(Level level, CrowdData.Emitter row, double[] posAndFallSpeed, boolean[] stateFlags,
                          double radius, double height, double climb, boolean ground, double dt) {
        if (level == null) return false;
        ground |= hasGroundFilter(row);
        double x = posAndFallSpeed[0];
        double y = posAndFallSpeed[1];
        double z = posAndFallSpeed[2];
        double fallSpeed = posAndFallSpeed[3];

        if (ground && dryFloor(level, x, y, z, x, z, radius, height)) {
            stateFlags[0] = stateFlags[1] = stateFlags[2] = false;
            posAndFallSpeed[3] = 0;
            return true;
        }

        double water = CrowdWater.surface(level, x, y, z);
        boolean floating = Double.isFinite(water);
        stateFlags[1] = floating;
        if (floating) {
            stateFlags[0] = false;
            posAndFallSpeed[3] = 0.0;
            double feet = CrowdWater.floatingFeet(level, x, z, water, height);
            if (!clear(level, x, y, z, radius, height)) {
                if (releaseDoor(level,row,posAndFallSpeed,stateFlags,radius,height,ground)) return false;
                stateFlags[2] = true;
                return false;
            }
            stateFlags[2] = false;
            if (Math.abs(feet - y) < .001) return true;
            double nextY = y + Math.clamp(feet - y, -CrowdWater.RISE_SPEED * dt, CrowdWater.RISE_SPEED * dt);
            if (!vertical(level, x, y, z, nextY, radius, height)) return false;
            posAndFallSpeed[1] = nextY;
            return false;
        }

        if (!ground) {
            stateFlags[2] = !clear(level, x, y, z, radius, height);
            if (stateFlags[2] && releaseDoor(level,row,posAndFallSpeed,stateFlags,radius,height,false)) return false;
            stateFlags[0] = false;
            posAndFallSpeed[3] = 0.0;
            return !stateFlags[2];
        }

        if (flat(level, x, y, z, x, z, radius, height, true)) {
            stateFlags[2] = false;
            stateFlags[0] = false;
            posAndFallSpeed[3] = 0.0;
            return true;
        }

        if (!loaded(level, x, z, radius)) return false;

        double velocity = Math.min(12.0, fallSpeed + 9.8 * dt);
        double drop = Math.min(1.8, Math.max(.04, velocity * dt));
        Iterable<VoxelShape> shapes = query(level, new AABB(x - radius, y - drop - .03, z - radius, x + radius, y + height, z + radius));
        if (shapes == null) return false;

        double support = Double.NEGATIVE_INFINITY;
        double escape = y;
        boolean blocked = false;
        for (VoxelShape shape : shapes) {
            for (AABB box : shape.toAabbs()) {
                // Match LandSweep.clear: roundoff at wall contact is not a buried actor.
                if (box.maxX <= x - radius + 1e-7 || box.minX >= x + radius - 1e-7
                        || box.maxZ <= z - radius + 1e-7 || box.minZ >= z + radius - 1e-7) {
                    continue;
                }
                if (box.maxY > y + .025 && box.minY < y + height - .001) {
                    blocked = true;
                    escape = Math.max(escape, box.maxY);
                }
                if (box.maxY <= y + .025 && box.maxY >= y - drop - .001) {
                    support = Math.max(support, box.maxY);
                }
            }
        }

        if (blocked) {
            if (releaseDoor(level,row,posAndFallSpeed,stateFlags,radius,height,ground)) return false;
            if (escape > y && escape <= y + climb + .001 && clear(level, x, escape, z, radius, height)) {
                posAndFallSpeed[1] = escape;
                stateFlags[2] = false;
                stateFlags[0] = false;
                posAndFallSpeed[3] = 0.0;
                return true;
            }
            stateFlags[2] = true;
            stateFlags[0] = false;
            posAndFallSpeed[3] = 0.0;
            return false;
        }

        stateFlags[2] = false;
        if (Double.isFinite(support) && Math.abs(support - y) < .026) {
            posAndFallSpeed[1] = support;
            stateFlags[0] = false;
            posAndFallSpeed[3] = 0.0;
            return true;
        }

        double destination = Double.isFinite(support) ? support : y - drop;
        if (!Double.isFinite(destination) || destination >= y - .001) return false;
        // Guard against falling below bedrock/void in unloaded/empty columns
        if (destination < level.getMinBuildHeight()) {
            stateFlags[0] = false;
            posAndFallSpeed[3] = 0.0;
            return false;
        }
        posAndFallSpeed[1] = destination;
        posAndFallSpeed[3] = Double.isFinite(support) ? 0.0 : velocity;
        stateFlags[0] = !Double.isFinite(support);
        return false;
    }

    private record LandSweep(List<AABB> boxes, double radius, double height) {
        static LandSweep load(Level level, double x, double y, double z, double tx, double tz,
                              double radius, double height, double climb, int steps) {
            double minX = Math.min(x, tx) - radius, minZ = Math.min(z, tz) - radius;
            double maxX = Math.max(x, tx) + radius, maxZ = Math.max(z, tz) + radius;
            if (!loaded(level, minX, minZ, maxX, maxZ)) return null;
            double minY = y - steps * Math.max(1.0, climb) - .05, maxY = y + steps * climb + height;
            // Multiple slide angles and A* edges often test the same few blocks in a tick.
            // Cache geometry, not the clearance verdict: every substep still tests its exact swept footprint.
            var bounds = new SweepBounds(Mth.floor(minX), Mth.floor(minY), Mth.floor(minZ),
                    Mth.ceil(maxX), Mth.ceil(maxY), Mth.ceil(maxZ));
            Cache cache = CACHE.get();
            cache.sync(level);
            List<AABB> boxes = cache.sweeps.get(bounds);
            if (boxes != null) return new LandSweep(boxes, radius, height);
            Iterable<VoxelShape> shapes = query(level, new AABB(bounds.x0, bounds.y0, bounds.z0, bounds.x1, bounds.y1, bounds.z1));
            if (shapes == null) return null;
            boxes = new ArrayList<>();
            for (VoxelShape shape : shapes) boxes.addAll(shape.toAabbs());
            if (cache.sweeps.size() < 512) cache.sweeps.put(bounds, boxes);
            return new LandSweep(boxes, radius, height);
        }

        double floor(double x, double y, double z, double climb) {
            double low = y - Math.max(1.0, climb) - .001, high = y + climb + .001;
            double top = Double.NEGATIVE_INFINITY;
            for (AABB box : boxes) {
                if (box.maxY >= low && box.maxY <= high && box.maxY > top
                        && box.maxX > x - radius && box.minX < x + radius
                        && box.maxZ > z - radius && box.minZ < z + radius) {
                    top = box.maxY;
                }
            }
            return top;
        }

        boolean clear(double x, double z, double tx, double tz, double bottom, double top) {
            for (AABB box : boxes) {
                if (box.maxY <= bottom + .025 || box.minY >= top + height) continue;
                double minX = box.minX - radius + 1e-7, maxX = box.maxX + radius - 1e-7;
                double minZ = box.minZ - radius + 1e-7, maxZ = box.maxZ + radius - 1e-7;
                if (PlannerDashes.clip(x, z, tx, tz, minX, minZ, maxX, maxZ) != null) return false;
            }
            return true;
        }
    }

    static double traceOpeningDoors(Level level, CrowdData.Emitter row, List<InvertedZones.Zone> zones,
                                    Set<String> groundIds,
                                    double x, double y, double z, double tx, double tz,
                                    double r, double h, boolean ground, boolean freeRoute, boolean avoiding) {
        double result = trace(level, row, zones, groundIds, x, y, z, tx, tz, r, h, ground, freeRoute, avoiding);
        if (!Double.isFinite(result) && level instanceof ServerLevel sl
                && !Double.isFinite(CrowdWater.surface(level, x, y, z))) {
            BlockPos door = CrowdDoors.openableClosedInPath(level, x, y, z, r, h, tx, tz);
            if (door != null && CrowdDoors.tryOpenServer(sl, sl.getGameTime(), door)) {
                invalidateCaches();
                result = trace(level, row, zones, groundIds, x, y, z, tx, tz, r, h, ground, freeRoute, avoiding);
            }
        }
        return result;
    }

    static double trace(Level level, CrowdData.Emitter row, List<InvertedZones.Zone> zones, Set<String> groundIds,
                        double x, double y, double z, double tx, double tz,
                        double r, double h, boolean ground, boolean freeRoute, boolean avoiding) {
        if (level == null) return Double.NaN;
        ground |= hasGroundFilter(row);
        if (zones != null && InvertedZones.blocksStep(zones, row, x, y, z, tx, tz, r)) return Double.NaN;
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(tx - x, tz - z) / .10));
        if (steps > 24) return Double.NaN;
        double ox = x, oz = z;
        boolean certified = ground && dryFloor(level, x, y, z, tx, tz, r, h);
        double water = certified ? Double.NaN : CrowdWater.surface(level, x, y, z);
        if (ground && (certified || !Double.isFinite(water) && !Double.isFinite(CrowdWater.surface(level, tx, y, tz)))
                && (row == null || freeRoute || PathBranches.travelSegment(row, x, z, tx, tz, r, avoiding))
                && (certified || flat(level, x, y, z, tx, tz, r, h, true))) {
            if (hasGroundFilter(row)) {
                for (int i = 1; i <= steps; i++) {
                    double fraction = (double) i / steps;
                    if (!groundAllowed(level, row, groundIds, x + (tx - x) * fraction, y, z + (tz - z) * fraction, r, false)) {
                        return Double.NaN;
                    }
                }
            }
            return y;
        }
        double climb = DiffuserData.climb(row);
        LandSweep land = null;
        for (int i = 1; i <= steps; i++) {
            double nx = ox + (tx - ox) * i / steps, nz = oz + (tz - oz) * i / steps;
            if (row != null && !freeRoute && !PathBranches.travelSegment(row, x, z, nx, nz, r, avoiding)) {
                return Double.NaN;
            }
            double nextWater = CrowdWater.surface(level, nx, y, nz);
            boolean dry = ground && !Double.isFinite(water) && !Double.isFinite(nextWater);
            double ny;
            if (dry) {
                if (land == null) land = LandSweep.load(level, x, y, z, tx, tz, r, h, climb, steps - i + 1);
                if (land == null) return Double.NaN;
                ny = land.floor(nx, y, nz, climb);
                if (!Double.isFinite(ny)) return Double.NaN;
                double horizontalY = Math.max(y, ny);
                if (!land.clear(x, z, nx, nz, horizontalY, horizontalY)) return Double.NaN;
                if (ny > y && !land.clear(x, z, x, z, y, ny)
                        || ny < y && !land.clear(nx, nz, nx, nz, ny, y)) {
                    return Double.NaN;
                }
            } else if (Double.isFinite(nextWater)) {
                ny = CrowdWater.floatingFeet(level, nx, nz, nextWater, h);
                if (!clear(level, nx, ny, nz, r, h)) return Double.NaN;
            } else {
                double reference = Double.isFinite(water) ? Math.max(y, water) : y;
                ny = landFloor(level, nx, reference, nz, r, h, ground, climb);
                if (!Double.isFinite(ny)) return Double.NaN;
            }
            if (!dry) land = null;
            if (!groundAllowed(level, row, groundIds, nx, ny, nz, r, Double.isFinite(nextWater))) return Double.NaN;
            if (Math.abs(ny - y) > 1e-6) {
                if (!dry && (!vertical(level, ny > y ? x : nx, y, ny > y ? z : nz, ny, r, h)
                        || !corridor(level, x, Math.max(y, ny), z, nx, nz, r, h))) {
                    return Double.NaN;
                }
            }
            x = nx;
            y = ny;
            z = nz;
            water = nextWater;
        }
        return y;
    }
}
