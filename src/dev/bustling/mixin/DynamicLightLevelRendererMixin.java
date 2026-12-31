package dev.bustling.mixin;

import dev.bustling.CrowdDynamicLights;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Injects lock-free dynamic block-light into Vanilla, Sodium (LightDataAccess.compute), Iris block-light,
 * and Bustling crowd actor lightmaps (CrowdRenderRange).
 */
@Mixin(value = LevelRenderer.class, remap = false)
abstract class DynamicLightLevelRendererMixin {
    @Inject(
            method = "getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I",
            at = @At("RETURN"),
            cancellable = true
    )
    private static void bustling$applyDynamicBlockLight(
            BlockAndTintGetter level, BlockState state, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int dyn = CrowdDynamicLights.sampleBlockLight(pos);
        if (dyn <= 0) return;
        int orig = cir.getReturnValueI();
        int curBlock = LightTexture.block(orig);
        if (dyn > curBlock) {
            cir.setReturnValue(LightTexture.pack(dyn, LightTexture.sky(orig)));
        }
    }
}
