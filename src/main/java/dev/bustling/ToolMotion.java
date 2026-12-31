package dev.bustling;
import net.minecraftforge.event.TickEvent;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.pipeline.VertexConsumerWrapper;

public final class ToolMotion {
   private static final double REST_SPEED = 48.0;
   private static final double OPEN_SPEED = 168.0;
   private static final double SPEED_RESPONSE = 8.0;
   private static final double TURN = Math.PI * 2;
   private static final double SPARK_LIFETIME = 0.27;
   private static long lastFrame;
   private static double elapsed;
   private static double gearAngle;
   private static double gearSpeed = 48.0;
   private static PerformancePreset previousPreset;
   private static double presetStartedAt;

   private ToolMotion() {
   }

   static void advance(TickEvent.RenderTickEvent var0) {
        if (var0.phase != TickEvent.Phase.START) return;
      long var1 = System.nanoTime();
      double var3 = lastFrame == 0L ? 0.0 : Compat1201.clamp((var1 - lastFrame) / 1.0E9, 0.0, 0.1);
      lastFrame = var1;
      Minecraft var5 = Minecraft.getInstance();
      if (var5.level != null && !var5.isPaused()) {
         boolean var6 = var5.screen instanceof WorldScreen || var5.screen instanceof ResetConfirmationScreen var7 && var7.isForWorldSettings();
         PerformancePreset var8 = WorldSystem.performancePreset();
         double var9 = gearTarget(var6, var8);
         double var11 = Math.exp(-8.0 * var3);
         gearAngle = gearAngle + (var9 * var3 + (gearSpeed - var9) * (1.0 - var11) / 8.0);
         gearSpeed = var9 + (gearSpeed - var9) * var11;
         elapsed += var3;
         if (var8 != previousPreset) {
            previousPreset = var8;
            presetStartedAt = elapsed;
         }
      }
   }

   private static double gearTarget(boolean var0, PerformancePreset var1) {
      if (var1 == null) {
         return var0 ? 168.0 : 48.0;
      } else {
         return var0 ? var1.openGearSpeed : var1.closedGearSpeed;
      }
   }

   private static float wave(double var0, double var2, float var4) {
      return var4 + (1.0F - var4) * (float)(0.5 + 0.5 * Math.cos((Math.PI * 2) * (elapsed / var0 - var2)));
   }

   private static void moveSpark(PoseStack var0, int var1) {
      PerformancePreset var2 = WorldSystem.performancePreset();
      double var3 = sparkAge(var2, var1) / 0.27;
      double var5 = Math.floor((elapsed - presetStartedAt) / var2.blinkInterval);
      double var7 = (var5 + var1) * 2.399963;
      boolean var9 = (var1 & 1) == 0;
      double var10 = (var9 ? 12.82 - var2.ordinal() * 1.27 : 15.94) + Math.cos(var7) * ((var9 ? 0.25 : 1.3) + 2.55 * var3);
      double var12 = (var9 ? 3.7 : 2.12) + var3 * (3.8 - 1.55 * var3);
      double var14 = (var9 ? 12.99 : 8.0) + Math.sin(var7) * ((var9 ? 0.3 : 1.5) + 3.15 * var3);
      var0.translate(var10 / 16.0, var12 / 16.0, var14 / 16.0);
      float var16 = (float)((var1 == 0 ? 1.0 : 0.82) * (1.0 - var3 * 0.75));
      var0.scale(var16, var16, var16);
   }

   private static double signalPhase(PerformancePreset var0) {
      return Math.max(0.0, elapsed - presetStartedAt) % var0.blinkInterval;
   }

   private static double sparkAge(PerformancePreset var0, int var1) {
      return signalPhase(var0) - 0.038 * var1;
   }

