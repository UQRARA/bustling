package dev.bustling.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bustling.SoundDeviceClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ScreenEffectRenderer.class)
abstract class BlockOverlayMixin {
    @Inject(method = "renderTex", at = @At("HEAD"), cancellable = true)
    private static void bustling$suppressSoundDeviceOverlay(TextureAtlasSprite sprite, PoseStack pose, CallbackInfo ci) {
        if (SoundDeviceClient.shouldSuppressBlockOverlay(Minecraft.getInstance())) {
            ci.cancel();
        }
    }
}
