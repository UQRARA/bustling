package dev.bustling;
import net.minecraftforge.event.TickEvent;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Matrix4f;

final class JurisdictionClient {
   private static final ResourceLocation FORCEFIELD_TEXTURE = Compat1201.mcRl("textures/misc/forcefield.png");
   private static String currentDimension = "";
   private static String currentJurisdictionId;
   private static String currentLeaveText = "";
   private static int currentDistrictColor = 5089023;
   private static String bannerText = "";
   private static int bannerColor = 5089023;
   private static long bannerStartMs;
   private static long bannerUntilMs;
   private static float wallPhaseAlpha = 0.0F;
   private static long lastWallFrameNs = 0L;

   private JurisdictionClient() {
   }

   static void clear() {
      currentDimension = "";
      currentJurisdictionId = null;
      currentLeaveText = "";
      currentDistrictColor = 5089023;
      bannerText = "";
      bannerStartMs = 0L;
      bannerUntilMs = 0L;
      wallPhaseAlpha = 0.0F;
      lastWallFrameNs = 0L;
   }

   private static void showBanner(String var0, int var1) {
      if (var0 != null && !var0.isEmpty()) {
         bannerText = var0;
         bannerColor = var1;
         bannerStartMs = System.currentTimeMillis();
         bannerUntilMs = bannerStartMs + 3800L;
      }
   }

   static void tick(TickEvent.ClientTickEvent var0) {
        if (var0.phase != TickEvent.Phase.END) return;
      Minecraft var1 = Minecraft.getInstance();
      if (var1.level != null && var1.player != null) {
         String var2 = var1.level.dimension().location().toString();
         if (!var2.equals(currentDimension)) {
            currentDimension = var2;
            currentJurisdictionId = null;
            currentLeaveText = "";
         }

         CrowdData.Emitter var3 = JurisdictionZones.findAt(CrowdData.EMITTERS, var2, var1.player.getX(), var1.player.getZ());
         String var4 = var3 == null ? null : var3.id;
         if (!Objects.equals(var4, currentJurisdictionId)) {
            if (var4 != null) {
               String var5 = JurisdictionZones.prompt(var3);
               if (!var5.isEmpty()) {
                  showBanner(var5, JurisdictionZones.color(var3));
               } else if (currentJurisdictionId != null && !currentLeaveText.isEmpty()) {
                  showBanner(currentLeaveText, currentDistrictColor);
               }
            } else if (currentJurisdictionId != null && !currentLeaveText.isEmpty()) {
               showBanner(currentLeaveText, currentDistrictColor);
            }
         }

         currentJurisdictionId = var4;
         if (var3 != null) {
            currentLeaveText = JurisdictionZones.leavePrompt(var3);
            currentDistrictColor = JurisdictionZones.color(var3);
         } else {
            currentLeaveText = "";
         }
      } else {
         currentJurisdictionId = null;
         currentLeaveText = "";
      }
   }

   static String currentSubZoneName(List<CrowdData.Emitter> var0, CrowdData.Emitter var1, double var2, double var4, double var6) {
      if (var0 != null && var1 != null) {
         List<CrowdData.Emitter> var8 = JurisdictionZones.governedLayouts(var0, var1);

         for (CrowdData.Emitter var10 : var8) {
            if (var10.enabled && var10.isLine()) {
               double var11 = Math.max(0.5, var10.width) * 0.5 + 0.5;
               LayoutSegments.Hit var13 = LayoutSegments.nearest(var10, var2, var6, var4 - 3.5, var4 + 3.5);
               if (var13 != null && var13.distanceSquared() <= var11 * var11) {
                  return Texts.tr("jurisdiction.hud_zone_path");
               }
            }
         }

         for (CrowdData.Emitter var19 : var8) {
            if (var19.enabled && !var19.isLine() && !DiffuserData.isDiffuser(var19) && CrowdBounds.inside(var19, var2, var6, 0.0)) {
               return Texts.tr("jurisdiction.hud_zone_area");
            }
         }

         for (CrowdData.Emitter var20 : var8) {
            if (var20.enabled && DiffuserData.isDiffuser(var20) && var20.a != null) {
               double var21 = var20.diffuserRadius;
               double var22 = var2 - var20.a[0];
               double var15 = var6 - var20.a[2];
               if (var22 * var22 + var15 * var15 <= var21 * var21) {
                  return Texts.tr("jurisdiction.hud_zone_diffuser");
               }
            }
         }

         return Texts.tr("jurisdiction.hud_zone_public");
      } else {
         return "";
      }
   }

