package dev.bustling;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;

public final class PlannerRegression {
    private static double[] point(double x, double y, double z) { return new double[]{x, y, z}; }

    public static void main(String[] args) {
        Path client = Path.of("config", "bustling", "client");
        Path local = ClientLayoutScope.file(client, Path.of("saves", "same-name"), null);
        check(!local.equals(ClientLayoutScope.file(client, Path.of("other", "same-name"), null)));
        check(!local.equals(ClientLayoutScope.file(client, null, "same-name")));
        check(ClientLayoutScope.file(client, null, "City.example:25565")
                .equals(ClientLayoutScope.file(client, null, " city.example:25565 ")));
        check(!ClientLayoutScope.file(client, null, "city.example:25565")
                .equals(ClientLayoutScope.file(client, null, "city.example:25566")));
        check(ClientLayoutScope.file(client, null, null) == null);

        var original = new CrowdData.Emitter("plan-route", "line");
        original.dim = "minecraft:the_nether";
        original.path = List.of(point(0, 64, 0), point(8, 65, 0), point(8, 66, 8));
        original.nodeRadii = Map.of(1, 2d);
        var draft = new PlannerLayout(original);
        check(!draft.dirty() && draft.canApplyTo(original));
        check(draft.nearNode(point(7.6, 65, .1), PlannerLayout.INSERT_SPACING));
        check(!draft.nearNode(point(7.6, 66, .1), PlannerLayout.INSERT_SPACING));
        var rounded = NodeGeometry.path(original);
        check(rounded.size() > original.path.size());
        check(LayoutSegments.nearest(original, 4, 0).edge() == 0);
        check(LayoutSegments.nearest(original, 8, 4).edge() == 1);
        var rising = new CrowdData.Emitter("rising", "line");
        rising.path = List.of(point(0, 64, 0), point(8, 66, 0));
        var clipped = LayoutSegments.nearest(rising, 7, 0, 65);
        check(clipped != null && clipped.edge() == 0 && clipped.x() == 4 && clipped.y() == 65);
        check(LayoutSegments.nearest(rising, 7, 0, 63) == null);
        var stacked = new CrowdData.Emitter("stacked", "line");
        stacked.dim = original.dim;
        stacked.enabled = true;
        stacked.count = 8;
        stacked.width = 2;
        stacked.path = List.of(point(0, 64, 0), point(8, 64, 0), point(8, 70, 4),
                point(8, 70, 0), point(0, 70, 0));
        check(InfoPoints.coveredBy(InfoPoints.create(stacked.dim, new Vec3(4, 64, 0)), stacked));
        check(InfoPoints.coveredBy(InfoPoints.create(stacked.dim, new Vec3(4, 70, 0)), stacked));
        check(!InfoPoints.coveredBy(InfoPoints.create(stacked.dim, new Vec3(4, 67, 0)), stacked));
        check(!InfoPoints.coveredBy(InfoPoints.create(stacked.dim, new Vec3(4, 64, 1.5)), stacked));
        for (int i = 0; i < rounded.size() - 1; i++) {
            var start = rounded.get(i);
            var end = rounded.get(i + 1);
            double x = (start[0] + end[0]) / 2, y = (start[1] + end[1]) / 2, z = (start[2] + end[2]) / 2;
            var edge = LayoutSegments.nearest(original, x, z);
            check(edge.edge() == NodeGeometry.controlEdge(rounded, i) && edge.distanceSquared() < 1e-9);
            var aimed = LayoutSegments.aim(original, new Vec3(x, y + 3, z), new Vec3(0, -1, 0), 5, .25);
            check(aimed != null && aimed.edge() == edge.edge() && Math.abs(aimed.y() - y) < 1e-9);
            check(LayoutSegments.aim(original, new Vec3(x, y + 3, z), new Vec3(0, -1, 0), 1, .25) == null);
        }
        check(draft.add(1, point(4, 64.5, 0)));
        check(draft.radii.equals(Map.of(2, 2d)));
        check(draft.move(1, point(4, 63.5, 1)));
        check(!draft.move(1, original.path.getFirst()));
        check(original.path.size() == 3);
        var preview = draft.preview();
        check(preview.dim.equals(original.dim) && preview.path.get(1)[1] == 63.5 && preview.nodeRadii.equals(Map.of(2, 2d)));
        check(CrowdEdits.valid(preview));
        original.path = List.of(point(0, 64, 0), point(8, 65, 1), point(8, 66, 8));
        check(!draft.canApplyTo(original));

        var strip = new PlannerLayout(original);
        check(strip.removeNode(0) == PlannerLayout.Removal.REMOVED);
        check(strip.preview().a[0] == 8 && strip.preview().a[2] == 1);
        check(strip.preview().nodeRadii == null);
        check(strip.removeNode(0) == PlannerLayout.Removal.MINIMUM && strip.nodes.size() == 2);

        var loop = new PlannerLayout("minecraft:overworld", true);
        loop.closed = true;
        loop.nodes.addAll(List.of(point(0, 64, 0), point(8, 64, 0), point(8, 64, 8), point(0, 64, 8)));
        loop.radii.put(2, 1d);
        check(loop.removeNode(1) == PlannerLayout.Removal.REMOVED);
        var closedPath = loop.preview();
        check(closedPath.path.size() == 4 && java.util.Arrays.equals(closedPath.path.getFirst(), closedPath.path.getLast()));
        check(closedPath.nodeRadii.equals(Map.of(1, 1d)));
        check(loop.removeNode(1) == PlannerLayout.Removal.MINIMUM);

        var crossedAfterRemoval = new PlannerLayout("minecraft:overworld", false);
        crossedAfterRemoval.closed = false;
        crossedAfterRemoval.nodes.addAll(List.of(point(0,64,0), point(8,64,0), point(8,64,8),
                point(0,64,8), point(0,64,4), point(7,64,4)));
        check(crossedAfterRemoval.ready());
        check(crossedAfterRemoval.removeNode(1) == PlannerLayout.Removal.INVALID
                && crossedAfterRemoval.nodes.size() == 6 && crossedAfterRemoval.ready());

        var area = new PlannerLayout("minecraft:overworld", false);
        area.add(0, point(10, 72.5, 10));
        area.add(1, point(10, 71, 5));
        area.add(2, point(6, 73, 5));
        check(area.ready());
        var shape = area.preview();
        check(shape.a[0] == 6 && shape.a[2] == 5 && shape.b[0] == 10 && shape.b[2] == 10);
        check(shape.polygon.get(0)[1] == 72.5 && shape.polygon.get(2)[1] == 73
                && shape.a[1] == 71 && shape.b[1] == 73);
        check(Math.abs(LayoutSurface.height(shape, 8, 6.25) - 72.375) < .001);
        PlannerTopology.arc(area, 1, area.nodes.size(), false).apply(area, false);
        var open = area.preview();
        check(Boolean.TRUE.equals(open.openBoundary) && CrowdEdits.valid(open));
        var loadedOpen = new PlannerLayout(open);
        check(!loadedOpen.closed && Boolean.TRUE.equals(loadedOpen.preview().openBoundary));
        area.closed = true;
        check(area.preview().openBoundary == null);
        check(!PlannerTopology.simpleChain(List.of(point(0,64,0), point(6,64,6),
                point(0,64,6), point(6,64,0))));

        var a = new PlannerLayout("minecraft:overworld", true);
        var b = new PlannerLayout("minecraft:overworld", true);
        a.nodes.addAll(List.of(point(0,64,0), point(6,64,0), point(9,64,2)));
        a.radii.put(1, 2d);
        b.nodes.addAll(List.of(point(17,64,4), point(13,64,2), point(9,64,2)));
        b.radii.put(1, 3d);
        var joined = PlannerTopology.join(a, 2, b, 2);
        check(joined.points().size() == 5 && joined.points().getLast()[0] == 17);
        check(joined.radii().equals(Map.of(1, 2d, 3, 3d)));
        System.out.println("Planner draft, node edits and deletion, closure and world isolation regressions passed");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
