package dev.bustling;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;

public final class NodeGeometryRegression {
    private static double[] p(double x, double z) { return new double[]{x, 64, z}; }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private static void near(double value, double expected) {
        check(Math.abs(value - expected) < 1e-8, "Expected " + expected + ", got " + value);
    }

    public static void main(String[] args) {
        var line = new CrowdData.Emitter("round-strip", "line");
        line.path = List.of(p(0, 0), p(8, 0), p(8, 10), p(16, 10));
        check(NodeGeometry.path(line) == line.path, "Legacy strip should use its original geometry");
        check(NodeGeometry.maxRadius(line, line.path, 0) == 0, "Open endpoint must remain an endpoint");

        var preview = NodeGeometry.preview(line, 1, 2);
        check(preview.size() > line.path.size(), "Preview did not insert arc samples");
        check(NodeGeometry.sample(preview, preview.get(1)), "Arc samples should not draw control markers");
        check(!NodeGeometry.sample(preview, preview.getLast()), "Original controls should still draw");
        check(line.nodeRadii == null, "Preview must not persist the radius");
        near(preview.get(1)[0], 6);
        near(preview.get(1)[2], 0);
        near(preview.get(preview.size() - 3)[0], 8);
        near(preview.get(preview.size() - 3)[2], 2);
        check(preview.get(preview.size() - 2) == line.path.get(2), "The next corner changed");

        NodeGeometry.set(line, 1, 2);
        NodeGeometry.set(line, 2, 1);
        var effective = NodeGeometry.path(line);
        check(effective == NodeGeometry.path(line), "Effective geometry was recomputed without an edit");
        check(line.path.size() == 4, "Editing overwrote the control geometry");
        var gson = new Gson();
        var loaded = gson.fromJson(gson.toJson(line), CrowdData.Emitter.class);
        check(CrowdEdits.valid(loaded), "Serialized radii should pass edit validation");
        check(loaded.nodeRadii.equals(Map.of(1, 2.0, 2, 1.0)), "Per-node radii did not survive serialization");
        NodeGeometry.set(line, 1, 0);
        check(NodeGeometry.path(line) != effective && NodeGeometry.requested(line, 2) == 1, "Clearing a node invalidated an unrelated node");
        NodeGeometry.set(line, 2, 0);
        check(line.nodeRadii == null && NodeGeometry.path(line) == line.path, "Returning all nodes to corners should restore the original strip");
        line.nodeRadii = Map.of(0, 1.0);
        check(!CrowdEdits.valid(line), "An open end cannot have a fillet");
        line.nodeRadii = Map.of(1, Double.NaN);
        check(!CrowdEdits.valid(line), "Non-finite radius passed validation");

        NodeGeometry.set(line, 1, .25);
        near(NodeGeometry.lane(1.25, line, 7.9), .1375);
        near(NodeGeometry.lane(-1.25, line, 7.9), -1.25);
        near(NodeGeometry.lane(1.25, line, 1), 1.25);
        near(NodeGeometry.bendSpeed(line, 7.9, 5), .6);
        near(NodeGeometry.bendSpeed(line, 1, 5), 5);

        var ring = new CrowdData.Emitter("round-ring", "line");
        ring.path = List.of(p(0, 0), p(10, 0), p(10, 10), p(0, 10), p(0, 0));
        NodeGeometry.set(ring, 0, 2);
        var loop = NodeGeometry.path(ring);
        check(loop.size() > ring.path.size() && loop.getFirst() == loop.getLast(), "The first rounded node opened the ring");
        near(loop.getFirst()[0], 0);
        near(loop.getFirst()[2], 2);

        var region = new CrowdData.Emitter("round-region", "region");
        region.polygon = List.of(p(0, 0), p(8, 0), p(8, 8), p(5, 8), p(5, 2), p(3, 2), p(3, 8), p(0, 8));
        near(NodeGeometry.maxRadius(region, region.polygon, 4), 1.88);
        NodeGeometry.set(region, 4, 16);
        NodeGeometry.set(region, 5, 16);
        var polygon = NodeGeometry.polygon(region);
        check(polygon.size() > region.polygon.size() && polygon.getFirst() != polygon.getLast(),
                "Concave polygon did not round both corners");
        check(PlannerTopology.simpleChain(polygon), "Adjacent rounded corners crossed the concave outline");
        var big = new CrowdData.Emitter("wide-turn", "line");
        big.path = List.of(p(0, 0), p(100, 0), p(100, 100), p(200, 100));
        NodeGeometry.set(big, 1, 64);
        var wide = NodeGeometry.path(big);
        near(wide.get(1)[0], 36);
        check(CrowdEdits.valid(big), "Large round radius is not accepted by storage");
        NodeGeometry.set(big, 2, 64);
        var paired = NodeGeometry.path(big);
        boolean hasMiddleStraight = false;
        for (int i = 0; i + 1 < paired.size(); i++) {
            double[] a = paired.get(i), b = paired.get(i + 1);
            if (Math.abs(a[0] - 100) < 1e-8 && Math.abs(b[0] - 100) < 1e-8 && b[2] - a[2] > 5.9) {
                hasMiddleStraight = true;
            }
        }
        check(hasMiddleStraight, "Wide neighboring arcs did not share the common edge safely");
        var legacy = new CrowdData.Emitter("old-rectangle", "region");
        check(NodeGeometry.polygon(legacy) == null, "Legacy rectangle should use its old area");
        NodeGeometry.set(legacy, 0, 1);
        check(NodeGeometry.polygon(legacy).size() > 4 && legacy.polygon == null, "Legacy rectangle did not round without migration");
        System.out.println("Node geometry regressions passed");
    }
}
