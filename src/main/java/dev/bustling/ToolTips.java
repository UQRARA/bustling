package dev.bustling;

import net.minecraftforge.event.entity.player.ItemTooltipEvent;

public final class ToolTips {
   private static final int GREY = -6645094;
   private static final int YELLOW = -11172;
   private static final int BLUE = -10700545;

   private ToolTips() {
   }

   public static void onItemTooltip(ItemTooltipEvent var0) {
      ToolNames.addInstructions(var0);
   }
}
