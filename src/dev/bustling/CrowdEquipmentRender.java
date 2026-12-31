package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.bustling.CrowdData.Emitter;
import dev.bustling.CrowdNavigation.MotionPose;
import dev.bustling.CrowdSampler.Ghost;
import dev.bustling.CrowdTeams.Mount;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

final class CrowdEquipmentRender {
   private static final CrowdLoadouts.Slot[] SLOTS = CrowdLoadouts.Slot.values();
   private static final EquipmentSlot[] ENTITY_SLOTS = new EquipmentSlot[]{
      EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
   };
   private static final Map<String, ItemStack> ITEMS = new HashMap<>();
   private static final LinkedHashMap<CrowdEquipmentRender.GunKey, ItemStack> GUNS = new LinkedHashMap<>(64, 0.75F, true);
   private static final ArrayDeque<ItemStack[]> SCRATCH = new ArrayDeque<>();
   private static CrowdEquipmentRender.PlayerLayers playerLayers;
   private static ArmorStand equipmentProxy;

   private CrowdEquipmentRender() {
   }

   static void clear() {
      equipmentProxy = null;
      GUNS.clear();TaczEquipment.clearSoundProxies();
      playerLayers = null;
   }

   static boolean hasTaczGun(Emitter var0, int var1) {
      return OpenWeapons.isFirearm(var0, var1);
   }

   static boolean hasRangedWeapon(Emitter var0, int var1) {
      return OpenWeapons.isRangedWeapon(var0, var1);
   }

   static ItemStack mainHandStack(Emitter var0, int var1) {
      if (var0 == null) {
         return ItemStack.EMPTY;
      } else {
         CrowdLoadouts.Choice var2 = TaczProfile.choice(var0, var1);
         if (var2 != null && !var2.empty()) {
            ItemStack var3 = item(var2);
            return var3 == null ? ItemStack.EMPTY : var3;
         } else {
            return ItemStack.EMPTY;
         }
      }
   }

   static ItemStack item(String var0) {
      if ("minecraft:air".equals(var0)) {
         return ItemStack.EMPTY;
      } else {
         ItemStack var1 = ITEMS.get(var0);
         if (var1 != null) {
            return var1;
         } else {
            ResourceLocation var2 = ResourceLocation.tryParse(var0);
            if (var2 == null) {
               return null;
            } else {
               Item var3 = (Item)BuiltInRegistries.ITEM.getOptional(var2).orElse(null);
               if (var3 == null) {
                  return null;
               } else {
                  ItemStack var4 = var3.getDefaultInstance();
                  ITEMS.put(var0, var4);
                  return var4;
               }
            }
         }
      }
   }

   static ItemStack item(CrowdLoadouts.Choice var0) {
      ItemStack var1 = item(var0.item());
      if (var0.gun() != null && var1 != null) {
         ClientLevel var2 = Minecraft.getInstance().level;
         if (var2 == null) {
            return null;
         } else {
            CrowdEquipmentRender.GunKey var3 = new CrowdEquipmentRender.GunKey(var0.item(), var0.gun());
            ItemStack var4 = GUNS.get(var3);
            if (var4 != null) {
               return var4;
            } else {
               var4 = TaczEquipment.rebuild(var1, var0.gun(), var2.registryAccess());
               if (var4 != null) {
                  GUNS.put(var3, var4);
                  if (GUNS.size() > 256) {
                     GUNS.pollFirstEntry();
                  }
               }

               return var4;
            }
         }
      } else {
         return var1;
      }
   }

   static EquipmentSlot naturalSlot(Item var0) {
      if (var0 instanceof Equipable var4) {
         return var4.getEquipmentSlot();
      } else {
         return var0 instanceof BlockItem var1 && var1.getBlock() instanceof Equipable var2 ? var2.getEquipmentSlot() : null;
      }
   }

   static boolean fits(CrowdLoadouts.Slot var0, EquipmentSlot var1) {
      return var0.ordinal() < 2 || var1 == ENTITY_SLOTS[var0.ordinal()];
   }

   private static ItemStack[] takeScratch() {
      ItemStack[] var0 = SCRATCH.pollFirst();
      return var0 == null ? new ItemStack[SLOTS.length] : var0;
   }

   private static boolean equip(LivingEntity var0, Emitter var1, CrowdLoadouts.Profile var2, int var3, ItemStack[] var4, boolean var5) {
      boolean var6 = false;

      for (CrowdLoadouts.Slot var10 : SLOTS) {
         if (!var5 || var10 != CrowdLoadouts.Slot.OFFHAND) {
            List var11 = CrowdLoadouts.row(var2, var10);
            if (var11.isEmpty()) {
               var11 = CrowdLoadouts.row(var1.equipment, var10);
            }

            CrowdLoadouts.Choice var12 = CrowdLoadouts.pick(var11, var1.id, var3, var10);
            if (var12 != null) {
               ItemStack var13 = item(var12);
               if (var13 != null && (var13.isEmpty() || fits(var10, naturalSlot(var13.getItem())))) {
                  int var14 = var10.ordinal();
                  ItemStack var15 = var0.getItemBySlot(ENTITY_SLOTS[var14]);
                  if (var15 != var13) {
                     var4[var14] = var15;
                     var0.setItemSlot(ENTITY_SLOTS[var14], var13.copy());
                     var6 = true;
                  }
               }
            }
         }
      }

      return var6;
   }

