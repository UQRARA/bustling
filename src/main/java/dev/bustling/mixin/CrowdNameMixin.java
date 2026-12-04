package dev.bustling.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bustling.YsmClientModels;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class CrowdNameMixin {
    @Inject(method = "renderNameTag", at = @At("HEAD"), cancellable = true)
    private void bustling$crowdName(Entity entity, Component name, PoseStack pose, MultiBufferSource buffers,
                                   int light, CallbackInfo callback) {
        if (YsmClientModels.isCrowdPlayer(entity)) callback.cancel();
    }
}
