package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;

public final class UiScrollArea {
   private UiRect viewport = UiRect.EMPTY;
   private int contentHeight;
   private int scroll;
   private int step = 14;

   public UiScrollArea() {
   }

   public UiScrollArea(int var1) {
      this.step = Math.max(1, var1);
   }

   public void configure(UiRect var1, int var2) {
      this.viewport = var1 == null ? UiRect.EMPTY : var1;
      this.contentHeight = Math.max(0, var2);
      this.clamp();
   }

   public void setStep(int var1) {
      this.step = Math.max(1, var1);
   }

   public UiRect viewport() {
      return this.viewport;
   }

   public int contentHeight() {
      return this.contentHeight;
   }

   public int scroll() {
      return this.scroll;
   }

   public int maxScroll() {
      return Math.max(0, this.contentHeight - this.viewport.h());
   }

   public boolean scrollable() {
      return this.maxScroll() > 0;
   }

   public void clamp() {
      this.scroll = Compat1201.clamp((long)this.scroll, 0, this.maxScroll());
   }

   public void reset() {
      this.scroll = 0;
   }

   public void setScroll(int var1) {
      this.scroll = Compat1201.clamp((long)var1, 0, this.maxScroll());
   }

   public UiRect contentRect() {
      return !this.scrollable() ? this.viewport : this.viewport.trimRight(3, 3);
   }

   public boolean mouseScrolled(double var1, double var3, double var5) {
      if (this.scrollable() && var5 != 0.0 && this.viewport.contains(var1, var3)) {
         int var7 = Compat1201.clamp((long)(this.scroll - (int)Math.round(Math.signum(var5) * this.step)), 0, this.maxScroll());
         if (var7 == this.scroll) {
            return false;
         } else {
            this.scroll = var7;
            return true;
         }
      } else {
         return false;
      }
   }

   public void drawChrome(GuiGraphics var1, int var2) {
      if (this.scrollable() && !this.viewport.isEmpty()) {
         if (this.scroll > 0) {
            UiKit.fillA(var1, this.viewport.x(), this.viewport.y(), this.viewport.w() - 3 - 1, 2, UiTheme.shade, 140);
            UiKit.fillA(var1, this.viewport.x(), this.viewport.y() + 2, this.viewport.w() - 3 - 1, 1, UiTheme.shade, 65);
         }

         if (this.scroll < this.maxScroll()) {
            UiKit.fillA(var1, this.viewport.x(), this.viewport.bottom() - 2, this.viewport.w() - 3 - 1, 2, UiTheme.shade, 140);
            UiKit.fillA(var1, this.viewport.x(), this.viewport.bottom() - 3, this.viewport.w() - 3 - 1, 1, UiTheme.shade, 65);
         }

         int var3 = this.viewport.right() - 3;
         int var4 = this.viewport.y() + 1;
         int var5 = Math.max(1, this.viewport.h() - 2);
         UiKit.fillA(var1, var3, var4, 3, var5, UiTheme.shade, 175);
         int var6 = Math.min(var5, Math.max(10, var5 * this.viewport.h() / Math.max(1, this.contentHeight)));
         int var7 = var4 + (int)((long)(var5 - var6) * this.scroll / Math.max(1, this.maxScroll()));
         UiKit.fillA(var1, var3, var7, 3, var6, var2, 210);
         UiKit.fillA(var1, var3, var7, 3, 1, UiTheme.bevel, 140);
      }
   }
}
