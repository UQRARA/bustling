package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Matrix4f;

public final class WandLaser {
   private static final int MAX_SHOTS = 5;
   private static final long TICK_NANOS = 50000000L;
   private static final long LIFE_NANOS = 300000000L;
   private static final double BEAM_HALF_WIDTH = 0.03;
   private static final Deque<WandLaser.Shot> shots = new ArrayDeque<>(5);
   private static ClientLevel shotLevel;

   private WandLaser() {
   }

   public static void placed(Vec3 var0, ToolConfig.Mode var1) {
      if (WorldSystem.enabled && var1 != ToolConfig.Mode.DELETE) {
         Minecraft var2 = Minecraft.getInstance();
         if (var2.level != null
            && var2.player != null
            && (ToolItems.isRegion(var2.player.getMainHandItem()) || ToolItems.isDistrict(var2.player.getMainHandItem()))) {
            if (shotLevel != var2.level) {
               clear();
            }

            shotLevel = var2.level;
            Vec3 var3 = SablePlots.project(var2.level, var0.add(0.0, 0.045, 0.0));
            Vec3 var4 = crystalOrigin(var2.player, var2.gameRenderer.getMainCamera(), var3, (Integer)var2.options.fov().get());
            if (shots.size() == 5) {
               Compat1201.removeFirst(shots);
            }

            shots.addLast(new WandLaser.Shot(var4, var3));
            RandomSource var5 = var2.level.random;

            for (int var6 = 0; var6 < 5; var6++) {
               var2.level
                  .addParticle(
                     ParticleTypes.END_ROD,
                     var3.x,
                     var3.y,
                     var3.z,
                     (var5.nextDouble() - 0.5) * 0.16,
                     var5.nextDouble() * 0.09,
                     (var5.nextDouble() - 0.5) * 0.16
                  );
            }
         }
      }
   }

   public static void placeFromInput(Player var0, InteractionKeyMappingTriggered var1) {
      WandLaser.Shot var2 = shots.peekLast();
      ClientOnly.place(var0);
      if (!shots.isEmpty() && var2 != shots.peekLast()) {
         var1.setSwingHand(false);
      }
   }

   public static void clear() {
      shots.clear();
      shotLevel = null;
   }

   public static void draw(RenderLevelStageEvent var0) {
      if (!shots.isEmpty() && var0.getStage() == Stage.AFTER_TRANSLUCENT_BLOCKS) {
         Minecraft var1 = Minecraft.getInstance();
         if (WorldSystem.enabled
            && var1.level == shotLevel
            && var1.player != null
            && (ToolItems.isRegion(var1.player.getMainHandItem()) || ToolItems.isDistrict(var1.player.getMainHandItem()))) {
            long var2 = System.nanoTime();

            while (!shots.isEmpty() && shots.peekFirst().expired(var2)) {
               Compat1201.removeFirst(shots);
            }

            if (!shots.isEmpty() && RenderPolicy.allowRender()) {
               PoseStack var4 = var0.getPoseStack();
               Vec3 var5 = var0.getCamera().getPosition();
               RenderType var6 = RenderType.lightning();
               BufferSource var7 = var1.renderBuffers().bufferSource();
               VertexConsumer var8 = var7.getBuffer(var6);
               Matrix4f var9 = var4.last().pose();

               for (WandLaser.Shot var11 : shots) {
                  double var12 = var11.ageInTicks(var2);
                  double var14 = Math.pow(0.6, Math.max(0.0, var12 - 0.3));
                  float var16 = (float)Math.min(1.0, (6.0 - var12) / 3.0);
                  Vec3 var17 = var11.target.subtract(var5);
                  Vec3 var18 = var11.target.lerp(var11.origin, var14).subtract(var5);
                  drawBeam(var8, var9, var18, var17, var14 * 0.03, var16);
               }

               var7.endBatch(var6);
            }
         } else {
            clear();
         }
      }
   }

   private static Vec3 crystalOrigin(LocalPlayer var0, Camera var1, Vec3 var2, int var3) {
      Vec3 var4 = var0.getEyePosition();
      Vec3 var5 = var0.getLookAngle();
      double var6 = Math.toRadians(var0.getYRot());
      Vec3 var8 = new Vec3(-Math.cos(var6), 0.0, -Math.sin(var6));
      Vec3 var9 = var8.cross(var5);
      double var10 = var0.getMainArm() == HumanoidArm.LEFT ? -1.0 : 1.0;
      double var12 = Math.min(1.0, var4.distanceTo(var2) / 1.15);
      if (var1.isDetached()) {
         return var4.add(var5.scale(var12 * 0.38)).add(var8.scale(var12 * var10 * 0.37)).add(var9.scale(var12 * -0.66));
      } else {
         double var14 = Math.tan(Math.toRadians(var3 * 0.5)) / Math.tan(Math.toRadians(35.0));
         return var1.getPosition().add(var5.scale(var12 * 0.97)).add(var8.scale(var12 * var10 * 0.6 * var14)).add(var9.scale(var12 * -0.116 * var14));
      }
   }

   private static void drawBeam(VertexConsumer var0, Matrix4f var1, Vec3 var2, Vec3 var3, double var4, float var6) {
      Vec3 var7 = var3.subtract(var2).normalize();
      if (var7.lengthSqr() != 0.0) {
         Vec3 var8 = Math.abs(var7.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
         Vec3 var9 = var7.cross(var8).normalize().scale(var4);
         Vec3 var10 = var7.cross(var9);
         Vec3[] var11 = new Vec3[]{var9.add(var10), var10.subtract(var9), var9.add(var10).scale(-1.0), var9.subtract(var10)};

         for (int var12 = 0; var12 < var11.length; var12++) {
            Vec3 var13 = var11[var12];
            Vec3 var14 = var11[(var12 + 1) % var11.length];
            vertex(var0, var1, var2.add(var13), var6);
            vertex(var0, var1, var2.add(var14), var6);
            vertex(var0, var1, var3.add(var14), var6);
            vertex(var0, var1, var3.add(var13), var6);
         }
      }
   }

   private static void vertex(VertexConsumer var0, Matrix4f var1, Vec3 var2, float var3) {
      var0.vertex(var1, (float)var2.x, (float)var2.y, (float)var2.z).color(1.0F, 1.0F, 1.0F, var3).endVertex();
   }

   private static final class Shot {
      private final Vec3 origin;
      private final Vec3 target;
      private long firstFrame = Long.MIN_VALUE;

      private Shot(Vec3 var1, Vec3 var2) {
         this.origin = var1;
         this.target = var2;
      }

      private boolean expired(long var1) {
         return this.firstFrame != Long.MIN_VALUE && var1 - this.firstFrame >= 300000000L;
      }

      private double ageInTicks(long var1) {
         if (this.firstFrame == Long.MIN_VALUE) {
            this.firstFrame = var1;
         }

         return (var1 - this.firstFrame) / 5.0E7;
      }
   }
}
