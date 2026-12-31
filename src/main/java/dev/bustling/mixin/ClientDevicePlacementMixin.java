package dev.bustling.mixin;

import dev.bustling.ClientDevicePlacements;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ClientLevel.class})
public abstract class ClientDevicePlacementMixin {
   @Inject(
      method = {"setServerVerifiedBlockState"},
      at = {@At("RETURN")},
      require = 1
   )
   private void bustling$readConfirmedCarrier(BlockPos var1, BlockState var2, int var3, CallbackInfo var4) {
      ClientDevicePlacements.confirmed((ClientLevel)(Object)this, var1, var2);
   }
}
