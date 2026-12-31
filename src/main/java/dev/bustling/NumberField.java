package dev.bustling;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class NumberField extends AbstractWidget {
   public static final int LABEL_W = 46;
   private final String label;
   private final double min;
   private final double max;
   private final double step;
   private final DoubleSupplier getter;
   private final DoubleConsumer setter;
   private final int decimals;
   private boolean editing;
   private String buffer = "";

   public NumberField(
      int var1, int var2, int var3, int var4, String var5, double var6, double var8, double var10, DoubleSupplier var12, DoubleConsumer var13, int var14
   ) {
      super(var1, var2, var3, var4, Component.literal(var5));
      this.label = var5;
      this.min = var6;
      this.max = var8;
      this.step = var10;
      this.getter = var12;
      this.setter = var13;
      this.decimals = var14;
   }

   protected void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      boolean var5 = this.isHovered() || this.editing;
      int var6 = var5 ? -12829636 : -14277082;
      var1.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, var6);
      int var7 = this.editing ? -1 : (var5 ? -11172 : -7697782);
      var1.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + 1, var7);
      var1.fill(this.getX(), this.getY() + this.height - 1, this.getX() + this.width, this.getY() + this.height, var7);
      var1.fill(this.getX(), this.getY(), this.getX() + 1, this.getY() + this.height, var7);
      var1.fill(this.getX() + this.width - 1, this.getY(), this.getX() + this.width, this.getY() + this.height, var7);
      Font var8 = Minecraft.getInstance().font;
      if (!this.label.isEmpty()) {
         int var9 = var8.width(this.label);
         var1.drawString(var8, this.label, this.getX() - var9 - 4, this.getY() + (this.height - 8) / 2, 14540253, false);
      }

      String var11 = this.editing ? this.buffer + "_" : this.text();
      int var10 = var8.width(var11);
      var1.drawString(var8, var11, this.getX() + this.width - var10 - 4, this.getY() + (this.height - 8) / 2, this.editing ? -1 : (var5 ? -8054 : -1), false);
   }

   private String text() {
      double var1 = this.getter.getAsDouble();
      return this.decimals <= 0 ? String.valueOf((int)Math.round(var1)) : String.format("%." + this.decimals + "f", var1);
   }

   public boolean mouseClicked(double var1, double var3, int var5) {
      if (this.active && this.visible && this.isMouseOver(var1, var3)) {
         this.editing = true;
         this.buffer = this.text();
         this.setFocused(true);
         Screen var6 = Minecraft.getInstance().screen;
         if (var6 != null) {
            var6.setFocused(this);
         }

         return true;
      } else {
         return false;
      }
   }

   public boolean keyPressed(int var1, int var2, int var3) {
      if (!this.editing) {
         return false;
      } else if (var1 == 257 || var1 == 335) {
         this.commit();
         return true;
      } else if (var1 == 259) {
         if (!this.buffer.isEmpty()) {
            this.buffer = this.buffer.substring(0, this.buffer.length() - 1);
         }

         return true;
      } else if (var1 == 45) {
         this.buffer = this.buffer.startsWith("-") ? this.buffer.substring(1) : "-" + this.buffer;
         return true;
      } else {
         return false;
      }
   }

   public boolean charTyped(char var1, int var2) {
      if (!this.editing) {
         return false;
      } else if (!Character.isDigit(var1) && var1 != '.') {
         return false;
      } else {
         if (this.buffer.length() < 8) {
            this.buffer = this.buffer + var1;
         }

         return true;
      }
   }

   public void setFocused(boolean var1) {
      if (!var1 && this.editing) {
         this.commit();
      }

      super.setFocused(var1);
   }

   private void commit() {
      this.editing = false;

      try {
         double var1 = Double.parseDouble(this.buffer);
         this.setter.accept(Math.max(this.min, Math.min(this.max, var1)));
      } catch (Exception var3) {
      }
   }

   public boolean mouseScrolled(double var1, double var3, double var5, double var7) {
      if (this.active && this.visible) {
         double var9 = Math.signum(var7);
         if (var9 == 0.0) {
            return false;
         } else {
            double var11 = Screen.hasShiftDown() ? 10.0 : 1.0;
            double var13 = this.getter.getAsDouble() + var9 * this.step * var11;
            this.setter.accept(Math.max(this.min, Math.min(this.max, var13)));
            return true;
         }
      } else {
         return false;
      }
   }

   protected void updateWidgetNarration(NarrationElementOutput var1) {
      var1.add(NarratedElementType.TITLE, Component.literal(this.label + " " + this.text()));
   }
}
