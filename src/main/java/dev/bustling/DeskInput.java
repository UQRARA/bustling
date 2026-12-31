package dev.bustling;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

final class DeskInput extends EditBox {
   private boolean borderedFlag = true;
   @Override public void setBordered(boolean b) { this.borderedFlag = b; super.setBordered(b); }
   DeskInput(Font var1, int var2, int var3, int var4, int var5, Component var6) {
      super(var1, var2, var3, var4, var5, var6);
   }

   public void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      if (!this.isFocused() && !this.borderedFlag) {
         String var5 = this.getValue();
         if (!var5.isEmpty()) {
            PanelSkin.text(var1, Desk.cut(var5, this.getInnerWidth()), this.getX(), this.getY(), Desk.ink());
         }
      } else {
         if (!this.borderedFlag) {
            this.setTextColor(16776174);
         }

         super.renderWidget(var1, var2, var3, var4);
      }
   }

   public void setFocused(boolean var1) {
      boolean var2 = this.isFocused();
      super.setFocused(var1);
      if (var2 && !var1) {
         this.moveCursorToStart();
      }
   }

   public void onClick(double var1, double var3) {
      if (!this.isFocused()) {
         this.moveCursorToStart();
      }

      super.onClick(var1, var3);
   }
}
