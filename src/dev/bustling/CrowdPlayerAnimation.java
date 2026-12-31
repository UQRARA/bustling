package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.bustling.CrowdData.Emitter;
import dev.bustling.CrowdNavigation.MotionPose;
import dev.bustling.CrowdNavigation.RenderPoseState;
import dev.bustling.CrowdSampler.Ghost;
import dev.bustling.CrowdTeams.Mount;
import dev.bustling.CrowdUmbrellas.State;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.phys.Vec3;

final class CrowdPlayerAnimation {
   private static final CrowdPlayerAnimation.HeadPose REST = new CrowdPlayerAnimation.HeadPose(0.0F, 0.0F, 0.0F);
   static final RenderPoseState POSE = new RenderPoseState();
   private static final float[] HEAD_OUT = new float[3];

   private CrowdPlayerAnimation() {
   }

   private static float sleepBlend(Emitter var0, Ghost var1, MotionPose var2) {
      return var2 == null ? (var1.move() == -4.0F ? 1 : 0) : var2.sleep;
   }

   static CrowdPlayerAnimation.HeadPose headPose(Emitter var0, Ghost var1) {
      boolean var2 = var0 != null && CrowdRoster.mount(var0, var1.idx()) != null;
      CrowdNavigation.sampleRenderPose(var0, var1.idx(), var1, false, var2, POSE);
      computeHeadPose(var0, var1, var2, POSE, HEAD_OUT);
      return new CrowdPlayerAnimation.HeadPose(HEAD_OUT[0], HEAD_OUT[1], HEAD_OUT[2]);
   }

   private static void computeHeadPose(Emitter var0, Ghost var1, boolean var2, RenderPoseState var3, float[] var4) {
      float var5 = var1.move();
      boolean var6 = var5 == -3.0F;
      MotionPose var7 = var3.transition;
      float var8 = var7 == null ? (var6 ? 1 : 0) : var7.seat;
      float var9 = sleepBlend(var0, var1, var7);
      float var10 = (var7 == null ? (CrowdWater.floating(var5) ? 1 : 0) : var7.water) * (1.0F - var8) * (1.0F - var9);
      float var11 = var7 == null ? 0.0F : var7.turn;
      float var12 = CrowdWater.swimBlend(var5);
      float var13 = smooth(Math.clamp(var5, 0.0F, 1.0F));
      float var14 = smooth(CrowdPace.runBlend(var5));
      float var15 = Math.max(0.0F, 1.0F - var8 - var10 - var9);
      boolean var16 = var3.activeAnim;
      boolean var17 = var3.inFormation;
      boolean var18 = var3.combatAlert;
      boolean var19 = var3.postCombat;
      boolean var20 = var0 != null && CrowdSizes.isSmall(var0, var1.idx());
      boolean var21 = var0 != null && CrowdSizes.isLarge(var0, var1.idx());
      float var22 = var18 && !var19 ? 0.08F : (var19 ? 0.24F : (var17 ? 0.14F : (var20 ? 1.28F : (var21 ? 0.45F : 0.62F))));
      float var23 = var18 && !var19 ? 0.0F : (var19 ? 0.55F : (var2 && var13 < 0.08F ? 0.42F : (var17 ? 0.16F : (var20 ? 1.38F : (var21 ? 0.42F : 0.58F)))));
      double var24 = var16 ? CrowdNavigation.animationTime() : 0.0;
      double var26 = var1.idx() * 2.3999632297;
      float var28 = var1.gait() * (var20 ? 1.24F : (var21 ? 0.68F : 1.0F));
      float var29 = (float)Math.sin(var28);
      float var30 = (float)Math.cos(var28 * 2.0);
      float var31 = var16 ? (float)Math.sin(var26 + var24 * (var20 ? 2.55 : (var21 ? 1.05 : 1.75))) : 0.0F;
      float var32 = var16 ? (float)Math.sin(var24 * (var20 ? 1.48 : (var21 ? 0.5 : 0.85)) + var26 * 1.3) : 0.0F;
      float var33 = var31 * ((var20 ? 0.078F : (var21 ? 0.04F : 0.048F)) * var22);
      float var34 = var30 * (var20 ? 0.068F : (var21 ? 0.032F : 0.042F)) * var13 * (1.0F + 0.35F * var14);
      float var35 = (var33 * (1.0F - var13) + var34 - 0.045F * var14) * (var15 + var8 * 0.6F) - 0.22F * var12 * var10 - 0.08F * var9;
      float var36 = var16
         ? (
               (float)Math.sin(var24 * (var20 ? 1.32 : (var21 ? 0.48 : 0.82)) + var26) * 0.2F
                  + (float)Math.sin(var24 * (var20 ? 0.58 : (var21 ? 0.2 : 0.32)) + var26 * 1.9) * 0.14F
            )
            * var23
            * (1.0F - var13)
         : 0.0F;
      float var37 = var16 && !var18
         ? (
               (float)Math.sin(var24 * (var20 ? 1.68 : (var21 ? 0.62 : 1.05)) + var26) * 0.11F
                  + (float)Math.sin(var24 * (var20 ? 0.75 : (var21 ? 0.28 : 0.42)) + var26 * 1.7) * 0.07F
            )
            * (var20 ? 1.35F : (var21 ? 0.55F : 0.8F))
            * var13
         : 0.0F;
      float var38 = var11 * 0.24F * (0.35F + 0.65F * var13);
      float var39 = ((var36 + var37 + var29 * (var21 ? 0.026F : 0.04F) * var13) * var15 + var38 * (1.0F - var8 * 0.5F)) * (1.0F - var9);
      float var40 = (
            (float)Math.cos(var28) * (var20 ? 0.054F : (var21 ? 0.02F : 0.028F)) * var13
               - var11 * 0.06F * var13
               + var32 * (var20 ? 0.072F : (var21 ? 0.022F : 0.032F)) * var22 * (1.0F - var13)
         )
         * var15
         * (1.0F - var9);
      if (var7 != null && var7.panic > 0.01F) {
         float var41 = var7.panic * var15;
         var39 *= 1.0F - var41 * var7.crouch;
         var35 += var41 * 0.06F;
      }

      var4[0] = var35;
      var4[1] = var39;
      var4[2] = var40;
   }

