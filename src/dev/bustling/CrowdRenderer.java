package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bustling.CrowdData.Emitter;
import dev.bustling.CrowdData.Emitter.MobWeight;
import dev.bustling.CrowdData.Emitter.SkinWeight;
import dev.bustling.CrowdSampler.Ghost;
import dev.bustling.SkinLibrary.Skin;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Quaternionf;

public final class CrowdRenderer {
   private static final long T0_NS = System.nanoTime();
   private static final boolean LOG_MOVE = System.getProperty("bustling.movelog") != null;
   private static double lastMoveLog = -1.0;
   private static final ResourceLocation SKIN_WIDE = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
   private static final ResourceLocation SKIN_SLIM = ResourceLocation.withDefaultNamespace("textures/entity/player/slim/alex.png");
   private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath("bustling", "textures/entity/white.png");
   private static final RenderType RT_WIDE = RenderType.entityCutout(SKIN_WIDE);
   private static final RenderType RT_SLIM = RenderType.entityCutout(SKIN_SLIM);
   private static final RenderType RT_WHITE = RenderType.entityCutoutNoCull(WHITE);
   private static final RenderType RT_WHITE_SOLID = RenderType.entityCutoutNoCull(WHITE);
   private static final Map<ResourceLocation, RenderType> CUTOUT = new HashMap<>();
   public static final double VANILLA_HEIGHT = 1.875;
   private static final double GROUND_RATE = 6.0;
   private static final double GROUND_MAX_DELTA = 1.5;
   private static final double BODY_RADIUS = 0.3;
   private static final double PUSH_MAX = 0.45;
   private static final List<Ghost> SAMPLE = new ArrayList<>(512);
   private static final Quaternionf ROT = new Quaternionf();
   private static final Map<String, double[]> GROUND = new HashMap<>();
   private static final Map<Long, Double> GROUND_CACHE = new HashMap<>();
   private static final Map<String, double[]> PUSH_STATE = new HashMap<>();
   private static PlayerModel<?> wide;
   private static PlayerModel<?> slim;
   private static long lastLogTick = -1000L;
   private static int lastDrawn = 0;
   private static final Map<String, double[]> NAV = new HashMap<>();
   private static final Map<String, Long> FUNNEL_MOVED = new HashMap<>();
   private static final Map<String, Long> FUNNEL_STUCK = new HashMap<>();
   private static long funnelLogTick = 0L;
   private static long avoidCostNs = 0L;
   private static long avoidSamples = 0L;
   private static final boolean PERF_LOG = System.getProperty("bustling.perf") != null;
   private static final Map<String, double[]> BBOX = new HashMap<>();
   private static final Map<String, Long> NO_ROUTE_TICKS = new HashMap<>();
   private static final int HIST = 48;
   private static final Map<String, double[]> HIST_XZ = new HashMap<>();
   private static final Map<String, double[]> HIST_ST = new HashMap<>();
   private static final Map<Long, String> GROUND_ID_CACHE = new HashMap<>();
   private static final double NAV_RADIUS = 32.0;
   private static final double STEP_MAX = 1.5;
   private static int lastPushed = 0;
   private static final double MOB_LOD_DIST = 64.0;
   private static final Map<String, Entity[]> MOB_INSTANCES = new HashMap<>();
   private static final Map<String, double[]> SLOW = new HashMap<>();
   private static final Map<String, double[]> PLAYER_PUSH = new HashMap<>();
   private static float retreatYaw = Float.NaN;

   static void releaseSkin(ResourceLocation id){CUTOUT.remove(id);}
   private static RenderType cutout(ResourceLocation var0) {
      return CUTOUT.computeIfAbsent(var0, RenderType::entityCutoutNoCull);
   }

   private CrowdRenderer() {
   }

   private static PlayerModel<?> buildModel(boolean var0) {
      MeshDefinition var1 = PlayerModel.createMesh(CubeDeformation.NONE, var0);
      ModelPart var2 = LayerDefinition.create(var1, 64, 64).bakeRoot();
      PlayerModel var3 = new PlayerModel(var2, var0);
      var3.young = false;
      var3.hat.visible = false;
      var3.jacket.visible = false;
      var3.leftSleeve.visible = false;
      var3.rightSleeve.visible = false;
      var3.leftPants.visible = false;
      var3.rightPants.visible = false;
      return var3;
   }

