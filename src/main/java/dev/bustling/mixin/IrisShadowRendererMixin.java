package dev.bustling.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bustling.CachedShadowCaster;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(
   targets = {"net.irisshaders.iris.shadows.ShadowRenderer"},
   remap = false
)
public abstract class IrisShadowRendererMixin {
   @Inject(
      method = {"renderEntities"},
      at = {@At("RETURN")},
      require = 0,
      remap = false
   )
   private void bustling$cachedCasters(
      @Coerce Object var1,
      EntityRenderDispatcher var2,
      BufferSource var3,
      PoseStack var4,
      float var5,
      Frustum var6,
      double var7,
      double var9,
      double var11,
      CallbackInfoReturnable<Integer> var13
   ) {
      CachedShadowCaster.render(var4, var3, var5, var6, var7, var9, var11);
   }
}
