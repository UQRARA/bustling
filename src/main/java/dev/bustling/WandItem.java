package dev.bustling;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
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

public class WandItem extends Item {
   public static final double REACH = 70.0;

   public WandItem(Properties var1) {
      super(var1);
   }

   public Component getHighlightTip(ItemStack var1, Component var2) {
      if (ToolHooks.wandTip != null) {
         return Component.literal(ToolHooks.wandTip.get());
      } else {
         return Component.literal("模式：" + switch (ToolConfig.mode) {
            case AREA -> "区域";
            case PATH -> "路径";
            case DELETE -> "删除";
            default -> throw new IllegalStateException();
         });
      }
   }

   public boolean canAttackBlock(BlockState var1, Level var2, BlockPos var3, Player var4) {
      return false;
   }

   public InteractionResultHolder<ItemStack> use(Level var1, Player var2, InteractionHand var3) {
      if (var1.isClientSide() && ToolHooks.openWandPanel != null) {
         ToolHooks.openWandPanel.run();
      }

      return InteractionResultHolder.success(var2.getItemInHand(var3));
   }

   public InteractionResult useOn(UseOnContext var1) {
      if (var1.getLevel().isClientSide() && ToolHooks.openWandPanel != null) {
         ToolHooks.openWandPanel.run();
      }

      return InteractionResult.SUCCESS;
   }
}
