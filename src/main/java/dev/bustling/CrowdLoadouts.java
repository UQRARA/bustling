package dev.bustling;

import dev.bustling.CrowdData.Emitter;
import dev.bustling.CrowdRoster.TeamRange;
import dev.bustling.CrowdTeams.Mount;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.item.HorseArmorItem;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.UseAnim;
import net.minecraftforge.common.ToolActions;

final class CrowdLoadouts {
   static final int CANDIDATES = 5;
   static final String EMPTY = "minecraft:air";
   private static final Set<String> ATTACHMENT_SLOTS = Set.of("SCOPE", "MUZZLE", "STOCK", "GRIP", "LASER", "EXTENDED_MAG");
   private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
   private static final CrowdLoadouts.Choice DEFAULT_EMPTY = new CrowdLoadouts.Choice("minecraft:air", 20);
   private static final CrowdLoadouts.Choice LEGACY_EMPTY = new CrowdLoadouts.Choice("minecraft:air", 0);
   private static final ConcurrentHashMap<String, Boolean> RANGED_ITEM_CACHE = new ConcurrentHashMap<>();
   static final float CIVILIAN_BASE_HP = 20.0F;
   static final float SQUAD_BASE_HP = 20.0F;
   private static final CrowdLoadouts.Slot[] ARMOR_SLOTS = new CrowdLoadouts.Slot[]{
      CrowdLoadouts.Slot.HEAD, CrowdLoadouts.Slot.CHEST, CrowdLoadouts.Slot.LEGS, CrowdLoadouts.Slot.FEET
   };
   private static final EquipmentSlot[] ARMOR_EQ_SLOTS = new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
   private static final ConcurrentHashMap<String, float[]>[] ARMOR_ITEM_BY_SLOT = new ConcurrentHashMap[6];
   private static final float[] ZERO_ARMOR;
   private static final ConcurrentHashMap<String, Boolean> SHIELD_ITEM_CACHE;
   private static final ConcurrentHashMap<String, Integer> LIGHT_ITEM_CACHE;
   private static final ConcurrentHashMap<Item, Integer> ITEM_OBJ_LIGHT_CACHE;
   private static final CrowdLoadouts.Slot[] HAND_SLOTS;
   private static final ConcurrentHashMap<Integer, CrowdLoadouts.ProfileLightEntry> PROFILE_HAND_LIGHT_ID;
   private static final ConcurrentHashMap<String, Float> MOUNT_HP_CACHE;
   private static final ConcurrentHashMap<String, Float> MOUNT_ARMOR_CACHE;

   private CrowdLoadouts() {
   }

   static boolean valid(CrowdLoadouts.Profile var0) {
      if (var0 == null) {
         return true;
      } else if (var0.rows != null && var0.rows.size() == CrowdLoadouts.Slot.values().length) {
         for (List<Choice> var2 : var0.rows) {
            if (var2 == null || !var2.isEmpty() && var2.size() != 5) {
               return false;
            }

            if (!var2.isEmpty()) {
               HashSet var3 = new HashSet();
               int var4 = 0;

               for (CrowdLoadouts.Choice var6 : var2) {
                  if (var6 != null) {
                     if (!validItemId(var6.item)
                        || var6.gun != null && (var6.empty() || !var6.gun.valid())
                        || !var6.empty() && !var3.add(var6.withPercent(0))
                        || var6.percent < 0
                        || var6.percent > 100) {
                        return false;
                     }

                     var4 += var6.percent;
                  }
               }

               if (var4 != 100) {
                  return false;
               }
            }
         }

         return true;
      } else {
         return false;
      }
   }

   static boolean validItemId(String var0) {
      return var0 != null && var0.length() <= 160 && ITEM_ID.matcher(var0).matches();
   }

   static List<CrowdLoadouts.Choice> row(CrowdLoadouts.Profile var0, CrowdLoadouts.Slot var1) {
      return var0 == null ? List.of() : var0.rows.get(var1.ordinal());
   }

