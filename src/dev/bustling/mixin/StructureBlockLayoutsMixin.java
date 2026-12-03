package dev.bustling.mixin;

import dev.bustling.CrowdStructureLayouts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureBlockEntity.class)
abstract class StructureBlockLayoutsMixin {
    @Inject(method = "saveStructure(Z)Z", at = @At("RETURN"), require = 1)
    private void bustling$saveLayouts(boolean disk, CallbackInfoReturnable<Boolean> callback) {
        var block = (StructureBlockEntity)(Object)this;
        if (disk && callback.getReturnValueZ() && block.getLevel() instanceof ServerLevel level) {
            CrowdStructureLayouts.export(level, block.getStructureName(), block.getBlockPos().offset(block.getStructurePos()),
                    block.getStructureSize());
        }
    }
}
