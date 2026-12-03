package dev.bustling;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.phys.BlockHitResult;

public final class DiffuserBlock extends Block {
   public DiffuserBlock(Properties var1) {
      super(var1);
   }

   private static String key(Level var0, BlockPos var1) {
      return DiffuserData.key(var0.dimension().location().toString(), var1.getX(), var1.getY(), var1.getZ());
   }

   public void onPlace(BlockState var1, Level var2, BlockPos var3, BlockState var4, boolean var5) {
      super.onPlace(var1, var2, var3, var4, var5);
      if (var2 instanceof ServerLevel && !var4.is(this)) {
         ServerCrowdStore.placeDiffuser(var2.dimension().location().toString(), var3.getX(), var3.getY(), var3.getZ());
      }
   }

   public void onRemove(BlockState var1, Level var2, BlockPos var3, BlockState var4, boolean var5) {
      if (var2 instanceof ServerLevel && !var4.is(this)) {
         ServerCrowdStore.removeDiffuser(key(var2, var3));
      }

      super.onRemove(var1, var2, var3, var4, var5);
   }

   protected InteractionResult useWithoutItem(BlockState var1, Level var2, BlockPos var3, Player var4, BlockHitResult var5) {
      if (var2.isClientSide() && WorldHooks.openDiffuser != null) {
         WorldHooks.openDiffuser.accept(key(var2, var3));
      }

      return InteractionResult.SUCCESS;
   }
}