   public static void onRenderLevel(RenderLevelStageEvent var0) {
      if (RenderPolicy.allowRender()) {
         if (var0.getStage() == Stage.AFTER_ENTITIES) {
            Minecraft var1 = Minecraft.getInstance();
            if (var1.level != null && var1.player != null) {
               CrowdPresence.begin(var0);
               if (!CrowdData.EMITTERS.isEmpty()) {
                  if (wide == null) {
                     wide = buildModel(false);
                     slim = buildModel(true);
                  }

                  RenderPolicy.begin();
                  CachedShadowCaster.beginFrame();
                  double var2 = (System.nanoTime() - T0_NS) / 1.0E9;
                  double var4 = var0.getPartialTick().getGameTimeDeltaTicks() / 20.0;
                  float var6 = var0.getPartialTick().getGameTimeDeltaPartialTick(false);
                  double var7 = 0.0;
                  if (var1.player != null) {
                     double var9 = var1.player.getX() - var1.player.xOld;
                     double var11 = var1.player.getZ() - var1.player.zOld;
                     var7 = Math.sqrt(var9 * var9 + var11 * var11) * 20.0;
                  }

                  if (!(var4 > 0.0) || var4 > 0.25) {
                     var4 = 0.016666666666666666;
                  }

                  GROUND_CACHE.clear();
                  GROUND_ID_CACHE.clear();
                  Vec3 var65 = var0.getCamera().getPosition();
                  PoseStack var10 = var0.getPoseStack();
                  BufferSource var66 = var1.renderBuffers().bufferSource();
                  int var12 = 0;
                  int nativeDrawn = 0;
                  int var13 = 0;
                  boolean var14 = false;
                  HashSet<RenderType> var15 = new HashSet<>();
                  String var16 = var1.level == null ? "" : var1.level.dimension().location().toString();

                  for (Emitter var18 : CrowdData.EMITTERS) {
                     if (var18.enabled && CrowdRoster.requested(var18) > 0 && (var18.dim == null || var18.dim.isBlank() || var18.dim.equals(var16))) {
                        SAMPLE.clear();
                        List var10002 = SAMPLE;
                        CrowdRenderSpace.select(var18, var65);
                        CrowdNavigation.sample(var18, var2, var10002);
                        CrowdNavigation.adjust(var18, var2, SAMPLE);
                        int var19 = SAMPLE.size();
                        if (LOG_MOVE && var19 > 0 && var2 - lastMoveLog > 0.9) {
                           lastMoveLog = var2;
                           Ghost var20 = SAMPLE.get(0);
                           Bustling.LOGGER
                              .info(
                                 "[Bustling][move] t={} x={} z={} n={}",
                                 new Object[]{String.format("%.2f", var2), String.format("%.2f", var20.x()), String.format("%.2f", var20.z()), var19}
                              );
                        }

                        if (var19 != 0) {
                           var13 += var19;
                           double[] var69 = null;
                           double[] var21 = null;
                           if (false && var19 > 1) {
                              var69 = new double[var19];
                              var21 = new double[var19];
                              computePush(SAMPLE, Math.max(0.2, var18.spacing), var69, var21);
                           }

                           if (var18.ground) {
                              Object var10000 = null;
                           } else {
                              Object var80 = null;
                           }

                           boolean var23 = !AppearanceModes.entityAppearance("skin", var18.appearance);
                           double var24 = 0.0;
                           if (!var23 && var18.skins != null) {
                              for (SkinWeight var27 : var18.skins) {
                                 if (var27.weight > 0.0) {
                                    var24 += var27.weight;
                                 }
                              }
                           }

                           double var70 = CrowdRenderRange.distance(var18) > 0.0 ? Math.min(512.0, CrowdRenderRange.distance(var18)) : 64.0;

                           for (int var28 = 0; var28 < var19; var28++) {
                              Ghost var29 = SAMPLE.get(var28);
                              double var30 = var29.x() + (var69 != null ? var69[var28] : 0.0);
                              double var32 = var29.z() + (var21 != null ? var21[var28] : 0.0);
                              double var34 = var29.y();
                              retreatYaw = Float.NaN;
                              float var36 = var29.yaw();
                              double[] var37 = CrowdNavigation.resolve(var1, var18, var29, var30, var34, var32);
                              if (var37 != null) {
                                 var30 = var37[0];
                                 var34 = var37[1];
                                 var32 = var37[2];
                                 var29 = CrowdNavigation.animated(var18, var29);
                                 var36 = var29.yaw();
                                 if (null != null && !var18.groundBlocks.isEmpty()) {
                                    String var76 = groundBlockId(var1, var30, var34, var32);
                                    if (var76 == null) {
                                       continue;
                                    }

                                    boolean var38 = var18.groundBlocks.contains(var76);
                                    if (var18.groundMode == 1 ? var38 : !var38) {
                                       continue;
                                    }
                                 }

                                 double var77 = var30 - CrowdRenderSpace.camera(var65).x;
                                 double var39 = var34 - CrowdRenderSpace.camera(var65).y;
                                 double var41 = var32 - CrowdRenderSpace.camera(var65).z;
                                 double var43 = var77 * var77 + var39 * var39 + var41 * var41;
                                 if (!(var43 > var70 * var70)) {
                                    float var45 = 0.45F * (float)(CrowdSizes.renderedSize(var29, var18) / 1.875);
                                    if (CrowdPresence.visible(
                                       var0.getFrustum(),
                                       new AABB(
                                          var30 - var45,
                                          var34 - 0.2,
                                          var32 - var45,
                                          var30 + var45,
                                          var34 + CrowdSizes.renderedSize(var29, var18) + 0.2,
                                          var32 + var45
                                       ),
                                       var18,
                                       var29
                                    )) {
                                       PlayerModel var46;
                                       RenderType var47;
                                       byte var48; Skin chosen=null;
                                       if (var23) {
                                          var46 = (var29.idx() & 1) == 0 ? wide : slim;
                                          var47 = RT_WHITE;
                                          var48 = -1;
                                       } else {
                                          Skin var49 = chosen = pickSkin(var18, var29.idx(), var24);
                                          if (var49 == null) {
                                             boolean var50 = (var29.idx() & 1) == 1;
                                             var46 = var50 ? slim : wide;
                                             var47 = var50 ? RT_SLIM : RT_WIDE;
                                          } else {
                                             var46 = var49.slim() ? slim : wide;
                                             var47 = ClientSkinPacks.translucent(var49)?RenderType.entityTranslucent(var49.texture()):cutout(var49.texture());
                                          }

                                          var48 = -1;
                                       }

                                       float var79 = Math.max(0.0F, Math.min(1.0F, var29.move()));
                                       float var51 = (float)Math.sin(var29.gait()) * 0.62F * var79;
                                       var46.rightArm.xRot = var51;
                                       var46.leftArm.xRot = -var51;
                                       var46.rightLeg.xRot = -var51 * 0.9F;
                                       var46.leftLeg.xRot = var51 * 0.9F;
                                       var46.rightArm.zRot = 0.0F;
                                       var46.leftArm.zRot = 0.0F;
                                       if (var79 <= 0.001F) {
                                          var46.rightArm.xRot = 0.0F;
                                          var46.leftArm.xRot = 0.0F;
                                          var46.rightLeg.xRot = 0.0F;
                                          var46.leftLeg.xRot = 0.0F;
                                       }

                                       var46.head.xRot = 0.0F;
                                       var46.head.yRot = (float)Math.sin(var29.gait() * 0.31) * 0.1F * var79;
                                       float var52 = Float.isNaN(retreatYaw) ? var36 : retreatYaw;
                                       float var53 = (float)(-Math.toDegrees(var52));
                                       float var54 = (float)Math.toRadians(180.0F - var53);
                                       float var55 = (float)(CrowdSizes.renderedSize(var29, var18) / 2.0);
                                       int var56 = CrowdRenderRange.light(
                                          var1.level, BlockPos.containing(var30, var34 + CrowdSizes.renderedSize(var29, var18) * 0.5, var32)
                                       );
                                       MobWeight var57 = pickMobEntry(var18, var29.idx());
                                       String var58 = var57 == null ? null : ClientSkinPacks.entityId(var57.id);
                                       if (var58 != null) {
                                          Entity var59 = mobFor(var18.id, var29.idx(), var58, var57.nbt);
                                          if (var59 != null) {
                                             var59.setYRot(0.0F);
                                             var59.setXRot(0.0F);
                                             var59.yRotO = 0.0F;
                                             var59.xRotO = 0.0F;
                                             var59.setPos(var30, var34, var32);
                                             var59.setOldPosAndRot();
                                             var59.setCustomName(null);
                                             var59.setCustomNameVisible(false);
                                             float var60 = Float.isNaN(retreatYaw) ? var36 : retreatYaw;
                                             var10.pushPose();
                                             CrowdRenderSpace.translate(var10, var77, var39, var41);
                                             var10.mulPose(ROT.identity().rotateY(var60));
                                             EntityRenderDispatcher var61 = var1.getEntityRenderDispatcher();
                                             boolean var62 = var61.shouldRenderHitBoxes();
                                             CrowdEquipmentRender.mob(var61, var59, 0.0, 0.0, 0.0, 0.0F, var6, var10, var66, var56, var18, var29);
                                             var10.popPose();
                                             CrowdRenderSpace.groundShadow(var1, var10, var66, var30, var34, var32, CrowdSizes.renderedSize(var29, var18), var6);
                                             CachedShadowCaster.capture(var18, var29, var59);
                                             var12++;
                                             continue;
                                          }
                                       }

                                       if (!var23 && NativeAnimLayer.active() && var43 <= NativeAnimLayer.MAX_DIST_SQ && nativeDrawn < NativeAnimLayer.MAX_PER_FRAME) {
                                          Entity nativeProxy = NativeAnimLayer.instance(var18.id, var29.idx(), chosen, (var29.idx() & 1) == 1);
                                          if (nativeProxy != null) {
                                             float nativeYaw = Float.isNaN(retreatYaw) ? var36 : retreatYaw;
                                             NativeAnimLayer.prepareFrame(nativeProxy, var30, var34, var32, nativeYaw);
                                             var10.pushPose();
                                             boolean renderedNative = false;
                                             try {
                                                CrowdRenderSpace.translate(var10, var77, var39, var41);
                                                var10.mulPose(ROT.identity().rotateY(nativeYaw));
                                                CrowdEquipmentRender.mob(var1.getEntityRenderDispatcher(), nativeProxy, 0.0, 0.0, 0.0, 0.0F, var6, var10, var66, var56, var18, var29);
                                                renderedNative = true;
                                             } catch (Throwable failure) {
                                                NativeAnimLayer.onRenderFailure(failure);
                                             } finally {
                                                var10.popPose();
                                             }
                                             if (renderedNative) {
                                                CrowdRenderSpace.groundShadow(var1, var10, var66, var30, var34, var32, CrowdSizes.renderedSize(var29, var18), var6);
                                                CachedShadowCaster.capture(var18, var29, null);
                                                nativeDrawn++;
                                                var12++;
                                                continue;
                                             }
                                          }
                                       }

                                       if (var23) {
                                          var14 = true;
                                       } else {
                                          var15.add(var47);
                                       }
                                       VertexConsumer var78 = var66.getBuffer(var47);
                                       var10.pushPose();
                                       CrowdRenderSpace.translate(var10, var77, var39, var41);
                                       var10.mulPose(ROT.identity().rotateY(var54));
                                       var10.scale(-1.0F, -1.0F, 1.0F);
                                       var10.scale(var55, var55, var55);
                                       var10.translate(0.0F, -1.501F, 0.0F);
                                       CrowdPlayerAnimation.renderPlayer(
                                          var46, var10, var78, var56, OverlayTexture.NO_OVERLAY, var48, !var23 && chosen!=null && ClientSkinPacks.hasPackSkin(var57),var29,var18,var66,false,chosen,CrowdRenderRange.distant(var30,var34,var32)
                                       );
                                       var10.popPose();
                                       CrowdRenderSpace.groundShadow(var1, var10, var66, var30, var34, var32, CrowdSizes.renderedSize(var29, var18), var6);
                                       CachedShadowCaster.capture(var18, var29, null);
                                       var12++;
                                    }
                                 }
                              }
                           }
                        }
                     }
                  }

                  lastDrawn = var12;
                  if (var1.level.getGameTime() % 100L == 0L) {
                     String var10001 = "[Bustling][debug] pushed {} ghosts out of blocks";
                     Integer.valueOf(lastPushed);
                  }

                  for (RenderType rt : var15) if (!rt.sortOnUpload()) var66.endBatch(rt);
         if (var14 && !RT_WHITE.sortOnUpload()) var66.endBatch(RT_WHITE);
         for (RenderType rt : var15) if (rt.sortOnUpload()) var66.endBatch(rt);
         if (var14 && RT_WHITE.sortOnUpload()) var66.endBatch(RT_WHITE);

         if (AutoTest.enabled() && var1.level.getGameTime() >= lastLogTick + 100L) {
                     lastLogTick = var1.level.getGameTime();
                     Bustling.LOGGER.info("[Bustling][autotest] ghosts={} drawn={} cam={} {} {}", new Object[]{var13, lastDrawn, var65.x, var65.y, var65.z});
                  }

                  RenderPolicy.finish(var66);
                  CrowdRenderSpace.clear();
                  CachedShadowCaster.endFrame();
                  return;
               }
            }
         }
      }
   }

