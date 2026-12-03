package dev.bustling.mixin;

import dev.bustling.ToolItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public abstract class ToolStackMixin {
    @Inject(method = "getMaxStackSize", at = @At("HEAD"), cancellable = true)
    private void keepToolsIndividual(CallbackInfoReturnable<Integer> result) {
        var kind = ToolItems.kind((ItemStack) (Object) this);
        if (kind != null && kind != ToolItems.Kind.DEVICE) result.setReturnValue(1);
    }
}
