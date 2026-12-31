package dev.bustling.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(net.minecraft.client.model.PlayerModel.class)
public interface PlayerShapeAccessor {
    @Accessor("slim") boolean bustling$getSlim();
}
