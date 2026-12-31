package dev.bustling.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(net.minecraft.client.renderer.entity.EntityRenderDispatcher.class)
public interface ShadowFlagAccessor {
    @Accessor("shouldRenderShadow") boolean bustling$getShouldRenderShadow();
}