   static ItemStack[] snapshot(Emitter var0, int var1) {
      CrowdLoadouts.Profile var2 = CrowdRoster.equipment(var0, var1);
      if (var0.equipment == null && var2 == null) {
         return null;
      } else {
         ItemStack[] var3 = new ItemStack[SLOTS.length];

         for (CrowdLoadouts.Slot var7 : SLOTS) {
            List var8 = CrowdLoadouts.row(var2, var7);
            if (var8.isEmpty()) {
               var8 = CrowdLoadouts.row(var0.equipment, var7);
            }

            CrowdLoadouts.Choice var9 = CrowdLoadouts.pick(var8, var0.id, var1, var7);
            if (var9 != null) {
               ItemStack var10 = item(var9);
               if (var10 != null && (var10.isEmpty() || fits(var7, naturalSlot(var10.getItem())))) {
                  var3[var7.ordinal()] = var10.copy();
               }
            }
         }

         return var3;
      }
   }

   static void corpse(LivingEntity var0, ItemStack[] var1, Runnable var2) {
      if (var0 != null && (var1 != null || !WorldSystem.showEquipment)) {
         ItemStack[] var3 = takeScratch();

         try {
            if (!WorldSystem.showEquipment) {
               conceal(var0, var3);
            } else {
               for (int var4 = 0; var4 < var1.length; var4++) {
                  if (var1[var4] != null) {
                     var3[var4] = var0.getItemBySlot(ENTITY_SLOTS[var4]);
                     var0.setItemSlot(ENTITY_SLOTS[var4], var1[var4]);
                  }
               }
            }

            var2.run();
         } finally {
            restore(var0, var3);
         }
      } else {
         var2.run();
      }
   }

   static void fallen(PlayerModel<?> var0, PoseStack var1, MultiBufferSource var2, int var3, ItemStack[] var4) {
      Minecraft var5 = Minecraft.getInstance();
      if (var5.level != null && WorldSystem.showEquipment && var4 != null) {
         if (equipmentProxy == null || equipmentProxy.level() != var5.level) {
            equipmentProxy = new ArmorStand(EntityType.ARMOR_STAND, var5.level);
         }

         if (playerLayers == null) {
            playerLayers = new CrowdEquipmentRender.PlayerLayers(var5);
         }

         playerLayers.model = (PlayerModel)var0;
         corpse(equipmentProxy, var4, () -> playerLayers.draw(equipmentProxy, var1, var2, var3, true));
      }
   }

   private static void conceal(LivingEntity var0, ItemStack[] var1) {
      for (int var2 = 0; var2 < ENTITY_SLOTS.length; var2++) {
         ItemStack var3 = var0.getItemBySlot(ENTITY_SLOTS[var2]);
         if (!var3.isEmpty()) {
            var1[var2] = var3;
            var0.setItemSlot(ENTITY_SLOTS[var2], ItemStack.EMPTY);
         }
      }
   }

   private static void restore(LivingEntity var0, ItemStack[] var1) {
      try {
         for (int var2 = 0; var2 < var1.length; var2++) {
            if (var1[var2] != null) {
               var0.setItemSlot(ENTITY_SLOTS[var2], var1[var2]);
            }
         }
      } finally {
         Arrays.fill(var1, null);
         SCRATCH.addFirst(var1);
      }
   }

   static void mob(
      EntityRenderDispatcher var0,
      Entity var1,
      double var2,
      double var4,
      double var6,
      float var8,
      float var9,
      PoseStack var10,
      MultiBufferSource var11,
      int var12,
      Emitter var13,
      Ghost var14
   ) {
      Mount var15 = var13 == null ? null : CrowdRoster.mount(var13, var14.idx());
      Entity var16 = var15 == null ? null : CrowdMounts.entity(var13, var14.idx(), var15);
      if (var16 != null) {
         var10.pushPose();

         try {
            CrowdMounts.animateAndRender(var0, var16, var9, var10, var11, var12, var13, var14);
            Vec3 var17 = CrowdMounts.riderOffset(var16, var1, var15, var14);
            var10.translate(var17.x, var17.y, var17.z);
            renderMobRider(var0, var1, var16, var2, var4, var6, var8, var9, var10, var11, var12, var13, var14);
         } finally {
            var10.popPose();
         }
      } else {
         renderMobRider(var0, var1, null, var2, var4, var6, var8, var9, var10, var11, var12, var13, var14);
      }
   }

