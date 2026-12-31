package dev.bustling.mixin;

import dev.bustling.SoundDeviceShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Prevents non-full Sound Field Devices hosted on SpawnerBlock from triggering full-cube view blocking or suffocation. */
@Mixin(value = BlockBehaviour.BlockStateBase.class, remap = false)
public abstract class DeviceViewBlockMixin {
    @Shadow
    protected abstract BlockState asState();

    @Inject(method = "isViewBlocking", at = @At("HEAD"), cancellable = true)
    private void bustling$noSoundDeviceViewBlocking(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (asState().is(Blocks.SPAWNER) && SoundDeviceShapes.isSoundDevice(level, pos)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isSuffocating", at = @At("HEAD"), cancellable = true)
    private void bustling$noSoundDeviceSuffocating(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (asState().is(Blocks.SPAWNER) && SoundDeviceShapes.isSoundDevice(level, pos)) {
            cir.setReturnValue(false);
        }
    }
}