   private static int countAliveInRange(CrowdData.Emitter var0, int var1, int var2) {
      if (var0 != null && var2 > var1) {
         if (!WorldSystem.ragdollCombat) {
            return var2 - var1;
         } else {
            int var3 = 0;

            for (int var4 = var1; var4 < var2; var4++) {
               if (!CrowdRagdolls.isRagdolled(var0, var4)) {
                  var3++;
               }
            }

            return var3;
         }
      } else {
         return 0;
      }
   }

   static int[] armedForceCounts(List<CrowdData.Emitter> var0, CrowdData.Emitter var1) {
      if (var0 != null && JurisdictionZones.isJurisdiction(var1)) {
         int var2 = 0;
         int var3 = 0;

         for (CrowdData.Emitter var5 : JurisdictionZones.armedSpawnPoints(var0, var1)) {
            if (var5.enabled) {
               int var6 = CrowdRoster.requested(var5);
               if (var6 > 0) {
                  int var7 = WorldSystem.enabled ? Math.min(var6, WorldSystem.count(var5)) : var6;
                  var3 += var6;
                  var2 += countAliveInRange(var5, 0, var7);
               }
            }
         }

         for (CrowdData.Emitter var15 : JurisdictionZones.governedLayouts(var0, var1)) {
            if (var15.enabled && !DiffuserData.isDiffuser(var15)) {
               int var16 = WorldSystem.enabled ? WorldSystem.count(var15) : CrowdRoster.requested(var15);

               for (CrowdRoster.TeamRange var8 : CrowdRoster.teams(var15)) {
                  CrowdTeams.Team var9 = var8.team();
                  if (var9 != null) {
                     boolean var10 = false;
                     if (var9.byObject() && var9.roles() != null) {
                        for (CrowdTeams.CombatRole var12 : var9.roles()) {
                           if (var12 == CrowdTeams.CombatRole.RANGED || var12 == CrowdTeams.CombatRole.MELEE) {
                              var10 = true;
                              break;
                           }
                        }
                     }

                     boolean var18 = var9.mode() != CrowdTeams.Mode.WANDER || var9.hasAnyEquipment() || var10;
                     if (var18) {
                        int var19 = Math.max(0, var8.end() - var8.first());
                        var3 += var19;
                        int var13 = Math.min(var16, var8.end());
                        if (var13 > var8.first()) {
                           var2 += countAliveInRange(var15, var8.first(), var13);
                        }
                     }
                  }
               }
            }
         }

         return new int[]{var2, var3};
      } else {
         return new int[]{0, 0};
      }
   }

   static int[] totalPopulationCounts(List<CrowdData.Emitter> var0, CrowdData.Emitter var1) {
      if (var0 != null && JurisdictionZones.isJurisdiction(var1)) {
         int var2 = 0;
         int var3 = 0;

         for (CrowdData.Emitter var5 : JurisdictionZones.governedLayouts(var0, var1)) {
            if (var5.enabled) {
               int var6 = CrowdRoster.requested(var5);
               if (var6 > 0) {
                  int var7 = WorldSystem.enabled ? Math.min(var6, WorldSystem.count(var5)) : var6;
                  var3 += var6;
                  var2 += countAliveInRange(var5, 0, var7);
               }
            }
         }

         for (CrowdData.Emitter var10 : JurisdictionZones.freeSpawnPoints(var0, var1)) {
            if (var10.enabled) {
               int var12 = CrowdRoster.requested(var10);
               if (var12 > 0) {
                  int var14 = WorldSystem.enabled ? Math.min(var12, WorldSystem.count(var10)) : var12;
                  var3 += var12;
                  var2 += countAliveInRange(var10, 0, var14);
               }
            }
         }

         for (CrowdData.Emitter var11 : JurisdictionZones.armedSpawnPoints(var0, var1)) {
            if (var11.enabled) {
               int var13 = CrowdRoster.requested(var11);
               if (var13 > 0) {
                  int var15 = WorldSystem.enabled ? Math.min(var13, WorldSystem.count(var11)) : var13;
                  var3 += var13;
                  var2 += countAliveInRange(var11, 0, var15);
               }
            }
         }

         return new int[]{var2, var3};
      } else {
         return new int[]{0, 0};
      }
   }

