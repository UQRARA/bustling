package dev.bustling;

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

public class EditToolItem extends Item {
   public EditToolItem(Properties var1) {
      super(var1);
   }

   public Component getHighlightTip(ItemStack var1, Component var2) {
      return ToolHooks.editTip != null ? Component.literal(ToolHooks.editTip.get()) : Component.literal("对象编辑器");
   }

   public InteractionResultHolder<ItemStack> use(Level var1, Player var2, InteractionHand var3) {
      if (var1.isClientSide() && ToolHooks.openEditPanel != null) {
         ToolHooks.openEditPanel.run();
      }

      return InteractionResultHolder.success(var2.getItemInHand(var3));
   }

   public InteractionResult useOn(UseOnContext var1) {
      if (var1.getLevel().isClientSide() && ToolHooks.openEditPanel != null) {
         ToolHooks.openEditPanel.run();
      }

      return InteractionResult.SUCCESS;
   }
}
