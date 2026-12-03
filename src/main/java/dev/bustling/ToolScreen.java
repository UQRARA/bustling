package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

public final class ToolScreen extends UiScreen {
   private static final int W = 336;
   private static final int H = 216;
   private static final int BANNER_INSET = 3;
   private static final int PAD = 6;
   private static final int TAB_Y = 27;
   private static final int TAB_H = 18;
   private static final int TAB_GAP = 6;
   private static final int RULE1_Y = 51;
   private static final int ROW_H = 18;
   private static final int LEFT_X = 6;
   private int columnWidth;
   private int rightX;
   private int fieldWidth;
   private int rowsY;
   private int rowPitch;
   private int rule2Y;
   private int footerY;
   private final List<UiValue> parameterFields = new ArrayList<>();
   private static final String DELETE_LOCK = "删除模式下不可编辑";
   private UiButton groundButton;
   private final UiButton[] modeButtons = new UiButton[3];

   public ToolScreen() {
      super(Texts.tr("tool.region_title"));
   }

   @Override
   protected int nominalWidth() {
      return 336;
   }

   @Override
   protected int nominalHeight() {
      return 216;
   }

   @Override
   protected int bannerInset() {
      return 3;
   }

   @Override
   protected int accentColor() {
      return ToolModeUi.accent();
   }

   @Override
   protected int titleIcon() {
      return ToolModeUi.icon(ToolConfig.mode);
   }

   private static CrowdData.Emitter pathSelection() {
      CrowdData.Emitter var0 = EditTool.selected();
      return DiffuserData.isDiffuser(var0) ? null : var0;
   }

   @Override
   protected String titleText() {
      CrowdData.Emitter var1 = pathSelection();
      String var2 = Texts.tr("common.region_editor");
      return var1 == null ? var2 : var2 + "  ·  " + var1.id;
   }

   @Override
   protected String backgroundMode() {
      return ToolModeUi.backdrop();
   }

   @Override
   protected boolean canReset() {
      return ToolConfig.settingsMode() != ToolConfig.Mode.DELETE;
   }

   @Override
   protected String resetTip() {
      return Texts.tr("tool.reset");
   }

   @Override
   protected String resetLockReason() {
      return ToolModeUi.lockReason();
   }

   @Override
   protected void resetDefaults() {
      if (this.canReset()) {
         ToolDefaults.resetTool();
         this.syncLocks();
      }
   }

