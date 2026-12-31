package dev.bustling;

import static dev.bustling.Texts.tr;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.bustling.CrowdTeams.CombatRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.function.Consumer;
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
 * Jurisdiction Management Panel (Studio Desk skin).
 * C1: 3 clean tabs (Overview / Population / Forces); removed Policy tab, 5 override sliders, and Sync button.
 * C2: Removed 0%/20%/50% free-spawn quick ratio buttons.
 * C3: Removed deploy mode toggle (drag = create/bind armed spawn; Shift+drag = deploy to layout).
 * Global UX: Delete key deletes selected squad/preset/armed-spawn; right-click empty sidebar creates squad/preset.
 */
final class JurisdictionScreen extends UiScreen {
    private static final double MIN_ZOOM = 0.03125;
    private static final double MAX_ZOOM = 8.0;
    private static final double WORLD_LIMIT = 29_999_984.0;

    private static final int PATH_COLOR = 0xFFF5D47C;
    private static final int AREA_COLOR = 0xFF7FB6DC;
    private static final int DEVICE_COLOR = 0xFFB19CD9;
    private static final int FREE_SPAWN_COLOR = 0xFFC084FC;
    private static final int ARMED_SPAWN_COLOR = 0xFFF59E0B;
    private static final int NORMAL_SPAWN_COLOR = 0xFF38BDF8;
    private static final int DROP_HIGHLIGHT = 0xFFFBBF24;

    private static final int FACILITY_ROW_H = 26;
    private static final int FACILITY_ROW_GAP = UiMetrics.GAP_TIGHT;
    private static final int FORCE_CARD_H = 26;
    private static final int FORCE_CARD_GAP = UiMetrics.GAP_TIGHT;
    private static final int FORCES_HEADER_H = 48;

    enum Tab {
        OVERVIEW(0x34D399),
        POPULATION(0x60A5FA),
        FORCES(0xF59E0B);

        final int color;
        Tab(int color) { this.color = color; }
    }

    enum ForcesView { ACTIVE, PRESETS }

    record Fill(List<double[]> contour, List<int[]> triangles) {}
    record FacilityRow(CrowdData.Emitter row, boolean freeSpawn, int allocated, int weight,
                       int x, int y, int w, int h, int toggleX, int minusX, int plusX, int btnY, int btnSize) {}
    record ForceCard(JurisdictionZones.ArmedGroupEntry entry, int teamNum, int boundCount,
                     int x, int y, int w, int h) {}
    record PresetCard(SquadPresets.Preset preset, int x, int y, int w, int h) {}
    record MenuAction(String label, int icon, boolean danger, Runnable run) {}
    record CardContextMenu(int x, int y, int w, int rowH, List<MenuAction> actions) {
        int height() { return actions.size() * rowH + 4; }
    }

    private final String districtId;
    private final Screen parent;
    private final ClientLevel world;
    private final PlannerTerrain terrain;
    private final WeakHashMap<CrowdData.Emitter, Fill> fills = new WeakHashMap<>();

    Tab activeTab = Tab.OVERVIEW;
    ForcesView forcesView = ForcesView.ACTIVE;

    private double centerX, centerZ, zoom = 1.0;
    private boolean initializedView;
    private boolean showLabels = true;

    int mapX, mapY, mapW, mapH, mapTopBarY, mapStatsY;
    int sideX, sideW, tabBarY, listTop, listBottom;
    private int scrollOffset, contentHeight;
    private boolean panning;

    private String notice = "";
    private int noticeColor = 0xFF62C88E;
    private long noticeUntilMs;
    private long deleteConfirmUntilMs;

    private UiButton centerBtn, zoomInBtn, zoomOutBtn, tagsBtn;
    private UiButton tabOverviewBtn, tabPopBtn, tabForcesBtn;
    private UiButton enabledBtn, infoHudBtn, blockSpawnBtn, deleteBtn;
    private final UiButton[] colorSwatches = new UiButton[JurisdictionZones.PRESET_COLORS.length];
    private EditBox promptBox, leavePromptBox, hexBox;
    private boolean syncingInputs, textDirty;
    private long textSaveAtMs;

    private UiValue totalPopVal, freePopVal;
    private final List<FacilityRow> facilityRows = new ArrayList<>();

    private UiButton viewActiveBtn, viewPresetsBtn, createSquadBtn;
    final List<ForceCard> forceCards = new ArrayList<>();
    final List<PresetCard> presetCards = new ArrayList<>();

    CardContextMenu cardMenu;
    private JurisdictionZones.ArmedGroupEntry draggingGroup;
    private SquadPresets.Preset draggingPreset;
    private double dragStartX, dragStartY;
    boolean draggingActive;

    private CrowdData.Emitter focusedLayout;
    private String selectedForceKey;
    private String selectedPresetId;
    private String lastCardClickKey = "";
    private long lastCardClickMs;

    private int totalSquadCount;
    private List<CrowdData.Emitter> cachedLayouts = List.of();
    private List<CrowdData.Emitter> cachedFreeSpawns = List.of();
    private List<CrowdData.Emitter> cachedArmedSpawns = List.of();

    JurisdictionScreen(String districtId, Screen parent) {
        super(tr("jurisdiction.panel_title"));
        this.districtId = districtId;
        this.parent = parent;
        Minecraft mc = Minecraft.getInstance();
        this.world = mc.level;
        this.terrain = this.world == null ? null : new PlannerTerrain(mc, this.world);
        if (mc.player != null) {
            this.centerX = mc.player.getX();
            this.centerZ = mc.player.getZ();
        }
    }

    @Override protected int nominalWidth() { return 1440; }
    @Override protected int nominalHeight() { return 900; }
    @Override protected int accentColor() {
        CrowdData.Emitter d = district();
        return d == null ? 0x34D399 : JurisdictionZones.color(d);
    }
    @Override protected int titleIcon() { return 54; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected Screen parentScreen() { return this.parent; }
    @Override protected void drawModeBackground(GuiGraphics g) {}

    @Override public void renderBackground(GuiGraphics g) {
        PanelSkin.fill(g, 0, 0, this.width, this.height, PanelSkin.day ? 0x758B59 : 0x121A20);
    }

    @Override public void removed() {
        this.flushTextEdits();
        super.removed();
        if (this.terrain != null) this.terrain.close();
    }

    private CrowdData.Emitter district() {
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (JurisdictionZones.isJurisdiction(e) && this.districtId.equals(e.id)) return e;
        }
        return null;
    }

    @Override protected String titleText() {
        CrowdData.Emitter d = district();
        String p = d == null ? "" : JurisdictionZones.prompt(d);
        return Desk.tr("zone") + (p.isBlank() ? "" : "  /  " + p);
    }

