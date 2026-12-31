package dev.bustling.mixin;

import dev.bustling.CrowdRagdolls;
import dev.bustling.NodeTool;
import dev.bustling.ToolItems;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({Minecraft.class})
abstract class NodeAttackMixin {
   @Inject(
      method = {"startAttack"},
      at = {@At("HEAD")},
      cancellable = true,
      require = 1
   )
   private void bustling$editNode(CallbackInfoReturnable<Boolean> var1) {
      Minecraft var2 = (Minecraft)(Object)this;
      if (NodeTool.attack(var2) || (var2.player == null || ToolItems.kind(var2.player.getMainHandItem()) == null)
              && CrowdRagdolls.tryMeleeAttack(var2)) {
         var1.setReturnValue(false);
      }
   }
}
