package dev.bustling.mixin;

import dev.bustling.ToolModels;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TerrainParticle.class)
abstract class DeviceParticleMixin extends TextureSheetParticle {
    protected DeviceParticleMixin(ClientLevel world, double x, double y, double z) {
        super(world, x, y, z);
    }

    @Inject(method="<init>(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
            at=@At("RETURN"), require=1)
    private void bustling$deviceSprite(ClientLevel level, double x, double y, double z,
            double vx, double vy, double vz, BlockState state, BlockPos pos, CallbackInfo ci) {
        if (pos == null || !state.is(Blocks.SPAWNER)) return;
        var chosen = ToolModels.deviceModelAt(level, pos);
        if (chosen != null) setSprite(chosen.getParticleIcon());
    }
}
