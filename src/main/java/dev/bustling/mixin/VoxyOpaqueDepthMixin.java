package dev.bustling.mixin;

import dev.bustling.VoxyCrowdDepth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.AbstractRenderPipeline", remap = false)
abstract class VoxyOpaqueDepthMixin {
    @Inject(method = "runPipeline(Lme/cortex/voxy/client/core/rendering/Viewport;III)V", at = {
            @At(value = "INVOKE", target = "Lme/cortex/voxy/client/core/AbstractRenderPipeline;postOpaquePreTranslucent(Lme/cortex/voxy/client/core/rendering/Viewport;)V"),
            @At(value = "INVOKE", target = "Lme/cortex/voxy/client/core/AbstractRenderPipeline;postOpaquePreTranslucent(Lme/cortex/voxy/client/core/rendering/Viewport;I)V")
    }, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0)
    private void bustling$captureOpaque(@Coerce Object viewport, int source, int width, int height,
                                         CallbackInfo callback, int depthTexture) {
        VoxyCrowdDepth.capture(viewport, depthTexture);
    }
}
