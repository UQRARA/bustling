package dev.bustling;

import static dev.bustling.Texts.tr;

import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import org.lwjgl.glfw.GLFW;

/**
 * Standalone District Management Panel (辖区面板).
 * Pure 2-pane workspace:
 *   - Left: ONE large interactive district map (no planner/drawing clutter, hover badges, click-to-focus,
 *           armed spawn point markers & drag-and-drop armed spawn deployment).
 *   - Right: ONE clean 3-tab district sidebar:
 *       [概览] Status, Info HUD box toggle, Mob-spawn block toggle, Entry & Leave prompts,
 *              wall color, governed speed/spacing/step/diffuser sync, and Delete District.
 *       [人口] Segmented quota bar, total & free-spawn budgets (wheel + direct typing), facility weights.
 *       [武装] District-owned armed squads (zero path/area mutation); drag onto map spawn points
 *              or any spot inside the district to create/bind dedicated armed spawn points.
 */
final class JurisdictionScreen extends UiScreen {
    private enum Tab {
        OVERVIEW(0x34D399),   // Emerald-Teal
        POPULATION(0x60A5FA), // Sky-Blue
        FORCES(0xF59E0B);     // Amber-Gold

        final int color;
        Tab(int color) { this.color = color; }
    }

    private static final double MIN_ZOOM = 0.03125, MAX_ZOOM = 8.0;
    private static final double WORLD_LIMIT = 29_999_984;
    private static final int PATH_COLOR = 0xffd6b67c;
    private static final int AREA_COLOR = 0xff7fb4cc;
    private static final int DEVICE_COLOR = 0xffb19cd9;
    private static final int FREE_SPAWN_COLOR = 0xffc084fc;
    private static final int ARMED_SPAWN_COLOR = 0xfff59e0b;
    private static final int NORMAL_SPAWN_COLOR = 0xff38bdf8;
    private static final int DROP_HIGHLIGHT = 0xfffbbf24;

    private static final int FACILITY_ROW_H = 26;
    private static final int FACILITY_ROW_GAP = 3;
    private static final int FORCE_CARD_H = 44;
    private static final int FORCE_CARD_GAP = 4;
    private static final int UNIT_ROW_H = 17;
    private static final int UNIT_ROW_GAP = 2;
    private static final int MAX_SIZE_POOL = 12;

    private record Fill(List<double[]> contour, List<int[]> triangles) {}
    private record FacilityRow(CrowdData.Emitter row, boolean freeSpawn, int allocated, int weight,
                               int x, int y, int w, int h,
                               int toggleX, int minusX, int plusX, int btnY, int btnSize) {}
    private record ForceCard(JurisdictionZones.ArmedGroupEntry entry, int teamNum, int boundCount,
                             int x, int y, int w, int h,
                             int modeX, int modeY, int modeW, int modeH,
                             int equipX, int sizeX, int sizeW, int ctrlY, int ctrlSize) {}
    private record UnitRow(int unitIndex, CrowdTeams.ObjectKey key, String displayName,
                           CrowdTeams.CombatRole effectiveRole, boolean canRemove,
                           int x, int y, int w, int h,
                           int roleX, int roleY, int roleW, int roleH,
                           int delX, int delY, int delW, int delH) {}
    private record CardContextMenu(JurisdictionZones.ArmedGroupEntry entry, int x, int y, int w, int rowH) {
        int height() { return rowH * 4 + 4; }
    }

    private final String districtId;
    private final Screen parent;
    private final ClientLevel world;
    private final PlannerTerrain terrain;
    private final WeakHashMap<CrowdData.Emitter, Fill> fills = new WeakHashMap<>();

    private Tab activeTab = Tab.OVERVIEW;
    private double centerX, centerZ, zoom = 1.0;
    private boolean initializedView;
    private int mapX, mapY, mapW, mapH;
    private int sideX, sideW, tabBarY, listTop, listBottom, scrollOffset, contentHeight;
    private boolean panning;
    private String notice = "";
    private int noticeColor = 0xffbef264;
    private long noticeUntilMs;
    private long deleteConfirmUntilMs;

    // Header / tab buttons
    private UiButton centerBtn;
    private UiButton tabOverviewBtn, tabPopBtn, tabForcesBtn;

    // Tab 1: Overview widgets
    private UiButton enabledBtn, infoHudBtn, blockSpawnBtn, syncBtn, deleteBtn;
    private final UiButton[] colorSwatches = new UiButton[JurisdictionZones.PRESET_COLORS.length];
    private EditBox promptBox, leavePromptBox, hexBox;
    private UiValue speedMinVal, speedMaxVal, spacingVal, stepVal, diffuserRadiusVal;
    private boolean syncingInputs;
    private boolean textDirty;
    private long textSaveAtMs;
    private int totalSquadCount;

    // Tab 2: Population widgets
    private UiValue totalPopVal, freePopVal;
    private UiButton freeRatio0Btn, freeRatio20Btn, freeRatio50Btn;
    private final List<FacilityRow> facilityRows = new ArrayList<>();

    // Tab 3: Forces widgets
    private UiButton createSquadBtn, loadPresetBtn;
    private UiButton deploySpawnModeBtn, deployLayoutModeBtn;
    private boolean deployToLayout;
    private int unassignedSquadCount, recognizedLayoutSquadCount;
    private final List<ForceCard> forceCards = new ArrayList<>();
    private final List<UiValue> squadSizePool = new ArrayList<>();
    private final List<JurisdictionZones.ArmedGroupEntry> squadSizeEntries = new ArrayList<>();
    private CardContextMenu cardMenu;

    // Tab 3: Selected Squad Model/Skin & Per-Unit Combat Role Inspector
    private CrowdData.Emitter selectedSquadOwner;
    private int selectedSquadTeamIndex = -1;
    private int cardsBottom, inspectorTop, inspectorListTop, inspectorListBottom;
    private int unitScrollOffset, unitContentHeight;
    private int quickModelBtnY, quickSteveX, quickAlexX, quickLibX, quickBtnW, quickLibW, inspectorAddX, inspectorAddY, inspectorAddW;
    private final List<UnitRow> unitRows = new ArrayList<>();

    // Interactive map & drag-drop state
    private JurisdictionZones.ArmedGroupEntry draggingGroup;
    private double dragStartX, dragStartY;
    private boolean draggingActive;
    private CrowdData.Emitter focusedLayout;

    JurisdictionScreen(String districtId, Screen parent) {
        super(tr("jurisdiction.panel_title"));
        this.districtId = districtId;
        this.parent = parent;
        Minecraft mc = Minecraft.getInstance();
        this.world = mc.level;
        this.terrain = world == null ? null : new PlannerTerrain(mc, world);
        if (mc.player != null) {
            this.centerX = mc.player.getX();
            this.centerZ = mc.player.getZ();
        }
    }