   private static Skin pickSkin(Emitter var0, int var1, double var2) {
      return ClientSkinPacks.selectSkin(var0, var1);
   }

   private static double unit(long var0) {
      long var2 = var0 + -7046029254386353131L;
      var2 = (var2 ^ var2 >>> 30) * -4658895280553007687L;
      var2 = (var2 ^ var2 >>> 27) * -7723592293110705685L;
      return ((var2 ^ var2 >>> 31) >>> 11) * 1.110223E-16F;
   }

   private static boolean blockedAt(Minecraft var0, double var1, double var3, double var5) {
      ClientLevel var7 = var0.level;
      if (var7 == null) {
         return false;
      } else {
         BlockPos var8 = BlockPos.containing(var1, var3 + 0.2, var5);
         if (!var7.getBlockState(var8).getCollisionShape(var7, var8).isEmpty()) {
            return true;
         } else {
            BlockPos var9 = var8.above();
            return !var7.getBlockState(var9).getCollisionShape(var7, var9).isEmpty();
         }
      }
   }

   private static double[] navStep(Minecraft var0, Emitter var1, Ghost var2, int var3, int var4, double var5, double var7) {
      double[] var9 = NAV.get(var1.id);
      if (var9 == null || var9.length < var4 * 10) {
         var9 = new double[Math.max(10, var4 * 10)];
         NAV.put(var1.id, var9);
      }

      int var10 = var3 * 10;
      long var11 = var0.level == null ? 0L : var0.level.getGameTime();
      boolean var13 = Math.hypot(var2.x() - var5, var2.z() - var7) <= 32.0;
      if (var9[var10 + 5] != 0.0 && var9[var10 + 5] != var11) {
         double var14 = Math.min(0.2, (var11 - var9[var10 + 5]) / 20.0);
         var9[var10 + 5] = var11;
         double var16 = Math.hypot(var2.x() - var9[var10 + 6], var2.z() - var9[var10 + 7]);
         var9[var10 + 6] = var2.x();
         var9[var10 + 7] = var2.z();
         if (var1.ground) {
            double var18 = groundYAt(var0, var9[var10], var9[var10 + 2], var9[var10 + 1]);
            double var20 = var18 - var9[var10 + 1];
            if (Math.abs(var20) <= 3.0) {
               var9[var10 + 1] = var9[var10 + 1] + var20 * Math.min(1.0, var14 * 9.0);
            }
         }

         int var38 = (int)var9[var10 + 8];
         double var19 = var9[var10 + 3];
         double var21 = var9[var10 + 4];
         double var23 = Math.toRadians(240.0) * var14;
         if (var38 == 1) {
            double var25 = wrapAngle(var21 - var19);
            if (Math.abs(var25) <= var23) {
               var19 = var21;
               var38 = 2;
            } else {
               var19 += Math.signum(var25) * var23;
            }
         }

         double var39 = Math.sin(var19);
         double var27 = Math.cos(var19);
         double var29 = var9[var10] + var39 * 0.9;
         double var31 = var9[var10 + 2] + var27 * 0.9;
         if (var38 == 0) {
            boolean var33 = false;
            if (var1.avoid && var13) {
               var33 = blockedAt(var0, var29, var9[var10 + 1], var31);
               if (!var33 && groundYAt(var0, var29, var31, var9[var10 + 1]) - var9[var10 + 1] > 1.5) {
                  var33 = true;
               }
            }

            if (var33) {
               var38 = 1;
               var21 = var19 + pickTurn(var1, var3, var11);
            } else {
               double var34 = var9[var10] + var39 * var16;
               double var36 = var9[var10 + 2] + var27 * var16;
               if (var1.avoid && var13 && blockedAt(var0, var34, var9[var10 + 1], var36)) {
                  var38 = 1;
                  var21 = var19 + pickTurn(var1, var3, var11);
               } else {
                  var9[var10] = var34;
                  var9[var10 + 2] = var36;
               }
            }
         } else if (var38 == 2) {
            boolean var40 = !var1.avoid || !var13 || !blockedAt(var0, var29, var9[var10 + 1], var31);
            if (var40) {
               var38 = 0;
            } else {
               var38 = 1;
               var21 = var19 + pickTurn(var1, var3, var11);
            }
         }

         if (var38 == 1 && Math.abs(wrapAngle(var21 - var19)) < 0.001) {
            var38 = 2;
         }

         var9[var10 + 3] = var19;
         var9[var10 + 4] = var21;
         var9[var10 + 8] = var38;
         double[] var41 = bboxOf(var1);
         var9[var10] = Math.max(var41[0], Math.min(var41[1], var9[var10]));
         var9[var10 + 2] = Math.max(var41[2], Math.min(var41[3], var9[var10 + 2]));
         if (var38 != 0 && var13) {
            NO_ROUTE_TICKS.merge(var1.id, 1L, Long::sum);
         } else {
            NO_ROUTE_TICKS.remove(var1.id);
         }

         double var42 = Math.hypot(var9[var10] - var2.x(), var9[var10 + 2] - var2.z());
         if (var42 > 8.0) {
            var9[var10] += (var2.x() - var9[var10]) * Math.min(1.0, var14 * 2.0);
            var9[var10 + 2] = var9[var10 + 2] + (var2.z() - var9[var10 + 2]) * Math.min(1.0, var14 * 2.0);
            var9[var10 + 4] = var2.yaw();
            var9[var10 + 8] = 0.0;
         }

         return new double[]{var9[var10], var9[var10 + 1], var9[var10 + 2], var9[var10 + 3]};
      } else {
         if (var9[var10 + 5] == 0.0) {
            var9[var10] = var2.x();
            var9[var10 + 1] = var2.y();
            var9[var10 + 2] = var2.z();
            var9[var10 + 3] = var2.yaw();
            var9[var10 + 4] = var2.yaw();
            var9[var10 + 6] = var2.x();
            var9[var10 + 7] = var2.z();
            var9[var10 + 8] = 0.0;
            var9[var10 + 5] = var11;
         }

         return new double[]{var9[var10], var9[var10 + 1], var9[var10 + 2], var9[var10 + 3]};
      }
   }

