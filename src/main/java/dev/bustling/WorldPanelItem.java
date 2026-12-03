package dev.bustling;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class WorldPanelItem extends Item {
   public WorldPanelItem(Properties var1) {
      super(var1);
   }

   public boolean canAttackBlock(BlockState var1, Level var2, BlockPos var3, Player var4) {
      return false;
   }

   public InteractionResultHolder<ItemStack> use(Level var1, Player var2, InteractionHand var3) {
      if (var1.isClientSide() && WorldHooks.openPanel != null) {
         WorldHooks.openPanel.run();
      }

      return InteractionResultHolder.success(var2.getItemInHand(var3));
   }

   public InteractionResult useOn(UseOnContext var1) {
      if (var1.getLevel().isClientSide() && WorldHooks.openPanel != null) {
         WorldHooks.openPanel.run();
      }

      return InteractionResult.SUCCESS;
   }
}
