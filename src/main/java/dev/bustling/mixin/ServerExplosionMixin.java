package dev.bustling.mixin;

import dev.bustling.ServerCrowdCompute;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Explosion.class)
abstract class ServerExplosionMixin {
    @Shadow @Final private Level level;

    @Inject(method = "finalizeExplosion(Z)V", at = @At("HEAD"))
    private void bustling$onServerExplosion(boolean spawnParticles, CallbackInfo ci) {
        if (this.level instanceof ServerLevel serverLevel) {
            ServerCrowdCompute.onServerExplosion(serverLevel, (Explosion) (Object) this);
        }
    }
}
