package dev.bustling.mixin;

import dev.bustling.ClientToolInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Projection tools can consume use before Minecraft posts the interaction event. */
@Mixin(value = MouseHandler.class, priority = 2000)
abstract class EditorMouseMixin {
    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true, require = 1)
    private void bustling$useEditor(long window, int button, int action, int modifiers, CallbackInfo callback) {
        if (action != GLFW.GLFW_PRESS) return;
        var mc = Minecraft.getInstance();
        if (window == mc.getWindow().getWindow() && mc.mouseHandler.isMouseGrabbed()
                && mc.options.keyUse.matchesMouse(button) && ClientToolInput.useEditor(mc)) callback.cancel();
    }
}
