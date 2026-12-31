package dev.bustling.mixin;

import dev.bustling.ServerCrowdCompute;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(StructureTemplate.class)
abstract class StructureMobMixin {
    // 1.20.1 placeEntities lambda, including templates with finalizeEntities=false.
    @Redirect(method="method_17917", remap=false, at=@At(value="INVOKE", remap=true,
            target="Lnet/minecraft/world/level/ServerLevelAccessor;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"), require=1)
    private static void bustling$filterTemplate(ServerLevelAccessor world, Entity entity) {
        if (!ServerCrowdCompute.preventSpawnTree(world, entity, MobSpawnType.STRUCTURE))
            world.addFreshEntityWithPassengers(entity);
    }
}
