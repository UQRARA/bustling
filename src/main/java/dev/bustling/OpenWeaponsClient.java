package dev.bustling;

import dev.bustling.OpenWeapons.Kind;
import dev.bustling.OpenWeapons.WeaponRule;
import dev.bustling.TaczEquipment.GunSpec;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

final class OpenWeaponsClient {
   private record Variant(ResourceLocation id, net.minecraft.nbt.CompoundTag data) {}
   private static final ConcurrentHashMap<Variant,GunSpec> VISUAL_CACHE = new ConcurrentHashMap<>();
   private static volatile int seenRevision = -1;

   private OpenWeaponsClient() {
   }

   static GunSpec queryOpenGunSpec(ItemStack var0) {
      if (!OpenWeapons.config().enabled || var0 == null || var0.isEmpty()) {
         return null;
      } else if (OpenWeapons.isNativeTaczGun(var0)) {
         return null;
      } else {
         ResourceLocation var1 = BuiltInRegistries.ITEM.getKey(var0.getItem());
         if (var1 == null) {
            return null;
         } else {
            String var2 = var1.toString();
            if (!"minecraft:bow".equals(var2) && !"minecraft:crossbow".equals(var2) && !"minecraft:trident".equals(var2)) {
               Kind var3 = OpenWeapons.classify(var2, var0, var0.getItem());
               if (var3 != Kind.FIREARM) {
                  return null;
               } else {
                  int var4 = OpenWeapons.configRevision();
                  if (var4 != seenRevision) {
                     VISUAL_CACHE.clear();
                     seenRevision = var4;
                  }

                  var lookup = new Variant(var1, var0.getTag());
                  GunSpec cached = VISUAL_CACHE.get(lookup);
                  if (cached != null) return cached;
                  if (VISUAL_CACHE.size() >= 1024) VISUAL_CACHE.clear();
                  var visual = buildVisual(var2, var0, var3);
                  GunSpec spec = new GunSpec(visual.speed(), var1, var1, var1, null, .55f, visual.tracerColor().clone(), visual, null);
                  var tagCopy = var0.getTag() == null ? null : var0.getTag().copy();
                  VISUAL_CACHE.put(new Variant(var1, tagCopy), spec);
                  return spec;
               }
            } else {
               return null;
            }
         }
      }
   }

   private static OpenWeaponsClient.WeaponVisual buildVisual(String var0, ItemStack var1, Kind var2) {
      WeaponRule var3 = OpenWeapons.matchWeaponRule(var0, var1);
      SoundEvent var4 = null;
      SoundEvent var5 = null;
      if (var3 != null && var3.shootSound != null && !var3.shootSound.isBlank()) {
         var4 = resolveSound(var3.shootSound);
      }

      if (var4 == null) {
         var4 = findModShootSound(var0);
      }

      if (var4 == null) {
         if (var2 == Kind.BOW) {
            var4 = !(var1.getItem() instanceof CrossbowItem) && !var0.toLowerCase(Locale.ROOT).contains("crossbow")
               ? SoundEvents.ARROW_SHOOT
               : SoundEvents.CROSSBOW_SHOOT;
         } else {
            var4 = SoundEvents.FIREWORK_ROCKET_BLAST;
         }
      }

      if (var3 != null && var3.reloadSound != null && !var3.reloadSound.isBlank()) {
         var5 = resolveSound(var3.reloadSound);
      }

      if (var5 == null) {
         var5 = findModReloadSound(var0);
      }

      if (var5 == null) {
         var5 = SoundEvents.IRON_TRAPDOOR_CLOSE;
      }

      float[] var6 = var3 != null && var3.tracerColor != null && var3.tracerColor.length >= 3 ? var3.tracerColor : new float[]{1.0F, 0.84F, 0.32F};
      float var7 = var3 != null && var3.speed != null && var3.speed > 1.0F ? var3.speed : 110.0F;
      boolean var8 = var3 != null && var3.splashRadius != null && var3.splashRadius > 0.1F
         || var0.toLowerCase(Locale.ROOT).contains("rpg")
         || var0.toLowerCase(Locale.ROOT).contains("launcher");
      float var9 = var8 ? 0.65F : (var0.toLowerCase(Locale.ROOT).contains("sniper") ? 0.78F : 1.15F);
      return new OpenWeaponsClient.WeaponVisual(var0, var4, var9, var5, var6, var7, var8);
   }

