package dev.bustling.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bustling.ToolModels;
import dev.bustling.ToolMotion;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({ItemRenderer.class})
public abstract class ToolItemModelMixin {
   @Shadow
   public abstract void renderModelLists(BakedModel var1, ItemStack var2, int var3, int var4, PoseStack var5, VertexConsumer var6);

   @Inject(
      method = {"getModel"},
      at = {@At("HEAD")},
      cancellable = true,
      require = 1
   )
   private void bustling$useMarkedToolModel(ItemStack var1, Level var2, LivingEntity var3, int var4, CallbackInfoReturnable<BakedModel> var5) {
      BakedModel var6 = ToolModels.itemModel(var1);
      if (var6 != null) {
         var5.setReturnValue(var6);
      }
   }

   @Inject(
      method = {"renderModelLists"},
      at = {@At("HEAD")},
      cancellable = true,
      require = 1
   )
   private void bustling$drawAnimatedPart(BakedModel var1, ItemStack var2, int var3, int var4, PoseStack var5, VertexConsumer var6, CallbackInfo var7) {
      if (var1 instanceof ToolMotion.Part var8) {
         var7.cancel();
         if (var8.visible()) {
            var5.pushPose();

            try {
               var8.applyMotion(var5);
               if (var8.pulses()) {
                  this.renderModelLists(var8.source(), var2, 15728880, var4, var5, var8.litVertices(var6));
               } else {
                  this.renderModelLists(var8.source(), var2, var3, var4, var5, var6);
               }
            } finally {
               var5.popPose();
            }
         }
      }
   }
}
