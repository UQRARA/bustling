package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.EnumSet;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.network.chat.Component;

final class CopyFilterScreen extends UiScreen {
   private UiRect hintRect = UiRect.EMPTY;
   private UiRect leftCard = UiRect.EMPTY;
   private UiRect rightCard = UiRect.EMPTY;
   private UiRect footerRule = UiRect.EMPTY;
   private UiRect sharedHeader = UiRect.EMPTY;
   private UiRect pathHeader = UiRect.EMPTY;
   private UiRect deviceHeader = UiRect.EMPTY;

   CopyFilterScreen() {
      super(Texts.tr("copy.title"));
   }

   @Override
   protected int accentColor() {
      return 14923393;
   }

   @Override
   protected int titleIcon() {
      return 28;
   }

   @Override
   protected String backgroundMode() {
      return "copy";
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
   protected void drawModeBackground(GuiGraphics var1) {
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();

      try {
         super.drawModeBackground(var1);
      } finally {
         RenderSystem.disableBlend();
      }
   }

   @Override
   protected void buildWidgets() {
      UiRect var1 = this.bodyRect;
      this.hintRect = var1.topSlice(13);
      var1 = var1.trimTop(13, 4);
      UiRect var2 = var1.bottomSlice(16);
      var1 = var1.trimBottom(16, 4);
      this.footerRule = var1.bottomSlice(2);
      var1 = var1.trimBottom(2, 4);
      UiRect[] var3 = var1.columns(2, 6);
      this.leftCard = var3[0];
      this.rightCard = var3[1];
      UiRect var4 = this.leftCard.inset(5, 4);
      UiRect var5 = this.rightCard.inset(5, 4);
      int var6 = countScope(CrowdSettings.Scope.SHARED);
      int var7 = countScope(CrowdSettings.Scope.DEVICE);
      int var8 = Math.max(var6 + 1, var7 + 3);
      int var9 = Compat1201.clamp((long)(var4.h() / Math.max(1, var8)), 10, 16);
      this.sharedHeader = UiRect.of(var4.x(), var4.y(), var4.w(), var9);
      this.addOptions(CrowdSettings.Scope.SHARED, var4, 1, var9);
      this.pathHeader = UiRect.of(var5.x(), var5.y(), var5.w(), var9);
      this.addOption(CrowdSettings.Field.WIDTH, var5, 1, var9);
      this.deviceHeader = UiRect.of(var5.x(), var5.y() + 2 * var9, var5.w(), var9);
      this.addOptions(CrowdSettings.Scope.DEVICE, var5, 3, var9);
      UiRect[] var10 = var2.columns(3, 4);
      this.bulkButton(var10[0], "copy.all", () -> update(CrowdSettings.copyOptions()));
      this.bulkButton(var10[1], "copy.none", () -> update(EnumSet.noneOf(CrowdSettings.Field.class)));
      this.bulkButton(var10[2], "copy.invert", () -> update(WorldSystem.disabledCopyFields()));
   }

   private static int countScope(CrowdSettings.Scope var0) {
      int var1 = 0;

      for (CrowdSettings.Field var2 : CrowdSettings.copyOptions()) {
         if (var2.scope() == var0) {
            var1++;
         }
      }

      return var1;
   }

   private void addOptions(CrowdSettings.Scope var1, UiRect var2, int var3, int var4) {
      for (CrowdSettings.Field var5 : CrowdSettings.copyOptions()) {
         if (var5.scope() == var1) {
            this.addOption(var5, var2, var3++, var4);
         }
      }
   }

   private void addOption(CrowdSettings.Field var1, UiRect var2, int var3, int var4) {
      int var5 = var2.y() + var3 * var4;
      if (var5 + var4 <= var2.bottom() + 2) {
         this.addRenderableWidget(new CopyFilterScreen.Option(var2.x(), var5, var2.w(), var4, var1));
      }
   }

   private void bulkButton(UiRect var1, String var2, UiButton.Press var3) {
      this.addRenderableWidget(
         new UiButton(var1.x(), var1.y(), var1.w(), var1.h(), Texts.tr(var2), -1, UiButton.Style.BUTTON, false, false, var3).accent(this.accent)
      );
   }

   private static void update(EnumSet<CrowdSettings.Field> var0) {
      if (!WorldSystem.copyFields.equals(var0)) {
         WorldSystem.copyFields.clear();
         WorldSystem.copyFields.addAll(var0);
         WorldSystem.save();
      }
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      int var5 = CrowdSettings.copyOptions().size();
      int var6 = UiKit.badge(var1, this.font, this.hintRect.right(), this.hintRect.y() + 1, WorldSystem.copyFields.size() + "/" + var5, this.accent);
      UiKit.text(
         var1,
         UiKit.ellipsis(this.font, Texts.tr("copy.hint"), Math.max(0, this.hintRect.w() - var6 - 6)),
         this.hintRect.x(),
         this.hintRect.y() + 2,
         UiTheme.muted
      );
      UiKit.sectionCard(var1, this.leftCard, -1);
      UiKit.sectionCard(var1, this.rightCard, -1);
      this.section(var1, "copy.shared", this.sharedHeader);
      this.section(var1, "common.path", this.pathHeader);
      this.section(var1, "common.device", this.deviceHeader);
      UiKit.rule(var1, this.footerRule.x(), this.footerRule.y(), this.footerRule.w());
   }

   private void section(GuiGraphics var1, String var2, UiRect var3) {
      if (!var3.isEmpty()) {
         UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr(var2), var3.w()), var3.x(), var3.y() + Math.max(0, (var3.h() - 8) / 2), this.accent);
      }
   }

   private final class Option extends AbstractWidget {
      private final CrowdSettings.Field field;

      Option(int var2, int var3, int var4, int var5, CrowdSettings.Field var6) {
         super(var2, var3, var4, var5, Component.literal(Texts.tr("copy.field." + var6.name().toLowerCase(Locale.ROOT))));
         this.field = var6;
      }

      private void toggle() {
         if (!WorldSystem.copyFields.remove(this.field)) {
            WorldSystem.copyFields.add(this.field);
         }

         WorldSystem.save();
      }

      public void onClick(double var1, double var3) {
         this.toggle();
      }

      public boolean keyPressed(int var1, int var2, int var3) {
         if (this.active && this.visible && CommonInputs.selected(var1)) {
            this.playDownSound(Minecraft.getInstance().getSoundManager());
            this.toggle();
            return true;
         } else {
            return false;
         }
      }

      protected void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
         PanelSkin.option(var1, this, this.field);
      }

      protected void updateWidgetNarration(NarrationElementOutput var1) {
         var1.add(
            NarratedElementType.TITLE,
            Component.literal(Texts.tr(WorldSystem.copyFields.contains(this.field) ? "copy.checked" : "copy.unchecked", this.getMessage().getString()))
         );
         var1.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
      }
   }
}
