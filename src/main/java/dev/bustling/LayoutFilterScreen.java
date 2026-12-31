package dev.bustling;

import java.util.EnumMap;
import java.util.Map.Entry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class LayoutFilterScreen extends UiScreen {
   private final Screen parent;
   private final EnumMap<LayoutFilter.Kind, UiButton> buttons = new EnumMap<>(LayoutFilter.Kind.class);
   private UiRect hintRect = UiRect.EMPTY;
   private UiRect cardRect = UiRect.EMPTY;

   LayoutFilterScreen(Screen var1) {
      super(Texts.tr("filter.title"));
      this.parent = var1;
   }

   @Override
   protected Screen parentScreen() {
      return this.parent;
   }

   @Override
   protected int accentColor() {
      return 8828630;
   }

   @Override
   protected int titleIcon() {
      return 43;
   }

   @Override
   protected boolean hasSettingsShortcut() {
      return false;
   }

   @Override
   protected void resetDefaults() {
      LayoutFilter.reset();
      WorldSystem.save();
   }

   @Override
   protected void buildWidgets() {
      this.buttons.clear();
      UiRect var1 = this.bodyRect;
      if (var1.h() >= 116) {
         this.hintRect = var1.topSlice(13);
         var1 = var1.trimTop(13, 4);
      } else {
         this.hintRect = UiRect.EMPTY;
      }

      this.cardRect = var1;
      LayoutFilter.Kind[] var2 = LayoutFilter.Kind.values();
      UiRect var3 = this.cardRect.inset(6, 6);
      int var4 = var3.h() >= 96 ? 6 : 4;
      int var5 = Compat1201.clamp((long)((var3.h() - var4 * (var2.length - 1)) / var2.length), 13, 20);
      int var6 = var5 * var2.length + var4 * (var2.length - 1);
      UiRect[] var7 = var3.center(var3.w(), var6).rows(var2.length, var4);

      for (LayoutFilter.Kind var8 : var2) {
         UiRect var12 = var7[var8.ordinal()];
         UiButton var13 = new UiButton(
               var12.x(), var12.y(), var12.w(), var12.h(), Texts.tr(var8.label), var8.icon, UiButton.Style.ROW, false, true, () -> LayoutFilter.toggle(var8)
            )
            .accent(this.accent);
         this.buttons.put(var8, (UiButton)this.addRenderableWidget(var13));
      }
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      int var5 = 0;

      for (Entry var6 : this.buttons.entrySet()) {
         boolean var8 = LayoutFilter.shows((LayoutFilter.Kind)var6.getKey());
         ((UiButton)var6.getValue()).setSelected(var8);
         if (var8) {
            var5++;
         }
      }

      if (!this.hintRect.isEmpty()) {
         int var9 = UiKit.badge(var1, this.font, this.hintRect.right(), this.hintRect.y() + 1, var5 + "/" + LayoutFilter.Kind.values().length, this.accent);
         int var10 = Math.max(0, this.hintRect.w() - var9 - 6);
         UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("filter.detail"), var10), this.hintRect.x(), this.hintRect.y() + 2, UiTheme.muted);
      }

      UiKit.sectionCard(var1, this.cardRect, this.accent);
   }
}