   private static SoundEvent findModShootSound(String var0) {
      ResourceLocation var1 = ResourceLocation.tryParse(var0);
      if (var1 == null) {
         return null;
      } else {
         String var2 = var1.getNamespace();
         String var3 = var1.getPath();
         String[] var4 = new String[]{
            var2 + ":" + var3 + "_fire_3p",
            var2 + ":" + var3 + "_fire_1p",
            var2 + ":" + var3 + "_fire",
            var2 + ":" + var3 + "_shoot",
            var2 + ":item." + var3 + ".fire",
            var2 + ":gun." + var3 + ".fire"
         };

         for (String var8 : var4) {
            SoundEvent var9 = resolveSound(var8);
            if (var9 != null) {
               return var9;
            }
         }

         return null;
      }
   }

   private static SoundEvent findModReloadSound(String var0) {
      ResourceLocation var1 = ResourceLocation.tryParse(var0);
      if (var1 == null) {
         return null;
      } else {
         String var2 = var1.getNamespace();
         String var3 = var1.getPath();
         String[] var4 = new String[]{var2 + ":" + var3 + "_reload_empty", var2 + ":" + var3 + "_reload_normal", var2 + ":" + var3 + "_reload"};

         for (String var8 : var4) {
            SoundEvent var9 = resolveSound(var8);
            if (var9 != null) {
               return var9;
            }
         }

         return null;
      }
   }

   private static SoundEvent resolveSound(String var0) {
      ResourceLocation var1 = ResourceLocation.tryParse(var0);
      return var1 == null ? null : (SoundEvent)BuiltInRegistries.SOUND_EVENT.getOptional(var1).orElse(null);
   }

   static boolean playOpenShootSound(Level var0, double var1, double var3, double var5, OpenWeaponsClient.WeaponVisual var7) {
      if (var0 != null && var0.isClientSide && var7 != null && var7.shootSound() != null) {
         float var8 = var7.shootPitch() + (ThreadLocalRandom.current().nextFloat() - 0.5F) * 0.14F;
         var0.playLocalSound(var1, var3, var5, var7.shootSound(), SoundSource.NEUTRAL, 1.05F, Math.max(0.4F, var8), false);
         return true;
      } else {
         return false;
      }
   }

   static boolean playOpenReloadSound(Level var0, double var1, double var3, double var5, OpenWeaponsClient.WeaponVisual var7) {
      if (var0 != null && var0.isClientSide && var7 != null && var7.reloadSound() != null) {
         var0.playLocalSound(var1, var3, var5, var7.reloadSound(), SoundSource.NEUTRAL, 0.75F, 1.15F, false);
         return true;
      } else {
         return false;
      }
   }

   static boolean spawnOpenTracer(Level var0, double var1, double var3, double var5, Vec3 var7, int var8, OpenWeaponsClient.WeaponVisual var9) {
      if (var0 != null && var0.isClientSide && var9 != null) {
         var0.addParticle(ParticleTypes.SMOKE, var1, var3, var5, var7.x * 0.03, var7.y * 0.03 + 0.01, var7.z * 0.03);
         var0.addParticle(ParticleTypes.FLAME, var1, var3, var5, var7.x * 0.02, var7.y * 0.02, var7.z * 0.02);
         float[] var10 = var9.tracerColor();
         DustParticleOptions var11 = new DustParticleOptions(new Vector3f(var10[0], var10[1], var10[2]), var9.explosive() ? 1.1F : 0.65F);
         Vec3 var12 = var7.scale(Math.max(1, var8 - 1));
         double var13 = var12.length();
         int var15 = Compat1201.clamp((long)((int)Math.ceil(var13 / 1.4)), 3, 20);

         for (int var16 = 1; var16 <= var15; var16++) {
            double var17 = (double)var16 / var15;
            var0.addParticle(var11, var1 + var12.x * var17, var3 + var12.y * var17, var5 + var12.z * var17, 0.0, 0.0, 0.0);
         }

         return true;
      } else {
         return false;
      }
   }

   static void spawnOpenBulletHole(Level var0, BlockHitResult var1, OpenWeaponsClient.WeaponVisual var2) {
      if (var0 != null && var0.isClientSide && var1 != null) {
         Vec3 var3 = var1.getLocation();
         if (var2 != null && var2.explosive()) {
            var0.addParticle(ParticleTypes.EXPLOSION, var3.x, var3.y, var3.z, 0.0, 0.0, 0.0);
         } else {
            var0.addParticle(ParticleTypes.SMOKE, var3.x, var3.y, var3.z, 0.0, 0.03, 0.0);
            var0.addParticle(
               ParticleTypes.CRIT,
               var3.x,
               var3.y,
               var3.z,
               var1.getDirection().getStepX() * 0.08,
               var1.getDirection().getStepY() * 0.08 + 0.05,
               var1.getDirection().getStepZ() * 0.08
            );
         }
      }
   }

   record WeaponVisual(String itemId, SoundEvent shootSound, float shootPitch, SoundEvent reloadSound, float[] tracerColor, float speed, boolean explosive) {
   }
}
