package dev.bustling;

import static dev.bustling.Texts.tr;

import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Client-only crowd controls, with two tabs and a side-gear compatibility view. */
public final class WorldScreen extends UiScreen {
    private static final int W = FRAME_W, H = FRAME_H;
    private static final SystemToast.SystemToastId VIEW_ACTIVITY_NOTICE = new SystemToast.SystemToastId();
    private static final ResourceLocation TEX_HARDWARE = ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/world_hardware.png");
    private static int lastTab;
    private int page = lastTab;

    private final Screen parent;
    private UiButton coreTab, visualsTab, detailButton;
    private final ModSupportTab support = new ModSupportTab();
    private UiButton systemButton, shadowButton, activityButton, originalButton, avoidButton, pushButton;
    private UiButton environmentButton, environmentConfigButton, footstepsButton, equipmentButton;
    private UiButton ragdollButton, serverComputeButton;
    private UiValue radiusValue, visibleRadiusValue, totalValue, standingValue, budgetValue, pushRadiusValue;

    private UiRect leftCard = UiRect.EMPTY;
    private UiRect rightCard = UiRect.EMPTY;
    private UiRect[] leftRows = new UiRect[0];
    private UiRect[] rightRows = new UiRect[0];
    private UiRect footerRule = UiRect.EMPTY;
    private UiRect presetBand = UiRect.EMPTY;
    private UiRect statusBand = UiRect.EMPTY;
    private int fieldWidth, compactFieldWidth, rowHeight, presetNameX, plannerLeftX;
    private int displayedEnvironmentPercent;
    private boolean showFooter;
    private static final int LEVER_SPACE = 52;
    private float leverDegrees = targetLeverDegrees();
    private long lastOverlayMs;
    private final float[] gearAngles = { (float)Math.PI / 8, 0, (float)Math.PI / 8 };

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

