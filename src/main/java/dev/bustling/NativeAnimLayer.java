package dev.bustling;

import com.mojang.authlib.GameProfile;
import dev.bustling.SkinLibrary.Skin;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;

/**
 * Native vanilla PlayerRenderer bridge for near-field humanoid crowds.
 * Automatically inherits EMF, ETF, 3D Skin Layers, Punchy Moves, and compatible
 * resource packs without reflecting into third-party animation internals.
 */
public final class NativeAnimLayer {
   public static final String COMPAT_ID = "anim_layer";
   static final double MAX_DIST_SQ = 28.0 * 28.0;
   static final int MAX_PER_FRAME = 48;
   private static final int PROXY_TTL = 200;
   private static final ResourceLocation DEFAULT_WIDE = Compat1201.mcRl("textures/entity/player/wide/steve.png");
   private static final ResourceLocation DEFAULT_SLIM = Compat1201.mcRl("textures/entity/player/slim/alex.png");
   private static final String[][] LAYER_MODS = {
      {"entity_model_features", "EMF"},
      {"entity_texture_features", "ETF"},
      {"skinlayers3d", "3D Skin Layers"},
      {"punchy_moves", "Punchy Moves"},
      {"freshmoves", "Fresh Moves"},
      {"notenoughanimations", "Not Enough Animations"},
      {"playeranimator", "Player Animator"}
   };
   private static final Map<ProxyKey, Proxy> PROXIES = new HashMap<>();
   private static ClientLevel level;
   private static Marker seatedRenderVehicle;
   private static int tick;
   private static boolean detected;
   private static boolean available;
   private static String summary = "";
   private static volatile boolean failed;

   private NativeAnimLayer() {
   }

   private static void ensureDetected() {
      if (!detected) {
         detected = true;
         ModList mods = ModList.get();
         List<String> found = new ArrayList<>();
         if (mods != null) {
            for (String[] entry : LAYER_MODS) {
               if (mods.isLoaded(entry[0])) {
                  found.add(entry[1]);
               }
            }
         }
         available = !found.isEmpty();
         summary = String.join(" · ", found);
      }
   }

   static boolean isAvailable() {
      ensureDetected();
      return available;
   }

   static String detectedSummary() {
      ensureDetected();
      return summary;
   }

   static boolean active() {
      return isAvailable() && !failed && !WorldSystem.isCompatDisabled(COMPAT_ID);
   }

   static boolean isNativePlayer(Entity entity) {
      return entity instanceof NativeCrowdPlayer;
   }

   static void onRenderFailure(Throwable failure) {
      if (!failed) {
         failed = true;
         clearProxies();
         Bustling.LOGGER.warn("Disabled Bustling animation layer compatibility after render failure; falling back to batched crowd renderer", failure);
      }
   }

   static void resetFailure() {
      failed = false;
   }

   static void tick(TickEvent.ClientTickEvent event) {
      if (event.phase != TickEvent.Phase.END) {
         return;
      }
      Minecraft mc = Minecraft.getInstance();
      if (mc.level != level) {
         clear();
         level = mc.level;
      }
      if (level != null && mc.player != null) {
         if (++tick % 20 == 0 && !PROXIES.isEmpty()) {
            PROXIES.values().removeIf(p -> tick - p.lastSeen > PROXY_TTL);
         }
      }
   }

   static Entity instance(String group, int index, Skin skin, boolean defaultSlim) {
      if (!active()) {
         return null;
      }
      Minecraft mc = Minecraft.getInstance();
      ClientLevel current = mc == null ? null : mc.level;
      if (current == null) {
         return null;
      }
      if (level != current) {
         clear();
         level = current;
      }
      boolean slim = skin != null ? skin.slim() : defaultSlim;
      ResourceLocation texture = skin != null
         ? ClientSkinPacks.nativeSkinTexture(skin)
         : (slim ? DEFAULT_SLIM : DEFAULT_WIDE);
      ProxyKey key = new ProxyKey(group == null ? "" : group, index);
      Proxy proxy = PROXIES.get(key);
      if (proxy == null || proxy.player.level() != current) {
         NativeCrowdPlayer player = new NativeCrowdPlayer(current, key.group(), key.index(), texture, slim);
         proxy = new Proxy(player);
         PROXIES.put(key, proxy);
      } else {
         proxy.player.updateAppearance(texture, slim);
      }
      proxy.lastSeen = tick;
      return proxy.player;
   }