   static void renderPlayer(PlayerModel<?> var0, PoseStack var1, VertexConsumer var2, int var3, int var4, int var5, boolean var6, Ghost var7) {
      renderPlayer(var0, var1, var2, var3, var4, var5, var6, var7, null, null);
   }

   static void renderPlayer(
      PlayerModel<?> var0, PoseStack var1, VertexConsumer var2, int var3, int var4, int var5, boolean var6, Ghost var7, Emitter var8, MultiBufferSource var9
   ) {
      renderPlayer(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9, false);
   }

   static void renderPlayer(
      PlayerModel<?> var0,
      PoseStack var1,
      VertexConsumer var2,
      int var3,
      int var4,
      int var5,
      boolean var6,
      Ghost var7,
      Emitter var8,
      MultiBufferSource var9,
      boolean var10
   ) {
      renderPlayer(var0,var1,var2,var3,var4,var5,var6,var7,var8,var9,var10,null,false);
   }
   static void renderPlayer(
      PlayerModel<?> var0,
      PoseStack var1,
      VertexConsumer var2,
      int var3,
      int var4,
      int var5,
      boolean var6,
      Ghost var7,
      Emitter var8,
      MultiBufferSource var9,
      boolean var10, SkinLibrary.Skin resolvedSkin, boolean far
   ) {
      Mount var11 = var8 == null ? null : CrowdRoster.mount(var8, var7.idx());
      Vec3 var12 = var11 != null && var9 != null ? CrowdMounts.playerMountOffset(var8, var7, var11) : null;
      boolean var13 = var12 != null;
      CrowdNavigation.sampleRenderPose(var8, var7.idx(), var7, var10, var13, POSE);
      boolean var14 = POSE.hurt;
      if (var14) {
         var4 = OverlayTexture.pack(OverlayTexture.u(0.0F), OverlayTexture.v(true));
      }

      float var15 = var7.move();
      boolean var16 = var15 == -3.0F;
      boolean var17 = CrowdWater.floating(var15);
      MotionPose var18 = POSE.transition;
      float var19 = var13 ? 0.0F : (var18 == null ? (var16 ? 1.0F : 0.0F) : var18.seat);
      float var20 = var13 ? 1.0F : 0.0F;
      float var21 = Math.max(var19, var20);
      float var22 = var13 ? 0.0F : sleepBlend(var8, var7, var18);
      float var23 = (var18 == null ? (var17 ? 1.0F : 0.0F) : var18.water) * (1.0F - var21) * (1.0F - var22);
      float var24 = var18 == null ? 0.0F : var18.turn;
      float var25 = CrowdWater.swimBlend(var15);
      float move = Math.clamp(var15, 0.0F, 1.0F);
      float var26 = smooth(move);
      float var27 = smooth(CrowdPace.runBlend(var15));
      boolean var28 = var8 != null && CrowdSizes.isSmall(var8, var7.idx());
      boolean var29 = var8 != null && CrowdSizes.isLarge(var8, var7.idx());
      boolean var30 = POSE.inFormation;
      float var31 = var30 ? (float)CombatTactics.unitVariance(var7.idx() * 31L, 97) : 0.0F;
      float var32 = 1.0F + var31 * 0.04F;
      float var33 = var7.gait() * (var28 ? 1.24F : (var29 ? 0.68F : 1.0F)) + var31 * 0.12F;
      float var34 = (float)Math.sin(var33);
      float var35 = (float)Math.cos(var33);
      boolean naturalGait = !POSE.combatAlert && !POSE.postCombat && !POSE.blockingShield
            && !POSE.holdingGun && !POSE.aimingRanged && !POSE.reloadingGun && !POSE.cavalryCharging
            && POSE.aggroSwing <= 0.01F;
      float var36 = (naturalGait && !var28 ? 0.35F * move + 0.65F * var26 : var26) * (1.0F - var20);
      float armBase = var28 ? 0.82F : var29 ? (naturalGait ? 0.66F : 0.5F) : (naturalGait ? 0.80F : 0.6F);
      float var37 = var34 * var36 * var32 * (armBase + (var28 ? 0.64F : (var29 || naturalGait ? 0.42F : 0.5F)) * var27);
      float var38 = var34 * var36 * var32 * ((var28 ? 0.66F : (var29 ? 0.46F : (naturalGait ? 0.72F : 0.56F))) + (var28 ? 0.56F : (var29 ? 0.4F : 0.48F)) * var27);
      float var39 = 1.25F * var34 * var25;
      float var40 = Math.max(0.0F, 1.0F - var19 - var23 - var22);
      float var41 = Math.max(0.0F, var40 - var20);
      float var42 = -1.7F * var25;
      boolean var43 = var8 != null && CrowdRenderRange.distant(var7.x(), var7.y(), var7.z());
      boolean var44 = !var43 && POSE.activeAnim;
      float var45 = var30 ? 0.14F : (var28 ? 1.32F : (var29 ? 0.45F : 0.6F));
      double var46 = var44 ? CrowdNavigation.animationTime() : 0.0;
      double var48 = var7.idx() * 2.3999632297;
      float var50 = var44 ? (1.0F - var26) * var41 : 0.0F;
      float var51 = var44 ? (1.0F - var26) * var21 : 0.0F;
      float var52 = var44 ? (float)Math.sin(var46 * (var28 ? 2.55 : (var29 ? 1.05 : 1.75)) + var48) : 0.0F;
      float var53 = var44 ? (float)Math.sin(var46 * (var28 ? 1.48 : (var29 ? 0.5 : 0.85)) + var48 * 1.3) : 0.0F;
      float var54 = var28 && var44 ? (float)Math.max(0.0, Math.sin(var46 * 0.64 + var48 * 2.1)) : 0.0F;
      float var55 = var54 * var54 * var45 * var50;
      float var56 = (var52 * (var28 ? 0.15F : 0.075F) + var53 * 0.045F) * var45 * var50 + var52 * 0.028F * var45 * var51 - 0.32F * var55;
      float var57 = (-var52 * (var28 ? 0.14F : 0.068F) + (float)Math.cos(var46 * (var28 ? 1.18 : (var29 ? 0.42 : 0.7)) + var48) * 0.04F) * var45 * var50
         - var52 * 0.024F * var45 * var51;
      float var58 = ((var28 ? 0.045F : 0.022F) + 0.035F * (0.5F + 0.5F * var52)) * var45 * var50 + 0.03F * var55;
      ModelPart var59 = var0.rightArm;
      ModelPart var60 = var0.leftArm;
      float var61 = var59.xRot;
      float var62 = var59.yRot;
      float var63 = var59.zRot;
      float var64 = var60.xRot;
      float var65 = var60.yRot;
      float var66 = var60.zRot;
      float var67 = var59.x;
      float var68 = var59.z;
      float var69 = var60.x;
      float var70 = var60.z;
      float var71 = var0.body.yRot;
      var59.yRot = var60.yRot = 0.0F;
      var59.xRot = (var37 - 0.2F * var27) * var41
         + var56
         - 0.14F * var19
         - (0.44F - 0.06F * var35 * var26) * var20
         + (var42 + var39) * var23
         + (0.05F + 0.018F * var52) * var22;
      var60.xRot = (-var37 - 0.2F * var27) * var41
         + var57
         - 0.14F * var19
         - (0.44F + 0.06F * var35 * var26) * var20
         + (var42 - var39) * var23
         + (0.05F - 0.014F * var52) * var22;
      var59.zRot = ((var30 ? 0.035F : (var28 ? 0.095F : 0.052F)) + (var28 ? 0.055F : 0.03F) * var26 + 0.018F * var35 * var26) * var41
         + var58
         + 0.07F * var21
         + (0.14F + 0.14F * var25) * var23
         + 0.045F * var22;
      var60.zRot = -var59.zRot + 0.025F * var55;
      boolean var72 = POSE.cavalryCharging;
      boolean var73 = var8 != null && WorldSystem.showEquipment && var23 < 0.5F && var22 < 0.5F;
      CrowdPlayerAnimation.Grip var74 = var73 ? grip(var8, var7.idx()) : CrowdPlayerAnimation.Grip.EMPTY;
      CrowdLoadouts.Choice var75 = var73 ? CrowdLoadouts.offhandChoice(var8, var7.idx()) : null;
      boolean var76 = var75 != null && !var75.empty();
      boolean var77 = var76 && CrowdLoadouts.isShieldItem(var75.item());
      boolean var78 = var76
         || var74 == CrowdPlayerAnimation.Grip.GUN
         || var74 == CrowdPlayerAnimation.Grip.CROSSBOW
         || var74 == CrowdPlayerAnimation.Grip.BOW && POSE.aimingRanged;
      if (var23 < 0.5F && var22 < 0.5F) {
         poseHands(var0, var74, var76, var77, var37 * var41, var56, var57, var20, var52, var35, (float)(var46 * 9.5 + var48));
      }

      var0.rightLeg.xRot = -var38 * var41 + var53 * 0.055F * var45 * var50 - 1.414F * var21 + 0.32F * var34 * var25 * var23 + 0.02F * var22;
      var0.leftLeg.xRot = var38 * var41 - var53 * 0.052F * var45 * var50 - 1.414F * var21 - 0.32F * var34 * var25 * var23 + 0.02F * var22;
      var0.rightLeg.yRot = 0.314F * var21;
      var0.leftLeg.yRot = -0.314F * var21;
      var0.rightLeg.zRot = 0.079F * var21 + Math.max(0.0F, var53) * 0.028F * var45 * var50;
      var0.leftLeg.zRot = -0.079F * var21 + Math.min(0.0F, var53) * 0.028F * var45 * var50;
      State var79 = var9 != null && !var78 ? CrowdUmbrellas.sample(var8, var7) : null;
      if (var79 != null) {
         CrowdUmbrellas.raise(var0.leftArm, var79.blend);
      }

      float var80 = var0.head.xRot;
      float var81 = var0.head.yRot;
      float var82 = var0.head.zRot;
      float var83 = var0.hat.xRot;
      float var84 = var0.hat.yRot;
      float var85 = var0.hat.zRot;
      float var86;
      float var87;
      float var88;
      if (!var43 || var18 != null && !(var18.panic < 0.01F)) {
         computeHeadPose(var8, var7, var13, POSE, HEAD_OUT);
         var86 = HEAD_OUT[0];
         var87 = HEAD_OUT[1];
         var88 = HEAD_OUT[2];
      } else {
         var86 = 0.0F;
         var87 = 0.0F;
         var88 = 0.0F;
      }

      var0.head.xRot = var80 + var86;
      var0.head.yRot = var87;
      var0.head.zRot = var82 + var88;
      var0.hat.xRot = var0.head.xRot;
      var0.hat.yRot = var0.head.yRot;
      var0.hat.zRot = var0.head.zRot;
      float var89 = (0.035F * var26 + (var29 ? 0.02F * var26 : 0.0F) + 0.165F * var27 + var52 * 0.026F * var45 * (1.0F - var26)) * var40
         + (var72 ? 0.22F : 0.0F)
         + (var14 ? -0.09F : 0.0F)
         + 1.45F * var25 * var23
         - 1.5708F * var22;
      float var90 = (
            -0.11F * var24 * (0.25F + 0.75F * var26) + (var29 ? 0.018F : 0.028F) * var26 * var35 + var53 * (var28 ? 0.05F : 0.024F) * var45 * (1.0F - var26)
         )
         * var41;
      double var91 = 1.501 - 0.751 * var23;
      float var93 = var18 == null ? 0.0F : smooth(var18.crouch) * var41;
      float var94 = var0.body.xRot;
      float var95 = var0.body.y;
      float var96 = var0.head.y;
      float var97 = var0.leftArm.y;
      float var98 = var0.rightArm.y;
      float var99 = var0.leftLeg.z;
      float var100 = var0.rightLeg.z;
      if (var93 > 0.001F) {
         var0.body.xRot += 0.5F * var93;
         var0.head.y += 4.2F * var93;
         var0.body.y += 3.2F * var93;
         var0.leftArm.y += 3.2F * var93;
         var0.rightArm.y += 3.2F * var93;
         var0.leftLeg.z += 4.0F * var93;
         var0.rightLeg.z += 4.0F * var93;
      }

      var1.pushPose();

      try {
         if (var13) {
            float var101 = CrowdSizes.renderedSize(var7, var8) / 2.0F;
            float var102 = var101 > 1.0E-4F ? 1.0F / var101 : 1.0F;
            var1.translate(var12.x * var102, -var12.y * var102, -var12.z * var102);
         }

         double var131 = var41 * var26 * ((var28 ? 0.038 : (var29 ? 0.01 : 0.014)) + (var28 ? 0.028 : 0.014) * var27) * (1.0F - Math.abs(var35))
            + (var28 ? var41 * var26 * 0.014 * Math.max(0.0, Math.sin(var33 * 2.0)) : 0.0);
         double var103 = var28 && !var30 && var44 ? 0.028 * Math.max(0.0, Math.sin(var46 * 2.5 + var48 * 1.7)) * var50 : 0.0;
         double var105 = (var28 ? 0.022 : 0.011) * var45 * (1.0F + var52) * var50 + var103;
         var1.translate(0.0, var91 + 0.69 * var19 - var131 - var105 - 0.28 * var25 * var23 - 0.18 * var22, 0.0);
         var1.mulPose(Axis.XP.rotation(var89));
         var1.mulPose(Axis.ZP.rotation(var90));
         var1.translate(0.0, -var91, 0.0);
         ClientSkinPacks.syncLayers(var0);
         OpenAnimations.beginPose(var0,var1,var8,var7,POSE,var10,var33,
            var79!=null||var76||var74==Grip.CROSSBOW,var74==Grip.CROSSBOW||var74==Grip.GUN||var74==Grip.BOW,
            var74==Grip.BOW||var74==Grip.CROSSBOW,far || var43);
         ClientSkinPacks.renderPlayer(var0,var1,var2,var3,var4,var5,var6,resolvedSkin);
         if (!var10 && var8 != null) {
            CrowdEquipmentRender.player(var0, var1, var9, var3, var8, var7, var79 != null);
         }

         if (var79 != null) {
            CrowdUmbrellas.draw(var0, var1, var9, var3, var79);
         }
      } finally {
         OpenAnimations.endPose(var0);
         var0.body.xRot = var94;
         var0.body.y = var95;
         var0.head.y = var96;
         var0.leftArm.y = var97;
         var0.rightArm.y = var98;
         var0.leftLeg.z = var99;
         var0.rightLeg.z = var100;
         var0.head.xRot = var80;
         var0.head.yRot = var81;
         var0.head.zRot = var82;
         var0.hat.xRot = var83;
         var0.hat.yRot = var84;
         var0.hat.zRot = var85;
         var0.body.yRot = var71;
         var59.x = var67;
         var59.z = var68;
         var60.x = var69;
         var60.z = var70;
         var59.setRotation(var61, var62, var63);
         var60.setRotation(var64, var65, var66);
         var1.popPose();
      }

      if (var13) {
         if (var14) {
            Entity var132 = CrowdMounts.entity(var8, var7.idx(), var11);
            if (var132 instanceof LivingEntity var133) {
               int var135 = var133.hurtTime;
               int var106 = var133.hurtDuration;
               var133.hurtTime = 8;
               var133.hurtDuration = 10;

               try {
                  CrowdMounts.renderPlayerMount(var1, var9, var3, var8, var7, var11);
               } finally {
                  var133.hurtTime = var135;
                  var133.hurtDuration = var106;
               }
            } else {
               if (var132 instanceof Boat var134) {
                  int var136 = var134.getHurtTime();
                  int var138 = var134.getHurtDir();
                  var134.setHurtTime(8);
                  var134.setHurtDir((var7.idx() & 1) == 0 ? 1 : -1);

                  try {
                     CrowdMounts.renderPlayerMount(var1, var9, var3, var8, var7, var11);
                  } finally {
                     var134.setHurtTime(var136);
                     var134.setHurtDir(var138);
                  }
               } else {
                  if (var132 instanceof AbstractMinecart var104) {
                     int var137 = var104.getHurtTime();
                     int var139 = var104.getHurtDir();
                     var104.setHurtTime(8);
                     var104.setHurtDir((var7.idx() & 1) == 0 ? 1 : -1);

                     try {
                        CrowdMounts.renderPlayerMount(var1, var9, var3, var8, var7, var11);
                     } finally {
                        var104.setHurtTime(var137);
                        var104.setHurtDir(var139);
                     }
                  } else {
                     CrowdMounts.renderPlayerMount(var1, var9, var3, var8, var7, var11);
                  }

                  return;
               }

               return;
            }
         } else {
            CrowdMounts.renderPlayerMount(var1, var9, var3, var8, var7, var11);
         }
      }
   }

