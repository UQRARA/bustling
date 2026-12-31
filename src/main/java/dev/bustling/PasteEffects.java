package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Matrix4f;

public final class PasteEffects {
   private static final ResourceLocation FONT = Compat1201.mcRl("textures/font/ascii_sga.png");
   private static final int MAX_BURSTS = 3;
   private static final int GLYPHS = 15;
   private static final String LETTERS = "SYNCPFLOWBR";
   private static final double GLYPH_DELAY = 0.025;
   private static final long FLASH_HOLD = 90000000L;
   private static final long FLASH_END = 280000000L;
   private static final Deque<PasteEffects.Burst> bursts = new ArrayDeque<>(3);
   private static ClientLevel level;
   private static PasteEffects.Burst latest;

   private PasteEffects() {
   }

   public static void committed(Player var0, Vec3 var1, CrowdData.Emitter var2) {
      Minecraft var3 = Minecraft.getInstance();
      if (var0 == var3.player && var3.level != null) {
         if (level != var3.level) {
            clear();
         }

         level = var3.level;
         Vec3 var4 = landingPoint(var2, var1).add(0.0, 0.2, 0.0);
         Vec3 var5 = bookOrigin(var3, var0, var4);
         if (bursts.size() == 3) {
            Compat1201.removeFirst(bursts);
         }

         latest = new PasteEffects.Burst(var5, var4);
         bursts.addLast(latest);
      }
   }

   static void clear() {
      bursts.clear();
      latest = null;
      level = null;
   }

   static float whiteFlash() {
      if (latest == null || Minecraft.getInstance().level != level) {
         return 0.0F;
      } else if (latest.firstFrame == 0L) {
         return 1.0F;
      } else {
         long var0 = System.nanoTime() - latest.firstFrame;
         if (var0 <= 90000000L) {
            return 1.0F;
         } else if (var0 >= 280000000L) {
            return 0.0F;
         } else {
            float var2 = (float)(280000000L - var0) / 1.9E8F;
            return var2 * var2;
         }
      }
   }

