package dev.bustling;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

public final class NodeTool {
    static final int COLOR = 0xBDA9ED;
    private static final Gson GSON = new Gson();
    private static final double REACH = ToolAim.REACH;
    private static final double RADIUS_PER_PIXEL = 1.0 / 18;
    private static final Map<CrowdData.Emitter, List<double[]>> FILLED_CONTOURS = new WeakHashMap<>();
    private static Pick hover;
    private static LinePick lineHover;
    private static boolean scanned;
    private static Edit edit;
    private static boolean resetHeld;

    private record Pick(CrowdData.Emitter layout, int index, double[] point, double limit) {}
    private record LinePick(CrowdData.Emitter layout, LayoutSegments.Hit hit) {}

    private static final class Edit {
        final Object level;
        final Pick target;
        double drag;
        final double initialRadius;
        List<double[]> preview;
        PlannerLayout movement;
        CrowdData.Emitter movingPreview;

        Edit(Object level, Pick target) {
            this.level = level;
            this.target = target;
            double saved = NodeGeometry.requested(target.layout, target.index);
            drag = Math.min(saved, ceiling());
            initialRadius = radius();
        }

        double ceiling() { return Math.max(NodeGeometry.MIN_RADIUS, target.limit); }

        double radius() {
            if (target.limit <= 0 || drag <= 0) return 0;
            return Math.min(ceiling(), Math.max(NodeGeometry.MIN_RADIUS, Math.round(drag * 20) / 20.0));
        }

        boolean roundedChanged() { return radius() != initialRadius; }

        List<double[]> contour() {
            if (movement != null || !roundedChanged()) {
                var row = movingPreview == null ? target.layout : movingPreview;
                return row.isLine() ? NodeGeometry.path(row) : NodeGeometry.polygon(row);
            }
            if (preview == null) preview = NodeGeometry.preview(target.layout, target.index, radius());
            return preview;
        }
    }

    private NodeTool() {}

    static boolean active(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.screen == null
                && ToolConfig.mode == ToolConfig.Mode.NODES && ToolItems.isRegion(mc.player.getMainHandItem());
    }

    public static boolean attack(Minecraft mc) {
        if (!active(mc)) return false;
        if (edit != null && edit.movement != null) {
            finishMove(mc);
            clear();
            return true;
        }
        if (edit != null && edit.roundedChanged()) {
            finish(mc, true);
            return true;
        }
        resetAim();
        scanAim(mc);
        if (hover != null) {
            if (edit != null && ClientCrowdStore.planningReady()) {
                var first = new PlannerLayout(edit.target.layout);
                var next = new PlannerLayout(hover.layout);
                if (PathBranches.pair(first, edit.target.index, next, hover.index)) {
                    var joined = PathBranches.join(first, edit.target.index, next, hover.index);
                    if (joined == null || commitLayouts(List.of(joined.parent(), joined.child())).isEmpty()) {
                        ToolHud.notify(Texts.tr("planner.branch_invalid"));
                    } else {
                        clear();
                        ToolSounds.commit();
                        ToolHud.notify(Texts.tr("planner.branch_joined"));
                    }
                    return true;
                }
            }
            if (edit != null && edit.target.layout == hover.layout && edit.target.index == hover.index) clear();
            else edit = new Edit(mc.level, hover);
        } else if (lineHover != null) insertOnLine(mc, lineHover);
        else clear();
        return true;
    }

    static void resetCorner(Minecraft mc) {
        if (resetHeld) return;
        resetHeld = mc.options.keyUse.isDown();
        if (edit != null) finish(mc, false);
        else {
            resetAim();
            scanAim(mc);
            if (hover != null) save(hover, 0);
        }
    }

    private static void finish(Minecraft mc, boolean keepRounded) {
        Edit finished = edit;
        edit = null;
        resetAim();
        if (mc.level == finished.level
                && CrowdData.EMITTERS.contains(finished.target.layout)) {
            save(finished.target, keepRounded ? finished.radius() : 0);
        }
    }

    private static void save(Pick target, double radius) {
        if (ClientCrowdStore.planningReady() && NodeGeometry.set(target.layout, target.index, radius)) CrowdData.save();
    }