   private static void renderMobRider(
      EntityRenderDispatcher var0,
      Entity var1,
      Entity var2,
      double var3,
      double var5,
      double var7,
      float var9,
      float var10,
      PoseStack var11,
      MultiBufferSource var12,
      int var13,
      Emitter var14,
      Ghost var15
   ) {
      boolean var16 = WorldSystem.showEquipment;
      CrowdLoadouts.Profile var17 = var16 ? CrowdRoster.equipment(var14, var15.idx()) : null;
      if (var1 instanceof LivingEntity var18) {
         ItemStack[] var28 = var16 && var14.equipment == null && var17 == null ? null : takeScratch();
         boolean var20=YsmClientModels.isCrowdPlayer(var18);
         if(var20){
            for(var slot:ENTITY_SLOTS)if(!var18.getItemBySlot(slot).isEmpty())var18.setItemSlot(slot,ItemStack.EMPTY);
         }

         try {
            if (var28 != null) {
               if (var16) {
                  equip(var18, var14, var17, var15.idx(), var28, false);
               } else {
                  conceal(var18, var28);
               }
            }

            YsmClientModels.animate(var1, var14, var15);
            CrowdMounts.withMountedVehicle(var18, var2, () -> renderWithHeadPose(var0, var18, var3, var5, var7, var9, var10, var11, var12, var13, var14, var15));
         } finally {
            if (var28 != null) {
               if (var20) {
                  Arrays.fill(var28, null);
                  SCRATCH.addFirst(var28);
               } else {
                  restore(var18, var28);
               }
            }
         }
      } else {
         YsmClientModels.animate(var1, var14, var15);
         float var19 = CrowdSizes.scaleFactor(var14, var15.idx());
         var11.pushPose();

         try {
            if (Math.abs(var19 - 1.0F) > 1.0E-4F) {
               var11.scale(var19, var19, var19);
            }

            RenderPolicy.render(var0, var1, var3, var5, var7, var9, var10, var11, var12, var13);
         } finally {
            var11.popPose();
         }
      }
   }

   static void renderWithHeadPose(
      EntityRenderDispatcher var0,
      LivingEntity var1,
      double var2,
      double var4,
      double var6,
      float var8,
      float var9,
      PoseStack var10,
      MultiBufferSource var11,
      int var12,
      Emitter var13,
      Ghost var14
   ) {
      float var15 = var1.yHeadRot;
      float var16 = var1.yHeadRotO;
      float var17 = var1.getXRot();
      float var18 = var1.xRotO;
      CrowdPlayerAnimation.HeadPose var19 = CrowdPlayerAnimation.headPose(var13, var14);
      float var20 = (float)Math.toDegrees(var19.yaw());
      float var21 = (float)Math.toDegrees(var19.pitch());
      var1.yHeadRot = var1.yHeadRotO = var20;
      var1.setXRot(var21);
      var1.xRotO = var21;
      MotionPose var22 = var13 == null ? null : CrowdNavigation.motionPose(var13, var14.idx());
      boolean var23 = var13 != null && CrowdRoster.mount(var13, var14.idx()) != null;
      float var24 = var23 ? 0.0F : (var22 == null ? (var14.move() == -3.0F ? 1 : 0) : var22.seat);
      float var25 = var23 ? 0.0F : (var22 == null ? (var14.move() == -4.0F ? 1 : 0) : var22.sleep);
      float var26 = CrowdSizes.scaleFactor(var13, var14.idx());
      var10.pushPose();

      try {
         if (Math.abs(var26 - 1.0F) > 1.0E-4F) {
            var10.scale(var26, var26, var26);
         }

         if (var24 > 0.01F && YsmClientModels.isCrowdPlayer(var1)) {
            var10.translate(0.0, -0.64 * var24, 0.0);
         }

         if (var25 > 0.01F) {
            var10.translate(0.0, 0.2 * var25, 0.0);
            var10.mulPose(Axis.XP.rotation((float)((-Math.PI / 2) * var25)));
         }

         CrowdUmbrellas.beginProxy(var1, var13, var14);

         try {
            RenderPolicy.render(var0, var1, var2, var4, var6, var8, var9, var10, var11, var12);
         } finally {
            CrowdUmbrellas.finishProxy();
         }
      } finally {
         var10.popPose();
         var1.yHeadRot = var15;
         var1.yHeadRotO = var16;
         var1.setXRot(var17);
         var1.xRotO = var18;
      }
   }

