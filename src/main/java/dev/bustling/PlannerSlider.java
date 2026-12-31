package dev.bustling;

import java.util.function.DoubleConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class PlannerSlider extends AbstractSliderButton {
   private final DoubleConsumer change;
   private String tooltip;

   PlannerSlider(int var1, int var2, int var3, DoubleConsumer var4) {
      super(var1, var2, var3, 14, Component.empty(), 0.0);
      this.change = var4;
   }

   void sync(double var1, String var3, boolean var4) {
      this.value = Compat1201.clamp(var1, 0.0, 1.0);
      if (!this.getMessage().getString().equals(var3)) {
         this.setMessage(Component.literal(var3));
      }

      this.active = var4;
   }

   void details(String var1) {
      String var2 = this.getMessage().getString() + "\n" + var1;
      if (!var2.equals(this.tooltip)) {
         this.tooltip = var2;
         this.setTooltip(Tooltip.create(Component.literal(var2)));
      }
   }

   protected void updateMessage() {
   }

   protected void applyValue() {
      this.change.accept(this.value);
   }

   public void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      HudSkin.slider(var1, this, this.value);
   }
}
