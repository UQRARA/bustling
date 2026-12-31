package dev.bustling.mixin;

import dev.bustling.LoaderBridge;
import dev.bustling.OpenWeaponCombat;
import dev.bustling.OpenWeaponCombatClient;
import dev.bustling.ServerCrowdCompute;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
abstract class ProjectileImpactMixin {
    @Inject(method = "onHit", at = @At("HEAD"), cancellable = true)
    private void bustling$onProjectileHit(HitResult hit, CallbackInfo ci) {
        Projectile proj = (Projectile) (Object) this;
        if (proj.level() == null) return;
        if (!proj.level().isClientSide) {
            if (ServerCrowdCompute.onCrowdProjectileImpact(proj, hit)) {
                ci.cancel();
                return;
            }
            OpenWeaponCombat.onProjectileImpact(proj, hit);
        } else if (LoaderBridge.isClient()) {
            OpenWeaponCombatClient.onClientProjectileImpact(proj, hit);
        }
    }
}