   static void prepareFrame(Entity entity, double x, double y, double z, float yaw) {
      entity.setYRot(0.0F);
      entity.setXRot(0.0F);
      entity.yRotO = 0.0F;
      entity.xRotO = 0.0F;
      entity.setPos(x, y, z);
      entity.setCustomName(null);
      entity.setCustomNameVisible(false);
      if (entity instanceof NativeCrowdPlayer player) {
         player.frameX = x;
         player.frameY = y;
         player.frameZ = z;
         player.frameYaw = yaw;
         if (!player.hasPrevWorldPos) {
            player.xo = x;
            player.yo = y;
            player.zo = z;
            player.xOld = x;
            player.yOld = y;
            player.zOld = z;
         }
      }
   }

   static double[] computeBodyLocalVelocity(double dx, double dy, double dz, float yaw,
                                            boolean grounded, boolean floating, boolean sitting) {
      if (sitting) {
         return new double[]{0.0, 0.0, 0.0};
      }
      double sinYaw = Math.sin(yaw);
      double cosYaw = Math.cos(yaw);
      double rawZ = dx * sinYaw + dz * cosYaw;
      double rawX = dx * cosYaw - dz * sinYaw;
      double horiz = Math.hypot(rawX, rawZ);
      if (horiz < 0.002) {
         rawX = 0.0;
         rawZ = 0.0;
      } else {
         double target = horiz < 0.16 ? Math.min(0.16, horiz * 1.85) : Math.min(0.32, horiz);
         double scale = target / horiz;
         rawX *= scale;
         rawZ *= scale;
      }
      double rawY = (grounded && !floating) ? 0.0 : Math.max(-0.5, Math.min(0.5, dy));
      return new double[]{rawX, rawY, rawZ};
   }

   static void syncMotionAfterMobMotion(Entity entity, CrowdData.Emitter emitter, CrowdSampler.Ghost ghost) {
      if (!(entity instanceof NativeCrowdPlayer player)) {
         return;
      }
      Minecraft mc = Minecraft.getInstance();
      if (mc == null || mc.level == null) {
         return;
      }
      if (!CrowdNavigation.activeAnimation(player.frameX, player.frameY, player.frameZ, emitter, ghost)) {
         player.localVx = 0.0;
         player.localVy = 0.0;
         player.localVz = 0.0;
         player.hasPrevWorldPos = false;
         player.lastMotionTick = Long.MIN_VALUE;
         applyBodyLocalMotion(player);
         return;
      }
      long gameTime = mc.level.getGameTime();
      if (player.lastMotionTick != gameTime) {
         long elapsed = player.lastMotionTick == Long.MIN_VALUE ? 1L : gameTime - player.lastMotionTick;
         boolean fresh = !player.hasPrevWorldPos || elapsed <= 0L || elapsed > 6L;
         double rawVx;
         double rawVy;
         double rawVz;
         if (fresh) {
            rawVx = 0.0;
            rawVy = 0.0;
            rawVz = (!player.sitting && !player.floating && ghost != null && ghost.move() > 0.08F)
               ? Math.min(0.14, ghost.move() * 0.12)
               : 0.0;
         } else {
            double dt = Math.max(1.0, Math.min(4.0, (double) elapsed));
            double dx = (player.frameX - player.prevWorldX) / dt;
            double dy = (player.frameY - player.prevWorldY) / dt;
            double dz = (player.frameZ - player.prevWorldZ) / dt;
            if (Math.hypot(dx, dz) > 1.5) {
               rawVx = 0.0;
               rawVy = 0.0;
               rawVz = (!player.sitting && !player.floating && ghost != null && ghost.move() > 0.08F)
                  ? Math.min(0.14, ghost.move() * 0.12)
                  : 0.0;
            } else {
               double[] local = computeBodyLocalVelocity(
                  dx, dy, dz, player.frameYaw, player.onGround(), player.floating, player.sitting);
               rawVx = local[0];
               rawVy = local[1];
               rawVz = local[2];
            }
         }
         if (fresh) {
            player.localVx = rawVx;
            player.localVy = rawVy;
            player.localVz = rawVz;
         } else {
            player.localVx = rawVx * 0.65 + player.localVx * 0.35;
            player.localVy = rawVy * 0.65 + player.localVy * 0.35;
            player.localVz = rawVz * 0.65 + player.localVz * 0.35;
         }
         if (Math.hypot(player.localVx, player.localVz) < 0.002) {
            player.localVx = 0.0;
            player.localVz = 0.0;
         }
         if (Math.abs(player.localVy) < 0.002) {
            player.localVy = 0.0;
         }
         player.prevWorldX = player.frameX;
         player.prevWorldY = player.frameY;
         player.prevWorldZ = player.frameZ;
         player.hasPrevWorldPos = true;
         player.lastMotionTick = gameTime;
      }
      applyBodyLocalMotion(player);
   }

