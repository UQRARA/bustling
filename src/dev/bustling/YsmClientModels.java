package dev.bustling;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent.Post;
import net.neoforged.neoforge.common.util.TriState;

public final class YsmClientModels {
   private static final String PREFIX = "bustling:ysm_model/";
   private static final int REFRESH_TICKS = 20;
   private static final int PROXY_TTL = 200;
   private static final Map<YsmClientModels.ProxyKey, YsmClientModels.Proxy> PROXIES = new HashMap<>();
   private static ClientLevel level;
   private static Marker seatedRenderVehicle;
   private static YsmClientModels.Bindings api;
   private static boolean attempted;
   private static int tick;
   private static int revision;
   private static Map<String, YsmClientModels.Model> models = Map.of();
   private static Map<?, ?> lastCatalog;
   private static Set<?> lastPermissions = Set.of();
   private static String lastLanguage;

   private YsmClientModels() {
   }

   static boolean isCrowdPlayer(Entity var0) {
      return var0 instanceof YsmClientModels.CrowdPlayer || NativeAnimLayer.isNativePlayer(var0);
   }

   static boolean available() {
      if (!attempted && YsmSupport.available()) {
         attempted = true;
         try {
            api = YsmClientModels.Bindings.load();
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var4) {
            disable(var4);
         }
      }
      return api != null;
   }

   static void suppressForNative(Player player) {
      if (player != null && available() && api.suppress() != null) {
         try {
            Object attached = ((Optional<?>)api.attachment().invoke(null, player)).orElse(null);
            if (attached != null) {
               api.suppress().invoke(attached, Boolean.TRUE);
            }
         } catch (RuntimeException | LinkageError | ReflectiveOperationException ignored) {
         }
      }
   }

   static String rowId(String var0) {
      return "bustling:ysm_model/" + var0;
   }

   static boolean isModelRow(String var0) {
      return var0 != null && var0.startsWith("bustling:ysm_model/");
   }

   static void reloadLocalModels() {
      IntegratedServer var0 = Minecraft.getInstance().getSingleplayerServer();
      if (var0 != null && YsmSupport.available()) {
         var0.execute(() -> var0.getCommands().performPrefixedCommand(var0.createCommandSourceStack(), "ysm model reload"));
      }
   }

   static int revision() {
      return revision;
   }

   static List<YsmClientModels.Model> models() {
      return WorldSystem.isCompatDisabled("yes_steve_model") ? List.of() : List.copyOf(models.values());
   }

   static ClientSkinPacks.Listing firstListing() {
      Iterator var0 = models.values().iterator();
      return var0.hasNext() ? ((YsmClientModels.Model)var0.next()).listing() : null;
   }

   static boolean addModels(CrowdData.Emitter var0, List<YsmClientModels.Model> var1) {
      if (var0 != null && !AppearanceModes.isWhite(var0) && !var1.isEmpty()) {
         int var2 = 0;

         for (YsmClientModels.Model var3 : var1) {
            String var5 = var3.listing().rowId();
            YsmClientModels.Model var6 = models.get(var5);
            if (var6 != null && ObjectEntries.append(var0, var5, "", var6.listing().name())) {
               var2++;
            }
         }

         if (var2 == 0) {
            return false;
         } else {
            ObjectEntries.finishAdding(var0, var2);
            return true;
         }
      } else {
         return false;
      }
   }

   static ClientSkinPacks.Listing listing(String var0) {
      YsmClientModels.Model var1 = models.get(var0);
      return var1 == null ? null : var1.listing();
   }

   static void tick(Post var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.level != level) {
         clear();
         level = var1.level;
      }

