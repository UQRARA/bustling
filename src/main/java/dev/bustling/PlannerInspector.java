package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.gui.GuiGraphics;

final class PlannerInspector {
    private record Field(String label, UiValue value, int y, boolean stripOnly) {}
    private static final int FIRST_ROW = 20;

    private final MapPlannerScreen screen;
    private final List<Field> fields = new ArrayList<>();
    private final int x, y, width;
    private final UiButton geometry, objects, appearance, entities, ground, previous, next, device, invertedBtn;
    private final UiValue weight;
    private boolean objectPage;
    private int modelIndex;

    PlannerInspector(MapPlannerScreen screen, int x, int y, int width) {
        this.screen = screen;
        this.x = x;
        this.y = y;
        this.width = width;
        int half = (width - 4) / 2;
        geometry = screen.button(x, y, half, tr("planner.layout_tab"), UiIcons.MODE_AREA, () -> page(false))
                .tip(tr("common.region_editor"));
        objects = screen.button(x + half + 4, y, width - half - 4, tr("planner.objects_tab"), UiIcons.MODE_WALK, () -> page(true))
                .tip(tr("common.editor"));
        int row = y + 55;
        device = screen.button(x, y + FIRST_ROW, width, tr("common.device"), UiIcons.DIFFUSER, screen::openDeviceSettings);
        invertedBtn = screen.toggleButton(x, y + 166, width, tr("common.area_inverted"), UiIcons.MODE_AREA, this::toggleInverted)
                .tip(tr("tool.inverted_tip"));
        appearance = screen.button(x, y + FIRST_ROW, width, tr("edit.white"), UiIcons.APPEARANCE_SKIN, this::toggleAppearance);
        entities = screen.button(x, y + 62, width, tr("planner.entity_settings"), UiIcons.MODE_WALK, screen::openObjectSettings);
        ground = screen.button(x, y + 42, width, tr("edit.include"), UiIcons.GROUND,
                () -> screen.updateGroup(e -> e.groundMode ^= 1));
        previous = screen.button(x, y + 81, 19, "", UiIcons.NAV_LEFT, () -> changeModel(-1));
        next = screen.button(x + width - 19, y + 81, 19, "", UiIcons.NAV_RIGHT, () -> changeModel(1));
        weight = new UiValue(x + width / 2, y + 100, width - width / 2, 15, 0, 100, 1,
                () -> {
                    var model = model();
                    return model == null ? 0 : model.weight * 100;
                }, this::setWeight, 0, true).tip(tr("edit.object_weight"));
        screen.addOption(weight);
        add("common.density", "planner.density_tip", row, 0, 200, 1, 0, false, e -> e.density, (e,v) -> e.density = (int)v);
        add("tool.width", "tool.width_tip", row + 18, 1, 20, .5, 1, true, e -> e.width, (e,v) -> e.width = v);
        add("tool.speed_min", "tool.speed_min_tip", row + 36, CrowdSpeed.MIN, CrowdSpeed.MAX, .05, 2, false,
                CrowdSpeed::lower, CrowdSpeed::setLower);
        add("tool.speed_max", "tool.speed_max_tip", row + 54, CrowdSpeed.MIN, CrowdSpeed.MAX, .05, 2, false,
                CrowdSpeed::upper, CrowdSpeed::setUpper);
        add("tool.spacing", "tool.spacing_tip", row + 72, .2, 5, .1, 1, false, e -> e.spacing, (e,v) -> e.spacing = v);
        add("common.step", "common.step_tip", row + 90, 0, 2, .25, 2, false, e -> e.stepHeight, (e,v) -> e.stepHeight = v);
    }

    private void add(String label, String tip, int y, double min, double max, double step, int decimals,
                     boolean stripOnly, ToDoubleFunction<CrowdData.Emitter> get, ObjDoubleConsumer<CrowdData.Emitter> set) {
        int width = this.width / 2;
        var value = new UiValue(x + this.width - width, y, width, 16, min, max, step, () -> {
            var row = screen.selectedGroup();
            return row == null ? min : get.applyAsDouble(row);
        }, number -> screen.updateGroup(e -> set.accept(e, number)), decimals, true).tip(tr(tip));
        screen.addOption(value);
        fields.add(new Field(label, value, y, stripOnly));
    }

    private void page(boolean objects) {
        screen.cancelFocusedValue();
        screen.resetSidebarScroll();
        objectPage = objects;
        screen.updateControls();
    }

    boolean objectPage() { return objectPage; }

    void layoutPage() { page(false); }

    private void toggleInverted() {
        var row = screen.selectedGroup();
        if (row == null || !ClientCrowdStore.planningReady() || row.isLine() || NodeGeometry.openBoundary(row)) return;
        boolean next = !NodeGeometry.inverted(row);
        screen.updateGroup(target -> AreaPlacement.setInverted(target, next));
        if (next) objectPage = false;
        ToolSounds.invertedMode(next);
        ToolHud.notify(tr(next ? "notice.inverted_on" : "notice.inverted_off"));
        screen.updateControls();
    }

