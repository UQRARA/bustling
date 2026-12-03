package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class OpenBoundaryRenderer {
    private OpenBoundaryRenderer() {}

    static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || !ToolAim.holdingTool() || !RenderPolicy.allowToolRender()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String dimension = mc.level.dimension().location().toString();
        boolean present = false;
        for (var row : CrowdData.EMITTERS) {
            if (row.subLevel == null && LayoutFilter.shows(row) && NodeGeometry.openBoundary(row) && dimension.equals(row.dim)) {
                present = true;
                break;
            }
        }
        if (!present) return;
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = RenderType.debugQuads();
        var consumer = buffers.getBuffer(layer);
        double phase = PlannerDashes.phase(1.6, -1.6);
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        var matrix = pose.last().pose();
        try {
            for (var row : CrowdData.EMITTERS) {
                if (row.subLevel != null || !LayoutFilter.shows(row) || !dimension.equals(row.dim) || !NodeGeometry.openBoundary(row)) continue;
                var points = NodeTool.previewPolygon(row);
                if (points == null) continue;
                double length = phase;
                for (int i = 1; i < points.size(); i++) {
                    double[] a = points.get(i - 1), b = points.get(i);
                    double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
                    double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    var clip = PlannerDashes.clip(a[0], a[2], b[0], b[2],
                            camera.x - 128, camera.z - 128, camera.x + 128, camera.z + 128);
                    var nearby = PlannerDashes.clipHeight(clip, a[1], b[1], camera.y - 64, camera.y + 64);
                    PlannerDashes.emit(nearby, distance, length, 1.6, .9, (start, end) -> {
                        double[] from = {a[0] + start * dx, a[1] + start * dy + .08, a[2] + start * dz};
                        double[] to = {a[0] + end * dx, a[1] + end * dy + .08, a[2] + end * dz};
                        SelectionRenderer.thickSeg(consumer, matrix, camera, from, to, 1f, 1f, 1f, .9f, .038);
                    });
                    length = (length + distance) % 1.6;
                }
            }
        } finally {
            pose.popPose();
            buffers.endBatch(layer);
        }
    }
}
