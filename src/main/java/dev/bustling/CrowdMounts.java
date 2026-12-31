package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Saddleable;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat.Type;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.phys.Vec3;

final class CrowdMounts {
   private static final String GROUP_PREFIX = "__mount__:";
   private static final Vec3 PLAYER_VEHICLE_ATTACHMENT = new Vec3(0.0, 0.35, 0.0);
   static final List<CrowdMounts.Preset> PRESETS = List.of(
      new CrowdMounts.Preset("mount.preset.horse", new CrowdTeams.Mount("minecraft:horse"), Items.HORSE_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.donkey", new CrowdTeams.Mount("minecraft:donkey"), Items.DONKEY_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.mule", new CrowdTeams.Mount("minecraft:mule"), Items.MULE_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.camel", new CrowdTeams.Mount("minecraft:camel"), Items.CAMEL_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.skeleton_horse", new CrowdTeams.Mount("minecraft:skeleton_horse"), Items.SKELETON_HORSE_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.zombie_horse", new CrowdTeams.Mount("minecraft:zombie_horse"), Items.ZOMBIE_HORSE_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.llama", new CrowdTeams.Mount("minecraft:llama"), Items.LLAMA_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.pig", new CrowdTeams.Mount("minecraft:pig"), Items.PIG_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.strider", new CrowdTeams.Mount("minecraft:strider"), Items.STRIDER_SPAWN_EGG),
      new CrowdMounts.Preset("mount.preset.boat", new CrowdTeams.Mount("minecraft:boat", "{Type:\"oak\"}", null), Items.OAK_BOAT),
      new CrowdMounts.Preset("mount.preset.minecart", new CrowdTeams.Mount("minecraft:minecart"), Items.MINECART),
      new CrowdMounts.Preset("mount.preset.ravager", new CrowdTeams.Mount("minecraft:ravager"), Items.RAVAGER_SPAWN_EGG)
   );

   private CrowdMounts() {
   }

