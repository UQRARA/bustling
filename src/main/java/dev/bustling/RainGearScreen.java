package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

final class RainGearScreen extends UiScreen {
   private static final int VALUE_W = 62;
   private static final int SUFFIX_W = 10;
   private final Screen parent;
   private final UiScrollArea scrollArea = new UiScrollArea(16);
   private final List<RainGearScreen.ScrollEntry> scrollWidgets = new ArrayList<>();
   private RainGearItem selected;
   private UiRect chanceCard = UiRect.EMPTY;
   private UiRect ruleRect = UiRect.EMPTY;
   private UiRect listRect = UiRect.EMPTY;
   private UiRect paletteBaseRect = UiRect.EMPTY;

   RainGearScreen(Screen var1) {
      super(Texts.tr("rain_gear.title"));
      this.parent = var1;
   }

   @Override
   protected Screen parentScreen() {
      return this.parent;
   }

   @Override
   protected boolean hasSettingsShortcut() {
      return false;
   }

   @Override
   protected boolean showReset() {
      return false;
   }

   @Override
   protected int nominalWidth() {
      return 252;
   }

   @Override
   protected int nominalHeight() {
      return Math.min(208, 92 + 22 * RainGearItem.values().length + (this.selected == null ? 0 : 66));
   }

   @Override
   protected int accentColor() {
      return 8828630;
   }

   @Override
   protected int titleIcon() {
      return 44;
   }

   @Override
   protected void buildWidgets() {
      this.scrollWidgets.clear();
      this.paletteBaseRect = UiRect.EMPTY;
      UiRect var1 = this.bodyRect;
      this.chanceCard = var1.topSlice(24);
      var1 = var1.trimTop(24, 4);
      this.ruleRect = var1.topSlice(2);
      this.listRect = var1.trimTop(2, 4);
      UiRect var2 = this.chanceCard.inset(6, 3);
      int var3 = Math.min(17, Math.max(12, var2.h()));
      int var4 = var2.y() + (var2.h() - var3) / 2;
      this.addRenderableWidget(new UiValue(var2.right() - 10 - 62, var4, 62, var3, 0.0, 100.0, 5.0, () -> UmbrellaStyle.percent, var0 -> {
         UmbrellaStyle.percent = (int)var0;
         WorldSystem.save();
      }, 0, true));
      int var5 = this.computeListHeight();
      this.scrollArea.configure(this.listRect, var5);
      UiRect var6 = this.scrollArea.contentRect();
      int var7 = var6.y();

      RainGearItem[] var11;
      for (RainGearItem var8 : var11 = RainGearItem.values()) {
         UiButton var12 = new UiButton(var6.x(), var7, var6.w(), 18, var8.nameText(), this.selected == var8 ? 22 : 23, UiButton.Style.ROW, () -> {
            this.selected = this.selected == var8 ? null : var8;
            this.rebuildWidgets();
         }).accent(this.accent).setSelected(this.selected == var8);
         this.addScrollWidget(var12, var7, -1);
         var7 += 21;
         if (this.selected == var8) {
            int var13 = UmbrellaStyle.Color.values().length;
            int var14 = (var13 + 1) / 2;
            int var15 = var14 * 18 + Math.max(0, var14 - 1) * 3 + 8;
            this.paletteBaseRect = UiRect.of(var6.x() + 4, var7, Math.max(0, var6.w() - 4), var15);
            UiRect var16 = this.paletteBaseRect.inset(5, 4);
            UiRect[] var17 = var16.columns(2, 4);

            UmbrellaStyle.Color[] var21;
            for (UmbrellaStyle.Color var18 : var21 = UmbrellaStyle.Color.values()) {
               int var22 = var18.ordinal() % 2;
               int var23 = var18.ordinal() / 2;
               int var24 = var16.y() + var23 * 21;
               UiButton var25 = new UiButton(
                     var17[var22].x(), var24, var17[var22].w(), 18, Texts.tr("umbrella." + var18.key()), -1, UiButton.Style.BUTTON, false, true, () -> {
                        if (!UmbrellaStyle.colors.remove(var18)) {
                           UmbrellaStyle.colors.add(var18);
                        }

                        WorldSystem.save();
                        this.rebuildWidgets();
                     }
                  )
                  .accent(var18.rgb)
                  .setSelected(UmbrellaStyle.colors.contains(var18));
               this.addScrollWidget(var25, var24, var18.rgb);
            }

            var7 += var15 + 4;
         }
      }

      this.syncScrollPositions();
   }

   private int computeListHeight() {
      int var1 = 0;

      RainGearItem[] var5;
      for (RainGearItem var2 : var5 = RainGearItem.values()) {
         var1 += 21;
         if (this.selected == var2) {
            int var6 = (UmbrellaStyle.Color.values().length + 1) / 2;
            var1 += var6 * 18 + Math.max(0, var6 - 1) * 3 + 12;
         }
      }

      return Math.max(0, var1 - 3);
   }

   private void addScrollWidget(AbstractWidget var1, int var2, int var3) {
      this.addRenderableWidget(var1);
      this.scrollWidgets.add(new RainGearScreen.ScrollEntry(var1, var2, var3));
   }

   private void syncScrollPositions() {
      int var1 = this.scrollArea.scroll();

      for (RainGearScreen.ScrollEntry var2 : this.scrollWidgets) {
         int var4 = var2.baseY() - var1;
         var2.widget().setY(var4);
         var2.widget().visible = var4 >= this.listRect.y() && var4 + var2.widget().getHeight() <= this.listRect.bottom();
      }
   }

   public boolean mouseScrolled(double var1, double var3, double var7) {
      if (this.scrollArea.mouseScrolled(var1, var3, var7)) {
         this.syncScrollPositions();
         return true;
      } else {
         return super.mouseScrolled(var1, var3, var7);
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      for (RainGearScreen.ScrollEntry var5 : this.scrollWidgets) {
         AbstractWidget var8;
         if (var5.customAccent() >= 0 && (var8 = var5.widget()) instanceof UiButton) {
            UiButton var7 = (UiButton)var8;
            var7.accent(var5.customAccent());
         }
      }

      UiKit.sectionCard(var1, this.chanceCard, this.accent);
      UiRect var16 = this.chanceCard.inset(6, 3);
      UiKit.labeledRow(var1, this.font, var16, 74, 4, -1, Texts.tr("umbrella.chance"), this.accent, UiTheme.text);
      UiKit.textRight(var1, "%", var16.right(), var16.y() + (var16.h() - 8) / 2, UiTheme.muted);
      UiKit.rule(var1, this.ruleRect.x(), this.ruleRect.y(), this.ruleRect.w());
      if (!this.paletteBaseRect.isEmpty()) {
         UiRect var17 = this.paletteBaseRect.translate(0, -this.scrollArea.scroll());
         try (UiScissor.Scope var9 = UiScissor.push(var1, this.scrollArea.contentRect())) {
            UiKit.sectionCard(var1, var17, this.accent);
         }
      }

      this.scrollArea.drawChrome(var1, this.accent);
   }

   private record ScrollEntry(AbstractWidget widget, int baseY, int customAccent) {
   }
}