    private void toggleAppearance() {
        var row = screen.selectedGroup();
        if (row != null && ClientCrowdStore.planningReady()) {
            AppearanceModes.set(row, AppearanceModes.isWhite(row) ? "entity" : "white");
        }
    }

    private List<CrowdData.Emitter.MobWeight> models() {
        var row = screen.selectedGroup();
        return row == null || AppearanceModes.isWhite(row) ? List.of() : AppearanceModes.rows(row);
    }

    private CrowdData.Emitter.MobWeight model() {
        var values = models();
        return values.isEmpty() ? null : values.get(ForgeJdk.clamp(modelIndex, 0, values.size() - 1));
    }

    private void setWeight(double value) {
        var selected = model();
        var row = screen.selectedGroup();
        if (selected == null || row == null || row.mobs == null || !row.mobs.contains(selected)
                || !ClientCrowdStore.planningReady()) return;
        ObjectEntries.setMobWeightByKey(row, ObjectEntries.key(selected), value / 100);
    }

    private void changeModel(int direction) {
        int size = models().size();
        if (size > 0) modelIndex = Math.floorMod(modelIndex + direction, size);
    }

    void sync(boolean node) {
        var row = screen.selectedGroup();
        boolean inverted = row != null && !node && NodeGeometry.inverted(row);
        boolean canInvert = row != null && !node && !row.isLine() && !DiffuserData.isDiffuser(row) && !NodeGeometry.openBoundary(row);
        boolean layoutSelected = row != null && !node && !DiffuserData.isDiffuser(row) && !inverted;
        boolean groupSelected = row != null && !node && !inverted;
        boolean objectControls = groupSelected && objectPage;
        boolean ready = ClientCrowdStore.planningReady();
        geometry.visible = objects.visible = groupSelected;
        geometry.setSelected(!objectPage);
        objects.setSelected(objectPage);
        screen.placeSidebarWidget(device, y + FIRST_ROW, groupSelected && !objectPage && DiffuserData.isDiffuser(row));
        screen.placeSidebarWidget(invertedBtn, inverted ? y + FIRST_ROW : y + 166, canInvert && (inverted || !objectPage));
        invertedBtn.setSelected(inverted);
        invertedBtn.active = ready;
        screen.placeSidebarWidget(appearance, y + FIRST_ROW, objectControls);
        screen.placeSidebarWidget(ground, y + 42, objectControls);
        screen.placeSidebarWidget(entities, y + 62, objectControls);
        if (objectControls) {
            appearance.setLabel(tr(AppearanceModes.isWhite(row) ? "edit.white" : "edit.entities"));
            ground.setLabel(tr(row.groundMode == 1 ? "edit.exclude" : "edit.include"));
        }
        appearance.active = entities.active = ground.active = device.active = ready;
        var options = objectControls ? models() : List.<CrowdData.Emitter.MobWeight>of();
        var model = options.isEmpty() ? null : options.get(ForgeJdk.clamp(modelIndex, 0, options.size() - 1));
        screen.placeSidebarWidget(previous, y + 81, model != null);
        screen.placeSidebarWidget(next, y + 81, model != null);
        screen.placeSidebarWidget(weight, y + 100, model != null);
        previous.active = next.active = options.size() > 1;
        weight.lock(!previous.active || row.mobs == null || !row.mobs.contains(model) || !ready, tr("edit.object_weight"));
        for (Field field : fields) {
            screen.placeSidebarWidget(field.value, field.y, layoutSelected && !objectPage && (!field.stripOnly || row.isLine()));
            field.value.lock(!field.value.visible || !ready, tr("planner.syncing"));
        }
    }

    void draw(GuiGraphics g) {
        var row = screen.selectedGroup();
        if (row != null && NodeGeometry.inverted(row) && !geometry.visible) {
            int hintY = invertedBtn.visible ? invertedBtn.getY() + 23 : y + 6;
            UiKit.text(g, screen.fit(tr("edit.inverted_locked"), width), x, hintY, UiTheme.muted);
            return;
        }
        if (previous.visible || weight.visible) {
            var model = model();
            if (model != null) {
                String name = model.name == null || model.name.isBlank() ? MobLibrary.displayNameOf(model.id) : model.name;
                if (previous.visible) UiKit.text(g, screen.fit(name, width - 44), x + 22, previous.getY() + 5, UiTheme.text);
                if (weight.visible) UiKit.text(g, screen.fit(tr("planner.weight"), width / 2 - 3), x, weight.getY() + 4, UiTheme.text);
            }
        }
        for (Field field : fields) {
            if (field.value.visible) UiKit.text(g, screen.fit(tr(field.label), width / 2 - 3),
                    x, field.value.getY() + 4, UiTheme.text);
        }
    }
}
