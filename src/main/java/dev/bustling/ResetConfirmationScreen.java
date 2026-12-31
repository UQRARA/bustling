package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class ResetConfirmationScreen extends UiScreen {
   private final UiScreen owner;
   private final Runnable confirmed;

   ResetConfirmationScreen(UiScreen var1, String var2, Runnable var3) {
      super(Texts.tr("common.ask", var2));
      this.owner = var1;
      this.confirmed = var3;
   }

   boolean isForWorldSettings() {
      return this.owner instanceof WorldScreen;
   }

   @Override
   protected int nominalWidth() {
      return 220;
   }

   @Override
   protected int nominalHeight() {
      return 60;
   }

   @Override
   protected int accentColor() {
      return this.owner.accentColor();
   }

   @Override
   protected int titleIcon() {
      return 17;
   }

   @Override
   protected Screen parentScreen() {
      return this.owner;
   }

   @Override
   protected boolean showHeaderBack() {
      return false;
   }

   @Override
   protected boolean showReset() {
      return false;
   }

   @Override
   protected boolean hasSettingsShortcut() {
      return false;
   }

   @Override
   protected void buildWidgets() {
      int var1 = Math.min(this.bodyRect.w(), 162);
      UiRect var2 = this.bodyRect.center(var1, 18);
      UiRect[] var3 = var2.columns(2, 6);
      this.addRenderableWidget(
         new UiButton(var3[0].x(), var3[0].y(), var3[0].w(), var3[0].h(), Texts.tr("common.confirm"), 28, UiButton.Style.BUTTON, this::confirm)
            .accent(this.accent)
      );
      this.addRenderableWidget(
         new UiButton(var3[1].x(), var3[1].y(), var3[1].w(), var3[1].h(), Texts.tr("common.cancel"), 29, UiButton.Style.BUTTON, this::onClose)
            .accent(this.accent)
      );
   }

   private void confirm() {
      this.minecraft.setScreen(this.owner);
      this.confirmed.run();
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
   }
}