   private static float lampBrightness(float var0) {
      PerformancePreset var1 = WorldSystem.performancePreset();
      if (var1 == null) {
         return wave(1.84, var0 * 2.3, 0.53F);
      } else {
         PerformancePreset var2 = var0 > 0.7625 ? PerformancePreset.PERFORMANCE : (var0 < 0.68125 ? PerformancePreset.QUALITY : PerformancePreset.BALANCED);
         if (var2 != var1) {
            return 0.53F;
         } else {
            return signalPhase(var1) < 0.078 ? 0.7F : 1.0F;
         }
      }
   }

   static final class Assembly extends BakedModelWrapper<BakedModel> {
      private final List<BakedModel> passes;

      Assembly(BakedModel var1, List<BakedModel> var2) {
         super(var1);
         this.passes = List.copyOf(var2);
      }

      public BakedModel applyTransform(ItemDisplayContext var1, PoseStack var2, boolean var3) {
         this.originalModel.applyTransform(var1, var2, var3);
         return this;
      }

      public List<BakedModel> getRenderPasses(ItemStack var1, boolean var2) {
         return this.passes;
      }
   }

   public static enum Movement {
      CRYSTAL_CORE,
      CRYSTAL_SHELL,
      CRYSTAL_WHITE,
      STILL,
      LEFT_GEAR,
      CENTER_GEAR,
      RIGHT_GEAR,
      OBJECT_LENS,
      LAMPS,
      SPARK,
      SPARK_TRAIL,
      SPARK_ACCENT,
      SPARK_EXTRA,
      RUNES;

      int sparkIndex() {
         return switch (this) {
            case SPARK -> 0;
            case SPARK_TRAIL -> 1;
            case SPARK_ACCENT -> 2;
            case SPARK_EXTRA -> 3;
            default -> -1;
         };
      }
   }

   public static final class Part extends BakedModelWrapper<BakedModel> {
      private final ToolMotion.Movement movement;

      Part(BakedModel var1, ToolMotion.Movement var2) {
         super(var1);
         this.movement = var2;
      }

      public BakedModel source() {
         return this.originalModel;
      }

      public boolean visible() {
         int var1 = this.movement.sparkIndex();
         if (var1 < 0) {
            return true;
         } else {
            PerformancePreset var2 = WorldSystem.performancePreset();
            if (var2 != null && var1 < var2.ordinal() + 2) {
               double var3 = ToolMotion.sparkAge(var2, var1);
               return var3 >= 0.0 && var3 < 0.27;
            } else {
               return false;
            }
         }
      }

      public void applyMotion(PoseStack var1) {
         if (!LampDrive.motion(this, var1, ToolMotion.elapsed)) {
            switch (this.movement) {
               case CRYSTAL_CORE:
               case CRYSTAL_SHELL:
               case CRYSTAL_WHITE:
                  double var6 = Math.sin(ToolMotion.elapsed * (Math.PI * 2) / 2.7) * 0.02625;
                  var1.translate(0.5, var6, 0.5);
                  var1.mulPose(Axis.YP.rotationDegrees((float)(ToolMotion.elapsed * 42.0 % 360.0)));
                  var1.translate(-0.5, 0.0, -0.5);
               case STILL:
               case OBJECT_LENS:
               case LAMPS:
               case RUNES:
               default:
                  break;
               case LEFT_GEAR:
               case CENTER_GEAR:
               case RIGHT_GEAR:
                  double var2 = switch (this.movement) {
                     case LEFT_GEAR -> 4.35;
                     default -> 8.0;
                     case RIGHT_GEAR -> 11.65;
                  };
                  double var4 = this.movement == ToolMotion.Movement.CENTER_GEAR ? -ToolMotion.gearAngle * 0.5 + 22.5 : ToolMotion.gearAngle;
                  var1.translate(0.935625, 0.084375, var2 / 16.0);
                  var1.mulPose(Axis.YP.rotationDegrees((float)(var4 % 360.0)));
                  var1.translate(-0.935625, -0.084375, -var2 / 16.0);
                  break;
               case SPARK:
               case SPARK_TRAIL:
               case SPARK_ACCENT:
               case SPARK_EXTRA:
                  ToolMotion.moveSpark(var1, this.movement.sparkIndex());
            }
         }
      }