   private static double[] bboxOf(Emitter var0) {
      double[] var1 = BBOX.get(var0.id);
      if (var1 != null && var1[4] == var0.count) {
         return var1;
      } else {
         double var2 = Math.min(var0.a[0], var0.b[0]);
         double var4 = Math.max(var0.a[0], var0.b[0]);
         double var6 = Math.min(var0.a[2], var0.b[2]);
         double var8 = Math.max(var0.a[2], var0.b[2]);
         if (var0.path != null) {
            for (double[] var11 : var0.path) {
               var2 = Math.min(var2, var11[0]);
               var4 = Math.max(var4, var11[0]);
               var6 = Math.min(var6, var11[2]);
               var8 = Math.max(var8, var11[2]);
            }
         }

         double var13 = 0.45 + Math.max(0.0, var0.width) * 0.5;
         var1 = new double[]{var2 - var13, var4 + var13, var6 - var13, var8 + var13, var0.count};
         BBOX.put(var0.id, var1);
         return var1;
      }
   }

   public static String noRouteName() {
      for (Entry var1 : NO_ROUTE_TICKS.entrySet()) {
         if (var1.getValue() != null && (Long)var1.getValue() > 60L) {
            return (String)var1.getKey();
         }
      }

      return null;
   }

   private static double[] funnelStep(Minecraft var0, Emitter var1, Ghost var2, int var3, int var4, double var5, double var7, double var9) {
      double[] var11 = NAV.get(var1.id);
      if (var11 == null || var11.length < var4 * 4) {
         var11 = new double[Math.max(4, var4 * 4)];
         NAV.put(var1.id, var11);
      }

      int var12 = var3 * 4;
      if (var11[var12 + 3] == 0.0) {
         var11[var12] = var5;
         var11[var12 + 1] = var7;
         var11[var12 + 2] = var9;
         var11[var12 + 3] = 1.0;
      }

      long var13 = var0.level == null ? 0L : var0.level.getGameTime();
      if (var11[var12 + 3] != var13) {
         var11[var12 + 3] = var13;
         double var15 = var2.x();
         double var17 = var2.z();
         double var19 = var15 - var11[var12];
         double var21 = var17 - var11[var12 + 2];
         double var23 = Math.hypot(var19, var21);
         if (var23 < 0.05) {
            var11[var12] = var15;
            var11[var12 + 2] = var17;
         } else {
            double var25 = var19 / var23;
            double var27 = var21 / var23;
            double var29 = Math.min(0.5, var23);
            double var31 = Double.NEGATIVE_INFINITY;
            double var33 = var11[var12];
            double var35 = var11[var12 + 2];
            boolean var37 = false;

            for (int var38 = 0; var38 < 8; var38++) {
               double var39 = var38 * Math.PI / 4.0;
               double var41 = Math.cos(var39);
               double var43 = Math.sin(var39);
               double var45 = var11[var12] + var41 * var29;
               double var47 = var11[var12 + 2] + var43 * var29;
               if (passable(var0, var45, var11[var12 + 1], var47)) {
                  double var49 = var41 * var25 + var43 * var27 - Math.hypot(var45 - var15, var47 - var17) * 0.02;
                  if (var49 > var31) {
                     var31 = var49;
                     var33 = var45;
                     var35 = var47;
                     var37 = true;
                  }
               }
            }

            if (var37) {
               var11[var12] = var33;
               var11[var12 + 2] = var35;
            }
         }

         double var52 = groundYAt(var0, var11[var12], var11[var12 + 2], var11[var12 + 1]);
         double var53 = var52 - var11[var12 + 1];
         if (Math.abs(var53) <= 1.0) {
            var11[var12 + 1] = var11[var12 + 1] + var53 * 0.4;
         } else if (var53 < -1.0) {
            var11[var12 + 1] = var11[var12 + 1] + var53 * 0.4;
         }
      }

      double[] var51 = bboxOf(var1);
      var11[var12] = Math.max(var51[0], Math.min(var51[1], var11[var12]));
      var11[var12 + 2] = Math.max(var51[2], Math.min(var51[3], var11[var12 + 2]));
      return new double[]{var11[var12], var11[var12 + 1], var11[var12 + 2], var2.yaw()};
   }

