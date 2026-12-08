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
            if (row.subLevel == null && LayoutFilter.shows(row) && dimension.equals(row.dim)
                    && (NodeGeometry.openBoundary(row) || NodeGeometry.inverted(row))) {
                present = true;
                break;
            }
        }
        if (!present) return;
        var hit = ToolAim.current(mc).hit();
        var hovered = ToolAim.editingSelection();
        if (hovered == null) {
            hovered = ToolAim.highlightShape(hit == null ? null : new double[]{hit.x, hit.y, hit.z});
        }
        boolean deleteMode = ToolAim.selectionMode() == ToolConfig.Mode.DELETE;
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
                if (row.subLevel != null || !LayoutFilter.shows(row) || !dimension.equals(row.dim)) continue;
                var points = NodeTool.previewPolygon(row);
                if (points == null) continue;
                if (NodeGeometry.inverted(row) && !NodeGeometry.openBoundary(row)) {
                    boolean active = row == hovered;
                    float r = active ? (deleteMode ? 1f : .35f) : .3f;
                    float g = active ? (deleteMode ? .22f : 1f) : .85f;
                    float b = active ? (deleteMode ? .18f : .45f) : 1f;
                    float alpha = active ? .92f : .68f;
                    for (double[] stripe : InvertedZones.diagonalStripesXZ(points, 0.9)) {
                        double dx = stripe[2] - stripe[0], dz = stripe[3] - stripe[1];
                        double len = Math.hypot(dx, dz);
                        int steps = Math.max(1, (int)Math.ceil(len / 1.5));
                        for (int s = 0; s < steps; s++) {
                            double t0 = (double)s / steps, t1 = (double)(s + 1) / steps;
                            double x0 = stripe[0] + dx * t0, z0 = stripe[1] + dz * t0;
                            double x1 = stripe[0] + dx * t1, z1 = stripe[1] + dz * t1;
                            double y0 = LayoutSurface.height(row, x0, z0) + 0.055;
                            double y1 = LayoutSurface.height(row, x1, z1) + 0.055;
                            SelectionRenderer.thickSeg(consumer, matrix, camera,
                                    new double[]{x0, y0, z0}, new double[]{x1, y1, z1}, r, g, b, alpha, .052);
                        }
                    }
                    continue;
                }
                if (!NodeGeometry.openBoundary(row)) continue;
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
