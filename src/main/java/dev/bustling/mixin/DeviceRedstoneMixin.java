package dev.bustling.mixin;

import dev.bustling.ServerCrowdStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import org.spongepowered.asm.mixin.Mixin;

@Mixin({SpawnerBlock.class})
public abstract class DeviceRedstoneMixin extends BaseEntityBlock {
   protected DeviceRedstoneMixin(Properties var1) {
      super(var1);
   }

   public void neighborChanged(BlockState var1, Level var2, BlockPos var3, Block var4, BlockPos var5, boolean var6) {
      super.neighborChanged(var1, var2, var3, var4, var5, var6);
      if (var2 instanceof ServerLevel var7) {
         ServerCrowdStore.refreshDevicePower(var7, var3);
      }
   }
}
