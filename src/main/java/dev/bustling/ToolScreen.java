package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;

public final class ToolScreen extends UiScreen {
    private final List<UiValue> fields = new ArrayList<>();
    private final UiButton[] modes = new UiButton[3];
    private UiButton ground, inverted;
    private UiRect topRule = UiRect.EMPTY;
    private UiRect leftCard = UiRect.EMPTY;
    private UiRect rightCard = UiRect.EMPTY;
    private UiRect footerRule = UiRect.EMPTY;
    private UiRect footerRect = UiRect.EMPTY;
    private UiRect[] leftRows = new UiRect[0];
    private UiRect[] rightRows = new UiRect[0];
    private int fieldWidth;

    public ToolScreen() { super(tr("tool.region_title")); }

    @Override protected int nominalWidth() { return 336; }
    @Override protected int nominalHeight() { return 216; }
    @Override protected int accentColor() { return ToolModeUi.accent(); }
    @Override protected int titleIcon() { return ToolModeUi.icon(ToolConfig.mode); }
    @Override protected String backgroundMode() { return ToolModeUi.backdrop(); }

    private static boolean invertedSelected() {
        var row = selection();
        return row != null ? NodeGeometry.inverted(row) : (ToolConfig.mode == ToolConfig.Mode.AREA && ToolConfig.invertedArea);
    }

    @Override protected boolean canReset() { return ToolConfig.settingsMode() != ToolConfig.Mode.DELETE && !invertedSelected(); }
    @Override protected String resetTip() { return tr("tool.reset"); }
    @Override protected String resetLockReason() { return invertedSelected() ? tr("edit.inverted_locked") : ToolModeUi.lockReason(); }

    private static CrowdData.Emitter selection() {
        var row = EditTool.selected();
        return (DiffuserData.isDiffuser(row) || SoundDeviceData.isSoundDevice(row)) ? null : row;
    }

    @Override protected String titleText() {
        var row = selection();
        return tr("common.region_editor") + (row == null ? "" : "  ·  " + row.id);
    }

    @Override protected void resetDefaults() {
        if (!canReset()) return;
        ToolDefaults.resetTool();
        syncLocks();
    }

