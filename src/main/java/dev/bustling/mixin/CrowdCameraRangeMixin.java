package dev.bustling.mixin;

import dev.bustling.VoxyCrowdDepth;
import dev.bustling.WorldSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({GameRenderer.class})
abstract class CrowdCameraRangeMixin {
   @Inject(
      method = {"render"},
      at = {@At("HEAD")},
      require = 1
   )
   private void bustling$beginDepthCapture(CallbackInfo var1) {
      VoxyCrowdDepth.beginFrame();
   }

   @Inject(
      method = {"getDepthFar"},
      at = {@At("RETURN")},
      cancellable = true,
      require = 1
   )
   private void bustling$includeCrowdRange(CallbackInfoReturnable<Float> var1) {
      if (WorldSystem.enabled && Minecraft.getInstance().level != null) {
         int var2 = WorldSystem.activeEnabled ? Math.max(WorldSystem.visibleRadius, WorldSystem.activeRadius) : WorldSystem.visibleRadius;
         var1.setReturnValue(Math.max((Float)var1.getReturnValue(), var2 + 32.0F));
      }
   }
}
