package dev.bustling.mixin;

import dev.bustling.CrowdDynamicLights;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Illuminates real world entities standing near dynamic lights or holding emissive blocks/items.
 */
@Mixin(value = EntityRenderer.class, remap = false)
abstract class DynamicLightEntityRendererMixin<T extends Entity> {
    @Inject(method = "getBlockLightLevel", at = @At("RETURN"), cancellable = true)
    private void bustling$entityDynamicLight(T entity, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int orig = cir.getReturnValueI();
        if (orig >= 15) return;
        int best = Math.max(orig, Math.max(
                CrowdDynamicLights.sampleBlockLight(pos),
                CrowdDynamicLights.entitySelfLight(entity)));
        if (best > orig) {
            cir.setReturnValue(Math.min(15, best));
        }
    }
}
