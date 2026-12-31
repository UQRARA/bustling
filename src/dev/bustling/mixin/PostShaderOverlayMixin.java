package dev.bustling.mixin;

import dev.bustling.ShaderOverlayPass;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs Bustling's overlay pass strictly after Iris finishes composite/final tonemapping
 * (priority 1500 > Iris's default 1000) so shaderpacks never drop or corrupt region fills and labels.
 */
@Mixin(value = LevelRenderer.class, priority = 1500)
abstract class PostShaderOverlayMixin {
    @Inject(
            method = "renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V",
            at = @At("RETURN"))
    private void bustling$renderPostShaderOverlays(
            DeltaTracker deltaTracker,
            boolean renderBlockOutline,
            Camera camera,
            GameRenderer gameRenderer,
            LightTexture lightTexture,
            Matrix4f frustumMatrix,
            Matrix4f projectionMatrix,
            CallbackInfo ci) {
        ShaderOverlayPass.drawPostShader(
                (LevelRenderer) (Object) this,
                deltaTracker,
                camera,
                frustumMatrix,
                projectionMatrix);
    }
}