   static CrowdLoadouts.Choice cell(List<CrowdLoadouts.Choice> var0, int var1) {
      if (var0.isEmpty()) {
         return DEFAULT_EMPTY;
      } else {
         CrowdLoadouts.Choice var2 = (CrowdLoadouts.Choice)var0.get(var1);
         return var2 == null ? LEGACY_EMPTY : var2;
      }
   }

   private static List<CrowdLoadouts.Choice> editable(List<CrowdLoadouts.Choice> var0) {
      ArrayList var1 = new ArrayList(5);

      for (int var2 = 0; var2 < 5; var2++) {
         var1.add(cell(var0, var2));
      }

      return var1;
   }

   static CrowdLoadouts.Profile withRow(CrowdLoadouts.Profile var0, CrowdLoadouts.Slot var1, List<CrowdLoadouts.Choice> var2) {
      ArrayList<List<Choice>> var3 = new ArrayList<>(var0 == null ? Collections.nCopies(CrowdLoadouts.Slot.values().length, List.of()) : var0.rows);
      var3.set(var1.ordinal(), var2);
      return var3.stream().allMatch(List::isEmpty) ? null : new CrowdLoadouts.Profile(List.copyOf(var3));
   }

   static List<CrowdLoadouts.Choice> setItem(List<CrowdLoadouts.Choice> var0, int var1, String var2) {
      return setItem(var0, var1, var2, null);
   }

   static List<CrowdLoadouts.Choice> setItem(List<CrowdLoadouts.Choice> var0, int var1, String var2, CrowdLoadouts.Gun var3) {
      CrowdLoadouts.Choice var4 = cell(var0, var1);
      CrowdLoadouts.Choice var5 = new CrowdLoadouts.Choice(var2 == null ? "minecraft:air" : var2, var4.percent, var3);
      if (!var0.isEmpty() && var4.equals(var5)) {
         return var0;
      } else {
         List var6 = editable(var0);
         if (!var5.empty()) {
            for (int var7 = 0; var7 < var6.size(); var7++) {
               CrowdLoadouts.Choice var8 = (CrowdLoadouts.Choice)var6.get(var7);
               if (var8.item.equals(var2) && Objects.equals(var8.gun, var3)) {
                  Collections.swap(var6, var7, var1);
                  return List.copyOf(var6);
               }
            }
         }

         var6.set(var1, var5);
         return !var5.empty() && !var0.isEmpty() && var0.get(var1) == null ? distribute(var6, var1, DEFAULT_EMPTY.percent) : List.copyOf(var6);
      }
   }

   static List<CrowdLoadouts.Choice> setPercent(List<CrowdLoadouts.Choice> var0, int var1, int var2) {
      int var3 = Compat1201.clamp((long)var2, 0, 100);
      return !var0.isEmpty() && cell(var0, var1).percent == var3 ? var0 : distribute(editable(var0), var1, var3);
   }

   private static List<CrowdLoadouts.Choice> distribute(List<CrowdLoadouts.Choice> var0, int var1, int var2) {
      int var3 = 100 - ((CrowdLoadouts.Choice)var0.get(var1)).percent;
      int var4 = 100 - var2;
      int var5 = var3 == 0 ? 4 : var3;
      int[] var6 = new int[5];
      int[] var7 = new int[5];
      Arrays.fill(var7, -1);
      int var8 = var4;

      for (int var9 = 0; var9 < 5; var9++) {
         if (var9 != var1) {
            int var10 = var4 * (var3 == 0 ? 1 : ((CrowdLoadouts.Choice)var0.get(var9)).percent);
            var6[var9] = var10 / var5;
            var7[var9] = var10 % var5;
            var8 -= var6[var9];
         }
      }

      while (var8-- > 0) {
         int var11 = 0;

         for (int var13 = 1; var13 < var7.length; var13++) {
            if (var7[var13] > var7[var11]) {
               var11 = var13;
            }
         }

         var6[var11]++;
         var7[var11] = -1;
      }

      ArrayList var12 = new ArrayList(5);

      for (int var14 = 0; var14 < 5; var14++) {
         var12.add(((CrowdLoadouts.Choice)var0.get(var14)).withPercent(var14 == var1 ? var2 : var6[var14]));
      }

      return List.copyOf(var12);
   }

