package dev.bustling;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.eventbus.api.Event;

public final class YsmClientModels {
    private static final String PREFIX = "bustling:ysm_model/";
    private static final int REFRESH_TICKS = 20;
    private static final int PROXY_TTL = 200;
    private static final Map<ProxyKey, Proxy> PROXIES = new HashMap<>();
    private static ClientLevel level;
    private static Marker seatedRenderVehicle;
    private static Bindings api;
    private static boolean attempted;
    private static int tick;
    private static int revision;
    private static Map<String, Model> models = Map.of();
    private static Map<?, ?> lastCatalog;
    private static Set<?> lastPermissions = Set.of();
    private static String lastLanguage;

    record Model(String id, String texture, ClientSkinPacks.Listing listing) {}
    private record ProxyKey(String group, int index) {}

    private static final class Proxy {
        final Model model;
        final RemotePlayer player;
        int lastSeen;

        Proxy(Model model, RemotePlayer player) {
            this.model = model;
            this.player = player;
        }
    }

    private static final class CrowdPlayer extends RemotePlayer {
        boolean floating, sitting, hadGunSynced, wasAiming, wasFiring, wasReloading, wasSwinging;
        long lastSwingUntil = Long.MIN_VALUE;
        double strideCadence = 1;

        CrowdPlayer(ClientLevel level) {
            super(level, new GameProfile(UUID.randomUUID(), "Bustling"));
            setOnGround(true);
        }

        @Override public Component getDisplayName() {
            return Component.empty();
        }

        @Override public boolean isInWater() {
            return floating;
        }

        @Override public Vec3 getDeltaMovement() {
            Vec3 motion = super.getDeltaMovement();
            return strideCadence == 1 ? motion : motion.multiply(strideCadence, 1, strideCadence);
        }

        @Override public boolean isPassenger() {
            return sitting || super.isPassenger();
        }

        @Override public Entity getVehicle() {
            if (!sitting) return super.getVehicle();
            // YSM uses its generic "sit" animation for a mount without a vehicle-specific pose.
            if (seatedRenderVehicle == null || seatedRenderVehicle.level() != level()) {
                seatedRenderVehicle = new Marker(EntityType.MARKER, level());
            }
            return seatedRenderVehicle;
        }

        @Override public void tick() {
            // MobMotion advances the visual clocks without running player physics or world interactions.
        }
    }

    private YsmClientModels() {}

    static boolean isCrowdPlayer(Entity entity) {
        return entity instanceof CrowdPlayer;
    }

    static String rowId(String id) {
        return PREFIX + id;
    }

    static boolean isModelRow(String row) {
        return row != null && row.startsWith(PREFIX);
    }