    @Override protected void buildWidgets() {
        fields.clear();
        UiRect area = bodyRect;
        boolean compact = area.h() < 130;
        int tabH = compact ? 15 : UiMetrics.ROW_H;
        UiRect tabBar = area.topSlice(tabH);
        area = area.trimTop(tabH, compact ? 3 : UiMetrics.GAP_TIGHT);
        topRule = area.topSlice(2);
        area = area.trimTop(2, compact ? 3 : UiMetrics.GAP_TIGHT);

        if (area.h() >= 96) {
            footerRect = area.bottomSlice(13);
            area = area.trimBottom(13, compact ? 3 : UiMetrics.GAP_TIGHT);
            footerRule = area.bottomSlice(2);
            area = area.trimBottom(2, compact ? 3 : UiMetrics.GAP_TIGHT);
        } else {
            footerRect = UiRect.EMPTY;
            footerRule = UiRect.EMPTY;
        }

        var choices = ToolModeUi.panelModes();
        UiRect[] tabCols = tabBar.columns(choices.length, UiMetrics.GAP);
        for (int i = 0; i < choices.length; i++) {
            var mode = choices[i];
            UiRect t = tabCols[i];
            modes[i] = addRenderableWidget(new UiButton(t.x(), t.y(), t.w(), t.h(),
                    ToolModeUi.label(mode), ToolModeUi.icon(mode), UiButton.Style.TAB, () -> switchMode(mode))
                    .accent(accent).tip(ToolModeUi.tip(mode)));
        }

        UiRect[] cols = area.columns(2, UiMetrics.GAP);
        leftCard = cols[0];
        rightCard = cols[1];

        UiRect leftInner = leftCard.inset(UiMetrics.PAD_COMPACT, UiMetrics.GAP_TIGHT);
        UiRect rightInner = rightCard.inset(UiMetrics.PAD_COMPACT, UiMetrics.GAP_TIGHT);
        int rowGap = leftInner.h() >= 84 ? UiMetrics.GAP_TIGHT : 2;
        leftRows = leftInner.rows(4, rowGap);
        rightRows = rightInner.rows(4, rowGap);
        fieldWidth = Compat1201.clamp(leftInner.w() - 56, 36, 62);

        value(leftRows[0], DensityMath.MIN_FRACTION, DensityMath.MAX_DENSITY, 1,
                ToolConfig::effectiveDensity, v -> {
                    ToolConfig.setDensity(v);
                    apply(row -> {
                        DensityMath.set(row, ToolConfig.effectiveDensity());
                        row.applyDensity();
                    });
                }, 0, "tool.density_tip").fractional();
        value(leftRows[1], 1, 20, .5, () -> ToolConfig.width, v -> {
            ToolConfig.width = v;
            apply(row -> {
                row.width = v;
                row.applyDensity();
            });
        }, 1, "tool.width_tip");
        value(leftRows[2], CrowdSpeed.MIN, CrowdSpeed.MAX, .05, ToolConfig::lowerSpeed, v -> {
            ToolConfig.setLowerSpeed(v);
            apply(ToolConfig::applySpeedOnly);
        }, 2, "tool.speed_min_tip");
        value(leftRows[3], CrowdSpeed.MIN, CrowdSpeed.MAX, .05, ToolConfig::upperSpeed, v -> {
            ToolConfig.setUpperSpeed(v);
            apply(ToolConfig::applySpeedOnly);
        }, 2, "tool.speed_max_tip");

        value(rightRows[0], 0, 2, .1, () -> selection() == null ? PathSettings.get() : DiffuserData.climb(selection()), v -> {
            PathSettings.set(v);
            apply(row -> row.stepHeight = v);
        }, 1, "common.step_tip");
        value(rightRows[2], .2, 3, .05, () -> ToolConfig.spacing, v -> {
            ToolConfig.spacing = v;
            apply(row -> row.spacing = v);
        }, 2, "tool.spacing_tip");

        UiRect gRow = rightRows[1];
        int btnH = Math.min(UiMetrics.ROW_H, Math.max(12, gRow.h()));
        ground = addRenderableWidget(new UiButton(gRow.x(), gRow.y() + (gRow.h() - btnH) / 2, gRow.w(), btnH,
                tr("tool.ground"), UiIcons.GROUND, UiButton.Style.ROW, false, true, () -> {
                    ToolConfig.ground = !ToolConfig.ground;
                    apply(row -> row.ground = ToolConfig.ground);
                }).accent(accent).tip(tr("tool.ground_tip")));

        UiRect iRow = rightRows[3];
        inverted = addRenderableWidget(new UiButton(iRow.x(), iRow.y() + (iRow.h() - btnH) / 2, iRow.w(), btnH,
                tr("common.area_inverted"), UiIcons.MODE_AREA, UiButton.Style.ROW, false, true, this::toggleInverted)
                .accent(accent).tip(tr("tool.inverted_tip")));
        syncLocks();
    }

    private void toggleInverted() {
        var row = selection();
        if (row != null) {
            if (row.isLine() || NodeGeometry.openBoundary(row)) return;
            boolean next = !NodeGeometry.inverted(row);
            apply(target -> AreaPlacement.setInverted(target, next));
            ToolSounds.invertedMode(next);
            ToolHud.notify(tr(next ? "notice.inverted_on" : "notice.inverted_off"));
            return;
        }
        if (ToolConfig.mode != ToolConfig.Mode.AREA) return;
        ToolConfig.invertedArea = !ToolConfig.invertedArea;
        ToolConfig.save();
        ToolSounds.invertedMode(ToolConfig.invertedArea);
        ToolHud.flash();
        ToolHud.notify(tr(ToolConfig.invertedArea ? "notice.inverted_on" : "notice.inverted_off"));
    }

    private UiValue value(UiRect row, double min, double max, double step,
                          DoubleSupplier get, DoubleConsumer set, int decimals, String tip) {
        int h = Math.min(UiMetrics.ROW_H, Math.max(12, row.h()));
        int y = row.y() + (row.h() - h) / 2;
        var val = new UiValue(row.right() - fieldWidth, y, fieldWidth, h,
                min, max, step, get, set, decimals, fieldWidth < 58).tip(tr(tip));
        fields.add(addRenderableWidget(val));
        return val;
    }

    private static void apply(Consumer<CrowdData.Emitter> update) {
        if (ToolConfig.settingsMode() == ToolConfig.Mode.DELETE || invertedSelected()) return;
        ToolConfig.save();
        var row = selection();
        if (row != null) {
            update.accept(row);
            CrowdData.save();
        }
    }

