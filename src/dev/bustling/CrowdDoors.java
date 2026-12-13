package dev.bustling;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Lets walking and formation actors push open doors and fence gates, then closes them behind the crowd. */
final class CrowdDoors {
    static volatile BiConsumer<BlockPos, Boolean> clientDoorSync;
    private static final double MAX_INTERACT_DISTANCE_SQR = 128 * 128;
    private static final Long2LongOpenHashMap COOLDOWN = new Long2LongOpenHashMap();
    private static final Map<BlockPos, Long> AUTO_OPENED = new HashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, DoorTimer>> SERVER_DOORS = new java.util.WeakHashMap<>();

    private static final class DoorTimer {
        long closeAt;
        long nextOpen = Long.MIN_VALUE;
    }

    static {
        COOLDOWN.defaultReturnValue(Long.MIN_VALUE);
    }

    private CrowdDoors() {}

    static void clear() {
        COOLDOWN.clear();
        AUTO_OPENED.clear();
    }

    static void clearServer() {
        SERVER_DOORS.clear();
    }

    static boolean isHandOpenable(BlockState state) {
        if (state.getBlock() instanceof DoorBlock door) return door.type().canOpenByHand();
        return state.getBlock() instanceof FenceGateBlock;
    }

    static BlockPos normalize(BlockState state, BlockPos pos) {
        if (state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) {
            return pos.below();
        }
        return pos;
    }

