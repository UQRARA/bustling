package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;

final class CrowdRenderSpace {
   private static SablePlots.Frame frame;
   private static Vec3 plotCamera;
   private static final Vector3d OFFSET = new Vector3d();

   private CrowdRenderSpace() {
   }

   static void select(CrowdData.Emitter var0, Vec3 var1) {
      frame = SablePlots.frame(Minecraft.getInstance().level, var0, true);
      plotCamera = frame == null ? null : frame.toPlot(var1);
   }

   static Vec3 camera(Vec3 var0) {
      return plotCamera == null ? var0 : plotCamera;
   }

   static void translate(PoseStack var0, double var1, double var3, double var5) {
      translate(var0, var1, var3, var5, frame);
   }

   static void translate(PoseStack var0, double var1, double var3, double var5, SablePlots.Frame var7) {
      if (var7 == null) {
         var0.translate(var1, var3, var5);
      } else {
         var7.rotation().transform(OFFSET.set(var1, var3, var5).mul(var7.scale()));
         var0.translate(OFFSET.x, OFFSET.y, OFFSET.z);
         rotateAndScale(var0, var7);
      }
   }

   private static void rotateAndScale(PoseStack var0, SablePlots.Frame var1) {
      var0.mulPose(new Quaternionf(var1.rotation()));
      var0.scale((float)var1.scale().x(), (float)var1.scale().y(), (float)var1.scale().z());
   }

   static AABB bounds(AABB var0) {
      return bounds(var0, frame);
   }

   static AABB bounds(AABB var0, SablePlots.Frame var1) {
      return var1 == null ? var0 : var1.worldBounds(var0);
   }

   static void groundShadow(Minecraft var0, PoseStack var1, MultiBufferSource var2, double var3, double var5, double var7, float var9, float var10) {
      if (WorldSystem.shadows && !CrowdRenderRange.distant(var3, var5, var7)) {
         if (frame == null) {
            RenderPolicy.groundShadow(var0, var1, var2, var3, var5, var7, var9, var10);
         } else {
            var1.pushPose();

            try {
               rotateAndScale(var1, frame);
               RenderPolicy.groundShadow(var0, var1, var2, var3, var5, var7, var9, var10);
            } finally {
               var1.popPose();
            }
         }
      }
   }

   static void clear() {
      frame = null;
      plotCamera = null;
   }
}
