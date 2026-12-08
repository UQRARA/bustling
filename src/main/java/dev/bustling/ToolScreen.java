package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

public final class ToolScreen extends UiScreen {
    private static final int PAD = 6;
    private static final int ROW_HEIGHT = 18;
    private final List<UiValue> fields = new ArrayList<>();
    private final UiButton[] modes = new UiButton[3];
    private UiButton ground, inverted;
    private int column, right, fieldWidth, rows, pitch, footerRule;

    public ToolScreen() { super(tr("tool.region_title")); }

    @Override protected int nominalWidth() { return 336; }
    @Override protected int nominalHeight() { return 216; }
    @Override protected int bannerInset() { return 3; }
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
        return DiffuserData.isDiffuser(row) ? null : row;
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
        column = (panelW - 18) / 2;
        right = PAD * 2 + column;
        fieldWidth = Math.min(64, Math.max(32, column - 52));
        rows = panelH >= 175 ? 58 : panelH >= 158 ? 52 : 50;
        pitch = panelH >= 175 ? 24 : panelH >= 158 ? 22 : 18;
        footerRule = panelH >= 190 ? panelH - 31 : rows + 3 * pitch + 24;
        var choices = ToolModeUi.panelModes();
        int tabWidth = (panelW - 24) / choices.length;
        for (int i = 0; i < choices.length; i++) {
            var mode = choices[i];
            modes[i] = addRenderableWidget(new UiButton(px(PAD + i * (tabWidth + PAD)), py(27), tabWidth, ROW_HEIGHT,
                    ToolModeUi.label(mode), ToolModeUi.icon(mode), UiButton.Style.TAB, () -> switchMode(mode))
                    .accent(accent).tip(ToolModeUi.tip(mode)));
        }
        value(PAD, 0, 1, 200, 1, () -> ToolConfig.density, v -> {
            ToolConfig.density = (int)Math.round(v);
            apply(row -> {
                row.density = ToolConfig.density;
                row.applyDensity();
            });
        }, 0, "tool.density_tip");
        value(PAD, 1, 1, 20, .5, () -> ToolConfig.width, v -> {
            ToolConfig.width = v;
            apply(row -> {
                row.width = v;
                row.applyDensity();
            });
        }, 1, "tool.width_tip");
        value(PAD, 2, CrowdSpeed.MIN, CrowdSpeed.MAX, .05, ToolConfig::lowerSpeed, v -> {
            ToolConfig.setLowerSpeed(v);
            apply(ToolConfig::applySpeed);
        }, 2, "tool.speed_min_tip");
        value(PAD, 3, CrowdSpeed.MIN, CrowdSpeed.MAX, .05, ToolConfig::upperSpeed, v -> {
            ToolConfig.setUpperSpeed(v);
            apply(ToolConfig::applySpeed);
        }, 2, "tool.speed_max_tip");
        value(right, 0, 0, 2, .1, () -> selection() == null ? PathSettings.get() : DiffuserData.climb(selection()), v -> {
            PathSettings.set(v);
            apply(row -> row.stepHeight = v);
        }, 1, "common.step_tip");
        value(right, 2, .2, 3, .05, () -> ToolConfig.spacing, v -> {
            ToolConfig.spacing = v;
            apply(row -> row.spacing = v);
        }, 2, "tool.spacing_tip");
        ground = addRenderableWidget(new UiButton(px(right), py(rowY(1)), column, ROW_HEIGHT,
                tr("tool.ground"), UiIcons.GROUND, UiButton.Style.ROW, false, true, () -> {
                    ToolConfig.ground = !ToolConfig.ground;
                    apply(row -> row.ground = ToolConfig.ground);
                }).accent(accent).tip(tr("tool.ground_tip")));
        inverted = addRenderableWidget(new UiButton(px(right), py(rowY(3)), column, ROW_HEIGHT,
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

    private int rowY(int index) { return rows + index * pitch; }

    private void value(int x, int row, double min, double max, double step,
                       DoubleSupplier get, DoubleConsumer set, int decimals, String tip) {
        var value = new UiValue(px(x + column - fieldWidth), py(rowY(row)), fieldWidth, ROW_HEIGHT,
                min, max, step, get, set, decimals).tip(tr(tip));
        fields.add(addRenderableWidget(value));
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
        UiKit.rule(graphics, px(PAD), py(Math.min(51, rows - 3)), panelW - PAD * 2);
        if (panelH >= 158) UiKit.rule(graphics, px(PAD), py(footerRule), panelW - PAD * 2);
        int color = canReset() ? UiTheme.muted : UiTheme.dim;
        label(graphics, PAD, 0, 9, "common.density", color);
        label(graphics, PAD, 1, 10, "tool.width", color);
        label(graphics, PAD, 2, 11, "tool.speed_min", color);
        label(graphics, PAD, 3, 11, "tool.speed_max", color);
        label(graphics, right, 0, 37, "common.step", color);
        label(graphics, right, 2, 12, "tool.spacing", color);
        int footer = footerRule + (panelH >= 190 ? 12 : 7);
        if (footer + 12 <= panelH - PAD) drawFooter(graphics, py(footer));
    }

    private void label(GuiGraphics graphics, int x, int row, int icon, String key, int color) {
        UiKit.icon(graphics, icon, px(x + 2), py(rowY(row) + 3), color);
        UiKit.text(graphics, tr(key), px(x + 18), py(rowY(row) + 5), color);
    }

    private void drawFooter(GuiGraphics graphics, int y) {
        var row = selection();
        if (row == null) {
            UiKit.text(graphics, tr("common.no_group"), px(PAD), y, UiTheme.dim);
            return;
        }
        int total = WorldSystem.enabled && !NodeGeometry.inverted(row) ? WorldSystem.count(row) : row.count;
        String population = WorldSystem.ragdollCombat && !NodeGeometry.inverted(row) && total > 0
                ? tr("common.population_alive", CrowdRagdolls.aliveCount(row, total), total)
                : tr("common.population", total);
        int edge = px(panelW - PAD);
        UiKit.icon(graphics, 24, edge - Minecraft.getInstance().font.width(population) - 16, y, UiTheme.dim);
        UiKit.textRight(graphics, population, edge, y, UiTheme.dim);
        double measure = row.isLine() ? row.pathLength() : regionArea(row);
        String value = String.format(Locale.ROOT, row.isLine() ? "%.1f" : "%.0f", measure);
        UiKit.icon(graphics, row.isLine() ? 25 : 26, px(PAD), y, UiTheme.dim);
        UiKit.text(graphics, tr(row.isLine() ? "tool.length" : "tool.area_size", value),
                px(PAD + 16), y, UiTheme.dim);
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