   private static boolean passable(Minecraft var0, double var1, double var3, double var5) {
      ClientLevel var7 = var0.level;
      if (var7 == null) {
         return true;
      } else {
         BlockPos var8 = BlockPos.containing(var1, var3 + 0.05, var5);
         BlockPos var9 = var8.above();
         if (!var7.getBlockState(var8).getCollisionShape(var7, var8).isEmpty()) {
            return false;
         } else if (!var7.getBlockState(var9).getCollisionShape(var7, var9).isEmpty()) {
            return false;
         } else {
            BlockPos var10 = var8.below();
            if (!var7.getBlockState(var10).getCollisionShape(var7, var10).isEmpty()) {
               return true;
            } else {
               BlockPos var11 = var10.below();
               return !var7.getBlockState(var11).getCollisionShape(var7, var11).isEmpty();
            }
         }
      }
   }

   private static double[] pathStep(Minecraft var0, Emitter var1, Ghost var2, int var3, int var4, double var5, double var7, double var9) {
      double[] var11 = HIST_XZ.get(var1.id);
      if (var11 == null || var11.length < var4 * 48 * 2) {
         var11 = new double[Math.max(2, var4 * 48 * 2)];
         HIST_XZ.put(var1.id, var11);
      }

      double[] var12 = HIST_ST.get(var1.id);
      if (var12 == null || var12.length < var4 * 4) {
         var12 = new double[Math.max(4, var4 * 4)];
         HIST_ST.put(var1.id, var12);
      }

      int var13 = var3 * 4;
      int var14 = (int)var12[var13];
      int var15 = (int)var12[var13 + 1];
      boolean var16 = var12[var13 + 2] > 0.5;
      int var17 = var3 * 48 * 2;
      int var18 = var14 % 48;
      double var19 = var2.x() - var5;
      double var21 = var2.z() - var9;
      double var23 = Math.hypot(var19, var21);
      double var25 = var23 > 1.0E-4 ? var19 / var23 : 0.0;
      double var27 = var23 > 1.0E-4 ? var21 / var23 : 1.0;
      double var29 = Math.min(0.5, var23);
      double var31 = var5;
      double var33 = var9;
      if (!var16) {
         boolean var35 = var23 > 0.01 && !walkable(var0, var5, var7, var9, var25, var27, var29);
         if (!var35) {
            if (var23 > 0.01) {
               var31 = var5 + var25 * var29;
               var33 = var9 + var27 * var29;
            }

            var11[var17 + var18 * 2] = var31;
            var11[var17 + var18 * 2 + 1] = var33;
            var14 = (var14 + 1) % 48;
            var15 = var14;
         } else {
            var16 = true;
            if (var14 <= 0) {
               var12[var13] = var14;
               var12[var13 + 1] = var15;
               var12[var13 + 2] = 1.0;
               return new double[]{var5, var7, var9, var2.yaw()};
            }

            var15 = (var14 - 1 + 48) % 48;
         }
      }

      if (var16) {
         int var48 = ((var15 - 1) % 48 + 48) % 48;
         double var36 = var11[var17 + var48 * 2];
         double var38 = var11[var17 + var48 * 2 + 1];
         double var40 = Math.hypot(var36 - var5, var38 - var9);
         if (var40 > 0.05) {
            var31 = var5 + (var36 - var5) / var40 * Math.min(0.5, var40);
            var33 = var9 + (var38 - var9) / var40 * Math.min(0.5, var40);
         } else {
            var15 = (var15 - 1 + 48) % 48;
         }

         if (walkable(var0, var5, var7, var9, var25, var27, var29)) {
            var16 = false;
            var15 = var14;
         }
      }

      var12[var13] = var14;
      var12[var13 + 1] = var15;
      var12[var13 + 2] = var16 ? 1.0 : 0.0;
      double var49 = groundYAt(var0, var31, var33, var7);
      double var37 = var49 - var7 <= 1.5 ? smoothY(var7, var49, 0.05) : var7;
      double[] var39 = bboxOf(var1);
      var31 = Math.max(var39[0], Math.min(var39[1], var31));
      var33 = Math.max(var39[2], Math.min(var39[3], var33));
      float var50 = (float)var12[var13 + 3];
      if (var50 == 0.0F) {
         var50 = var2.yaw();
      }

      float var41 = var50;
      if (Math.hypot(var31 - var5, var33 - var9) > 1.0E-4) {
         var41 = (float)Math.atan2(var31 - var5, var33 - var9);
      }

      double var42 = wrapAngle(var41 - var50);
      double var44 = Math.toRadians(300.0) * 0.05;
      if (Math.abs(var42) > Math.toRadians(35.0)) {
         var31 = var5;
         var33 = var9;
         var50 += (float)Math.signum(var42) * (float)Math.min(Math.abs(var42), var44);
      } else {
         var50 += (float)Math.max(-var44, Math.min(var44, var42));
      }

      var12[var13 + 3] = var50;
      return new double[]{var31, var37, var33, var50};
   }