   static CrowdLoadouts.Choice singleChoice(CrowdLoadouts.Profile var0, CrowdLoadouts.Slot var1) {
      if (var0 != null && var1 != null) {
         List<Choice> var2 = row(var0, var1);
         if (var2.isEmpty()) {
            return null;
         } else {
            CrowdLoadouts.Choice var3 = null;

            for (CrowdLoadouts.Choice var5 : var2) {
               if (var5 != null && !var5.empty() && var5.percent() > 0 && (var3 == null || var5.percent() > var3.percent())) {
                  var3 = var5;
               }
            }

            return var3;
         }
      } else {
         return null;
      }
   }

   static CrowdLoadouts.Profile withSingleItem(CrowdLoadouts.Profile var0, CrowdLoadouts.Slot var1, String var2, CrowdLoadouts.Gun var3) {
      if (var1 == null) {
         return var0;
      } else if (var2 != null && !var2.isBlank() && !"minecraft:air".equals(var2)) {
         ArrayList var4 = new ArrayList(5);
         var4.add(new CrowdLoadouts.Choice(var2, 100, var3));

         for (int var5 = 1; var5 < 5; var5++) {
            var4.add(LEGACY_EMPTY);
         }

         return withRow(var0, var1, List.copyOf(var4));
      } else {
         return withRow(var0, var1, List.of());
      }
   }

   static boolean hasAnyItem(CrowdLoadouts.Profile var0) {
      if (var0 != null && var0.rows != null) {
         for (List<Choice> var2 : var0.rows) {
            if (var2 != null) {
               for (CrowdLoadouts.Choice var4 : var2) {
                  if (var4 != null && !var4.empty() && var4.percent() > 0) {
                     return true;
                  }
               }
            }
         }

         return false;
      } else {
         return false;
      }
   }

   static boolean isRangedWeaponItem(String var0) {
      return OpenWeapons.isRangedWeaponId(var0);
   }

   static boolean hasRangedMainhand(CrowdLoadouts.Profile var0) {
      if (var0 == null) {
         return false;
      } else {
         for (CrowdLoadouts.Choice var2 : row(var0, CrowdLoadouts.Slot.MAINHAND)) {
            if (var2 != null && !var2.empty() && var2.percent() > 0 && (var2.gun() != null || isRangedWeaponItem(var2.item()))) {
               return true;
            }
         }

         return false;
      }
   }

   static CrowdLoadouts.Choice pick(List<CrowdLoadouts.Choice> var0, String var1, int var2, CrowdLoadouts.Slot var3) {
      if (var0.isEmpty()) {
         return null;
      } else {
         long var4 = var1.hashCode() * 31L + var2 * -7046029254386353131L + var3.ordinal() * 7146057691288625177L;
         var4 = (var4 ^ var4 >>> 30) * -4658895280553007687L;
         var4 = (var4 ^ var4 >>> 27) * -7723592293110705685L;
         int var6 = (int)Long.remainderUnsigned(var4 ^ var4 >>> 31, 100L);

         for (CrowdLoadouts.Choice var8 : var0) {
            if (var8 != null) {
               var6 -= var8.percent;
               if (var6 < 0) {
                  return var8;
               }
            }
         }

         return null;
      }
   }

