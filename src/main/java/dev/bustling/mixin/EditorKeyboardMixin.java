package dev.bustling.mixin;

import dev.bustling.ClientToolInput;
import dev.bustling.AreaPlacement;
import dev.bustling.InfoPointTool;
import dev.bustling.NodeTool;
import dev.bustling.PathContinuation;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = KeyboardHandler.class, priority = 2000)
abstract class EditorKeyboardMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true, require = 1)
    private void bustling$useEditor(long window, int key, int scanCode, int action, int modifiers, CallbackInfo callback) {
        if (action != GLFW.GLFW_PRESS) return;
        var mc = Minecraft.getInstance();
        if (window != mc.getWindow().getWindow()) return;
        NodeTool.key(key, action, modifiers);
        PathContinuation.key(key, action, modifiers);
        AreaPlacement.key(key, action);
        InfoPointTool.key(key, action);
        if (mc.options.keyUse.matches(key, scanCode) && ClientToolInput.use(mc)) callback.cancel();
    }
}
