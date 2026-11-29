package dev.bustling;

import java.util.List;
import java.util.UUID;

final class AreaPlacement {
    private AreaPlacement() {}

    static void commit(List<double[]> draft) {
        if (!CrowdBounds.validPolygon(draft)) {
            ToolHud.notify(Texts.tr("notice.invalid_polygon"));
            return;
        }
        var row = new CrowdData.Emitter("polygon-" + UUID.randomUUID().toString().substring(0, 8), "region");
        row.polygon = draft.stream().map(double[]::clone).toList();
        LayoutSurface.bounds(row);
        SelectionTool.applyToolSettings(row);
        row.stepHeight = PathSettings.get();
        row.applyDensity();
        if (!PlannerLayout.validGeometry(row)) {
            ToolHud.notify(Texts.tr("notice.area_too_narrow"));
            return;
        }
        CrowdData.EMITTERS.add(row);
        CrowdData.save();
        ToolSounds.commit();
        draft.clear();
        ToolUi.flash();
        ToolHud.notify(Texts.tr("notice.area_created", row.count));
    }
}