   @Override
   protected void buildWidgets() {
      this.parameterFields.clear();
      this.columnWidth = (this.panelW - 18) / 2;
      this.rightX = 6 + this.columnWidth + 6;
      this.fieldWidth = Math.min(64, Math.max(32, this.columnWidth - 52));
      this.rowsY = this.panelH >= 175 ? 58 : (this.panelH >= 158 ? 52 : 50);
      this.rowPitch = this.panelH >= 175 ? 24 : (this.panelH >= 158 ? 22 : 18);
      this.rule2Y = this.panelH >= 190 ? this.panelH - 31 : this.rowsY + 3 * this.rowPitch + 24;
      this.footerY = this.rule2Y + (this.panelH >= 190 ? 12 : 7);
      ToolConfig.Mode[] var1 = ToolModeUi.panelModes();
      int var2 = (this.panelW - 12 - 12) / 3;

      for (int var3 = 0; var3 < var1.length; var3++) {
         ToolConfig.Mode var4 = var1[var3];
         UiButton var5 = new UiButton(
            this.px(6 + var3 * (var2 + 6)), this.py(27), var2, 18, modeLabel(var4), modeIcon(var4), UiButton.Style.TAB, () -> this.switchMode(var4)
         );
         var5.accent(this.accent).tip(modeTip(var4));
         this.modeButtons[var3] = var5;
         this.addRenderableWidget(var5);
      }

      int var6 = 6 + this.columnWidth - this.fieldWidth;
      this.addValue(var6, this.rowsY, 1.0, 200.0, 1.0, () -> ToolConfig.density, var0 -> {
         ToolConfig.density = (int)Math.round(var0);
         apply(var0x -> {
            var0x.density = ToolConfig.density;
            var0x.applyDensity();
         });
      }, 0, Texts.tr("tool.density_tip"));
      this.addValue(var6, this.rowsY + this.rowPitch, 1.0, 20.0, 0.5, () -> ToolConfig.width, var0 -> {
         ToolConfig.width = var0;
         apply(var0x -> {
            var0x.width = ToolConfig.width;
            var0x.applyDensity();
         });
      }, 1, Texts.tr("tool.width_tip"));
      this.addValue(var6, this.rowsY + this.rowPitch * 2, 0.2, 4.0, 0.05, () -> ToolConfig.speed, var0 -> {
         ToolConfig.speed = var0;
         apply(var0x -> var0x.speed = ToolConfig.speed);
      }, 2, Texts.tr("tool.speed_tip"));
      this.addValue(var6, this.rowsY + this.rowPitch * 3, 0.2, 3.0, 0.05, () -> ToolConfig.spacing, var0 -> {
         ToolConfig.spacing = var0;
         apply(var0x -> var0x.spacing = ToolConfig.spacing);
      }, 2, Texts.tr("tool.spacing_tip"));
      this.addValue(
         this.rightX + this.columnWidth - this.fieldWidth,
         this.rowsY,
         0.0,
         2.0,
         0.1,
         () -> pathSelection() == null ? PathSettings.get() : DiffuserData.climb(pathSelection()),
         var0 -> {
            if (ToolConfig.mode != ToolConfig.Mode.DELETE) {
               PathSettings.set(var0);
               apply(var2x -> var2x.stepHeight = var0);
            }
         },
         1,
         Texts.tr("common.step_tip")
      );
      this.groundButton = new UiButton(
         this.px(this.rightX), this.py(this.rowsY + this.rowPitch), this.columnWidth, 18, Texts.tr("tool.ground"), 6, UiButton.Style.ROW, false, true, () -> {
            ToolConfig.ground = !ToolConfig.ground;
            apply(var0 -> var0.ground = ToolConfig.ground);
         }
      );
      this.groundButton.accent(this.accent).tip(Texts.tr("tool.ground_tip"));
      this.addRenderableWidget(this.groundButton);
      this.syncLocks();
   }

   private UiValue addValue(int var1, int var2, double var3, double var5, double var7, DoubleSupplier var9, DoubleConsumer var10, int var11, String var12) {
      UiValue var13 = new UiValue(this.px(var1), this.py(var2), this.fieldWidth, 18, var3, var5, var7, var9, var10, var11);
      var13.tip(var12);
      this.parameterFields.add(var13);
      this.addRenderableWidget(var13);
      return var13;
   }

   private static void apply(Consumer<CrowdData.Emitter> var0) {
      if (ToolConfig.mode != ToolConfig.Mode.DELETE) {
         ToolConfig.save();
         CrowdData.Emitter var1 = pathSelection();
         if (var1 != null) {
            var0.accept(var1);
            CrowdData.save();
         }
      }
   }

   private static String modeLabel(ToolConfig.Mode var0) {
      return ToolModeUi.label(var0);
   }

   private static int modeIcon(ToolConfig.Mode var0) {
      return ToolModeUi.icon(var0);
   }

   private static String modeTip(ToolConfig.Mode var0) {
      return ToolModeUi.tip(var0);
   }

   private void switchMode(ToolConfig.Mode var1) {
      if (ToolConfig.mode == ToolConfig.Mode.PATH && var1 != ToolConfig.Mode.PATH) {
         SelectionTool.endPath();
      }

      this.cancelFocusedValue();
      ToolSounds.changeMode(var1);
      ToolConfig.save();
      ToolUi.flash();
      this.syncLocks();
   }

