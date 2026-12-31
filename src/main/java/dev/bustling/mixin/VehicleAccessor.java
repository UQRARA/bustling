package dev.bustling.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(net.minecraft.world.entity.Entity.class)
public interface VehicleAccessor {
    @Accessor("vehicle") net.minecraft.world.entity.Entity bustling$getVehicle();
    @Accessor("vehicle") void bustling$setVehicle(net.minecraft.world.entity.Entity value);
}