   static int itemLightEmission(String var0) {
      if (var0 != null && !var0.isEmpty() && !"minecraft:air".equals(var0)) {
         Integer var1 = LIGHT_ITEM_CACHE.get(var0);
         if (var1 != null) {
            return var1;
         } else {
            int var2 = 0;

            try {
               ResourceLocation var3 = ResourceLocation.tryParse(var0);
               if (var3 != null) {
                  Item var4 = (Item)BuiltInRegistries.ITEM.getOptional(var3).orElse(null);
                  if (var4 instanceof BlockItem var5) {
                     var2 = Compat1201.clamp((long)var5.getBlock().defaultBlockState().getLightEmission(), 0, 15);
                  }
               }
            } catch (Throwable var6) {
            }

            if (var2 == 0) {
               var2 = switch (var0) {
                  case "minecraft:lava_bucket" -> 15;
                  case "minecraft:nether_star" -> 14;
                  case "minecraft:end_crystal" -> 12;
                  case "minecraft:blaze_rod", "minecraft:glow_berries", "minecraft:fire_charge" -> 10;
                  case "minecraft:blaze_powder", "minecraft:glowstone_dust", "minecraft:glow_ink_sac", "minecraft:spectral_arrow" -> 8;
                  case "minecraft:magma_cream", "minecraft:enchanted_golden_apple" -> 6;
                  default -> 0;
               };
            }

            if(LIGHT_ITEM_CACHE.size()>=4096)LIGHT_ITEM_CACHE.clear();
            LIGHT_ITEM_CACHE.put(var0, var2);
            return var2;
         }
      } else {
         return 0;
      }
   }

   static int stackLightEmission(ItemStack var0) {
      if (var0 == null || var0.isEmpty()) {
         return 0;
      } else if (ToolItems.isDistrict(var0)) {
         return 15;
      } else {
         Item var1 = var0.getItem();
         Integer var2 = ITEM_OBJ_LIGHT_CACHE.get(var1);
         if (var2 != null) {
            return var2;
         } else {
            int var3 = 0;
            if (var1 instanceof BlockItem var4) {
               var3 = Compat1201.clamp((long)var4.getBlock().defaultBlockState().getLightEmission(), 0, 15);
            }

            if (var3 == 0) {
               try {
                  ResourceLocation var6 = BuiltInRegistries.ITEM.getKey(var1);
                  if (var6 != null) {
                     var3 = itemLightEmission(var6.toString());
                  }
               } catch (Throwable var5) {
               }
            }

            ITEM_OBJ_LIGHT_CACHE.put(var1, var3);
            return var3;
         }
      }
   }

   private static boolean profileHasHandLight(CrowdLoadouts.Profile var0) {
      if (var0 == null) {
         return false;
      } else {
         int var1 = System.identityHashCode(var0);
         CrowdLoadouts.ProfileLightEntry var2 = PROFILE_HAND_LIGHT_ID.get(var1);
         if (var2 != null && var2.ref().get() == var0) {
            return var2.hasLight();
         } else {
            boolean var3 = false;

            for (int var4 = 0; var4 < HAND_SLOTS.length && !var3; var4++) {
               for (CrowdLoadouts.Choice var6 : row(var0, HAND_SLOTS[var4])) {
                  if (var6 != null && !var6.empty() && var6.percent() > 0 && itemLightEmission(var6.item()) > 0) {
                     var3 = true;
                     break;
                  }
               }
            }

            if (PROFILE_HAND_LIGHT_ID.size() > 1024) {
               PROFILE_HAND_LIGHT_ID.clear();
            }

            PROFILE_HAND_LIGHT_ID.put(var1, new CrowdLoadouts.ProfileLightEntry(new WeakReference<>(var0), var3));
            return var3;
         }
      }
   }

   static int actorHeldLightEmission(Emitter var0, int var1) {
      if (var0 != null && var0.id != null && var1 >= 0) {
         CrowdLoadouts.Profile var2 = CrowdRoster.equipment(var0, var1);
         if (!profileHasHandLight(var2) && !profileHasHandLight(var0.equipment)) {
            return 0;
         } else {
            int var3 = 0;

            for (int var4 = 0; var4 < HAND_SLOTS.length; var4++) {
               CrowdLoadouts.Slot var5 = HAND_SLOTS[var4];
               List var6 = row(var2, var5);
               if (var6.isEmpty()) {
                  var6 = row(var0.equipment, var5);
               }

               CrowdLoadouts.Choice var7 = pick(var6, var0.id, var1, var5);
               if (var7 != null && !var7.empty()) {
                  var3 = Math.max(var3, itemLightEmission(var7.item()));
                  if (var3 >= 15) {
                     return 15;
                  }
               }
            }

            return var3;
         }
      } else {
         return 0;
      }
   }