   private static void applyBodyLocalMotion(NativeCrowdPlayer player) {
      player.setPos(player.frameX, player.frameY, player.frameZ);
      player.xo = player.frameX - player.localVx;
      player.yo = player.frameY - player.localVy;
      player.zo = player.frameZ - player.localVz;
      player.xOld = player.xo;
      player.yOld = player.yo;
      player.zOld = player.zo;
      player.setDeltaMovement(player.localVx, player.localVy, player.localVz);
      if (player.onGround() && !player.floating) {
         player.fallDistance = 0.0F;
      }
   }

   static void syncPlayerState(Entity entity, CrowdData.Emitter emitter, CrowdSampler.Ghost ghost,
                               boolean sitting, boolean floating, boolean swimming) {
      if (!(entity instanceof NativeCrowdPlayer player)) {
         return;
      }
      player.floating = floating;
      player.sitting = sitting;
      player.strideCadence = !sitting && !floating ? CrowdNavigation.formationCadence(emitter, ghost.idx()) : 1.0;
      boolean grounded = !floating && CrowdNavigation.grounded(emitter, ghost.idx());
      if (player.onGround() != grounded) {
         player.setOnGround(grounded);
      }

      CrowdNavigation.MotionPose pose = CrowdNavigation.motionPose(emitter, ghost.idx());
      boolean crouch = !sitting && !floating && pose != null && pose.crouch > 0.45F;
      if (player.isShiftKeyDown() != crouch) {
         player.setShiftKeyDown(crouch);
      }

      Pose nextPose = sitting ? Pose.SITTING : (swimming ? Pose.SWIMMING : (crouch ? Pose.CROUCHING : Pose.STANDING));
      if (player.getPose() != nextPose) {
         player.setPose(nextPose);
      }

      boolean hasGun = emitter != null && CrowdEquipmentRender.hasTaczGun(emitter, ghost.idx());
      if (hasGun) {
         player.swinging = false;
         player.swingTime = 0;
         player.attackAnim = 0.0F;
         player.oAttackAnim = 0.0F;
         boolean aiming = CrowdNavigation.isAimingGun(emitter, ghost.idx());
         boolean firing = CrowdNavigation.isFiringGun(emitter, ghost.idx());
         boolean reloading = CrowdNavigation.isReloadingGun(emitter, ghost.idx());
         long reloadRemain = CrowdNavigation.reloadRemainingTicks(emitter, ghost.idx());
         TaczEquipment.syncCrowdPlayerState(player, true, aiming, firing, reloading, reloadRemain);
         player.hadGunSynced = true;
      } else {
         if (player.hadGunSynced) {
            TaczEquipment.syncCrowdPlayerState(player, false, false, false, false, 0L);
            player.hadGunSynced = false;
         }

         float swing = emitter == null ? 0.0F : CrowdNavigation.aggroSwing(emitter, ghost.idx());
         long swingUntil = emitter == null ? Long.MIN_VALUE : CrowdNavigation.swingUntil(emitter, ghost.idx());
         if (swing > 0.0F) {
            float progress = 1.0F - swing;
            boolean fresh = !player.wasSwinging || player.lastSwingUntil != swingUntil;
            player.swinging = true;
            player.swingingArm = InteractionHand.MAIN_HAND;
            player.oAttackAnim = Math.max(0.0F, progress - 0.08F);
            player.attackAnim = progress;
            player.swingTime = fresh ? 0 : Compat1201.clamp((long)Math.round(progress * 6.0F), 1, 5);
            player.wasSwinging = true;
            player.lastSwingUntil = swingUntil;
         } else {
            player.swinging = false;
            player.attackAnim = 0.0F;
            player.oAttackAnim = 0.0F;
            player.swingTime = 0;
            player.wasSwinging = false;
            player.lastSwingUntil = Long.MIN_VALUE;
         }
      }
   }

