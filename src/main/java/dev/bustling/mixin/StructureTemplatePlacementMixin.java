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

@Mixin({StructureTemplate.class})
abstract class StructureTemplatePlacementMixin {
   @Inject(
      method = {"placeInWorld"},
      at = {@At("RETURN")},
      require = 1
   )
   private void bustling$placeLayouts(
      ServerLevelAccessor var1, BlockPos var2, BlockPos var3, StructurePlaceSettings var4, RandomSource var5, int var6, CallbackInfoReturnable<Boolean> var7
   ) {
      if (var7.getReturnValueZ()) {
         CrowdStructureLayouts.templatePlaced((StructureTemplate)(Object)this, var1, var2, var4);
      }
   }
}
