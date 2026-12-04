package dev.bustling.mixin;

import dev.bustling.DeviceBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SpawnerBlock.class)
abstract class DeviceExperienceMixin {
    @Inject(method = "spawnAfterBreak", at = @At("HEAD"), cancellable = true)
    private void bustling$skipDeviceExperience(BlockState state, ServerLevel level, BlockPos pos, ItemStack tool,
                                                boolean dropExperience, CallbackInfo callback) {
        if (DeviceBlocks.isDevice(level, pos)) callback.cancel();
    }
}