   private static CrowdPlayerAnimation.Grip grip(Emitter var0, int var1) {
      if (POSE.holdingGun) {
         return CrowdPlayerAnimation.Grip.GUN;
      } else if (var0.id == null) {
         return CrowdPlayerAnimation.Grip.EMPTY;
      } else {
         ItemStack var2 = CrowdEquipmentRender.mainHandStack(var0, var1);
         if (var2.isEmpty()) {
            return CrowdPlayerAnimation.Grip.EMPTY;
         } else {
            Item var3 = var2.getItem();
            if (var3 instanceof SwordItem || var2.is(ItemTags.SWORDS)) {
               return CrowdPlayerAnimation.Grip.BLADE;
            } else if (!(var3 instanceof AxeItem) && !(var3 instanceof MaceItem) && !var2.is(ItemTags.AXES)) {
               if (var3 instanceof TridentItem || var2.getUseAnimation() == UseAnim.SPEAR) {
                  return CrowdPlayerAnimation.Grip.SPEAR;
               } else if (var3 instanceof CrossbowItem || var2.getUseAnimation() == UseAnim.CROSSBOW) {
                  return CrowdPlayerAnimation.Grip.CROSSBOW;
               } else {
                  return !(var3 instanceof BowItem) && var2.getUseAnimation() != UseAnim.BOW ? CrowdPlayerAnimation.Grip.ITEM : CrowdPlayerAnimation.Grip.BOW;
               }
            } else {
               return CrowdPlayerAnimation.Grip.HEAVY;
            }
         }
      }
   }

