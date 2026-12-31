package dev.bustling;

import static dev.bustling.Texts.tr;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.math.Axis;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class MapPlannerScreen extends UiScreen {
    private enum Mode { SELECT, PATH, AREA }
    private enum NodeAction { NONE, JOIN, MERGE }
    private static final Gson GSON = new Gson();
    private static final int PATH = 0xffc5ad84, AREA = 0xff86aebd, DEVICE = 0xffa599bc, SELECTED = 0xffe3e6e6;
    private static final double MIN_ZOOM = .015625, MAX_ZOOM = 8;
    private static final double WORLD_LIMIT = 29_999_984;
    private static final double NODE_PICK_PIXELS = 5;
    private static final int POINT_PICK_PIXELS = 6;
    private static final double BOX_DRAG_PIXELS = 4;
    private final WorldScreen parent;
    private final ClientLevel world;
    private final String dimension;
    private final PlannerTerrain terrain;
    private double centerX, centerZ, zoom = 1.0;
    private int ceiling, mapX, mapY, mapW, mapH, sideX, sideW;
    private int sidebarTop, sidebarBottom, sidebarContentEnd, sidebarScroll, radiusY, nodeActionsY;
    private final List<Integer> sidebarRows = new ArrayList<>();
    private Mode mode = Mode.SELECT;
    private PlannerLayout draft;
    private CrowdData.Emitter preview;
    private String diffuserId, notice = "";
    private int selectedNode = -1, dragNode = -1;
    private PlannerLayout pendingBranchParent;
    private boolean branchKeyArmed;
    private double pressX, pressY, boxX, boxY;
    private boolean insert, panning, selectionPress, boxing;
    private boolean gestureChanged, finishAfterRelease, deleteHeld;
    private record Fill(List<double[]> contour, List<int[]> triangles) {}
    private final WeakHashMap<CrowdData.Emitter, Fill> fills = new WeakHashMap<>();
    private NodeAction nodeAction = NodeAction.NONE;
    private final Set<String> boxSelection = new LinkedHashSet<>();
    private PlannerInspector inspector;
    private UiButton connectButton, mergeButton, disconnectButton;
    private UiButton selectButton, pathButton, areaButton, insertButton, saveButton, cancelButton;
    private UiButton importButton;
    private PlannerSlider sliceSlider, radiusSlider;
    private UiValue sliceValue, radiusValue;

    private MapPlannerScreen(WorldScreen parent, Minecraft mc) {
        super(tr("planner.title"));
        this.parent = parent;
        this.world = mc.level;
        dimension = world.dimension().location().toString();
        terrain = new PlannerTerrain(mc, world);
        centerX = mc.player.getX();
        centerZ = mc.player.getZ();
        ceiling = world.getMaxBuildHeight() - 1;
    }

    static void open(WorldScreen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.player != null) {
            if (SelectionTool.activePath != null) SelectionTool.endPath();
            LayoutHistory.anchor(null);
            mc.setScreen(new MapPlannerScreen(parent, mc));
        }
    }

    @Override protected int nominalWidth() { return 1440; }
    @Override protected int nominalHeight() { return 900; }
    @Override protected int accentColor() { return 0x9bc2d4; }
    @Override protected int titleIcon() { return UiIcons.WORLD_PANEL; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected Screen parentScreen() { return parent; }
    @Override protected void drawModeBackground(GuiGraphics g) {}

    @Override public void renderBackground(GuiGraphics g) {
        g.fill(0, 0, width, height, 0xff141d27);
    }

    @Override protected void buildWidgets() {
        sideW = Compat1201.clamp(panelW / 3, 106, 180);
        sideX = px(panelW - sideW - UiMetrics.PAD_COMPACT);
        mapX = px(UiMetrics.PAD_COMPACT);
        mapY = py(49);
        mapW = sideX - mapX - UiMetrics.GAP;
        mapH = Math.max(1, panelH - 68);
        int layerWidth = 24;
        int buttonWidth = (mapW - layerWidth - UiMetrics.GAP_TIGHT * 3) / 3;
        int stride = buttonWidth + UiMetrics.GAP_TIGHT;
        selectButton = button(mapX, py(27), buttonWidth, tr("planner.select"), UiIcons.ACT_PICK, () -> switchMode(Mode.SELECT))
                .tip(tr("planner.select_tip"));
        pathButton = button(mapX + stride, py(27), buttonWidth, tr("common.path"), UiIcons.MODE_PATH, () -> switchMode(Mode.PATH))
                .tip(tr("planner.path_tip"));
        areaButton = button(mapX + 2 * stride, py(27), buttonWidth, tr("common.area"), UiIcons.MODE_AREA, () -> switchMode(Mode.AREA))
                .tip(tr("planner.area_tip"));
        button(mapX + mapW - layerWidth, py(27), layerWidth, "", UiIcons.LAYERS,
                () -> minecraft.setScreen(new LayoutFilterScreen(this))).tip(tr("planner.layers"));
        int side = sideX + UiMetrics.PAD_COMPACT, inner = sideW - UiMetrics.PAD_COMPACT * 2;
        int actionsY = panelH - 36;
        sidebarTop = py(100);
        sidebarBottom = py(actionsY - UiMetrics.GAP_TIGHT);
        sidebarScroll = 0;
        boolean compact = panelH < 186;
        radiusY = py(compact ? 101 : 111);
        nodeActionsY = py(compact ? 80 : 130);
        button(sideX + sideW - UiMetrics.PAD_COMPACT - 19, py(27), 19, "", UiIcons.ACT_PICK, this::centerPlayer).tip(tr("planner.center"));
        int numeric = 54, slider = inner - numeric - UiMetrics.GAP_TIGHT;
        sliceSlider = addRenderableWidget(new PlannerSlider(side, py(61), slider, this::setCeiling));
        sliceValue = addRenderableWidget(new UiValue(side + slider + UiMetrics.GAP_TIGHT, py(61), numeric, UiMetrics.ROW_H_COMPACT, bottomY(), topY(), 1,
                () -> ceiling, value -> changeCeiling((int)value), 0, true).tip(tr("planner.slice_tip")));
        sliceSlider.setTooltip(Tooltip.create(Component.literal(tr("planner.slice_tip"))));
        radiusSlider = addRenderableWidget(new PlannerSlider(side, radiusY, slider, this::setRadius));
        radiusValue = addRenderableWidget(new UiValue(side + slider + UiMetrics.GAP_TIGHT, radiusY, numeric, UiMetrics.ROW_H_COMPACT, 0, NodeGeometry.MAX_RADIUS, .05,
                () -> Math.min(maxRadius(), displayedRadius()), value -> setRadiusBlocks(value), 2, true).tip(tr("planner.radius_tip")));
        int third = (inner - UiMetrics.GAP_TIGHT * 2) / 3;
        connectButton = button(side, nodeActionsY, third, tr("planner.join"), UiIcons.NAV_RIGHT, () -> setNodeAction(NodeAction.JOIN))
                .tip(tr("planner.join_tip"));
        mergeButton = button(side + third + UiMetrics.GAP_TIGHT, nodeActionsY, third, tr("planner.merge"), UiIcons.ACT_PICK, () -> setNodeAction(NodeAction.MERGE))
                .tip(tr("planner.merge_tip"));
        disconnectButton = button(side + 2 * (third + UiMetrics.GAP_TIGHT), nodeActionsY, inner - 2 * (third + UiMetrics.GAP_TIGHT), tr("planner.cut"), UiIcons.ACT_CLEAR, this::disconnect)
                .tip(tr("planner.cut_tip"));
        insertButton = button(side, py(27), inner - 19 - UiMetrics.GAP_TIGHT, tr("planner.insert"), UiIcons.ACT_PLUS, this::toggleInsert).tip(tr("planner.insert_tip"));
        importButton = ClientCrowdStore.canImportLegacy()
                ? button(side, py(panelH < 186 ? 81 : 132), inner, tr("planner.import"), UiIcons.ACT_FOLDER, this::importLegacy)
                        .tip(tr("planner.import_tip")) : null;
        saveButton = button(side, py(actionsY), inner, tr("planner.finish"), UiIcons.UI_CHECK, this::finishDrawing);
        cancelButton = button(side, py(actionsY), inner, tr("planner.clear_selection"), UiIcons.UI_CROSS, this::clearSelection);
        inspector = new PlannerInspector(this, side, py(81), inner);
        if (!drawing() && ((draft != null && !LayoutFilter.shows(preview))
                || (diffuserId != null && !LayoutFilter.shows(row(diffuserId))))) clearSelection();
        boxSelection.removeIf(id -> !LayoutFilter.shows(row(id)));
        updateControls();
    }

    UiButton button(int x, int y, int w, String label, int icon, UiButton.Press press) {
        return addRenderableWidget(new UiButton(x, y, w, UiMetrics.ROW_H_COMPACT, label, icon, UiButton.Style.BUTTON,
                label.isEmpty(), false, press).accent(accent));
    }

    UiButton toggleButton(int x, int y, int w, String label, int icon, UiButton.Press press) {
        return addRenderableWidget(new UiButton(x, y, w, UiMetrics.ROW_H_COMPACT, label, icon, UiButton.Style.ROW,
                false, true, press).accent(accent));
    }

    void addOption(UiValue option) { addRenderableWidget(option); }

    void resetSidebarScroll() { sidebarScroll = 0; }

    void placeSidebarWidget(AbstractWidget widget, int y, boolean shown) {
        widget.setY(y - sidebarScroll);
        if (shown) {
            sidebarRows.add(y);
            sidebarContentEnd = Math.max(sidebarContentEnd, y + widget.getHeight());
        }
        widget.visible = shown && widget.getY() >= sidebarTop && widget.getY() + widget.getHeight() <= sidebarBottom;
        if (!widget.visible && getFocused() == widget) {
            cancelFocusedValue();
            setFocused(null);
        }
    }

    private boolean scrollSidebar(double x, double y, double delta) {
        int maximum = sidebarContentEnd - sidebarBottom;
        if (delta == 0 || x < sideX || x >= sideX + sideW || y < sidebarTop || y >= sidebarBottom) return false;
        if (maximum <= 0) return true;
        int next = delta > 0 ? 0 : maximum;
        for (int row : sidebarRows) {
            int offset = Compat1201.clamp(row - sidebarTop, 0, maximum);
            if (delta > 0 && offset < sidebarScroll) next = Math.max(next, offset);
            else if (delta < 0 && offset > sidebarScroll) next = Math.min(next, offset);
        }
        cancelFocusedValue();
        sidebarScroll = next;
        updateControls();
        return true;
    }

    @Override public void tick() {
        if (minecraft.level != world || minecraft.player == null) {
            minecraft.setScreen(null);
            return;
        }
        terrain.update(centerX, centerZ, zoom, mapW, mapH, ceiling);
    }

    private void centerPlayer() {
        centerX = minecraft.player.getX();
        centerZ = minecraft.player.getZ();
    }

    private int bottomY() { return world.getMinBuildHeight(); }
    private int topY() { return world.getMaxBuildHeight() - 1; }
    private double layoutCeiling() { return ceiling == topY() ? Double.POSITIVE_INFINITY : ceiling + 1.0001; }

    private void setCeiling(double value) {
        changeCeiling(bottomY() + (int)Math.round(value * (topY() - bottomY())));
    }

    private void changeCeiling(int value) {
        ceiling = Compat1201.clamp(value, bottomY(), topY());
        if (!drawing() && (draft != null && !hasExposedPoint(preview)
                || diffuserId != null && !hasExposedPoint(row(diffuserId)))) {
            draft = null;
            resetSelection();
            return;
        }
        if (draft != null && selectedNode >= 0 && draft.nodes.get(selectedNode)[1] > layoutCeiling()) {
            selectedNode = -1;
            dragNode = -1;
            nodeAction = NodeAction.NONE;
        }
        boxSelection.removeIf(id -> !hasExposedPoint(row(id)));
        notice = "";
        updateControls();
    }

    private double maxRadius() {
        if (preview == null || draft.nodes.size() < 3) return 0;
        return selectedNode < 0 ? NodeGeometry.MAX_RADIUS
                : NodeGeometry.maxRadius(preview, NodeGeometry.controls(preview), selectedNode);
    }

    private void setRadius(double value) {
        setRadiusBlocks(Math.round(value * maxRadius() * 20) / 20d);
    }

    private void setRadiusBlocks(double value) {
        if (draft == null) return;
        double max = maxRadius();
        if (max < NodeGeometry.MIN_RADIUS || !ClientCrowdStore.planningReady()) return;
        double radius = value == 0 ? 0 : Compat1201.clamp(value, NodeGeometry.MIN_RADIUS, max);
        if (selectedNode >= 0) setRadiusAt(selectedNode, radius);
        else {
            List<double[]> controls = NodeGeometry.controls(preview);
            for (int i = 0; i < controls.size(); i++) if (NodeGeometry.maxRadius(preview, controls, i) > 0) setRadiusAt(i, radius);
        }
        gestureChanged = true;
        refreshPreview();
    }

    private void setRadiusAt(int index, double radius) {
        if (radius == 0) draft.radii.remove(index);
        else draft.radii.put(index, radius);
    }

    private double displayedRadius() {
        if (draft == null) return 0;
        if (selectedNode >= 0) return draft.radii.getOrDefault(selectedNode, 0d);
        return draft.radii.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
    }

    private void importLegacy() {
        try {
            int count = ClientCrowdStore.importLegacy(dimension);
            notice = count == 0 ? tr("planner.import_empty") : tr("planner.imported", count);
        } catch (IOException | RuntimeException error) {
            notice = tr("planner.import_failed");
        }
    }

    private void toggleInsert() {
        if (draft == null || draft.original == null) return;
        insert = !insert;
        nodeAction = NodeAction.NONE;
        notice = "";
        updateControls();
    }

    private boolean drawing() { return mode == Mode.PATH || mode == Mode.AREA; }

    private PlannerLayout freshDraft() {
        if (!drawing()) return null;
        var layout = new PlannerLayout(dimension, mode == Mode.PATH);
        layout.closed = false;
        return layout;
    }

    private void switchMode(Mode next) {
        if (next == mode) return;
        commitGesture();
        pendingBranchParent = null;
        LayoutHistory.anchor(null);
        mode = next;
        draft = freshDraft();
        resetSelection();
    }

    private void clearSelection() {
        draft = null;
        resetSelection();
    }

    private void resetSelection() {
        diffuserId = null;
        selectedNode = dragNode = -1;
        insert = false;
        nodeAction = NodeAction.NONE;
        boxSelection.clear();
        selectionPress = boxing = false;
        resetSidebarScroll();
        notice = "";
        refreshPreview();
    }

    private void refreshPreview() {
        preview = draft == null ? null : draft.preview();
        var row = selectedGroup();
        if (row != null && preview != null) preview.width = row.width;
        updateControls();
    }

    private void finishDrawing() {
        commitGesture();
        if (!drawing()) return;
        pendingBranchParent = null;
        LayoutHistory.anchor(null);
        mode = Mode.SELECT;
        if (draft != null && draft.original == null) draft = null;
        selectedNode = -1;
        refreshPreview();
    }

    private void commitGesture() {
        if (!gestureChanged) return;
        gestureChanged = false;
        if (draft == null || !draft.dirty() || minecraft.level != world) return;
        boolean keepDrawing = drawing() && !finishAfterRelease;
        finishAfterRelease = false;
        if (!draft.ready()) {
            if (keepDrawing && draft.original == null && draft.nodes.size() == 1) {
                LayoutHistory.mark(LayoutHistory.cursor(LayoutHistory.Editor.MAP, preview, false, false));
                LayoutHistory.record();
                return;
            }
            rejectGesture();
            return;
        }
        var parent = pendingBranchParent;
        if (!persist(draft, parent == null ? List.of() : List.of(parent), List.of(), keepDrawing)) rejectGesture();
        pendingBranchParent = null;
    }

    private void rejectGesture() {
        var committed = row(draft.id);
        draft = committed == null ? freshDraft() : new PlannerLayout(committed);
        selectedNode = -1;
        refreshPreview();
        notice = tr("planner.invalid");
    }

    private void history(boolean redo) {
        commitGesture();
        if (!ClientCrowdStore.planningReady()) return;
        if (pendingBranchParent != null) {
            pendingBranchParent = null;
            mode = Mode.SELECT;
            clearSelection();
            LayoutHistory.anchor(null);
            return;
        }
        var outcome = LayoutHistory.step(dimension, redo);
        if (outcome.status() == LayoutHistory.Status.APPLIED) {
            var cursor = outcome.cursor();
            var active = cursor != null && cursor.editor() == LayoutHistory.Editor.MAP ? cursor.resolve() : null;
            if (drawing()) {
                if (active == null || active.isLine() != (mode == Mode.PATH)) {
                    draft = freshDraft();
                    LayoutHistory.anchor(null);
                } else draft = new PlannerLayout(active, cursor.privateDraft() == null);
            } else if (draft != null) {
                var existing = row(draft.id);
                draft = existing == null ? null : new PlannerLayout(existing);
            }
            selectedNode = dragNode = -1;
            nodeAction = NodeAction.NONE;
            insert = false;
            boxSelection.removeIf(id -> row(id) == null);
            EditTool.rebindAfterSync();
            refreshPreview();
        }
        notice = LayoutHistory.message(outcome.status(), redo);
    }

    private CrowdData.Emitter row(String id) {
        if (id == null) return null;
        for (var entry : CrowdData.EMITTERS) if (dimension.equals(entry.dim) && id.equals(entry.id)) return entry;
        return null;
    }

    CrowdData.Emitter selectedGroup() {
        return PathBranches.owner(row(draft == null ? diffuserId : draft.id));
    }

    void openObjectSettings() {
        var selected = selectedGroup();
        if (selected == null || !ClientCrowdStore.planningReady()) return;
        EditTool.selectDiffuser(selected);
        EditTool.selectMode = false;
        EditTool.groundMode = false;
        minecraft.setScreen(new EditScreen(this));
    }

    void openDeviceSettings() {
        var selected = selectedGroup();
        if (selected != null && DiffuserData.isDiffuser(selected) && ClientCrowdStore.planningReady()) {
            DiffuserScreen.open(selected.id, this);
        }
    }

    void updateGroup(Consumer<CrowdData.Emitter> operation) {
        var row = selectedGroup();
        if (row == null || !ClientCrowdStore.planningReady() || minecraft.level != world) return;
        operation.accept(row);
        if (!NodeGeometry.inverted(row) && !JurisdictionZones.isJurisdiction(row)) row.applyDensity();
        CrowdData.save();
        refreshPreview();
    }

    private CrowdData.Emitter candidate(PlannerLayout layout, CrowdData.Emitter defaults, boolean topologyChanged) {
        if (!layout.ready()) return null;
        CrowdData.Emitter out;
        if (layout.original != null) {
            var current = row(layout.id);
            if (!layout.canApplyTo(current)) return null;
            out = GSON.fromJson(GSON.toJsonTree(current), CrowdData.Emitter.class);
        } else {
            out = new CrowdData.Emitter(layout.id, layout.path ? "line" : "region");
            if (defaults == null) {
                SelectionTool.applyToolSettings(out);
                out.stepHeight = PathSettings.get();
            } else CrowdSettings.paste(out, CrowdSettings.snapshot(defaults));
        }
        layout.assign(out);
        if (!JurisdictionZones.isJurisdiction(out) && (layout.geometryChanged() || topologyChanged)) out.applyDensity();
        return PlannerLayout.validGeometry(out) ? out : null;
    }

    private boolean persist(PlannerLayout first, List<PlannerLayout> additional, List<PlannerLayout> replaced) {
        return persist(first, additional, replaced, false);
    }

    private boolean persist(PlannerLayout first, List<PlannerLayout> additional, List<PlannerLayout> replaced, boolean keepDrawing) {
        if (!ClientCrowdStore.planningReady() || minecraft.level != world) return false;
        var layouts = new ArrayList<PlannerLayout>();
        layouts.add(first);
        layouts.addAll(additional);
        var outputs = new ArrayList<CrowdData.Emitter>();
        for (var layout : layouts) {
            if (layout.original != null && !layout.canApplyTo(row(layout.id))) {
                notice = tr("planner.conflict");
                return false;
            }
            var output = candidate(layout, row(first.id), !additional.isEmpty() || !replaced.isEmpty());
            if (output == null) {
                notice = tr("planner.invalid");
                return false;
            }
            outputs.add(output);
        }
        for (var old : replaced) if (!old.canApplyTo(row(old.id))) {
            notice = tr("planner.conflict");
            return false;
        }

        for (var old : replaced) CrowdData.EMITTERS.remove(row(old.id));
        for (var output : outputs) {
            int index = CrowdData.EMITTERS.indexOf(row(output.id));
            if (index < 0) CrowdData.EMITTERS.add(output);
            else CrowdData.EMITTERS.set(index, output);
        }
        EditTool.rebindAfterSync();
        if (drawing()) LayoutHistory.mark(keepDrawing
                ? LayoutHistory.cursor(LayoutHistory.Editor.MAP, Compat1201.first(outputs), true, false) : null);
        CrowdData.save();
        ToolSounds.commit();
        if (!keepDrawing) mode = Mode.SELECT;
        draft = new PlannerLayout(Compat1201.first(outputs));
        if (selectedNode >= draft.nodes.size()) selectedNode = -1;
        dragNode = -1;
        insert = false;
        nodeAction = NodeAction.NONE;
        refreshPreview();
        notice = tr("planner.saved");
        return true;
    }

    void updateControls() {
        if (saveButton == null || inspector == null) return;
        boolean selected = draft != null && selectedNode >= 0;
        sidebarRows.clear();
        sidebarContentEnd = sidebarBottom;
        selectButton.setSelected(mode == Mode.SELECT);
        pathButton.setSelected(mode == Mode.PATH);
        areaButton.setSelected(mode == Mode.AREA);
        insertButton.setSelected(insert);
        boolean importVisible = importButton != null && draft == null && diffuserId == null && mode == Mode.SELECT;
        if (importButton != null) importButton.visible = importVisible;
        insertButton.visible = draft != null && draft.original != null && mode == Mode.SELECT && !importVisible;
        insertButton.active = insertButton.visible && ClientCrowdStore.planningReady();
        boolean nodeActions = selected && mode == Mode.SELECT;
        if (nodeActionsY < sidebarTop) {
            connectButton.visible = mergeButton.visible = disconnectButton.visible = nodeActions;
        } else {
            placeSidebarWidget(connectButton, nodeActionsY, nodeActions);
            placeSidebarWidget(mergeButton, nodeActionsY, nodeActions);
            placeSidebarWidget(disconnectButton, nodeActionsY, nodeActions);
        }
        connectButton.active = mergeButton.active = disconnectButton.active = connectButton.visible && ClientCrowdStore.planningReady();
        connectButton.setSelected(nodeAction == NodeAction.JOIN);
        mergeButton.setSelected(nodeAction == NodeAction.MERGE);
        saveButton.visible = drawing();
        saveButton.active = saveButton.visible && draft != null && !draft.nodes.isEmpty() && ClientCrowdStore.planningReady();
        cancelButton.visible = !drawing() && (draft != null || diffuserId != null || !boxSelection.isEmpty());
        cancelButton.active = draft != null || diffuserId != null || !boxSelection.isEmpty();
        sliceSlider.sync((ceiling - bottomY()) / (double)(topY() - bottomY()), sliceLabel(), true);
        inspector.sync(selected);
        double max = maxRadius();
        double radius = Math.min(max, displayedRadius());
        boolean radiusShown = draft != null && (selected || !inspector.objectPage());
        placeSidebarWidget(radiusSlider, radiusY, radiusShown);
        placeSidebarWidget(radiusValue, radiusY, radiusShown);
        String label = selected ? radius == 0 ? tr("planner.corner")
                : tr("planner.radius_value", String.format(Locale.ROOT, "%.2f", radius))
                : tr("planner.layout_radius", String.format(Locale.ROOT, "%.2f", radius));
        boolean adjustable = max >= NodeGeometry.MIN_RADIUS && ClientCrowdStore.planningReady();
        radiusSlider.sync(max > 0 ? radius / max : 0, label, adjustable && radiusSlider.visible);
        radiusValue.lock(!adjustable, tr("planner.radius_tip"));
        radiusSlider.details(tr("planner.radius_tip"));
        int maximum = sidebarContentEnd - sidebarBottom;
        if (sidebarScroll > maximum) {
            sidebarScroll = maximum;
            updateControls();
        }
    }

    @Override protected void drawContent(GuiGraphics g, int mx, int my, float frame) {
        if (minecraft.level != world || minecraft.player == null) return;
        updateControls();
        g.fill(mapX - 1, mapY - 1, mapX + mapW + 1, mapY + mapH + 1, 0xff1b2127);
        g.fill(mapX, mapY, mapX + mapW, mapY + mapH, 0xff263645);
        try (var clip = UiScissor.push(g, mapX, mapY, mapW, mapH)) {
            terrain.draw(g, centerX, centerZ, zoom, mapX, mapY, mapW, mapH, ceiling);
            grid(g);
            for (var row : CrowdData.EMITTERS) {
                if (visible(row) && (draft == null || !draft.id.equals(row.id))) fillArea(g, row, boxSelection.contains(row.id));
            }
            if (preview != null) fillArea(g, preview, true);
            for (var row : CrowdData.EMITTERS) {
                if (!visible(row) || InfoPoints.isPoint(row) || draft != null && draft.id.equals(row.id)) continue;
                if (DiffuserData.isDiffuser(row)) drawDevice(g, row);
                else drawLayout(g, row, boxSelection.contains(row.id) ? SELECTED : layoutColor(row), boxSelection.contains(row.id));
            }
            if (preview != null) {
                drawLayout(g, preview, layoutColor(preview), true);
                for (int i = 0; i < draft.nodes.size(); i++) {
                    var node = draft.nodes.get(i);
                    if (node[1] <= layoutCeiling()) marker(g, node,
                            i == selectedNode ? SELECTED : draft.junctions.containsKey(i) ? 0xff7edac6 : layoutColor(preview),
                            i == selectedNode ? 4 : 3);
                }
                if (selectedNode >= 0 && draft.nodes.get(selectedNode)[1] <= layoutCeiling()) nodeRing(g, draft.nodes.get(selectedNode));
            }
            if (boxing) drawBox(g);
            marker(g, new double[]{minecraft.player.getX(), 0, minecraft.player.getZ()}, 0xffa4ead7, 3);
            drawPoints(g, mx, my);
        }
        drawSidebar(g);
        drawStatus(g, mx, my);
    }

    private String sliceLabel() { return ceiling == topY() ? tr("planner.surface") : tr("planner.cut_y", ceiling); }

    private void drawSidebar(GuiGraphics g) {
        g.fill(sideX, py(49), sideX + sideW, py(panelH - 19), UiStyle.orbit() ? 0xff000000 | UiTheme.list : 0xff28303B);
        int x = sideX + 4;
        UiKit.text(g, sliceSlider.getMessage().getString(), x, py(51), UiTheme.text);
        inspector.draw(g);
        if (radiusSlider.visible && radiusSlider.getY() - 10 >= sidebarTop) UiKit.text(g, fit(radiusSlider.getMessage().getString(), sideW - 8), x, radiusSlider.getY() - 10,
                radiusSlider.active ? UiTheme.text : UiTheme.dim);
        int extent = sidebarContentEnd - sidebarBottom;
        if (extent > 0 && sidebarBottom > sidebarTop) {
            int track = sidebarBottom - sidebarTop, thumb = Math.min(track, Math.max(7, track * track / (extent + track)));
            int y = sidebarTop + (track - thumb) * sidebarScroll / extent;
            int scrollbar = sideX + sideW - 3;
            g.fill(scrollbar, sidebarTop, scrollbar + 1, sidebarBottom, 0xff18232e);
            g.fill(scrollbar, y, scrollbar + 1, y + thumb, 0xff92aaba);
        }
        if (!boxSelection.isEmpty()) {
            String count = tr("planner.selection_count", boxSelection.size());
            UiKit.text(g, fit(count, sideW - 8), x, py(80), UiTheme.muted);
        }
    }

    private void drawStatus(GuiGraphics g, int mx, int my) {
        String text = ClientCrowdStore.syncStatus();
        if (text.isEmpty()) text = notice;
        if (text.isEmpty()) text = !ClientCrowdStore.planningReady() ? tr("planner.syncing")
                : nodeAction != NodeAction.NONE ? tr("planner.pick_target")
                : sidebarContentEnd > sidebarBottom && mx >= sideX && mx < sideX + sideW && my >= sidebarTop
                        && my < sidebarBottom ? tr("planner.scroll_settings")
                : insert ? tr("planner.insert_tip")
                : selectedNode >= 0 && !drawing() ? tr("planner.node", selectedNode + 1, draft.nodes.size()) + " · "
                    + tr(PathBranches.junction(draft, selectedNode) ? "planner.branch_key" : "planner.node_controls")
                : preview != null && !drawing() && NodeGeometry.openBoundary(preview) ? tr("planner.open_boundary") + " · " + tr("planner.selected_tip")
                : preview != null && preview.branchAt != null ? tr(drawing() ? "planner.branch_draw" : "planner.branch_shared")
                : mode == Mode.SELECT && draft != null && draft.original != null ? tr("planner.selected_tip")
                : mode == Mode.SELECT ? tr("planner.controls") : tr("planner.draw_tip");
        if (preview != null && !DiffuserData.isDiffuser(preview) && !InfoPoints.isPoint(preview) && !NodeGeometry.inverted(preview)) {
            int total = WorldSystem.enabled ? WorldSystem.count(preview) : preview.count;
            if (total > 0) {
                String pop = WorldSystem.ragdollCombat
                        ? tr("common.population_alive", CrowdRagdolls.aliveCount(preview, total), total)
                        : tr("common.population", total);
                text = pop + " · " + text;
            }
        }
        int y = py(panelH - 13);
        int w = panelW - 12;
        if (overMap(mx, my)) {
            String coords = String.format(Locale.ROOT, "X %d  Z %d", (int)Math.floor(worldX(mx)), (int)Math.floor(worldZ(my)));
            UiKit.textRight(g, coords, px(panelW - 6), y, UiTheme.muted);
            w -= font.width(coords) + 8;
        }
        UiKit.text(g, fit(text, w), mapX, y, UiTheme.muted);
    }

    String fit(String text, int w) { return UiKit.ellipsis(font, text, Math.max(0, w)); }

    private boolean visible(CrowdData.Emitter row) {
        return dimension.equals(row.dim) && LayoutFilter.shows(row) && row != SelectionTool.activePath && row.subLevel == null
                && !SablePlots.reserved(world, row.a[0], row.a[2]);
    }

    private boolean hasExposedPoint(CrowdData.Emitter row) {
        if (row == null) return false;
        if (DiffuserData.isDiffuser(row) || InfoPoints.isPoint(row)) return row.a[1] <= layoutCeiling();
        for (var point : LayoutSegments.contour(row)) if (point[1] <= layoutCeiling()) return true;
        return false;
    }

    private boolean fullyExposed(List<double[]> points) {
        double cut = layoutCeiling();
        if (Double.isInfinite(cut)) return true;
        for (var point : points) if (point[1] > cut) return false;
        return true;
    }

    private void grid(GuiGraphics g) {
        int step = 8;
        while (step * zoom < 12) step *= 2;
        grid(g, step, 0x25283444);
        grid(g, step * 4, 0x48537189);
    }

    private void grid(GuiGraphics g, int step, int color) {
        double x = Math.floor(worldX(mapX) / step) * step;
        for (; sx(x) < mapX + mapW; x += step) {
            int edge = sx(x);
            g.fill(edge, mapY, edge + 1, mapY + mapH, color);
        }
        double z = Math.floor(worldZ(mapY) / step) * step;
        for (; sy(z) < mapY + mapH; z += step) {
            int edge = sy(z);
            g.fill(mapX, edge, mapX + mapW, edge + 1, color);
        }
    }

    private void fillArea(GuiGraphics g, CrowdData.Emitter row, boolean selected) {
        if (row.isLine() || DiffuserData.isDiffuser(row) || InfoPoints.isPoint(row) || NodeGeometry.openBoundary(row)) return;
        var contour = LayoutSegments.contour(row);
        boolean isJurisdiction = JurisdictionZones.isJurisdiction(row);
        if (contour.size() < 3 || (!isJurisdiction && !fullyExposed(contour))) return;
        var fill = fills.get(row);
        if (fill == null || row.polygon != null && fill.contour != contour) {
            fill = new Fill(contour, PolygonTool.triangulate(contour));
            fills.put(row, fill);
        }
        int color = isJurisdiction ? (0x24000000 | JurisdictionZones.color(row))
                : NodeGeometry.inverted(row) ? (selected ? 0x32446b80 : 0x26385c70)
                : (selected ? 0x80446b80 : 0x6a385c70);
        var matrix = g.pose().last().pose();
        var vertices = g.bufferSource().getBuffer(RenderType.gui());
        for (int[] triangle : fill.triangles) {
            for (int i = 0; i < 4; i++) {
                double[] point = fill.contour.get(triangle[Math.min(i, 2)]);
                vertices.vertex(matrix, sx(point[0]), sy(point[2]), 0).color(color).endVertex();
            }
        }
        if (NodeGeometry.inverted(row)) {
            int stripeColor = selected ? 0xd87ce2ff : 0xb04dd9ff;
            double spacing = Math.max(0.8, 7.0 / zoom);
            for (double[] stripe : InvertedZones.diagonalStripesXZ(contour, spacing)) {
                line(g, sx(stripe[0]), sy(stripe[1]), sx(stripe[2]), sy(stripe[3]), 1.25f, stripeColor);
            }
        }
    }

    private void openBoundary(GuiGraphics g, List<double[]> points) {
        double phase = PlannerDashes.phase(14, -26);
        for (int i = 1; i < points.size(); i++) {
            double[] a = points.get(i - 1), b = points.get(i);
            int ax = sx(a[0]), ay = sy(a[2]), bx = sx(b[0]), by = sy(b[2]);
            double distance = Math.hypot((double)bx - ax, (double)by - ay);
            var clip = PlannerDashes.clip(ax, ay, bx, by, mapX - 1, mapY - 1, mapX + mapW + 1, mapY + mapH + 1);
            clip = PlannerDashes.clipHeight(clip, a[1], b[1], Double.NEGATIVE_INFINITY, layoutCeiling());
            PlannerDashes.emit(clip, distance, phase, 14, 8, (from, to) -> line(g,
                    (int)Math.round(ax + (bx - ax) * from), (int)Math.round(ay + (by - ay) * from),
                    (int)Math.round(ax + (bx - ax) * to), (int)Math.round(ay + (by - ay) * to), 1.5f, 0xfff2f3f4));
            phase = (phase + distance) % 14;
        }
    }

    private void drawLayout(GuiGraphics g, CrowdData.Emitter row, int color, boolean selected) {
        List<double[]> points = row.isLine() ? NodeGeometry.path(row) : NodeGeometry.polygon(row);
        if (points == null || points.isEmpty()) {
            if (row.isLine() || selected) return;
            points = NodeGeometry.controls(row);
        }
        if (NodeGeometry.openBoundary(row)) {
            openBoundary(g, points);
            return;
        }
        int n = points.size();
        boolean isJurisdiction = JurisdictionZones.isJurisdiction(row);
        boolean closeArea = !row.isLine() && !NodeGeometry.openBoundary(row) && n >= 3;
        float thickness = row.isLine() ? (float)Math.max(1, (row.width * zoom)) : 1;
        for (int i = 1; i < n + (closeArea ? 1 : 0); i++) {
            double[] a = points.get(i - 1), b = points.get(i % n);
            var range = isJurisdiction ? LayoutSegments.below(a, b, Double.POSITIVE_INFINITY)
                    : LayoutSegments.below(a, b, layoutCeiling());
            if (range == null) continue;
            int x1 = sx(lerp(a[0], b[0], range.start())), z1 = sy(lerp(a[2], b[2], range.start()));
            int x2 = sx(lerp(a[0], b[0], range.end())), z2 = sy(lerp(a[2], b[2], range.end()));
            if (isJurisdiction) {
                line(g, x1, z1, x2, z2, 1f, 0xd0000000 | JurisdictionZones.color(row));
                continue;
            }
            if (row.isLine() && thickness > 2) line(g, x1, z1, x2, z2, thickness, color & 0x00ffffff | 0x42000000);
            line(g, x1, z1, x2, z2, selected ? 4 : 3, 0xb02a3542);
            line(g, x1, z1, x2, z2, selected ? 2 : 1, color);
        }
    }

    private static double lerp(double a, double b, double fraction) { return a + (b - a) * fraction; }

    private void drawDevice(GuiGraphics g, CrowdData.Emitter row) {
        if (!hasExposedPoint(row)) return;
        int color = row.id.equals(diffuserId) ? SELECTED : DEVICE;
        double radius = row.diffuserRadius * zoom;
        int x = sx(row.a[0]), y = sy(row.a[2]);
        int previousX = (int)Math.round(x + radius), previousY = y;
        for (int i = 1; i <= 40; i++) {
            double angle = i * Math.PI * 2 / 40;
            int endX = (int)Math.round(x + Math.cos(angle) * radius), endY = (int)Math.round(y + Math.sin(angle) * radius);
            line(g, previousX, previousY, endX, endY, 1, color);
            previousX = endX;
            previousY = endY;
        }
        marker(g, row.a, color, 3);
    }

    private void marker(GuiGraphics g, double[] point, int color, int radius) {
        int x = sx(point[0]), y = sy(point[2]);
        g.fill(x - radius, y - radius, x + radius + 1, y + radius + 1, 0xff20252c);
        g.fill(x - radius + 1, y - radius + 1, x + radius, y + radius, color);
    }

    private void drawPoints(GuiGraphics g, int mx, int my) {
        if (!LayoutFilter.shows(LayoutFilter.Kind.POINT)) return;
        var hovered = overMap(mx, my) ? pointAt(mx, my) : null;
        for (var point : CrowdData.EMITTERS) {
            if (!InfoPoints.isPoint(point) || !visible(point) || !hasExposedPoint(point)) continue;
            int x = sx(point.a[0]), y = sy(point.a[2]);
            if (x < mapX - 6 || x >= mapX + mapW + 6 || y < mapY - 6 || y >= mapY + mapH + 6) continue;
            boolean reachable = PointCoverage.reachable(point);
            int color = 0xff000000 | (reachable ? InfoPoints.type(point).color : InfoPoints.UNREACHABLE_COLOR);
            int edge = boxSelection.contains(point.id) ? SELECTED : point == hovered ? 0xfff9f9ff : color;
            g.fill(x - 2, y - 4, x + 3, y + 5, 0xff1b232b);
            g.fill(x - 4, y - 2, x + 5, y + 3, 0xff1b232b);
            g.fill(x - 2, y - 3, x + 3, y + 4, edge);
            g.fill(x - 3, y - 2, x + 4, y + 3, edge);
            g.fill(x - 1, y - 1, x + 2, y + 2, color);
        }
        if (hovered == null) return;
        boolean reachable = PointCoverage.reachable(hovered);
        boolean armedSpawn = PointCoverage.armedSpawnDistrict(hovered) != null;
        boolean freeSpawn = !armedSpawn && PointCoverage.freeSpawnDistrict(hovered) != null;
        String type = tr("point." + InfoPoints.type(hovered).key());
        String text = fit(armedSpawn ? tr("point.district_armed_badge")
                : freeSpawn ? tr("point.free_spawn_label", type)
                : reachable ? type : tr("point.unreachable_label", type), mapW - 10);
        int w = font.width(text);
        int x = Compat1201.clamp(sx(hovered.a[0]) + 9, mapX + 3, Math.max(mapX + 3, mapX + mapW - w - 7));
        int y = Compat1201.clamp(sy(hovered.a[2]) - 6, mapY + 3, Math.max(mapY + 3, mapY + mapH - 16));
        g.fill(x - 3, y - 2, x + w + 3, y + 11, 0xf21a222b);
        g.drawString(font, text, x, y, reachable ? 0xfff9f9ff : 0xff000000 | InfoPoints.UNREACHABLE_COLOR, false);
    }

    private CrowdData.Emitter pointAt(double mx, double my) {
        if (!LayoutFilter.shows(LayoutFilter.Kind.POINT)) return null;
        CrowdData.Emitter best = null;
        double distance = POINT_PICK_PIXELS * POINT_PICK_PIXELS;
        for (var point : CrowdData.EMITTERS) {
            if (!InfoPoints.isPoint(point) || !visible(point) || !hasExposedPoint(point)) continue;
            double dx = sx(point.a[0]) - mx, dy = sy(point.a[2]) - my;
            double squared = dx * dx + dy * dy;
            if (squared > distance || squared == distance && best != null && best.a[1] >= point.a[1]) continue;
            distance = squared;
            best = point;
        }
        return best;
    }

    private void nodeRing(GuiGraphics g, double[] point) {
        int x = sx(point[0]), y = sy(point[2]);
        double radius = 9 + 1.5 * Math.sin(PlannerDashes.phase((Math.PI * 2.0), 5));
        int prevX = x + (int)Math.round(radius), prevY = y;
        for (int i = 1; i <= 24; i++) {
            double angle = (Math.PI * 2.0) * i / 24;
            int nextX = x + (int)Math.round(radius * Math.cos(angle));
            int nextY = y + (int)Math.round(radius * Math.sin(angle));
            line(g, prevX, prevY, nextX, nextY, 1, 0xfffafafa);
            prevX = nextX;
            prevY = nextY;
        }
    }

    private void line(GuiGraphics g, int x0, int y0, int x1, int y1, float thickness, int color) {
        if (Math.max(x0, x1) + thickness < mapX || Math.min(x0, x1) - thickness > mapX + mapW
                || Math.max(y0, y1) + thickness < mapY || Math.min(y0, y1) - thickness > mapY + mapH) return;
        double length = Math.hypot(x1 - x0, y1 - y0);
        if (length < 1) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x0, y0, 0);
        pose.mulPose(Axis.ZP.rotation((float)Math.atan2(y1 - y0, x1 - x0)));
        pose.translate(0, -thickness * .5f, 0);
        g.fill(0, 0, (int)Math.ceil(length), Math.max(1, (int)Math.ceil(thickness)), color);
        pose.popPose();
    }

    private double worldX(double x) { return centerX + (x - mapX - mapW / 2d) / zoom; }
    private double worldZ(double y) { return centerZ + (y - mapY - mapH / 2d) / zoom; }
    private int sx(double x) { return (int)Math.round(mapX + mapW / 2d + (x - centerX) * zoom); }
    private int sy(double z) { return (int)Math.round(mapY + mapH / 2d + (z - centerZ) * zoom); }
    private boolean overMap(double x, double y) { return x >= mapX && x < mapX + mapW && y >= mapY && y < mapY + mapH; }

    private static int layoutColor(CrowdData.Emitter row) {
        return row.branchAt != null ? 0xff7edac6 : row.isLine() ? PATH : AREA;
    }

    @Override public boolean mouseScrolled(double x, double y, double vertical) {
        if (vertical != 0 && sliceSlider.isMouseOver(x, y)) {
            changeCeiling(ceiling + (vertical > 0 ? 1 : -1));
            return true;
        }
        if (scrollSidebar(x, y, vertical)) return true;
        if (!overMap(x, y) || vertical == 0) return super.mouseScrolled(x, y, vertical);
        double anchorX = worldX(x), anchorZ = worldZ(y);
        zoom = Compat1201.clamp(zoom * Math.pow(1.25, vertical), MIN_ZOOM, MAX_ZOOM);
        centerX = Compat1201.clamp(centerX + anchorX - worldX(x), -WORLD_LIMIT, WORLD_LIMIT);
        centerZ = Compat1201.clamp(centerZ + anchorZ - worldZ(y), -WORLD_LIMIT, WORLD_LIMIT);
        return true;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        branchKeyArmed = false;
        if (super.mouseClicked(x, y, button)) return true;
        if (!overMap(x, y)) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            panning = true;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (drawing()) finishDrawing();
            else if (nodeAction != NodeAction.NONE) setNodeAction(NodeAction.NONE);
            else if (draft != null && draft.original != null) toggleInsert();
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        if (selectionPress || dragNode >= 0 || gestureChanged) return true;
        if (drawing()) {
            place(worldX(x), worldZ(y));
            return true;
        }
        if (!insert && nodeAction == NodeAction.NONE) {
            var point = pointAt(x, y);
            if (point != null) {
                selectionPress = true;
                boxX = pressX = x;
                boxY = pressY = y;
                notice = "";
                return true;
            }
        }
        NodeHit node = insert ? null : nodeAt(x, y);
        if (node != null) {
            boxSelection.clear();
            clickNode(node, x, y);
        } else if (nodeAction != NodeAction.NONE) notice = tr("planner.pick_target");
        else {
            selectionPress = true;
            boxX = pressX = x;
            boxY = pressY = y;
            notice = "";
        }
        return true;
    }

    private void clickNode(NodeHit node, double x, double y) {
        boolean same = draft != null && draft.id.equals(node.id);
        PlannerLayout target = same ? draft : new PlannerLayout(row(node.id));
        if (draft != null && selectedNode >= 0 && nodeAction != NodeAction.MERGE
                && PathBranches.pair(draft, selectedNode, target, node.index)) {
            var joined = PathBranches.join(new PlannerLayout(row(draft.id)), selectedNode, target, node.index);
            if (joined == null || !persist(joined.parent(), List.of(joined.child()), List.of())) {
                notice = tr("planner.branch_invalid");
            } else {
                selectedNode = dragNode = -1;
                notice = tr("planner.branch_joined");
                refreshPreview();
            }
        } else if (draft != null && selectedNode >= 0 && nodeAction != NodeAction.NONE) {
            link(target, node.index, nodeAction == NodeAction.MERGE);
        } else if (draft != null && selectedNode >= 0 && (!same || selectedNode != node.index)
                && draft.endpoint(selectedNode) && target.endpoint(node.index) && draft.path == target.path) {
            link(target, node.index, false);
        } else {
            Runnable select = () -> {
                if (!same) {
                    draft = target;
                    resetSelection();
                }
                selectedNode = dragNode = node.index;
                resetSidebarScroll();
                pressX = x;
                pressY = y;
                notice = "";
                updateControls();
            };
            if (same) select.run();
            else {
                commitGesture();
                select.run();
            }
        }
    }

    private void setNodeAction(NodeAction next) {
        nodeAction = nodeAction == next ? NodeAction.NONE : next;
        insert = false;
        notice = "";
        updateControls();
    }

    private void link(PlannerLayout target, int end, boolean merge) {
        if (!ClientCrowdStore.planningReady() || draft == null || selectedNode < 0) return;
        int start = selectedNode;
        PlannerLayout first = draft;
        boolean same = first.id.equals(target.id);
        if (same && start == end) {
            setNodeAction(NodeAction.NONE);
            return;
        }
        if (!same && !target.canApplyTo(row(target.id))) {
            notice = tr("planner.conflict");
            return;
        }
        if (first.endpoint(start) && target.endpoint(end) && first.path == target.path) {
            if (first.branchAt != null || target.branchAt != null) {
                notice = tr("planner.branch_detach_first");
                return;
            }
            PlannerTopology.Chain original = PlannerTopology.arc(first, 0, first.nodes.size(), false);
            if (same) {
                if (merge) first.remove(start);
                first.closed = true;
                if (!persist(first, List.of(), List.of())) original.apply(first, false);
            } else {
                if (merge) first.nodes.set(start, target.nodes.get(end).clone());
                PlannerTopology.join(first, start, target, end).apply(first, false);
                if (!persist(first, List.of(), List.of(target))) original.apply(first, false);
            }
            refreshPreview();
            return;
        }
        if (same && !first.path && first.closed && !merge) {
            splitArea(first, start, end);
            return;
        }
        if (merge) {
            PlannerTopology.Chain original = PlannerTopology.arc(first, 0, first.nodes.size(), false);
            boolean adjacent = same && (Math.abs(start - end) == 1 ||
                    first.closed && Math.abs(start - end) == first.nodes.size() - 1);
            if (adjacent) first.remove(start);
            else first.nodes.set(start, target.nodes.get(end).clone());
            if (!persist(first, List.of(), List.of())) original.apply(first, first.closed);
            refreshPreview();
            return;
        }
        double[] a = first.nodes.get(start), b = target.nodes.get(end);
        if (PlannerTopology.same(a, b) || same && (Math.abs(start - end) == 1 ||
                first.closed && Math.abs(start - end) == first.nodes.size() - 1)) {
            notice = tr("planner.already_linked");
            return;
        }
        var connector = new PlannerLayout(dimension, true);
        connector.add(0, a.clone());
        connector.add(1, b.clone());
        persist(first, List.of(connector), List.of());
    }

    private void splitArea(PlannerLayout area, int start, int end) {
        int count = area.nodes.size(), length = Math.floorMod(end - start, count) + 1;
        if (length < 3 || count - length + 2 < 3) {
            notice = tr("planner.already_linked");
            return;
        }
        double[] a = area.nodes.get(start), b = area.nodes.get(end);
        for (int i = 0; i < count; i++) {
            int next = (i + 1) % count;
            if (i == start || i == end || next == start || next == end) continue;
            if (PlannerTopology.intersects(a, b, area.nodes.get(i), area.nodes.get(next))) {
                notice = tr("planner.invalid");
                return;
            }
        }
        if (!CrowdBounds.point(area.nodes, (a[0] + b[0]) * .5, (a[2] + b[2]) * .5)) {
            notice = tr("planner.invalid");
            return;
        }
        var original = PlannerTopology.arc(area, 0, count, false);
        var second = new PlannerLayout(dimension, false);
        PlannerTopology.arc(area, end, count - length + 2, false).apply(second, true);
        PlannerTopology.arc(area, start, length, false).apply(area, true);
        if (!persist(area, List.of(second), List.of())) original.apply(area, true);
        refreshPreview();
    }

    private void disconnect() {
        if (draft == null || draft.original == null || selectedNode < 0 || !ClientCrowdStore.planningReady()) return;
        if (detachBranch(new PlannerLayout(draft.original))) return;
        var first = draft;
        int index = selectedNode, count = first.nodes.size();
        if (first.closed) {
            PlannerTopology.arc(first, (index + 1) % count, count, false).apply(first, false);
            selectedNode = count - 1;
            gestureChanged = true;
        } else if (first.endpoint(index)) {
            if (count <= 2) {
                notice = tr("planner.cut_short");
                return;
            }
            first.remove(index);
            selectedNode = Math.min(index, first.nodes.size() - 1);
            gestureChanged = true;
        } else {
            var original = PlannerTopology.arc(first, 0, count, false);
            var second = new PlannerLayout(dimension, first.path);
            PlannerTopology.arc(first, index, count - index, false).apply(second, false);
            second.junctions.remove(0);
            PlannerTopology.arc(first, 0, index + 1, false).apply(first, false);
            if (persist(first, List.of(second), List.of())) selectedNode = -1;
            else original.apply(first, false);
        }
        nodeAction = NodeAction.NONE;
        refreshPreview();
    }

    private record NodeHit(String id, int index) {}

    private NodeHit nodeAt(double x, double y) {
        NodeHit found = null;
        double best = NODE_PICK_PIXELS * NODE_PICK_PIXELS;
        double highest = Double.NEGATIVE_INFINITY;
        if (draft == null) return null;
        boolean connecting = nodeAction != NodeAction.NONE;
        boolean endpoint = selectedNode >= 0 && draft.endpoint(selectedNode);
        boolean parent = PathBranches.junction(draft, selectedNode);
        for (var row : CrowdData.EMITTERS) {
            if (!visible(row) || DiffuserData.isDiffuser(row) || SoundDeviceData.isSoundDevice(row)
                    || InfoPoints.isPoint(row) || JurisdictionZones.isJurisdiction(row)) continue;
            boolean selectedLayout = draft.id.equals(row.id);
            if (!selectedLayout && !connecting && (!(endpoint || parent) || draft.path != row.isLine())) continue;
            var controls = selectedLayout ? draft.nodes : NodeGeometry.controls(row);
            boolean open = row.isLine() ? row.path != null && row.path.size() == controls.size() : NodeGeometry.openBoundary(row);
            for (int i = 0; i < controls.size(); i++) {
                if (!selectedLayout && !connecting) {
                    boolean otherEnd = open && (i == 0 || i == controls.size() - 1);
                    if (!(otherEnd && (endpoint || parent) || !otherEnd && endpoint && draft.path)) continue;
                }
                double[] p = controls.get(i);
                if (p[1] > layoutCeiling()) continue;
                double dx = sx(p[0]) - x, dy = sy(p[2]) - y, sq = dx * dx + dy * dy;
                if (sq > best || sq == best && (p[1] < highest
                        || p[1] == highest && (!selectedLayout || found != null && draft.id.equals(found.id)))) continue;
                best = sq;
                highest = p[1];
                found = new NodeHit(row.id, i);
            }
        }
        return found;
    }

    private void deleteSelected() {
        if (!ClientCrowdStore.planningReady() || selectionPress || dragNode >= 0) return;
        if (draft != null && selectedNode >= 0 && draft.original != null) {
            var edited = new PlannerLayout(draft.original);
            if (detachBranch(edited)) return;
            var result = edited.removeNode(selectedNode);
            if (result != PlannerLayout.Removal.REMOVED) notice = edited.removalMessage(result);
            else if (persist(edited, List.of(), List.of())) {
                selectedNode = -1;
                notice = tr("planner.node_deleted");
                updateControls();
            }
            return;
        }
        var ids = boxSelection.isEmpty() && draft != null ? Set.of(draft.id) : boxSelection;
        var expected = new LinkedHashMap<CrowdEdits.Key, JsonObject>();
        int paths = 0, areas = 0, points = 0;
        for (String id : ids) {
            var row = row(id);
            if (row == null || DiffuserData.isDiffuser(row) || SoundDeviceData.isSoundDevice(row)) continue;
            expected.put(CrowdEdits.key(row), CrowdEdits.value(row));
            if (InfoPoints.isPoint(row)) points++;
            else if (row.isLine()) paths++;
            else areas++;
        }
        if (expected.isEmpty()) return;
        String action = points > 0 ? paths + areas == 0 ? tr("planner.delete_points", points)
                : tr("planner.delete_layout_points", paths + areas, points)
                : paths == 0 ? tr("planner.delete_area", areas)
                : areas == 0 ? tr("planner.delete_path", paths)
                : tr("planner.delete_mixed", paths, areas);
        confirmAction(action, () -> {
            if (!ClientCrowdStore.planningReady() || minecraft.level != world) return;
            for (var entry : expected.entrySet()) {
                if (!entry.getValue().equals(CrowdEdits.value(row(entry.getKey().id())))) {
                    notice = tr("planner.conflict");
                    return;
                }
            }
            var reindexChains = new ArrayList<Object[]>();
            for (var row : CrowdData.EMITTERS) {
                if (expected.containsKey(CrowdEdits.key(row)) && InfoPoints.isWaypoint(row)) {
                    String ch = InfoPoints.waypointChain(row);
                    if (ch != null) reindexChains.add(new Object[]{SpawnPoints.chainOwner(row), row.dim, ch});
                }
            }
            CrowdData.EMITTERS.removeIf(row -> expected.containsKey(CrowdEdits.key(row)));
            for (Object[] c : reindexChains) {
                SpawnPoints.reindexChain((CrowdData.Emitter) c[0], (String) c[1], (String) c[2]);
            }
            LayoutHistory.anchor(null);
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
            EditTool.rebindAfterSync();
            ToolSounds.deleted();
            draft = null;
            resetSelection();
            notice = tr("planner.deleted");
        });
    }

    private boolean detachBranch(PlannerLayout edited) {
        int retained = PathBranches.detach(edited, selectedNode, CrowdData.EMITTERS);
        if (retained < 0) return false;
        if (persist(edited, List.of(), List.of())) {
            selectedNode = retained;
            notice = tr("planner.branch_cut");
            updateControls();
        }
        return true;
    }

    private void drawBox(GuiGraphics g) {
        int x0 = (int)Math.min(pressX, boxX), x1 = (int)Math.max(pressX, boxX);
        int y0 = (int)Math.min(pressY, boxY), y1 = (int)Math.max(pressY, boxY);
        g.fill(x0, y0, x1, y1, 0x4290c4db);
        g.renderOutline(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0), 0xffbcdfef);
    }

    private void selectBox(double x, double y) {
        draft = null;
        resetSelection();
        double x1 = worldX(Math.min(pressX, x)), z1 = worldZ(Math.min(pressY, y));
        double x2 = worldX(Math.max(pressX, x)), z2 = worldZ(Math.max(pressY, y));
        double padding = 3 / zoom;
        for (var row : CrowdData.EMITTERS) {
            if (!visible(row) || DiffuserData.isDiffuser(row) || SoundDeviceData.isSoundDevice(row)
                    || JurisdictionZones.isJurisdiction(row)) continue;
            if (InfoPoints.isPoint(row)) {
                var point = row.a;
                if (hasExposedPoint(row) && point[0] >= x1 - padding && point[0] <= x2 + padding
                        && point[2] >= z1 - padding && point[2] <= z2 + padding) boxSelection.add(row.id);
            } else if (withinBox(row, x1, z1, x2, z2)) boxSelection.add(row.id);
        }
        updateControls();
    }

    private boolean withinBox(CrowdData.Emitter row, double x1, double z1, double x2, double z2) {
        boolean fill = !row.isLine() && !NodeGeometry.openBoundary(row);
        var points = LayoutSegments.contour(row);
        if (points.isEmpty()) return false;
        if (fill && fullyExposed(points) && CrowdBounds.inside(row, x1, z1, 0)) return true;
        if (row.isLine()) {
            double radius = row.width * .5;
            x1 -= radius; x2 += radius; z1 -= radius; z2 += radius;
        }
        double cut = layoutCeiling();
        for (double[] p : points) if (p[1] <= cut && p[0] >= x1 && p[0] <= x2 && p[2] >= z1 && p[2] <= z2) return true;
        for (int i = 0; i < points.size() - (fill ? 0 : 1); i++) {
            double[] a = points.get(i), b = points.get((i + 1) % points.size());
            var horizontal = PlannerDashes.clip(a[0], a[2], b[0], b[2], x1, z1, x2, z2);
            if (PlannerDashes.clipHeight(horizontal, a[1], b[1], Double.NEGATIVE_INFINITY, cut) != null) return true;
        }
        return false;
    }

    private void place(double wx, double wz) {
        if (draft == null || !ClientCrowdStore.planningReady()) return;
        if (draft.branchAt == null && draft.nodes.size() >= 3) {
            double[] first = Compat1201.first(draft.nodes);
            if (Math.hypot(first[0] - wx, first[2] - wz) < Compat1201.clamp(5 / zoom, .55, 2)) {
                draft.closed = true;
                gestureChanged = true;
                finishAfterRelease = true;
                refreshPreview();
                return;
            }
        }
        double[] point = terrainPoint(wx, wz);
        if (point == null) return;
        if (draft.nearNode(point, insertionSpacing())) notice = tr("planner.node_spacing");
        else if (!draft.add(draft.nodes.size(), point)) notice = tr("planner.invalid_node");
        else {
            selectedNode = draft.nodes.size() - 1;
            gestureChanged = true;
            refreshPreview();
        }
    }

    private double insertionSpacing() {
        return Compat1201.clamp(NODE_PICK_PIXELS / zoom, PlannerLayout.INSERT_SPACING, 3);
    }

    private boolean onLine(LayoutSegments.Hit edge) {
        double tolerance = Compat1201.clamp(7 / zoom, .25, 2.5);
        return edge != null && edge.distanceSquared() <= tolerance * tolerance;
    }

    private void insertPoint(LayoutSegments.Hit edge) {
        if (!ClientCrowdStore.planningReady()) return;
        double[] point = edge.point();
        if (draft.nearNode(point, insertionSpacing())) {
            notice = tr("planner.node_spacing");
            return;
        }
        int index = edge.edge() + 1;
        if (draft.add(index, point)) {
            selectedNode = index;
            insert = false;
            gestureChanged = true;
            refreshPreview();
        } else notice = tr("planner.invalid_node");
    }

    private CrowdData.Emitter groupAt(double x, double z) {
        CrowdData.Emitter chosen = null, container = null;
        double best = Double.POSITIVE_INFINITY, highest = Double.NEGATIVE_INFINITY, containerHeight = Double.NEGATIVE_INFINITY;
        double containerArea = Double.POSITIVE_INFINITY;
        double margin = Math.min(24, 8 / zoom);
        for (var row : CrowdData.EMITTERS) {
            if (!visible(row) || InfoPoints.isPoint(row) || SoundDeviceData.isSoundDevice(row)
                    || JurisdictionZones.isJurisdiction(row)) continue;
            double distance, height, limit = margin;
            if (DiffuserData.isDiffuser(row)) {
                if (!hasExposedPoint(row)) continue;
                double d = Math.hypot(x - row.a[0], z - row.a[2]);
                distance = Math.min(d * .65, Math.abs(d - row.diffuserRadius));
                height = row.a[1];
            } else {
                var edge = LayoutSegments.nearest(row, x, z, layoutCeiling());
                if (edge == null) continue;
                distance = Math.sqrt(edge.distanceSquared());
                height = edge.y();
                if (row.isLine()) limit += Math.max(.5, row.width) / 2;
                else if (distance > limit
                        && !NodeGeometry.openBoundary(row) && fullyExposed(LayoutSegments.contour(row)) && CrowdBounds.inside(row, x, z, 0)) {
                    double area = ToolAim.footprintArea(row);
                    if (height > containerHeight + 0.35
                            || Math.abs(height - containerHeight) <= 0.35 && area <= containerArea) {
                        container = row;
                        containerHeight = height;
                        containerArea = area;
                    }
                }
            }
            // Overlapping strips/areas: prefer smaller inner footprint at matching height, else closest centerline.
            if (distance > limit || distance > best) continue;
            if (distance == best && chosen != null) {
                if (height < highest - 0.35) continue;
                if (Math.abs(height - highest) <= 0.35 && ToolAim.footprintArea(row) > ToolAim.footprintArea(chosen)) continue;
            }
            best = distance;
            highest = height;
            chosen = row;
        }
        return chosen == null ? container : chosen;
    }

    private void pick(double x, double z) {
        if (insert && draft != null && draft.original != null) {
            var edge = LayoutSegments.nearest(preview, x, z, layoutCeiling());
            if (onLine(edge)) insertPoint(edge);
            else notice = tr("planner.insert_tip");
            return;
        }
        var target = groupAt(x, z);
        if (draft != null && target != null && draft.id.equals(target.id)) {
            selectedNode = -1;
            inspector.layoutPage();
            return;
        }
        commitGesture();
        draft = target == null || DiffuserData.isDiffuser(target) ? null : new PlannerLayout(target);
        resetSelection();
        if (target == null) return;
        if (DiffuserData.isDiffuser(target)) diffuserId = target.id;
        inspector.layoutPage();
    }

    private double[] terrainPoint(double wx, double wz) {
        if (SablePlots.reserved(world, wx, wz)) {
            notice = tr("notice.sable_devices_only");
            return null;
        }
        int x = (int)Math.floor(wx), z = (int)Math.floor(wz);
        if (Math.abs(x) >= WORLD_LIMIT || Math.abs(z) >= WORLD_LIMIT || !world.getWorldBorder().isWithinBounds(new BlockPos(x, ceiling, z))) {
            notice = tr("planner.outside");
            return null;
        }
        var surface = terrain.sample(x, z, ceiling);
        if (surface == null) {
            notice = tr(ceiling == topY() ? "planner.unknown" : "planner.cut_unknown");
            return null;
        }
        notice = "";
        return new double[]{x + .5, surface.y(), z + .5};
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && panning) {
            centerX = Compat1201.clamp(centerX - dx / zoom, -WORLD_LIMIT, WORLD_LIMIT);
            centerZ = Compat1201.clamp(centerZ - dy / zoom, -WORLD_LIMIT, WORLD_LIMIT);
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && selectionPress) {
            boxing |= Math.hypot(x - pressX, y - pressY) >= BOX_DRAG_PIXELS;
            boxX = Compat1201.clamp(x, mapX, mapX + mapW);
            boxY = Compat1201.clamp(y, mapY, mapY + mapH);
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && dragNode >= 0 && draft != null) {
            if (overMap(x, y) && Math.hypot(x - pressX, y - pressY) >= 2 && ClientCrowdStore.planningReady()) {
                double[] point = terrainPoint(worldX(x), worldZ(y));
                if (point != null && draft.move(dragNode, point)) {
                    gestureChanged = true;
                    refreshPreview();
                }
            }
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && panning) {
            panning = false;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && selectionPress) {
            selectionPress = false;
            if (boxing) selectBox(Compat1201.clamp(x, mapX, mapX + mapW), Compat1201.clamp(y, mapY, mapY + mapH));
            else if (overMap(x, y)) {
                boxSelection.clear();
                var point = !insert && nodeAction == NodeAction.NONE ? pointAt(x, y) : null;
                if (point == null) pick(worldX(x), worldZ(y));
                commitGesture();
                if (point != null) minecraft.setScreen(new InfoPointScreen(CrowdEdits.key(point), this));
            }
            boxing = false;
            return true;
        }
        boolean drag = button == GLFW.GLFW_MOUSE_BUTTON_LEFT && dragNode >= 0;
        if (drag) dragNode = -1;
        boolean handled = super.mouseReleased(x, y, button);
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && gestureChanged) {
            commitGesture();
            return true;
        }
        return handled || drag;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        boolean typing = getFocused() instanceof UiValue value && value.editing();
        if (key == GLFW.GLFW_KEY_LEFT_CONTROL || key == GLFW.GLFW_KEY_RIGHT_CONTROL) {
            branchKeyArmed = !typing && mode == Mode.SELECT && draft != null && PathBranches.junction(draft, selectedNode);
        } else branchKeyArmed = false;
        if (!typing && PathContinuation.shortcut(key, modifiers)) {
            history(key == GLFW.GLFW_KEY_Y);
            return true;
        }
        if (!typing && mode == Mode.SELECT
                && ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 || Screen.hasControlDown())) {
            if (key == GLFW.GLFW_KEY_C && CopyTool.copySettings(selectedGroup())) {
                notice = CopyTool.stateText();
                return true;
            }
            if (key == GLFW.GLFW_KEY_V && ClientCrowdStore.planningReady() && CopyTool.pasteSettings(selectedGroup())) {
                refreshPreview();
                notice = CopyTool.stateText();
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_DELETE && !typing
                && (mode == Mode.SELECT || draft != null || !boxSelection.isEmpty())) {
            if (!deleteHeld) {
                deleteHeld = true;
                deleteSelected();
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE && drawing() && !typing) {
            history(false);
            return true;
        }
        boolean handled = super.keyPressed(key, scan, modifiers);
        if (gestureChanged) commitGesture();
        return handled;
    }

    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_DELETE) deleteHeld = false;
        if ((key == GLFW.GLFW_KEY_LEFT_CONTROL || key == GLFW.GLFW_KEY_RIGHT_CONTROL) && branchKeyArmed) {
            branchKeyArmed = false;
            startBranch();
            return true;
        }
        return super.keyReleased(key, scan, modifiers);
    }

    private void startBranch() {
        if (mode != Mode.SELECT || draft == null || draft.original == null
                || !PathBranches.junction(draft, selectedNode) || !ClientCrowdStore.planningReady()) return;
        var parent = row(draft.id);
        if (!draft.canApplyTo(parent)) {
            notice = tr("planner.conflict");
            return;
        }
        pendingBranchParent = new PlannerLayout(parent);
        var branch = new PlannerLayout(dimension, true);
        branch.branchAt = PathBranches.mark(pendingBranchParent, selectedNode);
        branch.add(0, draft.nodes.get(selectedNode).clone());
        LayoutHistory.anchor(null);
        mode = Mode.PATH;
        draft = branch;
        resetSelection();
        notice = tr("planner.branch_draw");
    }

    @Override public void onClose() {
        commitGesture();
        LayoutHistory.anchor(null);
        minecraft.setScreen(parent);
    }

    @Override public void removed() {
        commitGesture();
        terrain.close();
        dragNode = -1;
        panning = selectionPress = boxing = deleteHeld = false;
        super.removed();
    }
}
