package dev.bustling.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(net.minecraft.world.entity.animal.horse.AbstractHorse.class)
public interface HorsePoseAccessor {
    @Accessor("eatAnim") float bustling$getEatAnim();
    @Accessor("eatAnim") void bustling$setEatAnim(float value);
    @Accessor("eatAnimO") float bustling$getEatAnimO();
    @Accessor("eatAnimO") void bustling$setEatAnimO(float value);
    @Accessor("standAnim") float bustling$getStandAnim();
    @Accessor("standAnim") void bustling$setStandAnim(float value);
    @Accessor("standAnimO") float bustling$getStandAnimO();
    @Accessor("standAnimO") void bustling$setStandAnimO(float value);
    @Accessor("mouthAnim") float bustling$getMouthAnim();
    @Accessor("mouthAnim") void bustling$setMouthAnim(float value);
    @Accessor("mouthAnimO") float bustling$getMouthAnimO();
    @Accessor("mouthAnimO") void bustling$setMouthAnimO(float value);
}
