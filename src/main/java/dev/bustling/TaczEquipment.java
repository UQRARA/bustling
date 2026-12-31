package dev.bustling;

import dev.bustling.OpenWeaponsClient.WeaponVisual;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;

final class TaczEquipment {
   private static final String API = "com.tacz.guns.api.item.";
   private static final String[] SLOTS = new String[]{"SCOPE", "MUZZLE", "STOCK", "GRIP", "LASER", "EXTENDED_MAG"};
   private static boolean checked;
   private static TaczEquipment.Bindings api;
   private static boolean combatChecked;
   private static TaczEquipment.CombatApi combatApi;
   private static final ArmorStand[] SOUND_PROXIES = new ArmorStand[8];
   private static int soundProxyCursor;
   private static final AtomicInteger VISUAL_BULLET_IDS = new AtomicInteger(-7000000);
   private static boolean ysmSyncChecked;
   private static TaczEquipment.YsmSyncApi ysmSyncApi;

   private TaczEquipment() {
   }

   static boolean isNativeTaczGun(ItemStack var0) {
      if (var0 != null && !var0.isEmpty() && !WorldSystem.isCompatDisabled("tacz")) {
         TaczEquipment.Bindings var1 = bindings();
         return var1 != null && var1.gun.isInstance(var0.getItem());
      } else {
         return false;
      }
   }

   static boolean isGunItem(ItemStack var0) {
      if (var0 == null || var0.isEmpty()) {
         return false;
      } else {
         return isNativeTaczGun(var0) ? true : OpenWeapons.isFirearmStack(var0);
      }
   }

   static TaczEquipment.GunSpec queryCombatSpec(ItemStack var0) {
      if (var0 == null || var0.isEmpty()) {
         return null;
      } else if (isNativeTaczGun(var0)) {
         TaczEquipment.Bindings var1 = bindings();
         TaczEquipment.CombatApi var2 = combatBindings();
         if (var1 != null && var2 != null) {
            try {
               if (var1.gunId.invoke(var0.getItem(), var0) instanceof ResourceLocation var4
                  && var2.getCommonGunIndex.invoke(null, var4) instanceof Optional var6
                  && var6.isPresent()) {
                  Object var7 = var6.get();
                  Object var8 = var2.indexGetGunData.invoke(var7);
                  Object var9 = var2.gunGetBulletData.invoke(var8);
                  float var10 = ((Number)var2.bulletGetSpeed.invoke(var9)).floatValue();
                  ResourceLocation var11 = var2.gunGetAmmoId.invoke(var8) instanceof ResourceLocation var12 ? var12 : null;
                  ResourceLocation var24 = var1.displayId.invoke(var0.getItem(), var0) instanceof ResourceLocation var25
                     ? var25
                     : Compat1201.rl("tacz", "default");
                  Object var26 = null;
                  float[] var27 = null;
                  ResourceLocation var15 = null;
                  float var16 = 0.65F;
                  if (var2.getGunDisplay.invoke(null, var0) instanceof Optional var18 && var18.isPresent()) {
                     var26 = var18.get();
                     if (var2.displayTracerColor.invoke(var26) instanceof float[] var20 && var20.length >= 3) {
                        var27 = var20;
                     }

                     Object var28 = var2.displayMuzzleFlash.invoke(var26);
                     if (var28 != null) {
                        if (var2.muzzleGetTexture.invoke(var28) instanceof ResourceLocation var21) {
                           var15 = var21;
                        }

                        var16 = Math.max(0.15F, ((Number)var2.muzzleGetScale.invoke(var28)).floatValue());
                     }
                  }

                  return new TaczEquipment.GunSpec(var10, var4, var11, var24, var15, var16, var27, var26, var8);
               }
            } catch (RuntimeException | LinkageError | ReflectiveOperationException var23) {
            }
         }

         return null;
      } else {
         return OpenWeaponsClient.queryOpenGunSpec(var0);
      }
   }