   static void clear() {
      level = null;
      seatedRenderVehicle = null;
      tick = 0;
      clearProxies();
   }

   static void clearProxies() {
      PROXIES.clear();
      ClientSkinPacks.clearNativeSkins();
   }

   private static UUID actorUuid(String group, int index) {
      return UUID.nameUUIDFromBytes(("bustling:native/" + group + "/" + index).getBytes(StandardCharsets.UTF_8));
   }

   private static final class NativeCrowdPlayer extends RemotePlayer {
      private ResourceLocation skinTexture;
      private boolean slim;
      boolean floating;
      boolean sitting;
      boolean hadGunSynced;
      boolean wasSwinging;
      long lastSwingUntil = Long.MIN_VALUE;
      double strideCadence = 1.0;
      boolean hasPrevWorldPos;
      double prevWorldX;
      double prevWorldY;
      double prevWorldZ;
      double frameX;
      double frameY;
      double frameZ;
      float frameYaw;
      long lastMotionTick = Long.MIN_VALUE;
      double localVx;
      double localVy;
      double localVz;

      NativeCrowdPlayer(ClientLevel level, String group, int index, ResourceLocation texture, boolean slim) {
         super(level, new GameProfile(actorUuid(group, index), "Bustling"));
         this.skinTexture = texture;
         this.slim = slim;
         this.tickCount = Math.floorMod(this.getUUID().hashCode(), 120);
         this.setOnGround(true);
      }

      void updateAppearance(ResourceLocation texture, boolean slim) {
         this.skinTexture = texture;
         this.slim = slim;
      }

      @Override
      public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
         if (cap != null && cap.getName() != null && cap.getName().contains("yesstevemodel")) {
            return LazyOptional.empty();
         }
         return super.getCapability(cap, side);
      }

      @Override
      public ResourceLocation getSkinTextureLocation() {
         return this.skinTexture;
      }

      @Override
      public boolean isSkinLoaded() {
         return true;
      }

      @Override
      public String getModelName() {
         return this.slim ? "slim" : "default";
      }

      @Override
      public boolean isModelPartShown(PlayerModelPart part) {
         return part != PlayerModelPart.CAPE;
      }

      @Override
      public Component getDisplayName() {
         return Component.empty();
      }

      @Override
      public boolean isInWater() {
         return this.floating;
      }

      @Override
      public Vec3 getDeltaMovement() {
         Vec3 movement = super.getDeltaMovement();
         return this.strideCadence == 1.0 ? movement : movement.multiply(this.strideCadence, 1.0, this.strideCadence);
      }

      @Override
      public boolean isPassenger() {
         return this.sitting || super.isPassenger();
      }

      @Override
      public Entity getVehicle() {
         if (!this.sitting) {
            return super.getVehicle();
         }
         if (NativeAnimLayer.seatedRenderVehicle == null || NativeAnimLayer.seatedRenderVehicle.level() != this.level()) {
            NativeAnimLayer.seatedRenderVehicle = new Marker(EntityType.MARKER, this.level());
         }
         return NativeAnimLayer.seatedRenderVehicle;
      }

      @Override
      public void tick() {
      }
   }

   private static final class Proxy {
      final NativeCrowdPlayer player;
      int lastSeen;

      Proxy(NativeCrowdPlayer player) {
         this.player = player;
      }
   }

   private record ProxyKey(String group, int index) {
   }
}
