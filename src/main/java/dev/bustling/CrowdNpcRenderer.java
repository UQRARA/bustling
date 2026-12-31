package dev.bustling;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraft.resources.ResourceLocation;

public final class CrowdNpcRenderer extends EntityRenderer<CrowdNpcEntity> {
   private static final ResourceLocation WHITE = Compat1201.rl("bustling", "textures/entity/white.png");

   public CrowdNpcRenderer(Context var1) {
      super(var1);
   }

   public boolean shouldRender(CrowdNpcEntity var1, Frustum var2, double var3, double var5, double var7) {
      return false;
   }

   public ResourceLocation getTextureLocation(CrowdNpcEntity var1) {
      return WHITE;
   }
}