      public boolean pulses() {
         return switch (this.movement) {
            case CRYSTAL_CORE, CRYSTAL_SHELL, CRYSTAL_WHITE, OBJECT_LENS, LAMPS, SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA, RUNES -> true;
            default -> false;
         };
      }

      public VertexConsumer litVertices(VertexConsumer var1) {
         return new ToolMotion.WaveLight(var1, this.movement);
      }

      public List getRenderTypes(ItemStack var1, boolean var2) {
         return RenderSystem.getVertexSorting() == VertexSorting.ORTHOGRAPHIC_Z && this.pulses()
            ? LampDrive.luminousLayers()
            : super.getRenderTypes(var1, var2);
      }
   }

   private static final class WaveLight extends VertexConsumerWrapper {
      private final ToolMotion.Movement movement;
      private final float flash;

      private WaveLight(VertexConsumer var1, ToolMotion.Movement var2) {
         super(var1);
         this.movement = var2;
         this.flash = var2 == ToolMotion.Movement.RUNES ? PasteEffects.whiteFlash() : 0.0F;
      }

      public void putBulkData(Pose var1, BakedQuad var2, float var3, float var4, float var5, float var6, int var7, int var8, boolean var9) {
         int[] var10 = var2.getVertices();
         int var11 = var10.length / 4;
         float var12 = 0.0F;
         float var13 = 0.0F;
         float var14 = 0.0F;

         for (int var15 = 0; var15 < var10.length; var15 += var11) {
            var12 += Float.intBitsToFloat(var10[var15]) * 0.25F;
            var13 += Float.intBitsToFloat(var10[var15 + 1]) * 0.25F;
            var14 += Float.intBitsToFloat(var10[var15 + 2]) * 0.25F;
         }
         float var20 = switch (this.movement) {
            case CRYSTAL_CORE -> ToolMotion.wave(1.56, var12 * 1.5 + var13 * 2.2 + var14 * 0.8, 0.895F);
            case CRYSTAL_SHELL -> ToolMotion.wave(1.56, var12 * 1.5 + var13 * 2.2 + var14 * 0.8, 0.89F);
            case CRYSTAL_WHITE -> ToolMotion.wave(1.56, var12 * 1.5 + var13 * 2.2 + var14 * 0.8, 0.92F);
            default -> 1.0F;
            case OBJECT_LENS -> ToolMotion.wave(2.4, var14 * 0.52, 0.92F);
            case LAMPS -> ToolMotion.lampBrightness(var12);
            case SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA -> {
               PerformancePreset var16 = WorldSystem.performancePreset();
               yield (float)(1.0 - 0.65 * Compat1201.clamp(ToolMotion.sparkAge(var16, this.movement.sparkIndex()) / 0.27, 0.0, 1.0));
            }
            case RUNES -> ToolMotion.wave(1.65, var12 * 1.35 + var14 * 0.36, 0.725F);
         };
         if (this.movement == ToolMotion.Movement.RUNES) {
            var3 *= this.flash + (1.0F - this.flash) * var20 * 0.072F;
            var4 *= this.flash + (1.0F - this.flash) * var20 * 0.605F;
            var5 *= this.flash + (1.0F - this.flash) * var20 * 0.653F;
         } else if (this.movement == ToolMotion.Movement.CRYSTAL_WHITE) {
            int var21 = InfoPointTool.color();
            var3 *= var20 * (var21 >> 16 & 0xFF) / 255.0F;
            var4 *= var20 * (var21 >> 8 & 0xFF) / 255.0F;
            var5 *= var20 * (var21 & 0xFF) / 255.0F;
         } else {
            var3 *= var20;
            var4 *= var20;
            var5 *= var20;
         }

         boolean var22 = this.movement == ToolMotion.Movement.OBJECT_LENS;
         this.parent.putBulkData(var1, var2, var3, var4, var5, var6, var7, var8, var9 && !var22);
      }
   }
}
