package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

public final class MobLibrary {
   private static final Map<String, Entity> PROTOS = new HashMap<>();
   private static final List<EntityType<?>> ALL = new ArrayList<>();
   private static boolean built = false;
   private static final Map<String, CompoundTag> TEMPLATES = new HashMap<>();
   private static final Map<String, String> NAMES = new HashMap<>();
   private static final Map<String, Entity> PREVIEW = new HashMap<>();

   private MobLibrary() {
   }

   public static List<EntityType<?>> all() {
      build();
      return ALL;
   }

   public static String idOf(EntityType<?> var0) {
      return BuiltInRegistries.ENTITY_TYPE.getKey(var0).toString();
   }

   public static String nameOf(String var0) {
      EntityType var1 = byId(var0);
      return var1 == null ? var0 : var1.getDescription().getString();
   }

   public static EntityType<?> byId(String var0) {
      try {
         return (EntityType<?>)BuiltInRegistries.ENTITY_TYPE.getOptional(new ResourceLocation(var0)).orElse(null);
      } catch (Exception var2) {
         return null;
      }
   }

   private static void build() {
      if (!built) {
         built = true;

         try {
            BuiltInRegistries.ENTITY_TYPE
               .stream()
               .filter(var0 -> BuiltInRegistries.ENTITY_TYPE.getKey(var0) != null)
               .sorted((var0, var1x) -> idOf((EntityType<?>)var0).compareTo(idOf((EntityType<?>)var1x)))
               .forEach(ALL::add);
         } catch (Exception var1) {
            Bustling.LOGGER.warn("[Bustling] 实体列表读取失败: {}", var1.toString());
         }

         Bustling.LOGGER.info("[Bustling] 散步对象库: {} 种实体", ALL.size());
      }
   }

   public static Entity proto(String var0) {
      if (PROTOS.containsKey(var0)) {
         return PROTOS.get(var0);
      } else {
         Entity var1 = null;

         try {
            EntityType var2 = byId(var0);
            Minecraft var3 = Minecraft.getInstance();
            if (var2 != null && var3.level != null) {
               var1 = var2.create(var3.level);
            }
         } catch (Exception var4) {
            var1 = null;
         }

         PROTOS.put(var0, var1);
         return var1;
      }
   }

   public static void captureTemplate(Entity var0) {
      if (var0 != null) {
         try {
            CompoundTag var1 = new CompoundTag();
            var0.saveWithoutId(var1);
            var1 = MobMotion.capture(var0, var1);
            TEMPLATES.put(idOf(var0.getType()), var1);
            if (var0.hasCustomName()) {
               NAMES.put(idOf(var0.getType()), var0.getCustomName().getString());
            }
         } catch (Exception var2) {
         }
      }
   }

   public static Entity spawnFrom(String var0, String var1) {
      Entity var2 = spawn(var0);
      if (var2 != null && var1 != null && !var1.isBlank()) {
         try {
            CompoundTag var3 = TagParser.parseTag(var1);
            MobMotion.load(var2, var3);
            var2.setCustomName(null);
            var2.setCustomNameVisible(false);
         } catch (Exception var4) {
         }

         return var2;
      } else {
         return var2;
      }
   }

   public static String variantName(Entity var0) {
      StringBuilder var1 = new StringBuilder();
      if (var0.hasCustomName()) {
         var1.append(var0.getCustomName().getString());
      } else {
         var1.append(var0.getType().getDescription().getString());
      }

      try {
         CompoundTag var2 = new CompoundTag();
         var0.saveWithoutId(var2);
         if (var2.contains("Color")) {
            var1.append('·').append(switch (var2.getInt("Color")) {
               case 0 -> "白色";
               case 1 -> "橙色";
               case 2 -> "品红";
               case 3 -> "淡蓝";
               case 4 -> "黄色";
               case 5 -> "黄绿";
               case 6 -> "粉红";
               case 7 -> "灰色";
               case 8 -> "淡灰";
               case 9 -> "青色";
               case 10 -> "紫色";
               case 11 -> "蓝色";
               case 12 -> "棕色";
               case 13 -> "绿色";
               case 14 -> "红色";
               default -> "黑色";
            });
         }

         if (var2.contains("Size")) {
            int var3 = var2.getInt("Size");
            var1.append('·').append(var3 <= 1 ? "小" : (var3 <= 2 ? "中" : "大"));
         }
      } catch (Exception var4) {
      }

      return var1.toString();
   }

   public static Entity spawn(String var0) {
      try {
         EntityType var1 = byId(var0);
         Minecraft var2 = Minecraft.getInstance();
         if (var1 != null && var2.level != null) {
            Entity var3 = var1.create(var2.level);
            if (var3 != null) {
               CompoundTag var4 = templateFor(var1);
               if (var4 != null) {
                  try {
                     MobMotion.load(var3, var4);
                  } catch (Exception var6) {
                  }
               }

               var3.setCustomName(null);
               var3.setCustomNameVisible(false);
               var3.setGlowingTag(false);
            }

            return var3;
         }
      } catch (Exception var7) {
      }

      return null;
   }

   private static CompoundTag templateFor(EntityType<?> var0) {
      String var1 = idOf(var0);
      CompoundTag var2 = TEMPLATES.get(var1);
      if (var2 != null) {
         return var2;
      } else {
         try {
            Minecraft var3 = Minecraft.getInstance();
            if (var3.level == null || var3.player == null) {
               return null;
            }

            for (Entity var5 : var3.level.getEntities((Entity)null, var3.player.getBoundingBox().inflate(64.0))) {
               if (var5.getType() == var0) {
                  captureTemplate(var5);
                  return TEMPLATES.get(var1);
               }
            }
         } catch (Exception var6) {
         }

         return null;
      }
   }

   public static String displayNameOf(String var0) {
      String var1 = NAMES.get(var0);
      return var1 != null && !var1.isBlank() ? var1 : nameOf(var0);
   }

   public static Entity previewProto(String var0) {
      Entity var1 = PREVIEW.get(var0);
      if (var1 == null || var1.isRemoved()) {
         var1 = spawn(var0);
         if (var1 != null) {
            PREVIEW.put(var0, var1);
         }
      }

      return var1;
   }

   public static void clearProtos() {
      PROTOS.clear();
      PREVIEW.clear();
      TEMPLATES.clear();
      NAMES.clear();
   }
}
