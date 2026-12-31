package dev.bustling.mixin;

import dev.bustling.DeviceBlocks;
import dev.bustling.LevelNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({LevelChunk.class})
public abstract class DeviceLifecycleMixin {
   @Inject(
      method = {"setBlockState"},
      at = {@At("RETURN")},
      require = 1
   )
   private void bustling$trackSpawnerReplacement(BlockPos var1, BlockState var2, boolean var3, CallbackInfoReturnable<BlockState> var4) {
      BlockState var5 = (BlockState)var4.getReturnValue();
      Level var7;
      if (var5 != null && var5 != var2 && (var7 = ((LevelChunk)(Object)this).getLevel()) instanceof ServerLevel) {
         ServerLevel var6 = (ServerLevel)var7;
         LevelNavigation.blockChanged(var6, var1);
      }

      Level var9;
      if (var5 != null && !var2.is(Blocks.SPAWNER) && var5.is(Blocks.SPAWNER) && (var9 = ((LevelChunk)(Object)this).getLevel()) instanceof ServerLevel) {
         ServerLevel var8 = (ServerLevel)var9;
         DeviceBlocks.replaced(var8, var1);
      }
   }
}