      if (level != null && var1.player != null) {
         if (available()) {
            if (tick++ % 20 == 0) {
               if (!PROXIES.isEmpty()) {
                  PROXIES.values().removeIf(var0x -> tick - var0x.lastSeen > 200);
               }

               try {
                  refreshCatalog(var1.player, var1.getLanguageManager().getSelected());
               } catch (RuntimeException | LinkageError | ReflectiveOperationException var3) {
                  disable(var3);
               }
            }
         }
      }
   }

   private static void refreshCatalog(Player var0, String var1) throws ReflectiveOperationException {
      Map var2 = (Map)api.catalog().invoke(null);
      Object var3 = ((Optional)api.permissions().invoke(null, var0)).orElse(null);
      Set var4 = var3 == null ? Set.of() : (Set)api.allowedModelIds().invoke(var3);
      if (var2 != lastCatalog || !var4.equals(lastPermissions) || !var1.equals(lastLanguage)) {
         LinkedHashMap var5 = new LinkedHashMap();

         for (Entry<String, ?> var6 : ((Map<String, ?>)var2).entrySet().stream().sorted(Comparator.comparing(Entry::getKey)).toList()) {
            String var8 = (String)var6.getKey();
            Object var9 = var6.getValue();
            Object var10 = api.metadata().invoke(var9);
            if (!(Boolean)api.restricted().invoke(var10) || var4.contains(var8)) {
               String var11 = UUID.nameUUIDFromBytes(var8.getBytes(StandardCharsets.UTF_8)).toString();
               String var12 = (String)api.displayName().invoke(var9, var8);
               if (var12 == null || var12.isBlank()) {
                  var12 = var8;
               }

               String var13 = (String)api.defaultTexture().invoke(api.modelProperties().invoke(var9));
               if (var13 == null || var13.isBlank()) {
                  var13 = "default";
               }

               ClientSkinPacks.Listing var14 = new ClientSkinPacks.Listing(var11, var12, "", 1, ClientSkinPacks.Source.YSM);
               var5.put(rowId(var11), new YsmClientModels.Model(var8, var13, var14));
            }
         }

         Map var15 = lastCatalog;
         PROXIES.values()
            .removeIf(var3x -> !var5.containsKey(var3x.model.listing().rowId()) || var15 != null && var15.get(var3x.model.id()) != var2.get(var3x.model.id()));
         lastCatalog = var2;
         lastPermissions = Set.copyOf(var4);
         lastLanguage = var1;
         if (!models.equals(var5)) {
            models = var5;
            revision++;
         }
      }
   }

   static void clear() {
      level = null;
      seatedRenderVehicle = null;
      tick = 0;
      if (!models.isEmpty()) {
         revision++;
      }

      models = Map.of();
      lastCatalog = null;
      lastPermissions = Set.of();
      lastLanguage = null;
      clearProxies();
   }

   static void clearProxies() {
      PROXIES.clear();
   }

   static void releasePreview(String var0) {
      PROXIES.remove(new YsmClientModels.ProxyKey(var0, 0));
   }

   private static void disable(Throwable var0) {
      api = null;
      clear();
      Bustling.LOGGER.warn("Could not use Bustling's optional YSM client integration", var0);
   }

   public static Entity instance(String var0, int var1, String var2, String var3) {
      if (!isModelRow(var2)) {
         return MobMotion.instance(var0, var1, var2, var3);
      } else if (WorldSystem.isCompatDisabled("yes_steve_model")) {
         return null;
      } else {
         YsmClientModels.Model var4 = models.get(var2);
         if (api != null && var4 != null && level != null && level == Minecraft.getInstance().level) {
            YsmClientModels.ProxyKey var5 = new YsmClientModels.ProxyKey(var0, var1);
            YsmClientModels.Proxy var6 = PROXIES.get(var5);
            if (var6 == null || !var6.model.equals(var4)) {
               try {
                  YsmClientModels.CrowdPlayer var7 = new YsmClientModels.CrowdPlayer(level);
                  Object var8 = ((Optional)api.attachment().invoke(null, var7)).orElse(null);
                  if (var8 == null) {
                     return null;
                  }

                  api.select().invoke(var8, var4.id(), var4.texture());
                  var6 = new YsmClientModels.Proxy(var4, var7);
                  PROXIES.put(var5, var6);
               } catch (RuntimeException | LinkageError | ReflectiveOperationException var9) {
                  disable(var9);
                  return null;
               }
            }

            var6.lastSeen = tick;
            return var6.player;
         } else {
            return null;
         }
      }
   }

   public static void animate(Entity var0, CrowdData.Emitter var1, CrowdSampler.Ghost var2) {
      boolean var3 = var1 != null && CrowdRoster.mount(var1, var2.idx()) != null;
      boolean var4 = var3 || var2.move() == -3.0F;
      boolean var5 = CrowdWater.floating(var2.move());
      float var6 = CrowdWater.swimBlend(var2.move());
      boolean var7 = !var3 && var6 > 0.1F;
      if (var0 instanceof YsmClientModels.CrowdPlayer var8) {
         var8.floating = var5;
         var8.sitting = var4;
         var8.strideCadence = !var4 && !var5 ? CrowdNavigation.formationCadence(var1, var2.idx()) : 1.0;
         boolean var9 = !var5 && CrowdNavigation.grounded(var1, var2.idx());
         if (var8.onGround() != var9) {
            var8.setOnGround(var9);
         }

         CrowdNavigation.MotionPose var10 = CrowdNavigation.motionPose(var1, var2.idx());
         boolean var11 = !var4 && !var5 && var10 != null && var10.crouch > 0.45F;
         if (var8.isShiftKeyDown() != var11) {
            var8.setShiftKeyDown(var11);
         }

         Pose var12 = var4 ? Pose.SITTING : (var7 ? Pose.SWIMMING : (var11 ? Pose.CROUCHING : Pose.STANDING));
         if (var8.getPose() != var12) {
            var8.setPose(var12);
         }

         boolean var13 = var1 != null && CrowdEquipmentRender.hasTaczGun(var1, var2.idx());
         if (var13) {
            var8.swinging = false;
            var8.swingTime = 0;
            var8.attackAnim = 0.0F;
            var8.oAttackAnim = 0.0F;
            boolean var14 = CrowdNavigation.isAimingGun(var1, var2.idx());
            boolean var15 = CrowdNavigation.isFiringGun(var1, var2.idx());
            boolean var16 = CrowdNavigation.isReloadingGun(var1, var2.idx());
            long var17 = CrowdNavigation.reloadRemainingTicks(var1, var2.idx());
            TaczEquipment.syncCrowdPlayerState(var8, true, var14, var15, var16, var17);
            if (!var8.hadGunSynced || var8.wasAiming != var14 || !var8.wasFiring && var15 || !var8.wasReloading && var16) {
               triggerParallelGunRefresh(var8);
            }

            var8.hadGunSynced = true;
            var8.wasAiming = var14;
            var8.wasFiring = var15;
            var8.wasReloading = var16;
         } else {
            if (var8.hadGunSynced) {
               TaczEquipment.syncCrowdPlayerState(var8, false, false, false, false, 0L);
               triggerParallelGunRefresh(var8);
               var8.hadGunSynced = false;
               var8.wasAiming = false;
               var8.wasFiring = false;
               var8.wasReloading = false;
            }

            float var21 = var1 == null ? 0.0F : CrowdNavigation.aggroSwing(var1, var2.idx());
            long var22 = var1 == null ? Long.MIN_VALUE : CrowdNavigation.swingUntil(var1, var2.idx());
            if (var21 > 0.0F) {
               float var23 = 1.0F - var21;
               boolean var18 = !var8.wasSwinging || var8.lastSwingUntil != var22;
               var8.swinging = true;
               var8.swingingArm = InteractionHand.MAIN_HAND;
               var8.oAttackAnim = Math.max(0.0F, var23 - 0.08F);
               var8.attackAnim = var23;
               var8.swingTime = var18 ? 0 : Math.clamp((long)Math.round(var23 * 6.0F), 1, 5);
               var8.wasSwinging = true;
               var8.lastSwingUntil = var22;
            } else {
               var8.swinging = false;
               var8.attackAnim = 0.0F;
               var8.oAttackAnim = 0.0F;
               var8.swingTime = 0;
               var8.wasSwinging = false;
               var8.lastSwingUntil = Long.MIN_VALUE;
            }
         }
      } else {
         NativeAnimLayer.syncPlayerState(var0, var1, var2, var4, var5, var7);
      }

      if (var5) {
         var2 = new CrowdSampler.Ghost(var2.x(), var2.y(), var2.z(), var2.yaw(), var2.alpha(), var2.size(), var2.color(), var2.idx(), var2.gait(), var6);
      }

      MobMotion.animate(var0, var1, var2);
      NativeAnimLayer.syncMotionAfterMobMotion(var0, var1, var2);
      if (var0 instanceof TamableAnimal var19 && var19.isInSittingPose() != var4) {
         var19.setInSittingPose(var4);
      }

      if (var0.isSwimming() != var7) {
         var0.setSwimming(var7);
      }

      boolean var20 = !var5 && CrowdPace.runBlend(var2.move()) > 0.25F;
      if (var0.isSprinting() != var20) {
         var0.setSprinting(var20);
      }
   }

   private static void triggerParallelGunRefresh(Player var0) {
      if (api != null && api.forceParallelRefresh() != null) {
         try {
            Object var1 = ((Optional)api.attachment().invoke(null, var0)).orElse(null);
            if (var1 != null) {
               api.forceParallelRefresh().invoke(var1, Boolean.TRUE);
            }
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var2) {
         }
      }
   }

   static void hideNameTag(RenderNameTagEvent var0) {
      if (isCrowdPlayer(var0.getEntity())) {
         var0.setCanRender(TriState.FALSE);
      }
   }

   private record Bindings(
      Method catalog,
      Method metadata,
      Method restricted,
      Method permissions,
      Method allowedModelIds,
      Method displayName,
      Method modelProperties,
      Method defaultTexture,
      Method attachment,
      Method select,
      Method forceParallelRefresh,
      Method suppress
   ) {
      static YsmClientModels.Bindings load() throws ReflectiveOperationException {
         String var0 = "oOo0OO0O0o000OO0O000oo0o";
         String var1 = "oOoo00O0o0oO0o0oO00OO0O0";
         Class var2 = YsmSupport.type("oo0o0Oooo0OOO00OOo0OO000");
         Class var3 = YsmSupport.type("o0o0o00oo0OO0o000OOo0oo0");
         Class var4 = YsmSupport.type("OOo0o0000Ooo0o00OO0oOOoO");
         Class var5 = YsmSupport.type("OoooO0OO0000O00oo0Oo00OO");
         Method var6 = var3.getMethod("OoooO0OO0000O00oo0Oo00OO");
         Method var7 = var3.getMethod(var0);
         Method var8 = null;

         try {
            var8 = var5.getMethod("OO000o0ooOooooOOOOO0Ooo0", boolean.class);
         } catch (ReflectiveOperationException var9) {
         }

         Method suppress = null;
         try {
            suppress = var5.getMethod(var1, boolean.class);
         } catch (ReflectiveOperationException ignored) {
         }

         return new YsmClientModels.Bindings(
            var2.getMethod(var1),
            var6,
            var6.getReturnType().getMethod(var1),
            var4.getMethod(var0, Player.class),
            var4.getMethod(var0),
            var3.getMethod(var0, String.class),
            var7,
            var7.getReturnType().getMethod("ooOooOO0oO00o00o0o0oOOoO"),
            var5.getMethod(var1, Player.class),
            var5.getMethod(var0, String.class, String.class),
            var8,
            suppress
         );
      }
   }

   private static final class CrowdPlayer extends RemotePlayer {
      boolean floating;
      boolean sitting;
      boolean hadGunSynced;
      boolean wasAiming;
      boolean wasFiring;
      boolean wasReloading;
      boolean wasSwinging;
      long lastSwingUntil = Long.MIN_VALUE;
      double strideCadence = 1.0;

      CrowdPlayer(ClientLevel var1) {
         super(var1, new GameProfile(UUID.randomUUID(), "Bustling"));
         this.setOnGround(true);
      }

      public Component getDisplayName() {
         return Component.empty();
      }

      public boolean isInWater() {
         return this.floating;
      }

      public Vec3 getDeltaMovement() {
         Vec3 var1 = super.getDeltaMovement();
         return this.strideCadence == 1.0 ? var1 : var1.multiply(this.strideCadence, 1.0, this.strideCadence);
      }

      public boolean isPassenger() {
         return this.sitting || super.isPassenger();
      }

      public Entity getVehicle() {
         if (!this.sitting) {
            return super.getVehicle();
         } else {
            if (YsmClientModels.seatedRenderVehicle == null || YsmClientModels.seatedRenderVehicle.level() != this.level()) {
               YsmClientModels.seatedRenderVehicle = new Marker(EntityType.MARKER, this.level());
            }

            return YsmClientModels.seatedRenderVehicle;
         }
      }

      public void tick() {
      }
   }

   record Model(String id, String texture, ClientSkinPacks.Listing listing) {
   }

   private static final class Proxy {
      final YsmClientModels.Model model;
      final RemotePlayer player;
      int lastSeen;

      Proxy(YsmClientModels.Model var1, RemotePlayer var2) {
         this.model = var1;
         this.player = var2;
      }
   }

   private record ProxyKey(String group, int index) {
   }
}
