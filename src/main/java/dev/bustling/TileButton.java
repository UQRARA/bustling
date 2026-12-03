package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

public class TileButton extends AbstractWidget {
   private final Runnable onPress;
   private boolean selected;

   public TileButton(int var1, int var2, int var3, int var4, Component var5, boolean var6, Runnable var7) {
      super(var1, var2, var3, var4, var5);
      this.selected = var6;
      this.onPress = var7;
   }

   public TileButton setSelected(boolean var1) {
      this.selected = var1;
      return this;
   }

   public boolean isSelected() {
      return this.selected;
   }

   protected void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      int var5;
      if (!this.active) {
         var5 = -14013910;
      } else if (this.selected) {
         var5 = -13661636;
      } else if (this.isHovered()) {
         var5 = -11776948;
      } else {
         var5 = -13421773;
      }

      int var6 = this.getX();
      int var7 = this.getY();
      int var8 = this.width;
      int var9 = this.height;
      var1.fill(var6, var7, var6 + var8, var7 + var9, var5);
      int var10 = this.selected ? -8591222 : -9803158;
      var1.fill(var6, var7, var6 + var8, var7 + 1, var10);
      var1.fill(var6, var7 + var9 - 1, var6 + var8, var7 + var9, var10);
      var1.fill(var6, var7, var6 + 1, var7 + var9, var10);
      var1.fill(var6 + var8 - 1, var7, var6 + var8, var7 + var9, var10);
      Font var11 = Minecraft.getInstance().font;
      int var12 = var11.width(this.getMessage());
      int var13 = this.active ? -1 : -8355712;
      var1.drawString(var11, this.getMessage(), var6 + (var8 - var12) / 2, var7 + (var9 - 8) / 2, var13, false);
   }

   public void onClick(double var1, double var3) {
      if (this.active) {
         this.onPress.run();
      }
   }

   protected void updateWidgetNarration(NarrationElementOutput var1) {
      var1.add(NarratedElementType.TITLE, this.getMessage());
   }
}