    static void reloadLocalModels() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null || !YsmSupport.available()) return;
        // The integrated server owns the local YSM catalog, including unpacked models.
        server.execute(() -> server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack(), "ysm model reload"));
    }

    static int revision() {
        return revision;
    }

    static List<Model> models() {
        return WorldSystem.isCompatDisabled("yes_steve_model") ? List.of() : List.copyOf(models.values());
    }

    static ClientSkinPacks.Listing firstListing() {
        var items = models.values().iterator();
        return items.hasNext() ? items.next().listing() : null;
    }

    static boolean addModels(CrowdData.Emitter group, List<Model> selected) {
        if (group == null || AppearanceModes.isWhite(group) || selected.isEmpty()) return false;
        int added = 0;
        for (Model item : selected) {
            String id = item.listing().rowId();
            Model current = models.get(id);
            if (current != null && ObjectEntries.append(group, id, "", current.listing().name())) added++;
        }
        if (added == 0) return false;
        ObjectEntries.finishAdding(group, added);
        return true;
    }

    static ClientSkinPacks.Listing listing(String row) {
        Model model = models.get(row);
        return model == null ? null : model.listing();
    }

    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            clear();
            level = mc.level;
        }
        if (level == null || mc.player == null) return;
        if (!attempted) {
            attempted = true;
            if (YsmSupport.available()) {
                try {
                    api = Bindings.load();
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    disable(failure);
                }
            }
        }
        if (api == null) return;
        if (tick++ % REFRESH_TICKS != 0) return;
        if (!PROXIES.isEmpty()) PROXIES.values().removeIf(proxy -> tick - proxy.lastSeen > PROXY_TTL);
        try {
            refreshCatalog(mc.player, mc.getLanguageManager().getSelected());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            disable(failure);
        }
    }

    private static void refreshCatalog(Player viewer, String language) throws ReflectiveOperationException {
        Map<?, ?> catalog = (Map<?, ?>) api.catalog().invoke(null);
        Object access = ((Optional<?>) api.permissions().invoke(null, viewer)).orElse(null);
        Set<?> permissions = access == null ? Set.of() : (Set<?>) api.allowedModelIds().invoke(access);
        if (catalog == lastCatalog && permissions.equals(lastPermissions) && language.equals(lastLanguage)) return;
        Map<String, Model> next = new LinkedHashMap<>();
        for (var entry : catalog.entrySet().stream()
                .sorted(Comparator.comparing(e -> (String) e.getKey())).toList()) {
            String id = (String) entry.getKey();
            Object container = entry.getValue();
            Object metadata = api.metadata().invoke(container);
            if ((boolean) api.restricted().invoke(metadata) && !permissions.contains(id)) continue;

            String key = UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)).toString();
            String name = (String) api.displayName().invoke(container, id);
            if (name == null || name.isBlank()) name = id;
            String texture = (String) api.defaultTexture().invoke(api.modelProperties().invoke(container));
            if (texture == null || texture.isBlank()) texture = "default";
            ClientSkinPacks.Listing listing = new ClientSkinPacks.Listing(key, name, "", 1, ClientSkinPacks.Source.YSM);
            next.put(rowId(key), new Model(id, texture, listing));
        }
        Map<?, ?> previous = lastCatalog;
        PROXIES.values().removeIf(proxy -> !next.containsKey(proxy.model.listing().rowId())
                || previous != null && previous.get(proxy.model.id()) != catalog.get(proxy.model.id()));
        lastCatalog = catalog;
        lastPermissions = Set.copyOf(permissions);
        lastLanguage = language;
        if (!models.equals(next)) {
            models = next;
            revision++;
        }
    }

    static void clear() {
        level = null;
        seatedRenderVehicle = null;
        tick = 0;
        if (!models.isEmpty()) revision++;
        models = Map.of();
        lastCatalog = null;
        lastPermissions = Set.of();
        lastLanguage = null;
        clearProxies();
    }

    static void clearProxies() {
        PROXIES.clear();
    }

    static void releasePreview(String group) {
        PROXIES.remove(new ProxyKey(group, 0));
    }

    private static void disable(Throwable failure) {
        api = null;
        clear();
        Bustling.LOGGER.warn("Could not use Bustling's optional YSM client integration", failure);
    }

    /** Entry point for the existing entity rendering path. The proxy is never added to the world. */
    public static Entity instance(String group, int index, String row, String nbt) {
        if (!isModelRow(row)) return MobMotion.instance(group, index, row, nbt);
        if (WorldSystem.isCompatDisabled("yes_steve_model")) return null;
        Model model = models.get(row);
        if (api == null || model == null || level == null || level != Minecraft.getInstance().level) return null;
        ProxyKey key = new ProxyKey(group, index);
        Proxy proxy = PROXIES.get(key);
        if (proxy == null || !proxy.model.equals(model)) {
            try {
                RemotePlayer player = new CrowdPlayer(level);
                Object attachment = ((Optional<?>) api.attachment().invoke(null, player)).orElse(null);
                if (attachment == null) return null;
                api.select().invoke(attachment, model.id(), model.texture());
                proxy = new Proxy(model, player);
                PROXIES.put(key, proxy);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                disable(failure);
                return null;
            }
        }
        proxy.lastSeen = tick;
        return proxy.player;
    }

    public static void animate(Entity entity, CrowdData.Emitter emitter, CrowdSampler.Ghost ghost) {
        boolean mounted = emitter != null && CrowdRoster.mount(emitter, ghost.idx()) != null;
        boolean sitting = mounted || ghost.move() == CrowdSeat.SITTING;
        boolean inWater = CrowdWater.floating(ghost.move());
        float swim = CrowdWater.swimBlend(ghost.move());
        boolean swimming = !mounted && swim > .1f;
        if (entity instanceof CrowdPlayer player) {
            player.floating = inWater;
            player.sitting = sitting;
            player.strideCadence = sitting || inWater ? 1 : CrowdNavigation.formationCadence(emitter, ghost.idx());
            boolean grounded = !inWater && CrowdNavigation.grounded(emitter, ghost.idx());
            if (player.onGround() != grounded) player.setOnGround(grounded);
            var motion = CrowdNavigation.motionPose(emitter, ghost.idx());
            boolean crouch = !sitting && !inWater && motion != null && motion.crouch > .45f;
            if (player.isShiftKeyDown() != crouch) player.setShiftKeyDown(crouch);
            Pose pose = sitting ? Pose.SITTING : swimming ? Pose.SWIMMING : crouch ? Pose.CROUCHING : Pose.STANDING;
            if (player.getPose() != pose) player.setPose(pose);
            boolean hasGun = emitter != null && CrowdEquipmentRender.hasTaczGun(emitter, ghost.idx());
            if (hasGun) {
                // YSM cancels TaCZ parallel arm poses when living.swinging is active
                player.swinging = false;
                player.swingTime = 0;
                player.attackAnim = 0f;
                player.oAttackAnim = 0f;
                boolean aiming = CrowdNavigation.isAimingGun(emitter, ghost.idx());
                boolean firing = CrowdNavigation.isFiringGun(emitter, ghost.idx());
                boolean reloading = CrowdNavigation.isReloadingGun(emitter, ghost.idx());
                long reloadTicks = CrowdNavigation.reloadRemainingTicks(emitter, ghost.idx());
                TaczEquipment.syncCrowdPlayerState(player, true, aiming, firing, reloading, reloadTicks);
                if (!player.hadGunSynced || player.wasAiming != aiming
                        || (!player.wasFiring && firing) || (!player.wasReloading && reloading)) {
                    triggerParallelGunRefresh(player);
                }
                player.hadGunSynced = true;
                player.wasAiming = aiming;
                player.wasFiring = firing;
                player.wasReloading = reloading;
            } else {
                if (player.hadGunSynced) {
                    TaczEquipment.syncCrowdPlayerState(player, false, false, false, false, 0L);
                    triggerParallelGunRefresh(player);
                    player.hadGunSynced = false;
                    player.wasAiming = false;
                    player.wasFiring = false;
                    player.wasReloading = false;
                }
                float strike = emitter == null ? 0f : CrowdNavigation.aggroSwing(emitter, ghost.idx());
                long swingWindow = emitter == null ? Long.MIN_VALUE : CrowdNavigation.swingUntil(emitter, ghost.idx());
                if (strike > 0f) {
                    float prog = 1f - strike;
                    boolean freshSwing = !player.wasSwinging || player.lastSwingUntil != swingWindow;
                    player.swinging = true;
                    player.swingingArm = InteractionHand.MAIN_HAND;
                    player.oAttackAnim = Math.max(0f, prog - 0.08f);
                    player.attackAnim = prog;
                    // YSM resets its swing controller strictly when swingTime == 0; set 0 once on swing start.
                    player.swingTime = freshSwing ? 0 : ForgeJdk.clamp(Math.round(prog * 6f), 1, 5);
                    player.wasSwinging = true;
                    player.lastSwingUntil = swingWindow;
                } else {
                    player.swinging = false;
                    player.attackAnim = 0f;
                    player.oAttackAnim = 0f;
                    player.swingTime = 0;
                    player.wasSwinging = false;
                    player.lastSwingUntil = Long.MIN_VALUE;
                }
            }
        }
        if (inWater) {
            // The underlying entity clock reads positive intensity to advance locomotion.
            ghost = new CrowdSampler.Ghost(ghost.x(), ghost.y(), ghost.z(), ghost.yaw(), ghost.alpha(),
                    ghost.size(), ghost.color(), ghost.idx(), ghost.gait(), swim);
        }
        MobMotion.animate(entity, emitter, ghost);
        if (entity instanceof net.minecraft.world.entity.TamableAnimal animal && animal.isInSittingPose() != sitting) {
            animal.setInSittingPose(sitting);
        }
        if (entity.isSwimming() != swimming) entity.setSwimming(swimming);
        boolean sprinting = !inWater && CrowdPace.runBlend(ghost.move()) > .25f;
        if (entity.isSprinting() != sprinting) entity.setSprinting(sprinting);
    }

    private static void triggerParallelGunRefresh(Player player) {
        if (api == null || api.forceParallelRefresh() == null) return;
        try {
            Object attachment = ((Optional<?>) api.attachment().invoke(null, player)).orElse(null);
            if (attachment != null) api.forceParallelRefresh().invoke(attachment, Boolean.TRUE);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    static void hideNameTag(RenderNameTagEvent event) {
        if (event.getEntity() instanceof CrowdPlayer) event.setResult(Event.Result.DENY);
    }

    private record Bindings(Method catalog, Method metadata, Method restricted, Method permissions,
                            Method allowedModelIds, Method displayName, Method modelProperties, Method defaultTexture,
                            Method attachment, Method select, Method forceParallelRefresh) {
        static Bindings load() throws ReflectiveOperationException {
            // YSM 2.6.5's model picker and NeoForge player-render layer use these same methods.
            String primary = "oOo0OO0O0o000OO0O000oo0o";
            String secondary = "oOoo00O0o0oO0o0oO00OO0O0";
            var library = YsmSupport.type("oo0o0Oooo0OOO00OOo0OO000");
            var container = YsmSupport.type("o0o0o00oo0OO0o000OOo0oo0");
            var permissions = YsmSupport.type("OOo0o0000Ooo0o00OO0oOOoO");
            var attachment = YsmSupport.type("OoooO0OO0000O00oo0Oo00OO");
            Method data = container.getMethod("OoooO0OO0000O00oo0Oo00OO");
            Method properties = container.getMethod(primary);
            Method forceRefresh = null;
            try {
                forceRefresh = attachment.getMethod("OO000o0ooOooooOOOOO0Ooo0", boolean.class);
            } catch (ReflectiveOperationException ignored) {}
            return new Bindings(library.getMethod(secondary), data, data.getReturnType().getMethod(secondary),
                    permissions.getMethod(primary, Player.class),
                    permissions.getMethod(primary),
                    container.getMethod(primary, String.class), properties,
                    properties.getReturnType().getMethod("ooOooOO0oO00o00o0o0oOOoO"),
                    attachment.getMethod(secondary, Player.class),
                    attachment.getMethod(primary, String.class, String.class),
                    forceRefresh);
        }
    }
}
