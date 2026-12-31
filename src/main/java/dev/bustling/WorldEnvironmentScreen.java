package dev.bustling;

import java.util.EnumMap;
import java.util.Map.Entry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class WorldEnvironmentScreen extends UiScreen {
   private static final int VALUE_W = 54;
   private static final int SUFFIX_W = 10;
   private final Screen parent;
   private final EnumMap<EnvironmentPopulation.Condition, UiRect> rowRects = new EnumMap<>(EnvironmentPopulation.Condition.class);
   private UiRect timeCard = UiRect.EMPTY;
   private UiRect weatherCard = UiRect.EMPTY;
   private UiRect dividerRect = UiRect.EMPTY;

   WorldEnvironmentScreen(Screen var1) {
      super(Texts.tr("world.environment"));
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
   protected String resetTip() {
      return Texts.tr("environment.reset");
   }

   @Override
   protected void resetDefaults() {
      if (!ClientBehavior.locked()) {
         if (ClientBehavior.remote == null) {
            WorldSystem.resetEnvironmentPercentages();
         } else {
            ClientBehavior.remote.percentages.clear();
            ClientBehavior.save();
         }
      }
   }

   @Override
   protected int nominalWidth() {
      return 230;
   }

   @Override
   protected int nominalHeight() {
      return 184;
   }

   @Override
   protected int titleIcon() {
      return 39;
   }

   @Override
   protected int accentColor() {
      return 8828630;
   }

   @Override
   protected void buildWidgets() {
      this.rowRects.clear();
      UiRect var1 = this.bodyRect;
      int var2 = var1.h() >= 136 ? 4 : 2;
      byte var3 = 2;
      int var4 = Math.max(0, var1.h() - var3 - 2 * var2);
      int var5 = var4 * 4 / 7;
      int var6 = Math.max(0, var4 - var5);
      this.timeCard = var1.topSlice(var5);
      UiRect var7 = var1.trimTop(var5, var2);
      this.dividerRect = var7.topSlice(var3);
      this.weatherCard = var7.trimTop(var3, var2).topSlice(var6);
      UiRect[] var8 = this.timeCard.inset(6, 4).rows(4, 2);
      UiRect[] var9 = this.weatherCard.inset(6, 4).rows(3, 2);

      EnvironmentPopulation.Condition[] var13;
      for (EnvironmentPopulation.Condition var10 : var13 = EnvironmentPopulation.Condition.values()) {
         int var14 = var10.ordinal();
         UiRect var15 = var14 < 4 ? var8[var14] : var9[var14 - 4];
         this.rowRects.put(var10, var15);
         int var16 = Math.min(16, Math.max(11, var15.h()));
         int var17 = var15.y() + (var15.h() - var16) / 2;
         int var18 = var15.right() - 10 - 54;
         this.addRenderableWidget(
            new UiValue(
               var18,
               var17,
               54,
               var16,
               0.0,
               100.0,
               5.0,
               () -> ClientBehavior.remote == null ? WorldSystem.environmentPercent(var10) : ClientBehavior.remote.percent(var10),
               var1x -> {
                  if (!ClientBehavior.locked()) {
                     if (ClientBehavior.remote == null) {
                        WorldSystem.setEnvironmentPercent(var10, (int)var1x);
                     } else {
                        ClientBehavior.remote.percentages.put(var10, (int)var1x);
                        ClientBehavior.save();
                     }
                  }
               },
               0,
               true
            )
         );
      }
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      UiKit.sectionCard(var1, this.timeCard, this.accent);
      UiKit.rule(var1, this.dividerRect.x(), this.dividerRect.y(), this.dividerRect.w());
      UiKit.sectionCard(var1, this.weatherCard, this.accent);
      byte var5 = 66;

      for (Entry var6 : this.rowRects.entrySet()) {
         UiRect var8 = (UiRect)var6.getValue();
         UiKit.labeledRow(
            var1, this.font, var8, var5, 4, -1, Texts.tr("environment." + ((EnvironmentPopulation.Condition)var6.getKey()).key()), this.accent, UiTheme.text
         );
         UiKit.textRight(var1, "%", var8.right(), var8.y() + (var8.h() - 8) / 2, UiTheme.muted);
      }
   }
}