   static boolean isShieldItem(String var0) {
      if (var0 != null && !var0.isEmpty() && !"minecraft:air".equals(var0)) {
         Boolean var1 = SHIELD_ITEM_CACHE.get(var0);
         if (var1 != null) {
            return var1;
         } else {
            boolean var2 = false;

            try {
               ResourceLocation var3 = ResourceLocation.tryParse(var0);
               if (var3 != null) {
                  Item var4 = (Item)BuiltInRegistries.ITEM.getOptional(var3).orElse(null);
                  if (var4 != null) {
                     if (var4 instanceof ShieldItem) {
                        var2 = true;
                     } else {
                        ItemStack var5 = var4.getDefaultInstance();
                        if (var5.canPerformAction(ToolActions.SHIELD_BLOCK) || var5.getUseAnimation() == UseAnim.BLOCK) {
                           var2 = true;
                        }
                     }
                  }
               }
            } catch (Throwable var6) {
            }

            if (!var2) {
               String var7 = var0.substring(var0.indexOf(58)+1).toLowerCase(Locale.ROOT);
               if (var7.matches("(?:.*[_/])?(?:shield|buckler|pavise|aegis)")&&!var7.matches(".*(?:potion|ingot|material|essence|potion|shard|fragment|banner).*")) {
                  var2 = true;
               }
            }

            if(SHIELD_ITEM_CACHE.size()>=4096)SHIELD_ITEM_CACHE.clear();
            SHIELD_ITEM_CACHE.put(var0, var2);
            return var2;
         }
      } else {
         return false;
      }
   }

   static CrowdLoadouts.Choice offhandChoice(Emitter var0, int var1) {
      if (var0 != null && var0.id != null && var1 >= 0) {
         CrowdLoadouts.Profile var2 = CrowdRoster.equipment(var0, var1);
         if (var2 == null && var0.equipment == null) {
            return null;
         } else {
            List var3 = row(var2, CrowdLoadouts.Slot.OFFHAND);
            if (var3.isEmpty()) {
               var3 = row(var0.equipment, CrowdLoadouts.Slot.OFFHAND);
            }

            return pick(var3, var0.id, var1, CrowdLoadouts.Slot.OFFHAND);
         }
      } else {
         return null;
      }
   }

   static boolean hasOffhandShield(Emitter var0, int var1) {
      CrowdLoadouts.Choice var2 = offhandChoice(var0, var1);
      return var2 != null && !var2.empty() && isShieldItem(var2.item());
   }

   static boolean isSquadActor(Emitter var0, int var1) {
      if (var0 != null && var1 >= 0) {
         if (JurisdictionZones.isDistrictArmedSpawn(var0)) {
            return true;
         } else {
            List var2 = CrowdRoster.teams(var0);
            int var3 = 0;

            for (int var4 = var2.size(); var3 < var4; var3++) {
               TeamRange var5 = (TeamRange)var2.get(var3);
               if (var1 >= var5.first() && var1 < var5.end()) {
                  return true;
               }
            }

            return false;
         }
      } else {
         return false;
      }
   }

