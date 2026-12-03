package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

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

    static void drawDraft(VertexConsumer vertices, Matrix4f matrix, Vec3 camera, double[] hit) {
        var player = Minecraft.getInstance().player;
        if (ToolConfig.mode != ToolConfig.Mode.AREA || player == null || !ToolItems.isRegion(player.getMainHandItem())) return;
        var points = SelectionTool.areaPoints();
        if (points.isEmpty()) return;
        double[] last = null;
        for (double[] point : points) {
            SelectionRenderer.marker(vertices, matrix, point, .3f, .85f, 1, 1);
            if (last != null) draftEdge(vertices, matrix, camera, last, point, 1, .045);
            last = point;
        }
        if (points.size() >= 3) draftEdge(vertices, matrix, camera, last, points.getFirst(), .4f, .025);
        if (hit != null) draftEdge(vertices, matrix, camera, last, hit, .7f, .035);
    }

    private static void draftEdge(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                  double[] from, double[] to, float alpha, double width) {
        SelectionRenderer.thickSeg(vertices, matrix, camera, new double[]{from[0], from[1] + .06, from[2]},
                new double[]{to[0], to[1] + .06, to[2]}, .3f, .85f, 1, alpha, width);
    }
}
