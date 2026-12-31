package dev.bustling.mixin;

import com.mojang.blaze3d.Blaze3D;
import dev.bustling.NodeTool;
import dev.bustling.InfoPointTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class NodeMouseMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;
    @Shadow private double lastMouseEventTime;
    @Unique private boolean bustling$mouseMoved;

    @Inject(method = "turnPlayer()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void bustling$adjustNode(CallbackInfo callback) {
        bustling$mouseMoved = accumulatedDX != 0 || accumulatedDY != 0;
        InfoPointTool.drag(minecraft);
        if (NodeTool.drag(minecraft, accumulatedDX)) {
            accumulatedDX = 0;
            accumulatedDY = 0;
            lastMouseEventTime = Blaze3D.getTime();
            bustling$mouseMoved = false;
            callback.cancel();
        }
    }

    @Inject(method = "turnPlayer()V", at = @At("RETURN"), require = 1)
    private void bustling$moveNode(CallbackInfo callback) {
        if (bustling$mouseMoved) {
            NodeTool.afterTurn(minecraft);
            InfoPointTool.afterTurn(minecraft);
        }
    }
}
