package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.gui.GuiGraphics;

final class PlannerInspector {
    private record Field(String label, UiValue value, boolean stripOnly) {}

    private final MapPlannerScreen screen;
    private final List<Field> fields = new ArrayList<>();
    private final int x, width;
    private final UiButton geometry, objects, appearance, entities, ground, previous, next;
    private final UiValue weight;
    private boolean objectPage;
    private int modelIndex;

    PlannerInspector(MapPlannerScreen screen, int x, int y, int width, int actionY) {
        this.screen = screen;
        this.x = x;
        this.width = width;
        int half = (width - 4) / 2;
        geometry = screen.button(x, y, half, tr("planner.layout_tab"), UiIcons.MODE_AREA, () -> page(false))
                .tip(tr("common.region_editor"));
        objects = screen.button(x + half + 4, y, width - half - 4, tr("planner.objects_tab"), UiIcons.MODE_WALK, () -> page(true))
                .tip(tr("common.editor"));
        int row = y + 55;
        appearance = screen.button(x, y + 22, width, tr("edit.white"), UiIcons.APPEARANCE_SKIN, this::toggleAppearance);
        entities = screen.button(x, y + (y + 79 <= actionY ? 62 : 42), width, tr("planner.entity_settings"), UiIcons.MODE_WALK, screen::openObjectSettings);
        ground = y + 79 <= actionY ? screen.button(x, y + 42, width, tr("edit.include"), UiIcons.GROUND,
                () -> screen.updateGroup(e -> e.groundMode ^= 1)) : null;
        if (y + 114 <= actionY) {
            previous = screen.button(x, y + 81, 19, "", UiIcons.NAV_LEFT, () -> changeModel(-1));
            next = screen.button(x + width - 19, y + 81, 19, "", UiIcons.NAV_RIGHT, () -> changeModel(1));
            weight = new UiValue(x + width / 2, y + 100, width - width / 2, 15, 0, 100, 1,
                    () -> {
                        var model = model();
                        return model == null ? 0 : model.weight * 100;
                    }, this::setWeight, 0, true).tip(tr("edit.object_weight"));
            screen.addOption(weight);
        } else {
            previous = next = null;
            weight = null;
        }
        if (row + 16 <= actionY) add("common.density", row, 0, 200, 1, 0, false, e -> e.density, (e,v) -> e.density = (int)v);
        if ((row += 18) + 16 <= actionY) add("tool.width", row, 1, 20, .5, 1, true, e -> e.width, (e,v) -> e.width = v);
        if ((row += 18) + 16 <= actionY) add("tool.speed", row, .1, 6, .1, 1, false, e -> e.speed, (e,v) -> e.speed = v);
        if ((row += 18) + 16 <= actionY) add("tool.spacing", row, .2, 5, .1, 1, false, e -> e.spacing, (e,v) -> e.spacing = v);
        if ((row += 18) + 16 <= actionY) add("common.step", row, 0, 2, .25, 2, false, e -> e.stepHeight, (e,v) -> e.stepHeight = v);
    }

    private void add(String label, int y, double min, double max, double step, int decimals,
                     boolean stripOnly, ToDoubleFunction<CrowdData.Emitter> get, ObjDoubleConsumer<CrowdData.Emitter> set) {
        int width = this.width / 2;
        var value = new UiValue(x + this.width - width, y, width, 16, min, max, step, () -> {
            var row = screen.selectedGroup();
            return row == null ? min : get.applyAsDouble(row);
        }, number -> screen.updateGroup(e -> set.accept(e, number)), decimals, true);
        screen.addOption(value);
        fields.add(new Field(label, value, stripOnly));
    }

    private void page(boolean objects) {
        screen.cancelFocusedValue();
        objectPage = objects;
        screen.updateControls();
    }

    boolean objectPage() { return objectPage; }

    void layoutPage() { page(false); }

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
        return values.isEmpty() ? null : values.get(Math.clamp(modelIndex, 0, values.size() - 1));
    }

    private void setWeight(double value) {
        var selected = model();
        var row = screen.selectedGroup();
        if (selected == null || row == null || row.mobs == null || !row.mobs.contains(selected)
                || !ClientCrowdStore.planningReady()) return;
        EditTool.setMobWeightByKey(row, selected.id + "|" + (selected.nbt == null ? "" : selected.nbt), value / 100);
    }

    private void changeModel(int direction) {
        int size = models().size();
        if (size > 0) modelIndex = Math.floorMod(modelIndex + direction, size);
    }

    void sync(boolean node) {
        var row = screen.selectedGroup();
        boolean layoutSelected = row != null && !node && !DiffuserData.isDiffuser(row);
        boolean groupSelected = row != null && !node;
        geometry.visible = objects.visible = groupSelected;
        geometry.setSelected(!objectPage);
        objects.setSelected(objectPage);
        appearance.visible = entities.visible = groupSelected && objectPage;
        if (appearance.visible) {
            appearance.setLabel(tr(AppearanceModes.isWhite(row) ? "edit.white" : "edit.entities"));
            appearance.active = entities.active = ClientCrowdStore.planningReady();
        }
        if (ground != null) {
            ground.visible = appearance.visible;
            if (ground.visible) ground.setLabel(tr(row.groundMode == 1 ? "edit.exclude" : "edit.include"));
            ground.active = ClientCrowdStore.planningReady();
        }
        if (weight != null) {
            var model = appearance.visible ? model() : null;
            previous.visible = next.visible = weight.visible = model != null;
            boolean multiple = model != null && models().size() > 1;
            previous.active = next.active = multiple;
            weight.lock(!multiple || row.mobs == null || !row.mobs.contains(model)
                    || !ClientCrowdStore.planningReady(), tr("edit.object_weight"));
        }
        for (Field field : fields) {
            field.value.visible = layoutSelected && !objectPage && (!field.stripOnly || row.isLine());
            field.value.lock(!field.value.visible || !ClientCrowdStore.planningReady(), tr("planner.syncing"));
        }
    }

    void draw(GuiGraphics g) {
        if (weight != null && weight.visible) {
            var model = model();
            if (model != null) {
                String name = model.name == null || model.name.isBlank() ? MobLibrary.displayNameOf(model.id) : model.name;
                UiKit.text(g, screen.fit(name, width - 44), x + 22, previous.getY() + 5, UiTheme.text);
                UiKit.text(g, screen.fit(tr("planner.weight"), width / 2 - 3), x, weight.getY() + 4, UiTheme.text);
            }
        }
        for (Field field : fields) {
            if (field.value.visible) UiKit.text(g, screen.fit(tr(field.label), width / 2 - 3),
                    x, field.value.getY() + 4, UiTheme.text);
        }
    }
}