   static void renderInfoBox(GuiGraphics var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.level != null && var1.player != null && !var1.options.hideGui) {
         String var2 = var1.level.dimension().location().toString();
         CrowdData.Emitter var3 = JurisdictionZones.findAt(CrowdData.EMITTERS, var2, var1.player.getX(), var1.player.getZ());
         if (var3 != null && JurisdictionZones.showInfoHud(var3)) {
            Font var4 = var1.font;
            String var5 = JurisdictionZones.prompt(var3);
            if (var5.isEmpty()) {
               var5 = Texts.tr("jurisdiction.hud_default_name");
            }

            String var6 = "jurisdiction:" + var2 + ":" + var3.id;
            WantedTracker.ScopeStatus var7 = WantedTracker.CLIENT.scopeStatus(var6, CrowdNavigation.currentSimulationTick());
            double var8 = Compat1201.clamp(var7.progress(), 0.0, 1.0);
            boolean var10 = var8 > 0.001;
            String var11 = Texts.tr("jurisdiction.hud_aggro_short");
            String var12 = (int)Math.round(var8 * 100.0) + "%";
            int[] var13 = totalPopulationCounts(CrowdData.EMITTERS, var3);
            int var14 = var13[0];
            int var15 = var13[1];
            double var16 = var15 > 0 ? Compat1201.clamp((double)var14 / var15, 0.0, 1.0) : 0.0;
            String var18 = Texts.tr("jurisdiction.hud_pop_short");
            String var19 = var15 > 0 ? var14 + "/" + var15 : "0";
            int[] var20 = armedForceCounts(CrowdData.EMITTERS, var3);
            int var21 = var20[0];
            int var22 = var20[1];
            double var23 = var22 > 0 ? Compat1201.clamp((double)var21 / var22, 0.0, 1.0) : 0.0;
            String var25 = Texts.tr("jurisdiction.hud_armed_short");
            String var26 = var22 > 0 ? var21 + "/" + var22 : "0";
            int var27 = Math.max(var4.width(var18), var4.width(var25));
            int var28 = Math.max(var4.width(var19), var4.width(var26));
            if (var10) {
               var27 = Math.max(var27, var4.width(var11));
               var28 = Math.max(var28, var4.width(var12));
            }

            byte var29 = 62;
            int var30 = Math.max(126, Math.min(176, 7 + var27 + 5 + var29 + 5 + var28 + 6));
            int var31 = var10 ? 51 : 40;
            int var32 = var0.guiWidth() - var30 - 8;
            int var33 = (var0.guiHeight() - var31) / 2;
            int var34 = JurisdictionZones.color(var3) & 16777215;
            var0.fill(var32 - 1, var33 - 1, var32 + var30 + 1, var33 + var31 + 1, -1725548726);
            var0.fill(var32, var33, var32 + var30, var33 + var31, -938534877);
            var0.fill(var32, var33, var32 + 2, var33 + var31, 0xFF000000 | var34);
            var0.fill(var32 + 2, var33 + 14, var32 + var30 - 4, var33 + 15, 1140850688 | var34);
            var0.drawString(var4, UiKit.ellipsis(var4, var5, var30 - 12), var32 + 7, var33 + 4, -460036, false);
            int var35 = var32 + 7 + var27 + 5;
            int var36 = Math.max(32, var30 - (var35 - var32) - var28 - 10);
            int var37 = var33 + 18;
            if (var10) {
               var0.drawString(var4, var11, var32 + 7, var37, -219739, false);
               int var38 = var37 + 2;
               var0.fill(var35, var38, var35 + var36, var38 + 5, -13954023);
               int var39 = (int)Math.round(var36 * var8);
               if (var39 > 0) {
                  int var40 = var7.draining() ? -770210 : -1096636;
                  var0.fill(var35, var38, var35 + var39, var38 + 5, var40);
                  var0.fill(var35, var38, var35 + var39, var38 + 1, -219739);
               }

               var0.drawString(var4, var12, var32 + var30 - 6 - var4.width(var12), var37, -154449, false);
               var37 += 11;
            }

            var0.drawString(var4, var18, var32 + 7, var37, -8530948, false);
            int var43 = var37 + 2;
            var0.fill(var35, var43, var35 + var36, var43 + 5, -15718858);
            int var44 = (int)Math.round(var36 * var16);
            if (var44 > 0) {
               var0.fill(var35, var43, var35 + var44, var43 + 5, -13058568);
               var0.fill(var35, var43, var35 + var44, var43 + 1, -4528387);
            }

            var0.drawString(var4, var19, var32 + var30 - 6 - var4.width(var19), var37, var15 > 0 ? -4528387 : -7035976, false);
            var37 += 11;
            var0.drawString(var4, var25, var32 + 7, var37, -2575106, false);
            int var45 = var37 + 2;
            var0.fill(var35, var45, var35 + var36, var45 + 5, -14478032);
            int var41 = (int)Math.round(var36 * var23);
            if (var41 > 0) {
               var0.fill(var35, var45, var35 + var41, var45 + 5, -5745161);
               var0.fill(var35, var45, var35 + var41, var45 + 1, -2575106);
            }

            var0.drawString(var4, var26, var32 + var30 - 6 - var4.width(var26), var37, var22 > 0 ? -1452545 : -7035976, false);
         }
      }
   }

   static void renderBanner(GuiGraphics var0) {
      if (bannerText != null && !bannerText.isEmpty()) {
         long var1 = System.currentTimeMillis();
         if (var1 >= bannerUntilMs) {
            bannerText = "";
         } else {
            long var4 = var1 - bannerStartMs;
            long var6 = bannerUntilMs - var1;
            float var3;
            if (var4 < 260L) {
               var3 = (float)var4 / 260.0F;
            } else if (var6 < 750L) {
               var3 = (float)var6 / 750.0F;
            } else {
               var3 = 1.0F;
            }

            var3 = Compat1201.clamp(var3, 0.0F, 1.0F);
            if (!(var3 <= 0.02F)) {
               Minecraft var8 = Minecraft.getInstance();
               Font var9 = var8.font;
               int var10 = var9.width(bannerText);
               byte var11 = 12;
               byte var12 = 18;
               int var13 = var10 + var11 * 2;
               int var14 = (var0.guiWidth() - var13) / 2;
               byte var15 = 22;
               int var16 = (int)(145.0F * var3);
               int var17 = (int)(220.0F * var3);
               int var18 = (int)(255.0F * var3);
               int var19 = bannerColor & 16777215;
               var0.fill(var14, var15, var14 + var13, var15 + var12, var16 << 24 | 922912);
               var0.fill(var14, var15, var14 + 2, var15 + var12, var17 << 24 | var19);
               var0.fill(var14 + var13 - 2, var15, var14 + var13, var15 + var12, var17 << 24 | var19);
               var0.fill(var14, var15 + var12 - 1, var14 + var13, var15 + var12, (int)(120.0F * var3) << 24 | var19);
               var0.drawString(var9, bannerText, var14 + var11, var15 + 5, var18 << 24 | 16317180, true);
            }
         }
      }
   }

   static void draw(RenderLevelStageEvent var0) {
      if (var0.getStage() == Stage.AFTER_TRANSLUCENT_BLOCKS && RenderPolicy.allowToolRender()) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != null && var1.player != null) {
            boolean var2 = ToolItems.isDistrict(var1.player.getMainHandItem()) || ToolItems.isDistrict(var1.player.getOffhandItem());
            boolean var3 = var2 || ToolAim.holdingTool();
            long var4 = System.nanoTime();
            float var6 = lastWallFrameNs == 0L ? 0.016F : Compat1201.clamp((float)(var4 - lastWallFrameNs) / 1.0E9F, 0.001F, 0.1F);
            lastWallFrameNs = var4;
            float var7 = var2 ? 1.0F : (var3 ? 0.72F : 0.0F);
            if (wallPhaseAlpha < var7) {
               wallPhaseAlpha = Math.min(var7, wallPhaseAlpha + var6 / 0.45F);
            } else if (wallPhaseAlpha > var7) {
               wallPhaseAlpha = Math.max(var7, wallPhaseAlpha - var6 / 0.9F);
            }

            if (!(wallPhaseAlpha <= 0.008F)) {
               String var8 = var1.level.dimension().location().toString();
               ArrayList var9 = new ArrayList();

               for (CrowdData.Emitter var11 : CrowdData.EMITTERS) {
                  if (JurisdictionZones.isJurisdiction(var11)
                     && var11.subLevel == null
                     && LayoutFilter.shows(var11)
                     && var8.equals(var11.dim)
                     && var11.polygon != null
                     && var11.polygon.size() >= 3) {
                     var9.add(var11);
                  }
               }

               if (!var9.isEmpty()) {
                  Vec3 var70 = ToolAim.layoutRay(var1.player, 70.0);
                  CrowdData.Emitter var71 = var70 != null ? JurisdictionZones.findAtAnyEnabled(var9, var8, var70.x, var70.z) : null;
                  if (var71 == null) {
                     Vec3 var12 = var1.player.getEyePosition();
                     Vec3 var13 = var1.player.getLookAngle();
                     var71 = JurisdictionZones.rayHitDistrict(var9, var8, var12.x, var12.y, var12.z, var13.x, var13.y, var13.z, 140.0);
                  }

                  if (var71 == null) {
                     var71 = JurisdictionZones.findAtAnyEnabled(var9, var8, var1.player.getX(), var1.player.getZ());
                  }

                  boolean var72 = var2 && DistrictTool.isDeleting();
                  Vec3 var73 = var0.getCamera().getPosition();
                  PoseStack var14 = var0.getPoseStack();
                  double var15 = var1.level.getMinBuildHeight();
                  double var17 = var1.level.getMaxBuildHeight();
                  double var19 = Compat1201.clamp(var73.y, var15 + 6.0, var17 - 6.0);
                  double[] var21 = new double[]{
                     var15,
                     Compat1201.clamp(var19 - 32.0, var15, var17),
                     Compat1201.clamp(var19 - 10.0, var15, var17),
                     Compat1201.clamp(var19 + 14.0, var15, var17),
                     Compat1201.clamp(var19 + 38.0, var15, var17),
                     var17
                  };
                  float[] var22 = new float[]{0.06F, 0.34F, 0.72F, 0.68F, 0.28F, 0.04F};
                  double var23 = var4 / 1.0E9;
                  float var25 = 1.0F + (float)Math.sin(var23 * 1.5) * 0.14F;
                  float var26 = (float)(var23 * 0.42 % 1.0);
                  float var27 = 0.56F * wallPhaseAlpha * var25;
                  var14.pushPose();
                  var14.translate(-var73.x, -var73.y, -var73.z);
                  Matrix4f var28 = var14.last().pose();
                  RenderSystem.enableBlend();
                  RenderSystem.defaultBlendFunc();
                  RenderSystem.enableDepthTest();
                  RenderSystem.depthMask(false);
                  RenderSystem.disableCull();
                  RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                  RenderSystem.setShaderTexture(0, FORCEFIELD_TEXTURE);

                  try {
                     Tesselator var29 = Tesselator.getInstance();
                     BufferBuilder var30 = var29.getBuilder();
                     var30.begin(Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                     boolean var31 = false;

                     for (CrowdData.Emitter var33 : (List<CrowdData.Emitter>)var9) {
                        List var34 = var33.polygon;
                        boolean var35 = var33 == var71;
                        int var36 = var35 && var72 ? 16478597 : JurisdictionZones.color(var33);
                        float var37 = (var36 >> 16 & 0xFF) / 255.0F;
                        float var38 = (var36 >> 8 & 0xFF) / 255.0F;
                        float var39 = (var36 & 0xFF) / 255.0F;
                        float var40 = (var35 && var2 ? 1.28F : 1.0F) * (var33.enabled ? 1.0F : 0.42F);
                        int var41 = var34.size();
                        double var42 = 0.0;

                        for (int var44 = 0; var44 < var41; var44++) {
                           double[] var45 = (double[])var34.get(var44);
                           double[] var46 = (double[])var34.get((var44 + 1) % var41);
                           float var47 = (float)var45[0];
                           float var48 = (float)var45[2];
                           float var49 = (float)var46[0];
                           float var50 = (float)var46[2];
                           double var51 = Math.hypot(var49 - var47, var50 - var48);
                           if (!(var51 < 0.02)) {
                              float var53 = (float)(var42 * 0.5) - var26;
                              float var54 = (float)((var42 + var51) * 0.5) - var26;
                              var42 += var51;

                              for (int var55 = 0; var55 < var21.length - 1; var55++) {
                                 float var56 = (float)var21[var55];
                                 float var57 = (float)var21[var55 + 1];
                                 if (!(var57 - var56 < 0.05F)) {
                                    float var58 = (float)(var56 * 0.5) + var26;
                                    float var59 = (float)(var57 * 0.5) + var26;
                                    float var60 = Compat1201.clamp(var27 * var22[var55] * var40, 0.0F, 0.85F);
                                    float var61 = Compat1201.clamp(var27 * var22[var55 + 1] * var40, 0.0F, 0.85F);
                                    var30.vertex(var28, var47, var56, var48).uv(var53, var58).color(var37, var38, var39, var60).endVertex();
                                    var30.vertex(var28, var49, var56, var50).uv(var54, var58).color(var37, var38, var39, var60).endVertex();
                                    var30.vertex(var28, var49, var57, var50).uv(var54, var59).color(var37, var38, var39, var61).endVertex();
                                    var30.vertex(var28, var47, var57, var48).uv(var53, var59).color(var37, var38, var39, var61).endVertex();
                                    var31 = true;
                                 }
                              }
                           }
                        }
                     }

                     if (var31) {
                        BufferUploader.drawWithShader(var30.end());
                     }
                  } finally {
                     RenderSystem.enableCull();
                     RenderSystem.depthMask(true);
                     RenderSystem.disableBlend();
                     var14.popPose();
                  }

                  BufferSource var74 = var1.renderBuffers().bufferSource();
                  RenderType var75 = OverlayQuads.layer();
                  VertexConsumer var76 = var74.getBuffer(var75);
                  var14.pushPose();
                  var14.translate(-var73.x, -var73.y, -var73.z);
                  Matrix4f var77 = var14.last().pose();

                  try {
                     for (CrowdData.Emitter var79 : (List<CrowdData.Emitter>)var9) {
                        boolean var80 = var79 == var71;
                        int var81 = var80 && var72 ? 16478597 : JurisdictionZones.color(var79);
                        float var82 = (var81 >> 16 & 0xFF) / 255.0F;
                        float var83 = (var81 >> 8 & 0xFF) / 255.0F;
                        float var84 = (var81 & 0xFF) / 255.0F;
                        float var85 = Compat1201.clamp(0.45F * wallPhaseAlpha * (var79.enabled ? 1.0F : 0.45F), 0.0F, 0.78F);

                        for (double[] var87 : var79.polygon) {
                           SelectionRenderer.thickSeg(
                              var76,
                              var77,
                              var73,
                              new double[]{var87[0], var15, var87[2]},
                              new double[]{var87[0], var17, var87[2]},
                              var82,
                              var83,
                              var84,
                              var85,
                              0.045
                           );
                        }
                     }
                  } finally {
                     var14.popPose();
                     var74.endBatch(var75);
                  }
               }
            }
         }
      }
   }
}
