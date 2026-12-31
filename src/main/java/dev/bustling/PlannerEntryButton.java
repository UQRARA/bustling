package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class PlannerEntryButton extends AbstractWidget {
   private static final ResourceLocation ICON = Compat1201.rl("bustling", "textures/gui/map_planner.png");
   private final Runnable action;

   PlannerEntryButton(int var1, int var2, int var3, Runnable var4) {
      super(var1, var2, var3, var3, Component.literal(Texts.tr("planner.title")));
      this.action = var4;
      this.setTooltip(Tooltip.create(this.getMessage()));
   }

   public void onClick(double var1, double var3) {
      this.action.run();
   }

   public boolean keyPressed(int var1, int var2, int var3) {
      if (this.active && this.visible && CommonInputs.selected(var1)) {
         this.playDownSound(Minecraft.getInstance().getSoundManager());
         this.action.run();
         return true;
      } else {
         return false;
      }
   }

   protected void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      PanelSkin.mapButton(var1, this);
   }

   protected void updateWidgetNarration(NarrationElementOutput var1) {
      this.defaultButtonNarrationText(var1);
   }
}
