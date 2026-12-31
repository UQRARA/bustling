package dev.bustling;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

public final class RangeSlider extends AbstractWidget implements Renderable {
   private final double max;
   private final double step;
   private final double minGap;
   private final DoubleSupplier getA;
   private final DoubleSupplier getB;
   private final DoubleConsumer setA;
   private final DoubleConsumer setB;
   private static final int HANDLE_W = 7;
   private static final int HANDLE_H = 11;

   public RangeSlider(
      int var1,
      int var2,
      int var3,
      int var4,
      double var5,
      double var7,
      double var9,
      DoubleSupplier var11,
      DoubleSupplier var12,
      DoubleConsumer var13,
      DoubleConsumer var14
   ) {
      super(var1, var2, var3, var4, Component.empty());
      this.max = var5;
      this.step = Math.max(0.01, var7);
      this.minGap = var9;
      this.getA = var11;
      this.getB = var12;
      this.setA = var13;
      this.setB = var14;
   }

   private int trackX() {
      return this.getX() + 7;
   }

   private int trackW() {
      return Math.max(1, this.getWidth() - 14);
   }

   private int posOf(double var1) {
      return this.trackX() + (int)Math.round(Mth.clamp(var1 / this.max, 0.0, 1.0) * this.trackW());
   }

   private double valueAt(double var1) {
      double var3 = (var1 - this.trackX()) / this.trackW();
      double var5 = Mth.clamp(var3, 0.0, 1.0) * this.max;
      return Math.round(var5 / this.step) * this.step;
   }

   private boolean nearA(double var1) {
      return Math.abs(var1 - this.posOf(this.getA.getAsDouble())) <= Math.abs(var1 - this.posOf(this.getB.getAsDouble()));
   }

   protected void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      int var5 = this.getY() + this.getHeight() / 2;
      int var6 = this.trackX();
      int var7 = this.trackX() + this.trackW();
      var1.fill(var6, var5 - 1, var7, var5 + 1, -12566464);
      double var8 = Mth.clamp(this.getA.getAsDouble(), 0.0, this.max);
      double var10 = Mth.clamp(this.getB.getAsDouble(), 0.0, this.max);
      int var12 = this.posOf(var8);
      int var13 = this.posOf(var10);
      var1.fill(Math.min(var12, var13), var5 - 2, Math.max(var12, var13), var5 + 2, -8408321);

      for (int var14 = 0; var14 <= 3; var14++) {
         int var15 = var6 + this.trackW() * var14 / 3;
         var1.fill(var15, var5 + 3, var15 + 1, var5 + 6, -8355712);
      }

      var1.fill(var12 - 3, this.getY() + 2, var12 + 3, this.getY() + 2 + 11, -1513240);
      var1.fill(var13 - 3, this.getY() + 2, var13 + 3, this.getY() + 2 + 11, -4663041);
      var1.drawString(Minecraft.getInstance().font, "A " + fmt(var8), var12 - 10, this.getY() - 8, -11172, false);
      var1.drawString(Minecraft.getInstance().font, "B " + fmt(var10), var13 - 10, this.getY() + this.getHeight() - 1, -6297345, false);
   }

   private static String fmt(double var0) {
      return var0 == Math.floor(var0) ? String.valueOf((int)var0) : String.format("%.1f", var0);
   }

   public boolean mouseClicked(double var1, double var3, int var5) {
      if (!this.isMouseOver(var1, var3)) {
         return false;
      } else {
         double var6 = this.getA.getAsDouble();
         double var8 = this.getB.getAsDouble();
         double var10 = this.valueAt(var1);
         if (this.nearA(var1)) {
            this.setA.accept(Mth.clamp(var10, 0.0, var8 - this.minGap));
         } else {
            this.setB.accept(Mth.clamp(var10, var6 + this.minGap, this.max));
         }

         return true;
      }
   }

   public boolean mouseDragged(double var1, double var3, int var5, double var6, double var8) {
      return !this.isMouseOver(var1, var3) ? false : this.mouseClicked(var1, var3, var5);
   }

   public boolean mouseScrolled(double var1, double var3, double var5, double var7) {
      if (!this.isMouseOver(var1, var3)) {
         return false;
      } else {
         double var9 = Math.signum(var7) * this.step * (Screen.hasShiftDown() ? 5 : 1);
         double var11 = this.getA.getAsDouble();
         double var13 = this.getB.getAsDouble();
         if (this.nearA(var1)) {
            this.setA.accept(Mth.clamp(var11 + var9, 0.0, var13 - this.minGap));
         } else {
            this.setB.accept(Mth.clamp(var13 + var9, var11 + this.minGap, this.max));
         }

         return true;
      }
   }

   protected void updateWidgetNarration(NarrationElementOutput var1) {
   }
}
