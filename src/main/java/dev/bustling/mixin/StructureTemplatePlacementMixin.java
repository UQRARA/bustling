package dev.bustling.mixin;

import dev.bustling.CrowdStructureLayouts;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureTemplate.class)
abstract class StructureTemplatePlacementMixin {
    @Inject(method = "placeInWorld", at = @At("RETURN"), require = 1)
    private void bustling$placeLayouts(ServerLevelAccessor level, BlockPos origin, BlockPos reference,
                                        StructurePlaceSettings settings, RandomSource random, int flags,
                                        CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValueZ()) {
            CrowdStructureLayouts.templatePlaced((StructureTemplate)(Object)this, level, origin, settings);
        }
    }
}
