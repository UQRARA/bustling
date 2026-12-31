package dev.bustling.mixin;

import dev.bustling.ClientToolInput;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = KeyboardHandler.class, priority = 2000, remap = false)
abstract class EditorKeyboardMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true, require = 1)
    private void bustling$useEditor(long window, int key, int scanCode, int action, int modifiers, CallbackInfo callback) {
        if (action != GLFW.GLFW_PRESS) return;
        var mc = Minecraft.getInstance();
        if (window != mc.getWindow().getWindow()) return;
        if (key == GLFW.GLFW_KEY_ESCAPE && ClientToolInput.cancelEditor(mc)) {
            callback.cancel();
            return;
        }
        if (mc.options.keyUse.matches(key, scanCode) && ClientToolInput.useEditor(mc)) {
            callback.cancel();
            return;
        }
        if (mc.options.keyPickItem.matches(key, scanCode) && ClientToolInput.pickEditor(mc)) {
            callback.cancel();
        }
    }
}
