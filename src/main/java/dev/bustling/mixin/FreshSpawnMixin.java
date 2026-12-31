package dev.bustling.mixin;

import dev.bustling.SpawnReason;
import dev.bustling.ServerCrowdCompute;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({ServerLevel.class, WorldGenRegion.class})
abstract class FreshSpawnMixin {
    @Inject(method="addFreshEntity", at=@At("HEAD"), cancellable=true, require=1)
    private void bustling$preventFresh(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if (entity instanceof SpawnReason spawn && ServerCrowdCompute.preventSpawn(
                (ServerLevelAccessor)(Object)this, entity, spawn.bustling$takeSpawnReason())) {
            ServerCrowdCompute.discardBlockedEntity(entity);
            result.setReturnValue(false);
        }
    }
}