   private static float[] itemArmorValues(String var0, EquipmentSlot var1) {
      if (var0 != null && !var0.isEmpty() && !"minecraft:air".equals(var0)) {
         ConcurrentHashMap var2 = ARMOR_ITEM_BY_SLOT[var1.ordinal()];
         float[] var3 = (float[])var2.get(var0);
         if (var3 != null) {
            return var3;
         } else {
            float[] var4 = new float[]{0.0F, 0.0F, 0.0F};

            try {
               ResourceLocation var5 = ResourceLocation.tryParse(var0);
               if (var5 != null) {
                  Item var6 = (Item)BuiltInRegistries.ITEM.getOptional(var5).orElse(null);
                  if (var6 != null) {
                     ItemStack var7 = var6.getDefaultInstance();
                     double[] var8 = new double[3];
                     var7.getAttributeModifiers(var1).forEach((var1x, var2x) -> {
                        if (var2x.getOperation() == Operation.ADDITION) {
                           if (var1x == Attributes.ARMOR) {
                              var8[0] += var2x.getAmount();
                           } else if (var1x == Attributes.ARMOR_TOUGHNESS) {
                              var8[1] += var2x.getAmount();
                           } else if (var1x == Attributes.KNOCKBACK_RESISTANCE) {
                              var8[2] += var2x.getAmount();
                           }
                        }
                     });
                     if (var8[0] <= 0.0 && var6 instanceof ArmorItem var9 && var9.getEquipmentSlot() == var1) {
                        var8[0] = var9.getDefense();
                        var8[1] = Math.max(var8[1], (double)var9.getToughness());
                        var8[2] = Math.max(var8[2], (double)var9.getMaterial().getKnockbackResistance());
                     }

                     var4[0] = (float)Math.max(0.0, var8[0]);
                     var4[1] = (float)Math.max(0.0, var8[1]);
                     var4[2] = (float)Compat1201.clamp(var8[2], 0.0, 0.95);
                  }
               }
            } catch (Throwable var10) {
            }

            synchronized (var2) {
               if (var2.size() >= 4096) var2.clear();
               var2.putIfAbsent(var0, var4);
            }
            return var4;
         }
      } else {
         return ZERO_ARMOR;
      }
   }

   static CrowdLoadouts.CombatStats combatStats(Emitter var0, int var1) {
      boolean var2 = isSquadActor(var0, var1);
      float var3 = var2 ? 20.0F : 20.0F;
      if (var0 != null && var0.id != null) {
         CrowdLoadouts.Profile var4 = CrowdRoster.equipment(var0, var1);
         if (var4 == null && var0.equipment == null) {
            return new CrowdLoadouts.CombatStats(var2, 0.0F, 0.0F, 0.0F, var3);
         } else {
            float var5 = 0.0F;
            float var6 = 0.0F;
            float var7 = 0.0F;

            for (int var8 = 0; var8 < ARMOR_SLOTS.length; var8++) {
               CrowdLoadouts.Slot var9 = ARMOR_SLOTS[var8];
               List var10 = row(var4, var9);
               if (var10.isEmpty()) {
                  var10 = row(var0.equipment, var9);
               }

               CrowdLoadouts.Choice var11 = pick(var10, var0.id, var1, var9);
               if (var11 != null && !var11.empty()) {
                  float[] var12 = itemArmorValues(var11.item(), ARMOR_EQ_SLOTS[var8]);
                  var5 += var12[0];
                  var6 += var12[1];
                  var7 += var12[2];
               }
            }

            var7 = Compat1201.clamp(var7, 0.0F, 0.85F);
            float var14 = var3 + var5 * 0.75F + var6 * 0.5F;
            return new CrowdLoadouts.CombatStats(var2, var5, var6, var7, var14);
         }
      } else {
         return new CrowdLoadouts.CombatStats(var2, 0.0F, 0.0F, 0.0F, var3);
      }
   }

   static float maxHp(Emitter var0, int var1) {
      return combatStats(var0, var1).maxHp();
   }

   static float mountMaxHp(Mount var0) {
      if (var0 != null && var0.valid() && var0.id() != null && !var0.id().isBlank()) {
         if (var0.nbt() != null && !var0.nbt().isBlank()) {
            float var1 = parseMountNbtMaxHp(var0.nbt());
            if (var1 > 0.0F) {
               return var1;
            }
         }

         return mountTypeBaseMaxHp(var0.id());
      } else {
         return 0.0F;
      }
   }

