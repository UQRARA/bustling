package dev.bustling.mixin;

import dev.bustling.CrowdStructureLayouts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({StructureBlockEntity.class})
abstract class StructureBlockLayoutsMixin {
   @Inject(
      method = {"saveStructure(Z)Z"},
      at = {@At("RETURN")},
      require = 1
   )
   private void bustling$saveLayouts(boolean var1, CallbackInfoReturnable<Boolean> var2) {
      StructureBlockEntity var3 = (StructureBlockEntity)(Object)this;
      Level var5;
      if (var1 && var2.getReturnValueZ() && (var5 = var3.getLevel()) instanceof ServerLevel) {
         ServerLevel var4 = (ServerLevel)var5;
         CrowdStructureLayouts.export(var4, var3.getStructureName(), var3.getBlockPos().offset(var3.getStructurePos()), var3.getStructureSize());
      }
   }
}
