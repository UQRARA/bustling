package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Matrix4f;

final class OpenBoundaryRenderer {
   private OpenBoundaryRenderer() {
   }

   static void draw(RenderLevelStageEvent var0) {
      if (var0.getStage() == Stage.AFTER_TRANSLUCENT_BLOCKS && ToolAim.holdingTool() && RenderPolicy.allowToolRender()) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != null) {
            String var2 = var1.level.dimension().location().toString();
            boolean var3 = false;

            for (CrowdData.Emitter var4 : CrowdData.EMITTERS) {
               if (var4.subLevel == null
                  && LayoutFilter.shows(var4)
                  && var2.equals(var4.dim)
                  && (NodeGeometry.openBoundary(var4) || NodeGeometry.inverted(var4))) {
                  var3 = true;
                  break;
               }
            }

            if (var3) {
               Vec3 var52 = ToolAim.current(var1).hit();
               CrowdData.Emitter var53 = ToolAim.editingSelection();
               if (var53 == null) {
                  var53 = ToolAim.highlightShape(var52 == null ? null : new double[]{var52.x, var52.y, var52.z});
               }

               boolean var6 = ToolAim.selectionMode() == ToolConfig.Mode.DELETE;
               Vec3 var7 = var0.getCamera().getPosition();
               PoseStack var8 = var0.getPoseStack();
               BufferSource var9 = var1.renderBuffers().bufferSource();
               RenderType var10 = OverlayQuads.layer();
               VertexConsumer var11 = var9.getBuffer(var10);
               double var12 = PlannerDashes.phase(1.6, -1.6);
               var8.pushPose();
               var8.translate(-var7.x, -var7.y, -var7.z);
               Matrix4f var14 = var8.last().pose();

               try {
                  for (CrowdData.Emitter var15 : CrowdData.EMITTERS) {
                     if (var15.subLevel == null && LayoutFilter.shows(var15) && var2.equals(var15.dim)) {
                        List var17 = NodeTool.previewPolygon(var15);
                        if (var17 != null) {
                           if (NodeGeometry.inverted(var15) && !NodeGeometry.openBoundary(var15)) {
                              boolean var54 = var15 == var53;
                              float var19 = var54 ? (var6 ? 1.0F : 0.35F) : 0.3F;
                              float var55 = var54 ? (var6 ? 0.22F : 1.0F) : 0.85F;
                              float var56 = var54 ? (var6 ? 0.18F : 0.45F) : 1.0F;
                              float var57 = var54 ? 0.92F : 0.68F;

                              for (double[] var58 : (List<double[]>)InvertedZones.diagonalStripesXZ(var17, 0.9)) {
                                 double var59 = var58[2] - var58[0];
                                 double var60 = var58[3] - var58[1];
                                 double var61 = Math.hypot(var59, var60);
                                 int var62 = Math.max(1, (int)Math.ceil(var61 / 1.5));

                                 for (int var63 = 0; var63 < var62; var63++) {
                                    double var33 = (double)var63 / var62;
                                    double var35 = (double)(var63 + 1) / var62;
                                    double var37 = var58[0] + var59 * var33;
                                    double var39 = var58[1] + var60 * var33;
                                    double var41 = var58[0] + var59 * var35;
                                    double var43 = var58[1] + var60 * var35;
                                    double var45 = LayoutSurface.height(var15, var37, var39) + 0.055;
                                    double var47 = LayoutSurface.height(var15, var41, var43) + 0.055;
                                    SelectionRenderer.thickSeg(
                                       var11,
                                       var14,
                                       var7,
                                       new double[]{var37, var45, var39},
                                       new double[]{var41, var47, var43},
                                       var19,
                                       var55,
                                       var56,
                                       var57,
                                       0.052
                                    );
                                 }
                              }
                           } else if (NodeGeometry.openBoundary(var15)) {
                              double var18 = var12;

                              for (int var20 = 1; var20 < var17.size(); var20++) {
                                 double[] var21 = (double[])var17.get(var20 - 1);
                                 double[] var22 = (double[])var17.get(var20);
                                 double var23 = var22[0] - var21[0];
                                 double var25 = var22[1] - var21[1];
                                 double var27 = var22[2] - var21[2];
                                 double var29 = Math.sqrt(var23 * var23 + var25 * var25 + var27 * var27);
                                 PlannerDashes.Range var31 = PlannerDashes.clip(
                                    var21[0], var21[2], var22[0], var22[2], var7.x - 128.0, var7.z - 128.0, var7.x + 128.0, var7.z + 128.0
                                 );
                                 PlannerDashes.Range var32 = PlannerDashes.clipHeight(var31, var21[1], var22[1], var7.y - 64.0, var7.y + 64.0);
                                 PlannerDashes.emit(var32, var29, var18, 1.6, 0.9, (var10x, var12x) -> {
                                    double[] var14x = new double[]{var21[0] + var10x * var23, var21[1] + var10x * var25 + 0.08, var21[2] + var10x * var27};
                                    double[] var15x = new double[]{var21[0] + var12x * var23, var21[1] + var12x * var25 + 0.08, var21[2] + var12x * var27};
                                    SelectionRenderer.thickSeg(var11, var14, var7, var14x, var15x, 1.0F, 1.0F, 1.0F, 0.9F, 0.038);
                                 });
                                 var18 = (var18 + var29) % 1.6;
                              }
                           }
                        }
                     }
                  }
               } finally {
                  var8.popPose();
                  var9.endBatch(var10);
               }
            }
         }
      }
   }
}
