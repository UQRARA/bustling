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
    private UiButton ragdollButton, serverComputeButton;
    private UiValue radiusValue, visibleRadiusValue, totalValue, standingValue, budgetValue, pushRadiusValue;

    private int columnWidth, rightColumn, fieldWidth, compactFieldWidth;
    private int row1Y, row2Y, row3Y, row4Y, row5Y, rowHeight;
    private int secondRuleY, presetY, presetNameX, statusY, plannerX;
    private int displayedEnvironmentPercent;
    private boolean showFooter;
    private float leverPos = WorldSystem.enabled ? 1f : 0f;
    private long lastOverlayMs;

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
        if (button == 0) {
            int hitGear = hitLeftGear(x, y);
            if (hitGear == 0) {
                switchPage(0);
                ToolSounds.gear();
                return true;
            }
            if (hitGear == 1) {
                switchPage(1);
                ToolSounds.gear();
                return true;
            }
            if (hitGear == 2) {
                cancelFocusedValue();
                ToolSounds.gear();
                minecraft.setScreen(new ModSupportScreen(this));
                return true;
            }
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
        if (button == 1 && environmentButton != null && environmentButton.visible
                && x >= environmentButton.getX() && x < environmentButton.getX() + environmentButton.getWidth()
                && y >= environmentButton.getY() && y < environmentButton.getY() + environmentButton.getHeight()) {
            cancelFocusedValue();
            minecraft.setScreen(new WorldEnvironmentScreen(this));
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    private static final ResourceLocation TEX_HARDWARE = ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/world_hardware.png");

    private int leftGearEdgeX() {
        return Math.max(16, left);
    }

    private int leftGearY(int idx) {
        return switch (idx) {
            case 0 -> top + 46;
            case 1 -> top + 78;
            default -> top + 110;
        };
    }

    private int leftGearSize(int idx) {
        return idx == 1 ? 32 : 24;
    }

    private int hitLeftGear(double mx, double my) {
        int edgeX = leftGearEdgeX();
        for (int i = 0; i < 3; i++) {
            int half = leftGearSize(i) / 2;
            int cy = leftGearY(i);
            if (mx >= edgeX - half - 2 && mx <= edgeX + 2 && my >= cy - half && my <= cy + half) {
                return i;
            }
        }
        return -1;
    }

    private int rightLeverEdgeX() {
        return Math.min(width - 22, left + panelW - 1);
    }

    private int rightLeverPivotY() {
        return top + 82;
    }

    private boolean overRightLever(double mx, double my) {
        int rx = rightLeverEdgeX(), py = rightLeverPivotY();
        return mx >= rx - 2 && mx <= rx + 20 && my >= py - 26 && my <= py + 26;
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
        int rowPitch = Math.clamp((bodyBottom - bodyTop) / 5, 13, 24);
        rowHeight = Math.min(18, Math.max(12, rowPitch - 2));
        int rowsSpan = 4 * rowPitch + rowHeight;
        row1Y = bodyTop + Math.max(0, (bodyBottom - bodyTop - rowsSpan) / 2);
        row2Y = row1Y + rowPitch;
        row3Y = row2Y + rowPitch;
        row4Y = row3Y + rowPitch;
        row5Y = row4Y + rowPitch;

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

        ragdollButton = row(PAD, row5Y, columnWidth, tr("world.ragdoll"),
                UiIcons.WORLD_BEHAVIOR, this::confirmToggleRagdoll, tr("world.ragdoll_tip"));
        serverComputeButton = row(rightColumn, row5Y, columnWidth, tr("world.server_compute"),
                UiIcons.WORLD_CPU, this::confirmToggleServerCompute, tr("world.server_compute_tip"));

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
        ragdollButton.visible = !core;
        serverComputeButton.visible = !core;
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

    private void confirmToggleServerCompute() {
        if (serverComputeButton != null && !serverComputeButton.active) return;
        cancelFocusedValue();
        if (WorldSystem.serverComputeActive) {
            if (minecraft.player != null && minecraft.player.connection != null) {
                minecraft.player.connection.sendCommand("bustling servercompute off");
            }
            return;
        }
        minecraft.setScreen(new TwoStepConfirmScreen(this, TwoStepConfirmScreen.Mode.SERVER_COMPUTE, () -> {
            if (minecraft.player != null && minecraft.player.connection != null) {
                minecraft.player.connection.sendCommand("bustling servercompute on");
            }
        }));
    }

    private void syncLocks() {
        if (radiusValue == null) return;
        boolean locked = WorldSystem.performancePreset() != null;
        String presetReason = tr("world.preset_lock");
        systemButton.lock(false, presetReason);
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
        ragdollButton.tip(tr(WorldSystem.localWorld ? "world.ragdoll_local_tip" : "world.ragdoll_tip"));
        ragdollButton.lock(!WorldSystem.localWorld && (!WorldSystem.serverComputeActive || !WorldSystem.mayManageRagdolls),
                tr(WorldSystem.serverComputeActive ? "world.ragdoll_permission" : "world.ragdoll_sync_required"));
        if (serverComputeButton != null) {
            serverComputeButton.lock(WorldSystem.localWorld, tr("world.server_compute_local"));
        }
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
        ragdollButton.setSelected(WorldSystem.ragdollCombat);
        serverComputeButton.setSelected(WorldSystem.serverComputeActive);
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

    @Override protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        long nowMs = Util.getMillis();
        if (lastOverlayMs == 0) lastOverlayMs = nowMs;
        float dt = Math.clamp((nowMs - lastOverlayMs) / 1000f, 0f, 0.1f);
        lastOverlayMs = nowMs;

        // ---- Left Edge: 3 continuously rotating BB-matched bronze gears (Small / LARGE / Small) ----
        int leftX = leftGearEdgeX();
        int hoveredGear = hitLeftGear(mouseX, mouseY);
        int activeCompat = ModSupportScreen.loadedCount();

        // Subtle recessed seam & copper rivets along left panel border
        UiKit.fillA(gg, leftX + 1, top + 34, 2, 92, 0x1e242e, 235);
        UiKit.fillA(gg, leftX + 2, top + 36, 2, 2, 0xc7a57f, 220);
        UiKit.fillA(gg, leftX + 2, top + 122, 2, 2, 0xc7a57f, 220);

        double sec = (nowMs % 360_000L) / 1000.0;
        gg.enableScissor(0, 0, leftX + 1, height);
        for (int i = 0; i < 3; i++) {
            boolean over = hoveredGear == i;
            boolean large = (i == 1);
            int size = leftGearSize(i);
            int u = large ? 0 : 32;
            int cy = leftGearY(i);
            int cx = leftX - (over ? 2 : 0);

            float dir = (i == 1) ? -1.0f : 1.0f;
            float spd = (large ? 0.65f : 0.95f) * (over ? 1.5f : 1.0f);
            float angle = (float) (sec * spd * dir);

            if (over) gg.setColor(1.12f, 1.08f, 1.04f, 1f);
            gg.pose().pushPose();
            gg.pose().translate(cx, cy, 0f);
            gg.pose().mulPose(Axis.ZP.rotation(angle));
            gg.blit(TEX_HARDWARE, -size / 2, -size / 2, u, 0, size, size, 128, 64);
            gg.pose().popPose();
            if (over) gg.setColor(1f, 1f, 1f, 1f);

            // Center status jewel matching BB indicator lights
            int cCore = switch (i) {
                case 0 -> (page == 0 ? 0xff75f3a2 : 0xff495969);
                case 1 -> (page == 1 ? 0xff6fbaff : 0xff495969);
                default -> (activeCompat > 0 ? 0xff75f3a2 : 0xff6fbaff);
            };
            gg.fill(cx - 2, cy - 1, cx, cy + 1, cCore);
        }
        gg.disableScissor();
        gg.fill(leftX, top + 33, leftX + 1, top + 127, 0xff171b22);

        // ---- Right Edge: Pull-down / Push-up Lever Handle matching client_settings.bbmodel ----
        float targetLever = WorldSystem.enabled ? 1f : 0f;
        if (Math.abs(leverPos - targetLever) > 0.005f) {
            leverPos += (targetLever - leverPos) * Math.min(1f, dt * 14f);
        } else {
            leverPos = targetLever;
        }

        int rightX = rightLeverEdgeX();
        int pivotY = rightLeverPivotY();
        boolean overLever = overRightLever(mouseX, mouseY);

        // Rail housing & pivot mount from world_hardware.png (64,0 16x48)
        gg.blit(TEX_HARDWARE, rightX - 1, pivotY - 24, 64, 0, 16, 48, 128, 64);
        // Top lamp (OFF = red) & bottom lamp (ON = green)
        gg.fill(rightX, pivotY - 22, rightX + 5, pivotY - 16, 0xff171b22);
        gg.fill(rightX + 1, pivotY - 21, rightX + 4, pivotY - 17, !WorldSystem.enabled ? 0xffff716b : 0xff4b2626);
        gg.fill(rightX, pivotY + 16, rightX + 5, pivotY + 22, 0xff171b22);
        gg.fill(rightX + 1, pivotY + 17, rightX + 4, pivotY + 21, WorldSystem.enabled ? 0xff75f3a2 : 0xff224a32);

        // Pivoting iron arm + wooden/bronze cylindrical grip block (-38 deg OFF -> +38 deg ON)
        float armAngle = (leverPos * 2f - 1f) * 0.66f;
        if (overLever) gg.setColor(1.12f, 1.08f, 1.04f, 1f);
        gg.pose().pushPose();
        gg.pose().translate(rightX + 4f, pivotY, 0f);
        gg.pose().mulPose(Axis.ZP.rotation(armAngle));
        gg.blit(TEX_HARDWARE, -3, -16, 80, 0, 22, 32, 128, 64);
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
