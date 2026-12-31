package dev.bustling.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bustling.ShaderOverlayPass;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs Bustling's overlay pass strictly after Oculus/Iris finishes composite/final tonemapping
 * (priority 1500 > default 1000) so shaderpacks never drop or corrupt region fills and labels.
 */
@Mixin(value = LevelRenderer.class, priority = 1500)
abstract class PostShaderOverlayMixin {
    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void bustling$renderPostShaderOverlays(
            PoseStack poseStack,
            float partialTick,
            long limitTime,
            boolean renderBlockOutline,
            Camera camera,
            GameRenderer gameRenderer,
            LightTexture lightTexture,
            Matrix4f projectionMatrix,
            CallbackInfo ci) {
        ShaderOverlayPass.drawPostShader(
                (LevelRenderer) (Object) this,
                poseStack,
                partialTick,
                camera,
                projectionMatrix);
    }
}
