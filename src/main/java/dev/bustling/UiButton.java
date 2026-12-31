package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

public class UiButton extends AbstractWidget {
   private final UiButton.Style style;
   private final int initialIcon;
   private final boolean iconOnly;
   private final boolean showLed;
   private final UiButton.Press onPress;
   private boolean selected;
   private int accent;
   private String tooltip;
   private String disabledTip;
   private int mutableIcon;

   public UiButton(int var1, int var2, int var3, int var4, String var5, int var6, UiButton.Style var7, UiButton.Press var8) {
      this(var1, var2, var3, var4, var5, var6, var7, false, false, var8);
   }

   public UiButton(int var1, int var2, int var3, int var4, String var5, int var6, UiButton.Style var7, boolean var8, boolean var9, UiButton.Press var10) {
      super(var1, var2, var3, var4, Component.literal(var5 == null ? "" : var5));
      this.style = var7;
      this.initialIcon = var6;
      this.mutableIcon = var6;
      this.iconOnly = var8;
      this.showLed = var9;
      this.onPress = var10;
      this.accent = UiTheme.area;
   }

   public UiButton accent(int var1) {
      this.accent = var1;
      return this;
   }

   public UiButton tip(String var1) {
      this.tooltip = var1;
      return this;
   }

   public String tip() {
      return !this.active && this.disabledTip != null ? this.disabledTip : this.tooltip;
   }

   public UiButton lock(boolean var1, String var2) {
      this.active = !var1;
      this.disabledTip = var1 ? var2 : null;
      return this;
   }

   public boolean isSelected() {
      return this.selected;
   }

   public UiButton setSelected(boolean var1) {
      this.selected = var1;
      return this;
   }

   public void setLabel(String var1) {
      this.setMessage(Component.literal(var1 == null ? "" : var1));
   }

   public void setIcon(int var1) {
      this.mutableIcon = var1;
   }

   private int currentIcon() {
      return this.mutableIcon >= 0 ? this.mutableIcon : this.initialIcon;
   }

   protected void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      String var5 = this.getMessage().getString();
      int var6 = this.currentIcon();
      int var7 = this.getX();
      int var8 = this.getY();
      switch (this.style) {
         case BUTTON:
            UiKit.BtnState var9 = !this.active
               ? UiKit.BtnState.DISABLED
               : (this.selected ? UiKit.BtnState.ACTIVE : (this.isHoveredOrFocused() ? UiKit.BtnState.HOVER : UiKit.BtnState.NORMAL));
            int var10 = this.showLed && this.active ? 10 : 0;
            UiKit.button(var1, var7, var8, this.width, this.height, var9, this.accent, var6, var5, this.iconOnly, var10);
            if (this.showLed && this.active) {
               UiKit.led(var1, var7 + this.width - 10, var8 + (this.height - 6) / 2, this.selected, this.accent);
            }
            break;
         case TAB:
            UiKit.tab(var1, var7, var8, this.width, this.height, this.selected, this.isHoveredOrFocused(), this.accent, var6, var5, !this.active);
            break;
         case ROW:
            this.renderRow(var1, var7, var8, var5, var6);
            break;
         case THEME:
            UiStyle.toggleIcon(var1, var7, var8, this.width, this.height, this.isHoveredOrFocused());
      }

      if (!this.active) {
         PanelSkin.legacyDim(var1, var7 + 1, var8 + 1, this.width - 2, this.height - 2, UiTheme.shade, UiStyle.orbit() ? 38 : 85);
         if (this.style == UiButton.Style.TAB) {
            PanelSkin.legacyLock(var1, var7 + this.width - 10, var8 + (this.height - 6) / 2, UiTheme.dim);
         }
      }
   }

   private void renderRow(GuiGraphics var1, int var2, int var3, String var4, int var5) {
      PanelSkin.row(var1, this, var4, var5, this.showLed);
   }

   public void onClick(double var1, double var3) {
      if (this.active && this.visible && this.onPress != null) {
         this.onPress.run();
      }
   }

   public boolean keyPressed(int var1, int var2, int var3) {
      if (!this.active || !this.visible || !this.isFocused()) {
         return false;
      } else if (var1 != 257 && var1 != 335 && var1 != 32) {
         return false;
      } else {
         this.onClick(this.getX(), this.getY());
         return true;
      }
   }

   protected void updateWidgetNarration(NarrationElementOutput var1) {
      Component var2 = this.style == UiButton.Style.THEME ? UiStyle.narration() : this.getMessage();
      if (var2.getString().isEmpty() && this.tooltip != null) {
         var2 = Component.literal(this.tooltip);
      }

      var1.add(NarratedElementType.TITLE, (Component)var2);
   }

   public interface Press {
      void run();
   }

   public static enum Style {
      BUTTON,
      TAB,
      ROW,
      THEME;
   }
}
