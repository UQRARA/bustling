package dev.bustling;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public abstract class UiScreen extends Screen {
   protected int left;
   protected int top;
   protected int panelW;
   protected int panelH;
   protected int accent;
   protected UiRect panelRect = UiRect.EMPTY;
   protected UiRect headerRect = UiRect.EMPTY;
   protected UiRect bodyRect = UiRect.EMPTY;
   public static final int FRAME_W = 336;
   public static final int FRAME_H = 216;
   protected UiButton headerReset;
   protected static final int HEADER_GAP = 4;
   protected static final int HEADER_BUTTON_W = 14;
   protected static final int HEADER_BUTTON_H = 14;
   private int headerContentRight;
   private int headerContentLeft;
   private static final Map<String, ResourceLocation> BACKDROPS = new HashMap<>();
   transient Object panelData;

   protected UiScreen(String var1) {
      super(Component.literal(var1));
   }

   protected int nominalWidth() {
      return 336;
   }

   protected int nominalHeight() {
      return 216;
   }

   protected abstract int accentColor();

   protected abstract void buildWidgets();

   protected abstract void drawContent(GuiGraphics var1, int var2, int var3, float var4);

   protected int titleIcon() {
      return -1;
   }

   protected String titleText() {
      return this.getTitle().getString();
   }

   protected int bannerInset() {
      return 3;
   }

   protected int outerMarginLeft() {
      return 6;
   }

   protected int outerMarginTop() {
      return 6;
   }

   protected int outerMarginRight() {
      return 6;
   }

   protected int outerMarginBottom() {
      return 6;
   }

   protected int bodyPad() {
      return 8;
   }

   protected boolean drawBackdrop() {
      return true;
   }

   protected boolean showHeaderBack() {
      return this.parentScreen() != null;
   }

   protected String headerCloseTip() {
      return Texts.tr("common.close_panels");
   }

   protected void onHeaderClose() {
      this.closePanels();
   }

   protected void drawOverlay(GuiGraphics var1, int var2, int var3) {
   }

   protected void resetDefaults() {
   }

   protected String resetTip() {
      return Texts.tr("common.reset");
   }

   protected boolean showReset() {
      return true;
   }

   protected boolean canReset() {
      return true;
   }

   protected String resetLockReason() {
      return Texts.tr("common.mode_locked");
   }

   protected Screen parentScreen() {
      return null;
   }

   protected int backgroundIcon() {
      return this.titleIcon();
   }

   protected String backgroundMode() {
      return "world";
   }

   protected int addHeaderTools(int var1) {
      return var1;
   }

   protected UiRect safeViewport() {
      return UiRect.of(4, 4, Math.max(0, this.width - 8), Math.max(0, this.height - 8));
   }

   protected void drawModeBackground(GuiGraphics var1) {
      PanelSkin.background(var1, this);
   }

   protected void init() {
      UiTheme.reloadIfChanged();
      this.accent = this.accentColor();
      UiStyle.load();
      this.panelRect = UiRect.fitCentered(
         this.nominalWidth(),
         this.nominalHeight(),
         this.width,
         this.height,
         this.outerMarginLeft(),
         this.outerMarginTop(),
         this.outerMarginRight(),
         this.outerMarginBottom()
      );
      this.left = this.panelRect.x();
      this.top = this.panelRect.y();
      this.panelW = this.panelRect.w();
      this.panelH = this.panelRect.h();
      int var1 = this.bannerInset();
      this.headerRect = UiRect.of(this.left + var1, this.top + var1, Math.max(0, this.panelW - 2 * var1), 18);
      int var2 = var1 + 18 + 1;
      UiRect var3 = UiRect.of(this.left, this.top + var2, this.panelW, Math.max(0, this.panelH - var2));
      int var4 = this.bodyPad();
      this.bodyRect = var3.inset(var4, Math.min(var4, 6), var4, var4);
      this.buildWidgets();
      int var5 = this.left + this.panelW - 6 - 14;
      byte var6 = 18;
      this.addHeaderButton(var5, 19, this.headerCloseTip(), this::onHeaderClose);
      int var8 = var5 - var6;
      this.headerReset = null;
      if (this.showReset()) {
         this.headerReset = this.addHeaderButton(var8, 17, this.resetTip(), this::requestReset);
         this.headerReset.lock(!this.canReset(), this.resetLockReason());
         var8 -= var6;
      }

      if (this.hasSettingsShortcut()) {
         this.addHeaderButton(var8, 30, Texts.tr("common.settings"), () -> {
            this.cancelFocusedValue();
            WorldScreen.open();
         });
         var8 -= var6;
      }

      var8 = this.addHeaderTools(var8);
      if (this.showHeaderBack()) {
         this.addHeaderButton(var8, 22, Texts.tr("common.back"), this::returnToParent);
         var8 -= var6;
      }

      this.headerContentRight = var8 + 14 - 2;
      this.headerContentLeft = this.left + var1 + 3;
      int var11 = UiMetrics.styleWidth(this.headerContentRight - this.headerContentLeft);
      if (var11 > 0) {
         this.addRenderableWidget(new UiButton(this.headerContentLeft, this.top + 5, var11, 14, "", -1, UiButton.Style.THEME, UiStyle::toggle));
         this.headerContentLeft += var11 + 5;
      }
   }

   protected boolean hasSettingsShortcut() {
      return !(this instanceof WorldScreen);
   }

   protected final UiButton addHeaderButton(int var1, int var2, String var3, UiButton.Press var4) {
      return (UiButton)this.addRenderableWidget(
         new UiButton(var1, this.top + 5, 14, 14, "", var2, UiButton.Style.BUTTON, true, false, var4).accent(this.accent).tip(var3)
      );
   }

   private void requestReset() {
      if (this.canReset()) {
         this.confirmAction(this.resetTip(), () -> {
            if (this.canReset()) {
               this.resetDefaults();
            }
         });
      }
   }

   protected final void confirmAction(String var1, Runnable var2) {
      this.cancelFocusedValue();
      Minecraft.getInstance().setScreen(new ResetConfirmationScreen(this, var1, var2));
   }

   public boolean isPauseScreen() {
      return false;
   }

   public void render(GuiGraphics var1, int var2, int var3, float var4) {
      UiTheme.reloadIfChanged();
      UiStyle.begin();

      try {
         this.renderPanel(var1, var2, var3, var4);
      } finally {
         UiStyle.end();
      }
   }

   private void renderPanel(GuiGraphics var1, int var2, int var3, float var4) {
      this.accent = UiStyle.accent(this.accentColor());

      for (Renderable var5 : this.renderables) {
         if (var5 instanceof UiButton var7) {
            var7.accent(this.accent);
         }
      }

      if (this.headerReset != null) {
         this.headerReset.lock(!this.canReset(), this.resetLockReason());
      }

      this.renderBackground(var1);
      UiKit.panel(var1, this.left, this.top, this.panelW, this.panelH);
      this.drawModeBackground(var1);
      int var8 = this.bannerInset();
      UiKit.banner(var1, this.left + var8, this.top + var8, this.panelW - 2 * var8, this.accent);
      this.drawTitleBar(var1);
      this.drawContent(var1, var2, var3, var4);

      for (Renderable var9 : this.renderables) {
         var9.render(var1, var2, var3, var4);
      }

      this.drawOverlay(var1, var2, var3);
      PresetPreviewPopup.onScreenRenderPost(this, var1, var2, var3);
      this.drawTooltips(var1, var2, var3);
   }

   protected void drawTitleBar(GuiGraphics var1) {
      PanelSkin.title(var1, this, this.headerContentLeft, this.headerContentRight);
   }

   protected void drawTooltips(GuiGraphics var1, int var2, int var3) {
      for (Renderable var4 : this.renderables) {
         if (var4 instanceof AbstractWidget var6
            && var6.visible
            && var2 >= var6.getX()
            && var2 < var6.getX() + var6.getWidth()
            && var3 >= var6.getY()
            && var3 < var6.getY() + var6.getHeight()) {
            String var7 = null;
            if (var6 instanceof UiButton var8) {
               var7 = var8.tip();
            } else if (var6 instanceof UiValue var9) {
               var7 = var9.tip();
            }

            if (var7 != null && !var7.isEmpty()) {
               var1.flush();
               UiKit.tooltip(var1, var7, var2, var3);
               return;
            }
         }
      }
   }

   public boolean mouseClicked(double var1, double var3, int var5) {
      if (super.mouseClicked(var1, var3, var5)) {
         return true;
      } else {
         if (var5 == 0) {
            this.setFocused(null);
         }

         return false;
      }
   }

   public boolean keyPressed(int var1, int var2, int var3) {
      label34: {
         if (this instanceof ToolScreen && ToolConfig.mode == ToolConfig.Mode.PATH && PathContinuation.shortcut(var1, var3)) {
            GuiEventListener var5;
            if (!((var5 = this.getFocused()) instanceof UiValue)) {
               break label34;
            }

            UiValue var4 = (UiValue)var5;
            if (!var4.editing()) {
               break label34;
            }
         }

         GuiEventListener var7;
         if (var1 == 256 && (var7 = this.getFocused()) instanceof UiValue) {
            UiValue var6 = (UiValue)var7;
            if (var6.keyPressed(var1, var2, var3)) {
               return true;
            }
         }

         return super.keyPressed(var1, var2, var3);
      }

      PathContinuation.step(var1 == 89);
      return true;
   }

   protected final void cancelFocusedValue() {
      GuiEventListener var2;
      if ((var2 = this.getFocused()) instanceof UiValue) {
         UiValue var1 = (UiValue)var2;
         var1.cancelEdit();
         this.setFocused(null);
      }
   }

   protected void removeWidget(GuiEventListener var1) {
      if (var1 == this.getFocused()) {
         this.cancelFocusedValue();
      }

      super.removeWidget(var1);
   }

   public void removed() {
      this.cancelFocusedValue();
      super.removed();
   }

   public void onClose() {
      if (this.parentScreen() == null) {
         this.closePanels();
      } else {
         this.returnToParent();
      }
   }

   private void returnToParent() {
      this.cancelFocusedValue();
      Minecraft.getInstance().setScreen(this.parentScreen());
   }

   protected final void closePanels() {
      this.cancelFocusedValue();
      this.setFocused(null);
      super.onClose();
   }

   protected int px(int var1) {
      return this.left + var1;
   }

   protected int py(int var1) {
      return this.top + var1;
   }

   final void attach(AbstractWidget var1) {
      this.addRenderableWidget(var1);
   }
}
