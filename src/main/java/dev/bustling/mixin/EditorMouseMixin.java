package dev.bustling.mixin;

import dev.bustling.ClientInit;
import dev.bustling.ClientToolInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Projection tools can consume use/pick before Minecraft posts interaction events. */
@Mixin(value = MouseHandler.class, priority = 2000)
abstract class EditorMouseMixin {
    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true, require = 1)
    private void bustling$useEditor(long window, int button, int action, int modifiers, CallbackInfo callback) {
        if (action != GLFW.GLFW_PRESS) return;
        var mc = Minecraft.getInstance();
        if (window == mc.getWindow().getWindow() && mc.mouseHandler.isMouseGrabbed()) {
            if (mc.options.keyUse.matchesMouse(button) && ClientToolInput.use(mc)) {
                callback.cancel();
            } else if (mc.options.keyPickItem.matchesMouse(button) && ClientToolInput.pickEditor(mc)) {
                callback.cancel();
            }
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void bustling$scrollTool(long window, double horizontal, double vertical, CallbackInfo callback) {
        if (window == Minecraft.getInstance().getWindow().getWindow() && ClientInit.scroll(vertical)) callback.cancel();
    }
}