   private static void poseHands(
      PlayerModel<?> var0,
      CrowdPlayerAnimation.Grip var1,
      boolean var2,
      boolean var3,
      float var4,
      float var5,
      float var6,
      float var7,
      float var8,
      float var9,
      float var10
   ) {
      ModelPart var11 = var0.rightArm;
      ModelPart var12 = var0.leftArm;
      float var13 = POSE.aggroSwing;
      boolean var14 = var3 && POSE.blockingShield;
      boolean var15 = POSE.combatAlert && !POSE.postCombat;
      boolean var16 = var1 == CrowdPlayerAnimation.Grip.HEAVY;
      boolean var17 = var1 == CrowdPlayerAnimation.Grip.BLADE || var16;
      float var18 = (float)Math.sin(Math.PI * Math.clamp(var13 * 3.0F, 0.0F, 1.0F));
      if (var1 == CrowdPlayerAnimation.Grip.GUN) {
         if (POSE.reloadingGun) {
            var11.setRotation(-0.98F, -0.45F, 0.03F);
            var12.setRotation(-1.18F + 0.25F * (float)Math.sin(var10), 0.65F, -0.08F);
         } else if (POSE.aimingRanged) {
            var11.setRotation(-1.52F - 0.12F * var18, -0.1F, 0.02F);
            var12.setRotation(-1.42F - 0.06F * var18, 0.46F, -0.04F);
         } else {
            var11.setRotation(-0.78F + 0.16F * var4 + var5 * 0.35F, -0.25F, 0.055F);
            var12.setRotation(-0.88F + 0.16F * var4 + var6 * 0.35F, 0.58F, -0.055F);
         }
      } else if (!POSE.aimingRanged || var1 != CrowdPlayerAnimation.Grip.BOW && var1 != CrowdPlayerAnimation.Grip.CROSSBOW) {
         if (var1 == CrowdPlayerAnimation.Grip.CROSSBOW && !var2) {
            var11.setRotation(-0.91F + var4 * 0.11F, -0.32F, 0.065F);
            var12.setRotation(-0.9F + var4 * 0.11F, 0.54F, -0.075F);
         } else {
            if (var1 == CrowdPlayerAnimation.Grip.SPEAR && POSE.aimingRanged) {
               var11.setRotation(-3.04F - 0.46F * var18, (float) Math.PI, -0.23F);
            } else if (POSE.cavalryCharging) {
               var11.setRotation(-1.28F + var8 * 0.04F, -0.14F, 0.09F);
               var12.setRotation(-0.78F + var9 * 0.05F, 0.22F, -0.08F);
            } else if (!var17 && var1 != CrowdPlayerAnimation.Grip.SPEAR) {
               if (var1 != CrowdPlayerAnimation.Grip.EMPTY) {
                  var11.xRot = var11.xRot * (var1 == Grip.ITEM && !POSE.combatAlert && !var14 && !POSE.postCombat ? 0.65F : 0.45F) - (var1 == CrowdPlayerAnimation.Grip.BOW ? 0.48F : 0.31F);
                  var11.zRot = Math.max(0.1F, var11.zRot);
               } else if (POSE.combatAlert) {
                  var11.setRotation((var15 ? -0.74F : -0.44F) + 0.2F * var4 - 0.3F * var7, -0.2F, 0.08F);
               }
            } else {
               float var30 = var15 ? -0.78F : (POSE.postCombat ? -0.52F : -0.36F);
               var11.setRotation(var30 + var4 * (var15 ? 0.14F : (var14 || POSE.postCombat || var13 > 0.01F ? 0.26F : 0.42F)) + var5 * 0.4F - 0.23F * var7 - (var16 ? 0.08F : 0.0F), 0.09F, var15 ? 0.19F : 0.13F);
            }

            if (var14) {
               var12.setRotation((POSE.postCombat ? -0.66F : -0.98F) + var4 * 0.06F, POSE.postCombat ? 0.42F : 0.56F, -0.14F);
            } else if (var2) {
               var12.setRotation((var3 ? -0.42F : -0.34F) - 0.2F * var4 - 0.16F * var7, -0.05F, -0.13F);
            } else if (POSE.combatAlert && !POSE.cavalryCharging) {
               var12.setRotation((var15 ? -0.46F : -0.24F) - 0.18F * var4 + var6 * 0.35F - 0.32F * var7, 0.22F, -0.08F);
            }

            if (!(var13 <= 0.0F) && (var1 != CrowdPlayerAnimation.Grip.SPEAR || !POSE.aimingRanged)) {
               float var31 = 1.0F - var13;
               float var32 = var16 ? 0.34F : 0.23F;
               float var21 = var16 ? 0.68F : 0.57F;
               float var22 = smooth(Math.clamp(var31 / var32, 0.0F, 1.0F));
               float var23 = smooth(Math.clamp((var31 - var32) / (var21 - var32), 0.0F, 1.0F));
               float var24 = 1.0F - smooth(Math.clamp((var31 - var21) / (1.0F - var21), 0.0F, 1.0F));
               float var25 = (var22 - var23) * var24;
               float var26 = var23 * var24;
               float var27 = (0.18F * var25 - 0.23F * var26) * (1.0F - 0.55F * var7);
               float var28 = (float)Math.cos(var27);
               float var29 = (float)Math.sin(var27);
               var0.body.yRot += var27;
               var11.z = var11.z - var11.x * var29;
               var12.z = var12.z - var12.x * var29;
               var11.x *= var28;
               var12.x *= var28;
               var11.xRot = var11.xRot + (((var16 ? -2.12F : -1.84F) - var11.xRot) * var25 + (-0.34F - var11.xRot) * var26);
               var11.yRot = var11.yRot + (((var16 ? 0.16F : 0.39F) - var11.yRot) * var25 + ((var16 ? -0.12F : -0.4F) - var11.yRot) * var26);
               var11.zRot += 0.14F * var25 - 0.09F * var26;
               if (!var2) {
                  var12.xRot += 0.21F * var25 - 0.17F * var26;
                  var12.yRot += var27 * 0.65F;
               }
            }
         }
      } else {
         boolean var19 = var1 == CrowdPlayerAnimation.Grip.BOW;
         float var20 = 0.024F * var4 + var8 * 0.012F;
         var11.setRotation(-1.57F + var20 + (var19 ? 0.09F : -0.05F) * var18, var19 ? -0.1F : -0.29F, 0.02F);
         var12.setRotation((var19 ? -1.57F : -1.43F) + var20 + 0.13F * var18, var19 ? 0.5F : 0.6F, -0.03F);
      }
   }

   private static float smooth(float var0) {
      return var0 * var0 * (3.0F - 2.0F * var0);
   }

   private static enum Grip {
      EMPTY,
      ITEM,
      BLADE,
      HEAVY,
      SPEAR,
      BOW,
      CROSSBOW,
      GUN;
   }

   record HeadPose(float pitch, float yaw, float roll) {
   }
}
