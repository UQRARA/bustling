package dev.bustling;

import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Server-safe exact VoxelShape & mount-orientation resolver for Sound Field Devices.
 * Matches floor-standing, ceiling-hanging, and 4-way wall-bracketed Create acoustic lantern models tightly.
 * Guards PathNavigationRegion & server threads so singleplayer mob pathfinding never cross-reads client dimension state.
 */
public final class SoundDeviceShapes {
    // Client-side mount lookup hook registered by ToolModels/WorldClient (keeps zero client imports in this server-safe class!)
    static volatile BiFunction<BlockGetter, BlockPos, String> clientMountLookup;

    // Exact model-matched VoxelShapes (pre-allocated static constants -> zero per-call GC!)
    public static final VoxelShape FLOOR_SHAPE = Shapes.or(
            Block.box(1.0, 0.0, 1.0, 15.0, 13.0, 15.0),
            Block.box(5.0, 13.0, 5.0, 11.0, 16.0, 11.0));
    public static final VoxelShape CEILING_SHAPE = Shapes.or(
            Block.box(1.0, 1.0, 1.0, 15.0, 12.0, 15.0),
            Block.box(5.0, 0.0, 5.0, 11.0, 16.0, 11.0));
    // Wall-mounted shapes: lantern offset slightly away from wall + flush iron/brass L-bracket on wall face
    public static final VoxelShape WALL_NORTH_SHAPE = Shapes.or(
            Block.box(2.0, 2.0, 3.0, 14.0, 13.0, 15.0),
            Block.box(5.0, 3.0, 0.0, 11.0, 15.0, 5.0));
    public static final VoxelShape WALL_SOUTH_SHAPE = Shapes.or(
            Block.box(2.0, 2.0, 1.0, 14.0, 13.0, 13.0),
            Block.box(5.0, 3.0, 11.0, 11.0, 15.0, 16.0));
    public static final VoxelShape WALL_WEST_SHAPE = Shapes.or(
            Block.box(3.0, 2.0, 2.0, 15.0, 13.0, 14.0),
            Block.box(0.0, 3.0, 5.0, 5.0, 15.0, 11.0));
    public static final VoxelShape WALL_EAST_SHAPE = Shapes.or(
            Block.box(1.0, 2.0, 2.0, 13.0, 13.0, 14.0),
            Block.box(11.0, 3.0, 5.0, 16.0, 15.0, 11.0));

    private SoundDeviceShapes() {}

    /** Resolves mount orientation ("floor", "ceiling", "north", "south", "west", "east") from stored mount or neighbor support. */
    public static String resolveMount(BlockGetter level, BlockPos pos, String storedMount) {
        String clean = SoundDeviceData.sanitizeMount(storedMount);
        if (clean != null) return clean;
        if (level == null || pos == null) return SoundDeviceData.MOUNT_FLOOR;
        boolean hasBelow = hasSupport(level, pos.below(), Direction.UP, false);
        if (hasBelow) return SoundDeviceData.MOUNT_FLOOR;
        boolean hasAbove = hasSupport(level, pos.above(), Direction.DOWN, true);
        if (hasAbove) return SoundDeviceData.MOUNT_CEILING;
        // Side-mounted fallback when floating beside a solid wall block (legacy saves or neighbor changes)
        if (hasSupport(level, pos.north(), Direction.SOUTH, false)) return SoundDeviceData.MOUNT_NORTH;
        if (hasSupport(level, pos.south(), Direction.NORTH, false)) return SoundDeviceData.MOUNT_SOUTH;
        if (hasSupport(level, pos.west(), Direction.EAST, false)) return SoundDeviceData.MOUNT_WEST;
        if (hasSupport(level, pos.east(), Direction.WEST, false)) return SoundDeviceData.MOUNT_EAST;
        return SoundDeviceData.MOUNT_FLOOR;
    }

    private static boolean hasSupport(BlockGetter level, BlockPos neighborPos, Direction faceTowardDevice, boolean allowLeaves) {
        try {
            BlockState s = level.getBlockState(neighborPos);
            if (s.isAir()) return false;
            return s.isFaceSturdy(level, neighborPos, faceTowardDevice, SupportType.CENTER)
                    || (allowLeaves && s.is(BlockTags.LEAVES));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static VoxelShape shapeForMount(String mount) {
        if (mount == null) return FLOOR_SHAPE;
        return switch (mount) {
            case SoundDeviceData.MOUNT_CEILING -> CEILING_SHAPE;
            case SoundDeviceData.MOUNT_NORTH -> WALL_NORTH_SHAPE;
            case SoundDeviceData.MOUNT_SOUTH -> WALL_SOUTH_SHAPE;
            case SoundDeviceData.MOUNT_WEST -> WALL_WEST_SHAPE;
            case SoundDeviceData.MOUNT_EAST -> WALL_EAST_SHAPE;
            default -> FLOOR_SHAPE;
        };
    }

    public static boolean isSoundDevice(BlockGetter level, BlockPos pos) {
        return shapeFor(level, pos) != null;
    }

    /** Returns the custom VoxelShape if pos hosts a Sound Field Device, or null for vanilla Spawners / Diffusers. */
    public static VoxelShape shapeFor(BlockGetter level, BlockPos pos) {
        if (level == null || pos == null) return null;
        if (level instanceof ServerLevel sl) {
            CrowdData.Emitter dev = ServerCrowdStore.deviceAt(sl, pos);
            if (SoundDeviceData.isSoundDevice(dev)) {
                return shapeForMount(resolveMount(level, pos, dev.soundMount));
            }
            return null;
        }
        // Never fall through to client state from server-side PathNavigationRegion or server-side Level instances!
        if (level instanceof PathNavigationRegion) {
            return null;
        }
        if (level instanceof Level world && !world.isClientSide) {
            return null;
        }
        BiFunction<BlockGetter, BlockPos, String> lookup = clientMountLookup;
        if (lookup != null) {
            String mount = lookup.apply(level, pos);
            if (mount != null) return shapeForMount(mount);
        }
        return null;
    }
}
