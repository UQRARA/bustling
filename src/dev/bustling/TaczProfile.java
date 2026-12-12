package dev.bustling;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/** Optional data-pack lookup. No display, sound-manager or client types on the dedicated server. */
record TaczProfile(int rpm, int capacity, int reloadTicks, int igniteTicks,
                   float splashRadius, float splashDamage, float damage, int pellets, float impulse) {
    static CrowdLoadouts.Choice choice(CrowdData.Emitter row, int member) {
        var slot = CrowdLoadouts.Slot.MAINHAND;
        var choices = CrowdLoadouts.row(CrowdRoster.equipment(row, member), slot);
        if (choices.isEmpty()) choices = CrowdLoadouts.row(row.equipment, slot);
        return CrowdLoadouts.pick(choices, row.id, member, slot);
    }

    static TaczProfile lookup(CrowdData.Emitter row, int member) {
        var choice = choice(row, member);
        if (choice == null || choice.gun() == null) return null;
        var gun = choice.gun();
        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            Object index = index(api, "getCommonGunIndex", gun.id());
            if (index == null) return null;
            int level = 0;
            if (gun.attachments() != null && gun.attachments().get("EXTENDED_MAG") != null) {
                Object part = index(api,"getCommonAttachmentIndex",gun.attachments().get("EXTENDED_MAG").id());
                if (part != null) level = number(call(part, "getData"), "getExtendedMagLevel").intValue();
            }
            return read(call(index,"getGunData"), level);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static Object index(Class<?> api, String method, String id) throws ReflectiveOperationException {
        return ((Optional<?>)api.getMethod(method, ResourceLocation.class)
                .invoke(null, ResourceLocation.parse(id))).orElse(null);
    }

    private static Object call(Object obj, String key) throws ReflectiveOperationException {
        return obj.getClass().getMethod(key).invoke(obj);
    }

    private static Number number(Object obj, String key) throws ReflectiveOperationException {
        return (Number)call(obj,key);
    }

    static TaczProfile read(Object data, int level) throws ReflectiveOperationException {
        int capacity = number(data, "getAmmoAmount").intValue();
        if (level > 0 && call(data, "getExtendedMagAmmoAmount") instanceof int[] extended
                && level <= extended.length && extended[level-1] > 0) capacity = extended[level-1];
        Object reload = call(data, "getReloadData");
        float seconds = 0;
        if (reload != null) for (String key : new String[]{"getFeed", "getCooldown"}) {
            Object time = call(reload, key);
            if (time != null) seconds = Math.max(seconds, number(time, "getEmptyTime").floatValue());
        }
        Object bullet = call(data, "getBulletData");
        Object ignite = call(bullet, "getIgnite");
        Object explosion = call(bullet, "getExplosionData");
        boolean burning = ignite != null && Boolean.TRUE.equals(call(ignite,"isIgniteEntity"));
        boolean splash = explosion != null && Boolean.TRUE.equals(call(explosion, "isExplode"));
        return new TaczProfile(Math.max(1, number(data,"getRoundsPerMinute").intValue()),
                Math.max(1,capacity), Math.max(1,Math.round(seconds*20)),
                burning ? Math.max(0, number(bullet,"getIgniteEntityTime").intValue()) : 0,
                splash ? Math.clamp(number(explosion,"getRadius").floatValue(),0,8) : 0,
                splash ? Math.clamp(number(explosion,"getDamage").floatValue(),0,12) : 0,
                number(bullet,"getDamageAmount").floatValue(), Math.max(1,number(bullet,"getBulletAmount").intValue()),
                number(bullet,"getKnockback").floatValue());
    }

    // Only resolve the server's own configured effects. Never edit terrain or stack extra pushes.
    void apply(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return;
        if (igniteTicks > 0 && !target.fireImmune() && !target.isInWater())
            target.setRemainingFireTicks(Math.max(target.getRemainingFireTicks(), igniteTicks));
        if (!(splashRadius > 0)) return;
        var center = target.getBoundingBox().getCenter();
        level.sendParticles(ParticleTypes.EXPLOSION,center.x,center.y,center.z,1,0,0,0,0);
        level.playSound(null,target.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),SoundSource.NEUTRAL,.5f,1f);
        for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(splashRadius))) {
            if (other == target || !other.isAlive() || other.isSpectator() || other instanceof net.minecraft.world.entity.player.Player) continue;
            float fraction = 1f - other.distanceTo(target)/splashRadius;
            if (fraction > 0 && other.hasLineOfSight(target)) other.hurt(level.damageSources().generic(), splashDamage * fraction);
        }
    }
}
