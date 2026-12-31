package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import java.lang.System.Logger.Level;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class RenderPolicy {
   private static final int MAX_SHADOWS = 256;
   private static final int MAX_FACES = 1024;
   private static final int MAX_BOXES = 48;
   private static final double SHADOW_DISTANCE_SQ = 1024.0;
   private static boolean flagChecked;
   private static boolean flagWarned;
   private static Field shadowFlag;
   private static boolean irisChecked;
   private static Object iris;
   private static Method irisShadowPass;
   private static Method irisShaderPack;
   private static boolean packChecked;
   private static boolean packEnabled;
   private static Object optionWorld;
   private static long optionTick = Long.MIN_VALUE;
   private static boolean optionEnabled;
   private static RenderType shadowType;
   private static MultiBufferSource pendingBuffers;
   private static int candidates;
   private static int emittedFaces;
   private static boolean npcMaterialPass;

   private RenderPolicy() {
   }

   public static boolean npcMaterialPass() {
      return npcMaterialPass;
   }

   public static boolean allowRender() {
      return !WorldSystem.enabled ? false : !isShadowPass();
   }

   private static void findIris() {
      if (!irisChecked) {
         irisChecked = true;

         try {
            Class var0 = Class.forName("net.irisshaders.iris.api.v0.IrisApi", false, RenderPolicy.class.getClassLoader());
            iris = var0.getMethod("getInstance").invoke(null);
            irisShadowPass = var0.getMethod("isRenderingShadowPass");
            irisShaderPack = var0.getMethod("isShaderPackInUse");
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var1) {
            iris = null;
            irisShaderPack = null;
            irisShadowPass = null;
         }
      }
   }

   private static boolean isShadowPass() {
      findIris();
      if (irisShadowPass == null) {
         return false;
      } else {
         try {
            return Boolean.TRUE.equals(irisShadowPass.invoke(iris));
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var0) {
            return false;
         }
      }
   }

   private static boolean isShaderPackInUse() {
      if (packChecked) {
         return packEnabled;
      } else {
         packChecked = true;
         packEnabled = false;
         findIris();
         if (irisShaderPack == null) {
            return false;
         } else {
            try {
               packEnabled = Boolean.TRUE.equals(irisShaderPack.invoke(iris));
            } catch (RuntimeException | LinkageError | ReflectiveOperationException var0) {
            }

            return packEnabled;
         }
      }
   }

   private static void flagUnavailable() {
      if (!flagWarned) {
         flagWarned = true;
         System.getLogger("Bustling")
            .log(Level.WARNING, "Could not read entity dispatcher shadow state; preserving renderer flags. Contact shadows remain available.");
      }
   }

   private static Boolean currentShadow(EntityRenderDispatcher var0) {
      if (!flagChecked) {
         flagChecked = true;

         try {
            Field var1 = EntityRenderDispatcher.class.getDeclaredField("shouldRenderShadow");
            if (var1.trySetAccessible()) {
               shadowFlag = var1;
            }
         } catch (RuntimeException | ReflectiveOperationException var3) {
            shadowFlag = null;
         }

         if (shadowFlag == null) {
            flagUnavailable();
         }
      }

      if (shadowFlag == null) {
         return null;
      } else {
         try {
            return shadowFlag.getBoolean(var0);
         } catch (RuntimeException | ReflectiveOperationException var2) {
            shadowFlag = null;
            flagUnavailable();
            return null;
         }
      }
   }

   public static void render(
      EntityRenderDispatcher var0,
      Entity var1,
      double var2,
      double var4,
      double var6,
      float var8,
      float var9,
      PoseStack var10,
      MultiBufferSource var11,
      int var12
   ) {
      if (WorldSystem.enabled) {
         Boolean var13 = currentShadow(var0);
         boolean var14 = var0.shouldRenderHitBoxes();

         try {
            if (var13 != null) {
               var0.setRenderShadow(false);
            }

            var0.setRenderHitBoxes(false);
            renderNpcAware(var0, var1, var2, var4, var6, var8, var9, var10, var11, var12);
         } finally {
            var0.setRenderHitBoxes(var14);
            if (var13 != null) {
               var0.setRenderShadow(var13);
            }
         }
      }
   }

   public static void renderNpcAware(
      EntityRenderDispatcher var0,
      Entity var1,
      double var2,
      double var4,
      double var6,
      float var8,
      float var9,
      PoseStack var10,
      MultiBufferSource var11,
      int var12
   ) {
      boolean var13 = npcMaterialPass;
      npcMaterialPass = var1.getClass().getName().startsWith("noppes.npcs.") && !isShadowPass();

      try {
         var0.render(var1, var2, var4, var6, var8, var9, var10, var11, var12);
      } finally {
         npcMaterialPass = var13;
      }
   }

   public static void beginFrame() {
      packEnabled = false;
      packChecked = false;
   }

   public static boolean isShaderPackActive() {
      return isShaderPackInUse();
   }

   public static void begin() {
      candidates = 0;
      emittedFaces = 0;
      pendingBuffers = null;
      packEnabled = false;
      packChecked = false;
   }

   private static boolean optionsAllow(Minecraft var0) {
      long var1 = var0.level.getGameTime();
      if (optionWorld != var0.level || optionTick != var1) {
         optionWorld = var0.level;
         optionTick = var1;
         optionEnabled = Boolean.TRUE.equals(var0.options.entityShadows().get());
      }

      return optionEnabled;
   }

   private static RenderType shadowType() {
      if (shadowType == null) {
         shadowType = RenderType.entityShadow(ResourceLocation.withDefaultNamespace("textures/misc/shadow.png"));
      }

      return shadowType;
   }

   private static void vertex(VertexConsumer var0, Pose var1, float var2, float var3, float var4, float var5, float var6, int var7) {
      var0.addVertex(var1, var2, var3, var4).setColor(255, 255, 255, var7).setUv(var5, var6).setOverlay(655360).setLight(15728880).setNormal(0.0F, 1.0F, 0.0F);
   }

   public static void groundShadow(Minecraft var0, PoseStack var1, MultiBufferSource var2, double var3, double var5, double var7, float var9, float var10) {
      if (WorldSystem.enabled && WorldSystem.shadows && var0.level != null) {
         if (!isShaderPackInUse() && !isShadowPass()) {
            if (candidates < 256 && emittedFaces < 1024 && optionsAllow(var0)) {
               Vec3 var11 = CrowdRenderSpace.camera(var0.gameRenderer.getMainCamera().getPosition());
               double var12 = var3 - var11.x;
               double var14 = var5 - var11.y;
               double var16 = var7 - var11.z;
               double var18 = var12 * var12 + var14 * var14 + var16 * var16;
               if (!(var18 >= 1024.0) && Double.isFinite(var18) && Float.isFinite(var9)) {
                  double var20 = Math.max(0.1, Math.min(2.0, 0.5 * var9 / 1.875));
                  if (var0.level.hasChunkAt(BlockPos.containing(var3 - var20, var5, var7 - var20))
                     && var0.level.hasChunkAt(BlockPos.containing(var3 + var20, var5, var7 + var20))) {
                     candidates++;
                     Iterable<VoxelShape> var22 = var0.level
                        .getBlockCollisions(null, new AABB(var3 - var20, var5 - 2.0, var7 - var20, var3 + var20, var5 + 0.025, var7 + var20));
                     int var23 = 0;
                     VertexConsumer var24 = null;
                     Pose var25 = var1.last();

                     for (VoxelShape var26 : var22) {
                        for (AABB var28 : var26.toAabbs()) {
                           if (++var23 > 48 || emittedFaces >= 1024) {
                              return;
                           }

                           double var30 = var28.maxY;
                           double var32 = var5 - var30;
                           if (!(var32 < -0.03) && !(var32 >= 2.0)) {
                              double var34 = Math.max(var3 - var20, var28.minX);
                              double var36 = Math.min(var3 + var20, var28.maxX);
                              double var38 = Math.max(var7 - var20, var28.minZ);
                              double var40 = Math.min(var7 + var20, var28.maxZ);
                              if (!(var36 - var34 < 1.0E-4) && !(var40 - var38 < 1.0E-4)) {
                                 int var42 = (int)(155.0 * Math.max(0.0, 1.0 - var32 / 2.0) * (1.0 - var18 / 1024.0));
                                 if (var42 > 0) {
                                    if (var24 == null) {
                                       var24 = var2.getBuffer(shadowType());
                                    }

                                    float var43 = (float)(var34 - var11.x);
                                    float var44 = (float)(var36 - var11.x);
                                    float var45 = (float)(var38 - var11.z);
                                    float var46 = (float)(var40 - var11.z);
                                    float var47 = (float)(var30 + 0.003 - var11.y);
                                    float var48 = (float)((var34 - var3) / (var20 * 2.0) + 0.5);
                                    float var49 = (float)((var36 - var3) / (var20 * 2.0) + 0.5);
                                    float var50 = (float)((var38 - var7) / (var20 * 2.0) + 0.5);
                                    float var51 = (float)((var40 - var7) / (var20 * 2.0) + 0.5);
                                    vertex(var24, var25, var43, var47, var45, var48, var50, var42);
                                    vertex(var24, var25, var43, var47, var46, var48, var51, var42);
                                    vertex(var24, var25, var44, var47, var46, var49, var51, var42);
                                    vertex(var24, var25, var44, var47, var45, var49, var50, var42);
                                    emittedFaces++;
                                    pendingBuffers = var2;
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   public static void humanoidShadow(Minecraft var0, PoseStack var1, MultiBufferSource var2, double var3, double var5, double var7, float var9, float var10) {
      groundShadow(var0, var1, var2, var3, var5, var7, var9, var10);
   }

   public static void finish(BufferSource var0) {
      if (pendingBuffers == var0 && emittedFaces != 0 && shadowType != null) {
         var0.endBatch(shadowType);
         pendingBuffers = null;
      }
   }

   public static void clear() {
      optionWorld = null;
      optionTick = Long.MIN_VALUE;
      pendingBuffers = null;
      emittedFaces = 0;
      candidates = 0;
      packEnabled = false;
      packChecked = false;
   }

   public static boolean allowToolRender() {
      return isShadowPass() ^ true;
   }
}