   static CrowdTeams.Mount fromStack(ItemStack var0) {
      if (var0 != null && !var0.isEmpty()) {
         Item var1 = var0.getItem();
         if (var1 instanceof SpawnEggItem var2) {
            EntityType var12 = var2.getType(var0.getTag());
            String var14 = MobLibrary.idOf(var12);
            if (!CrowdLoadouts.validItemId(var14)) {
               return null;
            } else {
               CompoundTag var15 = var0.getTag() != null && var0.getTag().contains("EntityTag", 10) ? var0.getTag().getCompound("EntityTag") : null;
               String var16 = var15 != null && !var15.isEmpty() ? var15.toString() : null;
               String var18 = var0.hasCustomHoverName() ? var0.getHoverName().getString() : null;
               return new CrowdTeams.Mount(var14, var16, var18);
            }
         } else if (var1 instanceof BoatItem) {
            ResourceLocation var11 = BuiltInRegistries.ITEM.getKey(var1);
            String var13 = var11.getPath();
            boolean var5 = var13.contains("_chest_");
            String var6 = null;

            Type[] var10;
            for (Type var7 : var10 = Type.values()) {
               if (var13.startsWith(var7.getSerializedName() + "_")) {
                  var6 = var7.getSerializedName();
                  break;
               }
            }

            String var17 = var5 ? "minecraft:chest_boat" : "minecraft:boat";
            String var19 = var6 == null ? null : "{Type:\"" + var6 + "\"}";
            String var20 = var0.hasCustomHoverName() ? var0.getHoverName().getString() : null;
            return new CrowdTeams.Mount(var17, var19, var20);
         } else if (var1 instanceof MinecartItem) {
            String var3 = BuiltInRegistries.ITEM.getKey(var1).toString();
            if (MobLibrary.byId(var3) == null) {
               var3 = "minecraft:minecart";
            }

            String var4 = var0.hasCustomHoverName() ? var0.getHoverName().getString() : null;
            return new CrowdTeams.Mount(var3, null, var4);
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static boolean canChoose(ItemStack var0) {
      return fromStack(var0) != null;
   }

   static String displayName(CrowdTeams.Mount var0) {
      if (var0 == null) {
         return Texts.tr("mount.none");
      } else if (var0.name() != null && !var0.name().isBlank()) {
         return var0.name();
      } else {
         if (YsmClientModels.isModelRow(var0.id())) {
            ClientSkinPacks.Listing var1 = ClientSkinPacks.listing(var0.id());
            if (var1 != null) {
               return var1.name();
            }
         }

         String var2 = MobLibrary.displayNameOf(var0.id());
         return var2 != null && !var2.isBlank() ? var2 : var0.id();
      }
   }

   static ItemStack icon(CrowdTeams.Mount var0) {
      if (var0 == null) {
         return ItemStack.EMPTY;
      } else {
         for (CrowdMounts.Preset var1 : PRESETS) {
            if (var1.mount().id().equals(var0.id())) {
               return new ItemStack(var1.icon());
            }
         }

         EntityType var3 = MobLibrary.byId(var0.id());
         if (var3 != null) {
            SpawnEggItem var4 = SpawnEggItem.byId(var3);
            if (var4 != null) {
               return new ItemStack(var4);
            }
         }

         if ("minecraft:chest_boat".equals(var0.id())) {
            return new ItemStack(Items.OAK_CHEST_BOAT);
         } else if ("minecraft:boat".equals(var0.id())) {
            return new ItemStack(Items.OAK_BOAT);
         } else if (var0.id().endsWith("minecart")) {
            ResourceLocation var5 = ResourceLocation.tryParse(var0.id());
            return var5 != null && BuiltInRegistries.ITEM.containsKey(var5)
               ? new ItemStack((ItemLike)BuiltInRegistries.ITEM.get(var5))
               : new ItemStack(Items.MINECART);
         } else {
            return new ItemStack(Items.SADDLE);
         }
      }
   }

   static Entity entity(CrowdData.Emitter var0, int var1, CrowdTeams.Mount var2) {
      if (var2 != null && var2.id() != null && var2.valid()) {
         String var3 = "__mount__:" + (var0 == null ? "preview" : var0.id);
         boolean var4 = var2.nbt() == null || var2.nbt().isBlank();
         String var5 = var4 ? "" : var2.nbt();
         if (var4 && Boolean.FALSE.equals(var2.saddle()) && ("minecraft:pig".equals(var2.id()) || "minecraft:strider".equals(var2.id()))) {
            var5 = "{Saddle:0b}";
         }

         Entity var6 = YsmClientModels.instance(var3, var1, var2.id(), var5);
         if (var6 == null) {
            return null;
         } else {
            var6.setCustomName(null);
            var6.setCustomNameVisible(false);
            applyGear(var6, var2, var4);
            return var6;
         }
      } else {
         return null;
      }
   }

   private static void applyGear(Entity var0, CrowdTeams.Mount var1, boolean var2) {
      boolean var3 = var1.saddle() != null ? var1.saddle() : var2;
      if (var0 instanceof AbstractHorse var4) {
         try {
            if (var4.isSaddled() != var3) {
               var4.getSlot(0).set(var3 ? new ItemStack(Items.SADDLE) : ItemStack.EMPTY);
            }
         } catch (Throwable var10) {
         }
      } else if (var3 && var0 instanceof Saddleable var5) {
         try {
            if (!var5.isSaddled() && var5.isSaddleable()) {
               var5.equipSaddle(null);
            }
         } catch (Throwable var9) {
         }
      }

      if (var0 instanceof AbstractHorse var6) {
         try {
            ItemStack var7 = armorStack(var1);
            boolean var8 = !var7.isEmpty() && var6.isArmor(var7);
            if (var8) {
               ItemStack cur = var6 instanceof Horse h ? h.getArmor() : var6.getSlot(1).get();
               if (!ItemStack.matches(cur, var7)) {
                  var6.getSlot(1).set(var7);
               }
            } else if (var2 || var1.armor() != null) {
               ItemStack cur = var6 instanceof Horse h ? h.getArmor() : var6.getSlot(1).get();
               if (!cur.isEmpty()) {
                  var6.getSlot(1).set(ItemStack.EMPTY);
               }
            }
         } catch (Throwable var12) {
         }
      }

      if (var0 instanceof AbstractChestedHorse var13) {
         try {
            boolean var14 = Boolean.TRUE.equals(var1.chest());
            if ((var2 || var1.chest() != null) && var13.hasChest() != var14) {
               var13.setChest(var14);
            }
         } catch (Throwable var11) {
         }
      }
   }

   static ItemStack armorStack(CrowdTeams.Mount var0) {
      if (var0 != null && var0.armor() != null) {
         ItemStack var1 = CrowdEquipmentRender.item(var0.armor());
         if (var1 != null && !var1.isEmpty()) {
            ItemStack var2 = var1.copy();
            if (var0.armorColor() != null) {
               if (var2.getItem() instanceof DyeableLeatherItem dli) dli.setColor(var2, var0.armorColor()); else var2.getOrCreateTagElement("display").putInt("color", var0.armorColor());
            }

            return var2;
         } else {
            return ItemStack.EMPTY;
         }
      } else {
         return ItemStack.EMPTY;
      }
   }

   static Integer armorColor(ItemStack var0) {
      if (var0 != null && !var0.isEmpty()) {
         if (var0.getItem() instanceof DyeableLeatherItem dli && dli.hasCustomColor(var0)) return dli.getColor(var0) & 16777215;
         CompoundTag d = var0.getTagElement("display");
         return d != null && d.contains("color", 99) ? d.getInt("color") & 16777215 : null;
      } else {
         return null;
      }
   }

   static boolean supportsSaddle(Entity var0) {
      return var0 instanceof Saddleable;
   }

   static boolean supportsArmor(Entity var0) {
      return var0 instanceof AbstractHorse var1
         && (var1.isArmor(new ItemStack(Items.IRON_HORSE_ARMOR)) || var1.isArmor(new ItemStack(Items.RED_CARPET)));
   }

   static boolean acceptsArmor(Entity var0, ItemStack var1) {
      return var0 instanceof AbstractHorse var2 && var1 != null && !var1.isEmpty() && var2.isArmor(var1);
   }

   static boolean supportsChest(Entity var0, CrowdTeams.Mount var1) {
      return var0 instanceof AbstractChestedHorse || var1 != null && ("minecraft:boat".equals(var1.id()) || "minecraft:chest_boat".equals(var1.id()));
   }

   static boolean hasSaddle(CrowdTeams.Mount var0, Entity var1) {
      if (var0 == null || !supportsSaddle(var1)) {
         return false;
      } else {
         return var0.saddle() != null ? var0.saddle() : var0.nbt() == null || var0.nbt().isBlank() || ((Saddleable)var1).isSaddled();
      }
   }

   static boolean hasChest(CrowdTeams.Mount var0, Entity var1) {
      if (var0 == null || !supportsChest(var1, var0)) {
         return false;
      } else {
         return "minecraft:chest_boat".equals(var0.id()) ? true : Boolean.TRUE.equals(var0.chest());
      }
   }

   static List<ItemStack> quickArmorChoices(Entity var0) {
      if (var0 instanceof Mob var1) {
         ArrayList var2 = new ArrayList();
         Item[] var3 = new Item[]{
            Items.LEATHER_HORSE_ARMOR,
            Items.IRON_HORSE_ARMOR,
            Items.GOLDEN_HORSE_ARMOR,
            Items.DIAMOND_HORSE_ARMOR,
            Items.WHITE_CARPET,
            Items.RED_CARPET,
            Items.ORANGE_CARPET,
            Items.YELLOW_CARPET,
            Items.LIME_CARPET,
            Items.CYAN_CARPET,
            Items.BLUE_CARPET,
            Items.PURPLE_CARPET,
            Items.BLACK_CARPET
         };

         for (Item var4 : var3) {
            ItemStack var8 = new ItemStack(var4);
            if (var1 instanceof AbstractHorse h && h.isArmor(var8)) {
               var2.add(var8);
            }
         }

         return List.copyOf(var2);
      } else {
         return List.of();
      }
   }

   static CrowdTeams.Mount sanitizeGear(CrowdTeams.Mount var0, Entity var1) {
      if (var0 != null && var1 != null) {
         Boolean var2 = supportsSaddle(var1) ? var0.saddle() : null;
         ItemStack var3 = armorStack(var0);
         String var4 = acceptsArmor(var1, var3) ? var0.armor() : null;
         Integer var5 = var4 == null ? null : var0.armorColor();
         Boolean var6 = supportsChest(var1, var0) && !"minecraft:boat".equals(var0.id()) && !"minecraft:chest_boat".equals(var0.id()) ? var0.chest() : null;
         return new CrowdTeams.Mount(var0.id(), var0.nbt(), var0.name(), var0.offset(), var2, var4, var5, var6);
      } else {
         return var0;
      }
   }

   static Vec3 playerMountOffset(CrowdData.Emitter var0, CrowdSampler.Ghost var1, CrowdTeams.Mount var2) {
      Entity var3 = entity(var0, var1.idx(), var2);
      return var3 == null ? null : riderOffset(var3, null, var2, var1);
   }

   static void renderPlayerMount(PoseStack var0, MultiBufferSource var1, int var2, CrowdData.Emitter var3, CrowdSampler.Ghost var4, CrowdTeams.Mount var5) {
      Entity var6 = entity(var3, var4.idx(), var5);
      if (var6 != null) {
         Minecraft var7 = Minecraft.getInstance();
         float var8 = var4.size() / 2.0F;
         float var9 = var8 > 1.0E-4F ? 1.0F / var8 : 1.0F;
         var0.pushPose();

         try {
            var0.translate(0.0, 1.501, 0.0);
            var0.scale(-var9, -var9, var9);
            var0.mulPose(Axis.YP.rotation((float) Math.PI));
            animateAndRender(var7.getEntityRenderDispatcher(), var6, 0.0F, var0, var1, var2, var3, var4);
         } finally {
            var0.popPose();
         }
      }
   }

   static void animateAndRender(
      EntityRenderDispatcher var0, Entity var1, float var2, PoseStack var3, MultiBufferSource var4, int var5, CrowdData.Emitter var6, CrowdSampler.Ghost var7
   ) {
      animateMount(var1, var6, var7);
      float var8 = var1 instanceof LivingEntity var9 ? var9.yHeadRot : 0.0F;
      float var10 = var1 instanceof LivingEntity var11 ? var11.getXRot() : 0.0F;

      try {
         if (var1 instanceof LivingEntity var12) {
            CrowdNavigation.MotionPose var13 = var6 == null ? null : CrowdNavigation.motionPose(var6, var7.idx());
            float var14 = var13 == null ? 0.0F : var13.turn;
            float var15 = Compat1201.clamp(var7.move(), 0.0F, 1.0F);
            var12.yHeadRot = var12.yHeadRotO = var14 * 14.0F;
            var12.setXRot((float)Math.sin(var7.gait()) * 3.5F * var15);
            var12.xRotO = var12.getXRot();
         }

         RenderPolicy.render(var0, var1, 0.0, 0.0, 0.0, 0.0F, var2, var3, var4, var5);
      } finally {
         if (var1 instanceof LivingEntity var17) {
            var17.yHeadRot = var17.yHeadRotO = var8;
            var17.setXRot(var10);
            var17.xRotO = var10;
         }
      }
   }

   static void animateMount(Entity var0, CrowdData.Emitter var1, CrowdSampler.Ghost var2) {
      float var3 = var2.move();
      boolean var4 = CrowdWater.floating(var3);
      float var5 = CrowdWater.swimBlend(var3);
      float var6 = var4 ? var5 : Math.max(0.0F, var3);
      CrowdSampler.Ghost var7 = var6 == var3
         ? var2
         : new CrowdSampler.Ghost(var2.x(), var2.y(), var2.z(), var2.yaw(), var2.alpha(), var2.size(), var2.color(), var2.idx(), var2.gait(), var6);
      boolean var8 = !var4 && (var1 == null || CrowdNavigation.grounded(var1, var2.idx()));
      if (var0.onGround() != var8) {
         var0.setOnGround(var8);
      }

      if (var0.isSwimming() != var5 > 0.1F) {
         var0.setSwimming(var5 > 0.1F);
      }

      boolean var9 = !var4 && CrowdPace.runBlend(var3) > 0.25F;
      if (var0.isSprinting() != var9) {
         var0.setSprinting(var9);
      }

      MobMotion.animate(var0, var1, var7);
   }

   static Vec3 riderOffset(Entity var0, Entity var1, CrowdTeams.Mount var2, CrowdSampler.Ghost var3) {
      if (var0 == null) {
         return Vec3.ZERO;
      } else {
         double var4 = var0.getX();
         double var6 = var0.getY();
         double var8 = var0.getZ();
         float var10 = var0.getYRot();
         float var11 = var0.yRotO;
         var0.setPos(0.0, 0.0, 0.0);
         var0.setYRot(0.0F);
         var0.yRotO = 0.0F;

         Vec3 var12;
         try {
            Entity var13 = var1 != null ? var1 : var0;
            var12 = new Vec3(0.0, var0.getPassengersRidingOffset(), 0.0);
         } catch (Throwable var23) {
            var12 = new Vec3(0.0, var0.getBbHeight() * 0.72, 0.0);
         } finally {
            var0.setPos(var4, var6, var8);
            var0.setYRot(var10);
            var0.yRotO = var11;
         }

         Vec3 var26 = PLAYER_VEHICLE_ATTACHMENT;
         if (var1 != null) {
            try {
               var26 = new Vec3(0.0, -var1.getMyRidingOffset(), 0.0);
            } catch (Throwable var25) {
               var26 = var1 instanceof Player ? PLAYER_VEHICLE_ATTACHMENT : Vec3.ZERO;
            }
         }

         double var14 = Compat1201.clamp(var3.move(), 0.0F, 1.0F);
         double var16 = 0.025 * var14 * Math.abs(Math.sin(var3.gait()));
         double var18 = var2 != null && var2.offset() != null ? var2.offset() : 0.0;
         return new Vec3(var12.x - var26.x, var12.y - var26.y + var16 + var18, var12.z - var26.z);
      }
   }

   static void withMountedVehicle(LivingEntity rider, Entity mount, Runnable render) {
      if (mount == null || !(rider instanceof dev.bustling.mixin.VehicleAccessor access)
              || YsmClientModels.isCrowdPlayer(rider)) {
         render.run();
         return;
      }
      Entity previous = access.bustling$getVehicle();
      try {
         access.bustling$setVehicle(mount);
         render.run();
      } finally {
         access.bustling$setVehicle(previous);
      }
   }

   record Preset(String key, CrowdTeams.Mount mount, Item icon) {
   }
}
