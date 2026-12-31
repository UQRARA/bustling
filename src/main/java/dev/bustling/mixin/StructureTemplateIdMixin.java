package dev.bustling.mixin;

import dev.bustling.CrowdStructureLayouts;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({StructureTemplateManager.class})
abstract class StructureTemplateIdMixin {
   @Inject(
      method = {"get"},
      at = {@At("RETURN")},
      require = 1
   )
   private void bustling$templateName(ResourceLocation var1, CallbackInfoReturnable<Optional<StructureTemplate>> var2) {
      ((Optional<StructureTemplate>)var2.getReturnValue()).ifPresent(var1x -> CrowdStructureLayouts.identify(var1x, var1));
   }
}
