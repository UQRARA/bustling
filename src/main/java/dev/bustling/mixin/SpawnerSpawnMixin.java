package dev.bustling.mixin;

import dev.bustling.ServerCrowdCompute;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.BaseSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BaseSpawner.class)
abstract class SpawnerSpawnMixin {
    // Custom spawner NBT can bypass Mob.finalizeSpawn.
    @Redirect(method="serverTick", at=@At(value="INVOKE",
            target="Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"), require=1)
    private boolean bustling$filterSpawner(ServerLevel world, Entity entity) {
        return !ServerCrowdCompute.preventSpawnTree(world, entity, MobSpawnType.SPAWNER)
                && world.tryAddFreshEntityWithPassengers(entity);
    }
}
