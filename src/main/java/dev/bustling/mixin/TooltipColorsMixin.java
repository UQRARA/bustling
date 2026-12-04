package dev.bustling.mixin;

import dev.bustling.UiKit2;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(TooltipRenderUtil.class)
abstract class TooltipColorsMixin {
    @ModifyConstant(method = "renderTooltipBackground", constant = {
            @Constant(intValue = 0xf0100010), @Constant(intValue = 0x505000ff), @Constant(intValue = 0x5028007f) })
    private static int bustling$colorTooltip(int color) {
        return UiKit2.tooltipColor(color);
    }
}
