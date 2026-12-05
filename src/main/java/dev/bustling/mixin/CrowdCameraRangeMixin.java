package dev.bustling.mixin;

import dev.bustling.WorldSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class CrowdCameraRangeMixin {
    @Inject(method = "getDepthFar", at = @At("RETURN"), cancellable = true, require = 1)
    private void bustling$includeCrowdRange(CallbackInfoReturnable<Float> result) {
        if (WorldSystem.enabled && Minecraft.getInstance().level != null) {
            int reach = WorldSystem.activeEnabled ? Math.max(WorldSystem.visibleRadius, WorldSystem.activeRadius) : WorldSystem.visibleRadius;
            result.setReturnValue(Math.max(result.getReturnValue(), reach + 32f));
        }
    }
}