    @Override protected int nominalWidth() { return 1440; }
    @Override protected int nominalHeight() { return 900; }
    @Override protected int accentColor() {
        var d = district();
        return d == null ? DistrictTool.CREATE_COLOR : JurisdictionZones.color(d);
    }
    @Override protected int titleIcon() { return UiIcons.WORLD_PANEL; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected Screen parentScreen() { return parent; }
    @Override protected void drawModeBackground(GuiGraphics g) {}

    @Override public void renderBackground(GuiGraphics g, int x, int y, float frame) {
        g.fill(0, 0, width, height, 0xff0f1720);
    }

    @Override public void removed() {
        flushTextEdits();
        super.removed();
        if (terrain != null) terrain.close();
    }

    private CrowdData.Emitter district() {
        for (CrowdData.Emitter row : CrowdData.EMITTERS) {
            if (JurisdictionZones.isJurisdiction(row) && districtId.equals(row.id)) return row;
        }
        return null;
    }

    @Override protected String titleText() {
        var d = district();
        String name = d == null ? "" : JurisdictionZones.prompt(d);
        return name.isEmpty() ? tr("jurisdiction.panel_title") : tr("jurisdiction.panel_title") + "  ·  " + name;
    }

    @Override protected void buildWidgets() {
        sideW = Math.clamp((int) Math.round(panelW * 0.31), 184, 238);
        sideX = px(panelW - sideW - 6);
        mapX = px(6);
        mapY = py(27);
        mapW = sideX - mapX - 6;
        mapH = Math.max(1, panelH - 34);

        tabBarY = py(27);
        listTop = tabBarY + 22;
        listBottom = py(panelH - 7);
        int innerX = sideX + 6;
        int innerW = sideW - 12;

        // Floating center button on top-right of map
        centerBtn = addRenderableWidget(new UiButton(mapX + mapW - 66, mapY + 6, 60, 16,
                tr("jurisdiction.center_district"), UiIcons.ACT_PICK, UiButton.Style.BUTTON, false, false,
                this::fitDistrictView).accent(DistrictTool.CREATE_COLOR));

        // 3 Color-Coded Sidebar Tabs
        int tabGap = 3;
        int tabW = (innerW - tabGap * 2) / 3;
        tabOverviewBtn = addRenderableWidget(new UiButton(innerX, tabBarY, tabW, 18,
                tr("jurisdiction.tab_overview"), -1, UiButton.Style.TAB, false, false, () -> switchTab(Tab.OVERVIEW))
                .accent(Tab.OVERVIEW.color));
        tabPopBtn = addRenderableWidget(new UiButton(innerX + tabW + tabGap, tabBarY, tabW, 18,
                tr("jurisdiction.tab_population"), -1, UiButton.Style.TAB, false, false, () -> switchTab(Tab.POPULATION))
                .accent(Tab.POPULATION.color));
        tabForcesBtn = addRenderableWidget(new UiButton(innerX + (tabW + tabGap) * 2, tabBarY, innerW - (tabW + tabGap) * 2, 18,
                tr("jurisdiction.tab_forces"), -1, UiButton.Style.TAB, false, false, () -> switchTab(Tab.FORCES))
                .accent(Tab.FORCES.color));

        int valW = Math.clamp(innerW / 2 - 2, 68, 92);
        int valX = innerX + innerW - valW;
        boolean compactVal = valW < 68;

        // --- TAB 1: OVERVIEW ---
        enabledBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, 17, tr("jurisdiction.enabled"),
                UiIcons.MODE_AREA, UiButton.Style.ROW, false, true, this::toggleEnabled).accent(Tab.OVERVIEW.color));
        infoHudBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, 17, tr("jurisdiction.info_hud_off"),
                UiIcons.WORLD_PANEL, UiButton.Style.ROW, false, true, this::toggleInfoHud)
                .accent(0x38BDF8).tip(tr("jurisdiction.info_hud_tip")));
        blockSpawnBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, 17, tr("jurisdiction.block_spawn_off"),
                UiIcons.MODE_DELETE, UiButton.Style.ROW, false, true, this::toggleBlockSpawn)
                .accent(0xF59E0B).tip(tr("jurisdiction.block_spawn_tip")));

        promptBox = addRenderableWidget(new EditBox(font, innerX, 0, innerW, 16, Component.literal(tr("jurisdiction.prompt"))));
        promptBox.setMaxLength(160);
        promptBox.setHint(Component.literal(tr("jurisdiction.prompt_hint")));
        promptBox.setResponder(this::onPromptChanged);

        leavePromptBox = addRenderableWidget(new EditBox(font, innerX, 0, innerW, 16, Component.literal(tr("jurisdiction.leave_prompt"))));
        leavePromptBox.setMaxLength(160);
        leavePromptBox.setHint(Component.literal(tr("jurisdiction.leave_prompt_hint")));
        leavePromptBox.setResponder(this::onLeavePromptChanged);

        hexBox = addRenderableWidget(new EditBox(font, innerX, 0, innerW, 15, Component.literal("#RRGGBB")));
        hexBox.setMaxLength(7);
        hexBox.setResponder(this::onHexChanged);
        int cols = 4;
        int sw = (innerW - (cols - 1) * 3) / cols;
        for (int i = 0; i < colorSwatches.length; i++) {
            int rgb = JurisdictionZones.PRESET_COLORS[i];
            int cx = innerX + (i % cols) * (sw + 3);
            colorSwatches[i] = addRenderableWidget(new UiButton(cx, 0, sw, 15, "", -1,
                    UiButton.Style.BUTTON, true, false, () -> pickColor(rgb)).accent(rgb));
        }
        speedMinVal = addRenderableWidget(new UiValue(valX, 0, valW, 16, CrowdSpeed.MIN, CrowdSpeed.MAX, 0.05,
                () -> { var d = district(); return d == null ? CrowdSpeed.MIN : CrowdSpeed.lower(d); },
                v -> updateDistrict(d -> CrowdSpeed.setLower(d, v), true), 2, compactVal).tip(tr("tool.speed_min_tip")));
        speedMaxVal = addRenderableWidget(new UiValue(valX, 0, valW, 16, CrowdSpeed.MIN, CrowdSpeed.MAX, 0.05,
                () -> { var d = district(); return d == null ? CrowdSpeed.MAX : CrowdSpeed.upper(d); },
                v -> updateDistrict(d -> CrowdSpeed.setUpper(d, v), true), 2, compactVal).tip(tr("tool.speed_max_tip")));
        spacingVal = addRenderableWidget(new UiValue(valX, 0, valW, 16, 0.2, 5.0, 0.1,
                () -> { var d = district(); return d == null ? 1.0 : d.spacing; },
                v -> updateDistrict(d -> d.spacing = v, true), 1, compactVal).tip(tr("tool.spacing_tip")));
        stepVal = addRenderableWidget(new UiValue(valX, 0, valW, 16, 0.0, 2.0, 0.25,
                () -> { var d = district(); return d == null ? 1.0 : d.stepHeight; },
                v -> updateDistrict(d -> d.stepHeight = v, true), 2, compactVal).tip(tr("common.step_tip")));
        diffuserRadiusVal = addRenderableWidget(new UiValue(valX, 0, valW, 16, DiffuserData.MIN_RADIUS, DiffuserData.MAX_RADIUS, 1.0,
                () -> { var d = district(); return d == null ? DiffuserData.RESET_RADIUS : JurisdictionZones.diffuserRadius(d); },
                v -> updateDistrict(d -> JurisdictionZones.setDiffuserRadius(d, v), true), 0, compactVal)
                .tip(tr("jurisdiction.diffuser_radius_tip")));
        syncBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, 17, tr("jurisdiction.apply_govern"),
                UiIcons.ACT_RESET, UiButton.Style.BUTTON, false, false, this::applyGovernToAll).accent(Tab.OVERVIEW.color));
        deleteBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, 18, tr("jurisdiction.delete_btn"),
                UiIcons.MODE_DELETE, UiButton.Style.BUTTON, false, false, this::onDeletePressed).accent(DistrictTool.DELETE_COLOR));

        // --- TAB 2: POPULATION ---
        totalPopVal = addRenderableWidget(new UiValue(valX, 0, valW, 16, 0, JurisdictionZones.MAX_POP, 5,
                () -> { var d = district(); return d == null ? 0 : JurisdictionZones.totalPopulation(d); },
                v -> updateDistrict(d -> JurisdictionZones.setTotalPopulation(d, (int) Math.round(v)), false),
                0, compactVal).tip(tr("jurisdiction.total_pop_tip")));
        freePopVal = addRenderableWidget(new UiValue(valX, 0, valW, 16, 0, JurisdictionZones.MAX_POP, 2,
                () -> { var d = district(); return d == null ? 0 : JurisdictionZones.freeSpawnPopulation(d); },
                v -> updateDistrict(d -> JurisdictionZones.setFreeSpawnPopulation(d, (int) Math.round(v)), false),
                0, compactVal).tip(tr("jurisdiction.free_pop_tip")));
        int rBtnW = (innerW - 6) / 3;
        freeRatio0Btn = addRenderableWidget(new UiButton(innerX, 0, rBtnW, 14, "0%", -1,
                UiButton.Style.BUTTON, false, false, () -> setFreePopRatio(0.0)).accent(FREE_SPAWN_COLOR));
        freeRatio20Btn = addRenderableWidget(new UiButton(innerX + rBtnW + 3, 0, rBtnW, 14, "20%", -1,
                UiButton.Style.BUTTON, false, false, () -> setFreePopRatio(0.20)).accent(FREE_SPAWN_COLOR));
        freeRatio50Btn = addRenderableWidget(new UiButton(innerX + (rBtnW + 3) * 2, 0, innerW - (rBtnW + 3) * 2, 14, "50%", -1,
                UiButton.Style.BUTTON, false, false, () -> setFreePopRatio(0.50)).accent(FREE_SPAWN_COLOR));

        // --- TAB 3: ARMED FORCES (Recognizes all district layout groups + unassigned reserve squads) ---
        int topHalf = (innerW - 3) / 2;
        createSquadBtn = addRenderableWidget(new UiButton(innerX, 0, topHalf, 18, tr("jurisdiction.create_squad_short"),
                UiIcons.ACT_PLUS, UiButton.Style.BUTTON, false, false, this::createReserveSquad)
                .accent(Tab.FORCES.color).tip(tr("jurisdiction.create_squad")));
        loadPresetBtn = addRenderableWidget(new UiButton(innerX + topHalf + 3, 0, innerW - topHalf - 3, 18, tr("preset.open_btn"),
                UiIcons.EQUIPMENT, UiButton.Style.BUTTON, false, false, this::openLoadPresets)
                .accent(0x34D399).tip(tr("preset.open_district_tip")));
        int modeHalf = (innerW - 3) / 2;
        deploySpawnModeBtn = addRenderableWidget(new UiButton(innerX, 0, modeHalf, 15, tr("jurisdiction.deploy_mode_spawn"),
                -1, UiButton.Style.TAB, false, false, () -> { deployToLayout = false; syncLayout(); })
                .accent(ARMED_SPAWN_COLOR).tip(tr("jurisdiction.deploy_mode_spawn_tip")));
        deployLayoutModeBtn = addRenderableWidget(new UiButton(innerX + modeHalf + 3, 0, innerW - modeHalf - 3, 15, tr("jurisdiction.deploy_mode_layout"),
                -1, UiButton.Style.TAB, false, false, () -> { deployToLayout = true; syncLayout(); })
                .accent(0x38BDF8).tip(tr("jurisdiction.deploy_mode_layout_tip")));

        squadSizePool.clear();
        squadSizeEntries.clear();
        for (int i = 0; i < MAX_SIZE_POOL; i++) {
            final int slot = i;
            squadSizeEntries.add(null);
            UiValue sizeInput = new UiValue(innerX, 0, 40, 14, 1, CrowdTeams.MAX_MEMBERS, 1,
                    () -> {
                        var e = slot < squadSizeEntries.size() ? squadSizeEntries.get(slot) : null;
                        if (e == null) return 1;
                        return e.team().byObject() ? e.team().sizePerCopy() : e.team().members();
                    },
                    v -> onSquadSizeEdited(slot, (int) Math.round(v)),
                    0, true).tip(tr("jurisdiction.tip_squad_size_input"));
            sizeInput.visible = false;
            squadSizePool.add(addRenderableWidget(sizeInput));
        }

        if (!initializedView) {
            initializedView = true;
            fitDistrictView();
        }
        syncLayout();
    }

    private void switchTab(Tab next) {
        if (activeTab == next) return;
        commitOrBlurInputs();
        activeTab = next;
        scrollOffset = 0;
        draggingGroup = null;
        draggingActive = false;
        cardMenu = null;
        deleteConfirmUntilMs = 0L;
        syncLayout();
    }

    private void commitOrBlurInputs() {
        flushTextEdits();
        cancelFocusedValue();
        setFocused(null);
    }

    private void flushTextEdits() {
        if (!textDirty) return;
        textDirty = false;
        textSaveAtMs = 0L;
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        CrowdData.save();
    }

    private void fitDistrictView() {
        var d = district();
        if (d == null || d.polygon == null || d.polygon.size() < 3) return;
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (double[] p : d.polygon) {
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
        }
        centerX = (minX + maxX) * 0.5;
        centerZ = (minZ + maxZ) * 0.5;
        double spanX = Math.max(16.0, maxX - minX);
        double spanZ = Math.max(16.0, maxZ - minZ);
        zoom = Math.clamp(Math.min((mapW * 0.78) / spanX, (mapH * 0.78) / spanZ), MIN_ZOOM, MAX_ZOOM);
    }

    private void showNotice(String msg, int color) {
        notice = msg == null ? "" : msg;
        noticeColor = color;
        noticeUntilMs = System.currentTimeMillis() + 3000L;
    }

    private void updateDistrict(java.util.function.Consumer<CrowdData.Emitter> edit, boolean syncLayouts) {
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        edit.accept(d);
        if (syncLayouts) JurisdictionZones.syncGovernedSettings(CrowdData.EMITTERS, d);
        CrowdData.save();
        WorldSystem.invalidate();
        syncLayout();
    }

    private void toggleEnabled() {
        updateDistrict(d -> d.enabled = !d.enabled, false);
    }

    private void toggleInfoHud() {
        updateDistrict(d -> JurisdictionZones.setShowInfoHud(d, !JurisdictionZones.showInfoHud(d)), false);
        ToolSounds.step(true);
    }

    private void toggleBlockSpawn() {
        updateDistrict(d -> JurisdictionZones.setBlocksMobSpawn(d, !JurisdictionZones.blocksMobSpawn(d)), false);
        ToolSounds.step(true);
    }

    private void onDeletePressed() {
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        long now = System.currentTimeMillis();
        if (now > deleteConfirmUntilMs) {
            deleteConfirmUntilMs = now + 4000L;
            ToolSounds.step(false);
            showNotice(tr("jurisdiction.delete_confirm_hint"), 0xfffda4af);
            syncLayout();
            return;
        }
        deleteConfirmUntilMs = 0L;
        if (DistrictTool.deleteDistrict(d) && minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    private void onPromptChanged(String value) {
        if (syncingInputs) return;
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        if (!JurisdictionZones.prompt(d).equals(value == null ? "" : value.trim())) {
            JurisdictionZones.setPrompt(d, value);
            textDirty = true;
            textSaveAtMs = System.currentTimeMillis() + 450L;
        }
    }

    private void onLeavePromptChanged(String value) {
        if (syncingInputs) return;
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        if (!JurisdictionZones.leavePrompt(d).equals(value == null ? "" : value.trim())) {
            JurisdictionZones.setLeavePrompt(d, value);
            textDirty = true;
            textSaveAtMs = System.currentTimeMillis() + 450L;
        }
    }

    private void onHexChanged(String value) {
        if (syncingInputs || value == null) return;
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        String clean = value.trim();
        if (clean.startsWith("#")) clean = clean.substring(1);
        if (clean.length() != 6) return;
        try {
            int parsed = Integer.parseInt(clean, 16) & 0x00FFFFFF;
            if (parsed != 0 && JurisdictionZones.color(d) != parsed) {
                JurisdictionZones.setColor(d, parsed);
                accent = parsed;
                textDirty = true;
                textSaveAtMs = System.currentTimeMillis() + 350L;
                syncLayout();
            }
        } catch (NumberFormatException ignored) {}
    }

    private void pickColor(int rgb) {
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        JurisdictionZones.setColor(d, rgb);
        accent = rgb;
        CrowdData.save();
        ToolSounds.step(true);
        syncLayout();
    }

    private void setFreePopRatio(double ratio) {
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        int total = JurisdictionZones.totalPopulation(d);
        int target = (int) Math.round(total * ratio);
        updateDistrict(row -> JurisdictionZones.setFreeSpawnPopulation(row, target), false);
        ToolSounds.step(true);
    }

    private void applyGovernToAll() {
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        int count = JurisdictionZones.syncGovernedSettings(CrowdData.EMITTERS, d);
        CrowdData.save();
        WorldSystem.invalidate();
        ToolSounds.commit();
        showNotice(tr("jurisdiction.applied_notice", count), 0xff6ee7b7);
    }

    private void createReserveSquad() {
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        if (JurisdictionZones.createReserveSquad(d)) {
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            showNotice(tr("jurisdiction.squad_created"), 0xfffcd34d);
            syncLayout();
        } else {
            showNotice(tr("jurisdiction.force_drop_full"), 0xfffda4af);
        }
    }

    private void openLoadPresets() {
        var d = district();
        if (d == null || !ClientCrowdStore.planningReady() || minecraft == null) return;
        flushTextEdits();
        cardMenu = null;
        ToolSounds.gear();
        minecraft.setScreen(SquadPresetScreen.openLoad(this, d, () -> {
            showNotice(tr("preset.applied_district"), 0xff6ee7b7);
            syncLayout();
        }));
    }

    private void onSquadSizeEdited(int slot, int targetSize) {
        if (!ClientCrowdStore.planningReady() || slot < 0 || slot >= squadSizeEntries.size()) return;
        var entry = squadSizeEntries.get(slot);
        if (entry == null) return;
        if (JurisdictionZones.setSquadSize(entry.source(), entry.teamIndex(), targetSize)) {
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.step(true);
            syncLayout();
        }
    }

    private void selectSquad(JurisdictionZones.ArmedGroupEntry entry) {
        if (entry == null) {
            selectedSquadOwner = null;
            selectedSquadTeamIndex = -1;
        } else {
            selectedSquadOwner = entry.source();
            selectedSquadTeamIndex = entry.teamIndex();
        }
        unitScrollOffset = 0;
    }

    private JurisdictionZones.ArmedGroupEntry resolveSelectedSquad(List<JurisdictionZones.ArmedGroupEntry> forces) {
        if (forces.isEmpty()) {
            selectedSquadOwner = null;
            selectedSquadTeamIndex = -1;
            return null;
        }
        for (var e : forces) {
            if (e.source() == selectedSquadOwner && e.teamIndex() == selectedSquadTeamIndex) return e;
        }
        var first = forces.get(0);
        selectedSquadOwner = first.source();
        selectedSquadTeamIndex = first.teamIndex();
        unitScrollOffset = 0;
        return first;
    }

    private void deleteSquadEntry(JurisdictionZones.ArmedGroupEntry entry) {
        if (entry == null || !ClientCrowdStore.planningReady()) return;
        var dCur = district();
        if (entry.source() == dCur) {
            int removedSpawns = JurisdictionZones.removeSquadAndCleanupSpawns(CrowdData.EMITTERS, dCur, entry.teamIndex());
            if (removedSpawns >= 0) {
                CrowdData.save();
                WorldSystem.invalidate();
                ToolSounds.deleted();
                showNotice(removedSpawns > 0
                        ? tr("jurisdiction.squad_removed_spawns", entry.label(), removedSpawns)
                        : tr("jurisdiction.squad_removed", entry.label()), 0xfffda4af);
                if (selectedSquadOwner == entry.source() && selectedSquadTeamIndex == entry.teamIndex()) {
                    selectedSquadOwner = null;
                    selectedSquadTeamIndex = -1;
                }
                syncLayout();
            }
        } else if (JurisdictionZones.removeSquad(entry.source(), entry.teamIndex())) {
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.deleted();
            showNotice(tr("jurisdiction.squad_removed", entry.label()), 0xfffda4af);
            if (selectedSquadOwner == entry.source() && selectedSquadTeamIndex == entry.teamIndex()) {
                selectedSquadOwner = null;
                selectedSquadTeamIndex = -1;
            }
            syncLayout();
        }
    }

    private void openModelPicker(JurisdictionZones.ArmedGroupEntry entry) {
        if (entry == null || !ClientCrowdStore.planningReady() || minecraft == null) return;
        flushTextEdits();
        cardMenu = null;
        ToolSounds.gear();
        minecraft.setScreen(new SquadModelPickerScreen(this, entry.source(), entry.teamIndex(), entry.label(), () -> {
            showNotice(tr("model_picker.updated_notice"), 0xff6ee7b7);
            syncLayout();
        }));
    }

    private void quickApplyDefaultModel(JurisdictionZones.ArmedGroupEntry entry, String mobId, String displayName, boolean replaceAll) {
        if (entry == null || !ClientCrowdStore.planningReady()) return;
        if (JurisdictionZones.applyModelToSquad(entry.source(), entry.teamIndex(), mobId, "", displayName, replaceAll)) {
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            showNotice(tr(replaceAll ? "model_picker.replaced_ok" : "model_picker.added_ok", displayName), 0xff6ee7b7);
            syncLayout();
        }
    }

    private void syncLayout() {
        var d = district();
        boolean ready = d != null && ClientCrowdStore.planningReady();
        tabOverviewBtn.setSelected(activeTab == Tab.OVERVIEW);
        tabPopBtn.setSelected(activeTab == Tab.POPULATION);
        tabForcesBtn.setSelected(activeTab == Tab.FORCES);

        boolean ov = d != null && activeTab == Tab.OVERVIEW;
        boolean pop = d != null && activeTab == Tab.POPULATION;
        boolean fc = d != null && activeTab == Tab.FORCES;

        int innerX = sideX + 6;
        int innerW = sideW - 12;
        List<CrowdData.Emitter> layouts = d == null ? List.of() : JurisdictionZones.governedLayouts(CrowdData.EMITTERS, d);
        List<CrowdData.Emitter> freeSpawns = d == null ? List.of() : JurisdictionZones.freeSpawnPoints(CrowdData.EMITTERS, d);
        List<JurisdictionZones.ArmedGroupEntry> forces = d == null ? List.of() : JurisdictionZones.collectArmedGroups(CrowdData.EMITTERS, d);
        totalSquadCount = forces.size();
        unassignedSquadCount = 0;
        recognizedLayoutSquadCount = 0;
        for (var f : forces) {
            if (f.source() == d) unassignedSquadCount++;
            else recognizedLayoutSquadCount++;
        }

        if (ov) {
            contentHeight = 374;
        } else if (pop) {
            int listRows = layouts.size() + freeSpawns.size();
            contentHeight = 104 + Math.max(1, listRows) * (FACILITY_ROW_H + FACILITY_ROW_GAP) + 12;
        } else {
            contentHeight = Math.max(1, forces.size()) * (FORCE_CARD_H + FORCE_CARD_GAP) + 10;
        }

        int scrollTop = fc ? (listTop + 68) : listTop;
        int forcesAvail = Math.max(60, listBottom - (listTop + 68));
        int inspectorH = Math.clamp((forcesAvail * 46) / 100, 74, 128);
        cardsBottom = fc ? Math.max(scrollTop + 46, listBottom - inspectorH - 4) : listBottom;
        inspectorTop = cardsBottom + 4;
        int viewportH = Math.max(1, (fc ? cardsBottom : listBottom) - scrollTop);
        int maxScroll = Math.max(0, contentHeight - viewportH);
        scrollOffset = Math.clamp(scrollOffset, 0, maxScroll);

        // Position Tab 1 widgets
        int y = listTop + 4;
        placeWidget(enabledBtn, y + 12, ov);
        placeWidget(infoHudBtn, y + 31, ov);
        placeWidget(blockSpawnBtn, y + 50, ov);
        placeWidget(promptBox, y + 81, ov);
        placeWidget(leavePromptBox, y + 111, ov);
        placeWidget(hexBox, y + 141, ov);
        for (int i = 0; i < colorSwatches.length; i++) {
            placeWidget(colorSwatches[i], y + 160 + (i / 4) * 18, ov);
            colorSwatches[i].active = ready;
            colorSwatches[i].setSelected(ov && JurisdictionZones.color(d) == JurisdictionZones.PRESET_COLORS[i]);
        }
        placeWidget(speedMinVal, y + 215, ov);
        placeWidget(speedMaxVal, y + 234, ov);
        placeWidget(spacingVal, y + 253, ov);
        placeWidget(stepVal, y + 272, ov);
        placeWidget(diffuserRadiusVal, y + 291, ov);
        placeWidget(syncBtn, y + 312, ov);
        placeWidget(deleteBtn, y + 334, ov);

        // Position Tab 2 widgets
        placeWidget(totalPopVal, listTop + 18, pop);
        placeWidget(freePopVal, listTop + 37, pop);
        placeWidget(freeRatio0Btn, listTop + 56, pop);
        placeWidget(freeRatio20Btn, listTop + 56, pop);
        placeWidget(freeRatio50Btn, listTop + 56, pop);

        // Position Tab 3 pinned toolbar (never scrolls away!)
        placePinnedWidget(createSquadBtn, listTop + 3, fc);
        placePinnedWidget(loadPresetBtn, listTop + 3, fc);
        placePinnedWidget(deploySpawnModeBtn, listTop + 23, fc);
        placePinnedWidget(deployLayoutModeBtn, listTop + 23, fc);
        deploySpawnModeBtn.setSelected(!deployToLayout);
        deployLayoutModeBtn.setSelected(deployToLayout);

        // Lock / sync values
        String lock = tr("planner.syncing");
        enabledBtn.active = infoHudBtn.active = blockSpawnBtn.active = syncBtn.active = deleteBtn.active = createSquadBtn.active = loadPresetBtn.active = ready;
        deploySpawnModeBtn.active = deployLayoutModeBtn.active = true;
        freeRatio0Btn.active = freeRatio20Btn.active = freeRatio50Btn.active = ready;
        promptBox.setEditable(ready);
        leavePromptBox.setEditable(ready);
        hexBox.setEditable(ready);
        totalPopVal.lock(!ready, lock);
        freePopVal.lock(!ready, lock);
        speedMinVal.lock(!ready, lock);
        speedMaxVal.lock(!ready, lock);
        spacingVal.lock(!ready, lock);
        stepVal.lock(!ready, lock);
        diffuserRadiusVal.lock(!ready, lock);

        if (d != null) {
            enabledBtn.setSelected(d.enabled);
            enabledBtn.setLabel(tr(d.enabled ? "jurisdiction.enabled" : "jurisdiction.disabled"));
            boolean hudOn = JurisdictionZones.showInfoHud(d);
            infoHudBtn.setSelected(hudOn);
            infoHudBtn.setLabel(tr(hudOn ? "jurisdiction.info_hud_on" : "jurisdiction.info_hud_off"));
            boolean blkOn = JurisdictionZones.blocksMobSpawn(d);
            blockSpawnBtn.setSelected(blkOn);
            blockSpawnBtn.setLabel(tr(blkOn ? "jurisdiction.block_spawn_on" : "jurisdiction.block_spawn_off"));
            boolean confirmingDelete = System.currentTimeMillis() <= deleteConfirmUntilMs;
            deleteBtn.setSelected(confirmingDelete);
            deleteBtn.setLabel(tr(confirmingDelete ? "jurisdiction.delete_confirm" : "jurisdiction.delete_btn"));

            syncingInputs = true;
            try {
                if (!promptBox.isFocused()) {
                    String p = JurisdictionZones.prompt(d);
                    if (!promptBox.getValue().equals(p)) promptBox.setValue(p);
                }
                if (!leavePromptBox.isFocused()) {
                    String lp = JurisdictionZones.leavePrompt(d);
                    if (!leavePromptBox.getValue().equals(lp)) leavePromptBox.setValue(lp);
                }
                if (!hexBox.isFocused()) {
                    String hex = String.format(Locale.ROOT, "#%06X", JurisdictionZones.color(d));
                    if (!hexBox.getValue().equalsIgnoreCase(hex)) hexBox.setValue(hex);
                }
            } finally {
                syncingInputs = false;
            }
        }

        // Build Tab 2 facility rows
        facilityRows.clear();
        if (pop) {
            int ry = listTop + 104 - scrollOffset;
            int btnSz = 13;
            for (CrowdData.Emitter pt : freeSpawns) {
                int quota = JurisdictionZones.freeSpawnQuota(CrowdData.EMITTERS, pt);
                int w = InfoPoints.spawnCount(pt);
                if (ry + FACILITY_ROW_H >= listTop && ry <= listBottom) {
                    int bxPlus = innerX + innerW - btnSz - 3;
                    int bxMinus = bxPlus - btnSz - 2;
                    facilityRows.add(new FacilityRow(pt, true, quota, w, innerX, ry, innerW, FACILITY_ROW_H,
                            innerX + 4, bxMinus, bxPlus, ry + (FACILITY_ROW_H - btnSz) / 2, btnSz));
                }
                ry += FACILITY_ROW_H + FACILITY_ROW_GAP;
            }
            for (CrowdData.Emitter layout : layouts) {
                int quota = layout.enabled ? CrowdRoster.requested(layout) : 0;
                int w = DiffuserData.isDiffuser(layout) ? layout.density : Math.max(1, layout.density);
                if (ry + FACILITY_ROW_H >= listTop && ry <= listBottom) {
                    int bxPlus = innerX + innerW - btnSz - 3;
                    int bxMinus = bxPlus - btnSz - 2;
                    facilityRows.add(new FacilityRow(layout, false, quota, w, innerX, ry, innerW, FACILITY_ROW_H,
                            innerX + 4, bxMinus, bxPlus, ry + (FACILITY_ROW_H - btnSz) / 2, btnSz));
                }
                ry += FACILITY_ROW_H + FACILITY_ROW_GAP;
            }
        }

        // Build Tab 3 armed force cards inside upper scrollable viewport + bind pooled UiValue size inputs
        forceCards.clear();
        unitRows.clear();
        int poolUsed = 0;
        if (fc) {
            int cardsTop = listTop + 68;
            int fy = cardsTop - scrollOffset;
            int ctrlSz = 14;
            int sizeW = 40;
            for (var entry : forces) {
                int teamNum = JurisdictionZones.teamNumber(entry.source(), entry.team(), entry.teamIndex());
                int bound = entry.source() == d ? JurisdictionZones.countBoundSpawns(CrowdData.EMITTERS, d, teamNum) : -1;
                if (fy + FORCE_CARD_H >= cardsTop && fy <= cardsBottom) {
                    int sizeX = innerX + innerW - sizeW - 4;
                    int equipX = sizeX - ctrlSz - 3;
                    int modeW = 34;
                    int modeX = innerX + innerW - modeW - 4;
                    int ctrlY = fy + 24;
                    ForceCard card = new ForceCard(entry, teamNum, bound, innerX, fy, innerW, FORCE_CARD_H,
                            modeX, fy + 4, modeW, 13,
                            equipX, sizeX, sizeW, ctrlY, ctrlSz);
                    forceCards.add(card);
                    if (poolUsed < squadSizePool.size() && ctrlY >= cardsTop && ctrlY + ctrlSz <= cardsBottom) {
                        UiValue val = squadSizePool.get(poolUsed);
                        squadSizeEntries.set(poolUsed, entry);
                        val.setX(sizeX);
                        val.setY(ctrlY);
                        val.visible = true;
                        val.lock(!ready, lock);
                        poolUsed++;
                    }
                }
                fy += FORCE_CARD_H + FORCE_CARD_GAP;
            }

            // Build bottom Model/Skin & Unit Combat Role inspector for selected squad
            var sel = resolveSelectedSquad(forces);
            inspectorAddW = 54;
            inspectorAddX = innerX + innerW - inspectorAddW;
            inspectorAddY = inspectorTop + 1;
            inspectorListTop = inspectorTop + 17;
            quickModelBtnY = listBottom - 16;
            inspectorListBottom = Math.max(inspectorListTop + 16, quickModelBtnY - 3);
            quickBtnW = Math.clamp((innerW - 6) * 26 / 100, 34, 48);
            quickSteveX = innerX;
            quickAlexX = quickSteveX + quickBtnW + 3;
            quickLibX = quickAlexX + quickBtnW + 3;
            quickLibW = Math.max(44, innerX + innerW - quickLibX);

            if (sel != null && sel.team().byObject()) {
                var objs = sel.team().objects();
                unitContentHeight = objs.size() * (UNIT_ROW_H + UNIT_ROW_GAP) + 2;
                int unitViewH = Math.max(1, inspectorListBottom - inspectorListTop);
                unitScrollOffset = Math.clamp(unitScrollOffset, 0, Math.max(0, unitContentHeight - unitViewH));
                boolean teamHasRanged = hasRangedEquip(sel.team().equipment());
                boolean canRemove = objs.size() > 1;
                int uy = inspectorListTop + 1 - unitScrollOffset;
                int roleW = 30, delW = 13;
                for (int u = 0; u < objs.size(); u++) {
                    if (uy + UNIT_ROW_H >= inspectorListTop && uy <= inspectorListBottom) {
                        CrowdTeams.ObjectKey key = objs.get(u);
                        CrowdData.Emitter.MobWeight mw = JurisdictionZones.resolveSquadUnit(sel.source(), key);
                        String unitName = mw != null ? EditScreen.mobName(mw) : MobLibrary.displayNameOf(key.id());
                        CrowdTeams.CombatRole effRole = sel.team().effectiveRole(u, teamHasRanged);
                        int delX = innerX + innerW - delW - 2;
                        int roleX = canRemove ? (delX - roleW - 2) : (innerX + innerW - roleW - 2);
                        unitRows.add(new UnitRow(u, key, unitName, effRole, canRemove,
                                innerX, uy, innerW, UNIT_ROW_H,
                                roleX, uy + 1, roleW, UNIT_ROW_H - 2,
                                delX, uy + 1, delW, UNIT_ROW_H - 2));
                    }
                    uy += UNIT_ROW_H + UNIT_ROW_GAP;
                }
            } else {
                unitContentHeight = 0;
                unitScrollOffset = 0;
            }
        }
        for (int i = poolUsed; i < squadSizePool.size(); i++) {
            UiValue val = squadSizePool.get(i);
            val.visible = false;
            squadSizeEntries.set(i, null);
            if (getFocused() == val) {
                cancelFocusedValue();
                setFocused(null);
            }
        }
    }

    private void placePinnedWidget(AbstractWidget widget, int y, boolean shown) {
        if (widget == null) return;
        widget.setY(y);
        widget.visible = shown;
        if (!widget.visible && getFocused() == widget) {
            cancelFocusedValue();
            setFocused(null);
        }
    }

    private void placeWidget(AbstractWidget widget, int virtualY, boolean shown) {
        if (widget == null) return;
        int sy = virtualY - scrollOffset;
        widget.setY(sy);
        widget.visible = shown && sy >= listTop && sy + widget.getHeight() <= listBottom;
        if (!widget.visible && getFocused() == widget) {
            cancelFocusedValue();
            setFocused(null);
        }
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && cardMenu != null) {
            cardMenu = null;
            return true;
        }
        if (getFocused() instanceof EditBox box && box.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                flushTextEdits();
                box.setFocused(false);
                setFocused(null);
                return true;
            }
            return box.keyPressed(keyCode, scanCode, modifiers) || true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public void tick() {
        if (minecraft == null || minecraft.level != world || minecraft.player == null) {
            if (minecraft != null) minecraft.setScreen(null);
            return;
        }
        if (district() == null) {
            minecraft.setScreen(parent);
            return;
        }
        if (textDirty && textSaveAtMs > 0L && System.currentTimeMillis() >= textSaveAtMs) {
            flushTextEdits();
        }
        if (terrain != null) {
            terrain.update(centerX, centerZ, zoom, mapW, mapH, world.getMaxBuildHeight() - 1);
        }
    }

    private double worldX(double x) { return centerX + (x - mapX - mapW / 2.0) / zoom; }
    private double worldZ(double y) { return centerZ + (y - mapY - mapH / 2.0) / zoom; }
    private int sx(double x) { return (int) Math.round(mapX + mapW / 2.0 + (x - centerX) * zoom); }
    private int sy(double z) { return (int) Math.round(mapY + mapH / 2.0 + (z - centerZ) * zoom); }
    private boolean overMap(double x, double y) { return x >= mapX && x < mapX + mapW && y >= mapY && y < mapY + mapH; }
    private boolean overSidebar(double x, double y) { return x >= sideX && x < sideX + sideW && y >= listTop && y < listBottom; }
    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private CrowdData.Emitter spawnPointAt(double mx, double my) {
        if (!overMap(mx, my)) return null;
        var d = district();
        if (d == null) return null;
        double bestDist = 13.5;
        CrowdData.Emitter best = null;
        for (CrowdData.Emitter pt : JurisdictionZones.allSpawnPointsInDistrict(CrowdData.EMITTERS, d)) {
            double dPx = Math.hypot(sx(pt.a[0]) - mx, sy(pt.a[2]) - my);
            if (dPx <= bestDist) {
                bestDist = dPx;
                best = pt;
            }
        }
        return best;
    }

    private boolean effectiveLayoutDrop() {
        return deployToLayout ^ Screen.hasShiftDown();
    }

    private CrowdData.Emitter layoutTargetAt(double mx, double my) {
        if (!overMap(mx, my)) return null;
        var d = district();
        if (d == null) return null;
        double wx = worldX(mx), wz = worldZ(my);
        double bestScore = Double.POSITIVE_INFINITY;
        CrowdData.Emitter best = null;
        double pickTol = Math.max(4.0, 9.0 / zoom);
        for (CrowdData.Emitter row : JurisdictionZones.governedLayouts(CrowdData.EMITTERS, d)) {
            if (DiffuserData.isDiffuser(row)) continue;
            if (row.isLine()) {
                double halfW = Math.max(0.5, row.width) * 0.5 + pickTol;
                var edge = LayoutSegments.nearest(row, wx, wz, Double.POSITIVE_INFINITY);
                if (edge != null) {
                    double dist = Math.sqrt(edge.distanceSquared());
                    if (dist <= halfW && dist < bestScore) { bestScore = dist; best = row; }
                }
            } else if ("region".equals(row.type) && CrowdBounds.inside(row, wx, wz, 0)) {
                double area = row.polygon == null ? 1e9 : CrowdBounds.area(row.polygon);
                double score = pickTol + Math.sqrt(Math.max(1.0, area)) * 0.01;
                if (score < bestScore) { bestScore = score; best = row; }
            }
        }
        return best;
    }

    private CrowdData.Emitter facilityAt(double mx, double my) {
        if (!overMap(mx, my)) return null;
        var d = district();
        if (d == null) return null;
        CrowdData.Emitter sp = spawnPointAt(mx, my);
        if (sp != null) return sp;
        double wx = worldX(mx), wz = worldZ(my);
        double bestScore = Double.POSITIVE_INFINITY;
        CrowdData.Emitter best = null;
        double pickTol = Math.max(4.0, 9.0 / zoom);
        for (CrowdData.Emitter row : JurisdictionZones.governedLayouts(CrowdData.EMITTERS, d)) {
            if (DiffuserData.isDiffuser(row)) {
                double dPx = Math.hypot(sx(row.a[0]) - mx, sy(row.a[2]) - my);
                if (dPx <= 10.0 && dPx < bestScore) { bestScore = dPx; best = row; }
                continue;
            }
            if (row.isLine()) {
                double halfW = Math.max(0.5, row.width) * 0.5 + pickTol;
                var edge = LayoutSegments.nearest(row, wx, wz, Double.POSITIVE_INFINITY);
                if (edge != null) {
                    double dist = Math.sqrt(edge.distanceSquared());
                    if (dist <= halfW && dist < bestScore) { bestScore = dist; best = row; }
                }
            } else if ("region".equals(row.type) && CrowdBounds.inside(row, wx, wz, 0)) {
                double area = row.polygon == null ? 1e9 : CrowdBounds.area(row.polygon);
                double score = pickTol + Math.sqrt(Math.max(1.0, area)) * 0.01;
                if (score < bestScore) { bestScore = score; best = row; }
            }
        }
        return best;
    }

    private double surfaceYAt(double wx, double wz) {
        if (world != null) {
            int bx = Mth.floor(wx), bz = Mth.floor(wz);
            if (world.getChunkSource().hasChunk(bx >> 4, bz >> 4)) {
                int h = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                if (h > world.getMinBuildHeight()) return h;
            }
        }
        if (minecraft != null && minecraft.player != null) return minecraft.player.getY();
        var d = district();
        return d != null && d.a != null ? d.a[1] : 64.0;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
        // Let hovered UiValue inputs step with the mouse wheel FIRST (matches all other Bustling panels!)
        for (var child : children()) {
            if (child instanceof UiValue value && value.visible && value.active && value.isMouseOver(x, y)) {
                if (value.mouseScrolled(x, y, horizontal, vertical)) return true;
            }
        }
        if (overSidebar(x, y)) {
            cardMenu = null;
            if (activeTab == Tab.FORCES && y >= inspectorTop) {
                int maxUnitScroll = Math.max(0, unitContentHeight - Math.max(1, inspectorListBottom - inspectorListTop));
                if (maxUnitScroll > 0) {
                    unitScrollOffset = Math.clamp(unitScrollOffset - (int) Math.round(vertical * 18), 0, maxUnitScroll);
                    syncLayout();
                }
                return true;
            }
            int scrollTop = activeTab == Tab.FORCES ? (listTop + 68) : listTop;
            int scrollBottom = activeTab == Tab.FORCES ? cardsBottom : listBottom;
            int maxScroll = Math.max(0, contentHeight - Math.max(1, scrollBottom - scrollTop));
            if (maxScroll > 0) {
                scrollOffset = Math.clamp(scrollOffset - (int) Math.round(vertical * 22), 0, maxScroll);
                commitOrBlurInputs();
                syncLayout();
            }
            return true;
        }
        if (overMap(x, y)) {
            double ax = worldX(x), az = worldZ(y);
            zoom = Math.clamp(zoom * Math.pow(1.25, vertical), MIN_ZOOM, MAX_ZOOM);
            centerX = Math.clamp(centerX + ax - worldX(x), -WORLD_LIMIT, WORLD_LIMIT);
            centerZ = Math.clamp(centerZ + az - worldZ(y), -WORLD_LIMIT, WORLD_LIMIT);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        // Context menu intercepts clicks BEFORE anything underneath it
        if (cardMenu != null) {
            CardContextMenu m = cardMenu;
            cardMenu = null;
            if (inRect(x, y, m.x, m.y, m.w, m.height())) {
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    int idx = (int) ((y - (m.y + 2)) / m.rowH);
                    handleCardMenuAction(m.entry, idx);
                }
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                // Allow right-clicking another card directly to move the menu
            } else {
                return true;
            }
        }

        // Dispatch to standard widgets (UiValue, EditBox, UiButton) FIRST so direct typing & clicks always work!
        if (super.mouseClicked(x, y, button)) return true;

        commitOrBlurInputs();

        // Right-click on any ForceCard opens the context menu (Edit / Equip / Save Preset / Delete)
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && activeTab == Tab.FORCES
                && overSidebar(x, y) && y >= listTop + 68 && y <= cardsBottom) {
            for (var card : forceCards) {
                if (!inRect(x, y, card.x, card.y, card.w, card.h)) continue;
                selectSquad(card.entry);
                int mw = 114, rowH = 16, mh = rowH * 4 + 4;
                int mx = Math.clamp((int) Math.round(x), 4, Math.max(4, width - mw - 4));
                int my = Math.clamp((int) Math.round(y), 4, Math.max(4, height - mh - 4));
                cardMenu = new CardContextMenu(card.entry, mx, my, mw, rowH);
                ToolSounds.step(true);
                syncLayout();
                return true;
            }
        }

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && overSidebar(x, y)) {
            if (activeTab == Tab.POPULATION && ClientCrowdStore.planningReady()) {
                for (var r : facilityRows) {
                    if (!inRect(x, y, r.x, r.y, r.w, r.h)) continue;
                    if (!r.freeSpawn && inRect(x, y, r.toggleX - 2, r.y + 4, 14, r.h - 8)) {
                        r.row.enabled = !r.row.enabled;
                        CrowdData.save();
                        WorldSystem.invalidate();
                        ToolSounds.step(true);
                        syncLayout();
                        return true;
                    }
                    if (inRect(x, y, r.minusX, r.btnY, r.btnSize, r.btnSize)) {
                        adjustFacilityWeight(r, -1);
                        return true;
                    }
                    if (inRect(x, y, r.plusX, r.btnY, r.btnSize, r.btnSize)) {
                        adjustFacilityWeight(r, +1);
                        return true;
                    }
                    focusedLayout = r.row;
                    double[] anchor = JurisdictionZones.layoutAnchorXZ(r.row);
                    centerX = anchor[0];
                    centerZ = anchor[1];
                    return true;
                }
            }
            if (activeTab == Tab.FORCES && y >= listTop + 68 && y <= cardsBottom) {
                for (var card : forceCards) {
                    if (!inRect(x, y, card.x, card.y, card.w, card.h)) continue;
                    selectSquad(card.entry);
                    if (ClientCrowdStore.planningReady()) {
                        if (inRect(x, y, card.modeX, card.modeY, card.modeW, card.modeH)) {
                            if (JurisdictionZones.cycleSquadMode(card.entry.source(), card.entry.teamIndex())) {
                                CrowdData.save();
                                WorldSystem.invalidate();
                                ToolSounds.step(true);
                                syncLayout();
                            }
                            return true;
                        }
                        if (inRect(x, y, card.equipX, card.ctrlY, card.ctrlSize, card.ctrlSize)) {
                            flushTextEdits();
                            ToolSounds.gear();
                            if (minecraft != null) {
                                minecraft.setScreen(new CrowdEquipmentScreen(this, card.entry.source(), card.entry.team(), card.entry.label()));
                            }
                            return true;
                        }
                    }
                    draggingGroup = card.entry;
                    dragStartX = x;
                    dragStartY = y;
                    draggingActive = false;
                    syncLayout();
                    return true;
                }
            }
            if (activeTab == Tab.FORCES && y >= inspectorTop && ClientCrowdStore.planningReady()) {
                var dCur = district();
                var forces = dCur == null ? List.<JurisdictionZones.ArmedGroupEntry>of() : JurisdictionZones.collectArmedGroups(CrowdData.EMITTERS, dCur);
                var sel = resolveSelectedSquad(forces);
                if (sel != null) {
                    if (inRect(x, y, inspectorAddX, inspectorAddY, inspectorAddW, 14)
                            || inRect(x, y, quickLibX, quickModelBtnY, quickLibW, 15)) {
                        openModelPicker(sel);
                        return true;
                    }
                    if (inRect(x, y, quickSteveX, quickModelBtnY, quickBtnW, 15)) {
                        quickApplyDefaultModel(sel, "bustling:steve", "Steve", !Screen.hasShiftDown());
                        return true;
                    }
                    if (inRect(x, y, quickAlexX, quickModelBtnY, quickBtnW, 15)) {
                        quickApplyDefaultModel(sel, "bustling:alex", "Alex", !Screen.hasShiftDown());
                        return true;
                    }
                    if (y >= inspectorListTop && y <= inspectorListBottom) {
                        for (var u : unitRows) {
                            if (inRect(x, y, u.roleX, u.roleY, u.roleW, u.roleH)) {
                                CrowdTeams.CombatRole next = u.effectiveRole.next();
                                if (JurisdictionZones.setSquadUnitRole(sel.source(), sel.teamIndex(), u.unitIndex, next)) {
                                    CrowdData.save();
                                    WorldSystem.invalidate();
                                    ToolSounds.step(true);
                                    syncLayout();
                                }
                                return true;
                            }
                            if (u.canRemove && inRect(x, y, u.delX, u.delY, u.delW, u.delH)) {
                                if (JurisdictionZones.removeUnitFromSquad(sel.source(), sel.teamIndex(), u.unitIndex)) {
                                    CrowdData.save();
                                    WorldSystem.invalidate();
                                    ToolSounds.deleted();
                                    syncLayout();
                                }
                                return true;
                            }
                        }
                    }
                }
            }
        }

        if (overMap(x, y)) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && ClientCrowdStore.planningReady()) {
                var sp = spawnPointAt(x, y);
                if (sp != null && JurisdictionZones.isDistrictArmedSpawn(sp)) {
                    CrowdData.EMITTERS.remove(sp);
                    CrowdData.save();
                    WorldSystem.invalidate();
                    ToolSounds.deleted();
                    showNotice(tr("jurisdiction.armed_spawn_removed"), 0xfffda4af);
                    if (focusedLayout == sp) focusedLayout = null;
                    syncLayout();
                    return true;
                }
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    var clicked = facilityAt(x, y);
                    if (clicked != null) focusedLayout = clicked;
                }
                panning = true;
                return true;
            }
        }
        return false;
    }

    private void handleCardMenuAction(JurisdictionZones.ArmedGroupEntry entry, int actionIndex) {
        if (entry == null) return;
        switch (actionIndex) {
            case 0 -> {
                selectSquad(entry);
                openModelPicker(entry);
            }
            case 1 -> {
                if (!ClientCrowdStore.planningReady() || minecraft == null) return;
                flushTextEdits();
                ToolSounds.gear();
                minecraft.setScreen(new CrowdEquipmentScreen(this, entry.source(), entry.team(), entry.label()));
            }
            case 2 -> {
                if (!ClientCrowdStore.planningReady() || minecraft == null) return;
                flushTextEdits();
                ToolSounds.gear();
                minecraft.setScreen(SquadPresetScreen.openSave(this, entry.source(), entry.team(),
                        entry.label(), () -> showNotice(tr("preset.saved_short"), 0xff6ee7b7)));
            }
            case 3 -> deleteSquadEntry(entry);
            default -> {}
        }
    }

    private static boolean hasRangedEquip(CrowdLoadouts.Profile profile) {
        if (profile == null || profile.rows() == null || profile.rows().isEmpty()) return false;
        var mainHand = profile.rows().get(0);
        if (mainHand == null) return false;
        for (var choice : mainHand) {
            if (choice == null || choice.empty() || choice.percent() <= 0) continue;
            String id = choice.item();
            if (choice.gun() != null || id.startsWith("tacz:")
                    || "minecraft:bow".equals(id) || "minecraft:crossbow".equals(id) || "minecraft:trident".equals(id)) {
                return true;
            }
        }
        return false;
    }

    static String combatRoleLabel(CrowdTeams.CombatRole role) {
        if (role == null) return tr("combat_role.melee");
        return switch (role) {
            case RANGED -> tr("combat_role.ranged");
            case MELEE -> tr("combat_role.melee");
            case FLEE -> tr("combat_role.flee");
        };
    }

    static int combatRoleBg(CrowdTeams.CombatRole role, boolean hovered) {
        if (role == CrowdTeams.CombatRole.RANGED) return hovered ? 0xff1c4a63 : 0xff123245;
        if (role == CrowdTeams.CombatRole.FLEE) return hovered ? 0xff4c2970 : 0xff311a4a;
        return hovered ? 0xff593d18 : 0xff3d2a10;
    }

    static int combatRoleFg(CrowdTeams.CombatRole role) {
        if (role == CrowdTeams.CombatRole.RANGED) return 0xff7dd3fc;
        if (role == CrowdTeams.CombatRole.FLEE) return 0xffd8b4fe;
        return 0xfffcd34d;
    }

    private void adjustFacilityWeight(FacilityRow r, int delta) {
        if (r.freeSpawn) {
            int next = Math.clamp(InfoPoints.spawnCount(r.row) + delta, 1, InfoPoints.MAX_SPAWN_COUNT);
            r.row.spawnCount = next;
        } else if (DiffuserData.isDiffuser(r.row)) {
            r.row.density = Math.clamp(r.row.density + delta * 5, 1, 200);
            DiffuserData.refresh(r.row);
        } else {
            r.row.density = Math.clamp(r.row.density + delta * 5, 1, 200);
            r.row.applyDensity();
        }
        CrowdData.save();
        WorldSystem.invalidate();
        ToolSounds.step(true);
        syncLayout();
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (draggingGroup != null && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (!draggingActive && Math.hypot(x - dragStartX, y - dragStartY) >= 4.0) {
                draggingActive = true;
            }
            return true;
        }
        if (panning) {
            centerX = Math.clamp(centerX - dx / zoom, -WORLD_LIMIT, WORLD_LIMIT);
            centerZ = Math.clamp(centerZ - dy / zoom, -WORLD_LIMIT, WORLD_LIMIT);
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (draggingGroup != null && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            var entry = draggingGroup;
            boolean wasDragging = draggingActive;
            draggingGroup = null;
            draggingActive = false;
            var d = district();
            if (!wasDragging && d != null) {
                if (entry.source() == d) {
                    int tNum = JurisdictionZones.teamNumber(d, entry.team(), entry.teamIndex());
                    for (CrowdData.Emitter sp : JurisdictionZones.armedSpawnPoints(CrowdData.EMITTERS, d)) {
                        if (JurisdictionZones.districtArmedTeamNumber(sp) == tNum && sp.a != null) {
                            focusedLayout = sp;
                            centerX = sp.a[0];
                            centerZ = sp.a[2];
                            break;
                        }
                    }
                } else {
                    focusedLayout = entry.source();
                    double[] anchor = JurisdictionZones.layoutAnchorXZ(entry.source());
                    centerX = anchor[0];
                    centerZ = anchor[1];
                }
                return true;
            }
            if (wasDragging && d != null && overMap(x, y) && ClientCrowdStore.planningReady()) {
                if (effectiveLayoutDrop()) {
                    CrowdData.Emitter target = layoutTargetAt(x, y);
                    if (target == null) {
                        showNotice(tr("jurisdiction.force_drop_need_layout"), 0xfffda4af);
                    } else if (target == entry.source()) {
                        showNotice(tr("jurisdiction.force_drop_same"), 0xfffcd34d);
                    } else if (JurisdictionZones.deployArmedGroup(CrowdData.EMITTERS, d, entry.source(),
                            entry.teamIndex(), entry.team(), target, Screen.hasControlDown())) {
                        CrowdData.save();
                        WorldSystem.invalidate();
                        ToolSounds.commit();
                        focusedLayout = target;
                        String kind = target.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
                        showNotice(tr("jurisdiction.force_deploy_ok", entry.label(), kind), 0xff6ee7b7);
                        syncLayout();
                    } else {
                        showNotice(tr("jurisdiction.force_drop_full"), 0xfffda4af);
                    }
                } else {
                    CrowdData.Emitter hitSpawn = spawnPointAt(x, y);
                    if (hitSpawn != null) {
                        int dIdx = JurisdictionZones.ensureDistrictSquadIndex(d, entry.source(), entry.teamIndex(), entry.team());
                        List<CrowdTeams.Team> dTeams = CrowdTeams.of(d);
                        if (dIdx >= 0 && dIdx < dTeams.size()
                                && JurisdictionZones.bindSpawnPointToSquad(d, dTeams.get(dIdx), dIdx, hitSpawn)) {
                            CrowdData.save();
                            WorldSystem.invalidate();
                            ToolSounds.commit();
                            focusedLayout = hitSpawn;
                            showNotice(tr("jurisdiction.force_bind_spawn_ok", entry.label()), 0xfffcd34d);
                            syncLayout();
                        } else {
                            showNotice(tr("jurisdiction.force_drop_full"), 0xfffda4af);
                        }
                    } else {
                        double wx = worldX(x), wz = worldZ(y);
                        if (JurisdictionZones.pointInPolygonXZ(d.polygon, wx, wz)) {
                            int dIdx = JurisdictionZones.ensureDistrictSquadIndex(d, entry.source(), entry.teamIndex(), entry.team());
                            List<CrowdTeams.Team> dTeams = CrowdTeams.of(d);
                            if (dIdx >= 0 && dIdx < dTeams.size()) {
                                double wy = surfaceYAt(wx, wz);
                                CrowdData.Emitter created = JurisdictionZones.createArmedSpawnPoint(d, dTeams.get(dIdx), dIdx, wx, wy, wz);
                                if (created != null) {
                                    CrowdData.EMITTERS.add(created);
                                    CrowdData.save();
                                    WorldSystem.invalidate();
                                    ToolSounds.commit();
                                    focusedLayout = created;
                                    showNotice(tr("jurisdiction.force_create_spawn_ok", entry.label()), 0xfffcd34d);
                                    syncLayout();
                                }
                            } else {
                                showNotice(tr("jurisdiction.force_drop_full"), 0xfffda4af);
                            }
                        } else {
                            showNotice(tr("jurisdiction.force_drop_outside"), 0xfffda4af);
                        }
                    }
                }
            }
            return true;
        }
        if (panning && (button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE)) {
            panning = false;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    // -------------------------------------------------------------------------
    // Rendering: Clean Large Map + Polished 3-Tab Sidebar + Drag Overlay
    // -------------------------------------------------------------------------

    @Override protected void drawContent(GuiGraphics g, int mouseX, int mouseY, float frame) {
        syncLayout();
        var d = district();
        if (d == null) return;

        // Left: Large Interactive Map
        g.fill(mapX - 1, mapY - 1, mapX + mapW + 1, mapY + mapH + 1, 0xff273748);
        g.fill(mapX, mapY, mapX + mapW, mapY + mapH, 0xff141e29);

        boolean layoutDropMode = draggingActive && effectiveLayoutDrop();
        CrowdData.Emitter dropLayout = layoutDropMode ? layoutTargetAt(mouseX, mouseY) : null;
        CrowdData.Emitter dropSpawn = (draggingActive && !layoutDropMode) ? spawnPointAt(mouseX, mouseY) : null;
        boolean dropInsideDistrict = draggingActive && !layoutDropMode && dropSpawn == null && overMap(mouseX, mouseY)
                && JurisdictionZones.pointInPolygonXZ(d.polygon, worldX(mouseX), worldZ(mouseY));
        CrowdData.Emitter hoveredMap = !draggingActive ? facilityAt(mouseX, mouseY) : (layoutDropMode ? dropLayout : dropSpawn);
        var layouts = JurisdictionZones.governedLayouts(CrowdData.EMITTERS, d);
        var freeSpawns = JurisdictionZones.freeSpawnPoints(CrowdData.EMITTERS, d);
        var armedSpawns = JurisdictionZones.armedSpawnPoints(CrowdData.EMITTERS, d);
        var allSpawns = JurisdictionZones.allSpawnPointsInDistrict(CrowdData.EMITTERS, d);

        g.enableScissor(mapX, mapY, mapX + mapW, mapY + mapH);
        try {
            if (terrain != null) {
                terrain.draw(g, centerX, centerZ, zoom, mapX, mapY, mapW, mapH, world.getMaxBuildHeight() - 1);
            }
            int dRgb = JurisdictionZones.color(d);
            drawPolygonFill(g, d, (d.enabled ? 0x26000000 : 0x12000000) | dRgb);
            drawPolygonBorder(g, d, 0xff000000 | dRgb, 2.0f);

            // Areas
            for (CrowdData.Emitter row : layouts) {
                if (DiffuserData.isDiffuser(row) || row.isLine()) continue;
                boolean isDrop = row == dropLayout;
                boolean focus = isDrop || row == focusedLayout || row == hoveredMap;
                int base = isDrop ? DROP_HIGHLIGHT : (row.enabled ? AREA_COLOR : 0xff5a6674);
                drawPolygonFill(g, row, (isDrop ? 0x5c000000 : focus ? 0x4e000000 : 0x32000000) | (base & 0x00FFFFFF));
                drawPolygonBorder(g, row, base, isDrop ? 2.6f : focus ? 2.0f : 1.2f);
            }
            // Paths
            for (CrowdData.Emitter row : layouts) {
                if (!row.isLine()) continue;
                boolean isDrop = row == dropLayout;
                boolean focus = isDrop || row == focusedLayout || row == hoveredMap;
                int base = isDrop ? DROP_HIGHLIGHT : (row.enabled ? PATH_COLOR : 0xff5a6674);
                drawPath(g, row, base, focus);
            }
            // Diffusers
            for (CrowdData.Emitter row : layouts) {
                if (!DiffuserData.isDiffuser(row)) continue;
                drawDevice(g, row, row == focusedLayout || row == hoveredMap);
            }
            // All spawn points inside district (normal layout spawns shown subtly so squads can drop onto them)
            for (CrowdData.Emitter pt : allSpawns) {
                if (JurisdictionZones.isDistrictArmedSpawn(pt) || freeSpawns.contains(pt)) continue;
                int px = sx(pt.a[0]), py = sy(pt.a[2]);
                if (px < mapX - 8 || px >= mapX + mapW + 8 || py < mapY - 8 || py >= mapY + mapH + 8) continue;
                boolean drop = pt == dropSpawn;
                int c = drop ? DROP_HIGHLIGHT : NORMAL_SPAWN_COLOR;
                g.fill(px - 3, py - 3, px + 4, py + 4, 0xff141c26);
                g.fill(px - 2, py - 2, px + 3, py + 3, c);
            }
            // Free spawn points (violet diamond)
            for (CrowdData.Emitter pt : freeSpawns) {
                int px = sx(pt.a[0]), py = sy(pt.a[2]);
                if (px < mapX - 8 || px >= mapX + mapW + 8 || py < mapY - 8 || py >= mapY + mapH + 8) continue;
                boolean drop = pt == dropSpawn;
                boolean focus = pt == focusedLayout || pt == hoveredMap;
                int c = drop ? DROP_HIGHLIGHT : (focus ? 0xfff5d0fe : FREE_SPAWN_COLOR);
                g.fill(px - 2, py - 4, px + 3, py + 5, 0xff141c26);
                g.fill(px - 4, py - 2, px + 5, py + 3, 0xff141c26);
                g.fill(px - 2, py - 3, px + 3, py + 4, c);
                g.fill(px - 3, py - 2, px + 4, py + 3, c);
                int quota = JurisdictionZones.freeSpawnQuota(CrowdData.EMITTERS, pt);
                String tag = "自由 ×" + quota;
                int tw = font.width(tag);
                g.fill(px + 6, py - 5, px + 10 + tw, py + 6, 0xc8121a24);
                g.drawString(font, tag, px + 8, py - 3, 0xffe9d5ff, false);
            }
            // District Armed Spawn Points (amber-gold diamond)
            for (CrowdData.Emitter pt : armedSpawns) {
                int px = sx(pt.a[0]), py = sy(pt.a[2]);
                if (px < mapX - 8 || px >= mapX + mapW + 8 || py < mapY - 8 || py >= mapY + mapH + 8) continue;
                boolean drop = pt == dropSpawn;
                boolean focus = pt == focusedLayout || pt == hoveredMap;
                int c = drop ? 0xfffef08a : (focus ? 0xfffde68a : ARMED_SPAWN_COLOR);
                g.fill(px - 3, py - 5, px + 4, py + 6, 0xff141c26);
                g.fill(px - 5, py - 3, px + 6, py + 4, 0xff141c26);
                g.fill(px - 2, py - 4, px + 3, py + 5, c);
                g.fill(px - 4, py - 2, px + 5, py + 3, c);
                int men = CrowdRoster.requested(pt);
                int teamNum = JurisdictionZones.districtArmedTeamNumber(pt);
                String tag = "⚔ 武装" + (teamNum > 0 ? "#" + teamNum : "") + " ×" + men;
                int tw = font.width(tag);
                g.fill(px + 7, py - 5, px + 11 + tw, py + 6, 0xd82b1f0b);
                g.drawString(font, tag, px + 9, py - 3, 0xfffef08a, false);
            }
            // Live drop reticle / overwrite ring when dragging a squad onto map
            if (dropSpawn != null && dropSpawn.a != null) {
                int spx = sx(dropSpawn.a[0]), spy = sy(dropSpawn.a[2]);
                g.renderOutline(spx - 8, spy - 8, 17, 17, DROP_HIGHLIGHT);
                g.renderOutline(spx - 6, spy - 6, 13, 13, 0xfffef08a);
            } else if (dropInsideDistrict) {
                g.fill(mouseX - 6, mouseY, mouseX + 7, mouseY + 1, DROP_HIGHLIGHT);
                g.fill(mouseX, mouseY - 6, mouseX + 1, mouseY + 7, DROP_HIGHLIGHT);
                g.renderOutline(mouseX - 4, mouseY - 4, 9, 9, DROP_HIGHLIGHT);
            }
            // Crisp facility badges
            for (CrowdData.Emitter row : layouts) {
                double[] anchor = JurisdictionZones.layoutAnchorXZ(row);
                int ax = sx(anchor[0]), ay = sy(anchor[1]);
                if (ax < mapX - 45 || ax >= mapX + mapW + 45 || ay < mapY - 14 || ay >= mapY + mapH + 14) continue;
                String kind = DiffuserData.isDiffuser(row) ? tr("jurisdiction.layout_diffuser")
                        : row.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
                int pop = row.enabled ? CrowdRoster.requested(row) : 0;
                int armedPop = row.enabled ? CrowdRoster.formationCount(row) : 0;
                String badge = armedPop > 0 ? (kind + " · " + pop + "人 ⚔" + armedPop) : (kind + " · " + pop + "人");
                int bw = font.width(badge);
                int bx = ax - bw / 2;
                int by = ay - 5;
                int bg = row == focusedLayout ? 0xde1d3147 : 0xb8121b26;
                int fg = row.enabled ? 0xffe2e8f0 : 0xff7c8b9c;
                g.fill(bx - 3, by - 1, bx + bw + 3, by + 10, bg);
                g.drawString(font, badge, bx, by + 1, fg, false);
            }
            // Player position marker
            if (minecraft != null && minecraft.player != null) {
                int plx = sx(minecraft.player.getX()), ply = sy(minecraft.player.getZ());
                g.fill(plx - 3, ply - 3, plx + 4, ply + 4, 0xff0f172a);
                g.fill(plx - 2, ply - 2, plx + 3, ply + 3, 0xff38bdf8);
            }
        } finally {
            g.disableScissor();
        }

        // Bottom-left compact map legend pill
        String legend = "■条带  ■区域  ■扩散  ◆自由  ◆武装";
        int lw = font.width(legend) + 12;
        int lx = mapX + 6, ly = mapY + mapH - 18;
        g.fill(lx, ly, lx + lw, ly + 13, 0xc4101822);
        int cx = lx + 5;
        g.drawString(font, "■", cx, ly + 3, PATH_COLOR, false); cx += font.width("■");
        g.drawString(font, "条带 ", cx, ly + 3, 0xffcbd5e1, false); cx += font.width("条带 ");
        g.drawString(font, "■", cx, ly + 3, AREA_COLOR, false); cx += font.width("■");
        g.drawString(font, "区域 ", cx, ly + 3, 0xffcbd5e1, false); cx += font.width("区域 ");
        g.drawString(font, "■", cx, ly + 3, DEVICE_COLOR, false); cx += font.width("■");
        g.drawString(font, "扩散 ", cx, ly + 3, 0xffcbd5e1, false); cx += font.width("扩散 ");
        g.drawString(font, "◆", cx, ly + 3, FREE_SPAWN_COLOR, false); cx += font.width("◆");
        g.drawString(font, "自由 ", cx, ly + 3, 0xffcbd5e1, false); cx += font.width("自由 ");
        g.drawString(font, "◆", cx, ly + 3, ARMED_SPAWN_COLOR, false); cx += font.width("◆");
        g.drawString(font, "武装", cx, ly + 3, 0xfffef08a, false);

        // Top drag banner / bottom toast notice
        if (!draggingActive && overSidebar(mouseX, mouseY)) {
            String customTip = hoverSidebarTip(mouseX, mouseY);
            if (customTip != null) {
                g.flush();
                UiKit.tooltip(g, customTip, mouseX, mouseY);
            }
        }
        if (draggingActive && draggingGroup != null) {
            String hint;
            if (layoutDropMode) {
                if (dropLayout != null) {
                    String kind = dropLayout.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
                    hint = dropLayout == draggingGroup.source()
                            ? tr("jurisdiction.force_drop_same")
                            : tr("jurisdiction.force_drop_ready", draggingGroup.label(), kind);
                } else {
                    hint = tr("jurisdiction.force_drag_hint_layout");
                }
            } else {
                hint = dropSpawn != null
                        ? tr("jurisdiction.force_drop_spawn_ready", draggingGroup.label())
                        : dropInsideDistrict
                        ? tr("jurisdiction.force_drop_place_ready", draggingGroup.label())
                        : tr("jurisdiction.force_drag_hint_spawn");
            }
            int hw = font.width(hint);
            int hx = mapX + (mapW - hw) / 2;
            g.fill(hx - 8, mapY + 6, hx + hw + 8, mapY + 21, 0xe41f2937);
            g.fill(hx - 8, mapY + 20, hx + hw + 8, mapY + 21, DROP_HIGHLIGHT);
            g.drawString(font, hint, hx, mapY + 10, 0xfffef08a, false);
        } else if (!notice.isEmpty() && System.currentTimeMillis() < noticeUntilMs) {
            int nw = font.width(notice);
            int nx = mapX + (mapW - nw) / 2;
            g.fill(nx - 8, mapY + mapH - 22, nx + nw + 8, mapY + mapH - 6, 0xe4101a26);
            g.drawString(font, notice, nx, mapY + mapH - 18, noticeColor, false);
        } else if (hoveredMap != null && JurisdictionZones.isDistrictArmedSpawn(hoveredMap)) {
            String tip = tr("jurisdiction.armed_spawn_hover_hint");
            int nw = font.width(tip);
            int nx = mapX + mapW - nw - 12;
            g.fill(nx - 6, mapY + mapH - 18, nx + nw + 6, mapY + mapH - 5, 0xd41c1917);
            g.drawString(font, tip, nx, mapY + mapH - 15, 0xfffde68a, false);
        }

        // Right Sidebar backdrop
        g.fill(sideX, tabBarY - 1, sideX + sideW, listBottom + 1, 0xff15202c);
        g.fill(sideX, tabBarY - 1, sideX + 1, listBottom + 1, 0xff28384a);
        g.fill(sideX + 4, listTop - 2, sideX + sideW - 4, listTop - 1, 0xff000000 | activeTab.color);

        int innerX = sideX + 6;
        int innerW = sideW - 12;
        int labelW = Math.max(46, innerW - Math.clamp(innerW / 2 - 2, 68, 92) - 4);

        if (activeTab == Tab.FORCES) {
            drawForcesHeader(g, armedSpawns, innerX, innerW);
        }
        int scissorTop = activeTab == Tab.FORCES ? (listTop + 68) : listTop;
        int scissorBottom = activeTab == Tab.FORCES ? cardsBottom : listBottom;
        g.enableScissor(sideX + 1, scissorTop, sideX + sideW - 1, scissorBottom);
        try {
            if (activeTab == Tab.OVERVIEW) {
                drawOverviewTab(g, d, layouts, freeSpawns, armedSpawns, innerX, innerW, labelW);
            } else if (activeTab == Tab.POPULATION) {
                drawPopulationTab(g, d, layouts, freeSpawns, innerX, innerW, labelW, mouseX, mouseY);
            } else {
                drawForcesTab(g, d, armedSpawns, innerX, innerW, mouseX, mouseY);
            }
        } finally {
            g.disableScissor();
        }

        // Scrollbar thumb for main sidebar list
        int viewportH = Math.max(1, scissorBottom - scissorTop);
        int maxScroll = Math.max(0, contentHeight - viewportH);
        if (maxScroll > 0) {
            int trackH = Math.max(10, viewportH - 4);
            int thumbH = Math.max(20, (int) ((long) trackH * viewportH / Math.max(1, contentHeight)));
            int thumbY = scissorTop + 2 + (int) ((long) (trackH - thumbH) * scrollOffset / maxScroll);
            g.fill(sideX + sideW - 3, thumbY, sideX + sideW - 1, thumbY + thumbH, 0x99000000 | activeTab.color);
        }

        if (activeTab == Tab.FORCES) {
            drawSquadInspector(g, d, innerX, innerW, mouseX, mouseY);
        }
    }

    private void drawOverviewTab(GuiGraphics g, CrowdData.Emitter d, List<CrowdData.Emitter> layouts,
                                 List<CrowdData.Emitter> freeSpawns, List<CrowdData.Emitter> armedSpawns,
                                 int innerX, int innerW, int labelW) {
        int y = listTop + 4 - scrollOffset;
        drawSection(g, innerX, y, innerW, tr("jurisdiction.section_base"), Tab.OVERVIEW.color);
        g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.prompt"), innerW), innerX, y + 71, UiTheme.muted, false);
        g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.leave_prompt"), innerW), innerX, y + 101, UiTheme.muted, false);
        g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.color"), innerW), innerX, y + 131, UiTheme.muted, false);

        int paths = 0, areas = 0, devs = 0;
        for (var l : layouts) {
            if (DiffuserData.isDiffuser(l)) devs++;
            else if (l.isLine()) paths++;
            else areas++;
        }
        String stats = tr("jurisdiction.overview_stats_v2", paths, areas, devs, freeSpawns.size(), armedSpawns.size());
        g.fill(innerX, y + 197, innerX + innerW, y + 211, 0xff1c2b3a);
        g.drawString(font, UiKit.ellipsis(font, stats, innerW - 8), innerX + 4, y + 201, 0xffa7f3d0, false);

        g.drawString(font, UiKit.ellipsis(font, tr("tool.speed_min"), labelW), innerX, y + 219, UiTheme.text, false);
        g.drawString(font, UiKit.ellipsis(font, tr("tool.speed_max"), labelW), innerX, y + 238, UiTheme.text, false);
        g.drawString(font, UiKit.ellipsis(font, tr("tool.spacing"), labelW), innerX, y + 257, UiTheme.text, false);
        g.drawString(font, UiKit.ellipsis(font, tr("common.step"), labelW), innerX, y + 276, UiTheme.text, false);
        g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.diffuser_radius"), labelW), innerX, y + 295, UiTheme.text, false);
    }

    private void drawPopulationTab(GuiGraphics g, CrowdData.Emitter d, List<CrowdData.Emitter> layouts,
                                   List<CrowdData.Emitter> freeSpawns, int innerX, int innerW, int labelW,
                                   int mouseX, int mouseY) {
        int y = listTop + 4 - scrollOffset;
        drawSection(g, innerX, y, innerW, tr("jurisdiction.section_pop"), Tab.POPULATION.color);
        g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.total_pop"), labelW), innerX, y + 18, UiTheme.text, false);
        g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.free_pop"), labelW), innerX, y + 37, UiTheme.text, false);

        int totalPop = JurisdictionZones.totalPopulation(d);
        int freeUsed = freeSpawns.isEmpty() ? 0 : Math.min(totalPop, JurisdictionZones.freeSpawnPopulation(d));
        int layoutUsed = 0, armedUsed = 0;
        for (var l : layouts) {
            if (!l.enabled) continue;
            layoutUsed += CrowdRoster.requested(l);
            armedUsed += CrowdRoster.formationCount(l);
        }
        int barY = y + 72;
        int barH = 7;
        g.fill(innerX, barY, innerX + innerW, barY + barH, 0xff223040);
        if (totalPop > 0) {
            int armedW = (int) Math.round(innerW * (Math.min(totalPop, armedUsed) / (double) totalPop));
            int ambW = (int) Math.round(innerW * (Math.max(0, layoutUsed - armedUsed) / (double) totalPop));
            int freeW = (int) Math.round(innerW * (freeUsed / (double) totalPop));
            int bx = innerX;
            if (armedW > 0) { g.fill(bx, barY, Math.min(innerX + innerW, bx + armedW), barY + barH, 0xfff59e0b); bx += armedW; }
            if (ambW > 0)   { g.fill(bx, barY, Math.min(innerX + innerW, bx + ambW), barY + barH, 0xff60a5fa); bx += ambW; }
            if (freeW > 0)  { g.fill(bx, barY, Math.min(innerX + innerW, bx + freeW), barY + barH, FREE_SPAWN_COLOR); }
        }
        String summary = tr("jurisdiction.pop_summary", layoutUsed, freeUsed, freeSpawns.size());
        g.drawString(font, UiKit.ellipsis(font, summary, innerW), innerX, barY + 10, 0xff93c5fd, false);

        drawSection(g, innerX, y + 90, innerW, tr("jurisdiction.facility_quotas"), Tab.POPULATION.color);
        if (facilityRows.isEmpty()) {
            g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.no_facilities"), innerW), innerX, y + 106, UiTheme.muted, false);
            return;
        }
        for (var r : facilityRows) {
            boolean hovered = inRect(mouseX, mouseY, r.x, r.y, r.w, r.h);
            boolean focused = r.row == focusedLayout;
            int bg = focused ? 0xff22364d : hovered ? 0xff1d2d3f : 0xff192634;
            int stripe = r.freeSpawn ? FREE_SPAWN_COLOR
                    : DiffuserData.isDiffuser(r.row) ? DEVICE_COLOR
                    : r.row.isLine() ? PATH_COLOR : AREA_COLOR;
            g.fill(r.x, r.y, r.x + r.w, r.y + r.h, bg);
            g.fill(r.x, r.y, r.x + 2, r.y + r.h, stripe);

            int dotColor = (r.freeSpawn || r.row.enabled) ? 0xff34d399 : 0xff475569;
            g.fill(r.toggleX + 1, r.y + 9, r.toggleX + 7, r.y + 15, dotColor);

            String kind = r.freeSpawn ? tr("jurisdiction.free_spawn_tag")
                    : DiffuserData.isDiffuser(r.row) ? tr("jurisdiction.layout_diffuser")
                    : r.row.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
            int textMax = Math.max(40, r.minusX - (r.toggleX + 12));
            g.drawString(font, UiKit.ellipsis(font, kind + " · " + r.allocated + "人", textMax),
                    r.toggleX + 11, r.y + 4, (r.freeSpawn || r.row.enabled) ? 0xfff1f5f9 : 0xff64748b, false);
            g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.weight_tag", r.weight), textMax),
                    r.toggleX + 11, r.y + 15, 0xff94a3b8, false);

            drawMiniBtn(g, r.minusX, r.btnY, r.btnSize, "-", inRect(mouseX, mouseY, r.minusX, r.btnY, r.btnSize, r.btnSize), 0xffcbd5e1);
            drawMiniBtn(g, r.plusX, r.btnY, r.btnSize, "+", inRect(mouseX, mouseY, r.plusX, r.btnY, r.btnSize, r.btnSize), 0xff93c5fd);
        }
    }

    private void drawForcesHeader(GuiGraphics g, List<CrowdData.Emitter> armedSpawns, int innerX, int innerW) {
        int y = listTop + 42;
        g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.forces_summary_v3", recognizedLayoutSquadCount, unassignedSquadCount, armedSpawns.size()), innerW),
                innerX, y, 0xfffcd34d, false);
        g.drawString(font, UiKit.ellipsis(font, tr(deployToLayout ? "jurisdiction.forces_hint_layout" : "jurisdiction.forces_hint_spawn"), innerW),
                innerX, y + 12, 0xff94a3b8, false);
        g.fill(innerX, listTop + 65, innerX + innerW, listTop + 66, 0x55f59e0b);
    }

    private void drawForcesTab(GuiGraphics g, CrowdData.Emitter d, List<CrowdData.Emitter> armedSpawns,
                               int innerX, int innerW, int mouseX, int mouseY) {
        if (forceCards.isEmpty()) {
            int ey = listTop + 72;
            g.fill(innerX, ey, innerX + innerW, ey + 38, 0xff1a2736);
            g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.no_forces_v2"), innerW - 8), innerX + 4, ey + 7, 0xffcbd5e1, false);
            g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.no_forces_spawn_tip"), innerW - 8), innerX + 4, ey + 20, UiTheme.muted, false);
            return;
        }
        for (var card : forceCards) {
            boolean isReserve = card.entry.source() == d;
            boolean isSelected = card.entry.source() == selectedSquadOwner && card.entry.teamIndex() == selectedSquadTeamIndex;
            boolean hovered = cardMenu == null && inRect(mouseX, mouseY, card.x, card.y, card.w, card.h);
            boolean draggingThis = draggingActive && draggingGroup == card.entry;
            int bg = draggingThis ? 0xff362e1e : isSelected ? 0xff223449 : hovered ? 0xff1f2f41 : 0xff192634;
            int bar = isSelected ? 0xfffbbf24
                    : isReserve ? (card.boundCount > 0 ? 0xfff59e0b : 0xffc084fc)
                    : (card.entry.armed() ? 0xfff59e0b : 0xff38bdf8);
            g.fill(card.x, card.y, card.x + card.w, card.y + card.h, bg);
            g.fill(card.x, card.y, card.x + 3, card.y + card.h, bar);
            g.fill(card.x, card.y + card.h - 1, card.x + card.w, card.y + card.h, isSelected ? 0x88fbbf24 : 0xff26374a);

            g.drawString(font, "⋮", card.x + 5, card.y + 6, 0xff64748b, false);

            int titleW = Math.max(40, card.modeX - (card.x + 14));
            String title = card.entry.label();
            g.drawString(font, UiKit.ellipsis(font, title, titleW), card.x + 12, card.y + 6, 0xfff8fafc, false);

            boolean modeHov = cardMenu == null && inRect(mouseX, mouseY, card.modeX, card.modeY, card.modeW, card.modeH);
            g.fill(card.modeX, card.modeY, card.modeX + card.modeW, card.modeY + card.modeH, modeHov ? 0xff334963 : 0xff243548);
            String mTxt = modeLabel(card.entry.team().mode());
            g.drawString(font, mTxt, card.modeX + (card.modeW - font.width(mTxt)) / 2, card.modeY + 3, 0xfffef08a, false);

            String loc;
            int locBg, locFg;
            if (isReserve) {
                if (card.boundCount > 0) {
                    loc = tr("jurisdiction.force_bound_spawns", card.boundCount);
                    locBg = 0xff2f2612; locFg = 0xfffde68a;
                } else {
                    loc = tr("jurisdiction.force_unassigned_badge");
                    locBg = 0xff2c1f3a; locFg = 0xffe9d5ff;
                }
            } else {
                String srcKind = card.entry.source().isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
                loc = tr(card.entry.armed() ? "jurisdiction.force_from_armed" : "jurisdiction.force_from_group", srcKind);
                locBg = card.entry.armed() ? 0xff2d2514 : 0xff1d2d3e;
                locFg = card.entry.armed() ? 0xfffcd34d : 0xff93c5fd;
            }
            int maxLocW = Math.max(28, card.equipX - (card.x + 13));
            String elLoc = UiKit.ellipsis(font, loc, maxLocW - 6);
            int locW = font.width(elLoc) + 6;
            g.fill(card.x + 11, card.y + 25, card.x + 11 + locW, card.y + 38, locBg);
            g.drawString(font, elLoc, card.x + 14, card.y + 28, locFg, false);

            boolean eqHov = cardMenu == null && inRect(mouseX, mouseY, card.equipX, card.ctrlY, card.ctrlSize, card.ctrlSize);
            g.fill(card.equipX, card.ctrlY, card.equipX + card.ctrlSize, card.ctrlY + card.ctrlSize, eqHov ? 0xff3b4f68 : 0xff263648);
            UiKit.icon(g, UiIcons.EQUIPMENT, card.equipX + (card.ctrlSize - 12) / 2, card.ctrlY + (card.ctrlSize - 12) / 2, eqHov ? 0xfde68a : 0x93c5fd);
        }
    }

    private void drawSquadInspector(GuiGraphics g, CrowdData.Emitter d, int innerX, int innerW, int mouseX, int mouseY) {
        g.fill(innerX, inspectorTop - 2, innerX + innerW, inspectorTop - 1, 0x77f59e0b);
        var forces = JurisdictionZones.collectArmedGroups(CrowdData.EMITTERS, d);
        var sel = resolveSelectedSquad(forces);
        String header = sel == null
                ? tr("jurisdiction.inspector_empty")
                : tr("jurisdiction.inspector_header", sel.label());
        g.drawString(font, UiKit.ellipsis(font, header, Math.max(36, inspectorAddX - innerX - 4)),
                innerX, inspectorTop + 4, 0xfffde68a, false);

        if (sel == null) return;

        boolean addHov = cardMenu == null && inRect(mouseX, mouseY, inspectorAddX, inspectorAddY, inspectorAddW, 14);
        g.fill(inspectorAddX, inspectorAddY, inspectorAddX + inspectorAddW, inspectorAddY + 14, addHov ? 0xff255269 : 0xff193a4d);
        String addTxt = tr("jurisdiction.inspector_pick_model");
        g.drawString(font, UiKit.ellipsis(font, addTxt, inspectorAddW - 4),
                inspectorAddX + (inspectorAddW - Math.min(inspectorAddW - 4, font.width(addTxt))) / 2,
                inspectorAddY + 3, 0xffbae6fd, false);

        g.fill(innerX, inspectorListTop, innerX + innerW, inspectorListBottom, 0xff111a24);
        g.enableScissor(innerX, inspectorListTop, innerX + innerW, inspectorListBottom);
        try {
            if (unitRows.isEmpty()) {
                g.drawString(font, UiKit.ellipsis(font, tr("jurisdiction.inspector_legacy_squad"), innerW - 8),
                        innerX + 4, inspectorListTop + 4, UiTheme.muted, false);
            } else {
                for (var u : unitRows) {
                    boolean rowHov = cardMenu == null && inRect(mouseX, mouseY, u.x, u.y, u.w, u.h);
                    g.fill(u.x + 1, u.y, u.x + u.w - 1, u.y + u.h, rowHov ? 0xff1e2f42 : 0xff172331);
                    int nameMax = Math.max(24, u.roleX - (u.x + 6));
                    g.drawString(font, UiKit.ellipsis(font, u.displayName, nameMax), u.x + 4, u.y + 4, 0xffe2e8f0, false);

                    boolean roleHov = cardMenu == null && inRect(mouseX, mouseY, u.roleX, u.roleY, u.roleW, u.roleH);
                    g.fill(u.roleX, u.roleY, u.roleX + u.roleW, u.roleY + u.roleH, combatRoleBg(u.effectiveRole, roleHov));
                    String rTxt = combatRoleLabel(u.effectiveRole);
                    g.drawString(font, rTxt, u.roleX + (u.roleW - font.width(rTxt)) / 2, u.roleY + 3, combatRoleFg(u.effectiveRole), false);

                    if (u.canRemove) {
                        boolean delHov = cardMenu == null && inRect(mouseX, mouseY, u.delX, u.delY, u.delW, u.delH);
                        drawMiniBtn(g, u.delX, u.delY, u.delW, "×", delHov, 0xfffca5a5);
                    }
                }
            }
        } finally {
            g.disableScissor();
        }

        int maxUnitScroll = Math.max(0, unitContentHeight - Math.max(1, inspectorListBottom - inspectorListTop));
        if (maxUnitScroll > 0) {
            int trackH = Math.max(8, inspectorListBottom - inspectorListTop - 2);
            int thumbH = Math.max(12, (int) ((long) trackH * (inspectorListBottom - inspectorListTop) / Math.max(1, unitContentHeight)));
            int thumbY = inspectorListTop + 1 + (int) ((long) (trackH - thumbH) * unitScrollOffset / maxUnitScroll);
            g.fill(innerX + innerW - 2, thumbY, innerX + innerW, thumbY + thumbH, 0x9938bdf8);
        }

        // Quick Model / Skin 1-click bar
        drawQuickPill(g, quickSteveX, quickModelBtnY, quickBtnW, 15, "Steve",
                cardMenu == null && inRect(mouseX, mouseY, quickSteveX, quickModelBtnY, quickBtnW, 15), 0xff1e354a, 0xff284863, 0xffbae6fd);
        drawQuickPill(g, quickAlexX, quickModelBtnY, quickBtnW, 15, "Alex",
                cardMenu == null && inRect(mouseX, mouseY, quickAlexX, quickModelBtnY, quickBtnW, 15), 0xff1e354a, 0xff284863, 0xffbae6fd);
        drawQuickPill(g, quickLibX, quickModelBtnY, quickLibW, 15, tr("jurisdiction.inspector_skin_lib"),
                cardMenu == null && inRect(mouseX, mouseY, quickLibX, quickModelBtnY, quickLibW, 15), 0xff1b3f33, 0xff245947, 0xffa7f3d0);
    }

    private void drawQuickPill(GuiGraphics g, int x, int y, int w, int h, String label, boolean hovered,
                               int bg, int hovBg, int fg) {
        g.fill(x, y, x + w, y + h, hovered ? hovBg : bg);
        String el = UiKit.ellipsis(font, label, Math.max(10, w - 6));
        g.drawString(font, el, x + (w - font.width(el)) / 2, y + (h - 7) / 2, fg, false);
    }

    private void drawMiniBtn(GuiGraphics g, int x, int y, int sz, String label, boolean hovered, int fg) {
        g.fill(x, y, x + sz, y + sz, hovered ? 0xff364c64 : 0xff233345);
        g.drawString(font, label, x + (sz - font.width(label)) / 2, y + (sz - 7) / 2, fg, false);
    }

    private void drawSection(GuiGraphics g, int x, int y, int w, String text, int accentRgb) {
        if (text == null || text.isEmpty()) return;
        g.drawString(font, UiKit.ellipsis(font, text, w), x, y, 0xffe2e8f0, false);
        g.fill(x, y + 10, x + w, y + 11, 0x77000000 | (accentRgb & 0x00FFFFFF));
    }

    @Override protected void drawOverlay(GuiGraphics g, int mouseX, int mouseY) {
        if (activeTab == Tab.OVERVIEW) {
            for (int i = 0; i < colorSwatches.length; i++) {
                var sw = colorSwatches[i];
                if (sw == null || !sw.visible) continue;
                int rgb = JurisdictionZones.PRESET_COLORS[i];
                g.fill(sw.getX() + 3, sw.getY() + 3, sw.getX() + sw.getWidth() - 3, sw.getY() + sw.getHeight() - 3, 0xff000000 | rgb);
            }
        }
        if (draggingActive && draggingGroup != null) {
            g.flush();
            g.pose().pushPose();
            try {
                g.pose().translate(0, 0, 350);
                String text = "⚔ " + draggingGroup.label() + " · " + draggingGroup.members() + "人";
                int w = font.width(text) + 14;
                int h = 19;
                int x = mouseX + 9;
                int y = mouseY - 10;
                int bar = draggingGroup.armed() ? 0xfff59e0b : 0xff38bdf8;
                g.fill(x - 1, y - 1, x + w + 1, y + h + 1, bar);
                g.fill(x, y, x + w, y + h, 0xf0131e2c);
                g.drawString(font, text, x + 7, y + 6, 0xfffef08a, false);
            } finally {
                g.pose().popPose();
            }
        }
        if (cardMenu != null) {
            g.flush();
            g.pose().pushPose();
            try {
                g.pose().translate(0, 0, 380);
                int mx = cardMenu.x, my = cardMenu.y, mw = cardMenu.w, rh = cardMenu.rowH, mh = cardMenu.height();
                g.fill(mx - 1, my - 1, mx + mw + 1, my + mh + 1, 0xff3b526b);
                g.fill(mx, my, mx + mw, my + mh, 0xf4101924);
                String[] labels = {
                        tr("jurisdiction.ctx_edit_model"),
                        tr("jurisdiction.ctx_edit_equip"),
                        tr("jurisdiction.ctx_save_preset"),
                        tr("jurisdiction.ctx_delete_squad")
                };
                int[] colors = { 0xffbae6fd, 0xfffde68a, 0xff6ee7b7, 0xfffca5a5 };
                for (int i = 0; i < labels.length; i++) {
                    int ry = my + 2 + i * rh;
                    boolean hov = inRect(mouseX, mouseY, mx + 1, ry, mw - 2, rh);
                    if (hov) g.fill(mx + 1, ry, mx + mw - 1, ry + rh, i == 3 ? 0xff4c1d24 : 0xff22364d);
                    if (i == 3) g.fill(mx + 4, ry, mx + mw - 4, ry + 1, 0x44f43f5e);
                    g.drawString(font, UiKit.ellipsis(font, labels[i], mw - 10), mx + 6, ry + 4, colors[i], false);
                }
            } finally {
                g.pose().popPose();
            }
        }
    }

    private String hoverSidebarTip(int mx, int my) {
        if (activeTab == Tab.POPULATION) {
            for (var r : facilityRows) {
                if (!inRect(mx, my, r.x, r.y, r.w, r.h)) continue;
                if (!r.freeSpawn && inRect(mx, my, r.toggleX - 2, r.y + 4, 14, r.h - 8)) return tr("jurisdiction.tip_toggle_facility");
                if (inRect(mx, my, r.minusX, r.btnY, r.btnSize, r.btnSize)) return tr("jurisdiction.tip_weight_minus");
                if (inRect(mx, my, r.plusX, r.btnY, r.btnSize, r.btnSize)) return tr("jurisdiction.tip_weight_plus");
            }
        } else if (activeTab == Tab.FORCES && cardMenu == null) {
            if (my >= listTop + 68 && my <= cardsBottom) {
                for (var card : forceCards) {
                    if (!inRect(mx, my, card.x, card.y, card.w, card.h)) continue;
                    if (inRect(mx, my, card.modeX, card.modeY, card.modeW, card.modeH)) return tr("jurisdiction.tip_cycle_mode");
                    if (inRect(mx, my, card.equipX, card.ctrlY, card.ctrlSize, card.ctrlSize)) return tr("jurisdiction.tip_edit_equip");
                    if (!inRect(mx, my, card.sizeX, card.ctrlY, card.sizeW, card.ctrlSize)) return tr("jurisdiction.tip_card_right_click");
                }
            } else if (my >= inspectorTop) {
                if (inRect(mx, my, quickSteveX, quickModelBtnY, quickBtnW, 15)
                        || inRect(mx, my, quickAlexX, quickModelBtnY, quickBtnW, 15)) {
                    return tr("jurisdiction.tip_quick_default_model");
                }
                if (inRect(mx, my, inspectorAddX, inspectorAddY, inspectorAddW, 14)
                        || inRect(mx, my, quickLibX, quickModelBtnY, quickLibW, 15)) {
                    return tr("jurisdiction.tip_open_model_picker");
                }
                if (my >= inspectorListTop && my <= inspectorListBottom) {
                    for (var u : unitRows) {
                        if (inRect(mx, my, u.roleX, u.roleY, u.roleW, u.roleH)) {
                            return switch (u.effectiveRole) {
                                case RANGED -> tr("combat_role.ranged_tip");
                                case MELEE -> tr("combat_role.melee_tip");
                                case FLEE -> tr("combat_role.flee_tip");
                            };
                        }
                        if (u.canRemove && inRect(mx, my, u.delX, u.delY, u.delW, u.delH)) {
                            return tr("jurisdiction.tip_remove_unit");
                        }
                    }
                }
            }
        }
        return null;
    }

    private static String modeLabel(CrowdTeams.Mode mode) {
        if (mode == null) return "";
        return switch (mode) {
            case WANDER -> tr("jurisdiction.mode_wander");
            case COLUMN -> tr("jurisdiction.mode_column");
            case DOUBLE_COLUMN -> tr("jurisdiction.mode_double");
            case WEDGE -> tr("jurisdiction.mode_wedge");
            case DIAMOND -> tr("jurisdiction.mode_diamond");
        };
    }

    private void drawPolygonFill(GuiGraphics g, CrowdData.Emitter row, int color) {
        List<double[]> contour = NodeGeometry.polygon(row);
        if (contour == null || contour.size() < 3) contour = row.polygon;
        if (contour == null || contour.size() < 3) return;
        Fill fill = fills.get(row);
        if (fill == null || fill.contour != contour) {
            fill = new Fill(contour, PolygonTool.triangulate(contour));
            fills.put(row, fill);
        }
        var matrix = g.pose().last().pose();
        var vertices = g.bufferSource().getBuffer(RenderType.gui());
        for (int[] tri : fill.triangles) {
            for (int i = 0; i < 4; i++) {
                double[] p = fill.contour.get(tri[Math.min(i, 2)]);
                vertices.addVertex(matrix, sx(p[0]), sy(p[2]), 0).setColor(color);
            }
        }
    }

    private void drawPolygonBorder(GuiGraphics g, CrowdData.Emitter row, int color, float thickness) {
        List<double[]> pts = NodeGeometry.polygon(row);
        if (pts == null || pts.size() < 3) pts = row.polygon;
        if (pts == null || pts.size() < 3) return;
        int n = pts.size();
        for (int i = 0; i < n; i++) {
            double[] a = pts.get(i), b = pts.get((i + 1) % n);
            line(g, sx(a[0]), sy(a[2]), sx(b[0]), sy(b[2]), thickness, color);
        }
    }

    private void drawPath(GuiGraphics g, CrowdData.Emitter row, int color, boolean highlight) {
        List<double[]> pts = NodeGeometry.path(row);
        if (pts == null || pts.size() < 2) return;
        float band = (float) Math.max(2.0, row.width * zoom);
        int bandColor = (highlight ? 0x70000000 : 0x42000000) | (color & 0x00FFFFFF);
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            int x1 = sx(a[0]), y1 = sy(a[2]), x2 = sx(b[0]), y2 = sy(b[2]);
            line(g, x1, y1, x2, y2, band, bandColor);
            line(g, x1, y1, x2, y2, highlight ? 2.5f : 1.5f, color);
        }
    }

    private void drawDevice(GuiGraphics g, CrowdData.Emitter row, boolean highlight) {
        if (row.a == null) return;
        int x = sx(row.a[0]), y = sy(row.a[2]);
        double rad = row.diffuserRadius * zoom;
        int col = highlight ? 0xffe9d5ff : (row.enabled ? DEVICE_COLOR : 0xff5a6674);
        int px = (int) Math.round(x + rad), py = y;
        for (int i = 1; i <= 32; i++) {
            double ang = i * Math.PI * 2 / 32;
            int nx = (int) Math.round(x + Math.cos(ang) * rad), ny = (int) Math.round(y + Math.sin(ang) * rad);
            line(g, px, py, nx, ny, highlight ? 1.5f : 1.0f, col);
            px = nx; py = ny;
        }
        g.fill(x - 3, y - 3, x + 4, y + 4, 0xff141c26);
        g.fill(x - 2, y - 2, x + 3, y + 3, col);
    }

    private void line(GuiGraphics g, int x0, int y0, int x1, int y1, float thickness, int color) {
        if (Math.max(x0, x1) + thickness < mapX || Math.min(x0, x1) - thickness > mapX + mapW
                || Math.max(y0, y1) + thickness < mapY || Math.min(y0, y1) - thickness > mapY + mapH) return;
        double len = Math.hypot(x1 - x0, y1 - y0);
        if (len < 1) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x0, y0, 0);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(y1 - y0, x1 - x0)));
        pose.translate(0, -thickness * 0.5f, 0);
        g.fill(0, 0, (int) Math.ceil(len), Math.max(1, (int) Math.ceil(thickness)), color);
        pose.popPose();
    }
}
