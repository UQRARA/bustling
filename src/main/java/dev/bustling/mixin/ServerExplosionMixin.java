package dev.bustling.mixin;

import dev.bustling.ServerCrowdCompute;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Explosion.class)
abstract class ServerExplosionMixin {
    @Inject(method = "explode", at = @At("TAIL"))
    private void bustling$onExplosion(CallbackInfo ci) {
        ServerCrowdCompute.onExplosionDetonate((Explosion) (Object) this);
    }
}
