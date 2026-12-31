package dev.bustling;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.bustling.CrowdData.Emitter;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TridentItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;

final class OpenWeapons {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
   private static final long MAX_CONFIG_BYTES = 524288L;
   private static final Pattern FIREARM_MODEL_CODE = Pattern.compile(
      "^(?:m|ak|hk|mk|g|p|mp|sks|svd|aw|rpk|pkm|qbz|qbu|ar|sr|xm|aa|spas|glock|scar|fn|sg|cz|ksg|mg|usp|mac|tec|m24|m870|m249|m1911|m4|m16|m9|g36|p90|famas|aug)[_-]?\\d.*"
   );
   static final TagKey<Item> TAG_FIREARMS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("bustling", "firearms"));
   static final TagKey<Item> TAG_GUNS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("bustling", "guns"));
   static final TagKey<Item> TAG_RANGED = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("bustling", "ranged_weapons"));
   static final TagKey<Item> TAG_BLACKLIST = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("bustling", "weapon_blacklist"));
   static final TagKey<Item> TAG_C_GUNS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "guns"));
   static final TagKey<Item> TAG_FORGE_GUNS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("forge", "guns"));
   static final TagKey<Item> TAG_SBW_GUNS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("superbwarfare", "gun"));
   static final TagKey<Item> TAG_C_RANGED = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "tools/ranged_weapon"));
   static final TagKey<Item> TAG_C_BOW = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "tools/bow"));
   static final TagKey<Item> TAG_C_CROSSBOW = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "tools/crossbow"));
   static final TagKey<EntityType<?>> TAG_PROJECTILES = TagKey.create(
      Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("bustling", "weapon_projectiles")
   );
   static final TagKey<EntityType<?>> TAG_PROJECTILE_BLACKLIST = TagKey.create(
      Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("bustling", "projectile_blacklist")
   );
   static final TagKey<EntityType<?>> TAG_C_PROJECTILES = TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("c", "projectiles"));
   private record ConfigSnapshot(ConfigData data, Set<String> firearms, Set<String> blocked, Set<String> namespaces, Set<String> projectiles,int revision,
        ConcurrentHashMap<String, Kind> kinds, ConcurrentHashMap<String, Optional<TaczProfile>> profiles) {}
   private static final java.util.concurrent.atomic.AtomicInteger revision=new java.util.concurrent.atomic.AtomicInteger();
   private static volatile ConfigSnapshot snapshot=new ConfigSnapshot(ConfigData.createDefault(),Set.of(),Set.of(),Set.of(),Set.of(),1,new ConcurrentHashMap<>(),new ConcurrentHashMap<>());
   private static final ConcurrentHashMap<Class<?>, Boolean> CLASS_FIREARM_CACHE = new ConcurrentHashMap<>();
   private static boolean initialized;
   private static volatile boolean taczChecked;
   private static Class<?> taczIGunClass;
   private static volatile boolean sbwChecked;
   private static OpenWeapons.SuperbWarfareBridge sbwBridge;

   private OpenWeapons() {
   }

   static void init(IEventBus var0) {
      if (!initialized) {
         initialized = true;
         reloadConfig();
         NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent var0x) -> reloadConfig());
      }
   }

   static Path configPath() {
      return FMLPaths.CONFIGDIR.get().resolve("bustling/weapons.json");
   }

   static int configRevision() {
      return snapshot.revision;
   }

   static void reloadConfig() {
      try {
         reloadConfigFrom(configPath(), true);
      } catch (RuntimeException var1) {
         Bustling.LOGGER.warn("Could not load Bustling weapons.json, using defaults", var1);
         applyConfig(OpenWeapons.ConfigData.createDefault());
      }
   }

   static void reloadConfigFrom(Path var0, boolean var1) {
      OpenWeapons.ConfigData var2 = null;
      if (var0 != null) {
         try {
            if (Files.isRegularFile(var0)) {
               long var3 = Files.size(var0);
               if (var3 > 524288L) {
                  Bustling.LOGGER.warn("Skipping oversized Bustling weapons.json ({} bytes > {} cap)", var3, 524288L);
               } else {
                  String var5 = Files.readString(var0, StandardCharsets.UTF_8);
                  var2 = (OpenWeapons.ConfigData)GSON.fromJson(var5, OpenWeapons.ConfigData.class);
               }
            } else if (var1) {
               OpenWeapons.ConfigData var7 = OpenWeapons.ConfigData.createDefault();
               Files.createDirectories(var0.getParent());
               Files.writeString(var0, GSON.toJson(var7), StandardCharsets.UTF_8);
               var2 = var7;
            }
         } catch (RuntimeException | IOException var6) {
            Bustling.LOGGER.warn("Failed reading open weapons config {}: {}", var0, var6.getMessage());
         }
      }

      applyConfig(var2 != null ? var2 : OpenWeapons.ConfigData.createDefault());
   }

   private static synchronized void applyConfig(OpenWeapons.ConfigData var0) {
      OpenWeapons.ConfigData var1 = OpenWeapons.ConfigData.createDefault();
      if (var0.firearmNamespaces == null) {
         var0.firearmNamespaces = var1.firearmNamespaces;
      }

      if (var0.firearmKeywords == null) {
         var0.firearmKeywords = var1.firearmKeywords;
      }

      if (var0.nonWeaponKeywords == null) {
         var0.nonWeaponKeywords = var1.nonWeaponKeywords;
      }

      if (var0.projectileKeywords == null) {
         var0.projectileKeywords = var1.projectileKeywords;
      }

      if (var0.blacklistItems == null) {
         var0.blacklistItems = new ArrayList<>();
      }

      if (var0.blacklistNamespaces == null) {
         var0.blacklistNamespaces = new ArrayList<>();
      }

      if (var0.blacklistProjectiles == null) {
         var0.blacklistProjectiles = new ArrayList<>();
      }

      if (var0.weapons == null) {
         var0.weapons = new LinkedHashMap<>();
      }

      if (var0.projectiles == null) {
         var0.projectiles = new LinkedHashMap<>();
      }

      if (!Double.isFinite(var0.projectileHitRadiusPadding)) {
         var0.projectileHitRadiusPadding = 0.28;
      }

      var0.projectileHitRadiusPadding = Math.clamp(var0.projectileHitRadiusPadding, 0.05, 1.5);
      if (!Float.isFinite(var0.projectileBaseDamage) || var0.projectileBaseDamage <= 0.0F) {
         var0.projectileBaseDamage = 10.0F;
      }

      var0.firearmKeywords=List.copyOf(lowerSet(var0.firearmKeywords));
      var0.projectileKeywords=List.copyOf(lowerSet(var0.projectileKeywords));
      var0.nonWeaponKeywords=List.copyOf(lowerSet(var0.nonWeaponKeywords));
      var0.weapons=normalize(var0.weapons); var0.projectiles=normalize(var0.projectiles);
      snapshot=new ConfigSnapshot(var0,lowerSet(var0.firearmNamespaces),lowerSet(var0.blacklistItems),lowerSet(var0.blacklistNamespaces),
          lowerSet(var0.blacklistProjectiles),revision.incrementAndGet()+1,new ConcurrentHashMap<>(),new ConcurrentHashMap<>());
      CLASS_FIREARM_CACHE.clear();TaczProfile.clearProfiles();
   }
   private static <V> Map<String,V> normalize(Map<String,V> map) {
      var out=new LinkedHashMap<String,V>();
      map.forEach((k,v)->{if(k!=null&&v!=null)out.put(k.trim().toLowerCase(Locale.ROOT),v);});
      return java.util.Collections.unmodifiableMap(out);
   }

   private static Set<String> lowerSet(List<String> var0) {
      LinkedHashSet var1 = new LinkedHashSet();

      for (String var3 : var0) {
         if (var3 != null && !var3.isBlank()) {
            var1.add(var3.trim().toLowerCase(Locale.ROOT));
         }
      }

      return Set.copyOf(var1);
   }

   static OpenWeapons.ConfigData config() {
      return snapshot.data;
   }

   static boolean isNativeTaczGun(ItemStack var0) {
      if (var0 != null && !var0.isEmpty() && !CompatState.off("tacz")) {
         Class var1 = taczIGun();
         return var1 != null && var1.isInstance(var0.getItem());
      } else {
         return false;
      }
   }

   private static Class<?> taczIGun() {
      if (!taczChecked) synchronized(OpenWeapons.class) {
         if (!taczChecked) {
            try { if(ModList.get().isLoaded("tacz"))taczIGunClass=Class.forName("com.tacz.guns.api.item.IGun"); }
            catch(ReflectiveOperationException|LinkageError ignored){} finally { taczChecked=true; }
         }
      }
      return taczIGunClass;
   }

   static boolean shouldSuppressMelee(ItemStack stack) {
      return config().suppressMeleeForFirearms && isFirearmStack(stack);
   }
   static boolean isFirearmStack(ItemStack stack) {
      if(stack==null||stack.isEmpty()||!config().enabled)return false;
      var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
      return id!=null && classify(id.toString(),stack,stack.getItem())==Kind.FIREARM;
   }

   static boolean isHitscanFirearm(ItemStack var0) {
      if (!config().enabled || var0 == null || var0.isEmpty()) {
         return false;
      } else if (!isNativeTaczGun(var0) && !isSuperbWarfareGun(var0.getItem())) {
         ResourceLocation var1 = BuiltInRegistries.ITEM.getKey(var0.getItem());
         String var2 = var1 != null ? var1.toString() : null;
         return classify(var2, var0, var0.getItem()) != OpenWeapons.Kind.FIREARM ? false : isHitscanFirearmId(var2, var0);
      } else {
         return false;
      }
   }

   static boolean isHitscanFirearmId(String var0, ItemStack var1) {
      if (var0 != null && !var0.isBlank()) {
         OpenWeapons.WeaponRule var2 = matchWeaponRule(var0, var1);
         if (var2 != null && var2.hitscan != null) {
            return var2.hitscan;
         } else {
            String var3 = var0.toLowerCase(Locale.ROOT);
            int var4 = var3.indexOf(58);
            if (var4 <= 0) {
               return false;
            } else {
               String var5 = var3.substring(0, var4);
               String var6 = var3.substring(var4 + 1);
               return !"pointblank".equals(var5)
                  ? false
                  : !var6.contains("rpg")
                     && !var6.contains("launcher")
                     && !var6.contains("grenade")
                     && !var6.contains("rocket")
                     && !var6.contains("bazooka")
                     && !var6.contains("javelin")
                     && !var6.contains("smaw")
                     && !var6.contains("at4")
                     && !var6.contains("m79")
                     && !var6.contains("mgl");
            }
         }
      } else {
         return false;
      }
   }

   static boolean isFirearm(Emitter var0, int var1) {
      if (var0 == null) {
         return false;
      } else {
         CrowdLoadouts.Choice var2 = TaczProfile.choice(var0, var1);
         if (var2 != null && !var2.empty()) {
            if (CompatState.off("tacz") || var2.gun() == null && !var2.item().startsWith("tacz:")) {
               return !config().enabled ? false : classifyId(var2.item()) == OpenWeapons.Kind.FIREARM;
            } else {
               return true;
            }
         } else {
            return false;
         }
      }
   }

   static boolean isRangedWeapon(Emitter var0, int var1) {
      if (var0 == null) {
         return false;
      } else {
         CrowdLoadouts.Choice var2 = TaczProfile.choice(var0, var1);
         if (var2 != null && !var2.empty()) {
            return CompatState.off("tacz") || var2.gun() == null && !var2.item().startsWith("tacz:") ? isRangedWeaponId(var2.item()) : true;
         } else {
            return false;
         }
      }
   }

   static boolean isRangedWeaponId(String var0) {
      if (var0 == null || var0.isEmpty() || "minecraft:air".equals(var0)) {
         return false;
      } else if (!CompatState.off("tacz") && var0.startsWith("tacz:")) {
         return true;
      } else if ("minecraft:bow".equals(var0) || "minecraft:crossbow".equals(var0) || "minecraft:trident".equals(var0)) {
         return true;
      } else if (!config().enabled) {
         return false;
      } else {
         OpenWeapons.Kind var1 = classifyId(var0);
         return var1 == OpenWeapons.Kind.FIREARM || var1 == OpenWeapons.Kind.BOW;
      }
   }

   static OpenWeapons.Kind classifyId(String var0) {
      var snap=snapshot;
      if (var0 != null && !var0.isEmpty() && !"minecraft:air".equals(var0)) {
         if (var0.startsWith("tacz:") && CompatState.off("tacz")) return Kind.NONE;
         OpenWeapons.Kind var1 = snap.kinds.get(var0);
         if (var1 != null) {
            return var1;
         } else {
            Item var2 = resolveItem(var0);
            ItemStack var3 = var2 != null ? var2.getDefaultInstance() : ItemStack.EMPTY;
            OpenWeapons.Kind var4 = classify(var0, var3, var2);
         if(snap.kinds.size()<8192)snap.kinds.put(var0,var4);
            return var4;
         }
      } else {
         return OpenWeapons.Kind.NONE;
      }
   }

   static OpenWeapons.Kind classify(String var0, ItemStack var1, Item var2) {
      var snap=snapshot; ConfigData var3 = snap.data;
      if (var0 != null && !var0.isEmpty()) {
         String var4 = var0.toLowerCase(Locale.ROOT);
         int var5 = var4.indexOf(58);
         String var6 = var5 > 0 ? var4.substring(0, var5) : "minecraft";
         if ("tacz".equals(var6) && CompatState.off("tacz")) {
            return OpenWeapons.Kind.NONE;
         }

         if (snap.blocked.contains(var4) || snap.namespaces.contains(var6)) {
            return OpenWeapons.Kind.NONE;
         }
      }

      if (var1 != null && !var1.isEmpty() && var1.is(TAG_BLACKLIST)) {
         return OpenWeapons.Kind.NONE;
      } else {
         OpenWeapons.WeaponRule var8 = matchWeaponRule(var0, var1);
         if (var8 != null) {
            return parseRuleKind(var8.type);
         } else {
            if (var2 != null) {
               if(var2 instanceof net.minecraft.world.item.SpawnEggItem || var2 instanceof net.minecraft.world.item.ArmorItem ||
                  var2 instanceof net.minecraft.world.item.SwordItem || var2 instanceof net.minecraft.world.item.DiggerItem ||
                  var2 instanceof net.minecraft.world.item.ShieldItem || var2 instanceof net.minecraft.world.item.PotionItem)return Kind.NONE;
               if (!CompatState.off("tacz") && isNativeTaczGun(var1)) {
                  return OpenWeapons.Kind.FIREARM;
               }

               if (isSuperbWarfareGun(var2)) {
                  return OpenWeapons.Kind.FIREARM;
               }
            }

            if (var1 != null && !var1.isEmpty()) {
               if (var1.is(TAG_FIREARMS) || var1.is(TAG_GUNS) || var1.is(TAG_C_GUNS) || var1.is(TAG_FORGE_GUNS) || var1.is(TAG_SBW_GUNS)) {
                  return OpenWeapons.Kind.FIREARM;
               }

               if (var1.is(TAG_RANGED) || var1.is(TAG_C_RANGED) || var1.is(TAG_C_BOW) || var1.is(TAG_C_CROSSBOW)) {
                  return OpenWeapons.Kind.BOW;
               }

               try {
                  boolean var9 = var1.getTags().anyMatch(var0x -> {
                     String var1x = var0x.location().getPath();
                     return "guns".equals(var1x) || "gun".equals(var1x) || "firearms".equals(var1x) || var1x.endsWith("/guns") || var1x.endsWith("/firearms");
                  });
                  if (var9) {
                     return OpenWeapons.Kind.FIREARM;
                  }
               } catch (RuntimeException var7) {
               }
            }

            if (var2 instanceof BowItem || var2 instanceof CrossbowItem || var2 instanceof TridentItem || var2 instanceof ProjectileWeaponItem) {
               return OpenWeapons.Kind.BOW;
            } else if (var2 instanceof BlockItem) {
               return OpenWeapons.Kind.NONE;
            } else if (!var3.autoDetectFirearms) {
               return OpenWeapons.Kind.NONE;
            } else if (var2 != null && isFirearmClass(var2.getClass())) {
               return OpenWeapons.Kind.FIREARM;
            } else {
               return var0 != null && matchesFirearmHeuristic(var0, var3) ? OpenWeapons.Kind.FIREARM : OpenWeapons.Kind.NONE;
            }
         }
      }
   }

   private static OpenWeapons.Kind parseRuleKind(String var0) {
      if (var0 == null) {
         return OpenWeapons.Kind.FIREARM;
      } else {
         String var1 = var0.trim().toLowerCase(Locale.ROOT);

         return switch (var1) {
            case "firearm", "gun" -> OpenWeapons.Kind.FIREARM;
            case "bow", "ranged", "crossbow" -> OpenWeapons.Kind.BOW;
            case "melee" -> OpenWeapons.Kind.MELEE;
            case "ignore", "none", "disabled" -> OpenWeapons.Kind.NONE;
            default -> OpenWeapons.Kind.FIREARM;
         };
      }
   }

   private static boolean isFirearmClass(Class<?> var0) {
      Boolean var1 = CLASS_FIREARM_CACHE.get(var0);
      if (var1 != null) {
         return var1;
      } else {
         boolean var2 = false;

         for (Class var3 = var0; var3 != null && var3 != Object.class && var3 != Item.class; var3 = var3.getSuperclass()) {
            String var4 = var3.getSimpleName().toLowerCase(Locale.ROOT);
            String var5 = var3.getName().toLowerCase(Locale.ROOT);
            if (var4.contains("ammo") || var4.contains("cartridge") || var4.contains("accessory") || var4.contains("bullet")
               ||var4.contains("muzzle")||var4.contains("silencer")||var4.contains("casing")||var4.contains("shell")||var4.contains("grip")
               || var4.contains("attachment")
               || var4.contains("scope")
               || var4.contains("magazine")
               || var4.contains("blueprint")
               || var4.contains("block")) {
               break;
            }

            if (var4.equals("gunitem")
               || var4.endsWith("gunitem")
               || var4.contains("firearm")
               || var4.contains("rifleitem")
               || var4.contains("pistolitem")
               || var4.contains("shotgunitem")
               || var4.contains("sniperitem")
               || var4.contains("launcheritem")
               || var4.contains("blasteritem")
               || var4.contains("potatocannon")
               || var4.contains("musketitem")
               || var5.contains(".item.gun.")
               || var5.contains(".items.gun.")) {
               var2 = true;
               break;
            }
         }

         CLASS_FIREARM_CACHE.put(var0, var2);
         return var2;
      }
   }

   static boolean matchesFirearmHeuristic(String var0, OpenWeapons.ConfigData var1) {
      String var2 = var0.toLowerCase(Locale.ROOT);
      int var3 = var2.indexOf(58);
      if (var3 <= 0) {
         return false;
      } else {
         String var4 = var2.substring(0, var3);
         String var5 = var2.substring(var3 + 1);
         if ("minecraft".equals(var4)) {
            return false;
         } else {
            String[] var6 = var5.split("[^a-z0-9]+");

            for (String var8 : var1.nonWeaponKeywords) {
               if (var8 != null && !var8.isEmpty()) {
                  if(var8.contains("_") && ("_"+var5+"_").contains("_"+var8+"_"))return false;
                  for (String var12 : var6) {
                     if (var12.equals(var8)) {
                        return false;
                     }
                  }
               }
            }

            boolean var14 = snapshot.firearms.contains(var4);
            if (var14 && FIREARM_MODEL_CODE.matcher(var5).matches()) {
               return true;
            } else {
               for (String var16 : var1.firearmKeywords) {
                  if (var16 != null && !var16.isEmpty()) {
                     for (String var13 : var6) {
                        if (var13.equals(var16) || var14 && var13.contains(var16)) {
                           return true;
                        }
                     }
                  }
               }

               return false;
            }
         }
      }
   }

   static OpenWeapons.WeaponRule matchWeaponRule(String var0, ItemStack var1) {
      var var2 = config().weapons;
      if (var2 != null && !var2.isEmpty()) {
         if (var0 != null) {
            OpenWeapons.WeaponRule var3 = (OpenWeapons.WeaponRule)var2.get(var0);
            if (var3 != null) {
               return var3;
            }

            String var4 = var0.toLowerCase(Locale.ROOT);
            var3 = (OpenWeapons.WeaponRule)var2.get(var4);
            if (var3 != null) {
               return var3;
            }

            int var5 = var4.indexOf(58);
            if (var5 > 0) {
               OpenWeapons.WeaponRule var6 = (OpenWeapons.WeaponRule)var2.get(var4.substring(0, var5) + ":*");
               if (var6 != null) {
                  return var6;
               }
            }
         }

         if (var1 != null && !var1.isEmpty()) {
            for (Entry var9 : var2.entrySet()) {
               String var10 = (String)var9.getKey();
               if (var10 != null && var10.startsWith("#")) {
                  ResourceLocation var11 = ResourceLocation.tryParse(var10.substring(1));
                  if (var11 != null && var1.is(TagKey.create(Registries.ITEM, var11))) {
                     return (OpenWeapons.WeaponRule)var9.getValue();
                  }
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   static OpenWeapons.ProjectileRule matchProjectileRule(Entity var0) {
      var var1 = config().projectiles;
      if (var0 != null && var1 != null && !var1.isEmpty()) {
         ResourceLocation var2 = BuiltInRegistries.ENTITY_TYPE.getKey(var0.getType());
         if (var2 != null) {
            String var3 = var2.toString();
            OpenWeapons.ProjectileRule var4 = (OpenWeapons.ProjectileRule)var1.get(var3);
            if (var4 != null) {
               return var4;
            }

            var4 = (OpenWeapons.ProjectileRule)var1.get(var2.getNamespace() + ":*");
            if (var4 != null) {
               return var4;
            }
         }

         for (Entry var9 : var1.entrySet()) {
            String var5 = (String)var9.getKey();
            if (var5 != null && var5.startsWith("#")) {
               ResourceLocation var6 = ResourceLocation.tryParse(var5.substring(1));
               if (var6 != null && var0.getType().is(TagKey.create(Registries.ENTITY_TYPE, var6))) {
                  return (OpenWeapons.ProjectileRule)var9.getValue();
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   static boolean isBlacklistedProjectile(Entity var0) {
      if (var0 == null) {
         return true;
      } else if (var0.getType().is(TAG_PROJECTILE_BLACKLIST)) {
         return true;
      } else {
         ResourceLocation var1 = BuiltInRegistries.ENTITY_TYPE.getKey(var0.getType());
         if (var1 != null) {
            String var2 = var1.toString().toLowerCase(Locale.ROOT);
            if (snapshot.projectiles.contains(var2) || snapshot.namespaces.contains(var1.getNamespace().toLowerCase(Locale.ROOT))) {
               return true;
            }
         }

         OpenWeapons.ProjectileRule var3 = matchProjectileRule(var0);
         return var3 != null && Boolean.TRUE.equals(var3.ignore);
      }
   }

   static TaczProfile lookupProfile(Emitter var0, int var1) {
      if (config().enabled && var0 != null) {
         CrowdLoadouts.Choice var2 = TaczProfile.choice(var0, var1);
         if (var2 != null && !var2.empty()) {
            String var3 = var2.item();
            if (var3 == null || var3.isEmpty()) {
               return null;
            } else if (!"minecraft:bow".equals(var3) && !"minecraft:crossbow".equals(var3) && !"minecraft:trident".equals(var3)) {
            var snap=snapshot; Optional var4 = snap.profiles.get(var3);
               if (var4 != null) {
                  return (TaczProfile)var4.orElse(null);
               } else {
                  Item var5 = resolveItem(var3);
                  ItemStack var6 = var5 != null ? var5.getDefaultInstance() : ItemStack.EMPTY;
                  OpenWeapons.Kind var7 = classify(var3, var6, var5);
                  TaczProfile var8 = null;
                  if (var7 == OpenWeapons.Kind.FIREARM) {
                     var8 = buildFirearmProfile(var3, var6, var5);
                  }

               if(snap.profiles.size()<4096)snap.profiles.put(var3, Optional.ofNullable(var8));
                  return var8;
               }
            } else {
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static TaczProfile buildFirearmProfile(String var0, ItemStack var1, Item var2) {
      OpenWeapons.WeaponRule var3 = matchWeaponRule(var0, var1);
      TaczProfile var4 = null;
      if (var2 != null && isSuperbWarfareGun(var2)) {
         var4 = querySuperbWarfareProfile(var1, var0);
      }

      if (var4 == null) {
         var4 = defaultArchetypeProfile(var0);
      }

      if (var3 == null) {
         return var4;
      } else {
         int var5 = var3.rpm != null ? Math.clamp((long)var3.rpm.intValue(), 10, 2400) : var4.rpm();
         int var6 = var3.capacity != null ? Math.clamp((long)var3.capacity.intValue(), 1, 250) : var4.capacity();
         int var7 = var3.reloadTicks != null ? Math.clamp((long)var3.reloadTicks.intValue(), 5, 200) : var4.reloadTicks();
         int var8 = var3.igniteTicks != null ? Math.max(0, var3.igniteTicks) : var4.igniteTicks();
         float var9 = var3.splashRadius != null ? Math.clamp(var3.splashRadius, 0.0F, 8.0F) : var4.splashRadius();
         float var10 = var3.splashDamage != null ? Math.clamp(var3.splashDamage, 0.0F, 12.0F) : var4.splashDamage();
         float var11 = var3.damage != null ? Math.clamp(var3.damage, 0.5F, 40.0F) : var4.damage();
         int var12 = var3.pellets != null ? Math.clamp((long)var3.pellets.intValue(), 1, 12) : var4.pellets();
         float var13 = var3.impulse != null ? Math.clamp(var3.impulse, 0.0F, 3.0F) : var4.impulse();
         return new TaczProfile(var5, var6, var7, var8, var9, var10, var11, var12, var13);
      }
   }

   static TaczProfile defaultArchetypeProfile(String var0) {
      String var1 = var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
      if (var1.contains("shotgun")
         || var1.contains("m870")
         || var1.contains("aa_12")
         || var1.contains("aa12")
         || var1.contains("spas")
         || var1.contains("mossberg")
         || var1.contains("super_shorty")
         || var1.contains("ksg")) {
         return new TaczProfile(95, 8, 46, 0, 0.0F, 0.0F, 4.2F, 5, 0.55F);
      } else if (var1.contains("sniper")
         || var1.contains("awm")
         || var1.contains("awp")
         || var1.contains("barrett")
         || var1.contains("m98b")
         || var1.contains("m24")
         || var1.contains("mosin")
         || var1.contains("kar98")
         || var1.contains("svd")
         || var1.contains("ntw")
         || var1.contains("railgun")
         || var1.contains("dmr")
         || var1.contains("mk14")) {
         return new TaczProfile(45, 5, 52, 0, 0.0F, 0.0F, 11.0F, 1, 0.65F);
      } else if (var1.contains("rpg")
         || var1.contains("javelin")
         || var1.contains("launcher")
         || var1.contains("bazooka")
         || var1.contains("m79")
         || var1.contains("mgl")
         || var1.contains("cannon")) {
         return new TaczProfile(28, 1, 64, 0, 3.2F, 7.0F, 10.0F, 1, 0.9F);
      } else if (var1.contains("minigun")
         || var1.contains("lmg")
         || var1.contains("m249")
         || var1.contains("pkm")
         || var1.contains("rpk")
         || var1.contains("mg42")
         || var1.contains("m60")) {
         return new TaczProfile(720, 75, 68, 0, 0.0F, 0.0F, 5.5F, 1, 0.3F);
      } else if (var1.contains("smg")
         || var1.contains("mp5")
         || var1.contains("mp7")
         || var1.contains("vector")
         || var1.contains("ump")
         || var1.contains("p90")
         || var1.contains("uzi")
         || var1.contains("ppsh")
         || var1.contains("mac10")
         || var1.contains("tec9")) {
         return new TaczProfile(750, 30, 38, 0, 0.0F, 0.0F, 4.8F, 1, 0.25F);
      } else {
         return !var1.contains("pistol")
               && !var1.contains("glock")
               && !var1.contains("m1911")
               && !var1.contains("deagle")
               && !var1.contains("revolver")
               && !var1.contains("beretta")
               && !var1.contains("usp")
               && !var1.contains("trachelium")
               && !var1.matches(".*(?:^|[:_])m9(?:$|[_0-9]).*")
            ? new TaczProfile(540, 30, 44, 0, 0.0F, 0.0F, 6.5F, 1, 0.35F)
            : new TaczProfile(260, 15, 34, 0, 0.0F, 0.0F, 5.5F, 1, 0.25F);
      }
   }

   private static Item resolveItem(String var0) {
      try {
         ResourceLocation var1 = ResourceLocation.tryParse(var0);
         return var1 == null ? null : (Item)BuiltInRegistries.ITEM.getOptional(var1).orElse(null);
      } catch (RuntimeException var2) {
         return null;
      }
   }

   static boolean isSuperbWarfareGun(Item var0) {
      if (var0 == null) {
         return false;
      } else {
         OpenWeapons.SuperbWarfareBridge var1 = sbwBridge();
         if (var1 != null && var1.gunItemClass != null) {
            return var1.gunItemClass.isInstance(var0);
         } else {
            String var2 = var0.getClass().getName();
            return !(var0 instanceof net.minecraft.world.item.BlockItem) && var2.contains("superbwarfare") && var2.toLowerCase(Locale.ROOT).contains("gun");
         }
      }
   }

   private static TaczProfile querySuperbWarfareProfile(ItemStack var0, String var1) {
      TaczProfile var2 = defaultArchetypeProfile(var1);
      OpenWeapons.SuperbWarfareBridge var3 = sbwBridge();
      if (var3 != null && var3.gunDataFrom != null && var0 != null && !var0.isEmpty()) {
         try {
            Object var4 = var3.gunDataFrom.invoke(null, var0);
            if (var4 == null) {
               return var2;
            } else {
               int var5 = readSbwInt(var4, var3.propRpm, "rpm", var2.rpm());
               int var6 = readSbwInt(var4, var3.propMagazine, "magazine", var2.capacity());
               int var7 = readSbwInt(var4, var3.propEmptyReload, "emptyReloadTime", var2.reloadTicks());
               float var8 = readSbwFloat(var4, var3.propDamage, "damage", var2.damage());
               int var9 = readSbwInt(var4, var3.propProjAmount, "projectileAmount", var2.pellets());
               float var10 = readSbwFloat(var4, var3.propExplosionRadius, "explosionRadius", var2.splashRadius());
               float var11 = readSbwFloat(var4, var3.propExplosionDamage, "explosionDamage", var2.splashDamage());
               return new TaczProfile(
                  Math.clamp((long)var5, 15, 2000),
                  Math.clamp((long)var6, 1, 250),
                  Math.clamp((long)var7, 10, 160),
                  0,
                  Math.clamp(var10, 0.0F, 8.0F),
                  Math.clamp(var11, 0.0F, 12.0F),
                  Math.clamp(var8, 1.0F, 32.0F),
                  Math.clamp((long)var9, 1, 10),
                  var2.impulse()
               );
            }
         } catch (Throwable var12) {
            return var2;
         }
      } else {
         return var2;
      }
   }

   private static int readSbwInt(Object var0, Object var1, String var2, int var3) {
      Number var4 = readSbwNumber(var0, var1, var2);
      return var4 != null && var4.intValue() > 0 ? var4.intValue() : var3;
   }

   private static float readSbwFloat(Object var0, Object var1, String var2, float var3) {
      Number var4 = readSbwNumber(var0, var1, var2);
      return var4 != null && Float.isFinite(var4.floatValue()) && var4.floatValue() > 0.0F ? var4.floatValue() : var3;
   }

   private static Number readSbwNumber(Object var0, Object var1, String var2) {
      OpenWeapons.SuperbWarfareBridge var3 = sbwBridge();
      if (var3 == null) {
         return null;
      } else {
         try {
            if (var3.gunDataGet != null && var1 != null && var3.gunDataGet.invoke(var0, var1) instanceof Number var12) {
               return var12;
            }
         } catch (Throwable var10) {
         }

         try {
            Method var11 = var0.getClass().getMethod(var2);
            Object var5 = var11.invoke(var0);
            if (var5 instanceof Number var13) {
               return var13;
            }

            if (var5 != null) {
               Method var6 = var5.getClass().getMethod("get");
               if (var6.invoke(var5) instanceof Number var8) {
                  return var8;
               }
            }
         } catch (Throwable var9) {
         }

         return null;
      }
   }

   private static SuperbWarfareBridge sbwBridge() {
      if(!sbwChecked)synchronized(OpenWeapons.class){
         if(!sbwChecked) {
            try { if(ModList.get().isLoaded("superbwarfare"))sbwBridge=SuperbWarfareBridge.load(); }
            catch(ReflectiveOperationException|LinkageError ignored){} finally {sbwChecked=true;}
         }
      }
      return sbwBridge;
   }

   static final class ConfigData {
      boolean enabled = true;
      boolean autoDetectFirearms = true;
      boolean autoDetectProjectiles = true;
      boolean suppressMeleeForFirearms = true;
      double projectileHitRadiusPadding = 0.28;
      float projectileBaseDamage = 10.0F;
      List<String> firearmNamespaces = new ArrayList<>(
         List.of(
            "superbwarfare",
            "pointblank",
            "cgm",
            "scguns",
            "jeg",
            "tac",
            "tacz",
            "mwc",
            "vic",
            "marbledsarsenal",
            "lesraisinsadd",
            "gunsmithlib",
            "guns",
            "avp"
         )
      );
      List<String> firearmKeywords = new ArrayList<>(
         List.of(
            "gun",
            "rifle",
            "pistol",
            "shotgun",
            "sniper",
            "smg",
            "carbine",
            "revolver",
            "launcher",
            "bazooka",
            "cannon",
            "blaster",
            "firearm",
            "musket",
            "flintlock",
            "lmg",
            "dmr",
            "handgun",
            "autogun",
            "minigun",
            "railgun",
            "ak",
            "ak47",
            "ak74",
            "hk",
            "hk416",
            "m4",
            "m4a1",
            "m16",
            "m9",
            "m14",
            "m24",
            "m60",
            "m79",
            "m870",
            "m249",
            "m1911",
            "mk14",
            "mk18",
            "mp5",
            "mp7",
            "glock",
            "scar",
            "scarl",
            "scarh",
            "aug",
            "famas",
            "g36",
            "g36c",
            "awp",
            "awm",
            "deagle",
            "vector",
            "ump",
            "p90",
            "spas",
            "aa12",
            "rpg",
            "javelin",
            "beretta",
            "mosin",
            "kar98",
            "svd",
            "sks",
            "rpk",
            "pkm",
            "uzi",
            "ppsh",
            "barrett",
            "mg42",
            "fal",
            "galil",
            "groza",
            "qbz",
            "qbu",
            "usp",
            "mac10",
            "tec9",
            "kriss",
            "taser",
            "bocek",
            "mgl",
            "ntw",
            "trachelium",
            "minigun"
         )
      );
      List<String> nonWeaponKeywords = new ArrayList<>(
         List.of(
            "ammo",
            "bullet",
            "magazine",
            "mag",
            "clip",
            "scope",
            "sight",
            "muzzle",
            "suppressor",
            "silencer",
            "barrel",
            "stock",
            "grip",
            "laser",
            "attachment",
            "blueprint",
            "part",
            "casing",
            "shell",
            "box",
            "crate",
            "table",
            "workbench",
            "bench",
            "kit",
            "perk",
            "chip",
            "core",
            "battery",
            "container",
            "pack",
            "armor",
            "helmet",
            "vest",
            "boots",
            "pants",
            "leggings",
            "chestplate",
            "uniform",
            "mask",
            "goggles",
            "nvg",
            "hat",
            "bag",
            "case",
            "pouch",
            "skin",
            "camo",
            "charm",
            "sticker",
            "decal",
            "paint",
            "dye",
            "key",
            "card",
            "manual",
            "book",
            "recipe",
            "schematic",
            "badge",
            "coin",
            "token",
            "ingot",
            "ore",
            "plate",
            "spring",
            "scrap",
            "steel",
            "alloy",
            "metal",
            "rubber",
            "plastic",
            "material",
            "powder",
            "primer",
            "circuit",
            "motor",
            "engine",
            "fuel",
            "oil",
            "tool",
            "wrench",
            "repair",
            "medkit",
            "bandage",
            "syringe",
            "ration",
            "food",
            "spawn_egg",
            "mine",
            "c4",
            "drone",
            "vehicle",
            "tank",
            "turret",
            "radar",
            "trophy",
            "dummy"
         )
      );
      List<String> projectileKeywords = new ArrayList<>(
         List.of(
            "bullet",
            "projectile",
            "shell",
            "pellet",
            "slug",
            "missile",
            "rocket",
            "laser",
            "plasma",
            "bolt",
            "dart",
            "grenade",
            "mortar",
            "shrapnel",
            "round",
            "cannonball",
            "needle",
            "beam",
            "shot",
            "ammo"
         )
      );
      List<String> blacklistItems = new ArrayList<>();
      List<String> blacklistNamespaces = new ArrayList<>();
      List<String> blacklistProjectiles = new ArrayList<>();
      Map<String, OpenWeapons.WeaponRule> weapons = new LinkedHashMap<>();
      Map<String, OpenWeapons.ProjectileRule> projectiles = new LinkedHashMap<>();

      static OpenWeapons.ConfigData createDefault() {
         OpenWeapons.ConfigData var0 = new OpenWeapons.ConfigData();
         OpenWeapons.WeaponRule var1 = new OpenWeapons.WeaponRule();
         var1.type = "firearm";
         var1.rpm = 600;
         var1.capacity = 30;
         var1.reloadTicks = 44;
         var1.damage = 7.5F;
         var1.pellets = 1;
         var1.impulse = 0.35F;
         var1.speed = 120.0F;
         var1.igniteTicks = 0;
         var1.splashRadius = 0.0F;
         var1.splashDamage = 0.0F;
         var1.hitscan = false;
         var1.shootSound = "minecraft:entity.firework_rocket.blast";
         var1.reloadSound = "minecraft:block.iron_trapdoor.close";
         var1.tracerColor = new float[]{1.0F, 0.85F, 0.35F};
         var0.weapons.put("example:custom_rifle", var1);
         OpenWeapons.ProjectileRule var2 = new OpenWeapons.ProjectileRule();
         var2.damage = 18.0F;
         var2.headshotMultiplier = 1.6F;
         var2.knockback = 1.2F;
         var2.explosive = true;
         var2.explosionRadius = 3.5F;
         var2.explosionDamage = 16.0F;
         var2.allowDismember = true;
         var2.discardOnHit = true;
         var0.projectiles.put("example:custom_shell", var2);
         return var0;
      }
   }

   static enum Kind {
      NONE,
      FIREARM,
      BOW,
      MELEE;
   }

   static final class ProjectileRule {
      Float damage;
      Float headshotMultiplier;
      Float knockback;
      Boolean explosive;
      Float explosionRadius;
      Float explosionDamage;
      Boolean allowDismember;
      Boolean discardOnHit;
      Boolean ignore;
   }

   private record SuperbWarfareBridge(
      Class<?> gunItemClass,
      Method gunDataFrom,
      Method gunDataGet,
      Object propRpm,
      Object propMagazine,
      Object propEmptyReload,
      Object propDamage,
      Object propProjAmount,
      Object propExplosionRadius,
      Object propExplosionDamage
   ) {
      static OpenWeapons.SuperbWarfareBridge load() throws ReflectiveOperationException {
         Class var0 = Class.forName("com.atsuishio.superbwarfare.item.gun.GunItem");
         Method var1 = null;
         Method var2 = null;
         Object var3 = null;
         Object var4 = null;
         Object var5 = null;
         Object var6 = null;
         Object var7 = null;
         Object var8 = null;
         Object var9 = null;

         try {
            Class var10 = Class.forName("com.atsuishio.superbwarfare.data.gun.GunData");
            var1 = var10.getMethod("from", ItemStack.class);
            Class var11 = Class.forName("com.atsuishio.superbwarfare.data.gun.GunProp");
            var2 = var10.getMethod("get", var11);
            var3 = staticField(var11, "RPM");
            var4 = staticField(var11, "MAGAZINE");
            var5 = staticField(var11, "EMPTY_RELOAD_TIME");
            var6 = staticField(var11, "DAMAGE");
            var7 = staticField(var11, "PROJECTILE_AMOUNT");
            var8 = staticField(var11, "EXPLOSION_RADIUS");
            var9 = staticField(var11, "EXPLOSION_DAMAGE");
         } catch (Throwable var12) {
         }

         return new OpenWeapons.SuperbWarfareBridge(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9);
      }

      private static Object staticField(Class<?> var0, String var1) {
         try {
            Field var2 = var0.getField(var1);
            return var2.get(null);
         } catch (Throwable var3) {
            return null;
         }
      }
   }

   static final class WeaponRule {
      String type = "firearm";
      Integer rpm;
      Integer capacity;
      Integer reloadTicks;
      Float damage;
      Integer pellets;
      Float impulse;
      Float speed;
      Integer igniteTicks;
      Float splashRadius;
      Float splashDamage;
      Boolean hitscan;
      String shootSound;
      String reloadSound;
      float[] tracerColor;
   }
}
