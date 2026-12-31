package dev.bustling;
import net.minecraftforge.event.TickEvent;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

public final class CrowdUmbrellas {
   private static final Map<String, Map<Integer, CrowdUmbrellas.State>> layouts = new HashMap<>();
   private static ClientLevel world;
   private static LivingEntity proxy;
   private static CrowdUmbrellas.State proxyState;
   private static ModelPart raisedPart;
   private static float restX;
   private static float restY;
   private static float restZ;
   private static InteractionHand hiddenHand;
   private static ItemStack hiddenItem;

   static void clear() {
      layouts.clear();
      world = null;
      endProxy();
   }

   static void tick(TickEvent.ClientTickEvent var0) {
        if (var0.phase != TickEvent.Phase.END) return;
      ClientLevel var1 = Minecraft.getInstance().level;
      if (world != var1) {
         clear();
         world = var1;
      }

      if (var1 != null && !layouts.isEmpty()) {
         long var2 = var1.getGameTime();
         if (var2 % 100L == 0L) {
            layouts.values().removeIf(var2x -> {
               var2x.values().removeIf(var2xx -> var2 - var2xx.seen > 80L);
               return var2x.isEmpty();
            });
         }
      }
   }

   static CrowdUmbrellas.State sample(CrowdData.Emitter var0, CrowdSampler.Ghost var1) {
      Minecraft var2 = Minecraft.getInstance();
      ClientLevel var3 = var2.level;
      if (var3 != null && var0 != null && !CrowdRoster.formationMember(var0, var1.idx())) {
         if (var3 != world) {
            clear();
            world = var3;
         }

         Map<Integer, CrowdUmbrellas.State> var4 = layouts.get(var0.id);
         if (!var3.isRaining() && var4 == null) {
            return null;
         } else {
            long var5 = UmbrellaStyle.seed(var0.id, var1.idx());
            boolean var7 = var3.isRaining() && UmbrellaStyle.selected(var5) && var1.move() != -4.0F && !CrowdWater.floating(var1.move());
            CrowdUmbrellas.State var8 = var4 == null ? null : (CrowdUmbrellas.State)var4.get(var1.idx());
            if (!var7 && var8 == null) {
               return null;
            } else {
               long var9 = var3.getGameTime();
               if (var8 == null) {
                  if (var4 == null) {
                     var4 = new HashMap<>();
                     layouts.put(var0.id, var4);
                  }

                  var8 = new CrowdUmbrellas.State();
                  var4.put(var1.idx(), var8);
               }

               if (var7 && var9 >= var8.nextCheck) {
                  Vec3 var11 = new Vec3(var1.x(), var1.y() + Math.max(0.25, var1.size() * 0.82), var1.z());
                  BlockPos var12 = BlockPos.containing(var11);
                  SablePlots.Frame var13 = var0.subLevel == null ? null : SablePlots.frame(var3, var0, true);
                  BlockPos var14 = var13 == null ? var12 : BlockPos.containing(var13.toWorld(var11));
                  var8.exposed = var3.hasChunkAt(var14) && var3.isRainingAt(var14) && (var13 == null || var3.canSeeSky(var12));
                  var8.nextCheck = var9 + 6L + (var5 >>> 48) % 5L;
               }

               double var15 = (float)var9 + var2.getPartialTick();
               var8.simplified = CrowdRenderRange.distant(var1.x(), var1.y(), var1.z());
               var8.seen = var9;
               var8.motion.target(var7 && var8.exposed, var15, UmbrellaStyle.delay(var5));
               float var16 = var8.motion.blend(var15);
               var8.blend = UmbrellaStyle.arm(var16);
               var8.canopy = UmbrellaStyle.canopy(var16);
               if (var7) {
                  var8.rgb = UmbrellaStyle.color(var5).rgb;
               }

               if (!var7 && var8.blend <= 0.0F) {
                  var4.remove(var1.idx());
                  if (var4.isEmpty()) {
                     layouts.remove(var0.id);
                  }
               }

               return var8.blend > 0.001F ? var8 : null;
            }
         }
      } else {
         return null;
      }
   }

   static void raise(ModelPart var0, float var1) {
      var0.xRot = var0.xRot + (-1.22F - var0.xRot) * var1;
      var0.yRot *= 1.0F - var1;
      var0.zRot = var0.zRot + (-0.12F - var0.zRot) * var1;
   }

   static void draw(HumanoidModel<?> var0, PoseStack var1, MultiBufferSource var2, int var3, CrowdUmbrellas.State var4) {
      ModelPart var5 = var0.leftArm;
      var1.pushPose();

      try {
         var0.translateToHand(HumanoidArm.LEFT, var1);
         var1.translate(0.055F, 0.57F, 0.0F);
         var1.mulPose(new Quaternionf().rotationZYX(var5.zRot, var5.yRot, var5.xRot).conjugate());
         UmbrellaMesh.draw(var1, var2, var3, var4, -0.34F, 0.47F);
      } finally {
         var1.popPose();
      }
   }

   static void beginProxy(LivingEntity var0, CrowdData.Emitter var1, CrowdSampler.Ghost var2) {
      proxyState = sample(var1, var2);
      proxy = var0;
   }

   static void endProxy() {
      proxy = null;
      proxyState = null;
   }

   public static void posed(LivingEntity var0, EntityModel<?> var1, PoseStack var2, MultiBufferSource var3, int var4) {
      if (var0 == proxy && proxyState != null) {
         if (var1 instanceof HumanoidModel var5) {
            remember(var5.leftArm);
            InteractionHand var6 = var0.getMainArm() == HumanoidArm.RIGHT ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            ItemStack var7 = var0.getItemInHand(var6);
            if (!var7.isEmpty()) {
               hiddenHand = var6;
               hiddenItem = var7;
               var0.setItemInHand(var6, ItemStack.EMPTY);
            }

            raise(var5.leftArm, proxyState.blend);
            if (var5 instanceof PlayerModel var8) {
               var8.leftSleeve.copyFrom(var8.leftArm);
            }

            draw(var5, var2, var3, var4, proxyState);
         } else if (var1 instanceof VillagerModel var11) {
            ModelPart var12 = var11.root().getChild("arms");
            remember(var12);
            var12.xRot = var12.getInitialPose().xRot - 0.46F * proxyState.blend;
            var2.pushPose();

            try {
               var12.translateAndRotate(var2);
               var2.translate(0.12F, 0.22F, -0.11F);
               var2.mulPose(Axis.XP.rotation(-var12.xRot));
               UmbrellaMesh.draw(var2, var3, var4, proxyState, -0.09F, 0.12F);
            } finally {
               var2.popPose();
            }
         }
      }
   }

   private static void remember(ModelPart var0) {
      raisedPart = var0;
      restX = var0.xRot;
      restY = var0.yRot;
      restZ = var0.zRot;
   }

   static void finishProxy() {
      if (raisedPart != null) {
         raisedPart.xRot = restX;
         raisedPart.yRot = restY;
         raisedPart.zRot = restZ;
         raisedPart = null;
      }

      if (hiddenItem != null) {
         proxy.setItemInHand(hiddenHand, hiddenItem);
         hiddenItem = null;
         hiddenHand = null;
      }

      endProxy();
   }

   static final class State {
      boolean simplified;
      final UmbrellaStyle.Motion motion = new UmbrellaStyle.Motion();
      long seen;
      long nextCheck;
      boolean exposed;
      float blend;
      float canopy;
      int rgb;
   }
}
