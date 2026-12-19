package dev.bustling.mixin;

import dev.bustling.ClientInit;
import dev.bustling.CrowdRagdolls;
import dev.bustling.ToolAim;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class NodeAttackMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true, require = 1)
    private void bustling$editNode(CallbackInfoReturnable<Boolean> callback) {
        Minecraft mc = (Minecraft) (Object) this;
        if (ClientInit.attack(mc)) callback.setReturnValue(true);
        else if (!ToolAim.holdingTool() && CrowdRagdolls.tryMeleeAttack(mc)) callback.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true, require = 1)
    private void bustling$blockContinueAttack(boolean leftClick, CallbackInfo callback) {
        Minecraft mc = (Minecraft) (Object) this;
        if (leftClick && ClientInit.blocksAttack(mc)) {
            if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
            callback.cancel();
        }
    }
}
