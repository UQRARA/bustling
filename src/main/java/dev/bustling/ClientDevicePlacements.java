package dev.bustling;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Display locally placed devices (diffusers & sound devices) if the server only reports their vanilla carrier. */
public final class ClientDevicePlacements {
    private static final long CONFIRMATION_NANOS = 5_000_000_000L;
    private static final int KIND_DIFFUSER = 1;
    private static final int KIND_SOUND = 2;

    private record Pending(long deadline, int kind, String mount) {}

    private static final Map<Long, Pending> pending = new ConcurrentHashMap<>();
    private static final Map<Long, Integer> placed = new ConcurrentHashMap<>();
    private static final Map<Long, String> placedMounts = new ConcurrentHashMap<>();
    private static volatile ClientLevel world;

    private ClientDevicePlacements() {}

    static void expect(ClientLevel level, BlockPlaceContext context) {
        expect(level, context, false);
    }

    static void expect(ClientLevel level, BlockPlaceContext context, boolean soundDevice) {
        if (!context.canPlace()) return;
        BlockPos pos = context.getClickedPos();
        if (level.getBlockState(pos).is(Blocks.SPAWNER)) return;
        if (world != level) {
            clear();
            world = level;
        }
        long now = System.nanoTime();
        pending.values().removeIf(entry -> now - entry.deadline() >= 0);
        String mount = soundDevice ? SoundDeviceData.mountFromClickedFace(context.getClickedFace()) : null;
        pending.put(pos.asLong(), new Pending(now + CONFIRMATION_NANOS, soundDevice ? KIND_SOUND : KIND_DIFFUSER, mount));
    }

    public static void confirmed(ClientLevel level, BlockPos pos, BlockState state) {
        if (world != level) return;
        long key = pos.asLong();
        Pending entry = pending.get(key);
        boolean changed;
        if (state.is(Blocks.SPAWNER)) {
            if (entry != null && System.nanoTime() - entry.deadline() < 0) {
                Integer prev = placed.put(key, entry.kind());
                if (entry.mount() != null) placedMounts.put(key, entry.mount());
                changed = prev == null || prev != entry.kind();
            } else {
                changed = false;
            }
        } else {
            changed = placed.remove(key) != null || entry != null;
            placedMounts.remove(key);
        }
        pending.remove(key);
        if (changed) {
            Minecraft.getInstance().levelRenderer.setSectionDirtyWithNeighbors(
                    pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        }
    }

    static boolean contains(ClientLevel level, BlockPos pos) {
        return kindAt(level, pos) == KIND_DIFFUSER;
    }

    static boolean containsSound(ClientLevel level, BlockPos pos) {
        return kindAt(level, pos) == KIND_SOUND;
    }

    static String mountAt(ClientLevel level, BlockPos pos) {
        if (world != level) return null;
        long key = pos.asLong();
        String m = placedMounts.get(key);
        if (m != null) return m;
        Pending entry = pending.get(key);
        return entry != null && System.nanoTime() - entry.deadline() < 0 ? entry.mount() : null;
    }

    private static int kindAt(ClientLevel level, BlockPos pos) {
        if (world != level) return 0;
        long key = pos.asLong();
        Integer k = placed.get(key);
        if (k != null) return k;
        Pending entry = pending.get(key);
        return entry != null && System.nanoTime() - entry.deadline() < 0 ? entry.kind() : 0;
    }

    static void clear() {
        world = null;
        pending.clear();
        placed.clear();
        placedMounts.clear();
    }
}