   static float parseMountNbtMaxHp(String var0) {
      if (var0 != null && !var0.isBlank()) {
         try {
            CompoundTag var1 = TagParser.parseTag(var0);
            if (var1.contains("Attributes", 9)) {
               ListTag var2 = var1.getList("Attributes", 10);

               for (int var3 = 0; var3 < var2.size(); var3++) {
                  CompoundTag var4 = var2.getCompound(var3);
                  String var5 = var4.contains("id", 8) ? var4.getString("id") : var4.getString("Name");
                  if ("minecraft:generic.max_health".equals(var5) || "generic.max_health".equals(var5) || "minecraft:max_health".equals(var5)) {
                     double var6 = var4.contains("base", 99) ? var4.getDouble("base") : var4.getDouble("Base");
                     if (Double.isFinite(var6) && var6 > 0.0) {
                        return (float)Compat1201.clamp(var6, 1.0, 2048.0);
                     }
                  }
               }
            }

            if (var1.contains("Health", 99)) {
               float var9 = var1.getFloat("Health");
               if (Float.isFinite(var9) && var9 > 0.0F) {
                  return Compat1201.clamp(var9, 1.0F, 2048.0F);
               }
            }
         } catch (Throwable var8) {
         }

         return -1.0F;
      } else {
         return -1.0F;
      }
   }

   static float mountTypeBaseMaxHp(String var0) {
      if (var0 != null && !var0.isBlank()) {
         Float var1 = MOUNT_HP_CACHE.get(var0);
         if (var1 != null) {
            return var1;
         } else {
            float var2 = 20.0F;

            try {
               ResourceLocation var3 = ResourceLocation.tryParse(var0);
               if (var3 != null) {
                  EntityType var4 = (EntityType)BuiltInRegistries.ENTITY_TYPE.getOptional(var3).orElse(null);
                  if (var4 != null) {
                     if (var4 == EntityType.HORSE
                        || var4 == EntityType.DONKEY
                        || var4 == EntityType.MULE
                        || var4 == EntityType.LLAMA
                        || var4 == EntityType.TRADER_LLAMA) {
                        var2 = 22.5F;
                     } else if (DefaultAttributes.hasSupplier(var4)) {
                        double var5 = DefaultAttributes.getSupplier(var4).getBaseValue(Attributes.MAX_HEALTH);
                        if (Double.isFinite(var5) && var5 > 0.0) {
                           var2 = (float)Compat1201.clamp(var5, 1.0, 2048.0);
                        }
                     } else {
                        String var8 = var3.getPath().toLowerCase(Locale.ROOT);
                        if (var8.contains("boat") || var8.contains("raft")) {
                           var2 = 12.0F;
                        } else if (var8.contains("minecart")) {
                           var2 = 16.0F;
                        }
                     }
                  }
               }
            } catch (Throwable var7) {
            }

            if(MOUNT_HP_CACHE.size()>=4096)MOUNT_HP_CACHE.clear();
            MOUNT_HP_CACHE.put(var0, var2);
            return var2;
         }
      } else {
         return 20.0F;
      }
   }

   static float mountArmor(Mount var0) {
      if (var0 != null && var0.armor() != null && !var0.armor().isBlank()) {
         String var1 = var0.armor();
         Float var2 = MOUNT_ARMOR_CACHE.get(var1);
         if (var2 != null) {
            return var2;
         } else {
            float var3 = 0.0F;

            try {
               ResourceLocation var4 = ResourceLocation.tryParse(var1);
               if (var4 != null) {
                  Item var5 = (Item)BuiltInRegistries.ITEM.getOptional(var4).orElse(null);
                  if (var5 instanceof HorseArmorItem var6) {
                     var3 = Math.max(0.0F, (float)var6.getProtection());
                  }
               }
            } catch (Throwable var7) {
            }

            if (var3 <= 0.0F) {
               String var8 = var1.toLowerCase(Locale.ROOT);
               if (var8.contains("netherite")) {
                  var3 = 13.0F;
               } else if (var8.contains("diamond")) {
                  var3 = 11.0F;
               } else if (var8.contains("gold")) {
                  var3 = 7.0F;
               } else if (var8.contains("iron")) {
                  var3 = 5.0F;
               } else if (var8.contains("leather")) {
                  var3 = 3.0F;
               }
            }

            if(MOUNT_ARMOR_CACHE.size()>=4096)MOUNT_ARMOR_CACHE.clear();
            MOUNT_ARMOR_CACHE.put(var1, var3);
            return var3;
         }
      } else {
         return 0.0F;
      }
   }

