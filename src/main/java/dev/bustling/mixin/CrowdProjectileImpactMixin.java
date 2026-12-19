package dev.bustling.mixin;

import dev.bustling.ServerCrowdCompute;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
abstract class CrowdProjectileImpactMixin {
    @Inject(method = "onHit(Lnet/minecraft/world/phys/HitResult;)V", at = @At("HEAD"), cancellable = true)
    private void bustling$onProjectileHit(HitResult hit, CallbackInfo ci) {
        if (ServerCrowdCompute.shouldCancelCrowdProjectile((Projectile) (Object) this, hit)) {
            ci.cancel();
        }
    }
}