   private static boolean walkable(Minecraft var0, double var1, double var3, double var5, double var7, double var9, double var11) {
      if (var11 <= 1.0E-4) {
         return true;
      } else {
         for (double var13 = 0.25; var13 <= var11 + 1.0E-6; var13 += 0.25) {
            if (!clear2(var0, var1 + var7 * var13, var3, var5 + var9 * var13)) {
               return false;
            }
         }

         return clear2(var0, var1 + var7 * var11, var3, var5 + var9 * var11);
      }
   }

   private static double smoothY(double var0, double var2, double var4) {
      if (!(var4 > 0.0)) {
         var4 = 0.05;
      }

      double var6 = var2 - var0;
      if (Math.abs(var6) < 1.0E-4) {
         return var2;
      } else {
         double var8 = var6 * Math.min(1.0, var4 * 8.0);
         double var10 = (var6 > 0.0 ? 2.5 : 6.0) * var4;
         var8 = Math.max(-var10, Math.min(var10, var8));
         return var0 + var8;
      }
   }

   private static String groundBlockId(Minecraft var0, double var1, double var3, double var5) {
      if (var0.level == null) {
         return null;
      } else {
         BlockPos var7 = BlockPos.containing(var1, var3 - 0.2, var5);
         long var8 = var7.asLong();
         String var10 = GROUND_ID_CACHE.get(var8);
         if (var10 != null) {
            return var10;
         } else {
            BlockState var11 = var0.level.getBlockState(var7);
            String var12 = BuiltInRegistries.BLOCK.getKey(var11.getBlock()).toString();
            GROUND_ID_CACHE.put(var8, var12);
            return var12;
         }
      }
   }

