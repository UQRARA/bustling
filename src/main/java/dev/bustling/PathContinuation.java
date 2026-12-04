package dev.bustling;

import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

final class PathContinuation {
    private record End(CrowdData.Emitter row, int index) {}
    private static boolean reverse;
    private static CrowdEdits.Key selected;

    private PathContinuation() {}

    static boolean place(Vec3 hit) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        if (SablePlots.reserved(mc.level, hit.x, hit.z)) return invalid("notice.sable_devices_only");
        String dimension = mc.level.dimension().location().toString();
        var row = SelectionTool.activePath;
        if (row != null && !dimension.equals(row.dim)) {
            clear();
            row = null;
        }
        var end = endpoint(hit, dimension, row);
        if (row == null && end != null) {
            select(end.row, end.index == 0, true);
            ToolHud.notify(Texts.tr("path.resumed"));
            ToolUi.flash();
            return true;
        }
        if (row == null) {
            row = new CrowdData.Emitter("line-" + UUID.randomUUID().toString().substring(0, 8), "line");
            SelectionTool.applyToolSettings(row);
            row.dim = dimension;
            row.stepHeight = PathSettings.get();
            var layout = new PlannerLayout(row, false);
            layout.add(0, point(hit));
            layout.assign(row);
            select(row, false, false);
            LayoutHistory.record();
            feedback(hit, 1);
            return true;
        }
        var layout = new PlannerLayout(row, CrowdData.EMITTERS.contains(row));
        if (flipped(row)) PlannerTopology.arc(layout, layout.nodes.size() - 1, layout.nodes.size(), true).apply(layout, false);
        if (layout.branchAt == null && layout.nodes.size() >= 3 && near(hit, layout.nodes.get(0))) {
            layout.closed = true;
            if (!layout.ready()) return invalid("notice.loop_minimum");
            commit(layout, row, null, true);
            WandLaser.placed(hit, ToolConfig.Mode.PATH);
            ToolSounds.commit();
            ToolHud.notify(Texts.tr("notice.loop_created"));
            return true;
        }
        if (end != null) {
            if (row.branchAt != null || end.row.branchAt != null) return invalid("planner.branch_detach_first");
            var other = new PlannerLayout(end.row);
            var joined = PlannerTopology.join(layout, layout.nodes.size() - 1, other, end.index);
            CrowdData.Emitter output = CrowdData.EMITTERS.contains(row) ? row : end.row;
            CrowdData.Emitter removed = output == row ? end.row : null;
            joined.apply(layout, false);
            if (!layout.ready() || layout.nodes.size() > 1024) return invalid("notice.max_points");
            commit(layout, output, removed, false);
            feedback(hit, layout.nodes.size());
            ToolHud.notify(Texts.tr("path.joined"));
            return true;
        }
        if (!layout.add(layout.nodes.size(), point(hit))) return invalid(
                layout.nodes.size() >= 1024 ? "notice.max_points" : "notice.point_duplicate");
        commit(layout, row, null, false);
        feedback(hit, layout.nodes.size());
        return true;
    }

    private static boolean invalid(String key) {
        ToolHud.notify(Texts.tr(key));
        return true;
    }

    private static void feedback(Vec3 hit, int points) {
        WandLaser.placed(hit, ToolConfig.Mode.PATH);
        ToolSounds.place(points);
        ToolHud.notify(Texts.tr("notice.path_count", points));
        ToolUi.flash();
    }

    private static void commit(PlannerLayout layout, CrowdData.Emitter row, CrowdData.Emitter obsolete, boolean closed) {
        layout.assign(row);
        row.applyDensity();
        if (row.bornAt == 0) row.bornAt = System.currentTimeMillis();
        if (obsolete != null) CrowdData.EMITTERS.remove(obsolete);
        if (!CrowdData.EMITTERS.contains(row)) CrowdData.EMITTERS.add(row);
        if (closed) {
            SelectionTool.activePath = null;
            selected = null;
            reverse = false;
            LayoutHistory.mark(null);
        } else select(row, false, false);
        EditTool.rebindAfterSync();
        CrowdData.save();
    }

    static List<double[]> preview() {
        var row = SelectionTool.activePath;
        if (row == null || row.path == null) return List.of();
        var path = NodeGeometry.path(row);
        return flipped(row) ? ForgeJdk.reversed(path) : path;
    }

    static void finish(CrowdData.Emitter row) {
        // The laid strip is already committed. Preserve control points and their rounding indices.
        clear();
    }

    static void clear() {
        SelectionTool.activePath = null;
        reverse = false;
        selected = null;
        LayoutHistory.anchor(null);
    }

    private static void select(CrowdData.Emitter row, boolean flipped, boolean anchor) {
        SelectionTool.activePath = row;
        selected = CrowdEdits.key(row);
        reverse = flipped;
        var cursor = LayoutHistory.cursor(LayoutHistory.Editor.PATH, row, CrowdData.EMITTERS.contains(row), flipped);
        if (anchor) LayoutHistory.anchor(cursor);
        else LayoutHistory.mark(cursor);
    }

    private static boolean flipped(CrowdData.Emitter row) {
        return reverse && CrowdEdits.key(row).equals(selected);
    }

    private static End endpoint(Vec3 hit, String dimension, CrowdData.Emitter active) {
        double best = .75 * .75;
        End chosen = null;
        for (var row : CrowdData.EMITTERS) {
            if (row == active || row.subLevel != null || !dimension.equals(row.dim) || !row.isLine()
                    || !LayoutFilter.shows(row) || row.path.size() < 2) continue;
            if (NodeGeometry.controls(row).size() != row.path.size()) continue;
            for (int i : new int[]{0, row.path.size() - 1}) {
                if (i == 0 && row.branchAt != null || i == row.path.size() - 1 && row.branchEndAt != null) continue;
                double[] p = row.path.get(i);
                double distance = (hit.x - p[0]) * (hit.x - p[0]) + (hit.z - p[2]) * (hit.z - p[2]);
                if (distance > best || Math.abs(hit.y - p[1]) > 1) continue;
                best = distance;
                chosen = new End(row, i);
            }
        }
        return chosen;
    }

    private static boolean near(Vec3 hit, double[] point) {
        return Math.hypot(hit.x - point[0], hit.z - point[2]) < .4 && Math.abs(hit.y - point[1]) < 1;
    }

    private static double[] point(Vec3 hit) { return new double[]{hit.x, hit.y, hit.z}; }

    static boolean shortcut(int key, int mods) {
        return (key == GLFW.GLFW_KEY_Z || key == GLFW.GLFW_KEY_Y)
                && ((mods & GLFW.GLFW_MOD_CONTROL) != 0 || Screen.hasControlDown());
    }

    static void key(InputEvent.Key event) {
        var mc = Minecraft.getInstance();
        if (event.getAction() != GLFW.GLFW_PRESS || mc.screen != null || mc.player == null || mc.level == null
                || ToolConfig.mode != ToolConfig.Mode.PATH || !ToolItems.isRegion(mc.player.getMainHandItem())
                || !shortcut(event.getKey(), event.getModifiers())) return;
        step(event.getKey() == GLFW.GLFW_KEY_Y);
    }

    static void step(boolean redo) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !ClientCrowdStore.planningReady()) return;
        var result = LayoutHistory.step(mc.level.dimension().location().toString(), redo);
        if (result.status() == LayoutHistory.Status.APPLIED) {
            var cursor = result.cursor();
            var row = cursor != null && cursor.editor() == LayoutHistory.Editor.PATH ? cursor.resolve() : null;
            if (row == null) clear();
            else select(row, cursor.reverse(), true);
            EditTool.rebindAfterSync();
        }
        ToolHud.notify(LayoutHistory.message(result.status(), redo));
    }
}
