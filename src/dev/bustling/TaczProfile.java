package dev.bustling;

import dev.bustling.CrowdData.Emitter;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

record TaczProfile(int rpm, int capacity, int reloadTicks, int igniteTicks, float splashRadius, float splashDamage, float damage, int pellets, float impulse) {
   private record Loadout(String gun,String mag) {}
   private static final java.util.concurrent.ConcurrentMap<Loadout,java.util.Optional<TaczProfile>> profiles=new java.util.concurrent.ConcurrentHashMap<>();
   private static final ClassValue<java.util.concurrent.ConcurrentMap<String,java.lang.reflect.Method>> methods=new ClassValue<>(){
      protected java.util.concurrent.ConcurrentMap<String,java.lang.reflect.Method> computeValue(Class<?> key){return new java.util.concurrent.ConcurrentHashMap<>();}
   };
   private static java.lang.reflect.Method method(Class<?> owner,String name,Class<?>... sig)throws ReflectiveOperationException{
      var cache=methods.get(owner);var m=cache.get(name);
      if(m==null){m=owner.getMethod(name,sig);cache.put(name,m);}return m;
   }
   private static final class Timeless {
      static final Class<?> API = locate();
      private static Class<?> locate() {
         try { return Class.forName("com.tacz.guns.api.TimelessAPI",false,TaczProfile.class.getClassLoader()); }
         catch (ClassNotFoundException | LinkageError e) { return null; }
      }
   }
   static void clearProfiles(){profiles.clear();}
   static CrowdLoadouts.Choice choice(Emitter var0, int var1) {
      CrowdLoadouts.Slot var2 = CrowdLoadouts.Slot.MAINHAND;
      List var3 = CrowdLoadouts.row(CrowdRoster.equipment(var0, var1), var2);
      if (var3.isEmpty()) {
         var3 = CrowdLoadouts.row(var0.equipment, var2);
      }

      return CrowdLoadouts.pick(var3, var0.id, var1, var2);
   }

   static TaczProfile lookup(Emitter var0, int var1) {
      CrowdLoadouts.Choice var2 = choice(var0, var1);
      if (var2 != null && !var2.empty()) {
         CrowdLoadouts.Gun var3 = var2.gun();
         if (var3 != null && !CompatState.off("tacz")) {
            var mag=var3.attachments()==null?null:var3.attachments().get("EXTENDED_MAG");
            var key=new Loadout(var3.id(),mag==null?"":mag.id());
            var cached=profiles.get(key);
            if(cached!=null) return cached.isPresent()?cached.get():OpenWeapons.lookupProfile(var0,var1);
            Class<?> var4=Timeless.API;
            if (var4==null) return OpenWeapons.lookupProfile(var0,var1);
            try {
               Object var5 = index(var4, "getCommonGunIndex", var3.id());
               if (var5 != null) {
                  int var6 = 0;
                  if (var3.attachments() != null && var3.attachments().get("EXTENDED_MAG") != null) {
                     Object var7 = index(var4, "getCommonAttachmentIndex", var3.attachments().get("EXTENDED_MAG").id());
                     if (var7 != null) {
                        var6 = number(call(var7, "getData"), "getExtendedMagLevel").intValue();
                     }
                  }

                  var found=read(call(var5,"getGunData"),var6);if(profiles.size()>=2048)profiles.clear();profiles.put(key,java.util.Optional.ofNullable(found));if(found!=null)return found;
               }
            } catch (RuntimeException | LinkageError | ReflectiveOperationException var8) {
            }
            if(profiles.size()>=2048) profiles.clear();
            profiles.putIfAbsent(key,java.util.Optional.empty());
         }

         return OpenWeapons.lookupProfile(var0, var1);
      } else {
         return null;
      }
   }

   private static Object index(Class<?> var0, String var1, String var2) throws ReflectiveOperationException {
      return ((Optional)method(var0,var1,ResourceLocation.class).invoke(null, ResourceLocation.parse(var2))).orElse(null);
   }

   private static Object call(Object var0, String var1) throws ReflectiveOperationException {
      return method(var0.getClass(),var1).invoke(var0);
   }

   private static Number number(Object var0, String var1) throws ReflectiveOperationException {
      return (Number)call(var0, var1);
   }

   static TaczProfile read(Object var0, int var1) throws ReflectiveOperationException {
      int var2 = number(var0, "getAmmoAmount").intValue();
      if (var1 > 0 && call(var0, "getExtendedMagAmmoAmount") instanceof int[] var3 && var1 <= var3.length && var3[var1 - 1] > 0) {
         var2 = var3[var1 - 1];
      }

      Object var10 = call(var0, "getReloadData");
      float var11 = 0.0F;
      if (var10 != null) {
         for (String var8 : new String[]{"getFeed", "getCooldown"}) {
            Object var9 = call(var10, var8);
            if (var9 != null) {
               var11 = Math.max(var11, number(var9, "getEmptyTime").floatValue());
            }
         }
      }

      Object var12 = call(var0, "getBulletData");
      Object var13 = call(var12, "getIgnite");
      Object var14 = call(var12, "getExplosionData");
      boolean var15 = var13 != null && Boolean.TRUE.equals(call(var13, "isIgniteEntity"));
      boolean var16 = var14 != null && Boolean.TRUE.equals(call(var14, "isExplode"));
      return new TaczProfile(
         Math.max(1, number(var0, "getRoundsPerMinute").intValue()),
         Math.max(1, var2),
         Math.max(1, Math.round(var11 * 20.0F)),
         var15 ? Math.max(0, Math.round(number(var12,"getIgniteEntityTime").floatValue()*20f)) : 0,
         var16 ? Math.clamp(number(var14, "getRadius").floatValue(), 0.0F, 8.0F) : 0.0F,
         var16 ? Math.clamp(number(var14, "getDamage").floatValue(), 0.0F, 12.0F) : 0.0F,
         number(var12, "getDamageAmount").floatValue(),
         Math.max(1, number(var12, "getBulletAmount").intValue()),
         number(var12, "getKnockback").floatValue()
      );
   }

   void apply(LivingEntity var1) {
      if (var1.level() instanceof ServerLevel var2) {
         if (this.igniteTicks > 0 && !var1.fireImmune() && !var1.isInWater()) {
            var1.setRemainingFireTicks(Math.max(var1.getRemainingFireTicks(), this.igniteTicks));
         }

         if (this.splashRadius > 0.0F) {
            Vec3 var7 = var1.getBoundingBox().getCenter();
            var2.sendParticles(ParticleTypes.EXPLOSION, var7.x, var7.y, var7.z, 1, 0.0, 0.0, 0.0, 0.0);
            var2.playSound(null, var1.blockPosition(), (SoundEvent)SoundEvents.GENERIC_EXPLODE.value(), SoundSource.NEUTRAL, 0.5F, 1.0F);

            for (LivingEntity var5 : var2.getEntitiesOfClass(LivingEntity.class, var1.getBoundingBox().inflate(this.splashRadius))) {
               if (var5 != var1 && var5.isAlive() && !var5.isSpectator() && var5 instanceof net.minecraft.world.entity.monster.Enemy && !(var5 instanceof net.minecraft.world.entity.TamableAnimal tame && tame.isTame())) {
                  float var6 = 1.0F - var5.distanceTo(var1) / this.splashRadius;
                  if (var6 > 0.0F && var5.hasLineOfSight(var1)) {
                     var attacker=var1.getLastDamageSource();if(attacker!=null)var5.hurt(attacker,this.splashDamage*var6);
                  }
               }
            }
         }
      }
   }
}
