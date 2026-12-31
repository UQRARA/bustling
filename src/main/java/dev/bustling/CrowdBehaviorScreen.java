package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class CrowdBehaviorScreen extends UiScreen {
   private final Screen parent;
   private UiRect cardRect = UiRect.EMPTY;

   CrowdBehaviorScreen(Screen var1) {
      super(Texts.tr("world.behavior"));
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
      return 244;
   }

   @Override
   protected int nominalHeight() {
      return 96;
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
      this.cardRect = this.bodyRect;
      UiRect var1 = this.cardRect.inset(6, 4);
      int var2 = Math.min(18, Math.max(12, (var1.h() - 4) / 2));
      UiRect var3 = var1.center(var1.w(), var2 * 2 + 4);
      UiRect[] var4 = var3.rows(2, 4);
      UiButton var5 = (UiButton)this.addRenderableWidget(
         new UiButton(
               var4[0].x(),
               var4[0].y(),
               var4[0].w(),
               var4[0].h(),
               Texts.tr("seat.title"),
               23,
               UiButton.Style.ROW,
               () -> this.minecraft.setScreen(new CrowdSeatScreen(this))
            )
            .accent(this.accent)
      );
      var5.lock(ClientBehavior.locked(), Texts.tr("world.behavior_permission"));
      this.addRenderableWidget(
         new UiButton(
               var4[1].x(),
               var4[1].y(),
               var4[1].w(),
               var4[1].h(),
               Texts.tr("rain_gear.title"),
               23,
               UiButton.Style.ROW,
               () -> this.minecraft.setScreen(new RainGearScreen(this))
            )
            .accent(this.accent)
      );
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      UiKit.sectionCard(var1, this.cardRect, this.accent);
   }
}
