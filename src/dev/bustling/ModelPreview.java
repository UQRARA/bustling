package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.bustling.SkinLibrary.Skin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

final class ModelPreview {
   private static final int FULL_LIGHT = 15728880;

   private static final CrowdSampler.Ghost IDLE=new CrowdSampler.Ghost(0,0,0,0,1,1.8f,-1,0,0,0);
   private ModelPreview() {
   }

   static void skin(GuiGraphics var0, Skin var1, double var2, double var4, float var6, float var7) {
      skin(var0, var1, null, var2, var4, var6, var7);
   }

   static void skin(GuiGraphics var0, Skin var1, CrowdLoadouts.Profile var2, double var3, double var5, float var7, float var8) {
      BufferSource var9 = Minecraft.getInstance().renderBuffers().bufferSource();
      RenderType var10 = ClientSkinPacks.translucent(var1)?RenderType.entityTranslucent(var1.texture()):RenderType.entityCutoutNoCull(var1.texture());
      PlayerModel var11 = ClientSkinPacks.previewModel(var1.slim());
      PoseStack var12 = var0.pose();
      var12.pushPose();

      try {
         var12.translate(var3, var5, 200.0);
         var12.scale(var7, var7, var7);
         var12.mulPose(Axis.YP.rotationDegrees(var8));
         var12.translate(0.0, -1.5, 0.0);
         boolean right=var2!=null&&!CrowdLoadouts.row(var2,CrowdLoadouts.Slot.MAINHAND).isEmpty();
         boolean left=var2!=null&&!CrowdLoadouts.row(var2,CrowdLoadouts.Slot.OFFHAND).isEmpty();
         float idle=(float)Math.sin(net.minecraft.Util.getMillis()*.002)*.022f;
         var11.rightArm.xRot=right?-.42f:idle;
         var11.leftArm.xRot=left?-.42f:-idle;
         ClientSkinPacks.syncLayers(var11);
         OpenAnimations.beginPose(var11,var12,null,IDLE,null,false,0f,left,right,false,false);
         ClientSkinPacks.renderPlayer(var11, var12, var9.getBuffer(var10), 15728880, OverlayTexture.NO_OVERLAY, -1, true, var1);
         if (var2 != null && CrowdLoadouts.hasAnyItem(var2)) {
            CrowdEquipmentRender.previewPlayerEquipment(var11, var12, var9, 15728880, var2);
         }
      } finally {
         OpenAnimations.endPose(var11);
         var11.rightArm.xRot=var11.leftArm.xRot=0f;
         var12.popPose();
         var9.endBatch();
      }
   }

   static void entity(GuiGraphics var0, Entity var1, double var2, double var4, float var6, float var7, long var8) {
      entity(var0, var1, null, var2, var4, var6, var7, var8);
   }

   static void entity(GuiGraphics var0, Entity var1, CrowdLoadouts.Profile var2, double var3, double var5, float var7, float var8, long var9) {
      var1.setPos(0.0, 0.0, 0.0);
      var1.setYRot(0.0F);
      var1.setXRot(0.0F);
      var1.setOldPosAndRot();
      var1.setCustomName(null);
      var1.setCustomNameVisible(false);
      var1.tickCount = (int)(var9 % 100000L / 50L);
      Minecraft var11 = Minecraft.getInstance();
      BufferSource var12 = var11.renderBuffers().bufferSource();
      PoseStack var13 = var0.pose();
      var13.pushPose();

      try {
         var13.translate(var3, var5, 200.0);
         var13.scale(var7, -var7, var7);
         var13.mulPose(Axis.YP.rotationDegrees(var8));
         Runnable var14 = () -> RenderPolicy.renderNpcAware(var11.getEntityRenderDispatcher(), var1, 0.0, 0.0, 0.0, 0.0F, 1.0F, var13, var12, 15728880);
         if (var1 instanceof LivingEntity var15 && var2 != null) {
            CrowdEquipmentRender.withSingleProfile(var15, var2, var14);
         } else {
            var14.run();
         }
      } finally {
         var13.popPose();
         var12.endBatch();
      }
   }
}
