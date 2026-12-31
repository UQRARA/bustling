package dev.bustling.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bustling.CrowdUmbrellas;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.At.Shift;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({LivingEntityRenderer.class})
abstract class CrowdUmbrellaPoseMixin {
   @Shadow
   protected EntityModel<?> model;

   @Inject(
      method = {"render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",
         shift = Shift.AFTER
      )},
      require = 1
   )
   private void bustling$poseUmbrella(LivingEntity var1, float var2, float var3, PoseStack var4, MultiBufferSource var5, int var6, CallbackInfo var7) {
      CrowdUmbrellas.posed(var1, this.model, var4, var5, var6);
   }
}