    public static boolean drag(Minecraft mc, double dx) {
        if (edit == null) return false;
        if (mc.level != edit.level || !CrowdData.EMITTERS.contains(edit.target.layout)) {
            clear();
            return false;
        }
        if (!active(mc) || !mc.isWindowActive()) {
            clear();
            return false;
        }
        if (Screen.hasControlDown()) {
            if (edit.movement == null) edit.movement = new PlannerLayout(edit.target.layout);
            return false;
        }
        if (edit.movement != null) finishMove(mc);
        if (!Screen.hasAltDown() || edit.target.limit <= 0) return false;
        if (Double.isFinite(dx) && dx != 0) {
            double previous = edit.radius();
            edit.drag = ForgeJdk.clamp(edit.drag + dx * RADIUS_PER_PIXEL, 0, edit.ceiling());
            if (previous != edit.radius()) edit.preview = null;
        }
        return true;
    }

    public static void afterTurn(Minecraft mc) {
        if (edit == null || edit.movement == null || !active(mc) || !ClientCrowdStore.planningReady()) return;
        Vec3 point = ToolAim.layoutRay(mc.player, REACH);
        if (point == null || !mc.level.getWorldBorder().isWithinBounds(point.x, point.z)) return;
        if (SablePlots.reserved(mc.level, point.x, point.z)) return;
        if (edit.movement.move(edit.target.index, new double[]{point.x, point.y, point.z})) {
            edit.movingPreview = edit.movement.preview();
        }
    }

    private static void finishMove(Minecraft mc) {
        var moving = edit.movement;
        edit.movement = null;
        edit.movingPreview = null;
        if (!moving.dirty()) return;
        if (edit.roundedChanged()) {
            if (edit.radius() > 0) moving.radii.put(edit.target.index, edit.radius());
            else moving.radii.remove(edit.target.index);
        }
        var row = commitLayout(moving);
        if (row != null) {
            var controls = NodeGeometry.controls(row);
            int index = edit.target.index;
            edit = new Edit(mc.level, new Pick(row, index, controls.get(index), NodeGeometry.maxRadius(row, controls, index)));
            ToolSounds.commit();
        }
    }

    private static void insertOnLine(Minecraft mc, LinePick selected) {
        if (!ClientCrowdStore.planningReady()) return;
        var layout = new PlannerLayout(selected.layout);
        var point = selected.hit.point();
        if (layout.nearNode(point, PlannerLayout.INSERT_SPACING)) {
            ToolHud.notify(Texts.tr("planner.node_spacing"));
            return;
        }
        int index = selected.hit.edge() + 1;
        if (!layout.add(index, point)) {
            ToolHud.notify(Texts.tr("planner.invalid_node"));
            return;
        }
        var row = commitLayout(layout);
        if (row != null) {
            var controls = NodeGeometry.controls(row);
            edit = new Edit(mc.level, new Pick(row, index, controls.get(index), NodeGeometry.maxRadius(row, controls, index)));
            resetAim();
            ToolSounds.commit();
        }
    }