   static float mitigateMountDamage(Mount var0, float var1) {
      if (var1 <= 0.0F) {
         return 0.0F;
      } else {
         float var2 = mountArmor(var0);
         if (var2 <= 0.0F) {
            return var1;
         } else {
            float var3 = Math.max(var2 / 5.0F, var2 - var1 / 2.0F);
            float var4 = Compat1201.clamp(var3, 0.0F, 20.0F) / 25.0F;
            return Math.max(0.25F, var1 * (1.0F - var4));
         }
      }
   }

   static {
      for (int var0 = 0; var0 < ARMOR_ITEM_BY_SLOT.length; var0++) {
         ARMOR_ITEM_BY_SLOT[var0] = new ConcurrentHashMap<>();
      }

      ZERO_ARMOR = new float[]{0.0F, 0.0F, 0.0F};
      SHIELD_ITEM_CACHE = new ConcurrentHashMap<>();
      LIGHT_ITEM_CACHE = new ConcurrentHashMap<>();
      ITEM_OBJ_LIGHT_CACHE = new ConcurrentHashMap<>();
      HAND_SLOTS = new CrowdLoadouts.Slot[]{CrowdLoadouts.Slot.MAINHAND, CrowdLoadouts.Slot.OFFHAND};
      PROFILE_HAND_LIGHT_ID = new ConcurrentHashMap<>();
      MOUNT_HP_CACHE = new ConcurrentHashMap<>();
      MOUNT_ARMOR_CACHE = new ConcurrentHashMap<>();
   }

   record Attachment(String id, String skin) {
      boolean valid() {
         return CrowdLoadouts.validItemId(this.id) && (this.skin == null || CrowdLoadouts.validItemId(this.skin));
      }
   }

   record Choice(String item, int percent, CrowdLoadouts.Gun gun) {
      Choice(String var1, int var2) {
         this(var1, var2, null);
      }

      CrowdLoadouts.Choice withPercent(int var1) {
         return new CrowdLoadouts.Choice(this.item, var1, this.gun);
      }

      boolean empty() {
         return "minecraft:air".equals(this.item);
      }
   }

   record CombatStats(boolean squad, float armor, float toughness, float knockbackRes, float maxHp) {
      float mitigateDamage(float var1) {
         if (!(var1 <= 0.0F) && !(this.armor <= 0.0F)) {
            float var2 = Math.max(this.armor / 5.0F, this.armor - var1 / (2.0F + this.toughness / 4.0F));
            float var3 = Compat1201.clamp(var2, 0.0F, 20.0F) / 25.0F;
            return Math.max(0.25F, var1 * (1.0F - var3));
         } else {
            return Math.max(0.0F, var1);
         }
      }

      float knockbackScale() {
         return Compat1201.clamp(1.0F - this.knockbackRes - this.armor * 0.015F, 0.25F, 1.0F);
      }
   }

   record Gun(String id, String display, Map<String, CrowdLoadouts.Attachment> attachments) {
      boolean valid() {
         return CrowdLoadouts.validItemId(this.id)
            && (this.display == null || CrowdLoadouts.validItemId(this.display))
            && (
               this.attachments == null
                  || this.attachments.size() <= CrowdLoadouts.ATTACHMENT_SLOTS.size()
                     && this.attachments
                        .entrySet()
                        .stream()
                        .allMatch(var0 -> CrowdLoadouts.ATTACHMENT_SLOTS.contains(var0.getKey()) && var0.getValue() != null && var0.getValue().valid())
            );
      }
   }

   record Profile(List<List<CrowdLoadouts.Choice>> rows) {
   }

   private record ProfileLightEntry(WeakReference<CrowdLoadouts.Profile> ref, boolean hasLight) {
   }

   static enum Slot {
      MAINHAND,
      OFFHAND,
      HEAD,
      CHEST,
      LEGS,
      FEET;
   }
}
