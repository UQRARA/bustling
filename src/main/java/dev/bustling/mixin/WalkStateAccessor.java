package dev.bustling.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(net.minecraft.world.entity.WalkAnimationState.class)
public interface WalkStateAccessor {
    @Accessor("position") float bustling$getPosition();
    @Accessor("position") void bustling$setPosition(float value);
    @Accessor("speed") float bustling$getSpeed();
    @Accessor("speed") void bustling$setSpeed(float value);
    @Accessor("speedOld") float bustling$getSpeedOld();
    @Accessor("speedOld") void bustling$setSpeedOld(float value);
}
