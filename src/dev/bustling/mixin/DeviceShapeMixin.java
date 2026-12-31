package dev.bustling.mixin;

import dev.bustling.SoundDeviceShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;

/** Applies model-matched VoxelShapes for Sound Field Devices hosted on SpawnerBlock carriers (zero cost on non-spawners). */
@Mixin(value = SpawnerBlock.class, remap = false)
public abstract class DeviceShapeMixin extends BaseEntityBlock {
    protected DeviceShapeMixin(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape custom = SoundDeviceShapes.shapeFor(level, pos);
        return custom != null ? custom : super.getShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape custom = SoundDeviceShapes.shapeFor(level, pos);
        return custom != null ? custom : super.getCollisionShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape custom = SoundDeviceShapes.shapeFor(level, pos);
        return custom != null ? custom : super.getVisualShape(state, level, pos, context);
    }
}
