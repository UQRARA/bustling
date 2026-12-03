package dev.bustling;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.level.Level;

public class CopyToolItem extends Item {
   public CopyToolItem(Properties var1) {
      super(var1);
   }

   public Component getHighlightTip(ItemStack var1, Component var2) {
      return ToolHooks.copyTip != null ? Component.literal(ToolHooks.copyTip.get()) : Component.literal("复制工具");
   }

   public InteractionResultHolder<ItemStack> use(Level var1, Player var2, InteractionHand var3) {
      if (var1.isClientSide() && ToolHooks.paste != null) {
         ToolHooks.paste.run();
      }

      return InteractionResultHolder.success(var2.getItemInHand(var3));
   }
}