   private static boolean clear2(Minecraft var0, double var1, double var3, double var5) {
      ClientLevel var7 = var0.level;
      if (var7 == null) {
         return true;
      } else {
         BlockPos var8 = BlockPos.containing(var1, var3 + 0.1, var5);
         BlockPos var9 = var8.above();
         return var7.getBlockState(var8).getCollisionShape(var7, var8).isEmpty() && var7.getBlockState(var9).getCollisionShape(var7, var9).isEmpty();
      }
   }

   private static double[] followStep(Minecraft var0, Emitter var1, Ghost var2, int var3, int var4, double var5, double var7, double var9) {
      double[] var11 = NAV.get(var1.id);
      if (var11 == null || var11.length < var4 * 4) {
         var11 = new double[Math.max(4, var4 * 4)];
         NAV.put(var1.id, var11);
      }

      int var12 = var3 * 4;
      if (var11[var12 + 3] == 0.0) {
         var11[var12] = var5;
         var11[var12 + 1] = var7;
         var11[var12 + 2] = var9;
         var11[var12 + 3] = 1.0;
      }

      var11[var12] = var5;
      var11[var12 + 2] = var9;
      if (var1.ground) {
         double var13 = groundYAt(var0, var5, var9, var7);
         var11[var12 + 1] = var11[var12 + 1] + (var13 - var11[var12 + 1]) * 0.35;
         if (Math.abs(var13 - var11[var12 + 1]) > 4.0) {
            var11[var12 + 1] = var13;
         }
      } else {
         var11[var12 + 1] = var7;
      }

      double[] var15 = bboxOf(var1);
      var11[var12] = Math.max(var15[0], Math.min(var15[1], var11[var12]));
      var11[var12 + 2] = Math.max(var15[2], Math.min(var15[3], var11[var12 + 2]));
      return new double[]{var11[var12], var11[var12 + 1], var11[var12 + 2], var2.yaw()};
   }

   private static double pickTurn(Emitter var0, int var1, long var2) {
      long var4 = mix(var0.id.hashCode() * 31L + var1 * 7919L + var2 / 20L * 104729L);

      return switch (Math.floorMod(var4, 3)) {
         case 0 -> Math.PI / 2;
         case 1 -> -Math.PI / 2;
         default -> Math.PI;
      };
   }

   private static double wrapAngle(double var0) {
      double var2 = Math.PI * 2;
      var0 %= var2;
      if (var0 > Math.PI) {
         var0 -= var2;
      }

      if (var0 < -Math.PI) {
         var0 += var2;
      }

      return var0;
   }

   private static long mix(long var0) {
      var0 = (var0 ^ var0 >>> 33) * -49064778989728563L;
      var0 = (var0 ^ var0 >>> 33) * -4265267296055464877L;
      return var0 ^ var0 >>> 33;
   }