   static void draw(RenderLevelStageEvent var0) {
      if (!bursts.isEmpty() && var0.getStage() == Stage.AFTER_PARTICLES) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != level) {
            clear();
         } else if (RenderPolicy.allowToolRender()) {
            long var2 = System.nanoTime();
            bursts.removeIf(var2x -> var2x.expired(var2));
            if (bursts.isEmpty()) {
               clear();
            } else {
               RenderType var4 = RenderType.entityTranslucentEmissive(FONT);
               BufferSource var5 = var1.renderBuffers().bufferSource();
               VertexConsumer var6 = var5.getBuffer(var4);

               for (PasteEffects.Burst var7 : bursts) {
                  var7.draw(var0, var6, var2);
               }

               var5.endBatch(var4);
            }
         }
      }
   }

   private static Vec3 bookOrigin(Minecraft var0, Player var1, Vec3 var2) {
      Camera var3 = var0.gameRenderer.getMainCamera();
      Vec3 var4 = var1.getLookAngle();
      double var5 = Math.toRadians(var1.getYRot());
      Vec3 var7 = new Vec3(-Math.cos(var5), 0.0, -Math.sin(var5));
      Vec3 var8 = var7.cross(var4);
      double var9 = var1.getMainArm() == HumanoidArm.LEFT ? -1 : 1;
      if (var3.isDetached()) {
         return var1.getEyePosition().add(var4.scale(0.38)).add(var7.scale(var9 * 0.35)).add(var8.scale(-0.64));
      } else {
         double var11 = Compat1201.clamp(var3.getPosition().distanceTo(var2) / 1.4, 0.34, 1.0);
         double var13 = Math.tan(Math.toRadians(((Integer)var0.options.fov().get()).intValue() * 0.5)) / Math.tan(Math.toRadians(35.0));
         return var3.getPosition().add(var4.scale(0.98 * var11)).add(var7.scale(var9 * 0.39 * var11 * var13)).add(var8.scale(-0.31 * var11 * var13));
      }
   }

   private static Vec3 landingPoint(CrowdData.Emitter var0, Vec3 var1) {
      if (DiffuserData.isDiffuser(var0)) {
         return point(var0.a);
      } else if (var0.isLine()) {
         return closestEdge(NodeGeometry.path(var0), var1, false);
      } else if (CrowdBounds.inside(var0, var1.x, var1.z, 0.0)) {
         return var1;
      } else {
         return CrowdBounds.polygon(var0)
            ? closestEdge(NodeGeometry.polygon(var0), var1, true)
            : new Vec3(
               Compat1201.clamp(var1.x, Math.min(var0.a[0], var0.b[0]), Math.max(var0.a[0], var0.b[0])),
               Math.min(var0.a[1], var0.b[1]),
               Compat1201.clamp(var1.z, Math.min(var0.a[2], var0.b[2]), Math.max(var0.a[2], var0.b[2]))
            );
      }
   }

   private static Vec3 closestEdge(List<double[]> var0, Vec3 var1, boolean var2) {
      if (var0 != null && !var0.isEmpty()) {
         Vec3 var3 = point((double[])Compat1201.first(var0));
         double var4 = var3.distanceToSqr(var1);
         int var6 = 0;

         for (int var7 = var2 ? var0.size() : var0.size() - 1; var6 < var7; var6++) {
            Vec3 var8 = point((double[])var0.get(var6));
            Vec3 var9 = point((double[])var0.get((var6 + 1) % var0.size()));
            Vec3 var10 = var9.subtract(var8);
            double var11 = var10.lengthSqr();
            if (!(var11 < 1.0E-8)) {
               double var13 = Compat1201.clamp(var1.subtract(var8).dot(var10) / var11, 0.0, 1.0);
               Vec3 var15 = var8.lerp(var9, var13);
               double var16 = var15.distanceToSqr(var1);
               if (var16 < var4) {
                  var3 = var15;
                  var4 = var16;
               }
            }
         }

         return var3;
      } else {
         return var1;
      }
   }

   private static Vec3 point(double[] var0) {
      return new Vec3(var0[0], var0[1], var0[2]);
   }

   private static final class Burst {
      private final Vec3 origin;
      private final Vec3 target;
      private final Vec3 side;
      private final double duration;
      private final double height;
      private long firstFrame;

      private Burst(Vec3 var1, Vec3 var2) {
         this.origin = var1;
         this.target = var2;
         this.side = var2.subtract(var1).cross(new Vec3(0.0, 1.0, 0.0)).normalize();
         double var3 = var2.distanceTo(var1);
         this.duration = Compat1201.clamp(0.46 + var3 * 0.012, 0.48, 1.15);
         this.height = Compat1201.clamp(var3 * 0.065, 0.16, 0.9);
      }

      private boolean expired(long var1) {
         return this.firstFrame != 0L && (var1 - this.firstFrame) / 1.0E9 > this.duration + 0.375;
      }

      private void draw(RenderLevelStageEvent var1, VertexConsumer var2, long var3) {
         if (this.firstFrame == 0L) {
            this.firstFrame = var3;
         }

         double var5 = (var3 - this.firstFrame) / 1.0E9;
         PoseStack var7 = var1.getPoseStack();
         Camera var8 = var1.getCamera();
         Vec3 var9 = var8.getPosition();

         for (int var10 = 0; var10 < 15; var10++) {
            double var11 = (var5 - var10 * 0.025) / this.duration;
            if (!(var11 < 0.0) && !(var11 >= 1.0)) {
               double var13 = Math.sin(var11 * Math.PI);
               double var15 = Math.sin(var11 * 8.0 + var10 * 2.39);
               Vec3 var17 = this.origin
                  .lerp(this.target, var11)
                  .add(this.side.scale(var13 * var15 * (0.14 + this.height * 0.21)))
                  .add(0.0, var13 * this.height * (0.8 + var10 % 4 * 0.14), 0.0);
               var7.pushPose();
               var7.translate(var17.x - var9.x, var17.y - var9.y, var17.z - var9.z);
               var7.mulPose(var8.rotation());
               float var18 = (float)(0.048 + this.height * 0.045 + var13 * 0.016);
               float var19 = (float)Compat1201.clamp(var11 * 1.8, 0.0, 1.0);
               float var20 = (float)Math.min(1.0, (1.0 - var11) * 5.0);
               char var21 = "SYNCPFLOWBR".charAt(var10 % "SYNCPFLOWBR".length());
               float var22 = var21 % 16 / 16.0F;
               float var23 = var21 / 16 / 16.0F;
               Matrix4f var24 = var7.last().pose();
               add(var2, var24, -var18, -var18, var22, var23 + 0.0625F, var19, var20);
               add(var2, var24, var18, -var18, var22 + 0.0625F, var23 + 0.0625F, var19, var20);
               add(var2, var24, var18, var18, var22 + 0.0625F, var23, var19, var20);
               add(var2, var24, -var18, var18, var22, var23, var19, var20);
               var7.popPose();
            }
         }
      }

      private static void add(VertexConsumer var0, Matrix4f var1, float var2, float var3, float var4, float var5, float var6, float var7) {
         var0.vertex(var1, var2, var3, 0.0F)
            .color(1.0F - 0.24F * var6, 1.0F - 0.51F * var6, 1.0F, var7)
            .uv(var4, var5)
            .overlayCoords(OverlayTexture.NO_OVERLAY)
            .uv2(15728880)
            .normal(0.0F, 0.0F, 1.0F)
            .endVertex();
      }
   }
}