    @Override protected void buildWidgets() {
        this.cardMenu = null;
        this.sideW = Compat1201.clamp(Math.round(this.panelW * 0.39f), Math.min(168, Math.max(140, this.panelW / 2)), 254);
        this.sideX = this.left + this.panelW - UiMetrics.PAD_COMPACT - this.sideW;
        this.mapTopBarY = this.tabBarY = this.top + 26;
        this.listTop = this.tabBarY + UiMetrics.ROW_H + UiMetrics.GAP_TIGHT;
        this.listBottom = this.top + this.panelH - UiMetrics.PAD_COMPACT;

        this.mapX = this.left + UiMetrics.PAD_COMPACT;
        this.mapY = this.listTop;
        this.mapW = Math.max(40, this.sideX - this.mapX - UiMetrics.GAP);
        this.mapStatsY = this.listBottom - (this.panelH >= 265 ? 28 : 20);
        this.mapH = Math.max(1, this.mapStatsY - this.mapY - UiMetrics.GAP_TIGHT);

        // Map top toolbar: [+] [-] [tags] [center]
        int toolSz = this.mapW < 165 ? 15 : UiMetrics.ROW_H_COMPACT;
        int toolGap = this.mapW < 180 ? 2 : UiMetrics.GAP_TIGHT;
        int tx = this.mapX + this.mapW;
        this.zoomInBtn = Desk.action(this, 20, "in", () -> this.zoom = Math.min(MAX_ZOOM, this.zoom * 1.25));
        this.zoomOutBtn = Desk.action(this, 21, "out", () -> this.zoom = Math.max(MIN_ZOOM, this.zoom / 1.25));
        this.tagsBtn = Desk.action(this, 43, "tags", () -> {
            this.showLabels = !this.showLabels;
            this.tagsBtn.setSelected(this.showLabels);
        });
        this.tagsBtn.setSelected(this.showLabels);
        this.centerBtn = Desk.action(this, 67, "centre", this::fitDistrictView);
        UiButton[] mapBtns = new UiButton[]{ this.centerBtn, this.tagsBtn, this.zoomOutBtn, this.zoomInBtn };
        for (int i = mapBtns.length - 1; i >= 0; i--) {
            tx -= toolSz;
            Desk.set(mapBtns[i], tx, this.mapTopBarY + 1, toolSz, UiMetrics.ROW_H_COMPACT, true);
            tx -= toolGap;
        }

        // C1: 3 crisp sidebar tabs (Overview / Population / Forces) — removed redundant 4th Policy tab
        String[] tabDesk = new String[]{ "overview", "pop", "force" };
        int[] tabIcons = new int[]{ 54, 24, 45 };
        Tab[] tabEnums = new Tab[]{ Tab.OVERVIEW, Tab.POPULATION, Tab.FORCES };
        UiButton[] tabBtns = new UiButton[3];
        UiRect[] tabCols = new UiRect(this.sideX, this.tabBarY, this.sideW, UiMetrics.ROW_H).columns(3, UiMetrics.GAP_TIGHT);
        for (int i = 0; i < 3; i++) {
            UiRect tc = tabCols[i];
            String lbl = Desk.tr(tabDesk[i]);
            int icon = Desk.fw(lbl) + 22 <= tc.w() ? tabIcons[i] : -1;
            Tab t = tabEnums[i];
            tabBtns[i] = addRenderableWidget(new UiButton(tc.x(), tc.y(), tc.w(), tc.h(),
                    lbl, icon, UiButton.Style.TAB, () -> switchTab(t)).accent(t.color));
        }
        this.tabOverviewBtn = tabBtns[0];
        this.tabPopBtn = tabBtns[1];
        this.tabForcesBtn = tabBtns[2];

        int innerX = this.sideX + UiMetrics.PAD_COMPACT;
        int innerW = this.sideW - UiMetrics.PAD_COMPACT * 2;
        int valW = Compat1201.clamp(innerW / 2 - 2, 66, 92);
        int valX = innerX + innerW - valW;
        boolean compactVal = valW < 68;

        // Tab 0: Overview (C1: removed 5 override sliders & Sync button; Delete District cleanly at bottom)
        this.enabledBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, UiMetrics.ROW_H_COMPACT,
                tr("jurisdiction.enabled"), 31, UiButton.Style.ROW, false, true, this::toggleEnabled).accent(Tab.OVERVIEW.color));
        this.infoHudBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, UiMetrics.ROW_H_COMPACT,
                tr("jurisdiction.info_hud_off"), 79, UiButton.Style.ROW, false, true, this::toggleInfoHud)
                .accent(Desk.green()).tip(tr("jurisdiction.info_hud_tip")));
        this.blockSpawnBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, UiMetrics.ROW_H_COMPACT,
                tr("jurisdiction.block_spawn_off"), 8, UiButton.Style.ROW, false, true, this::toggleBlockSpawn)
                .accent(Tab.FORCES.color).tip(tr("jurisdiction.block_spawn_tip")));

        this.promptBox = addRenderableWidget(new DeskInput(this.font, innerX, 0, innerW, UiMetrics.ROW_H_COMPACT, Component.literal(tr("jurisdiction.prompt"))));
        this.promptBox.setMaxLength(160);
        this.promptBox.setResponder(this::onPromptChanged);

        this.leavePromptBox = addRenderableWidget(new DeskInput(this.font, innerX, 0, innerW, UiMetrics.ROW_H_COMPACT, Component.literal(tr("jurisdiction.leave_prompt"))));
        this.leavePromptBox.setMaxLength(160);
        this.leavePromptBox.setResponder(this::onLeavePromptChanged);

        this.hexBox = addRenderableWidget(new DeskInput(this.font, innerX, 0, Math.min(82, innerW / 2), UiMetrics.ROW_H_COMPACT, Component.literal("#RRGGBB")));
        this.hexBox.setMaxLength(7);
        this.hexBox.setResponder(this::onHexChanged);

        int swCols = 4;
        int swW = (innerW - (swCols - 1) * UiMetrics.GAP_TIGHT) / swCols;
        for (int i = 0; i < this.colorSwatches.length; i++) {
            int col = JurisdictionZones.PRESET_COLORS[i];
            int sx = innerX + (i % swCols) * (swW + UiMetrics.GAP_TIGHT);
            this.colorSwatches[i] = addRenderableWidget(new UiButton(sx, 0, swW, 14, "", -1,
                    UiButton.Style.BUTTON, true, false, () -> pickColor(col))
                    .accent(col).tip(String.format(Locale.ROOT, "#%06X", col & 0xFFFFFF)));
        }

        this.deleteBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, UiMetrics.ROW_H,
                tr("jurisdiction.delete_btn"), 2, UiButton.Style.BUTTON, false, false, this::onDeletePressed)
                .accent(Desk.error()));

        // Tab 1: Population (C2: removed 0%/20%/50% quick buttons)
        this.totalPopVal = addRenderableWidget(new UiValue(valX, 0, valW, UiMetrics.ROW_H_COMPACT, 0, JurisdictionZones.MAX_POP, 5,
                () -> { CrowdData.Emitter d = district(); return d == null ? 0 : JurisdictionZones.totalPopulation(d); },
                v -> updateDistrict(d -> JurisdictionZones.setTotalPopulation(d, (int) Math.round(v))),
                0, compactVal).tip(tr("jurisdiction.total_pop_tip")));
        this.freePopVal = addRenderableWidget(new UiValue(valX, 0, valW, UiMetrics.ROW_H_COMPACT, 0, JurisdictionZones.MAX_POP, 2,
                () -> { CrowdData.Emitter d = district(); return d == null ? 0 : JurisdictionZones.freeSpawnPopulation(d); },
                v -> updateDistrict(d -> JurisdictionZones.setFreeSpawnPopulation(d, (int) Math.round(v))),
                0, compactVal).tip(tr("jurisdiction.free_pop_tip")));

        // Tab 2: Forces (C3: removed deployToggleBtn — Shift+drag deploys to layout, normal drag deploys spawn)
        int topHalf = (innerW - UiMetrics.GAP_TIGHT) / 2;
        this.viewActiveBtn = addRenderableWidget(new UiButton(innerX, 0, topHalf, UiMetrics.TAB_H,
                tr("jurisdiction.forces_tab_active"), -1, UiButton.Style.TAB, false, false, () -> switchForcesView(ForcesView.ACTIVE))
                .accent(Tab.FORCES.color));
        this.viewPresetsBtn = addRenderableWidget(new UiButton(innerX + topHalf + UiMetrics.GAP_TIGHT, 0, innerW - topHalf - UiMetrics.GAP_TIGHT, UiMetrics.TAB_H,
                tr("jurisdiction.forces_tab_presets"), -1, UiButton.Style.TAB, false, false, () -> switchForcesView(ForcesView.PRESETS))
                .accent(Tab.OVERVIEW.color));
        this.createSquadBtn = addRenderableWidget(new UiButton(innerX, 0, innerW, UiMetrics.ROW_H_COMPACT,
                tr("jurisdiction.create_squad_short"), UiIcons.ACT_PLUS, UiButton.Style.BUTTON, false, false, this::onCreateForcesItem)
                .accent(Tab.FORCES.color));

        if (!this.initializedView) {
            this.initializedView = true;
            this.fitDistrictView();
        }
        this.syncLayout();
    }

    private void switchTab(Tab next) {
        if (this.activeTab == next) return;
        this.commitOrBlurInputs();
        this.activeTab = next;
        this.scrollOffset = 0;
        this.draggingGroup = null;
        this.draggingPreset = null;
        this.draggingActive = false;
        this.cardMenu = null;
        this.deleteConfirmUntilMs = 0L;
        ToolSounds.step(true);
        this.syncLayout();
    }

    private void commitOrBlurInputs() {
        this.flushTextEdits();
        this.cancelFocusedValue();
        this.setFocused(null);
    }

    private void flushTextEdits() {
        if (!this.textDirty) return;
        this.textDirty = false;
        this.textSaveAtMs = 0L;
        CrowdData.Emitter d = district();
        if (d != null && ClientCrowdStore.planningReady()) {
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
        }
    }

    private void fitDistrictView() {
        CrowdData.Emitter d = district();
        if (d == null || d.polygon == null || d.polygon.size() < 3) return;
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (double[] p : d.polygon) {
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
        }
        this.centerX = (minX + maxX) * 0.5;
        this.centerZ = (minZ + maxZ) * 0.5;
        double spanX = Math.max(16.0, maxX - minX);
        double spanZ = Math.max(16.0, maxZ - minZ);
        this.zoom = Compat1201.clamp(Math.min((this.mapW * 0.78) / spanX, (this.mapH * 0.78) / spanZ), MIN_ZOOM, MAX_ZOOM);
    }

    private void showNotice(String msg, int color) {
        this.notice = msg == null ? "" : msg;
        this.noticeColor = color;
        this.noticeUntilMs = System.currentTimeMillis() + 3000L;
    }

    private void updateDistrict(Consumer<CrowdData.Emitter> edit) {
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        edit.accept(d);
        CrowdPresence.markInteractiveEdit();
        CrowdData.save();
        WorldSystem.invalidate();
        this.syncLayout();
    }

    private void toggleEnabled() { updateDistrict(d -> d.enabled = !d.enabled); }
    private void toggleInfoHud() { updateDistrict(d -> JurisdictionZones.setShowInfoHud(d, !JurisdictionZones.showInfoHud(d))); ToolSounds.step(true); }
    private void toggleBlockSpawn() { updateDistrict(d -> JurisdictionZones.setBlocksMobSpawn(d, !JurisdictionZones.blocksMobSpawn(d))); ToolSounds.step(true); }

    private void onDeletePressed() {
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        long now = System.currentTimeMillis();
        if (now > this.deleteConfirmUntilMs) {
            this.deleteConfirmUntilMs = now + 4000L;
            ToolSounds.step(false);
            this.showNotice(tr("jurisdiction.delete_confirm_hint"), Desk.error());
            this.syncLayout();
            return;
        }
        this.deleteConfirmUntilMs = 0L;
        CrowdPresence.markInteractiveEdit();
        if (DistrictTool.deleteDistrict(d) && this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    private void onPromptChanged(String value) {
        if (this.syncingInputs) return;
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        if (!JurisdictionZones.prompt(d).equals(value == null ? "" : value.trim())) {
            JurisdictionZones.setPrompt(d, value);
            this.textDirty = true;
            this.textSaveAtMs = System.currentTimeMillis() + 450L;
        }
    }

    private void onLeavePromptChanged(String value) {
        if (this.syncingInputs) return;
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        if (!JurisdictionZones.leavePrompt(d).equals(value == null ? "" : value.trim())) {
            JurisdictionZones.setLeavePrompt(d, value);
            this.textDirty = true;
            this.textSaveAtMs = System.currentTimeMillis() + 450L;
        }
    }

    private void onHexChanged(String value) {
        if (this.syncingInputs || value == null) return;
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        String hex = value.trim();
        if (hex.startsWith("#")) hex = hex.substring(1);
        if (hex.length() == 6) {
            try {
                int col = Integer.parseInt(hex, 16) & 0xFFFFFF;
                if (col != 0 && JurisdictionZones.color(d) != col) {
                    JurisdictionZones.setColor(d, col);
                    this.accent = col;
                    this.textDirty = true;
                    this.textSaveAtMs = System.currentTimeMillis() + 350L;
                    this.syncLayout();
                }
            } catch (NumberFormatException ignored) {}
        }
    }

    private void pickColor(int color) {
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        JurisdictionZones.setColor(d, color);
        this.accent = color;
        CrowdPresence.markInteractiveEdit();
        CrowdData.save();
        ToolSounds.step(true);
        this.syncLayout();
    }

    private void switchForcesView(ForcesView next) {
        if (this.forcesView == next) return;
        this.forcesView = next;
        this.scrollOffset = 0;
        this.cardMenu = null;
        this.draggingGroup = null;
        this.draggingPreset = null;
        this.draggingActive = false;
        ToolSounds.step(true);
        this.syncLayout();
    }

    private void onCreateForcesItem() {
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        if (this.forcesView == ForcesView.PRESETS) {
            createBlankPreset(d);
        } else {
            createNewSquad(d);
        }
    }

    private void createNewSquad(CrowdData.Emitter d) {
        if (JurisdictionZones.createReserveSquad(d)) {
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            this.showNotice(tr("jurisdiction.squad_created"), Desk.brass());
            int idx = CrowdTeams.of(d).size() - 1;
            if (this.minecraft != null && idx >= 0) {
                this.minecraft.setScreen(SquadCardScreen.forLiveSquad(this, d, idx, this::syncLayout));
            }
            this.syncLayout();
        } else {
            this.showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
        }
    }

    private void createBlankPreset(CrowdData.Emitter d) {
        SquadPresets.Preset p = SquadPresets.createBlank("");
        if (p != null) {
            ToolSounds.commit();
            this.showNotice(tr("preset.created_blank", p.name()), Desk.green());
            if (this.minecraft != null) {
                this.minecraft.setScreen(SquadCardScreen.forPreset(this, p.id(), d, this::syncLayout));
            }
            this.syncLayout();
        } else {
            this.showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
        }
    }

    private void openSquadEditor(JurisdictionZones.ArmedGroupEntry entry) {
        if (entry == null || this.minecraft == null) return;
        this.flushTextEdits();
        this.cardMenu = null;
        ToolSounds.gear();
        this.minecraft.setScreen(SquadCardScreen.forLiveSquad(this, entry.source(), entry.teamIndex(), this::syncLayout));
    }

    private void openPresetEditor(SquadPresets.Preset preset) {
        if (preset == null || this.minecraft == null) return;
        this.flushTextEdits();
        this.cardMenu = null;
        ToolSounds.gear();
        this.minecraft.setScreen(SquadCardScreen.forPreset(this, preset.id(), district(), this::syncLayout));
    }

    private void importPresetToDistrict(SquadPresets.Preset preset) {
        CrowdData.Emitter d = district();
        if (preset == null || d == null || !ClientCrowdStore.planningReady()) return;
        if (SquadPresets.applyTo(preset, d)) {
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            this.showNotice(tr("preset.applied_district"), Desk.green());
            this.forcesView = ForcesView.ACTIVE;
            this.syncLayout();
        } else {
            ToolSounds.step(false);
            this.showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
        }
    }

    private void deleteSquadEntry(JurisdictionZones.ArmedGroupEntry entry) {
        if (entry == null || !ClientCrowdStore.planningReady()) return;
        CrowdData.Emitter d = district();
        if (entry.source() == d) {
            int cleaned = JurisdictionZones.removeSquadAndCleanupSpawns(CrowdData.EMITTERS, d, entry.teamIndex());
            if (cleaned >= 0) {
                CrowdPresence.markInteractiveEdit();
                CrowdData.save();
                WorldSystem.invalidate();
                ToolSounds.deleted();
                this.showNotice(cleaned > 0
                        ? tr("jurisdiction.squad_removed_spawns", entry.label(), cleaned)
                        : tr("jurisdiction.squad_removed", entry.label()), Desk.error());
                this.syncLayout();
            }
        } else if (JurisdictionZones.removeSquad(entry.source(), entry.teamIndex())) {
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.deleted();
            this.showNotice(tr("jurisdiction.squad_removed", entry.label()), Desk.error());
            this.syncLayout();
        }
    }

    private void deleteArmedSpawn(CrowdData.Emitter spawn) {
        if (spawn == null || !JurisdictionZones.isDistrictArmedSpawn(spawn) || !ClientCrowdStore.planningReady()) return;
        if (CrowdData.EMITTERS.remove(spawn)) {
            if (this.focusedLayout == spawn) this.focusedLayout = null;
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.deleted();
            this.showNotice(tr("planner.deleted"), Desk.error());
            this.syncLayout();
        }
    }

    private static String forceKey(JurisdictionZones.ArmedGroupEntry e) {
        return e == null || e.source() == null ? "" : e.source().id + ":" + e.teamIndex();
    }

    private void syncLayout() {
        CrowdData.Emitter d = district();
        boolean ready = d != null && ClientCrowdStore.planningReady();
        String lock = tr("planner.syncing");

        this.tabOverviewBtn.setSelected(this.activeTab == Tab.OVERVIEW);
        this.tabPopBtn.setSelected(this.activeTab == Tab.POPULATION);
        this.tabForcesBtn.setSelected(this.activeTab == Tab.FORCES);

        boolean ov = this.activeTab == Tab.OVERVIEW;
        boolean pop = this.activeTab == Tab.POPULATION;
        boolean fc = this.activeTab == Tab.FORCES;

        List<CrowdData.Emitter> layouts = d == null ? List.of() : JurisdictionZones.governedLayouts(CrowdData.EMITTERS, d);
        List<CrowdData.Emitter> freeSpawns = d == null ? List.of() : JurisdictionZones.freeSpawnPoints(CrowdData.EMITTERS, d);
        List<CrowdData.Emitter> armedSpawns = d == null ? List.of() : JurisdictionZones.armedSpawnPoints(CrowdData.EMITTERS, d);
        List<JurisdictionZones.ArmedGroupEntry> forces = d == null ? List.of() : JurisdictionZones.collectArmedGroups(CrowdData.EMITTERS, d);
        List<SquadPresets.Preset> presets = SquadPresets.list();
        this.cachedLayouts = layouts;
        this.cachedFreeSpawns = freeSpawns;
        this.cachedArmedSpawns = armedSpawns;
        this.totalSquadCount = forces.size();

        int scrollTop = fc ? (this.listTop + FORCES_HEADER_H) : this.listTop;
        int viewH = Math.max(1, this.listBottom - scrollTop);

        if (ov) {
            this.contentHeight = 220;
        } else if (pop) {
            int count = freeSpawns.size() + layouts.size();
            this.contentHeight = 72 + Math.max(1, count) * (FACILITY_ROW_H + FACILITY_ROW_GAP) + UiMetrics.PAD_COMPACT;
        } else {
            int count = this.forcesView == ForcesView.ACTIVE ? forces.size() : presets.size();
            this.contentHeight = Math.max(1, count) * (FORCE_CARD_H + FORCE_CARD_GAP) + UiMetrics.PAD_COMPACT;
        }
        this.scrollOffset = Compat1201.clamp(this.scrollOffset, 0, Math.max(0, this.contentHeight - viewH));

        int innerX = this.sideX + UiMetrics.PAD_COMPACT;
        int innerW = this.sideW - UiMetrics.PAD_COMPACT * 2;
        int rowPitch = UiMetrics.ROW_H_COMPACT + UiMetrics.GAP_TIGHT; // 20px unified pitch

        // Overview widget layout (clean, no 5 sliders, Delete button neatly at bottom)
        int y0 = this.listTop + 18;
        placeWidget(this.enabledBtn, y0, ov);
        placeWidget(this.infoHudBtn, y0 + rowPitch, ov);
        placeWidget(this.blockSpawnBtn, y0 + rowPitch * 2, ov);

        int pY = y0 + rowPitch * 3 + 14;
        Desk.fieldAt(this.promptBox, innerX + 32, pY - this.scrollOffset, Math.max(40, innerW - 32), UiMetrics.ROW_H_COMPACT,
                ov && (pY - this.scrollOffset) >= this.listTop && (pY - this.scrollOffset + UiMetrics.ROW_H_COMPACT) <= this.listBottom);
        int lpY = pY + rowPitch;
        Desk.fieldAt(this.leavePromptBox, innerX + 32, lpY - this.scrollOffset, Math.max(40, innerW - 32), UiMetrics.ROW_H_COMPACT,
                ov && (lpY - this.scrollOffset) >= this.listTop && (lpY - this.scrollOffset + UiMetrics.ROW_H_COMPACT) <= this.listBottom);
        int hexY = lpY + rowPitch;
        int hexW = Math.min(72, Math.max(52, innerW / 2 - UiMetrics.GAP_TIGHT));
        Desk.fieldAt(this.hexBox, innerX + innerW - hexW, hexY - this.scrollOffset, hexW, UiMetrics.ROW_H_COMPACT,
                ov && (hexY - this.scrollOffset) >= this.listTop && (hexY - this.scrollOffset + UiMetrics.ROW_H_COMPACT) <= this.listBottom);

        int swY = hexY + rowPitch;
        for (int i = 0; i < this.colorSwatches.length; i++) {
            int row = i / 4;
            placeWidget(this.colorSwatches[i], swY + row * (14 + UiMetrics.GAP_TIGHT), ov);
            if (d != null) {
                this.colorSwatches[i].setSelected(JurisdictionZones.color(d) == JurisdictionZones.PRESET_COLORS[i]);
            }
        }
        int delY = swY + 2 * 14 + UiMetrics.GAP_TIGHT + UiMetrics.GAP;
        placeWidget(this.deleteBtn, delY, ov);

        // Population widget layout (C2: only totalPopVal + freePopVal, no 0%/20%/50% buttons)
        placeWidget(this.totalPopVal, this.listTop + 18, pop);
        placeWidget(this.freePopVal, this.listTop + 18 + rowPitch, pop);

        // Forces pinned header widgets (C3: createSquadBtn spans full width, no deployToggleBtn)
        placePinnedWidget(this.viewActiveBtn, this.listTop + UiMetrics.PAD_COMPACT, fc);
        placePinnedWidget(this.viewPresetsBtn, this.listTop + UiMetrics.PAD_COMPACT, fc);
        placePinnedWidget(this.createSquadBtn, this.listTop + UiMetrics.PAD_COMPACT + UiMetrics.TAB_H + UiMetrics.GAP_TIGHT, fc);
        if (fc) {
            this.viewActiveBtn.setSelected(this.forcesView == ForcesView.ACTIVE);
            this.viewPresetsBtn.setSelected(this.forcesView == ForcesView.PRESETS);
            this.createSquadBtn.setLabel(tr(this.forcesView == ForcesView.PRESETS
                    ? "jurisdiction.create_preset_short" : "jurisdiction.create_squad_short"));
            this.createSquadBtn.accent(this.forcesView == ForcesView.PRESETS ? Tab.OVERVIEW.color : Tab.FORCES.color);
        }

        // Locks & text sync
        this.enabledBtn.lock(!ready, lock);
        this.infoHudBtn.lock(!ready, lock);
        this.blockSpawnBtn.lock(!ready, lock);
        this.deleteBtn.lock(!ready, lock);
        this.totalPopVal.lock(!ready, lock);
        this.freePopVal.lock(!ready, lock);
        this.createSquadBtn.lock(!ready, lock);

        if (d != null) {
            this.enabledBtn.setSelected(d.enabled);
            this.enabledBtn.setLabel(tr(d.enabled ? "jurisdiction.enabled" : "jurisdiction.disabled"));
            boolean hudOn = JurisdictionZones.showInfoHud(d);
            this.infoHudBtn.setSelected(hudOn);
            this.infoHudBtn.setLabel(tr(hudOn ? "jurisdiction.info_hud_on" : "jurisdiction.info_hud_off"));
            boolean blkOn = JurisdictionZones.blocksMobSpawn(d);
            this.blockSpawnBtn.setSelected(blkOn);
            this.blockSpawnBtn.setLabel(tr(blkOn ? "jurisdiction.block_spawn_on" : "jurisdiction.block_spawn_off"));
            boolean confirming = System.currentTimeMillis() <= this.deleteConfirmUntilMs;
            this.deleteBtn.setSelected(confirming);
            this.deleteBtn.setLabel(tr(confirming ? "jurisdiction.delete_confirm" : "jurisdiction.delete_btn"));

            this.syncingInputs = true;
            try {
                if (!this.promptBox.isFocused()) {
                    String p = JurisdictionZones.prompt(d);
                    if (!this.promptBox.getValue().equals(p)) this.promptBox.setValue(p);
                }
                if (!this.leavePromptBox.isFocused()) {
                    String lp = JurisdictionZones.leavePrompt(d);
                    if (!this.leavePromptBox.getValue().equals(lp)) this.leavePromptBox.setValue(lp);
                }
                if (!this.hexBox.isFocused()) {
                    String hex = String.format(Locale.ROOT, "#%06X", JurisdictionZones.color(d));
                    if (!this.hexBox.getValue().equalsIgnoreCase(hex)) this.hexBox.setValue(hex);
                }
            } finally {
                this.syncingInputs = false;
            }
        }

        // Tab 1: facility rows
        this.facilityRows.clear();
        if (pop) {
            int ry = this.listTop + 72 - this.scrollOffset;
            int btnSz = 13;
            for (CrowdData.Emitter pt : freeSpawns) {
                int quota = JurisdictionZones.freeSpawnQuota(CrowdData.EMITTERS, pt);
                int w = InfoPoints.spawnCount(pt);
                if (ry + FACILITY_ROW_H >= this.listTop && ry <= this.listBottom) {
                    int bxPlus = innerX + innerW - btnSz - 3;
                    int bxMinus = bxPlus - btnSz - 2;
                    this.facilityRows.add(new FacilityRow(pt, true, quota, w, innerX, ry, innerW, FACILITY_ROW_H,
                            innerX + 4, bxMinus, bxPlus, ry + (FACILITY_ROW_H - btnSz) / 2, btnSz));
                }
                ry += FACILITY_ROW_H + FACILITY_ROW_GAP;
            }
            for (CrowdData.Emitter layout : layouts) {
                int quota = layout.enabled ? CrowdRoster.requested(layout) : 0;
                int w = Math.max(1, layout.density);
                if (ry + FACILITY_ROW_H >= this.listTop && ry <= this.listBottom) {
                    int bxPlus = innerX + innerW - btnSz - 3;
                    int bxMinus = bxPlus - btnSz - 2;
                    this.facilityRows.add(new FacilityRow(layout, false, quota, w, innerX, ry, innerW, FACILITY_ROW_H,
                            innerX + 4, bxMinus, bxPlus, ry + (FACILITY_ROW_H - btnSz) / 2, btnSz));
                }
                ry += FACILITY_ROW_H + FACILITY_ROW_GAP;
            }
        }

        // Tab 2: force / preset cards
        this.forceCards.clear();
        this.presetCards.clear();
        if (fc) {
            int cardsTop = this.listTop + FORCES_HEADER_H;
            int fy = cardsTop + 2 - this.scrollOffset;
            if (this.forcesView == ForcesView.ACTIVE) {
                boolean foundSel = false;
                for (JurisdictionZones.ArmedGroupEntry entry : forces) {
                    if (forceKey(entry).equals(this.selectedForceKey)) foundSel = true;
                    int teamNum = JurisdictionZones.teamNumber(entry.source(), entry.team(), entry.teamIndex());
                    int bound = entry.source() == d ? JurisdictionZones.countBoundSpawns(CrowdData.EMITTERS, d, teamNum) : -1;
                    if (fy + FORCE_CARD_H >= cardsTop && fy <= this.listBottom) {
                        this.forceCards.add(new ForceCard(entry, teamNum, bound, innerX, fy, innerW, FORCE_CARD_H));
                    }
                    fy += FORCE_CARD_H + FORCE_CARD_GAP;
                }
                if (!foundSel) this.selectedForceKey = forces.isEmpty() ? null : forceKey(Compat1201.first(forces));
            } else {
                boolean foundSel = false;
                for (SquadPresets.Preset preset : presets) {
                    if (preset.id().equals(this.selectedPresetId)) foundSel = true;
                    if (fy + FORCE_CARD_H >= cardsTop && fy <= this.listBottom) {
                        this.presetCards.add(new PresetCard(preset, innerX, fy, innerW, FORCE_CARD_H));
                    }
                    fy += FORCE_CARD_H + FORCE_CARD_GAP;
                }
                if (!foundSel) this.selectedPresetId = presets.isEmpty() ? null : Compat1201.first(presets).id();
            }
        }
    }

    private void placePinnedWidget(AbstractWidget w, int y, boolean shown) {
        if (w == null) return;
        w.setY(y);
        w.visible = shown;
        if (!w.visible && this.getFocused() == w) {
            this.cancelFocusedValue();
            this.setFocused(null);
        }
    }

    private void placeWidget(AbstractWidget w, int virtualY, boolean shown) {
        if (w == null) return;
        int sy = virtualY - this.scrollOffset;
        w.setY(sy);
        w.visible = shown && sy >= this.listTop && sy + w.getHeight() <= this.listBottom;
        if (!w.visible && this.getFocused() == w) {
            this.cancelFocusedValue();
            this.setFocused(null);
        }
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE && this.cardMenu != null) {
            this.cardMenu = null;
            return true;
        }
        if (this.getFocused() instanceof EditBox box && box.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                this.flushTextEdits();
                box.setFocused(false);
                this.setFocused(null);
                return true;
            }
            box.keyPressed(key, scan, modifiers);
            return true;
        }
        boolean editingVal = this.getFocused() instanceof UiValue v && v.editing();
        if (key == GLFW.GLFW_KEY_DELETE && !editingVal) {
            this.cardMenu = null;
            // Priority 1: focused armed spawn point on map (with confirmation dialog)
            if (this.focusedLayout != null && JurisdictionZones.isDistrictArmedSpawn(this.focusedLayout)) {
                CrowdData.Emitter targetSpawn = this.focusedLayout;
                confirmAction(tr("jurisdiction.confirm_delete_spawn"), () -> this.deleteArmedSpawn(targetSpawn));
                return true;
            }
            // Priority 2: selected squad or preset in Forces tab (with confirmation dialog)
            if (this.activeTab == Tab.FORCES) {
                if (this.forcesView == ForcesView.ACTIVE && this.selectedForceKey != null) {
                    for (ForceCard fc : this.forceCards) {
                        if (forceKey(fc.entry()).equals(this.selectedForceKey)) {
                            JurisdictionZones.ArmedGroupEntry entry = fc.entry();
                            confirmAction(tr("jurisdiction.confirm_delete_squad", entry.label()),
                                    () -> this.deleteSquadEntry(entry));
                            return true;
                        }
                    }
                } else if (this.forcesView == ForcesView.PRESETS && this.selectedPresetId != null) {
                    SquadPresets.Preset p = SquadPresets.findById(this.selectedPresetId);
                    if (p != null) {
                        confirmAction(tr("jurisdiction.confirm_delete_preset", p.name()), () -> {
                            if (SquadPresets.delete(p.id())) {
                                ToolSounds.deleted();
                                this.showNotice(tr("preset.deleted_ok", p.name()), Desk.error());
                                this.syncLayout();
                            }
                        });
                        return true;
                    }
                }
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void tick() {
        if (this.minecraft == null || this.minecraft.level != this.world || this.minecraft.player == null) {
            if (this.minecraft != null) this.minecraft.setScreen(null);
            return;
        }
        if (district() == null) {
            this.minecraft.setScreen(this.parent);
            return;
        }
        if (this.textDirty && this.textSaveAtMs > 0L && System.currentTimeMillis() >= this.textSaveAtMs) {
            this.flushTextEdits();
        }
        if (this.terrain != null) {
            this.terrain.update(this.centerX, this.centerZ, this.zoom, this.mapW, this.mapH, this.world.getMaxBuildHeight() - 1);
        }
    }

    private double worldX(double x) { return this.centerX + (x - this.mapX - this.mapW / 2.0) / this.zoom; }
    private double worldZ(double y) { return this.centerZ + (y - this.mapY - this.mapH / 2.0) / this.zoom; }
    private int sx(double x) { return (int) Math.round(this.mapX + this.mapW / 2.0 + (x - this.centerX) * this.zoom); }
    private int sy(double z) { return (int) Math.round(this.mapY + this.mapH / 2.0 + (z - this.centerZ) * this.zoom); }
    private boolean overMap(double x, double y) { return x >= this.mapX && x < this.mapX + this.mapW && y >= this.mapY && y < this.mapY + this.mapH; }
    private boolean overSidebar(double x, double y) { return x >= this.sideX && x < this.sideX + this.sideW && y >= this.listTop && y < this.listBottom; }
    private boolean effectiveLayoutDrop() { return Screen.hasShiftDown(); }

    private CrowdData.Emitter spawnPointAt(double mx, double my) {
        if (!overMap(mx, my)) return null;
        CrowdData.Emitter d = district();
        if (d == null) return null;
        double bestDist = 13.5;
        CrowdData.Emitter best = null;
        for (CrowdData.Emitter pt : JurisdictionZones.allSpawnPointsInDistrict(CrowdData.EMITTERS, d)) {
            double dPx = Math.hypot(sx(pt.a[0]) - mx, sy(pt.a[2]) - my);
            if (dPx <= bestDist) { bestDist = dPx; best = pt; }
        }
        return best;
    }

    private CrowdData.Emitter layoutTargetAt(double mx, double my) {
        if (!overMap(mx, my)) return null;
        CrowdData.Emitter d = district();
        if (d == null) return null;
        double wx = worldX(mx), wz = worldZ(my);
        double bestScore = Double.POSITIVE_INFINITY;
        CrowdData.Emitter best = null;
        double pickTol = Math.max(4.0, 9.0 / this.zoom);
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
        CrowdData.Emitter d = district();
        if (d == null) return null;
        CrowdData.Emitter sp = spawnPointAt(mx, my);
        if (sp != null) return sp;
        double wx = worldX(mx), wz = worldZ(my);
        double bestScore = Double.POSITIVE_INFINITY;
        CrowdData.Emitter best = null;
        double pickTol = Math.max(4.0, 9.0 / this.zoom);
        for (CrowdData.Emitter row : JurisdictionZones.governedLayouts(CrowdData.EMITTERS, d)) {
            if (DiffuserData.isDiffuser(row)) {
                double dPx = Math.hypot(sx(row.a[0]) - mx, sy(row.a[2]) - my);
                if (dPx <= 10.0 && dPx < bestScore) { bestScore = dPx; best = row; }
            } else if (row.isLine()) {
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
        if (this.world != null) {
            int bx = Mth.floor(wx), bz = Mth.floor(wz);
            if (this.world.getChunkSource().hasChunk(bx >> 4, bz >> 4)) {
                // ClientLevel syncs MOTION_BLOCKING / WORLD_SURFACE (NOT server-only MOTION_BLOCKING_NO_LEAVES!)
                int h = this.world.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                int minY = this.world.getMinBuildHeight();
                if (h > minY) {
                    net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos(bx, h - 1, bz);
                    int scan = 0;
                    while (pos.getY() >= minY && scan < 48) {
                        var st = this.world.getBlockState(pos);
                        if (!st.isAir() && !st.is(net.minecraft.tags.BlockTags.LEAVES)
                                && !st.getCollisionShape(this.world, pos).isEmpty()) {
                            return pos.getY() + 1.0;
                        }
                        pos.move(0, -1, 0);
                        scan++;
                    }
                    return h;
                }
            }
        }
        // Prefer district polygon surface Y over creative-flying player Y so dragged spawns never float in mid-air
        CrowdData.Emitter d = district();
        if (d != null && d.a != null && Double.isFinite(d.a[1])) return d.a[1];
        if (this.minecraft != null && this.minecraft.player != null) return this.minecraft.player.getY();
        return 64.0;
    }

    private void showMenu(List<MenuAction> actions, int mx, int my) {
        if (actions.isEmpty()) return;
        int rowH = 16;
        int maxW = 104;
        for (MenuAction a : actions) maxW = Math.max(maxW, Desk.fw(a.label()) + 28);
        int mh = actions.size() * rowH + 4;
        int x = Compat1201.clamp(mx, 4, Math.max(4, this.width - maxW - 4));
        int y = Compat1201.clamp(my, 4, Math.max(4, this.height - mh - 4));
        this.cardMenu = new CardContextMenu(x, y, maxW, rowH, List.copyOf(actions));
        ToolSounds.step(true);
    }

    private void openForceCardMenu(JurisdictionZones.ArmedGroupEntry entry, int mx, int my) {
        List<MenuAction> acts = List.of(
                new MenuAction(tr("jurisdiction.ctx_open_squad"), 63, false, () -> openSquadEditor(entry)),
                new MenuAction(tr("jurisdiction.ctx_save_preset"), 40, false, () -> {
                    if (!ClientCrowdStore.planningReady() || this.minecraft == null) return;
                    this.flushTextEdits();
                    ToolSounds.gear();
                    this.minecraft.setScreen(SquadPresetScreen.openSave(this, entry.source(), entry.team(), entry.label(),
                            () -> this.showNotice(tr("preset.saved_short"), Desk.green())));
                }),
                new MenuAction(tr("jurisdiction.ctx_delete_squad"), 2, true, () -> deleteSquadEntry(entry))
        );
        showMenu(acts, mx, my);
    }

    private void openPresetCardMenu(SquadPresets.Preset preset, int mx, int my) {
        List<MenuAction> acts = List.of(
                new MenuAction(tr("jurisdiction.ctx_import_preset"), 7, false, () -> importPresetToDistrict(preset)),
                new MenuAction(tr("jurisdiction.ctx_edit_preset"), 63, false, () -> openPresetEditor(preset)),
                new MenuAction(tr("jurisdiction.ctx_delete_preset"), 2, true, () -> {
                    if (SquadPresets.delete(preset.id())) {
                        ToolSounds.deleted();
                        this.showNotice(tr("preset.deleted_ok", preset.name()), Desk.error());
                        this.syncLayout();
                    }
                })
        );
        showMenu(acts, mx, my);
    }

    private void openEmptyForcesMenu(int mx, int my) {
        CrowdData.Emitter d = district();
        if (d == null || !ClientCrowdStore.planningReady()) return;
        if (this.forcesView == ForcesView.PRESETS) {
            showMenu(List.of(
                    new MenuAction(tr("preset.ctx_create_blank"), UiIcons.ACT_PLUS, false, () -> createBlankPreset(d))
            ), mx, my);
        } else {
            showMenu(List.of(
                    new MenuAction(tr("jurisdiction.create_squad_short"), UiIcons.ACT_PLUS, false, () -> createNewSquad(d)),
                    new MenuAction(tr("preset.menu_load"), UiIcons.EQUIPMENT, false, () -> {
                        if (this.minecraft != null) {
                            this.flushTextEdits();
                            ToolSounds.gear();
                            this.minecraft.setScreen(SquadPresetScreen.openLoad(this, d, this::syncLayout));
                        }
                    })
            ), mx, my);
        }
    }

    private void adjustFacilityWeight(FacilityRow row, int delta) {
        if (row.freeSpawn()) {
            row.row().spawnCount = Compat1201.clamp(InfoPoints.spawnCount(row.row()) + delta, 1, 64);
        } else if (DiffuserData.isDiffuser(row.row())) {
            DensityMath.set(row.row(), DensityMath.step(DensityMath.effective(row.row()), delta, 5, DensityMath.MIN_FRACTION, 200));
            DiffuserData.refresh(row.row());
        } else {
            DensityMath.set(row.row(), DensityMath.step(DensityMath.effective(row.row()), delta, 5, DensityMath.MIN_FRACTION, 200));
            row.row().applyDensity();
        }
        CrowdPresence.markInteractiveEdit();
        CrowdData.save();
        WorldSystem.invalidate();
        ToolSounds.step(true);
        this.syncLayout();
    }

    @Override public boolean mouseScrolled(double x, double y, double dy) {
        if (dy == 0) return super.mouseScrolled(x, y, dy);
        for (var child : children()) {
            if (child instanceof UiValue v && v.visible && v.active && v.isMouseOver(x, y)) {
                if (v.mouseScrolled(x, y, dy)) return true;
            }
        }
        if (overSidebar(x, y)) {
            this.cardMenu = null;
            int scrollTop = this.activeTab == Tab.FORCES ? (this.listTop + FORCES_HEADER_H) : this.listTop;
            int maxScroll = Math.max(0, this.contentHeight - Math.max(1, this.listBottom - scrollTop));
            if (maxScroll > 0) {
                this.scrollOffset = Compat1201.clamp(this.scrollOffset - (int) Math.round(dy * 22.0), 0, maxScroll);
                this.commitOrBlurInputs();
                this.syncLayout();
            }
            return true;
        }
        if (overMap(x, y)) {
            double ax = worldX(x), az = worldZ(y);
            this.zoom = Compat1201.clamp(this.zoom * Math.pow(1.25, dy), MIN_ZOOM, MAX_ZOOM);
            this.centerX = Compat1201.clamp(this.centerX + ax - worldX(x), -WORLD_LIMIT, WORLD_LIMIT);
            this.centerZ = Compat1201.clamp(this.centerZ + az - worldZ(y), -WORLD_LIMIT, WORLD_LIMIT);
            return true;
        }
        return super.mouseScrolled(x, y, dy);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (this.cardMenu != null) {
            CardContextMenu m = this.cardMenu;
            this.cardMenu = null;
            if (Desk.hit(x, y, m.x(), m.y(), m.w(), m.height())) {
                if (button == 0) {
                    int idx = (int) ((y - (m.y() + 2)) / m.rowH());
                    if (idx >= 0 && idx < m.actions().size()) m.actions().get(idx).run().run();
                }
                return true;
            }
            if (button == 0) return true;
        }

        // Friendly click padding for DeskInputs
        if (button == 0 && this.activeTab == Tab.OVERVIEW) {
            for (EditBox box : new EditBox[]{ this.promptBox, this.leavePromptBox, this.hexBox }) {
                if (box != null && box.visible && Desk.hit(x, y, box.getX() - 5, box.getY() - 4, box.getWidth() + 10, 17)) {
                    return super.mouseClicked(Compat1201.clamp(x, box.getX(), box.getX() + box.getWidth() - 1), box.getY() + 4, button);
                }
            }
        }

        if (super.mouseClicked(x, y, button)) return true;
        this.commitOrBlurInputs();

        // Sidebar interactions
        if (overSidebar(x, y)) {
            if (this.activeTab == Tab.POPULATION && button == 0) {
                for (FacilityRow r : this.facilityRows) {
                    if (!Desk.hit(x, y, r.x(), r.y(), r.w(), r.h())) continue;
                    this.focusedLayout = r.row();
                    if (!r.freeSpawn() && Desk.hit(x, y, r.toggleX() - 2, r.y() + 4, 14, r.h() - 8) && ClientCrowdStore.planningReady()) {
                        r.row().enabled = !r.row().enabled;
                        CrowdPresence.markInteractiveEdit();
                        CrowdData.save();
                        WorldSystem.invalidate();
                        ToolSounds.step(true);
                        this.syncLayout();
                        return true;
                    }
                    if (Desk.hit(x, y, r.minusX(), r.btnY(), r.btnSize(), r.btnSize()) && ClientCrowdStore.planningReady()) {
                        this.adjustFacilityWeight(r, -1);
                        return true;
                    }
                    if (Desk.hit(x, y, r.plusX(), r.btnY(), r.btnSize(), r.btnSize()) && ClientCrowdStore.planningReady()) {
                        this.adjustFacilityWeight(r, 1);
                        return true;
                    }
                    return true;
                }
            } else if (this.activeTab == Tab.FORCES && y >= this.listTop + FORCES_HEADER_H) {
                if (this.forcesView == ForcesView.ACTIVE) {
                    for (ForceCard fc : this.forceCards) {
                        if (!Desk.hit(x, y, fc.x(), fc.y(), fc.w(), fc.h())) continue;
                        this.selectedForceKey = forceKey(fc.entry());
                        this.focusedLayout = null;
                        if (button == 1 || (button == 0 && x >= fc.x() + fc.w() - 19)) {
                            openForceCardMenu(fc.entry(), (int) x, (int) y);
                            return true;
                        }
                        if (button == 0) {
                            this.draggingGroup = fc.entry();
                            this.draggingPreset = null;
                            this.dragStartX = x;
                            this.dragStartY = y;
                            this.draggingActive = false;
                            return true;
                        }
                    }
                    if (button == 1) {
                        openEmptyForcesMenu((int) x, (int) y);
                        return true;
                    }
                } else {
                    for (PresetCard pc : this.presetCards) {
                        if (!Desk.hit(x, y, pc.x(), pc.y(), pc.w(), pc.h())) continue;
                        this.selectedPresetId = pc.preset().id();
                        this.focusedLayout = null;
                        if (button == 1 || (button == 0 && x >= pc.x() + pc.w() - 19)) {
                            openPresetCardMenu(pc.preset(), (int) x, (int) y);
                            return true;
                        }
                        if (button == 0) {
                            this.draggingPreset = pc.preset();
                            this.draggingGroup = null;
                            this.dragStartX = x;
                            this.dragStartY = y;
                            this.draggingActive = false;
                            return true;
                        }
                    }
                    if (button == 1) {
                        openEmptyForcesMenu((int) x, (int) y);
                        return true;
                    }
                }
            }
        }

        // Map interactions
        if (overMap(x, y)) {
            CrowdData.Emitter hit = facilityAt(x, y);
            if (button == 1 && hit != null && JurisdictionZones.isDistrictArmedSpawn(hit)) {
                this.focusedLayout = hit;
                showMenu(List.of(
                        new MenuAction(tr("common.point"), UiIcons.ACT_PICK, false, () -> {
                            if (this.minecraft != null) this.minecraft.setScreen(new InfoPointScreen(CrowdEdits.key(hit), this));
                        }),
                        new MenuAction(tr("common.delete"), UiIcons.MODE_DELETE, true, () -> deleteArmedSpawn(hit))
                ), (int) x, (int) y);
                return true;
            }
            if (button == 0 || button == 2) {
                this.focusedLayout = hit;
                this.panning = true;
                return true;
            }
        }
        return false;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if ((this.draggingGroup != null || this.draggingPreset != null) && button == 0) {
            if (!this.draggingActive && Math.hypot(x - this.dragStartX, y - this.dragStartY) >= 4.0) {
                this.draggingActive = true;
            }
            return true;
        }
        if (this.panning) {
            this.centerX = Compat1201.clamp(this.centerX - dx / this.zoom, -WORLD_LIMIT, WORLD_LIMIT);
            this.centerZ = Compat1201.clamp(this.centerZ - dy / this.zoom, -WORLD_LIMIT, WORLD_LIMIT);
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (this.draggingPreset != null && button == 0) {
            SquadPresets.Preset preset = this.draggingPreset;
            boolean dragged = this.draggingActive;
            this.draggingPreset = null;
            this.draggingActive = false;
            CrowdData.Emitter d = district();
            if (!dragged) {
                String clickKey = "preset:" + preset.id();
                long now = System.currentTimeMillis();
                if (clickKey.equals(this.lastCardClickKey) && now - this.lastCardClickMs <= 380L) {
                    this.lastCardClickKey = "";
                    this.lastCardClickMs = 0L;
                    openPresetEditor(preset);
                } else {
                    this.selectedPresetId = preset.id();
                    this.lastCardClickKey = clickKey;
                    this.lastCardClickMs = now;
                    ToolSounds.step(true);
                }
                return true;
            }
            if (d != null && overMap(x, y) && ClientCrowdStore.planningReady()) {
                if (effectiveLayoutDrop()) {
                    CrowdData.Emitter target = layoutTargetAt(x, y);
                    if (target == null) {
                        showNotice(tr("jurisdiction.force_drop_need_layout"), Desk.error());
                    } else if (SquadPresets.applyTo(preset, target)) {
                        CrowdPresence.markInteractiveEdit();
                        CrowdData.save();
                        WorldSystem.invalidate();
                        ToolSounds.commit();
                        this.focusedLayout = target;
                        String kind = target.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
                        showNotice(tr("jurisdiction.force_deploy_ok", preset.name(), kind), Desk.green());
                        this.syncLayout();
                    } else {
                        showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
                    }
                } else {
                    CrowdData.Emitter hitSpawn = spawnPointAt(x, y);
                    double wx = worldX(x), wz = worldZ(y);
                    boolean inside = hitSpawn != null || JurisdictionZones.pointInPolygonXZ(d.polygon, wx, wz);
                    if (!inside) {
                        showNotice(tr("jurisdiction.force_drop_outside"), Desk.error());
                    } else if (SquadPresets.applyTo(preset, d)) {
                        List<CrowdTeams.Team> dTeams = CrowdTeams.of(d);
                        int dIdx = dTeams.size() - 1;
                        if (hitSpawn != null) {
                            JurisdictionZones.bindSpawnPointToSquad(d, dTeams.get(dIdx), dIdx, hitSpawn);
                            this.focusedLayout = hitSpawn;
                            showNotice(tr("jurisdiction.force_bind_spawn_ok", preset.name()), Desk.brass());
                        } else {
                            double wy = surfaceYAt(wx, wz);
                            CrowdData.Emitter created = JurisdictionZones.createArmedSpawnPoint(d, dTeams.get(dIdx), dIdx, wx, wy, wz);
                            if (created != null) {
                                CrowdData.EMITTERS.add(created);
                                this.focusedLayout = created;
                                showNotice(tr("jurisdiction.force_create_spawn_ok", preset.name()), Desk.brass());
                            }
                        }
                        CrowdPresence.markInteractiveEdit();
                        CrowdData.save();
                        WorldSystem.invalidate();
                        ToolSounds.commit();
                        this.syncLayout();
                    } else {
                        showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
                    }
                }
            }
            return true;
        }
        if (this.draggingGroup != null && button == 0) {
            JurisdictionZones.ArmedGroupEntry entry = this.draggingGroup;
            boolean dragged = this.draggingActive;
            this.draggingGroup = null;
            this.draggingActive = false;
            CrowdData.Emitter d = district();
            if (!dragged) {
                String clickKey = "force:" + forceKey(entry);
                long now = System.currentTimeMillis();
                if (clickKey.equals(this.lastCardClickKey) && now - this.lastCardClickMs <= 380L) {
                    this.lastCardClickKey = "";
                    this.lastCardClickMs = 0L;
                    openSquadEditor(entry);
                } else {
                    this.selectedForceKey = forceKey(entry);
                    this.lastCardClickKey = clickKey;
                    this.lastCardClickMs = now;
                    ToolSounds.step(true);
                }
                return true;
            }
            if (d != null && overMap(x, y) && ClientCrowdStore.planningReady()) {
                if (effectiveLayoutDrop()) {
                    CrowdData.Emitter target = layoutTargetAt(x, y);
                    if (target == null) {
                        showNotice(tr("jurisdiction.force_drop_need_layout"), Desk.error());
                    } else if (target == entry.source()) {
                        showNotice(tr("jurisdiction.force_drop_same"), Desk.brass());
                    } else if (JurisdictionZones.deployArmedGroup(CrowdData.EMITTERS, d, entry.source(),
                            entry.teamIndex(), entry.team(), target, Screen.hasControlDown())) {
                        CrowdPresence.markInteractiveEdit();
                        CrowdData.save();
                        WorldSystem.invalidate();
                        ToolSounds.commit();
                        this.focusedLayout = target;
                        String kind = target.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
                        showNotice(tr("jurisdiction.force_deploy_ok", entry.label(), kind), Desk.green());
                        this.syncLayout();
                    } else {
                        showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
                    }
                } else {
                    CrowdData.Emitter hitSpawn = spawnPointAt(x, y);
                    if (hitSpawn != null) {
                        int dIdx = JurisdictionZones.ensureDistrictSquadIndex(d, entry.source(), entry.teamIndex(), entry.team());
                        List<CrowdTeams.Team> dTeams = CrowdTeams.of(d);
                        if (dIdx >= 0 && dIdx < dTeams.size()
                                && JurisdictionZones.bindSpawnPointToSquad(d, dTeams.get(dIdx), dIdx, hitSpawn)) {
                            CrowdPresence.markInteractiveEdit();
                            CrowdData.save();
                            WorldSystem.invalidate();
                            ToolSounds.commit();
                            this.focusedLayout = hitSpawn;
                            showNotice(tr("jurisdiction.force_bind_spawn_ok", entry.label()), Desk.brass());
                            this.syncLayout();
                        } else {
                            showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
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
                                    CrowdPresence.markInteractiveEdit();
                                    CrowdData.save();
                                    WorldSystem.invalidate();
                                    ToolSounds.commit();
                                    this.focusedLayout = created;
                                    showNotice(tr("jurisdiction.force_create_spawn_ok", entry.label()), Desk.brass());
                                    this.syncLayout();
                                }
                            } else {
                                showNotice(tr("jurisdiction.force_drop_full"), Desk.error());
                            }
                        } else {
                            showNotice(tr("jurisdiction.force_drop_outside"), Desk.error());
                        }
                    }
                }
            }
            return true;
        }
        if (this.panning && (button == 0 || button == 2)) {
            this.panning = false;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override protected void drawContent(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.syncLayout();
        CrowdData.Emitter d = district();
        if (d == null) return;

        // Top map header strip
        Desk.lineTitle(g, this.mapX, this.mapTopBarY + 5, Math.max(20, this.mapW - 84), 67, Desk.tr("map"), Desk.brass());

        // Map viewport
        Desk.card(g, this.mapX - 1, this.mapY - 1, this.mapW + 2, this.mapH + 2);
        boolean layoutDrop = this.draggingActive && effectiveLayoutDrop();
        CrowdData.Emitter dropLayout = layoutDrop ? layoutTargetAt(mouseX, mouseY) : null;
        CrowdData.Emitter dropSpawn = this.draggingActive && !layoutDrop ? spawnPointAt(mouseX, mouseY) : null;
        boolean dropBlank = this.draggingActive && !layoutDrop && dropSpawn == null
                && overMap(mouseX, mouseY) && JurisdictionZones.pointInPolygonXZ(d.polygon, worldX(mouseX), worldZ(mouseY));
        CrowdData.Emitter hovered = !this.draggingActive ? facilityAt(mouseX, mouseY) : (layoutDrop ? dropLayout : dropSpawn);

        List<CrowdData.Emitter> allSpawns = JurisdictionZones.allSpawnPointsInDistrict(CrowdData.EMITTERS, d);

        g.enableScissor(this.mapX, this.mapY, this.mapX + this.mapW, this.mapY + this.mapH);
        try {
            if (this.terrain != null) {
                this.terrain.draw(g, this.centerX, this.centerZ, this.zoom, this.mapX, this.mapY, this.mapW, this.mapH, this.world.getMaxBuildHeight() - 1);
            }
            int dCol = JurisdictionZones.color(d);
            drawPolygonFill(g, d, (d.enabled ? 0x26000000 : 0x12000000) | dCol);
            drawPolygonBorder(g, d, 0xFF000000 | dCol, 2.0f);

            for (CrowdData.Emitter row : this.cachedLayouts) {
                if (DiffuserData.isDiffuser(row) || row.isLine()) continue;
                boolean isDrop = row == dropLayout;
                boolean hi = isDrop || row == this.focusedLayout || row == hovered;
                int col = isDrop ? DROP_HIGHLIGHT : (row.enabled ? AREA_COLOR : 0xFF5A6574);
                drawPolygonFill(g, row, (isDrop ? 0x5C000000 : (hi ? 0x4E000000 : 0x32000000)) | (col & 0xFFFFFF));
                drawPolygonBorder(g, row, col, isDrop ? 2.6f : (hi ? 2.0f : 1.2f));
            }
            for (CrowdData.Emitter row : this.cachedLayouts) {
                if (!row.isLine()) continue;
                boolean isDrop = row == dropLayout;
                boolean hi = isDrop || row == this.focusedLayout || row == hovered;
                int col = isDrop ? DROP_HIGHLIGHT : (row.enabled ? PATH_COLOR : 0xFF5A6574);
                drawPath(g, row, col, hi);
            }
            for (CrowdData.Emitter row : this.cachedLayouts) {
                if (DiffuserData.isDiffuser(row)) {
                    drawDevice(g, row, row == this.focusedLayout || row == hovered);
                }
            }
            for (CrowdData.Emitter sp : allSpawns) {
                if (JurisdictionZones.isDistrictArmedSpawn(sp) || this.cachedFreeSpawns.contains(sp)) continue;
                int px = sx(sp.a[0]), py = sy(sp.a[2]);
                if (px >= this.mapX - 8 && px < this.mapX + this.mapW + 8 && py >= this.mapY - 8 && py < this.mapY + this.mapH + 8) {
                    int col = sp == dropSpawn ? DROP_HIGHLIGHT : NORMAL_SPAWN_COLOR;
                    g.fill(px - 3, py - 3, px + 4, py + 4, 0xFF141E26);
                    g.fill(px - 2, py - 2, px + 3, py + 3, col);
                }
            }
            for (CrowdData.Emitter fp : this.cachedFreeSpawns) {
                int px = sx(fp.a[0]), py = sy(fp.a[2]);
                if (px >= this.mapX - 8 && px < this.mapX + this.mapW + 8 && py >= this.mapY - 8 && py < this.mapY + this.mapH + 8) {
                    boolean hi = fp == this.focusedLayout || fp == hovered;
                    int col = fp == dropSpawn ? DROP_HIGHLIGHT : (hi ? 0xFFF5D0FE : FREE_SPAWN_COLOR);
                    g.fill(px - 2, py - 4, px + 3, py + 5, 0xFF141E26);
                    g.fill(px - 4, py - 2, px + 5, py + 3, 0xFF141E26);
                    g.fill(px - 2, py - 3, px + 3, py + 4, col);
                    g.fill(px - 3, py - 2, px + 4, py + 3, col);
                    if (this.showLabels) {
                        String lbl = "×" + JurisdictionZones.freeSpawnQuota(CrowdData.EMITTERS, fp);
                        int lw = this.font.width(lbl);
                        g.fill(px + 6, py - 5, px + 10 + lw, py + 5, 0xC8101A24);
                        g.drawString(this.font, lbl, px + 8, py - 4, 0xFFE9D5FF, false);
                    }
                }
            }
            for (CrowdData.Emitter ap : this.cachedArmedSpawns) {
                int px = sx(ap.a[0]), py = sy(ap.a[2]);
                if (px >= this.mapX - 8 && px < this.mapX + this.mapW + 8 && py >= this.mapY - 8 && py < this.mapY + this.mapH + 8) {
                    boolean hi = ap == this.focusedLayout || ap == hovered;
                    int col = ap == dropSpawn ? 0xFFFEF08A : (hi ? 0xFFFDE68A : ARMED_SPAWN_COLOR);
                    g.fill(px - 3, py - 5, px + 4, py + 6, 0xFF141E26);
                    g.fill(px - 5, py - 3, px + 6, py + 4, 0xFF141E26);
                    g.fill(px - 2, py - 4, px + 3, py + 5, col);
                    g.fill(px - 4, py - 2, px + 5, py + 3, col);
                    if (hi) g.renderOutline(px - 6, py - 6, 13, 13, 0xFFFEF08A);
                    if (this.showLabels) {
                        int n = JurisdictionZones.districtArmedTeamNumber(ap);
                        String lbl = (n > 0 ? "#" + n : "#") + " ×" + CrowdRoster.requested(ap);
                        int lw = this.font.width(lbl);
                        g.fill(px + 7, py - 5, px + 11 + lw, py + 5, 0xD8291A0B);
                        g.drawString(this.font, lbl, px + 9, py - 4, 0xFFFEF08A, false);
                    }
                }
            }
            if (dropSpawn != null && dropSpawn.a != null) {
                int px = sx(dropSpawn.a[0]), py = sy(dropSpawn.a[2]);
                g.renderOutline(px - 8, py - 8, 17, 17, DROP_HIGHLIGHT);
            } else if (dropBlank) {
                g.fill(mouseX - 6, mouseY, mouseX + 7, mouseY + 1, DROP_HIGHLIGHT);
                g.fill(mouseX, mouseY - 6, mouseX + 1, mouseY + 7, DROP_HIGHLIGHT);
            }
            if (this.showLabels) {
                for (CrowdData.Emitter row : this.cachedLayouts) {
                    double[] anchor = JurisdictionZones.layoutAnchorXZ(row);
                    int px = sx(anchor[0]), py = sy(anchor[1]);
                    if (px < this.mapX - 45 || px >= this.mapX + this.mapW + 45 || py < this.mapY - 14 || py >= this.mapY + this.mapH + 14) continue;
                    String kind = DiffuserData.isDiffuser(row) ? tr("jurisdiction.layout_diffuser")
                            : (row.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area"));
                    int req = row.enabled ? CrowdRoster.requested(row) : 0;
                    String lbl = kind + " · " + req;
                    int lw = this.font.width(lbl);
                    int bg = row == this.focusedLayout ? 0xDC223A52 : 0xB8101924;
                    g.fill(px - lw / 2 - 3, py - 6, px + lw / 2 + 3, py + 5, bg);
                    g.drawString(this.font, lbl, px - lw / 2, py - 4, row.enabled ? 0xFFE2E8F0 : 0xFF7C8B9C, false);
                }
            }
            if (this.minecraft != null && this.minecraft.player != null) {
                int px = sx(this.minecraft.player.getX()), py = sy(this.minecraft.player.getZ());
                g.fill(px - 3, py - 3, px + 4, py + 4, 0xFF0F172A);
                g.fill(px - 2, py - 2, px + 3, py + 3, 0xFF38BDF8);
            }
        } finally {
            g.disableScissor();
        }

        // Bottom map live stats card (Studio Desk style)
        int statsH = Math.max(16, this.listBottom - this.mapStatsY);
        Desk.card(g, this.mapX - 1, this.mapStatsY, this.mapW + 2, statsH);
        int plannedPop = 0;
        for (CrowdData.Emitter l : this.cachedLayouts) if (l.enabled) plannedPop += CrowdRoster.requested(l);
        for (CrowdData.Emitter fp : this.cachedFreeSpawns) plannedPop += JurisdictionZones.freeSpawnQuota(CrowdData.EMITTERS, fp);
        int cap = JurisdictionZones.totalPopulation(d);
        int areaSq = Math.max(0, (int) Math.round(CrowdBounds.area(d.polygon)));
        String statsLine = String.format(Locale.ROOT, "%s %d  ·  %s %d/%d  ·  %s %d  ·  %s %,d",
                Desk.tr("places"), this.cachedLayouts.size(),
                Desk.tr("inhabitants"), plannedPop, cap,
                Desk.tr("groups"), this.totalSquadCount,
                Desk.tr("area"), areaSq);
        PanelSkin.text(g, Desk.cut(statsLine, this.mapW - 12), this.mapX + 6, this.mapStatsY + (statsH - 8) / 2, Desk.ink());

        // Sidebar card & active tab content
        Desk.card(g, this.sideX, this.listTop, this.sideW, this.listBottom - this.listTop);
        int innerX = this.sideX + 6;
        int innerW = this.sideW - 12;

        if (this.activeTab == Tab.OVERVIEW) {
            int y = this.listTop + UiMetrics.PAD_COMPACT - this.scrollOffset;
            g.enableScissor(this.sideX + 1, this.listTop + 1, this.sideX + this.sideW - 1, this.listBottom - 1);
            try {
                Desk.lineTitle(g, innerX, y, innerW, 31, Desk.tr("govern"), Desk.brass());
                Desk.lineTitle(g, innerX, y + 74, innerW, 47, Desk.tr("gateway"), Desk.brass());
                Desk.input(g, this.promptBox, UiMetrics.ROW_H_COMPACT);
                Desk.input(g, this.leavePromptBox, UiMetrics.ROW_H_COMPACT);
                Desk.input(g, this.hexBox, UiMetrics.ROW_H_COMPACT);
                if (this.promptBox.visible) PanelSkin.text(g, Desk.tr("entry"), innerX + 2, this.promptBox.getY(), Desk.ink());
                if (this.leavePromptBox.visible) PanelSkin.text(g, Desk.tr("leave"), innerX + 2, this.leavePromptBox.getY(), Desk.ink());
                if (this.hexBox.visible) {
                    int hx = this.hexBox.getX() - 5;
                    int hy = this.hexBox.getY();
                    PanelSkin.fill(g, hx - 16, hy - 2, 12, 12, JurisdictionZones.color(d));
                    PanelSkin.edge(g, hx - 16, hy - 2, 12, 12, Desk.rim());
                    PanelSkin.text(g, Desk.cut(Desk.tr("hue"), hx - innerX - 21), innerX + 2, hy, Desk.ink());
                }
            } finally {
                g.disableScissor();
            }
        } else if (this.activeTab == Tab.POPULATION) {
            int y = this.listTop + UiMetrics.PAD_COMPACT - this.scrollOffset;
            g.enableScissor(this.sideX + 1, this.listTop + 1, this.sideX + this.sideW - 1, this.listBottom - 1);
            try {
                Desk.lineTitle(g, innerX, y, innerW, 24, Desk.tr("quota"), Desk.brass());
                Desk.keyVal(g, 24, tr("jurisdiction.total_pop"), this.totalPopVal, innerX + 2);
                Desk.keyVal(g, 75, tr("jurisdiction.free_pop"), this.freePopVal, innerX + 2);
                Desk.lineTitle(g, innerX, y + 54, innerW, 26, Desk.tr("places"), Desk.sea());
                for (FacilityRow r : this.facilityRows) {
                    boolean hov = Desk.hit(mouseX, mouseY, r.x(), r.y(), r.w(), r.h());
                    int accentCol = r.freeSpawn() ? FREE_SPAWN_COLOR : (r.row().enabled ? Desk.sea() : Desk.soft());
                    Desk.strip(g, r.x(), r.y(), r.w(), r.h(), accentCol, hov, r.row() == this.focusedLayout);
                    if (!r.freeSpawn()) {
                        PanelSkin.fill(g, r.toggleX(), r.y() + 8, 8, 8, r.row().enabled ? Desk.green() : Desk.well());
                        PanelSkin.edge(g, r.toggleX(), r.y() + 8, 8, 8, Desk.rim());
                    }
                    String kind = r.freeSpawn() ? tr("jurisdiction.free_spawn_tag")
                            : (DiffuserData.isDiffuser(r.row()) ? tr("jurisdiction.layout_diffuser")
                            : (r.row().isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area")));
                    int lx = r.freeSpawn() ? r.x() + 8 : r.toggleX() + 12;
                    PanelSkin.text(g, Desk.cut(kind, Math.max(20, r.minusX() - lx - 28)), lx, r.y() + 4, Desk.ink());
                    PanelSkin.text(g, r.allocated() + " " + Desk.tr("inhabitants"), lx, r.y() + 14, Desk.soft());
                    boolean mh = hov && Desk.hit(mouseX, mouseY, r.minusX(), r.btnY(), r.btnSize(), r.btnSize());
                    boolean ph = hov && Desk.hit(mouseX, mouseY, r.plusX(), r.btnY(), r.btnSize(), r.btnSize());
                    Desk.mini(g, r.minusX(), r.btnY(), r.btnSize(), 21, mh);
                    Desk.mini(g, r.plusX(), r.btnY(), r.btnSize(), 20, ph);
                }
            } finally {
                g.disableScissor();
            }
        } else {
            // Forces tab
            int cardsTop = this.listTop + FORCES_HEADER_H;
            PanelSkin.fill(g, innerX, cardsTop - 2, innerW, 1, Desk.rim());
            g.enableScissor(this.sideX + 1, cardsTop, this.sideX + this.sideW - 1, this.listBottom - 1);
            try {
                if (this.forcesView == ForcesView.ACTIVE) {
                    if (this.forceCards.isEmpty()) {
                        PanelSkin.textCenter(g, Desk.cut(Desk.tr("no_squad"), innerW - 8),
                                innerX + innerW / 2, cardsTop + 22, Desk.soft());
                    } else {
                        for (ForceCard fc : this.forceCards) {
                            boolean sel = forceKey(fc.entry()).equals(this.selectedForceKey);
                            boolean hov = this.cardMenu == null && Desk.hit(mouseX, mouseY, fc.x(), fc.y(), fc.w(), fc.h());
                            boolean armed = fc.entry().armed();
                            int col = armed ? Desk.brass() : Desk.sea();
                            Desk.strip(g, fc.x(), fc.y(), fc.w(), fc.h(), col, hov, sel);
                            PanelSkin.glyph(g, armed ? 45 : 24, fc.x() + 7, fc.y() + 6, 14, 0);
                            int dotsX = fc.x() + fc.w() - 18;
                            String cnt = "×" + fc.entry().members();
                            PanelSkin.lettering(g, Desk.cut(fc.entry().label(), Math.max(16, dotsX - fc.x() - 28 - Desk.fw(cnt))),
                                    fc.x() + 24, fc.y() + 4, Desk.ink(), true);
                            PanelSkin.textRight(g, cnt, dotsX - 3, fc.y() + 4, col);
                            String sub = modeLabel(fc.entry().team().mode()) + (fc.boundCount() > 0 ? " · " + fc.boundCount() + Desk.tr("post") : "");
                            PanelSkin.text(g, Desk.cut(sub, Math.max(16, dotsX - fc.x() - 28)), fc.x() + 24, fc.y() + 15, Desk.soft());
                            PanelSkin.fill(g, dotsX, fc.y() + 4, 1, 18, Desk.rim());
                            for (int k = 0; k < 3; k++) PanelSkin.fill(g, dotsX + 8, fc.y() + 8 + k * 4, 2, 2, Desk.ink());
                        }
                    }
                } else {
                    if (this.presetCards.isEmpty()) {
                        PanelSkin.textCenter(g, Desk.cut(Desk.tr("no_presets"), innerW - 8),
                                innerX + innerW / 2, cardsTop + 22, Desk.soft());
                    } else {
                        for (PresetCard pc : this.presetCards) {
                            boolean sel = pc.preset().id().equals(this.selectedPresetId);
                            boolean hov = this.cardMenu == null && Desk.hit(mouseX, mouseY, pc.x(), pc.y(), pc.w(), pc.h());
                            Desk.strip(g, pc.x(), pc.y(), pc.w(), pc.h(), Desk.sea(), hov, sel);
                            PanelSkin.glyph(g, 45, pc.x() + 7, pc.y() + 6, 14, 0);
                            int dotsX = pc.x() + pc.w() - 18;
                            String cnt = "×" + (pc.preset().copies() * pc.preset().size());
                            PanelSkin.lettering(g, Desk.cut(pc.preset().name(), Math.max(16, dotsX - pc.x() - 28 - Desk.fw(cnt))),
                                    pc.x() + 24, pc.y() + 4, Desk.ink(), true);
                            PanelSkin.textRight(g, cnt, dotsX - 3, pc.y() + 4, Desk.sea());
                            PanelSkin.text(g, Desk.cut(modeLabel(pc.preset().mode()), Math.max(16, dotsX - pc.x() - 28)),
                                    pc.x() + 24, pc.y() + 15, Desk.soft());
                            PanelSkin.fill(g, dotsX, pc.y() + 4, 1, 18, Desk.rim());
                            for (int k = 0; k < 3; k++) PanelSkin.fill(g, dotsX + 8, pc.y() + 8 + k * 4, 2, 2, Desk.ink());
                        }
                    }
                }
            } finally {
                g.disableScissor();
            }
        }

        // Scrollbar
        int sbTop = this.activeTab == Tab.FORCES ? (this.listTop + FORCES_HEADER_H + 2) : (this.listTop + 2);
        Desk.scroll(g, this.sideX + this.sideW - 4, sbTop, Math.max(8, this.listBottom - sbTop - 2), this.contentHeight, this.scrollOffset);
    }

    @Override protected void drawOverlay(GuiGraphics g, int mouseX, int mouseY) {
        if (this.activeTab == Tab.OVERVIEW) {
            for (int i = 0; i < this.colorSwatches.length; i++) {
                UiButton sw = this.colorSwatches[i];
                if (sw == null || !sw.visible) continue;
                int x = sw.getX(), y = sw.getY(), w = sw.getWidth(), h = sw.getHeight();
                PanelSkin.fill(g, x + 2, y + 2, w - 4, h - 4, JurisdictionZones.PRESET_COLORS[i]);
                if (sw.isSelected()) {
                    PanelSkin.edge(g, x, y, w, h, Desk.ink());
                }
            }
        }

        boolean showNotice = !this.notice.isBlank() && System.currentTimeMillis() < this.noticeUntilMs;
        if (this.draggingActive || showNotice || this.cardMenu != null) {
            g.flush();
            g.pose().pushPose();
            try {
                g.pose().translate(0.0f, 0.0f, 370.0f);
                if (showNotice && !this.draggingActive) {
                    String txt = Desk.cut(this.notice, this.mapW - 18);
                    int nw = Desk.fw(txt) + 14;
                    int nx = this.mapX + (this.mapW - nw) / 2;
                    int ny = this.mapY + this.mapH - 22;
                    PanelSkin.fill(g, nx, ny, nw, 16, 0x16232D);
                    PanelSkin.edge(g, nx, ny, nw, 16, this.noticeColor);
                    PanelSkin.text(g, txt, nx + 7, ny + 4, 0xFFFCE7B6);
                }
                if (this.draggingActive && (this.draggingGroup != null || this.draggingPreset != null)) {
                    CrowdData.Emitter d = district();
                    boolean valid = d != null && overMap(mouseX, mouseY)
                            && (effectiveLayoutDrop() ? layoutTargetAt(mouseX, mouseY) != null
                            : (spawnPointAt(mouseX, mouseY) != null || JurisdictionZones.pointInPolygonXZ(d.polygon, worldX(mouseX), worldZ(mouseY))));
                    String title = Desk.cut(this.draggingGroup != null ? this.draggingGroup.label() : this.draggingPreset.name(), this.mapW - 14);
                    String sub = Desk.cut(Desk.tr(!valid ? "drag_invalid" : (effectiveLayoutDrop() ? "drag_site" : "drag_post")), this.mapW - 14);
                    int bw = Math.max(Desk.fw(title), Desk.fw(sub)) + 14;
                    int bx = Compat1201.clamp(mouseX + 10, 2, this.width - bw - 2);
                    int by = Compat1201.clamp(mouseY - 25, 2, this.height - 32);
                    Desk.card(g, bx, by, bw, 28);
                    PanelSkin.edge(g, bx, by, bw, 28, valid ? Desk.green() : Desk.error());
                    PanelSkin.text(g, title, bx + 7, by + 5, Desk.ink());
                    PanelSkin.text(g, sub, bx + 7, by + 16, valid ? Desk.green() : Desk.error());
                }
                if (this.cardMenu != null) {
                    CardContextMenu m = this.cardMenu;
                    PanelSkin.fill(g, m.x() + 2, m.y() + 3, m.w(), m.height(), 0x101C25);
                    Desk.card(g, m.x(), m.y(), m.w(), m.height());
                    for (int i = 0; i < m.actions().size(); i++) {
                        MenuAction act = m.actions().get(i);
                        int ry = m.y() + 2 + i * m.rowH();
                        if (Desk.hit(mouseX, mouseY, m.x() + 2, ry, m.w() - 4, m.rowH())) {
                            PanelSkin.fill(g, m.x() + 2, ry, m.w() - 4, m.rowH(),
                                    UiTheme.mix(Desk.bed(), act.danger() ? Desk.error() : Desk.sea(), 0.22));
                        }
                        if (act.danger() && i > 0) PanelSkin.fill(g, m.x() + 4, ry, m.w() - 8, 1, Desk.rim());
                        if (act.icon() >= 0) PanelSkin.glyph(g, act.icon(), m.x() + 5, ry + 2, 12, 0);
                        PanelSkin.text(g, Desk.cut(act.label(), m.w() - 24),
                                m.x() + 20, ry + 4, act.danger() ? Desk.error() : Desk.ink());
                    }
                }
            } finally {
                g.pose().popPose();
            }
        }
    }

    static String combatRoleLabel(CombatRole role) {
        if (role == null) return tr("combat_role.melee");
        return switch (role) {
            case RANGED -> tr("combat_role.ranged");
            case MELEE -> tr("combat_role.melee");
            case FLEE -> tr("combat_role.flee");
        };
    }

    static int combatRoleBg(CombatRole role, boolean hover) {
        if (role == CombatRole.RANGED) return hover ? 0xFF1C4E63 : 0xFF123645;
        if (role == CombatRole.FLEE) return hover ? 0xFF4C1D24 : 0xFF311419;
        return hover ? 0xFF593D18 : 0xFF3D2A10;
    }

    static int combatRoleFg(CombatRole role) {
        if (role == CombatRole.RANGED) return 0xFF7DD3FC;
        if (role == CombatRole.FLEE) return 0xFFFCA5A5;
        return 0xFFFCD34D;
    }

    static String modeLabelPublic(CrowdTeams.Mode mode) { return modeLabel(mode); }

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
        Fill fill = this.fills.get(row);
        if (fill == null || fill.contour() != contour) {
            fill = new Fill(contour, PolygonTool.triangulate(contour));
            this.fills.put(row, fill);
        }
        var matrix = g.pose().last().pose();
        var vertices = g.bufferSource().getBuffer(RenderType.gui());
        for (int[] tri : fill.triangles()) {
            for (int i = 0; i < 4; i++) {
                double[] p = fill.contour().get(tri[Math.min(i, 2)]);
                vertices.vertex(matrix, sx(p[0]), sy(p[2]), 0).color(color).endVertex();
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
        float band = (float) Math.max(2.0, row.width * this.zoom);
        int bandColor = (highlight ? 0x70000000 : 0x42000000) | (color & 0xFFFFFF);
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            int x1 = sx(a[0]), y1 = sy(a[2]), x2 = sx(b[0]), y2 = sy(b[2]);
            line(g, x1, y1, x2, y2, band, bandColor);
            line(g, x1, y1, x2, y2, highlight ? 2.5f : 1.5f, color);
        }
    }

    private void drawDevice(GuiGraphics g, CrowdData.Emitter row, boolean highlight) {
        if (row.a == null) return;
        int cx = sx(row.a[0]), cy = sy(row.a[2]);
        double rad = row.diffuserRadius * this.zoom;
        int col = highlight ? 0xFFE9D5FF : (row.enabled ? DEVICE_COLOR : 0xFF5A6574);
        int lx = (int) Math.round(cx + rad), ly = cy;
        for (int i = 1; i <= 32; i++) {
            double a = i * Math.PI * 2.0 / 32.0;
            int nx = (int) Math.round(cx + Math.cos(a) * rad), ny = (int) Math.round(cy + Math.sin(a) * rad);
            line(g, lx, ly, nx, ny, highlight ? 1.5f : 1.0f, col);
            lx = nx; ly = ny;
        }
        g.fill(cx - 3, cy - 3, cx + 4, cy + 4, 0xFF141E26);
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, col);
    }

    private void line(GuiGraphics g, int x1, int y1, int x2, int y2, float thickness, int color) {
        if (Math.max(x1, x2) + thickness < this.mapX || Math.min(x1, x2) - thickness > this.mapX + this.mapW
                || Math.max(y1, y2) + thickness < this.mapY || Math.min(y1, y2) - thickness > this.mapY + this.mapH) {
            return;
        }
        double len = Math.hypot(x2 - x1, y2 - y1);
        if (len < 1.0) return;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate((float) x1, (float) y1, 0.0f);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        pose.translate(0.0f, -thickness * 0.5f, 0.0f);
        g.fill(0, 0, (int) Math.ceil(len), Math.max(1, (int) Math.ceil(thickness)), color);
        pose.popPose();
    }
}