   static boolean playShootSound(ClientLevel var0, double var1, double var3, double var5, TaczEquipment.GunSpec var7) {
      if (var0 != null && var7 != null) {
         if (var7.display() instanceof WeaponVisual var11) {
            return OpenWeaponsClient.playOpenShootSound(var0, var1, var3, var5, var11);
         } else if (var7.display() != null && var7.gunData() != null) {
            TaczEquipment.CombatApi var8 = combatBindings();
            if (var8 != null && var8.playShootSound != null) {
               try {
                  ArmorStand var12 = ensureProxy(var0, var1, var3, var5);
                  var8.playShootSound.invoke(null, var12, var7.display(), var7.gunData());
                  return true;
               } catch (RuntimeException | LinkageError | ReflectiveOperationException var10) {
                  return false;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   static boolean playReloadSound(ClientLevel var0, double var1, double var3, double var5, TaczEquipment.GunSpec var7) {
      if (var0 != null && var7 != null) {
         if (var7.display() instanceof WeaponVisual var11) {
            return OpenWeaponsClient.playOpenReloadSound(var0, var1, var3, var5, var11);
         } else if (var7.display() == null) {
            return false;
         } else {
            TaczEquipment.CombatApi var8 = combatBindings();
            if (var8 != null && var8.playReloadSound != null) {
               try {
                  ArmorStand var12 = ensureProxy(var0, var1, var3, var5);
                  var8.playReloadSound.invoke(null, var12, var7.display(), Boolean.TRUE);
                  return true;
               } catch (RuntimeException | LinkageError | ReflectiveOperationException var10) {
                  return false;
               }
            } else {
               return false;
            }
         }
      } else {
         return false;
      }
   }

   static boolean spawnVisualBullet(ClientLevel var0, double var1, double var3, double var5, Vec3 var7, int var8, TaczEquipment.GunSpec var9) {
      if (var0 != null && var9 != null) {
         if (var9.display() instanceof WeaponVisual var19) {
            return OpenWeaponsClient.spawnOpenTracer(var0, var1, var3, var5, var7, var8, var19);
         } else if (var9.gunId() != null && var9.ammoId() != null) {
            TaczEquipment.CombatApi var10 = combatBindings();
            if (var10 != null && var10.bulletType != null && var10.bulletCtor != null) {
               try {
                  if (var10.bulletCtor.newInstance(var10.bulletType, var1, var3, var5, var0) instanceof Entity var12) {
                     int var13 = VISUAL_BULLET_IDS.decrementAndGet();
                     if (var13 < -1900000000) {
                        VISUAL_BULLET_IDS.compareAndSet(var13, -7000000);
                     }

                     var12.setId(var13);
                     var10.fAmmoId.set(var12, var9.ammoId());
                     var10.fGunId.set(var12, var9.gunId());
                     var10.fDisplayId.set(var12, var9.displayId());
                     var10.fTracer.setBoolean(var12, true);
                     var10.fLife.setInt(var12, Math.max(2, var8));
                     var10.fGravity.setFloat(var12, 0.0F);
                     var10.fFriction.setFloat(var12, 0.0F);
                     var12.setDeltaMovement(var7);
                     double var14 = var7.horizontalDistance();
                     float var16 = (float)(Mth.atan2(var7.x, var7.z) * 180.0F / (float)Math.PI);
                     float var17 = (float)(Mth.atan2(var7.y, var14) * 180.0F / (float)Math.PI);
                     var12.setYRot(var16);
                     var12.yRotO = var16;
                     var12.setXRot(var17);
                     var12.xRotO = var17;
                     var0.putNonPlayerEntity(var12.getId(), var12);
                     return true;
                  } else {
                     return false;
                  }
               } catch (RuntimeException | LinkageError | ReflectiveOperationException var18) {
                  return false;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   static void spawnBulletHoleParticle(ClientLevel var0, BlockHitResult var1, TaczEquipment.GunSpec var2) {
      if (var0 != null && var1 != null && var2 != null) {
         if (var2.display() instanceof WeaponVisual var8) {
            OpenWeaponsClient.spawnOpenBulletHole(var0, var1, var8);
         } else if (var2.ammoId() != null && var2.gunId() != null) {
            TaczEquipment.CombatApi var3 = combatBindings();
            if (var3 != null && var3.holeCtor != null) {
               try {
                  if (var3.holeCtor
                     .newInstance(var1.getDirection(), var1.getBlockPos(), var2.ammoId().toString(), var2.gunId().toString(), var2.displayId().toString()) instanceof ParticleOptions var5
                     )
                   {
                     Vec3 var6 = var1.getLocation();
                     var0.addParticle(var5, var6.x, var6.y, var6.z, 0.0, 0.0, 0.0);
                  }
               } catch (RuntimeException | LinkageError | ReflectiveOperationException var7) {
               }
            }
         }
      }
   }

   static boolean isVisualBullet(Entity var0) {
      return var0 != null && var0.getId() <= -7000000;
   }

   static void syncCrowdPlayerState(LivingEntity var0, boolean var1, boolean var2, boolean var3, boolean var4, long var5) {
      if (var0 != null && !CompatState.off("tacz") && ModList.get().isLoaded("tacz")) {
         TaczEquipment.YsmSyncApi var7 = ysmSyncBindings();
         if (var7 != null) {
            try {
               var7.setValue.invoke(var7.aimProgressKey, var0, var1 && var2 && !var4 ? 1.0F : 0.0F);
               var7.setValue.invoke(var7.isAimingKey, var0, var1 && var2 && !var4);
               var7.setValue.invoke(var7.shootCooldownKey, var0, var1 && var3 && !var4 ? 120L : 0L);
               Object var8 = var7.reloadStateCtor.newInstance();
               if (var1 && var4) {
                  var7.reloadSetType.invoke(var8, var7.reloadFeedingType);
                  var7.reloadSetCountDown.invoke(var8, Math.max(50L, var5 * 50L));
               } else {
                  var7.reloadSetType.invoke(var8, var7.notReloadingType);
                  var7.reloadSetCountDown.invoke(var8, -1L);
               }

               var7.setValue.invoke(var7.reloadStateKey, var0, var8);
            } catch (RuntimeException | LinkageError | ReflectiveOperationException var9) {
            }
         }
      }
   }

   private static ArmorStand ensureProxy(ClientLevel var0, double var1, double var3, double var5) {
      int var7 = soundProxyCursor++ & SOUND_PROXIES.length - 1;
      ArmorStand var8 = SOUND_PROXIES[var7];
      if (var8 == null || var8.level() != var0) {
         var8 = new ArmorStand(EntityType.ARMOR_STAND, var0);
         SOUND_PROXIES[var7] = var8;
      }

      var8.setPos(var1, var3, var5);
      return var8;
   }

   private static TaczEquipment.Bindings bindings() {
      if (checked) {
         return api;
      } else {
         checked = true;

         try {
            if (!ModList.get().isLoaded("tacz")) {
               return null;
            }
         } catch (Throwable var2) {
            return null;
         }

         try {
            api = TaczEquipment.Bindings.load();
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var1) {
            Bustling.LOGGER.warn("Optional TaCZ equipment API unavailable", var1);
         }

         return api;
      }
   }

   static CrowdLoadouts.Gun capture(ItemStack var0, Provider var1) {
      if (WorldSystem.isCompatDisabled("tacz")) {
         return null;
      } else {
         TaczEquipment.Bindings var2 = bindings();
         if (var2 != null && var2.gun.isInstance(var0.getItem())) {
            Item var3 = var0.getItem();

            try {
               String var4 = id(var2.gunId.invoke(var3, var0));
               if (var4 == null) {
                  return null;
               } else {
                  String var5 = id(var2.displayId.invoke(var3, var0));
                  if ("tacz:default".equals(var5)) {
                     var5 = null;
                  }

                  LinkedHashMap var6 = new LinkedHashMap();

                  for (Entry var8 : var2.slots.entrySet()) {
                     String var9 = id(var2.attachmentId.invoke(var3, var0, var8.getValue()));
                     if (var9 != null) {
                        ItemStack var10 = (ItemStack)var2.attachment.invoke(var3, var1, var0, var8.getValue());
                        String var11 = var2.attachmentType.isInstance(var10.getItem()) ? id(var2.attachmentSkin.invoke(var10.getItem(), var10)) : null;
                        if ("tacz:default".equals(var11)) {
                           var11 = null;
                        }

                        var6.put((String)var8.getKey(), new CrowdLoadouts.Attachment(var9, var11));
                     }
                  }

                  return new CrowdLoadouts.Gun(var4, var5, var6.isEmpty() ? null : Map.copyOf(var6));
               }
            } catch (RuntimeException | LinkageError | ReflectiveOperationException var12) {
               unavailable(var12);
               return null;
            }
         } else {
            return null;
         }
      }
   }

   private static ResourceLocation validId(String value){
      var id=value==null?null:ResourceLocation.tryParse(value);
      if(id==null)throw new IllegalArgumentException("Invalid equipment id");
      return id;
   }
   static void clearSoundProxies(){java.util.Arrays.fill(SOUND_PROXIES,null);soundProxyCursor=0;}
   static ItemStack rebuild(ItemStack var0, CrowdLoadouts.Gun var1, Provider var2) {
      if (WorldSystem.isCompatDisabled("tacz")) {
         return null;
      } else {
         TaczEquipment.Bindings var3 = bindings();
         if (var3 != null && var0 != null && var3.gun.isInstance(var0.getItem())) {
            ItemStack var4 = var0.copy();
            Item var5 = var4.getItem();

            try {
               var3.setGunId.invoke(var5, var4, validId(var1.id()));
               if (var1.display() != null) {
                  var3.setDisplayId.invoke(var5, var4, validId(var1.display()));
               }

               if (var1.attachments() != null) {
                  for (Entry var7 : var1.attachments().entrySet()) {
                     if (var3.slots.containsKey(var7.getKey())) {
                        Object var8 = var3.builder.invoke(null);
                        var3.builderId.invoke(var8, validId(((CrowdLoadouts.Attachment)var7.getValue()).id()));
                        if (((CrowdLoadouts.Attachment)var7.getValue()).skin() != null) {
                           var3.builderSkin.invoke(var8, validId(((CrowdLoadouts.Attachment)var7.getValue()).skin()));
                        }

                        ItemStack var9 = (ItemStack)var3.build.invoke(var8);
                        var3.install.invoke(var5, var2, var4, var9);
                     }
                  }
               }

               return var4;
            } catch (RuntimeException | LinkageError | ReflectiveOperationException var10) {
               Bustling.LOGGER.debug("Skipped invalid gun data",var10);
               return null;
            }
         } else {
            return null;
         }
      }
   }

   private static String id(Object var0) {
      if (var0 instanceof ResourceLocation var1 && (!var1.getNamespace().equals("tacz") || !var1.getPath().equals("empty"))) {
         String var2 = var1.toString();
         return CrowdLoadouts.validItemId(var2) ? var2 : null;
      } else {
         return null;
      }
   }

   private static void unavailable(Throwable var0) {
      api = null;
      Bustling.LOGGER.warn("Disabled optional TaCZ equipment data after an API error", var0);
   }

   private static TaczEquipment.CombatApi combatBindings() {
      if (combatChecked) {
         return combatApi;
      } else {
         combatChecked = true;

         try {
            if (!ModList.get().isLoaded("tacz")) {
               return null;
            }
         } catch (Throwable var2) {
            return null;
         }

         try {
            combatApi = TaczEquipment.CombatApi.load();
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var1) {
            Bustling.LOGGER.warn("Optional TaCZ combat API unavailable", var1);
         }

         return combatApi;
      }
   }

   private static TaczEquipment.YsmSyncApi ysmSyncBindings() {
      if (ysmSyncChecked) {
         return ysmSyncApi;
      } else {
         ysmSyncChecked = true;

         try {
            if (!ModList.get().isLoaded("tacz")) {
               return null;
            }
         } catch (Throwable var2) {
            return null;
         }

         try {
            ysmSyncApi = TaczEquipment.YsmSyncApi.load();
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var1) {
            Bustling.LOGGER.warn("Optional TaCZ YSM sync bridge unavailable", var1);
         }

         return ysmSyncApi;
      }
   }

   private record Bindings(
      Class<?> gun,
      Class<?> attachmentType,
      Method gunId,
      Method displayId,
      Method setGunId,
      Method setDisplayId,
      Method attachmentId,
      Method attachment,
      Method attachmentSkin,
      Method install,
      Method builder,
      Method builderId,
      Method builderSkin,
      Method build,
      Map<String, Object> slots
   ) {
      static TaczEquipment.Bindings load() throws ReflectiveOperationException {
         Class var0 = Class.forName("com.tacz.guns.api.item.IGun");
         Class var1 = Class.forName("com.tacz.guns.api.item.IAttachment");
         Class var2 = Class.forName("com.tacz.guns.api.item.attachment.AttachmentType");
         Class var3 = Class.forName("com.tacz.guns.api.item.builder.AttachmentItemBuilder");
         LinkedHashMap var4 = new LinkedHashMap();

         for (String var8 : TaczEquipment.SLOTS) {
            var4.put(var8, var2.getField(var8).get(null));
         }

         return new TaczEquipment.Bindings(
            var0,
            var1,
            var0.getMethod("getGunId", ItemStack.class),
            var0.getMethod("getGunDisplayId", ItemStack.class),
            var0.getMethod("setGunId", ItemStack.class, ResourceLocation.class),
            var0.getMethod("setGunDisplayId", ItemStack.class, ResourceLocation.class),
            var0.getMethod("getAttachmentId", ItemStack.class, var2),
            var0.getMethod("getAttachment", Provider.class, ItemStack.class, var2),
            var1.getMethod("getSkinId", ItemStack.class),
            var0.getMethod("installAttachment", Provider.class, ItemStack.class, ItemStack.class),
            var3.getMethod("create"),
            var3.getMethod("setId", ResourceLocation.class),
            var3.getMethod("setSkinId", ResourceLocation.class),
            var3.getMethod("build"),
            var4
         );
      }
   }

   private record CombatApi(
      Method getCommonGunIndex,
      Method getGunDisplay,
      Method indexGetGunData,
      Method gunGetBulletData,
      Method gunGetAmmoId,
      Method bulletGetSpeed,
      Method displayTracerColor,
      Method displayMuzzleFlash,
      Method muzzleGetTexture,
      Method muzzleGetScale,
      Method playShootSound,
      Method playReloadSound,
      Object bulletType,
      Constructor<?> bulletCtor,
      Field fAmmoId,
      Field fGunId,
      Field fDisplayId,
      Field fTracer,
      Field fLife,
      Field fGravity,
      Field fFriction,
      Constructor<?> holeCtor
   ) {
      static TaczEquipment.CombatApi load() throws ReflectiveOperationException {
         Class var0 = Class.forName("com.tacz.guns.api.TimelessAPI");
         Class var1 = Class.forName("com.tacz.guns.resource.index.CommonGunIndex");
         Class var2 = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData");
         Class var3 = Class.forName("com.tacz.guns.resource.pojo.data.gun.BulletData");
         Class var4 = Class.forName("com.tacz.guns.client.resource.GunDisplayInstance");
         Class var5 = Class.forName("com.tacz.guns.client.resource.pojo.display.gun.MuzzleFlash");
         Class var6 = Class.forName("com.tacz.guns.client.sound.SoundPlayManager");
         Class var7 = Class.forName("com.tacz.guns.entity.EntityKineticBullet");
         Class var8 = Class.forName("com.tacz.guns.particles.BulletHoleOption");
         Object var9 = var7.getField("TYPE").get(null);
         Constructor var10 = var7.getConstructor(EntityType.class, double.class, double.class, double.class, Level.class);
         Field var11 = field(var7, "ammoId");
         Field var12 = field(var7, "gunId");
         Field var13 = field(var7, "gunDisplayId");
         Field var14 = field(var7, "isTracerAmmo");
         Field var15 = field(var7, "life");
         Field var16 = field(var7, "gravity");
         Field var17 = field(var7, "friction");
         Constructor var18 = var8.getConstructor(Direction.class, BlockPos.class, String.class, String.class, String.class);
         return new TaczEquipment.CombatApi(
            var0.getMethod("getCommonGunIndex", ResourceLocation.class),
            var0.getMethod("getGunDisplay", ItemStack.class),
            var1.getMethod("getGunData"),
            var2.getMethod("getBulletData"),
            var2.getMethod("getAmmoId"),
            var3.getMethod("getSpeed"),
            var4.getMethod("getTracerColor"),
            var4.getMethod("getMuzzleFlash"),
            var5.getMethod("getTexture"),
            var5.getMethod("getScale"),
            var6.getMethod("playShootSound", LivingEntity.class, var4, var2),
            var6.getMethod("playReloadSound", LivingEntity.class, var4, boolean.class),
            var9,
            var10,
            var11,
            var12,
            var13,
            var14,
            var15,
            var16,
            var17,
            var18
         );
      }

      private static Field field(Class<?> var0, String var1) throws NoSuchFieldException {
         Field var2 = var0.getDeclaredField(var1);
         var2.setAccessible(true);
         return var2;
      }
   }

   record GunSpec(
      float speed,
      ResourceLocation gunId,
      ResourceLocation ammoId,
      ResourceLocation displayId,
      ResourceLocation muzzleTexture,
      float muzzleScale,
      float[] tracerColor,
      Object display,
      Object gunData
   ) {
   }

   private record YsmSyncApi(
      Object aimProgressKey,
      Object isAimingKey,
      Object shootCooldownKey,
      Object reloadStateKey,
      Method setValue,
      Constructor<?> reloadStateCtor,
      Method reloadSetType,
      Method reloadSetCountDown,
      Object notReloadingType,
      Object reloadFeedingType
   ) {
      static TaczEquipment.YsmSyncApi load() throws ReflectiveOperationException {
         Class var0 = Class.forName("com.tacz.guns.entity.sync.ModSyncedEntityData");
         Class var1 = Class.forName("com.tacz.guns.entity.sync.core.SyncedDataKey");
         Class var2 = Class.forName("com.tacz.guns.api.entity.ReloadState");
         Class var3 = Class.forName("com.tacz.guns.api.entity.ReloadState$StateType");
         return new TaczEquipment.YsmSyncApi(
            var0.getField("AIMING_PROGRESS_KEY").get(null),
            var0.getField("IS_AIMING_KEY").get(null),
            var0.getField("SHOOT_COOL_DOWN_KEY").get(null),
            var0.getField("RELOAD_STATE_KEY").get(null),
            var1.getMethod("setValue", Entity.class, Object.class),
            var2.getConstructor(),
            var2.getMethod("setStateType", var3),
            var2.getMethod("setCountDown", long.class),
            var3.getField("NOT_RELOADING").get(null),
            var3.getField("EMPTY_RELOAD_FEEDING").get(null)
         );
      }
   }
}
