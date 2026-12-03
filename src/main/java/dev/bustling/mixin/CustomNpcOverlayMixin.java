package dev.bustling.mixin;

import dev.bustling.NpcMaterials;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(
   targets = {"noppes.npcs.client.layer.LayerGlow"},
   remap = false
)
public abstract class CustomNpcOverlayMixin {
   @Redirect(
      method = {"render"},
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/renderer/RenderType;entityTranslucent(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;"
      ),
      require = 0,
      remap = false
   )
   private RenderType bustling$litOverlay(ResourceLocation var1) {
      return NpcMaterials.overlay(var1, false);
   }

   @Redirect(
      method = {"render"},
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/renderer/RenderType;entityTranslucentEmissive(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;"
      ),
      require = 0,
      remap = false
   )
   private RenderType bustling$emissiveOverlay(ResourceLocation var1) {
      return NpcMaterials.overlay(var1, true);
   }
}
