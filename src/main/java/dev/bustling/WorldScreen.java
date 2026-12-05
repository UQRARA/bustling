package dev.bustling;

import static dev.bustling.Texts.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** Client-only crowd controls, using the handoff's native 12px pixel UI. */
public final class WorldScreen extends UiScreen {
    private final Screen parent;
    private UiButton systemButton, shadowButton, activityButton, originalButton, avoidButton, pushButton, environmentButton;
    private UiValue radiusValue, totalValue, standingValue, pushRadiusValue;
    private static final int W = FRAME_W, H = FRAME_H;
    private static final SystemToast.SystemToastIds VIEW_ACTIVITY_NOTICE = SystemToast.SystemToastIds.PERIODIC_NOTIFICATION;
    private int columnWidth, rightColumn, fieldWidth;
    private int firstY, secondY, thirdY, fourthY, secondRuleY, footerY, behaviorY, rowHeight;
    private int radiusWidth, standingWidth;
    private int displayedEnvironmentPercent;
    private boolean showFooter;
    private UiButton footstepsButton, equipmentButton;
    private UiValue budgetValue, visibleRadiusValue;
    private int radiusGroupWidth;
    private int soundY, plannerX;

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

    @Override protected void resetDefaults(){WorldSystem.resetDefaults();syncLocks();}
    @Override protected String resetTip(){return tr("world.reset");}
    @Override protected boolean canReset() { return WorldSystem.performancePreset() == null; }
    @Override protected String resetLockReason() { return tr("world.preset_lock"); }
    @Override protected int addHeaderTools(int x) {
        addHeaderButton(x, UiIcons.LAYERS, tr("filter.title"), () -> minecraft.setScreen(new LayoutFilterScreen(this)));
        x -= HEADER_BUTTON_W + HEADER_GAP;
        addHeaderButton(x, UiIcons.WORLD_BEHAVIOR, tr("world.behavior"), () -> minecraft.setScreen(new CrowdBehaviorScreen(this)));
        return x - HEADER_BUTTON_W - HEADER_GAP;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 1 && x >= environmentButton.getX() && x < environmentButton.getX() + environmentButton.getWidth()
                && y >= environmentButton.getY() && y < environmentButton.getY() + environmentButton.getHeight()) {
            cancelFocusedValue();
            minecraft.setScreen(new WorldEnvironmentScreen(this));
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override protected void buildWidgets() {
        // Screen GUI width may be only 320; UiScreen reserves a 6px outer margin.
        // Work from its actual rectangle so the right-hand controls remain inside it.
        columnWidth = Math.max(28, (panelW - 26) / 2);
        rightColumn = 8 + columnWidth + 10;
        // Seven digits must fit between both step arrows at compact GUI scales.
        fieldWidth = Math.min(74, Math.min(columnWidth - 18, Math.max(68, columnWidth - 44)));
        radiusWidth = Math.min(56, fieldWidth);
        standingWidth = Math.min(50, fieldWidth);
        showFooter = panelH >= 182;
        secondRuleY = panelH - 31;
        footerY = panelH - 19;
        int bodyBottom = showFooter ? secondRuleY - 4 : panelH - 12;
        int rowPitch = ForgeJdk.clamp((bodyBottom - 26) / 7, 12, 22);
        rowHeight = Math.min(18, rowPitch);
        firstY = Math.min(58, bodyBottom - 6 * rowPitch - rowHeight);
        secondY = firstY + rowPitch;
        thirdY = secondY + rowPitch;
        fourthY = thirdY + rowPitch;
        behaviorY = fourthY + rowPitch;
        soundY = behaviorY + 2 * rowPitch;
        boolean narrow = panelW < 280;
        systemButton = row(8, firstY, columnWidth, narrow ? tr("world.system_short") : tr("world.system"), UiIcons.WORLD_POWER,
                () -> WorldSystem.setEnabled(!WorldSystem.enabled),
                tr("world.system_tip"));
        shadowButton = row(rightColumn, firstY, columnWidth, narrow ? tr("world.shadows_short") : tr("world.shadows"), UiIcons.WORLD_SHADOW,
                () -> { WorldSystem.shadows = !WorldSystem.shadows; WorldSystem.save(); },
                tr("world.shadows_tip"));
        activityButton = row(8, secondY, columnWidth, narrow ? tr("world.active_short") : tr("world.active"), UiIcons.WORLD_ACTIVE,
                () -> { WorldSystem.activeEnabled = !WorldSystem.activeEnabled; WorldSystem.save(); syncLocks(); },
                tr("world.active_tip"));
        radiusGroupWidth = (columnWidth - 4) / 2;
        int compactWidth = Math.min(47, radiusGroupWidth - 13);
        int nextRadius = rightColumn + radiusGroupWidth + 4;
        radiusValue = radiusField(rightColumn + radiusGroupWidth - compactWidth, compactWidth,
                1, WorldSystem.MAX_ACTIVE_RADIUS, () -> WorldSystem.activeRadius,
                this::setActiveRadius,
                tr("world.radius_tip"));
        visibleRadiusValue = radiusField(nextRadius + radiusGroupWidth - compactWidth, compactWidth,
                WorldSystem.MIN_VISIBLE_RADIUS, WorldSystem.MAX_VISIBLE_RADIUS, () -> WorldSystem.visibleRadius,
                v -> { WorldSystem.visibleRadius = (int)Math.round(v); WorldSystem.save(); },
                tr("world.visible_radius_tip"));
        originalButton = row(8, thirdY, columnWidth, tr("world.original"), UiIcons.PARAM_DENSITY,
                () -> { WorldSystem.useEmitterCounts = !WorldSystem.useEmitterCounts; WorldSystem.save(); syncLocks(); },
                tr("world.original_tip"));
        totalValue = value(rightColumn + columnWidth - fieldWidth, thirdY, fieldWidth, 0, 1000000, 16,
                () -> WorldSystem.maxTotal,
                v -> WorldSystem.setMaxTotal((int)Math.round(v)),
                tr("world.cap_tip"));
        standingValue = value(8 + columnWidth - standingWidth, fourthY, standingWidth, 0, 100, 5,
                () -> WorldSystem.effectiveStandingFraction() * 100,
                v -> WorldSystem.setStandingFraction(v / 100.0),
                tr("world.idle_tip"));
        pushRadiusValue = value(rightColumn + columnWidth - radiusWidth, behaviorY, radiusWidth, -WorldSystem.MAX_PLAYER_RADIUS, WorldSystem.MAX_PLAYER_RADIUS, 1,
                () -> WorldSystem.playerRadius,
                v -> { WorldSystem.playerRadius = (int)Math.round(v); WorldSystem.save(); },
                tr("world.push_radius_tip"));
        avoidButton = row(rightColumn, fourthY, columnWidth, tr("world.avoid_blocks"), UiIcons.BEHAVIOR_AVOID,
                () -> { WorldSystem.avoidBlocks = !WorldSystem.avoidBlocks; WorldSystem.save(); },
                tr("world.avoid_blocks_tip"));
        pushButton = row(8, behaviorY, columnWidth, tr("world.avoid_players"), UiIcons.BEHAVIOR_PUSH,
                () -> { WorldSystem.avoidPlayers = !WorldSystem.avoidPlayers; WorldSystem.save(); syncLocks(); },
                tr("world.avoid_players_tip"));
        environmentButton = row(8, behaviorY + rowPitch, columnWidth, tr("world.environment"), UiIcons.WORLD_ENVIRONMENT,
                () -> { WorldSystem.environmentEnabled = !WorldSystem.environmentEnabled; WorldSystem.save(); },
                tr("world.environment_tip"));
        int pairedWidth = (columnWidth - 4) / 2;
        footstepsButton = row(rightColumn, behaviorY + rowPitch, pairedWidth, tr("world.footsteps_short"), UiIcons.WORLD_SOUND,
                () -> { WorldSystem.footsteps = !WorldSystem.footsteps; WorldSystem.save(); },
                tr("world.footsteps_tip"));
        equipmentButton = row(rightColumn + pairedWidth + 4, behaviorY + rowPitch, columnWidth - pairedWidth - 4,
                tr("equipment.button"), UiIcons.EQUIPMENT,
                () -> { WorldSystem.showEquipment = !WorldSystem.showEquipment; WorldSystem.save(); },
                tr("world.equipment_tip"));
        budgetValue = value(8 + columnWidth - radiusWidth, soundY, radiusWidth, 1, WorldSystem.MAX_NAVIGATION_BUDGET, 1,
                () -> WorldSystem.navigationBudget,
                v -> { WorldSystem.navigationBudget = (int)Math.round(v); WorldSystem.save(); },
                tr("world.cpu_budget_tip"));
        int plannerSize = showFooter ? 30 : Math.min(28, rowHeight + 8);
        plannerX = panelW - 8 - plannerSize;
        int presetSize = Math.min(14, rowHeight);
        int firstPreset = rightColumn + 6;
        int presetStep = Math.min(24, (plannerX - firstPreset - presetSize - 4) / 2);
        for (var preset : PerformancePreset.values()) {
            addRenderableWidget(new PresetButton(px(firstPreset + preset.ordinal() * presetStep),
                    py(soundY + (rowHeight - presetSize) / 2), presetSize, preset, () -> {
                        WorldSystem.togglePreset(preset);
                        syncLocks();
                    }));
        }
        addRenderableWidget(new PlannerEntryButton(px(plannerX), py(soundY), plannerSize,
                () -> MapPlannerScreen.open(this)));
        displayedEnvironmentPercent = -1;
        syncLocks();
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
        addRenderableWidget(button); return button;
    }
    private UiValue value(int x, int y, int w, double min, double max, double step,
                          java.util.function.DoubleSupplier getter, java.util.function.DoubleConsumer setter, String tip) {
        UiValue value = new UiValue(px(x), py(y), w, rowHeight, min, max, step, getter, setter, 0).tip(tip);
        addRenderableWidget(value); return value;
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

    private UiValue radiusField(int x, int width, int min, int max,
                                java.util.function.DoubleSupplier getter, java.util.function.DoubleConsumer setter, String tip) {
        return addRenderableWidget(new UiValue(px(x), py(secondY), width, rowHeight,
                min, max, 1, getter, setter, 0, true).tip(tip));
    }

    private void radiusLabel(GuiGraphics graphics, String text, int icon, int x, UiValue field, int y) {
        int available = field.getX() - px(x) - 2;
        if (minecraft.font.width(text) <= available) UiKit.text(graphics, text, px(x), py(y), UiTheme.muted);
        else UiKit.icon(graphics, icon, px(x), py(y - 2), UiTheme.muted);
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
        radiusLabel(gg, tr("world.active_radius_short"), UiIcons.WORLD_ACTIVE, rightColumn, radiusValue, secondY + labelInset);
        radiusLabel(gg, tr("world.visible_radius_short"), UiIcons.WORLD_SHADOW,
                rightColumn + radiusGroupWidth + 4, visibleRadiusValue, secondY + labelInset);
        label(gg, tr("common.people"), UiIcons.STAT_PEOPLE, rightColumn, thirdY + labelInset, fieldWidth);
        label(gg, panelW < 280 ? tr("common.stand_short") : tr("common.stand_ratio"), UiIcons.WORLD_STAND, 8, fourthY + labelInset, standingWidth);
        label(gg, panelW < 260 ? tr("common.radius") : tr("world.push_radius"), UiIcons.BEHAVIOR_PUSH, rightColumn, behaviorY + labelInset, radiusWidth);
        label(gg, tr("world.cpu_budget"), UiIcons.WORLD_CPU, 8, soundY + labelInset, radiusWidth);
        if (showFooter) {
            UiKit.rule(gg, px(8), py(secondRuleY), plannerX - 14);
            String state = !WorldSystem.enabled ? tr("world.disabled") : WorldSystem.activeEnabled
                    ? tr(WorldSystem.viewPrioritizedActivity() ? "world.view_active_radius" : "common.active_radius",
                            WorldSystem.activeRadius) : tr("world.static");
            String budget = tr("common.planned", WorldSystem.totalPlanned());
            int budgetWidth = Minecraft.getInstance().font.width(budget);
            state = UiKit.ellipsis(Minecraft.getInstance().font, state, Math.max(0, panelW - 26 - budgetWidth));
            UiKit.text(gg, state, px(8), py(footerY), WorldSystem.enabled ? UiTheme.muted : UiTheme.dim);
            UiKit.textRight(gg, budget, px(panelW - 8), py(footerY), UiTheme.dim);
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