   private static void depenetrate(Minecraft var0, double[] var1, double var2) {
      double var4 = 0.92;
      int var6 = (int)Math.floor(var1[0]);
      int var7 = (int)Math.floor(var1[1]);
      int var8 = 0;

      for (int var9 = 0; var9 < 3; var9++) {
         int var10 = (int)Math.floor(var2 + 0.1 + var9 * 0.85);

         for (int var11 = -1; var11 <= 1; var11++) {
            for (int var12 = -1; var12 <= 1; var12++) {
               BlockPos var13 = new BlockPos(var6 + var11, var10, var7 + var12);
               BlockState var14 = var0.level.getBlockState(var13);
               if (!var14.isAir() && var14.blocksMotion()) {
                  double var15 = var1[0] - (var13.getX() + 0.5);
                  double var17 = var1[1] - (var13.getZ() + 0.5);
                  double var19 = var4 - Math.abs(var15);
                  double var21 = var4 - Math.abs(var17);
                  if (!(var19 <= 0.0) && !(var21 <= 0.0)) {
                     if (var19 < var21) {
                        var1[0] += (var15 >= 0.0 ? 1.0 : -1.0) * var19;
                     } else {
                        var1[1] += (var17 >= 0.0 ? 1.0 : -1.0) * var21;
                     }

                     var8++;
                  }
               }
            }
         }
      }

      lastPushed = var8;
   }

   private static Entity mobFor(String var0, int var1, String var2) {
      return mobFor(var0, var1, var2, "");
   }

   private static Entity mobFor(String var0, int var1, String var2, String var3) {
      return YsmClientModels.instance(var0, var1, var2, var3);
   }

   private static MobWeight pickMobEntry(Emitter var0, int var1) {
      return CrowdRoster.pick(var0, var1);
   }

   private static String pickMobId(Emitter var0, int var1) {
      if (var0.mobs != null && !var0.mobs.isEmpty()) {
         double var2 = 0.0;

         for (MobWeight var5 : var0.mobs) {
            if (var5.weight > 0.0) {
               var2 += var5.weight;
            }
         }

         if (var2 <= 0.0) {
            return null;
         } else {
            double var11 = unit(var0.id.hashCode() * 31L + var1) * var2;
            double var6 = 0.0;
            String var8 = null;

            for (MobWeight var10 : var0.mobs) {
               if (!(var10.weight <= 0.0)) {
                  var6 += var10.weight;
                  var8 = var10.id;
                  if (var11 <= var6) {
                     return var10.id;
                  }
               }
            }

            return var8;
         }
      } else {
         return null;
      }
   }

   private static double[] slowState(String var0, int var1) {
      double[] var2 = SLOW.get(var0);
      if (var2 == null || var2.length != var1) {
         var2 = new double[var1];
         SLOW.put(var0, var2);
      }

      return var2;
   }

   private static double[] playerPushState(String var0, int var1) {
      double[] var2 = PLAYER_PUSH.get(var0);
      if (var2 == null || var2.length != var1 * 2) {
         var2 = new double[var1 * 2];
         PLAYER_PUSH.put(var0, var2);
      }

      return var2;
   }

   private static double[] pushState(String var0, int var1) {
      double[] var2 = PUSH_STATE.get(var0);
      if (var2 == null || var2.length != var1 * 2) {
         var2 = new double[var1 * 2];
         PUSH_STATE.put(var0, var2);
      }

      return var2;
   }

   private static double[] groundState(String var0, int var1) {
      double[] var2 = GROUND.get(var0);
      if (var2 == null || var2.length != var1) {
         var2 = new double[var1];
         Arrays.fill(var2, Double.NaN);
         GROUND.put(var0, var2);
      }

      return var2;
   }

   private static double groundYAt(Minecraft var0, double var1, double var3, double var5) {
      int var7 = (int)Math.floor(var1);
      int var8 = (int)Math.floor(var3);
      long var9 = var7 * 73856093L ^ var8 * 19349663L ^ (long)Math.floor(var5) * 83492791L;
      Double var11 = GROUND_CACHE.get(var9);
      if (var11 != null) {
         return var11;
      } else {
         double var12 = var5;
         int var14 = (int)Math.floor(var5 + 1.5);
         int var15 = Math.max(var0.level.getMinBuildHeight(), (int)Math.floor(var5 - 24.0));

         for (int var16 = var14; var16 >= var15; var16--) {
            BlockPos var17 = new BlockPos(var7, var16, var8);
            BlockState var18 = var0.level.getBlockState(var17);
            if (!var18.isAir()) {
               VoxelShape var19 = var18.getCollisionShape(var0.level, var17);
               if (!var19.isEmpty()) {
                  var12 = var16 + var19.max(Axis.Y);
                  break;
               }
            }
         }

         GROUND_CACHE.put(var9, var12);
         return var12;
      }
   }

   private static void computePush(List<Ghost> var0, double var1, double[] var3, double[] var4) {
      CrowdNavigation.separate(var0, var1, var3, var4);
   }

   public static PlayerModel casterModel(boolean var0) {
      return var0 ? slim : wide;
   }

   public static RenderType casterType(boolean var0, boolean var1) {
      if (var0) {
         return RT_WHITE;
      } else {
         return var1 ? RT_SLIM : RT_WIDE;
      }
   }

   public static void clearRuntime() {
      CUTOUT.clear();
      SAMPLE.clear();
      GROUND.clear();
      GROUND_CACHE.clear();
      PUSH_STATE.clear();
      NAV.clear();
      FUNNEL_MOVED.clear();
      FUNNEL_STUCK.clear();
      BBOX.clear();
      NO_ROUTE_TICKS.clear();
      HIST_XZ.clear();
      HIST_ST.clear();
      GROUND_ID_CACHE.clear();
      MOB_INSTANCES.clear();
      SLOW.clear();
      PLAYER_PUSH.clear();
      wide = null;
      slim = null;
      lastDrawn = 0;
      lastPushed = 0;
   }
}