    private void switchMode(ToolConfig.Mode mode) {
        if (ToolConfig.mode == ToolConfig.Mode.PATH && mode != ToolConfig.Mode.PATH) SelectionTool.endPath();
        cancelFocusedValue();
        ToolSounds.changeMode(mode);
        ToolConfig.save();
        ToolUi.flash();
        syncLocks();
    }

    private void syncLocks() {
        boolean locked = !canReset();
        String reason = resetLockReason();
        for (var value : fields) value.lock(locked, reason);
        ground.lock(locked, reason);
        var row = selection();
        boolean canInvert = row != null ? (!row.isLine() && !NodeGeometry.openBoundary(row)) : ToolConfig.mode == ToolConfig.Mode.AREA;
        inverted.lock(!canInvert, tr("tool.inverted_area_only"));
    }

    @Override protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        var choices = ToolModeUi.panelModes();
        for (int i = 0; i < modes.length; i++) modes[i].setSelected(ToolConfig.mode == choices[i]);
        syncLocks();
        ground.setSelected(ToolConfig.ground);
        inverted.setSelected(invertedSelected());

        UiKit.rule(graphics, topRule.x(), topRule.y(), topRule.w());
        UiKit.sectionCard(graphics, leftCard, -1);
        UiKit.sectionCard(graphics, rightCard, -1);
        if (!footerRule.isEmpty()) UiKit.rule(graphics, footerRule.x(), footerRule.y(), footerRule.w());

        int color = canReset() ? UiTheme.muted : UiTheme.dim;
        UiKit.labeledRow(graphics, font, leftRows[0], fieldWidth, 4, 9, tr("common.density"), color, color);
        UiKit.labeledRow(graphics, font, leftRows[1], fieldWidth, 4, 10, tr("tool.width"), color, color);
        UiKit.labeledRow(graphics, font, leftRows[2], fieldWidth, 4, 11, tr("tool.speed_min"), color, color);
        UiKit.labeledRow(graphics, font, leftRows[3], fieldWidth, 4, 11, tr("tool.speed_max"), color, color);
        UiKit.labeledRow(graphics, font, rightRows[0], fieldWidth, 4, 37, tr("common.step"), color, color);
        UiKit.labeledRow(graphics, font, rightRows[2], fieldWidth, 4, 12, tr("tool.spacing"), color, color);

        if (!footerRect.isEmpty()) drawFooter(graphics, footerRect);
    }

    private void drawFooter(GuiGraphics graphics, UiRect bar) {
        int ty = bar.y() + (bar.h() - UiKit.FONT_H) / 2;
        int iy = bar.y() + (bar.h() - 12) / 2;
        var row = selection();
        if (row == null) {
            UiKit.text(graphics, UiKit.ellipsis(font, tr("common.no_group"), bar.w()), bar.x(), ty, UiTheme.dim);
            return;
        }
        int total = WorldSystem.enabled && !NodeGeometry.inverted(row) ? WorldSystem.count(row) : row.count;
        String population = WorldSystem.ragdollCombat && !NodeGeometry.inverted(row) && total > 0
                ? tr("common.population_alive", CrowdRagdolls.aliveCount(row, total), total)
                : tr("common.population", total);
        int popW = font.width(population) + 16;
        UiKit.icon(graphics, 24, bar.right() - popW, iy, UiTheme.dim);
        UiKit.textRight(graphics, population, bar.right(), ty, UiTheme.dim);

        double measure = row.isLine() ? row.pathLength() : regionArea(row);
        String value = String.format(Locale.ROOT, row.isLine() ? "%.1f" : "%.0f", measure);
        String leftText = tr(row.isLine() ? "tool.length" : "tool.area_size", value);
        int maxLeftW = Math.max(0, bar.w() - popW - 24);
        UiKit.icon(graphics, row.isLine() ? 25 : 26, bar.x(), iy, UiTheme.dim);
        UiKit.text(graphics, UiKit.ellipsis(font, leftText, maxLeftW), bar.x() + 16, ty, UiTheme.dim);
    }

    private static double regionArea(CrowdData.Emitter row) {
        if (row.polygon == null || row.polygon.size() < 3) {
            return Math.abs((row.b[0] - row.a[0]) * (row.b[2] - row.a[2]));
        }
        double area = 0;
        for (int i = 0; i < row.polygon.size(); i++) {
            var point = row.polygon.get(i);
            var next = row.polygon.get((i + 1) % row.polygon.size());
            area += point[0] * next[2] - point[2] * next[0];
        }
        return Math.abs(area) * .5;
    }
}