    private static CrowdData.Emitter commitLayout(PlannerLayout layout) {
        var rows = commitLayouts(List.of(layout));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static List<CrowdData.Emitter> commitLayouts(List<PlannerLayout> layouts) {
        var changes = new java.util.LinkedHashMap<Integer, CrowdData.Emitter>();
        for (var layout : layouts) {
            int index = CrowdData.EMITTERS.indexOf(layout.original);
            if (index < 0 || !layout.canApplyTo(layout.original) || !ClientCrowdStore.planningReady()) {
                ToolHud.notify(Texts.tr("planner.conflict"));
                return List.of();
            }
            var row = GSON.fromJson(GSON.toJsonTree(layout.original), CrowdData.Emitter.class);
            layout.assign(row);
            if (!layout.ready() || !PlannerLayout.validGeometry(row)) {
                ToolHud.notify(Texts.tr("planner.invalid"));
                return List.of();
            }
            row.applyDensity();
            changes.put(index, row);
        }
        changes.forEach(CrowdData.EMITTERS::set);
        EditTool.rebindAfterSync();
        CrowdData.save();
        return List.copyOf(changes.values());
    }

    static void key(InputEvent.Key event) {
        if (event.getKey() != GLFW.GLFW_KEY_DELETE || event.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        if (edit == null || !active(mc) || edit.level != mc.level || !ClientCrowdStore.planningReady()) return;
        var layout = new PlannerLayout(edit.target.layout);
        int retained = PathBranches.detach(layout, edit.target.index, CrowdData.EMITTERS);
        if (retained >= 0) {
            var row = commitLayout(layout);
            if (row != null) {
                var controls = NodeGeometry.controls(row);
                edit = new Edit(mc.level, new Pick(row, retained, controls.get(retained), NodeGeometry.maxRadius(row, controls, retained)));
                resetAim();
                ToolSounds.commit();
                ToolHud.notify(Texts.tr("planner.branch_cut"));
            }
            return;
        }
        var result = layout.removeNode(edit.target.index);
        if (result != PlannerLayout.Removal.REMOVED) ToolHud.notify(layout.removalMessage(result));
        else if (commitLayout(layout) != null) {
            clear();
            ToolSounds.deleted();
            ToolHud.notify(Texts.tr("planner.node_deleted"));
        }
    }

    static void tick(ClientTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.START) return;

        Minecraft mc = Minecraft.getInstance();
        if (resetHeld && !mc.options.keyUse.isDown()) resetHeld = false;
        if (edit != null) drag(mc, 0);
    }

    static void clear() {
        edit = null;
        resetHeld = false;
        resetAim();
    }

    static void resetAim() {
        hover = null;
        lineHover = null;
        scanned = false;
    }

    private static Pick current(Minecraft mc) {
        if (edit != null) return edit.target;
        scanAim(mc);
        return hover;
    }

    private static void scanAim(Minecraft mc) {
        if (scanned) return;
        scanned = true;
        var player = mc.player;
        Vec3 eye = player.getEyePosition();
        Vec3 direction = player.getViewVector(1);
        Vec3 end = eye.add(direction.scale(REACH));
        var hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double reach = hit.getType() == HitResult.Type.BLOCK
                ? Math.min(REACH, SablePlots.project(mc.level, hit.getLocation()).distanceTo(eye) + .75) : REACH;
        String dimension = mc.level.dimension().location().toString();
        double best = Double.POSITIVE_INFINITY;
        for (var layout : CrowdData.EMITTERS) {
            if (layout.subLevel != null || !dimension.equals(layout.dim) || layout == SelectionTool.activePath
                    || !LayoutFilter.shows(layout) || InfoPoints.isPoint(layout)) continue;
            List<double[]> controls = NodeGeometry.controls(layout);
            for (int index = 0; index < controls.size(); index++) {
                if (index == 0 && layout.branchAt != null && PathBranches.owner(layout) != layout
                        || index == controls.size() - 1 && layout.branchEndAt != null) continue;
                double[] node = controls.get(index);
                double x = node[0] - eye.x, y = node[1] + .1 - eye.y, z = node[2] - eye.z;
                double along = x * direction.x + y * direction.y + z * direction.z;
                if (along <= 0 || along > reach) continue;
                double squared = x * x + y * y + z * z;
                if (squared > REACH * REACH) continue;
                double offset = Math.max(0, squared - along * along);
                if (offset > .64) continue;
                double score = offset + along * 1e-5;
                if (score >= best) continue;
                double limit = NodeGeometry.maxRadius(layout, controls, index);
                best = score;
                hover = new Pick(layout, index, node, limit);
            }
        }
        if (hover != null) return;
        for (var layout : CrowdData.EMITTERS) {
            if (layout.subLevel != null || !dimension.equals(layout.dim) || layout == SelectionTool.activePath
                    || DiffuserData.isDiffuser(layout) || InfoPoints.isPoint(layout) || !LayoutFilter.shows(layout)) continue;
            var segment = LayoutSegments.aim(layout, eye, direction, reach, .65);
            if (segment == null) continue;
            double score = segment.distanceSquared() + segment.depth() * 1e-5;
            if (score < best) {
                best = score;
                lineHover = new LinePick(layout, segment);
            }
        }
    }

    static CrowdData.Emitter highlight(Minecraft mc) {
        Pick target = current(mc);
        return target != null ? target.layout : lineHover == null ? null : lineHover.layout;
    }

    static String status(Minecraft mc) {
        Pick target = current(mc);
        if (target == null) return Texts.tr(lineHover == null ? "node.aim" : "node.insert_line");
        if (edit != null && edit.movement != null) return Texts.tr("node.moving", target.index + 1);
        if (target.limit <= 0) return Texts.tr("planner.node", target.index + 1, NodeGeometry.controls(target.layout).size());
        double radius = edit == null ? NodeGeometry.requested(target.layout, target.index) : edit.radius();
        return radius == 0 ? Texts.tr("node.sharp", target.index + 1)
                : Texts.tr("node.round", target.index + 1, String.format(Locale.ROOT, "%.2f", Math.min(radius, target.limit)));
    }

    static String hint() {
        if (edit == null) return "";
        if (edit.movement == null && edit.target.layout.isLine()
                && (NodeGeometry.closed(edit.target.layout) || edit.target.index > 0
                    && edit.target.index + 1 < NodeGeometry.controls(edit.target.layout).size())) {
            return Texts.tr("planner.branch_pick_end") + " · " + Texts.tr("node.drag_hint");
        }
        return Texts.tr(edit.movement != null ? "node.move_hint" : edit.target.limit > 0 ? "node.drag_hint" : "node.point_hint");
    }

    static void draw(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc) || !ToolAim.previewEnabled(event)) return;
        Pick target = current(mc);
        Vec3 eye = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var quads = RenderType.debugQuads();
        var consumer = buffers.getBuffer(quads);
        pose.pushPose();
        pose.translate(-eye.x, -eye.y, -eye.z);
        var matrix = pose.last().pose();
        String dimension = mc.level.dimension().location().toString();
        for (var layout : CrowdData.EMITTERS) {
            if (layout.subLevel != null || !dimension.equals(layout.dim) || layout == SelectionTool.activePath
                    || !LayoutFilter.shows(layout) || InfoPoints.isPoint(layout)) continue;
            List<double[]> controls = NodeGeometry.controls(layout);
            boolean editing = edit != null && edit.target.layout == layout;
            if (editing && edit.movement != null) controls = edit.movement.nodes;
            for (int index = 0; index < controls.size(); index++) {
                double[] node = controls.get(index);
                if (eye.distanceToSqr(node[0], node[1], node[2]) > REACH * REACH) continue;
                boolean selected = target != null && target.layout == layout && target.index == index;
                if (selected) {
                    SelectionRenderer.marker(consumer, matrix, node, .98f, .92f, 1f, 1f);
                    if (editing) drawRing(consumer, matrix, eye, node);
                } else if (layout.pathJunctions != null && layout.pathJunctions.containsKey(index)) {
                    SelectionRenderer.marker(consumer, matrix, node, .43f, .89f, .75f, .95f);
                } else SelectionRenderer.marker(consumer, matrix, node, .74f, .66f, .93f, .72f);
            }
        }
        if (target == null && lineHover != null) {
            SelectionRenderer.marker(consumer, matrix, lineHover.hit.point(), .98f, .92f, 1f, .9f);
        }
        pose.popPose();
        buffers.endBatch(quads);
    }

    private static void drawRing(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, double[] node) {
        double radius = .54 + .08 * Math.sin(PlannerDashes.phase((Math.PI * 2), 5));
        double y = node[1] + .14;
        double[] from = {node[0] + radius, y, node[2]};
        for (int i = 1; i <= 32; i++) {
            double angle = (Math.PI * 2) * i / 32;
            double[] to = {node[0] + Math.cos(angle) * radius, y, node[2] + Math.sin(angle) * radius};
            SelectionRenderer.thickSeg(consumer, matrix, camera, from, to, 1f, 1f, 1f, .96f, .032);
            from = to;
        }
    }

    static boolean visibleEmitter(CrowdData.Emitter layout) {
        return layout.subLevel == null && !InfoPoints.isPoint(layout) && LayoutFilter.shows(layout)
                && !NodeGeometry.openBoundary(layout) && SelectionVisuals.visibleEmitter(layout);
    }

    static List<double[]> previewPath(CrowdData.Emitter layout) {
        return edit != null && edit.target.layout == layout ? edit.contour() : NodeGeometry.path(layout);
    }

    static List<double[]> previewPolygon(CrowdData.Emitter layout) {
        return edit != null && edit.target.layout == layout ? edit.contour() : NodeGeometry.polygon(layout);
    }

    static boolean hasPolygon(CrowdData.Emitter layout) {
        List<double[]> contour = previewPolygon(layout);
        return contour != null && contour.size() >= 3;
    }

    static List<int[]> triangles(Map<CrowdData.Emitter, List<int[]>> cache, CrowdData.Emitter layout,
                                 Function<CrowdData.Emitter, List<int[]>> triangulate) {
        List<double[]> contour = previewPolygon(layout);
        if (FILLED_CONTOURS.put(layout, contour) != contour) cache.remove(layout);
        return cache.computeIfAbsent(layout, triangulate);
    }

    static void markControl(VertexConsumer consumer, Matrix4f matrix, double[] node,
                            float red, float green, float blue, float alpha, List<double[]> contour) {
        if (!NodeGeometry.sample(contour, node)) SelectionRenderer.marker(consumer, matrix, node, red, green, blue, alpha);
    }
}