    // Reserve the swing once so toggling the HUD never moves the controls.
    @Override protected int outerMarginLeft() { return Math.clamp(width - W - LEVER_SPACE, 18, 46); }
    @Override protected int outerMarginRight() { return Math.clamp(width - 18 - 278, 24, LEVER_SPACE); }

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

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (page == 2 && support.mouseScrolled(x, y, dx, dy)) return true;
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            int hitGear = hitLeftGear(x, y);
            if (hitGear == 0) { switchPage(0); ToolSounds.gear(); return true; }
            if (hitGear == 1) { switchPage(1); ToolSounds.gear(); return true; }
            if (hitGear == 2) { switchPage(page == 2 ? lastTab : 2); ToolSounds.gear(); return true; }
            if (overRightLever(x, y)) {
                cancelFocusedValue();
                WorldSystem.setEnabled(!WorldSystem.enabled);
                syncLocks();
                ToolSounds.gear();
                return true;
            }
        }
        if (button == 1 && overRightLever(x, y)) {
            cancelFocusedValue();
            ModPerfHud.toggle();
            ToolSounds.gear();
            return true;
        }
        if (button == 1 && environmentButton != null && environmentButton.visible && environmentButton.active
                && x >= environmentButton.getX() && x < environmentButton.getX() + environmentButton.getWidth()
                && y >= environmentButton.getY() && y < environmentButton.getY() + environmentButton.getHeight()) {
            cancelFocusedValue();
            minecraft.setScreen(new WorldEnvironmentScreen(this));
            return true;
        }
        if (page == 2 && support.mouseClicked(x, y, button)) return true;
        return super.mouseClicked(x, y, button);
    }

    private int leftGearEdgeX() { return Math.max(16, left); }

    private int leftGearY(int idx) {
        return switch (idx) {
            case 0 -> top + 53;
            case 1 -> top + 78;
            default -> top + 103;
        };
    }

    private int leftGearSize(int idx) { return idx == 1 ? 32 : 24; }

    private int hitLeftGear(double mx, double my) {
        int edgeX = leftGearEdgeX();
        for (int i = 0; i < 3; i++) {
            int half = leftGearSize(i) / 2;
            int cy = leftGearY(i);
            if (mx >= edgeX - half - 2 && mx <= edgeX + 2 && my >= cy - half && my <= cy + half) return i;
        }
        return -1;
    }

    private static float targetLeverDegrees() {
        return ModPerfHud.isVisible() ? 45f : WorldSystem.enabled ? 15f : 0f;
    }

    private int rightLeverEdgeX() { return left + panelW - 1; }
    private float leverScale() {
        return Math.min(1f, (width - rightLeverEdgeX() - 4f) / (LEVER_SPACE - 4f));
    }
    private int rightLeverPivotY() { return top + 48; }

    private boolean overRightLever(double mx, double my) {
        int rx = rightLeverEdgeX(), py = rightLeverPivotY();
        if (mx >= rx && mx <= rx + 14 && my >= py - 14 && my <= py + 56) return true;
        // Transform the cursor back into the handle's local space, including during the swing.
        double dx = mx - rx - 3, dy = my - py;
        double radians = Math.toRadians(leverDegrees);
        double cos = Math.cos(radians), sin = Math.sin(radians);
        double x = (dx * cos - dy * sin) / leverScale();
        double y = (dx * sin + dy * cos) / leverScale();
        return mx >= rx && x >= -7 && x <= 13 && y >= -9 && y <= 59;
    }

    @Override protected void buildWidgets() {
        boolean narrow = panelW < 280;
        UiRect area = bodyRect;
        boolean compact = area.h() < 136;

        int tabH = compact ? 14 : UiMetrics.TAB_H;
        UiRect tabBar = area.topSlice(tabH);
        area = area.trimTop(tabH, compact ? 3 : 5);
        UiRect[] tabCols = tabBar.columns(2, UiMetrics.GAP);

        coreTab = addRenderableWidget(new UiButton(tabCols[0].x(), tabCols[0].y(), tabCols[0].w(), tabCols[0].h(),
                tr("world.tab_core"), UiIcons.WORLD_ACTIVE, UiButton.Style.TAB, () -> switchPage(0))
                .accent(accent).tip(tr("world.tab_core_tip")));
        visualsTab = addRenderableWidget(new UiButton(tabCols[1].x(), tabCols[1].y(), tabCols[1].w(), tabCols[1].h(),
                tr("world.tab_visuals"), UiIcons.WORLD_BEHAVIOR, UiButton.Style.TAB, () -> switchPage(1))
                .accent(accent).tip(tr("world.tab_visuals_tip")));

        detailButton = null;
        showFooter = area.h() >= 116;
        if (showFooter) {
            UiRect footerArea = area.bottomSlice(30);
            area = area.trimBottom(30, 3);
            footerRule = area.bottomSlice(2);
            area = area.trimBottom(2, 4);

            int plannerSize = Math.min(28, Math.max(22, footerArea.h() - 2));
            UiRect plannerRect = footerArea.rightSlice(plannerSize).center(plannerSize, plannerSize);
            plannerLeftX = plannerRect.x();
            addRenderableWidget(new PlannerEntryButton(plannerRect.x(), plannerRect.y(), plannerSize,
                    () -> MapPlannerScreen.open(this)));

            UiRect footerLeft = footerArea.trimRight(plannerSize, UiMetrics.GAP);
            presetBand = footerLeft.topSlice(15);
            statusBand = footerLeft.bottomSlice(11);

            int presetSize = 14;
            int presetLabelW = minecraft.font.width(tr("world.presets"));
            int firstPresetX = presetBand.x() + presetLabelW + 7;
            int presetStep = 20;
            for (var preset : PerformancePreset.values()) {
                addRenderableWidget(new PresetButton(firstPresetX + preset.ordinal() * presetStep,
                        presetBand.y(), presetSize, preset, () -> {
                            WorldSystem.togglePreset(preset);
                            syncLocks();
                        }));
            }
            presetNameX = firstPresetX + PerformancePreset.values().length * presetStep + 4;
            int w = Math.min(91, presetBand.right() - presetNameX);
            if (w >= 46) detailButton = detail(presetBand.right() - w, presetBand.y(), w, presetBand.h());
        } else {
            footerRule = UiRect.EMPTY;
            presetBand = UiRect.EMPTY;
            statusBand = UiRect.EMPTY;
            plannerLeftX = area.right();
        }

        support.layout(area);
        UiRect[] cols = area.columns(2, UiMetrics.GAP);
        leftCard = cols[0];
        rightCard = cols[1];

        UiRect leftInner = leftCard.inset(5, 4);
        UiRect rightInner = rightCard.inset(5, 4);
        int rowGap = leftInner.h() >= 96 ? 3 : 2;
        leftRows = leftInner.rows(5, rowGap);
        rightRows = rightInner.rows(5, rowGap);
        rowHeight = Math.min(UiMetrics.ROW_H, Math.max(12, leftRows[0].h()));

        fieldWidth = Math.clamp(leftInner.w() - 56, 48, 72);
        compactFieldWidth = Math.clamp(leftInner.w() - 62, 42, 56);

        // Tab 0: Core switches, caps, simulation ranges, CPU budget
        systemButton = row(leftRows[0], narrow ? tr("world.system_short") : tr("world.system"),
                UiIcons.WORLD_POWER, () -> WorldSystem.setEnabled(!WorldSystem.enabled), tr("world.system_tip"));
        originalButton = row(rightRows[0], tr("world.original"),
                UiIcons.PARAM_DENSITY, () -> { WorldSystem.useEmitterCounts = !WorldSystem.useEmitterCounts; WorldSystem.save(); syncLocks(); },
                tr("world.original_tip"));

        activityButton = row(leftRows[1], narrow ? tr("world.active_short") : tr("world.active"),
                UiIcons.WORLD_ACTIVE, () -> { WorldSystem.activeEnabled = !WorldSystem.activeEnabled; WorldSystem.save(); syncLocks(); },
                tr("world.active_tip"));
        radiusValue = value(rightRows[1], compactFieldWidth,
                1, WorldSystem.MAX_ACTIVE_RADIUS, 1, () -> WorldSystem.activeRadius, this::setActiveRadius, tr("world.radius_tip"));

        standingValue = value(leftRows[2], compactFieldWidth,
                0, 100, 5, () -> ClientBehavior.remote == null ? WorldSystem.effectiveStandingFraction() * 100 : ClientBehavior.remote.standingPercent,
                v -> {
                    if (ClientBehavior.locked()) return;
                    if (ClientBehavior.remote == null) WorldSystem.setStandingFraction(v / 100.0);
                    else { ClientBehavior.remote.standingPercent = (int)Math.round(v); ClientBehavior.save(); }
                },
                tr("world.idle_tip"));
        totalValue = value(rightRows[2], fieldWidth,
                0, 1000000, 16, () -> WorldSystem.maxTotal, v -> WorldSystem.setMaxTotal((int) Math.round(v)), tr("world.cap_tip"));

        budgetValue = value(leftRows[3], compactFieldWidth,
                1, WorldSystem.MAX_NAVIGATION_BUDGET, 1, () -> WorldSystem.navigationBudget,
                v -> { WorldSystem.navigationBudget = (int) Math.round(v); WorldSystem.save(); }, tr("world.cpu_budget_tip"));
        visibleRadiusValue = value(rightRows[3], compactFieldWidth,
                WorldSystem.MIN_VISIBLE_RADIUS, WorldSystem.MAX_VISIBLE_RADIUS, 1, () -> WorldSystem.visibleRadius,
                v -> { WorldSystem.visibleRadius = (int) Math.round(v); WorldSystem.save(); }, tr("world.visible_radius_tip"));

        // Tab 1: Visuals, audio, avoidance, player & environment
        shadowButton = row(leftRows[0], narrow ? tr("world.shadows_short") : tr("world.shadows"),
                UiIcons.WORLD_SHADOW, () -> { WorldSystem.shadows = !WorldSystem.shadows; WorldSystem.save(); }, tr("world.shadows_tip"));
        equipmentButton = row(rightRows[0], tr("equipment.button"),
                UiIcons.EQUIPMENT, () -> { WorldSystem.showEquipment = !WorldSystem.showEquipment; WorldSystem.save(); },
                tr("world.equipment_tip"));

        footstepsButton = row(leftRows[1], narrow ? tr("world.footsteps_short") : tr("world.footsteps"),
                UiIcons.WORLD_SOUND, () -> { WorldSystem.footsteps = !WorldSystem.footsteps; WorldSystem.save(); }, tr("world.footsteps_tip"));
        avoidButton = row(rightRows[1], tr("world.avoid_blocks"),
                UiIcons.BEHAVIOR_AVOID, () -> { WorldSystem.avoidBlocks = !WorldSystem.avoidBlocks; WorldSystem.save(); },
                tr("world.avoid_blocks_tip"));

        pushButton = row(leftRows[2], tr("world.avoid_players"),
                UiIcons.BEHAVIOR_PUSH, () -> { WorldSystem.avoidPlayers = !WorldSystem.avoidPlayers; WorldSystem.save(); syncLocks(); },
                tr("world.avoid_players_tip"));
        pushRadiusValue = value(rightRows[2], compactFieldWidth,
                -WorldSystem.MAX_PLAYER_RADIUS, WorldSystem.MAX_PLAYER_RADIUS, 1, () -> WorldSystem.playerRadius,
                v -> { WorldSystem.playerRadius = (int) Math.round(v); WorldSystem.save(); }, tr("world.push_radius_tip"));

        environmentButton = row(leftRows[3], tr("world.environment"),
                UiIcons.WORLD_ENVIRONMENT, ClientBehavior::toggleEnvironment,
                tr("world.environment_tip"));
        UiRect envCfgRow = rightRows[3];
        environmentConfigButton = addRenderableWidget(new UiButton(envCfgRow.x(), envCfgRow.y() + (envCfgRow.h() - rowHeight) / 2,
                envCfgRow.w(), rowHeight, tr("world.environment_config"), UiIcons.PARAM_DENSITY, UiButton.Style.BUTTON,
                () -> { cancelFocusedValue(); minecraft.setScreen(new WorldEnvironmentScreen(this)); })
                .accent(accent).tip(tr("world.environment_config_tip")));

        ragdollButton = row(leftRows[4], tr("world.ragdoll"),
                UiIcons.WORLD_BEHAVIOR, this::confirmToggleRagdoll, tr("world.ragdoll_tip"));
        serverComputeButton = row(rightRows[4], tr("world.server_compute"),
                UiIcons.WORLD_CPU, this::confirmToggleServerCompute, tr("world.server_compute_tip"));

        if (detailButton == null) detailButton = detail(leftRows[4].x(),leftRows[4].y(),leftRows[4].w(),rowHeight);
        displayedEnvironmentPercent = -1;
        updateTabVisibility();
        syncLocks();
    }

    private UiButton detail(int x, int y, int width, int height) {
        return addRenderableWidget(new UiButton(x,y,width,height,detailLabel(),-1,UiButton.Style.BUTTON, () -> {
            WorldSystem.detailRange = switch (WorldSystem.detailRange) { case 0 -> 32; case 32 -> 16; default -> 0; };
            WorldSystem.save();
            detailButton.setLabel(detailLabel());
        }).accent(accent).tip(tr("world.detail_tip")));
    }

    private String detailLabel() {
        return tr("world.detail_" + WorldSystem.detailRange);
    }

    private void switchPage(int target) {
        if (page == target) return;
        cancelFocusedValue();
        setFocused(null);
        page = target;
        if (page != 2) lastTab = page;
        updateTabVisibility();
    }

    private void updateTabVisibility() {
        boolean core = page == 0;
        if (coreTab != null) coreTab.setSelected(core);
        if (visualsTab != null) visualsTab.setSelected(page == 1);

        detailButton.visible = showFooter && detailButton.getY() == presetBand.y() || core;
        systemButton.visible = core;
        originalButton.visible = core;
        activityButton.visible = core;
        radiusValue.visible = core;
        standingValue.visible = core;
        totalValue.visible = core;
        budgetValue.visible = core;
        visibleRadiusValue.visible = core;

        shadowButton.visible = page == 1;
        equipmentButton.visible = page == 1;
        footstepsButton.visible = page == 1;
        avoidButton.visible = page == 1;
        pushButton.visible = page == 1;
        pushRadiusValue.visible = page == 1;
        environmentButton.visible = page == 1;
        environmentConfigButton.visible = page == 1;
        ragdollButton.visible = page == 1;
        serverComputeButton.visible = page == 1;
    }

    private void confirmToggleRagdoll() {
        cancelFocusedValue();
        if (WorldSystem.ragdollCombat) {
            WorldSystem.setRagdollCombat(false);
            syncLocks();
            return;
        }
        boolean local = WorldSystem.localWorld;
        var mode = local ? TwoStepConfirmScreen.Mode.LOCAL_RAGDOLL : TwoStepConfirmScreen.Mode.RAGDOLL;
        minecraft.setScreen(new TwoStepConfirmScreen(this, mode, () -> {
            if (WorldSystem.localWorld == local) WorldSystem.setRagdollCombat(true);
            syncLocks();
        }));
    }

    private String syncLockReason() {
        if (WorldSystem.localWorld) return tr("world.server_compute_local");
        var connection = minecraft.getConnection();
        if (connection == null || !connection.hasChannel(LayoutPayloads.ServerComputeState.TYPE)
                || !connection.hasChannel(LayoutPayloads.CrowdComputeSync.TYPE)) {
            return tr("world.sync_unavailable");
        }
        var commands = connection.getCommands().getRoot().getChild("bustling");
        if (commands == null || commands.getChild("servercompute") == null) return tr("world.sync_permission");
        return null;
    }

    private void confirmToggleServerCompute() {
        if (syncLockReason() != null) return;
        cancelFocusedValue();
        if (WorldSystem.serverComputeActive) {
            if (minecraft.player != null && minecraft.player.connection != null) {
                minecraft.player.connection.sendCommand("bustling servercompute off");
            }
            return;
        }
        minecraft.setScreen(new TwoStepConfirmScreen(this, TwoStepConfirmScreen.Mode.SERVER_COMPUTE, () -> {
            if (!WorldSystem.serverComputeActive && syncLockReason() == null && minecraft.player != null) {
                minecraft.player.connection.sendCommand("bustling servercompute on");
            }
        }));
    }

    private void syncLocks() {
        if (radiusValue == null) return;
        boolean locked = WorldSystem.performancePreset() != null;
        String presetReason = tr("world.preset_lock");
        if (detailButton != null) {
            detailButton.lock(locked, presetReason);
            String label = detailLabel();
            if (!detailButton.getMessage().getString().equals(label)) detailButton.setLabel(label);
        }
        systemButton.lock(false, presetReason);
        shadowButton.lock(locked, presetReason);
        activityButton.lock(locked, presetReason);
        originalButton.lock(locked, presetReason);
        avoidButton.lock(locked, presetReason);
        pushButton.lock(locked, presetReason);
        String environmentLock = ClientBehavior.locked() ? tr("world.behavior_permission") : presetReason;
        environmentButton.lock(locked || ClientBehavior.locked(), environmentLock);
        environmentConfigButton.lock(locked || ClientBehavior.locked(), environmentLock);
        footstepsButton.lock(locked, presetReason);
        String activeReason = locked ? presetReason : tr("world.active_locked");
        radiusValue.lock(locked || !WorldSystem.activeEnabled, activeReason);
        visibleRadiusValue.lock(locked, presetReason);
        budgetValue.lock(locked || !WorldSystem.activeEnabled, activeReason);
        String countReason = locked ? presetReason : tr("world.original_locked");
        totalValue.lock(locked || WorldSystem.useEmitterCounts, countReason);
        standingValue.lock(WorldSystem.serverComputeActive ? ClientBehavior.locked() : locked || WorldSystem.useEmitterCounts,
                WorldSystem.serverComputeActive ? tr("world.behavior_permission") : countReason);
        ragdollButton.tip(tr(WorldSystem.localWorld ? "world.ragdoll_local_tip" : "world.ragdoll_tip"));
        ragdollButton.lock(!WorldSystem.localWorld && (!WorldSystem.serverComputeActive || !WorldSystem.mayManageRagdolls),
                tr(WorldSystem.serverComputeActive ? "world.ragdoll_permission" : "world.ragdoll_sync_required"));
        String reason = syncLockReason();
        serverComputeButton.lock(reason != null, reason);
    }

    private UiButton row(UiRect r, String label, int icon, UiButton.Press press, String tip) {
        UiButton button = new UiButton(r.x(), r.y() + (r.h() - rowHeight) / 2, r.w(), rowHeight, label, icon,
                UiButton.Style.ROW, false, true, press).accent(accent).tip(tip);
        addRenderableWidget(button);
        return button;
    }

    private UiValue value(UiRect r, int w, double min, double max, double step,
                          java.util.function.DoubleSupplier getter, java.util.function.DoubleConsumer setter, String tip) {
        UiValue value = new UiValue(r.right() - w, r.y() + (r.h() - rowHeight) / 2, w, rowHeight,
                min, max, step, getter, setter, 0, w < 64).tip(tip);
        addRenderableWidget(value);
        return value;
    }

    private void setActiveRadius(double value) {
        boolean usedView = WorldSystem.viewPrioritizedActivity();
        WorldSystem.activeRadius = (int) Math.round(value);
        WorldSystem.save();
        if (!usedView && WorldSystem.viewPrioritizedActivity()) {
            SystemToast.addOrUpdate(minecraft.getToasts(), VIEW_ACTIVITY_NOTICE,
                    Component.translatable("bustling.world.active"), Component.translatable("bustling.world.camera_exclusion_notice"));
        }
    }

    private void drawStatus(GuiGraphics gg, UiRect row, String label, String value, int color) {
        int y = row.y() + row.h() / 2;
        int used = UiKit.badge(gg, font, row.right(), y - 5, value, UiStyle.accent(color));
        UiKit.text(gg, UiKit.ellipsis(font, label, Math.max(0, row.w() - used - 4)),
                row.x() + 2, y - 3, UiTheme.muted);
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        systemButton.setSelected(WorldSystem.enabled);
        shadowButton.setSelected(WorldSystem.shadows);
        activityButton.setSelected(WorldSystem.activeEnabled);
        originalButton.setSelected(WorldSystem.useEmitterCounts);
        avoidButton.setSelected(WorldSystem.avoidBlocks);
        pushButton.setSelected(WorldSystem.avoidPlayers);
        environmentButton.setSelected(ClientBehavior.environment());
        footstepsButton.setSelected(WorldSystem.footsteps);
        equipmentButton.setSelected(WorldSystem.showEquipment);
        ragdollButton.setSelected(WorldSystem.ragdollCombat);
        serverComputeButton.setSelected(WorldSystem.serverComputeActive);
        int percent = WorldSystem.enabled && ClientBehavior.environment() ? WorldSystem.environmentPercent() : -1;
        if (ClientBehavior.remote != null && minecraft.level != null && minecraft.player != null && percent >= 0)
            percent = (int)Math.round(100 * ClientBehavior.remote.target(minecraft.level, minecraft.player.blockPosition()));
        if (percent != displayedEnvironmentPercent) {
            displayedEnvironmentPercent = percent;
            environmentButton.setLabel(percent < 0 ? tr("world.environment") : tr("world.environment_percent", percent));
        }
        syncLocks();

        if (page == 2) support.drawContent(gg, mouseX, mouseY, accent);
        else {
            UiKit.sectionCard(gg, leftCard, -1);
            UiKit.sectionCard(gg, rightCard, -1);
        }

        if (page == 0) {
            if (showFooter && detailButton.getY() == presetBand.y()) drawStatus(gg, leftRows[4], tr("world.compute_source"),
                    tr(WorldSystem.serverComputeActive ? "world.compute_server" : "world.compute_client"),
                    WorldSystem.serverComputeActive ? 0x93ceaa : accent);
            drawStatus(gg, rightRows[4], tr("world.crowd_mode"),
                    tr(WorldSystem.ragdollCombat ? "perf.mode_ragdoll" : "world.mode_ghost"),
                    WorldSystem.ragdollCombat ? 0xe8b282 : accent);
            UiKit.labeledRow(gg, font, rightRows[1], compactFieldWidth, 4, UiIcons.WORLD_ACTIVE, tr("world.active_radius_short"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(gg, font, leftRows[2], compactFieldWidth, 4, UiIcons.WORLD_STAND, panelW < 280 ? tr("common.stand_short") : tr("common.stand_ratio"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(gg, font, rightRows[2], fieldWidth, 4, UiIcons.STAT_PEOPLE, tr("common.people"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(gg, font, leftRows[3], compactFieldWidth, 4, UiIcons.WORLD_CPU, tr("world.cpu_budget"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(gg, font, rightRows[3], compactFieldWidth, 4, UiIcons.WORLD_SHADOW, tr("world.visible_radius_short"), UiTheme.muted, UiTheme.muted);
        } else if (page == 1) {
            UiKit.labeledRow(gg, font, rightRows[2], compactFieldWidth, 4, UiIcons.BEHAVIOR_PUSH, panelW < 260 ? tr("common.radius") : tr("world.push_radius"), UiTheme.muted, UiTheme.muted);
        }

        if (showFooter) {
            UiKit.rule(gg, footerRule.x(), footerRule.y(), footerRule.w());
            Font font = Minecraft.getInstance().font;
            UiKit.text(gg, tr("world.presets"), presetBand.x(), presetBand.y() + 3, UiTheme.muted);
            PerformancePreset preset = WorldSystem.performancePreset();
            String presetLabel = preset == null ? tr("world.preset_custom") : tr("world.preset_" + preset.key());
            int presetColor = preset == null ? UiTheme.dim : UiStyle.orbit() ? UiTheme.text : (0xff000000 | preset.color);
            int maxPresetNameW = (detailButton.getY() == presetBand.y() ? detailButton.getX() : plannerLeftX) - presetNameX - 5;
            if (maxPresetNameW >= 18) {
                UiKit.text(gg, UiKit.ellipsis(font, presetLabel, maxPresetNameW), presetNameX, presetBand.y() + 3, presetColor);
            }

            String state = !WorldSystem.enabled ? tr("world.disabled") : WorldSystem.activeEnabled
                    ? tr(WorldSystem.viewPrioritizedActivity() ? "world.view_active_radius" : "common.active_radius",
                            WorldSystem.activeRadius) : tr("world.static");
            String budget = tr("common.planned", WorldSystem.totalPlanned());
            int budgetWidth = font.width(budget);
            int stateMaxW = Math.max(0, statusBand.w() - budgetWidth - 10);
            UiKit.text(gg, UiKit.ellipsis(font, state, stateMaxW), statusBand.x(), statusBand.y() + 2,
                    WorldSystem.enabled ? UiTheme.muted : UiTheme.dim);
            UiKit.textRight(gg, budget, statusBand.right(), statusBand.y() + 2, UiTheme.dim);
        }
    }

    @Override protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        long nowMs = Util.getMillis();
        if (lastOverlayMs == 0) lastOverlayMs = nowMs;
        float dt = Math.clamp((nowMs - lastOverlayMs) / 1000f, 0f, 0.1f);
        lastOverlayMs = nowMs;

        // ---- Left Edge: 3 continuously rotating BB-matched bronze gears (Small / LARGE / Small) ----
        var hardware = UiStyle.orbit() ? UiStyle.HARDWARE : TEX_HARDWARE;
        int leftX = leftGearEdgeX();
        int hoveredGear = hitLeftGear(mouseX, mouseY);
        if (page == 2) support.drawOverlay(gg, mouseX, mouseY);

        UiKit.fillA(gg, leftX + 1, top + 34, 2, 92, 0x1e242e, 235);
        UiKit.fillA(gg, leftX + 2, top + 36, 2, 2, 0xc7a57f, 220);
        UiKit.fillA(gg, leftX + 2, top + 122, 2, 2, 0xc7a57f, 220);

        try (var clip = UiScissor.push(gg, 0, 0, leftX + 1, height)) {
            for (int i = 0; i < 3; i++) {
                boolean over = hoveredGear == i;
                boolean large = (i == 1);
                int size = leftGearSize(i);
                int u = large ? 0 : 32;
                int cy = leftGearY(i);
                int cx = leftX - (over ? 2 : 0);

                float dir = (i == 1) ? -1.0f : 1.0f;
                float spd = (large ? 0.65f : 0.975f) * (over ? 1.5f : 1.0f);
                // Integrate speed changes so hovering never jumps to a different tooth.
                gearAngles[i] = (gearAngles[i] + dt * spd * dir) % (float) (2 * Math.PI);
                float angle = gearAngles[i];

                if (over) gg.setColor(1.12f, 1.08f, 1.04f, 1f);
                gg.pose().pushPose();
                gg.pose().translate(cx, cy, 0f);
                gg.pose().mulPose(Axis.ZP.rotation(angle));
                gg.blit(hardware, -size / 2, -size / 2, u, 0, size, size, 128, 64);
                gg.pose().popPose();
                if (over) gg.setColor(1f, 1f, 1f, 1f);

                int cCore = switch (i) {
                    case 0 -> (page == 0 ? 0xff75f3a2 : 0xff495969);
                    case 1 -> (page == 1 ? 0xff6fbaff : 0xff495969);
                    default -> (page == 2 ? 0xff75f3a2 : 0xff495969);
                };
                gg.fill(cx - 2, cy - 1, cx, cy + 1, cCore);
            }
            // Subtle fixed contact shadow where gears meet the left panel seam
            UiKit.fillA(gg, leftX - 3, top + 33, 3, 94, 0x0b0f16, 85);
        }
        gg.fill(leftX, top + 33, leftX + 1, top + 127, 0xff171b22);

        float target = targetLeverDegrees();
        leverDegrees += (target - leverDegrees) * (float) -Math.expm1(-dt * 18);
        if (Math.abs(target - leverDegrees) < 0.05f) leverDegrees = target;

        int rightX = rightLeverEdgeX();
        int pivotY = rightLeverPivotY();
        boolean overLever = overRightLever(mouseX, mouseY);

        // Side rail & top pivot bracket
        gg.blit(hardware, rightX - 1, pivotY - 8, 64, 0, 16, 64, 128, 64);
        // Compact status LED cleanly mounted above the top pivot
        gg.fill(rightX, pivotY - 14, rightX + 5, pivotY - 9, 0xff171b22);
        int lamp = WorldSystem.enabled ? 0xff75f3a2 : 0xffff716b;
        if (ModPerfHud.isVisible()) lamp = nowMs % 1000 < 550 ? 0xffffdf49 : 0xff80631d;
        gg.fill(rightX + 1, pivotY - 13, rightX + 4, pivotY - 10, lamp);

        float armAngle = -(float) Math.toRadians(leverDegrees);
        if (overLever) gg.setColor(1.12f, 1.08f, 1.04f, 1f);
        gg.pose().pushPose();
        gg.pose().translate(rightX + 3f, pivotY, 0f);
        gg.pose().mulPose(Axis.ZP.rotation(armAngle));
        gg.pose().scale(leverScale(), leverScale(), 1f);
        gg.blit(hardware, -5, -7, 80, 0, 16, 64, 128, 64);
        gg.pose().popPose();
        gg.setColor(1f, 1f, 1f, 1f);

        if (hoveredGear >= 0) {
            gg.flush();
            String tip = switch (hoveredGear) {
                case 0 -> tr("world.tab_core");
                case 1 -> tr("world.tab_visuals");
                default -> tr("world.support_bookmark_tip");
            };
            UiKit.tooltip(gg, tip, mouseX, mouseY);
        } else if (overLever) {
            gg.flush();
            UiKit.tooltip(gg, tr(WorldSystem.enabled ? "world.lever_on_tip" : "world.lever_off_tip"), mouseX, mouseY);
        }
    }
}
