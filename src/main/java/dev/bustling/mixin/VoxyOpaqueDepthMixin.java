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
@Mixin(
   targets = {"me.cortex.voxy.client.core.AbstractRenderPipeline"},
   remap = false
)
abstract class VoxyOpaqueDepthMixin {
   @Inject(
      method = {"runPipeline(Lme/cortex/voxy/client/core/rendering/Viewport;III)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lme/cortex/voxy/client/core/AbstractRenderPipeline;postOpaquePreTranslucent(Lme/cortex/voxy/client/core/rendering/Viewport;)V"
      ), @At(
         value = "INVOKE",
         target = "Lme/cortex/voxy/client/core/AbstractRenderPipeline;postOpaquePreTranslucent(Lme/cortex/voxy/client/core/rendering/Viewport;I)V"
      )},
      locals = LocalCapture.CAPTURE_FAILSOFT,
      require = 0
   )
   private void bustling$captureOpaque(@Coerce Object var1, int var2, int var3, int var4, CallbackInfo var5, int var6) {
      VoxyCrowdDepth.capture(var1, var6);
   }
}
