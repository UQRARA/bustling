package dev.bustling;

import net.minecraft.client.Minecraft;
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
      this.setMessage(Component.literal(var1));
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
      switch (this.style) {
         case TAB:
            UiKit.tab(var1, this.getX(), this.getY(), this.width, this.height, this.selected, this.isHoveredOrFocused(), this.accent, var6, var5);
            break;
         case ROW:
            UiKit.fillA(var1, this.getX() - 2, this.getY(), this.width + 4, this.height, UiTheme.card, 46);
            UiKit.fillA(var1, this.getX() - 2, this.getY(), this.width + 4, 1, UiTheme.bevel, 46);
            UiKit.fillA(var1, this.getX() - 2, this.getY() + this.height - 1, this.width + 4, 1, UiTheme.shade, 110);
            if (this.active && this.isHoveredOrFocused()) {
               UiKit.fillA(var1, this.getX() - 2, this.getY(), this.width + 4, this.height, UiTheme.hover, 62);
            }

            if (this.active && this.selected) {
               UiKit.fillA(var1, this.getX() - 2, this.getY(), 2, this.height, this.accent, 200);
               UiKit.fillA(var1, this.getX() - 2, this.getY(), this.width + 4, this.height, this.accent, 16);
            }

            if (!this.active) {
               UiKit.lock(var1, this.getX() + 5, this.getY() + (this.height - 6) / 2, UiTheme.dim);
            } else if (var6 >= 0) {
               UiKit.icon(
                  var1, var6, this.getX() + 2, this.getY() + (this.height - 12) / 2, !this.active ? UiTheme.dim : (this.selected ? this.accent : UiTheme.muted)
               );
            }

            if (!var5.isEmpty()) {
               int var9 = this.width - 18 - (this.showLed ? 12 : 3);
               var5 = UiKit.ellipsis(Minecraft.getInstance().font, var5, var9);
               UiKit.text(var1, var5, this.getX() + 18, this.getY() + (this.height - 8) / 2, this.active ? UiTheme.muted : UiTheme.dim);
            }

            if (this.showLed && this.active) {
               UiKit.led(var1, this.getX() + this.width - 10, this.getY() + (this.height - 6) / 2, this.selected, this.accent);
            }
            break;
         default:
            UiKit.BtnState var7;
            if (!this.active) {
               var7 = UiKit.BtnState.DISABLED;
            } else if (this.selected) {
               var7 = UiKit.BtnState.ACTIVE;
            } else if (this.isHoveredOrFocused()) {
               var7 = UiKit.BtnState.HOVER;
            } else {
               var7 = UiKit.BtnState.NORMAL;
            }

            UiKit.button(var1, this.getX(), this.getY(), this.width, this.height, var7, this.accent, var6, var5, this.iconOnly);
            if (this.showLed && this.active) {
               UiKit.led(var1, this.getX() + this.width - 10, this.getY() + (this.height - 6) / 2, this.selected, this.accent);
            }
      }

      if (!this.active) {
         UiKit.fillA(var1, this.getX() + 1, this.getY() + 1, this.width - 2, this.height - 2, UiTheme.shade, 85);
         if (this.style == UiButton.Style.TAB) {
            UiKit.lock(var1, this.getX() + this.width - 10, this.getY() + (this.height - 6) / 2, UiTheme.dim);
         }
      }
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
      Component var2 = this.getMessage();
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
      ROW;
   }
}
