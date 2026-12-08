package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

final class AreaPlacement {
    private AreaPlacement() {}

    static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS || event.getKey() != GLFW.GLFW_KEY_BACKSPACE) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || mc.level == null) return;
        if (!ToolItems.isRegion(mc.player.getMainHandItem()) || ToolConfig.mode != ToolConfig.Mode.AREA) return;
        ToolConfig.invertedArea = !ToolConfig.invertedArea;
        ToolConfig.save();
        ToolSounds.invertedMode(ToolConfig.invertedArea);
        ToolHud.flash();
        ToolHud.notify(Texts.tr(ToolConfig.invertedArea ? "notice.inverted_on" : "notice.inverted_off"));
    }

    static void commit(List<double[]> draft) {
        if (!CrowdBounds.validPolygon(draft)) {
            ToolHud.notify(Texts.tr("notice.invalid_polygon"));
            return;
        }
        var row = new CrowdData.Emitter("polygon-" + UUID.randomUUID().toString().substring(0, 8), "region");
        row.polygon = draft.stream().map(double[]::clone).toList();
        LayoutSurface.bounds(row);
        if (ToolConfig.invertedArea) {
            applyInvertedDefaults(row);
        } else {
            SelectionTool.applyToolSettings(row);
            row.stepHeight = PathSettings.get();
            row.applyDensity();
        }
        if (!PlannerLayout.validGeometry(row)) {
            ToolHud.notify(Texts.tr("notice.area_too_narrow"));
            return;
        }
        CrowdData.EMITTERS.add(row);
        CrowdData.save();
        ToolSounds.commit();
        draft.clear();
        ToolUi.flash();
        ToolHud.notify(ToolConfig.invertedArea
                ? Texts.tr("notice.inverted_area_created")
                : Texts.tr("notice.area_created", row.count));
    }

    /** Clears editable area fields so the zone acts solely as an exclusion boundary. */
    static void applyInvertedDefaults(CrowdData.Emitter row) {
        row.inverted = Boolean.TRUE;
        row.enabled = true;
        row.count = 0;
        row.density = 0;
        row.ground = false;
        row.stepHeight = 0;
        row.appearance = null;
        row.mobs = List.of();
        row.skins = List.of();
        row.groundBlocks = List.of();
        row.teams = List.of();
        row.equipment = null;
    }

    /** Converts a closed area between standard emitter behavior and inverted avoidance. */
    static void setInverted(CrowdData.Emitter row, boolean inverted) {
        if (row == null || row.isLine() || NodeGeometry.openBoundary(row)) return;
        if (inverted) {
            applyInvertedDefaults(row);
        } else {
            row.inverted = null;
            SelectionTool.applyToolSettings(row);
            row.stepHeight = PathSettings.get();
            row.applyDensity();
        }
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
        if (points.size() >= 3) {
            draftEdge(vertices, matrix, camera, last, ForgeJdk.first(points), .4f, .025);
            if (ToolConfig.invertedArea) {
                double avgY = 0;
                for (double[] p : points) avgY += p[1];
                avgY /= points.size();
                for (double[] stripe : InvertedZones.diagonalStripesXZ(points, 0.9)) {
                    SelectionRenderer.thickSeg(vertices, matrix, camera,
                            new double[]{stripe[0], avgY + .06, stripe[1]},
                            new double[]{stripe[2], avgY + .06, stripe[3]},
                            .3f, .85f, 1, .72f, .042);
                }
            }
        }
        if (hit != null) draftEdge(vertices, matrix, camera, last, hit, .7f, .035);
    }

    private static void draftEdge(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                  double[] from, double[] to, float alpha, double width) {
        SelectionRenderer.thickSeg(vertices, matrix, camera, new double[]{from[0], from[1] + .06, from[2]},
                new double[]{to[0], to[1] + .06, to[2]}, .3f, .85f, 1, alpha, width);
    }
}