    static BlockPos openableClosedInPath(Level level, double x, double y, double z, double radius, double height,
                                         double tx, double tz) {
        if (level == null) return null;
        double pad = radius + .20;
        int minX = Mth.floor(Math.min(x, tx) - pad), maxX = Mth.floor(Math.max(x, tx) + pad);
        int minZ = Mth.floor(Math.min(z, tz) - pad), maxZ = Mth.floor(Math.max(z, tz) + pad);
        int minY = Mth.floor(y), maxY = Mth.floor(y + Math.max(.8, height - .05));
        var probe = new BlockPos.MutableBlockPos();
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                for (int by = minY; by <= maxY; by++) {
                    probe.set(bx, by, bz);
                    if (!level.hasChunkAt(probe)) continue;
                    BlockState state = level.getBlockState(probe);
                    if (!isHandOpenable(state)) continue;
                    boolean open = state.getBlock() instanceof DoorBlock
                            ? state.getValue(DoorBlock.OPEN)
                            : state.getValue(FenceGateBlock.OPEN);
                    if (!open) return normalize(state, probe).immutable();
                }
            }
        }
        return null;
    }

    // Called only after a failed clearance check. A door can swing onto someone
    // already in the opening. Resolve the overlap without disabling door collisions.
    static Vec3 release(Level level, CrowdData.Emitter row, double x, double y, double z,
                        double radius, double height, boolean ground, boolean swimming) {
        AABB body = new AABB(x-radius, y+.025, z-radius, x+radius, y+height-.001, z+radius);
        var pos = new BlockPos.MutableBlockPos();
        for (int bx=Mth.floor(body.minX); bx<=Mth.floor(body.maxX); bx++)
            for (int bz=Mth.floor(body.minZ); bz<=Mth.floor(body.maxZ); bz++)
                for (int by=Mth.floor(body.minY)-1; by<=Mth.floor(body.maxY); by++) {
                    pos.set(bx,by,bz);
                    if (!level.hasChunkAt(pos)) continue;
                    var state = level.getBlockState(pos);
                    if (!isHandOpenable(state)) continue;
                    for (var shape : state.getCollisionShape(level,pos).toAabbs()) {
                        var leaf = shape.move(pos);
                        if (!leaf.intersects(body)) continue;
                        if (CrowdGround.occupied(level,body)) return null;
                        // Prefer the smallest push. Never cross a closed door or
                        // escape through an adjacent wall, even at a double door.
                        boolean open = state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.OPEN);
                        double margin = radius + .002;
                        double[] shifts = {leaf.minX-margin-x, leaf.maxX+margin-x,
                                           leaf.minZ-margin-z, leaf.maxZ+margin-z};
                        boolean inside = PathBranches.insideTravelArea(row,x,z,radius);
                        double best = Math.min(.85, radius+.25);
                        Vec3 result = new Vec3(x,y,z);
                        for (int i=0;i<4;i++) {
                            double d = shifts[i];
                            if (Math.abs(d) >= best || !open && Math.abs(d) > Math.abs(shifts[i^1])) continue;
                            double dx = i<2 ? d : 0, dz = i<2 ? 0 : d;
                            double tx = x+dx, tz = z+dz;
                            if (inside && !PathBranches.insideTravelArea(row,tx,tz,radius)) continue;
                            if (!LevelNavigation.loaded(level,tx,tz,radius)
                                    || CrowdGround.occupied(level,body.expandTowards(dx,0,dz))
                                    || LevelNavigation.query(level,body.move(dx,0,dz)).iterator().hasNext()) continue;
                            if (ground && !swimming && !LevelNavigation.query(level,
                                    new AABB(tx-radius,y-.027,tz-radius,tx+radius,y+.025,tz+radius)).iterator().hasNext()) continue;
                            if (LevelNavigation.hasGroundFilter(row) && !LevelNavigation.groundAllowed(level,row,
                                    LevelNavigation.groundIds(row),tx,y,tz,radius,swimming)) continue;
                            best = Math.abs(d);
                            result = new Vec3(tx,y,tz);
                        }
                        // No safe displacement yet: wait visibly and retry on the next step.
                        return result;
                    }
                }
        return null;
    }

    static boolean tryOpen(Level level, long tick, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (!isHandOpenable(state)) return false;
        BlockPos base = normalize(state, pos).immutable();
        AUTO_OPENED.put(base, tick + 60);
        long key = base.asLong();
        if (tick < COOLDOWN.get(key)) return true;
        COOLDOWN.put(key, tick + 4);
        toggleClientAndNotify(level, base, true);
        return true;
    }

    static void keepOpenNearby(Level level, long tick, double x, double y, double z, double radius) {
        if (AUTO_OPENED.isEmpty()) return;
        int cx = Mth.floor(x), cz = Mth.floor(z), cy = Mth.floor(y);
        for (var entry : AUTO_OPENED.entrySet()) {
            BlockPos pos = entry.getKey();
            if (Math.abs(pos.getY() - cy) <= 2 && Math.abs(pos.getX() - cx) <= 1 && Math.abs(pos.getZ() - cz) <= 1) {
                double dx = pos.getX() + .5 - x, dz = pos.getZ() + .5 - z;
                if (dx * dx + dz * dz <= (radius + 1.15) * (radius + 1.15)) {
                    entry.setValue(Math.max(entry.getValue(), tick + 40));
                }
            }
        }
    }

    static void autoClose(Level level, long tick, Predicate<BlockPos> occupied) {
        if (level == null || AUTO_OPENED.isEmpty()) return;
        var it = AUTO_OPENED.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            BlockPos pos = entry.getKey();
            if (!level.hasChunkAt(pos) || !isHandOpenable(level.getBlockState(pos))) {
                COOLDOWN.remove(pos.asLong());
                it.remove();
                continue;
            }
            if (tick < entry.getValue()) continue;
            if (occupied.test(pos)) {
                entry.setValue(tick + 25);
                continue;
            }
            COOLDOWN.remove(pos.asLong());
            toggleClientAndNotify(level, pos, false);
            it.remove();
        }
    }

    static boolean tryOpenServer(ServerLevel level, long tick, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (!isHandOpenable(state)) return false;
        BlockPos base = normalize(state, pos).immutable();
        var doors = SERVER_DOORS.computeIfAbsent(level, ignored -> new HashMap<>());
        DoorTimer timer = doors.computeIfAbsent(base, ignored -> new DoorTimer());
        timer.closeAt = tick + 60;
        if (tick < timer.nextOpen) return true;
        timer.nextOpen = tick + 4;
        setState(level, base, true, true);
        return true;
    }

    static void keepOpenNearbyServer(ServerLevel level, long tick, double x, double y, double z, double radius) {
        var doors = SERVER_DOORS.get(level);
        if (doors == null) return;
        int cx = Mth.floor(x), cz = Mth.floor(z), cy = Mth.floor(y);
        for (var entry : doors.entrySet()) {
            BlockPos pos = entry.getKey();
            if (Math.abs(pos.getY() - cy) <= 2 && Math.abs(pos.getX() - cx) <= 1 && Math.abs(pos.getZ() - cz) <= 1) {
                double dx = pos.getX() + .5 - x, dz = pos.getZ() + .5 - z;
                if (dx * dx + dz * dz <= (radius + 1.15) * (radius + 1.15)) {
                    DoorTimer timer = entry.getValue();
                    timer.closeAt = Math.max(timer.closeAt, tick + 40);
                }
            }
        }
    }

    static boolean hasPendingServerDoors() { return !SERVER_DOORS.isEmpty(); }

    static void autoCloseServer(ServerLevel level, long tick, Predicate<BlockPos> occupied) {
        var doors = SERVER_DOORS.get(level);
        if (doors == null) return;
        var it = doors.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            BlockPos pos = entry.getKey();
            DoorTimer timer = entry.getValue();
            if (tick < timer.closeAt || !level.hasChunkAt(pos)) continue;
            if (!isHandOpenable(level.getBlockState(pos))) {
                it.remove();
                continue;
            }
            if (occupied.test(pos)) {
                timer.closeAt = tick + 25;
                continue;
            }
            setState(level, pos, false, true);
            it.remove();
        }
        if (doors.isEmpty()) SERVER_DOORS.remove(level);
    }

    private static void toggleClientAndNotify(Level level, BlockPos pos, boolean open) {
        setState(level, pos, open, false);
        var hook = clientDoorSync;
        if (hook != null) hook.accept(pos, open);
    }

    static void applyServer(ServerPlayer player, BlockPos pos, boolean open) {
        ServerLevel level = player.serverLevel();
        if (pos == null || !level.hasChunkAt(pos)) return;
        double dist = player.position().distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        if (dist > MAX_INTERACT_DISTANCE_SQR) return;
        setState(level, pos, open, true);
    }

    private static void invalidate(Level level, BlockPos base) {
        CrowdBarrier.invalidate(base);
        CrowdGround.invalidate(base);
        if (level instanceof ServerLevel server) LevelNavigation.blockChanged(server,base);
    }

    private static void setState(Level level, BlockPos pos, boolean open, boolean sound) {
        if (!level.hasChunkAt(pos)) return;
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()) {
            if (state.getValue(DoorBlock.OPEN) != open) {
                door.setOpen(null, level, state, pos, open);
                invalidate(level, normalize(state,pos));
            }
        } else if (state.getBlock() instanceof FenceGateBlock) {
            if (state.getValue(FenceGateBlock.OPEN) != open) {
                level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, open), 10);
                invalidate(level, pos);
                if (sound) {
                    level.playSound(null, pos, open ? SoundEvents.FENCE_GATE_OPEN : SoundEvents.FENCE_GATE_CLOSE,
                            SoundSource.BLOCKS, 1f, level.random.nextFloat() * .1f + .9f);
                }
                level.gameEvent(null, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
            }
        }
    }
}