   static void withSingleProfile(LivingEntity var0, CrowdLoadouts.Profile var1, Runnable var2) {
      if (var0 == null) {
         var2.run();
      } else {
         ItemStack[] var3 = takeScratch();

         try {
            for (CrowdLoadouts.Slot var7 : SLOTS) {
               int var8 = var7.ordinal();
               CrowdLoadouts.Choice var9 = CrowdLoadouts.singleChoice(var1, var7);
               ItemStack var10 = var9 == null ? ItemStack.EMPTY : item(var9);
               if (var10 == null || !var10.isEmpty() && !fits(var7, naturalSlot(var10.getItem()))) {
                  var10 = ItemStack.EMPTY;
               }

               ItemStack var11 = var0.getItemBySlot(ENTITY_SLOTS[var8]);
               var3[var8] = var11;
               var0.setItemSlot(ENTITY_SLOTS[var8], var10.copy());
            }

            var2.run();
         } finally {
            restore(var0, var3);
         }
      }
   }

   static void previewPlayerEquipment(PlayerModel<?> var0, PoseStack var1, MultiBufferSource var2, int var3, CrowdLoadouts.Profile var4) {
      if (var0 != null && var4 != null && CrowdLoadouts.hasAnyItem(var4)) {
         Minecraft var5 = Minecraft.getInstance();
         if (var5.level != null) {
            if (equipmentProxy == null || equipmentProxy.level() != var5.level) {
               equipmentProxy = new ArmorStand(EntityType.ARMOR_STAND, var5.level);
            }

            ArmorStand var6 = equipmentProxy;
            if (playerLayers == null) {
               playerLayers = new CrowdEquipmentRender.PlayerLayers(var5);
            }

            playerLayers.model = (PlayerModel)var0;
            withSingleProfile(var6, var4, () -> playerLayers.draw(var6, var1, var2, var3, false));
         }
      }
   }

   static void player(PlayerModel<?> var0, PoseStack var1, MultiBufferSource var2, int var3, Emitter var4, Ghost var5, boolean var6) {
      if (WorldSystem.showEquipment) {
         CrowdLoadouts.Profile var7 = CrowdRoster.equipment(var4, var5.idx());
         if (var4.equipment != null || var7 != null) {
            Minecraft var8 = Minecraft.getInstance();
            if (var8.level != null) {
               if (equipmentProxy == null || equipmentProxy.level() != var8.level) {
                  equipmentProxy = new ArmorStand(EntityType.ARMOR_STAND, var8.level);
               }

               ArmorStand var9 = equipmentProxy;
               ItemStack[] var10 = takeScratch();

               try {
                  if (equip(var9, var4, var7, var5.idx(), var10, var6)) {
                     if (playerLayers == null) {
                        playerLayers = new CrowdEquipmentRender.PlayerLayers(var8);
                     }

                     playerLayers.model = (PlayerModel)var0;
                     playerLayers.draw(var9, var1, var2, var3, false);
                     return;
                  }
               } finally {
                  restore(var9, var10);
               }
            }
         }
      }
   }

   private record GunKey(String item, CrowdLoadouts.Gun gun) {
   }

   private static final class PlayerLayers implements RenderLayerParent<LivingEntity, PlayerModel<LivingEntity>> {
      private final ItemInHandLayer<LivingEntity, PlayerModel<LivingEntity>> hands;
      private final HumanoidArmorLayer<LivingEntity, PlayerModel<LivingEntity>, HumanoidModel<LivingEntity>> armor;
      private final ElytraLayer<LivingEntity, PlayerModel<LivingEntity>> wings;
      private final CustomHeadLayer<LivingEntity, PlayerModel<LivingEntity>> head;
      private PlayerModel<LivingEntity> model;

      PlayerLayers(Minecraft var1) {
         EntityModelSet var2 = var1.getEntityModels();
         ItemInHandRenderer var3 = var1.getEntityRenderDispatcher().getItemInHandRenderer();
         this.hands = new ItemInHandLayer(this, var3);
         this.armor = new HumanoidArmorLayer(
            this,
            new HumanoidModel(var2.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
            new HumanoidModel(var2.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
            var1.getModelManager()
         );
         this.wings = new ElytraLayer(this, var2);
         this.head = new CustomHeadLayer(this, var2, var3);
      }

      public PlayerModel<LivingEntity> getModel() {
         return this.model;
      }

      public ResourceLocation getTextureLocation(LivingEntity var1) {
         return ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
      }

      void draw(ArmorStand var1, PoseStack var2, MultiBufferSource var3, int var4, boolean var5) {
         this.hands.render(var2, var3, var4, var1, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
         this.armor.render(var2, var3, var4, var1, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
         if (var5) {
            var2.pushPose();
         }

         try {
            if (var5) {
               this.model.body.translateAndRotate(var2);
            }

            this.wings.render(var2, var3, var4, var1, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
         } finally {
            if (var5) {
               var2.popPose();
            }
         }

         this.head.render(var2, var3, var4, var1, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
      }
   }
}
