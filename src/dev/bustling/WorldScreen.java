package dev.bustling;

import static dev.bustling.Texts.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Client-only crowd controls, organized into Core & Range and Visuals & AI tabs. */
public final class WorldScreen extends UiScreen {
    private static final int PAD = 8, GAP = 6;
    private static final int W = FRAME_W, H = FRAME_H;
    private static final SystemToast.SystemToastId VIEW_ACTIVITY_NOTICE = new SystemToast.SystemToastId();
    private static int page;

    private final Screen parent;
    private UiButton coreTab, visualsTab;
    private UiButton systemButton, shadowButton, activityButton, originalButton, avoidButton, pushButton;
    private UiButton environmentButton, environmentConfigButton, footstepsButton, equipmentButton;
    private UiValue radiusValue, visibleRadiusValue, totalValue, standingValue, budgetValue, pushRadiusValue;

    private int columnWidth, rightColumn, fieldWidth, compactFieldWidth;
    private int row1Y, row2Y, row3Y, row4Y, rowHeight;
    private int secondRuleY, presetY, presetNameX, statusY, plannerX;
    private int displayedEnvironmentPercent;
    private boolean showFooter;

    public WorldScreen() { this(null); }
    public WorldScreen(Screen parent) { super(tr("common.settings")); this.parent = parent; }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        WorldSystem.load();
        mc.setScreen(new WorldScreen(mc.screen));
    }

    @Override protected int nominalWidth() { return W; }
    @Override protected int nominalHeight() { return H; }
    @Override protected int accentColor() { return 0x86B6D6; }
    @Override protected int titleIcon() { return UiIcons.WORLD_PANEL; }
    @Override protected String titleText() { return tr("common.settings"); }
    @Override protected Screen parentScreen() { return parent; }

    @Override protected void resetDefaults() { WorldSystem.resetDefaults(); syncLocks(); }
    @Override protected String resetTip() { return tr("world.reset"); }
    @Override protected boolean canReset() { return WorldSystem.performancePreset() == null; }
    @Override protected String resetLockReason() { return tr("world.preset_lock"); }

    @Override protected int addHeaderTools(int x) {
        addHeaderButton(x, UiIcons.LAYERS, tr("filter.title"), () -> minecraft.setScreen(new LayoutFilterScreen(this)));
        x -= HEADER_BUTTON_W + HEADER_GAP;
        addHeaderButton(x, UiIcons.WORLD_BEHAVIOR, tr("world.behavior"), () -> minecraft.setScreen(new CrowdBehaviorScreen(this)));
        return x - HEADER_BUTTON_W - HEADER_GAP;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 1 && environmentButton != null && environmentButton.visible
                && x >= environmentButton.getX() && x < environmentButton.getX() + environmentButton.getWidth()
                && y >= environmentButton.getY() && y < environmentButton.getY() + environmentButton.getHeight()) {
            cancelFocusedValue();
            minecraft.setScreen(new WorldEnvironmentScreen(this));
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override protected void buildWidgets() {
        boolean narrow = panelW < 280;
        boolean compact = panelH < 168;
        int tabY = compact ? 23 : 26;
        int tabH = compact ? 14 : 16;
        int tabW = Math.max(40, (panelW - 2 * PAD - GAP) / 2);

        coreTab = addRenderableWidget(new UiButton(px(PAD), py(tabY), tabW, tabH, tr("world.tab_core"),
                UiIcons.WORLD_ACTIVE, UiButton.Style.TAB, () -> switchPage(0)).accent(accent).tip(tr("world.tab_core_tip")));
        visualsTab = addRenderableWidget(new UiButton(px(PAD + tabW + GAP), py(tabY), tabW, tabH, tr("world.tab_visuals"),
                UiIcons.WORLD_BEHAVIOR, UiButton.Style.TAB, () -> switchPage(1)).accent(accent).tip(tr("world.tab_visuals_tip")));

        columnWidth = Math.max(40, (panelW - 2 * PAD - 10) / 2);
        rightColumn = PAD + columnWidth + 10;
        fieldWidth = Math.min(76, Math.max(54, columnWidth - 62));
        compactFieldWidth = Math.min(58, Math.max(46, columnWidth - 68));

        showFooter = panelH >= 160;
        secondRuleY = panelH - 42;
        int bodyTop = tabY + tabH + (compact ? 4 : 6);
        int bodyBottom = showFooter ? secondRuleY - 4 : panelH - 8;
        int rowPitch = Math.clamp((bodyBottom - bodyTop) / 4, 15, 28);
        rowHeight = Math.min(18, Math.max(14, rowPitch - 2));
        int rowsSpan = 3 * rowPitch + rowHeight;
        row1Y = bodyTop + Math.max(0, (bodyBottom - bodyTop - rowsSpan) / 3);
        row2Y = row1Y + rowPitch;
        row3Y = row2Y + rowPitch;
        row4Y = row3Y + rowPitch;

        // Tab 0: Core switches, caps, simulation ranges, CPU budget
        systemButton = row(PAD, row1Y, columnWidth, narrow ? tr("world.system_short") : tr("world.system"),
                UiIcons.WORLD_POWER, () -> WorldSystem.setEnabled(!WorldSystem.enabled), tr("world.system_tip"));
        originalButton = row(rightColumn, row1Y, columnWidth, tr("world.original"),
                UiIcons.PARAM_DENSITY, () -> { WorldSystem.useEmitterCounts = !WorldSystem.useEmitterCounts; WorldSystem.save(); syncLocks(); },
                tr("world.original_tip"));

        activityButton = row(PAD, row2Y, columnWidth, narrow ? tr("world.active_short") : tr("world.active"),
                UiIcons.WORLD_ACTIVE, () -> { WorldSystem.activeEnabled = !WorldSystem.activeEnabled; WorldSystem.save(); syncLocks(); },
                tr("world.active_tip"));
        radiusValue = value(rightColumn + columnWidth - compactFieldWidth, row2Y, compactFieldWidth,
                1, WorldSystem.MAX_ACTIVE_RADIUS, 1, () -> WorldSystem.activeRadius, this::setActiveRadius, tr("world.radius_tip"));

        standingValue = value(PAD + columnWidth - compactFieldWidth, row3Y, compactFieldWidth,
                0, 100, 5, () -> WorldSystem.effectiveStandingFraction() * 100, v -> WorldSystem.setStandingFraction(v / 100.0),
                tr("world.idle_tip"));
        totalValue = value(rightColumn + columnWidth - fieldWidth, row3Y, fieldWidth,
                0, 1000000, 16, () -> WorldSystem.maxTotal, v -> WorldSystem.setMaxTotal((int)Math.round(v)), tr("world.cap_tip"));

        budgetValue = value(PAD + columnWidth - compactFieldWidth, row4Y, compactFieldWidth,
                1, WorldSystem.MAX_NAVIGATION_BUDGET, 1, () -> WorldSystem.navigationBudget,
                v -> { WorldSystem.navigationBudget = (int)Math.round(v); WorldSystem.save(); }, tr("world.cpu_budget_tip"));
        visibleRadiusValue = value(rightColumn + columnWidth - compactFieldWidth, row4Y, compactFieldWidth,
                WorldSystem.MIN_VISIBLE_RADIUS, WorldSystem.MAX_VISIBLE_RADIUS, 1, () -> WorldSystem.visibleRadius,
                v -> { WorldSystem.visibleRadius = (int)Math.round(v); WorldSystem.save(); }, tr("world.visible_radius_tip"));

        // Tab 1: Visuals, audio, avoidance, player & environment
        shadowButton = row(PAD, row1Y, columnWidth, narrow ? tr("world.shadows_short") : tr("world.shadows"),
                UiIcons.WORLD_SHADOW, () -> { WorldSystem.shadows = !WorldSystem.shadows; WorldSystem.save(); }, tr("world.shadows_tip"));
        equipmentButton = row(rightColumn, row1Y, columnWidth, tr("equipment.button"),
                UiIcons.EQUIPMENT, () -> { WorldSystem.showEquipment = !WorldSystem.showEquipment; WorldSystem.save(); },
                tr("world.equipment_tip"));

        footstepsButton = row(PAD, row2Y, columnWidth, narrow ? tr("world.footsteps_short") : tr("world.footsteps"),
                UiIcons.WORLD_SOUND, () -> { WorldSystem.footsteps = !WorldSystem.footsteps; WorldSystem.save(); }, tr("world.footsteps_tip"));
        avoidButton = row(rightColumn, row2Y, columnWidth, tr("world.avoid_blocks"),
                UiIcons.BEHAVIOR_AVOID, () -> { WorldSystem.avoidBlocks = !WorldSystem.avoidBlocks; WorldSystem.save(); },
                tr("world.avoid_blocks_tip"));

        pushButton = row(PAD, row3Y, columnWidth, tr("world.avoid_players"),
                UiIcons.BEHAVIOR_PUSH, () -> { WorldSystem.avoidPlayers = !WorldSystem.avoidPlayers; WorldSystem.save(); syncLocks(); },
                tr("world.avoid_players_tip"));
        pushRadiusValue = value(rightColumn + columnWidth - compactFieldWidth, row3Y, compactFieldWidth,
                -WorldSystem.MAX_PLAYER_RADIUS, WorldSystem.MAX_PLAYER_RADIUS, 1, () -> WorldSystem.playerRadius,
                v -> { WorldSystem.playerRadius = (int)Math.round(v); WorldSystem.save(); }, tr("world.push_radius_tip"));

        environmentButton = row(PAD, row4Y, columnWidth, tr("world.environment"),
                UiIcons.WORLD_ENVIRONMENT, () -> { WorldSystem.environmentEnabled = !WorldSystem.environmentEnabled; WorldSystem.save(); },
                tr("world.environment_tip"));
        environmentConfigButton = addRenderableWidget(new UiButton(px(rightColumn), py(row4Y), columnWidth, rowHeight,
                tr("world.environment_config"), UiIcons.PARAM_DENSITY, UiButton.Style.BUTTON,
                () -> { cancelFocusedValue(); minecraft.setScreen(new WorldEnvironmentScreen(this)); })
                .accent(accent).tip(tr("world.environment_config_tip")));

        // Shared footer: presets + map planner entry + status summary
        int plannerSize = showFooter ? Math.min(28, Math.max(22, panelH - secondRuleY - 12)) : 22;
        plannerX = panelW - PAD - plannerSize;
        presetY = secondRuleY + 5;
        statusY = panelH - 16;
        if (showFooter) {
            int presetSize = 14;
            int presetLabelW = minecraft.font.width(tr("world.presets"));
            int firstPreset = PAD + presetLabelW + 8;
            int presetStep = 20;
            for (var preset : PerformancePreset.values()) {
                addRenderableWidget(new PresetButton(px(firstPreset + preset.ordinal() * presetStep),
                        py(presetY), presetSize, preset, () -> {
                            WorldSystem.togglePreset(preset);
                            syncLocks();
                        }));
            }
            presetNameX = firstPreset + PerformancePreset.values().length * presetStep + 4;
            addRenderableWidget(new PlannerEntryButton(px(plannerX), py(panelH - 7 - plannerSize), plannerSize,
                    () -> MapPlannerScreen.open(this)));
        }

        displayedEnvironmentPercent = -1;
        updateTabVisibility();
        syncLocks();
    }

    private void switchPage(int target) {
        if (page == target) return;
        cancelFocusedValue();
        setFocused(null);
        page = target;
        updateTabVisibility();
    }

    private void updateTabVisibility() {
        boolean core = page == 0;
        if (coreTab != null) coreTab.setSelected(core);
        if (visualsTab != null) visualsTab.setSelected(!core);

        systemButton.visible = core;
        originalButton.visible = core;
        activityButton.visible = core;
        radiusValue.visible = core;
        standingValue.visible = core;
        totalValue.visible = core;
        budgetValue.visible = core;
        visibleRadiusValue.visible = core;

        shadowButton.visible = !core;
        equipmentButton.visible = !core;
        footstepsButton.visible = !core;
        avoidButton.visible = !core;
        pushButton.visible = !core;
        pushRadiusValue.visible = !core;
        environmentButton.visible = !core;
        environmentConfigButton.visible = !core;
    }

    private void syncLocks() {
        if (radiusValue == null) return;
        boolean locked = WorldSystem.performancePreset() != null;
        String presetReason = tr("world.preset_lock");
        systemButton.lock(locked, presetReason);
        shadowButton.lock(locked, presetReason);
        activityButton.lock(locked, presetReason);
        originalButton.lock(locked, presetReason);
        avoidButton.lock(locked, presetReason);
        pushButton.lock(locked, presetReason);
        environmentButton.lock(locked, presetReason);
        footstepsButton.lock(locked, presetReason);
        String activeReason = locked ? presetReason : tr("world.active_locked");
        radiusValue.lock(locked || !WorldSystem.activeEnabled, activeReason);
        visibleRadiusValue.lock(locked, presetReason);
        budgetValue.lock(locked || !WorldSystem.activeEnabled, activeReason);
        String countReason = locked ? presetReason : tr("world.original_locked");
        totalValue.lock(locked || WorldSystem.useEmitterCounts, countReason);
        standingValue.lock(locked || WorldSystem.useEmitterCounts, countReason);
    }

    private UiButton row(int x, int y, int w, String label, int icon, UiButton.Press press, String tip) {
        UiButton button = new UiButton(px(x), py(y), w, rowHeight, label, icon,
                UiButton.Style.ROW, false, true, press).accent(accent).tip(tip);
        addRenderableWidget(button);
        return button;
    }

    private UiValue value(int x, int y, int w, double min, double max, double step,
                          java.util.function.DoubleSupplier getter, java.util.function.DoubleConsumer setter, String tip) {
        UiValue value = new UiValue(px(x), py(y), w, rowHeight, min, max, step, getter, setter, 0, w < 68).tip(tip);
        addRenderableWidget(value);
        return value;
    }

    private void setActiveRadius(double value) {
        boolean usedView = WorldSystem.viewPrioritizedActivity();
        WorldSystem.activeRadius = (int)Math.round(value);
        WorldSystem.save();
        if (!usedView && WorldSystem.viewPrioritizedActivity()) {
            SystemToast.addOrUpdate(minecraft.getToasts(), VIEW_ACTIVITY_NOTICE,
                    Component.translatable("bustling.world.active"), Component.translatable("bustling.world.camera_exclusion_notice"));
        }
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        systemButton.setSelected(WorldSystem.enabled);
        shadowButton.setSelected(WorldSystem.shadows);
        activityButton.setSelected(WorldSystem.activeEnabled);
        originalButton.setSelected(WorldSystem.useEmitterCounts);
        avoidButton.setSelected(WorldSystem.avoidBlocks);
        pushButton.setSelected(WorldSystem.avoidPlayers);
        environmentButton.setSelected(WorldSystem.environmentEnabled);
        footstepsButton.setSelected(WorldSystem.footsteps);
        equipmentButton.setSelected(WorldSystem.showEquipment);
        int percent = WorldSystem.enabled && WorldSystem.environmentEnabled ? WorldSystem.environmentPercent() : -1;
        if (percent != displayedEnvironmentPercent) {
            displayedEnvironmentPercent = percent;
            environmentButton.setLabel(percent < 0 ? tr("world.environment") : tr("world.environment_percent", percent));
        }
        syncLocks();

        int labelInset = (rowHeight - 8) / 2;
        if (page == 0) {
            label(gg, tr("world.active_radius_short"), UiIcons.WORLD_ACTIVE, rightColumn, row2Y + labelInset, compactFieldWidth);
            label(gg, panelW < 280 ? tr("common.stand_short") : tr("common.stand_ratio"), UiIcons.WORLD_STAND, PAD, row3Y + labelInset, compactFieldWidth);
            label(gg, tr("common.people"), UiIcons.STAT_PEOPLE, rightColumn, row3Y + labelInset, fieldWidth);
            label(gg, tr("world.cpu_budget"), UiIcons.WORLD_CPU, PAD, row4Y + labelInset, compactFieldWidth);
            label(gg, tr("world.visible_radius_short"), UiIcons.WORLD_SHADOW, rightColumn, row4Y + labelInset, compactFieldWidth);
        } else {
            label(gg, panelW < 260 ? tr("common.radius") : tr("world.push_radius"), UiIcons.BEHAVIOR_PUSH, rightColumn, row3Y + labelInset, compactFieldWidth);
        }

        if (showFooter) {
            UiKit.rule(gg, px(PAD), py(secondRuleY), panelW - 2 * PAD);
            Font font = Minecraft.getInstance().font;
            UiKit.text(gg, tr("world.presets"), px(PAD), py(presetY + 3), UiTheme.muted);
            PerformancePreset preset = WorldSystem.performancePreset();
            String presetLabel = preset == null ? tr("world.preset_custom") : tr("world.preset_" + preset.key());
            int presetColor = preset == null ? UiTheme.dim : (0xff000000 | preset.color);
            int maxPresetNameW = plannerX - presetNameX - 8;
            if (maxPresetNameW >= 18) {
                UiKit.text(gg, UiKit.ellipsis(font, presetLabel, maxPresetNameW), px(presetNameX), py(presetY + 3), presetColor);
            }

            String state = !WorldSystem.enabled ? tr("world.disabled") : WorldSystem.activeEnabled
                    ? tr(WorldSystem.viewPrioritizedActivity() ? "world.view_active_radius" : "common.active_radius",
                            WorldSystem.activeRadius) : tr("world.static");
            String budget = tr("common.planned", WorldSystem.totalPlanned());
            int rightLimit = plannerX - 8;
            int budgetWidth = font.width(budget);
            int stateMaxW = Math.max(0, rightLimit - PAD - budgetWidth - 10);
            state = UiKit.ellipsis(font, state, stateMaxW);
            UiKit.text(gg, state, px(PAD), py(statusY), WorldSystem.enabled ? UiTheme.muted : UiTheme.dim);
            UiKit.textRight(gg, budget, px(rightLimit), py(statusY), UiTheme.dim);
        }
    }

    private void label(GuiGraphics gg, String label, int icon, int x, int y, int valueWidth) {
        Font font = Minecraft.getInstance().font;
        int space = columnWidth - valueWidth - 3;
        int labelX = x + 1;
        if (font.width(label) + 16 <= space) {
            UiKit.icon(gg, icon, px(labelX), py(y - 2), UiTheme.muted);
            labelX += 16;
            space -= 16;
        }
        UiKit.text(gg, UiKit.ellipsis(font, label, space), px(labelX), py(y), UiTheme.muted);
    }
}