   private void syncLocks() {
      boolean var1 = ToolConfig.settingsMode() == ToolConfig.Mode.DELETE;

      for (UiValue var2 : this.parameterFields) {
         var2.lock(var1, ToolModeUi.lockReason());
      }

      this.groundButton.lock(var1, ToolModeUi.lockReason());
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      ToolConfig.Mode[] var5 = ToolModeUi.panelModes();

      for (int var6 = 0; var6 < this.modeButtons.length; var6++) {
         this.modeButtons[var6].setSelected(ToolConfig.mode == var5[var6]);
      }

      this.syncLocks();
      this.groundButton.setSelected(ToolConfig.ground);
      UiKit.rule(var1, this.px(6), this.py(Math.min(51, this.rowsY - 3)), this.panelW - 12);
      if (this.panelH >= 158) {
         UiKit.rule(var1, this.px(6), this.py(this.rule2Y), this.panelW - 12);
      }

      int var11 = ToolConfig.settingsMode() == ToolConfig.Mode.DELETE ? UiTheme.dim : UiTheme.muted;
      String[] var7 = new String[]{Texts.tr("common.density"), Texts.tr("tool.width"), Texts.tr("tool.speed"), Texts.tr("tool.spacing")};
      int[] var8 = new int[]{9, 10, 11, 12};

      for (int var9 = 0; var9 < var7.length; var9++) {
         int var10 = this.rowsY + var9 * this.rowPitch;
         UiKit.icon(var1, var8[var9], this.px(8), this.py(var10 + 3), var11);
         UiKit.text(var1, var7[var9], this.px(24), this.py(var10 + 5), var11);
      }

      UiKit.icon(var1, 37, this.px(this.rightX + 2), this.py(this.rowsY + 3), var11);
      UiKit.text(var1, Texts.tr("common.step"), this.px(this.rightX + 18), this.py(this.rowsY + 5), var11);
      if (this.footerY + 12 <= this.panelH - 6) {
         this.drawFooter(var1);
      }
   }

   private void drawFooter(GuiGraphics var1) {
      CrowdData.Emitter var2 = pathSelection();
      int var3 = this.py(this.footerY);
      int var4 = this.px(this.panelW - 6);
      if (var2 == null) {
         UiKit.text(var1, Texts.tr("common.no_group"), this.px(6), var3, UiTheme.dim);
      } else {
         String var5 = Texts.tr("common.population", var2.count);
         int var6 = Minecraft.getInstance().font.width(var5);
         UiKit.icon(var1, 24, var4 - var6 - 16, var3, UiTheme.dim);
         UiKit.textRight(var1, var5, var4, var3, UiTheme.dim);
         int var7 = this.px(6);
         if (var2.isLine()) {
            UiKit.icon(var1, 25, var7, var3, UiTheme.dim);
            UiKit.text(
               var1, Texts.tr("tool.length", String.format("%.1f", var2.pathLength())), var7 + 16, var3, UiTheme.dim
            );
         } else {
            UiKit.icon(var1, 26, var7, var3, UiTheme.dim);
            double var8 = Math.abs(var2.b[0] - var2.a[0]) * Math.abs(var2.b[2] - var2.a[2]);
            if (var2.polygon != null && var2.polygon.size() >= 3) {
               double var10 = 0.0;

               for (int var12 = 0; var12 < var2.polygon.size(); var12++) {
                  double[] var13 = var2.polygon.get(var12);
                  double[] var14 = var2.polygon.get((var12 + 1) % var2.polygon.size());
                  var10 += var13[0] * var14[2] - var14[0] * var13[2];
               }

               var8 = Math.abs(var10) * 0.5;
            }

            UiKit.text(var1, Texts.tr("tool.area_size", String.format("%.0f", var8)), var7 + 16, var3, UiTheme.dim);
         }
      }
   }
}
