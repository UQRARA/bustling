package dev.bustling;

import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;

/** Nighttime bed recognition and lying-down anchors for solo walkers. */
final class CrowdBed {
    record BedSpot(BlockPos head, BlockPos foot, double x, double y, double z, double facing) {}

    private CrowdBed() {}

    static boolean isNight(Level level) {
        if (level == null) return false;
        long tod = Math.floorMod(level.getDayTime(), 24000L);
        return level.isNight() || tod >= 12542L && tod <= 23458L;
    }

    static BedSpot spot(Level level, BlockPos position) {
        if (level == null || position == null || !level.hasChunkAt(position)) return null;
        var state = level.getBlockState(position);
        if (!(state.getBlock() instanceof BedBlock) || state.getValue(BedBlock.OCCUPIED)) return null;
        Direction toHead = state.getValue(BedBlock.FACING);
        BedPart part = state.getValue(BedBlock.PART);
        BlockPos head = part == BedPart.HEAD ? position : position.relative(toHead);
        BlockPos foot = part == BedPart.FOOT ? position : position.relative(toHead.getOpposite());
        if (!level.hasChunkAt(head) || !level.hasChunkAt(foot)) return null;
        var headState = level.getBlockState(head);
        var footState = level.getBlockState(foot);
        if (!(headState.getBlock() instanceof BedBlock) || !(footState.getBlock() instanceof BedBlock)) return null;
        if (headState.getBlock() != footState.getBlock() || headState.getValue(BedBlock.PART) != BedPart.HEAD
                || footState.getValue(BedBlock.PART) != BedPart.FOOT || headState.getValue(BedBlock.FACING) != toHead
                || footState.getValue(BedBlock.FACING) != toHead) return null;
        if (headState.getValue(BedBlock.OCCUPIED) || footState.getValue(BedBlock.OCCUPIED)) return null;
        if (!level.getBlockState(head.above()).getCollisionShape(level, head.above()).isEmpty()
                || !level.getBlockState(foot.above()).getCollisionShape(level, foot.above()).isEmpty()) return null;
        double x = foot.getX() + .5 - toHead.getStepX() * .30;
        double z = foot.getZ() + .5 - toHead.getStepZ() * .30;
        double y = head.getY() + .5625;
        double yaw = Math.atan2(-toHead.getStepX(), -toHead.getStepZ());
        return new BedSpot(head.immutable(), foot.immutable(), x, y, z, yaw);
    }
}
