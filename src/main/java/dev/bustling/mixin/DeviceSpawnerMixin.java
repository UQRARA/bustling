package dev.bustling.mixin;

import dev.bustling.DeviceBlocks;
import dev.bustling.ServerCrowdStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({SpawnerBlockEntity.class})
public abstract class DeviceSpawnerMixin {
   @Unique
   private boolean bustling$classified;
   @Unique
   private boolean bustling$device;

   @Inject(
      method = {"serverTick"},
      at = {@At("HEAD")},
      cancellable = true,
      require = 1
   )
   private static void bustling$skipDeviceTick(Level var0, BlockPos var1, BlockState var2, SpawnerBlockEntity var3, CallbackInfo var4) {
      DeviceSpawnerMixin var5 = (DeviceSpawnerMixin)(Object)var3;
      if (!var5.bustling$classified) {
         var5.bustling$classified = true;
         ServerLevel var6 = (ServerLevel)var0;
         var5.bustling$device = ServerCrowdStore.hasDevice(var6, var1);
         if (var5.bustling$device) {
            DeviceBlocks.disableSpawner(var6, var1, var3);
            ServerCrowdStore.refreshDevicePower(var6, var1);
         }
      }

      if (var5.bustling$device) {
         var4.cancel();
      }
   }
}
