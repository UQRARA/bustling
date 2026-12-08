package dev.bustling;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;

/** Rebuilds display-only TaCZ stacks from compact model and attachment IDs. */
final class TaczEquipment {
    private static final String API = "com.tacz.guns.api.item.";
    private static final String[] SLOTS = {"SCOPE", "MUZZLE", "STOCK", "GRIP", "LASER", "EXTENDED_MAG"};
    private static boolean checked;
    private static Bindings api;
    private static boolean combatChecked;
    private static CombatApi combatApi;
    private static final ArmorStand[] SOUND_PROXIES = new ArmorStand[8];
    private static int soundProxyCursor;
    private static final AtomicInteger VISUAL_BULLET_IDS = new AtomicInteger(-7_000_000);
    private static boolean ysmSyncChecked;
    private static YsmSyncApi ysmSyncApi;

    record GunSpec(int rpmTicks, float damage, int bullets, float knockback, float speed,
                   int magSize, int reloadTicks, ResourceLocation gunId, ResourceLocation ammoId,
                   ResourceLocation displayId, ResourceLocation muzzleTexture, float muzzleScale,
                   float[] tracerColor, Object display, Object gunData) {}

    private TaczEquipment() {}

    static boolean isGunItem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || WorldSystem.isCompatDisabled("tacz")) return false;
        var bridge = bindings();
        return bridge != null && bridge.gun.isInstance(stack.getItem());
    }

    static GunSpec queryCombatSpec(ItemStack stack) {
        if (stack == null || stack.isEmpty() || WorldSystem.isCompatDisabled("tacz")) return null;
        var bridge = bindings();
        var combat = combatBindings();
        if (bridge == null || combat == null || !bridge.gun.isInstance(stack.getItem())) return null;
        try {
            Object rawGunId = bridge.gunId.invoke(stack.getItem(), stack);
            if (!(rawGunId instanceof ResourceLocation gunId)) return null;
            Object optIdx = combat.getCommonGunIndex.invoke(null, gunId);
            if (!(optIdx instanceof Optional<?> oi) || oi.isEmpty()) return null;
            Object idx = oi.get();
            Object gunData = combat.indexGetGunData.invoke(idx);
            Object bulletData = combat.gunGetBulletData.invoke(gunData);
            int rpm = Math.max(30, ((Number) combat.gunGetRpm.invoke(gunData)).intValue());
            int rpmTicks = ForgeJdk.clamp((int) Math.round(1200.0 / rpm), 2, 30);
            float dmg = ((Number) combat.bulletGetDamage.invoke(bulletData)).floatValue();
            int bullets = Math.max(1, ((Number) combat.bulletGetAmount.invoke(bulletData)).intValue());
            float kb = ((Number) combat.bulletGetKnockback.invoke(bulletData)).floatValue();
            float speed = ((Number) combat.bulletGetSpeed.invoke(bulletData)).floatValue();
            int magSize = ForgeJdk.clamp(((Number) combat.gunGetAmmoAmount.invoke(gunData)).intValue(), 6, 40);
            ResourceLocation ammoId = combat.gunGetAmmoId.invoke(gunData) instanceof ResourceLocation aid ? aid : null;
            ResourceLocation displayId = bridge.displayId.invoke(stack.getItem(), stack) instanceof ResourceLocation did
                    ? did : new ResourceLocation("tacz", "default");

            int reloadTicks = 50;
            try {
                Object relData = combat.gunGetReloadData.invoke(gunData);
                if (relData != null) {
                    Object feed = combat.reloadGetFeed.invoke(relData);
                    float sec = feed != null ? ((Number) combat.reloadTimeGetEmpty.invoke(feed)).floatValue() : 0f;
                    Object cd = combat.reloadGetCooldown.invoke(relData);
                    float cdSec = cd != null ? ((Number) combat.reloadTimeGetEmpty.invoke(cd)).floatValue() : 0f;
                    float totalSec = Math.max(sec, cdSec);
                    if (totalSec > 0.05f) reloadTicks = ForgeJdk.clamp(Math.round(totalSec * 20f), 36, 90);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {}

            Object display = null;
            float[] tracerColor = null;
            ResourceLocation muzzleTex = null;
            float muzzleScale = 0.65f;
            Object optDisp = combat.getGunDisplay.invoke(null, stack);
            if (optDisp instanceof Optional<?> od && od.isPresent()) {
                display = od.get();
                Object rawColor = combat.displayTracerColor.invoke(display);
                if (rawColor instanceof float[] fc && fc.length >= 3) tracerColor = fc;
                Object mf = combat.displayMuzzleFlash.invoke(display);
                if (mf != null) {
                    if (combat.muzzleGetTexture.invoke(mf) instanceof ResourceLocation tex) muzzleTex = tex;
                    muzzleScale = Math.max(0.15f, ((Number) combat.muzzleGetScale.invoke(mf)).floatValue());
                }
            }
            return new GunSpec(rpmTicks, dmg, bullets, kb, speed, magSize, reloadTicks,
                    gunId, ammoId, displayId, muzzleTex, muzzleScale, tracerColor, display, gunData);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    static boolean playShootSound(ClientLevel level, double x, double y, double z, GunSpec spec) {
        if (level == null || spec == null || spec.display() == null || spec.gunData() == null) return false;
        var combat = combatBindings();
        if (combat == null || combat.playShootSound == null) return false;
        try {
            ArmorStand proxy = ensureProxy(level, x, y, z);
            combat.playShootSound.invoke(null, proxy, spec.display(), spec.gunData());
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    static boolean playReloadSound(ClientLevel level, double x, double y, double z, GunSpec spec) {
        if (level == null || spec == null || spec.display() == null) return false;
        var combat = combatBindings();
        if (combat == null || combat.playReloadSound == null) return false;
        try {
            ArmorStand proxy = ensureProxy(level, x, y, z);
            combat.playReloadSound.invoke(null, proxy, spec.display(), Boolean.TRUE);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    static boolean spawnVisualBullet(ClientLevel level, double x, double y, double z,
                                     Vec3 deltaPerTick, int lifeTicks, GunSpec spec) {
        if (level == null || spec == null || spec.gunId() == null || spec.ammoId() == null) return false;
        var combat = combatBindings();
        if (combat == null || combat.bulletType == null || combat.bulletCtor == null) return false;
        try {
            Object raw = combat.bulletCtor.newInstance(combat.bulletType, x, y, z, level);
            if (!(raw instanceof Entity bullet)) return false;
            int id = VISUAL_BULLET_IDS.decrementAndGet();
            if (id < -1_900_000_000) VISUAL_BULLET_IDS.compareAndSet(id, -7_000_000);
            bullet.setId(id);
            combat.fAmmoId.set(bullet, spec.ammoId());
            combat.fGunId.set(bullet, spec.gunId());
            combat.fDisplayId.set(bullet, spec.displayId());
            combat.fTracer.setBoolean(bullet, true);
            combat.fLife.setInt(bullet, Math.max(2, lifeTicks));
            combat.fGravity.setFloat(bullet, 0f);
            combat.fFriction.setFloat(bullet, 0f);
            bullet.setDeltaMovement(deltaPerTick);
            double horiz = deltaPerTick.horizontalDistance();
            float yaw = (float) (Mth.atan2(deltaPerTick.x, deltaPerTick.z) * Mth.RAD_TO_DEG);
            float pitch = (float) (Mth.atan2(deltaPerTick.y, horiz) * Mth.RAD_TO_DEG);
            bullet.setYRot(yaw);
            bullet.yRotO = yaw;
            bullet.setXRot(pitch);
            bullet.xRotO = pitch;
            level.putNonPlayerEntity(bullet.getId(), bullet);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    static void spawnBulletHoleParticle(ClientLevel level, BlockHitResult hit, GunSpec spec) {
        if (level == null || hit == null || spec == null || spec.ammoId() == null || spec.gunId() == null) return;
        var combat = combatBindings();
        if (combat == null || combat.holeCtor == null) return;
        try {
            Object opt = combat.holeCtor.newInstance(
                    hit.getDirection(), hit.getBlockPos(),
                    spec.ammoId().toString(), spec.gunId().toString(), spec.displayId().toString());
            if (opt instanceof ParticleOptions po) {
                Vec3 pos = hit.getLocation();
                level.addParticle(po, pos.x, pos.y, pos.z, 0.0, 0.0, 0.0);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    static boolean isVisualBullet(Entity entity) {
        return entity != null && entity.getId() <= -7_000_000;
    }

    static void syncCrowdPlayerState(LivingEntity player, boolean holdingGun, boolean aiming,
                                     boolean firing, boolean reloading, long reloadTicks) {
        if (player == null || !ModList.get().isLoaded("tacz")) return;
        var sync = ysmSyncBindings();
        if (sync == null) return;
        try {
            sync.setValue.invoke(sync.aimProgressKey, player, Float.valueOf(holdingGun && aiming && !reloading ? 1.0f : 0.0f));
            sync.setValue.invoke(sync.isAimingKey, player, Boolean.valueOf(holdingGun && aiming && !reloading));
            sync.setValue.invoke(sync.shootCooldownKey, player, Long.valueOf(holdingGun && firing && !reloading ? 120L : 0L));
            Object reloadState = sync.reloadStateCtor.newInstance();
            if (holdingGun && reloading) {
                sync.reloadSetType.invoke(reloadState, sync.reloadFeedingType);
                sync.reloadSetCountDown.invoke(reloadState, Long.valueOf(Math.max(50L, reloadTicks * 50L)));
            } else {
                sync.reloadSetType.invoke(reloadState, sync.notReloadingType);
                sync.reloadSetCountDown.invoke(reloadState, Long.valueOf(-1L));
            }
            sync.setValue.invoke(sync.reloadStateKey, player, reloadState);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    private static ArmorStand ensureProxy(ClientLevel level, double x, double y, double z) {
        int idx = soundProxyCursor++ & (SOUND_PROXIES.length - 1);
        ArmorStand proxy = SOUND_PROXIES[idx];
        if (proxy == null || proxy.level() != level) {
            proxy = new ArmorStand(EntityType.ARMOR_STAND, level);
            SOUND_PROXIES[idx] = proxy;
        }
        proxy.setPos(x, y, z);
        return proxy;
    }

    private static Bindings bindings() {
        if (checked) return api;
        checked = true;
        if (!ModList.get().isLoaded("tacz")) return null;
        try {
            api = Bindings.load();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Bustling.LOGGER.warn("Optional TaCZ equipment API unavailable", failure);
        }
        return api;
    }

    static CrowdLoadouts.Gun capture(ItemStack stack, HolderLookup.Provider registry) {
        if (WorldSystem.isCompatDisabled("tacz")) return null;
        var bridge = bindings();
        if (bridge == null || !bridge.gun.isInstance(stack.getItem())) return null;
        var gun = stack.getItem();
        try {
            String id = id(bridge.gunId.invoke(gun, stack));
            if (id == null) return null;
            String display = id(bridge.displayId.invoke(gun, stack));
            if ("tacz:default".equals(display)) display = null;
            Map<String, CrowdLoadouts.Attachment> attachments = new LinkedHashMap<>();
            for (var slot : bridge.slots.entrySet()) {
                String part = id(bridge.attachmentId.invoke(gun, stack, slot.getValue()));
                if (part == null) continue;
                var installed = (ItemStack)bridge.attachment.invoke(gun, registry, stack, slot.getValue());
                String skin = bridge.attachmentType.isInstance(installed.getItem())
                        ? id(bridge.attachmentSkin.invoke(installed.getItem(), installed)) : null;
                if ("tacz:default".equals(skin)) skin = null;
                attachments.put(slot.getKey(), new CrowdLoadouts.Attachment(part, skin));
            }
            return new CrowdLoadouts.Gun(id, display, attachments.isEmpty() ? null : Map.copyOf(attachments));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            unavailable(failure);
            return null;
        }
    }

    static ItemStack rebuild(ItemStack base, CrowdLoadouts.Gun style, HolderLookup.Provider registry) {
        if (WorldSystem.isCompatDisabled("tacz")) return null;
        var bridge = bindings();
        if (bridge == null || base == null || !bridge.gun.isInstance(base.getItem())) return null;
        var stack = base.copy();
        var gun = stack.getItem();
        try {
            bridge.setGunId.invoke(gun, stack, new ResourceLocation(style.id()));
            if (style.display() != null) bridge.setDisplayId.invoke(gun, stack, new ResourceLocation(style.display()));
            if (style.attachments() != null) for (var part : style.attachments().entrySet()) {
                if (!bridge.slots.containsKey(part.getKey())) continue;
                var builder = bridge.builder.invoke(null);
                bridge.builderId.invoke(builder, new ResourceLocation(part.getValue().id()));
                if (part.getValue().skin() != null) {
                    bridge.builderSkin.invoke(builder, new ResourceLocation(part.getValue().skin()));
                }
                var attachment = (ItemStack)bridge.build.invoke(builder);
                bridge.install.invoke(gun, registry, stack, attachment);
            }
            return stack;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            unavailable(failure);
            return null;
        }
    }

    private static String id(Object value) {
        if (!(value instanceof ResourceLocation key) || key.getNamespace().equals("tacz") && key.getPath().equals("empty")) return null;
        String id = key.toString();
        return CrowdLoadouts.validItemId(id) ? id : null;
    }

    private static void unavailable(Throwable failure) {
        api = null;
        Bustling.LOGGER.warn("Disabled optional TaCZ equipment data after an API error", failure);
    }

    private record Bindings(Class<?> gun, Class<?> attachmentType, Method gunId, Method displayId,
                            Method setGunId, Method setDisplayId, Method attachmentId, Method attachment,
                            Method attachmentSkin, Method install, Method builder, Method builderId,
                            Method builderSkin, Method build, Map<String, Object> slots) {
        static Bindings load() throws ReflectiveOperationException {
            var gun = Class.forName(API + "IGun");
            var parts = Class.forName(API + "IAttachment");
            var slotType = Class.forName(API + "attachment.AttachmentType");
            var builder = Class.forName(API + "builder.AttachmentItemBuilder");
            var slots = new LinkedHashMap<String, Object>();
            for (String name : SLOTS) slots.put(name, slotType.getField(name).get(null));
            return new Bindings(gun, parts, gun.getMethod("getGunId", ItemStack.class),
                    gun.getMethod("getGunDisplayId", ItemStack.class),
                    gun.getMethod("setGunId", ItemStack.class, ResourceLocation.class),
                    gun.getMethod("setGunDisplayId", ItemStack.class, ResourceLocation.class),
                    gun.getMethod("getAttachmentId", ItemStack.class, slotType),
                    gun.getMethod("getAttachment", HolderLookup.Provider.class, ItemStack.class, slotType),
                    parts.getMethod("getSkinId", ItemStack.class),
                    gun.getMethod("installAttachment", HolderLookup.Provider.class, ItemStack.class, ItemStack.class),
                    builder.getMethod("create"), builder.getMethod("setId", ResourceLocation.class),
                    builder.getMethod("setSkinId", ResourceLocation.class), builder.getMethod("build"), slots);
        }
    }

    private static CombatApi combatBindings() {
        if (combatChecked) return combatApi;
        combatChecked = true;
        if (!ModList.get().isLoaded("tacz")) return null;
        try {
            combatApi = CombatApi.load();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Bustling.LOGGER.warn("Optional TaCZ combat API unavailable", failure);
        }
        return combatApi;
    }

    private record CombatApi(Method getCommonGunIndex, Method getGunDisplay,
                             Method indexGetGunData, Method gunGetRpm, Method gunGetBulletData,
                             Method gunGetAmmoAmount, Method gunGetAmmoId, Method gunGetReloadData,
                             Method reloadGetFeed, Method reloadGetCooldown, Method reloadTimeGetEmpty,
                             Method bulletGetDamage, Method bulletGetAmount, Method bulletGetKnockback, Method bulletGetSpeed,
                             Method displayTracerColor, Method displayMuzzleFlash,
                             Method muzzleGetTexture, Method muzzleGetScale,
                             Method playShootSound, Method playReloadSound,
                             Object bulletType, Constructor<?> bulletCtor,
                             Field fAmmoId, Field fGunId, Field fDisplayId, Field fTracer, Field fLife, Field fGravity, Field fFriction,
                             Constructor<?> holeCtor) {
        static CombatApi load() throws ReflectiveOperationException {
            Class<?> timeless = Class.forName("com.tacz.guns.api.TimelessAPI");
            Class<?> commonIdx = Class.forName("com.tacz.guns.resource.index.CommonGunIndex");
            Class<?> gunDataCls = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData");
            Class<?> reloadDataCls = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunReloadData");
            Class<?> reloadTimeCls = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunReloadTime");
            Class<?> bulletDataCls = Class.forName("com.tacz.guns.resource.pojo.data.gun.BulletData");
            Class<?> displayCls = Class.forName("com.tacz.guns.client.resource.GunDisplayInstance");
            Class<?> muzzleCls = Class.forName("com.tacz.guns.client.resource.pojo.display.gun.MuzzleFlash");
            Class<?> soundMgr = Class.forName("com.tacz.guns.client.sound.SoundPlayManager");
            Class<?> bulletCls = Class.forName("com.tacz.guns.entity.EntityKineticBullet");
            Class<?> holeCls = Class.forName("com.tacz.guns.particles.BulletHoleOption");

            Object bulletType = bulletCls.getField("TYPE").get(null);
            Constructor<?> bulletCtor = bulletCls.getConstructor(EntityType.class, double.class, double.class, double.class, Level.class);
            Field fAmmoId = field(bulletCls, "ammoId");
            Field fGunId = field(bulletCls, "gunId");
            Field fDisplayId = field(bulletCls, "gunDisplayId");
            Field fTracer = field(bulletCls, "isTracerAmmo");
            Field fLife = field(bulletCls, "life");
            Field fGravity = field(bulletCls, "gravity");
            Field fFriction = field(bulletCls, "friction");
            Constructor<?> holeCtor = holeCls.getConstructor(Direction.class, BlockPos.class, String.class, String.class, String.class);

            return new CombatApi(
                    timeless.getMethod("getCommonGunIndex", ResourceLocation.class),
                    timeless.getMethod("getGunDisplay", ItemStack.class),
                    commonIdx.getMethod("getGunData"),
                    gunDataCls.getMethod("getRoundsPerMinute"),
                    gunDataCls.getMethod("getBulletData"),
                    gunDataCls.getMethod("getAmmoAmount"),
                    gunDataCls.getMethod("getAmmoId"),
                    gunDataCls.getMethod("getReloadData"),
                    reloadDataCls.getMethod("getFeed"),
                    reloadDataCls.getMethod("getCooldown"),
                    reloadTimeCls.getMethod("getEmptyTime"),
                    bulletDataCls.getMethod("getDamageAmount"),
                    bulletDataCls.getMethod("getBulletAmount"),
                    bulletDataCls.getMethod("getKnockback"),
                    bulletDataCls.getMethod("getSpeed"),
                    displayCls.getMethod("getTracerColor"),
                    displayCls.getMethod("getMuzzleFlash"),
                    muzzleCls.getMethod("getTexture"),
                    muzzleCls.getMethod("getScale"),
                    soundMgr.getMethod("playShootSound", LivingEntity.class, displayCls, gunDataCls),
                    soundMgr.getMethod("playReloadSound", LivingEntity.class, displayCls, boolean.class),
                    bulletType, bulletCtor,
                    fAmmoId, fGunId, fDisplayId, fTracer, fLife, fGravity, fFriction, holeCtor
            );
        }

        private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        }
    }

    private static YsmSyncApi ysmSyncBindings() {
        if (ysmSyncChecked) return ysmSyncApi;
        ysmSyncChecked = true;
        if (!ModList.get().isLoaded("tacz")) return null;
        try {
            ysmSyncApi = YsmSyncApi.load();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Bustling.LOGGER.warn("Optional TaCZ YSM sync bridge unavailable", failure);
        }
        return ysmSyncApi;
    }

    private record YsmSyncApi(Object aimProgressKey, Object isAimingKey, Object shootCooldownKey, Object reloadStateKey,
                              Method setValue, Constructor<?> reloadStateCtor, Method reloadSetType, Method reloadSetCountDown,
                              Object notReloadingType, Object reloadFeedingType) {
        static YsmSyncApi load() throws ReflectiveOperationException {
            Class<?> syncedData = Class.forName("com.tacz.guns.entity.sync.ModSyncedEntityData");
            Class<?> keyCls = Class.forName("com.tacz.guns.entity.sync.core.SyncedDataKey");
            Class<?> reloadCls = Class.forName("com.tacz.guns.api.entity.ReloadState");
            Class<?> stateTypeCls = Class.forName("com.tacz.guns.api.entity.ReloadState$StateType");
            return new YsmSyncApi(
                    syncedData.getField("AIMING_PROGRESS_KEY").get(null),
                    syncedData.getField("IS_AIMING_KEY").get(null),
                    syncedData.getField("SHOOT_COOL_DOWN_KEY").get(null),
                    syncedData.getField("RELOAD_STATE_KEY").get(null),
                    keyCls.getMethod("setValue", Entity.class, Object.class),
                    reloadCls.getConstructor(),
                    reloadCls.getMethod("setStateType", stateTypeCls),
                    reloadCls.getMethod("setCountDown", long.class),
                    stateTypeCls.getField("NOT_RELOADING").get(null),
                    stateTypeCls.getField("EMPTY_RELOAD_FEEDING").get(null)
            );
        }
    }
}
