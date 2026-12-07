package dev.bustling;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;

public final class PathBranchRegression {
    private static final Gson JSON = new Gson();

    public static void main(String[] args) {
        verifyShoulder();
        var main = path("main", point(-12, 0), point(0, 0), point(12, 0));
        var spur = path("spur", point(0, 14), point(0, 2));
        require(PathBranches.detach(new PlannerLayout(main), 1, List.of(main, spur)) == -1,
                "ordinary interior node with two segments uses regular deletion");
        main.density = 9;
        main.speed = 2;
        main.width = 3.8;
        main.applyDensity();
        var link = PathBranches.join(new PlannerLayout(main), 1, new PlannerLayout(spur), 1);
        require(link != null, "interior/end pair accepted");
        link.parent().assign(main);
        link.child().assign(spur);
        CrowdData.EMITTERS.addAll(List.of(main, spur));
        PathBranches.normalize(CrowdData.EMITTERS);
        WorldSystem.invalidate();

        require(PathBranches.owner(spur) == main, "branch shares main settings");
        require(spur.width == main.width && spur.speed == main.speed, "settings inherited");
        require(PathBranches.population(main) == main.count + 5 && PathBranches.population(spur) == 0,
                "half-density branch allocated once, preserving odd-density fractions before rounding");
        require(PathBranches.inside(main, 0, 6, .3) && !PathBranches.inside(main, 6, 6, .3),
                "network includes branch but not the land between paths");
        require(PathBranches.segment(main, -1, 0, 0, 1, .3), "connected turn fits the network");
        require(PathBranches.insideTravelArea(main, 1.9, 9, .3) && !PathBranches.inside(main, 1.9, 9, .3),
                "branches use the parent's movement shoulder");
        var branchPoint = InfoPoints.create(main.dim, new net.minecraft.world.phys.Vec3(0, 64, 6));
        var aboveBranch = InfoPoints.create(main.dim, new net.minecraft.world.phys.Vec3(0, 68, 6));
        require(PointCoverage.reachable(branchPoint) && !PointCoverage.reachable(aboveBranch),
                "connected branch is covered by the emitting parent at the correct elevation");
        var branchFormation = PathBranches.create(main, 0);
        require(PathBranches.positionFormation(main, branchFormation, PathBranches.formationLength(main) - 2) == spur
                && PathBranches.at(main, branchFormation, branchFormation.progress)[2] > 5,
                "formation sampling extends to linked routes");

        boolean entered = false, followedMain = false;
        for (int index = 0; index < 36; index++) {
            double[] result = walk(main, index, -6, 0, 1, 110);
            entered |= result[1] > 3;
            followedMain |= result[0] > 3;
        }
        require(entered && followedMain, "individuals choose both main road and branch");
        var returned = walk(main, 21, 0, 5, -1, 100);
        require(Math.abs(returned[0]) > 3, "individual from branch can continue on the main road");

        var saved = JSON.toJson(spur);
        var restored = JSON.fromJson(saved, CrowdData.Emitter.class);
        require(restored.branchAt.equals(spur.branchAt), "branch relation persisted");
        var edited = new PlannerLayout(main);
        require(edited.add(0, point(-18, 0)) && edited.move(2, point(1, 0)), "edit around and move junction");
        edited.assign(main);
        PathBranches.normalize(CrowdData.EMITTERS);
        require(spur.path.getFirst()[0] == 1, "branch follows moved main node");
        var secondSpur = path("spur-two", point(1, 0), point(1, -10));
        var joined = PathBranches.join(new PlannerLayout(main), 2, new PlannerLayout(secondSpur), 0);
        require(joined != null, "one junction can host multiple branches");
        joined.parent().assign(main);
        joined.child().assign(secondSpur);
        CrowdData.EMITTERS.add(secondSpur);
        var detached = new PlannerLayout(main);
        int before = detached.nodes.size();
        require(PathBranches.detach(detached, 2, CrowdData.EMITTERS) == 2 && detached.nodes.size() == before,
                "first deletion detaches every branch at the junction and retains the selected node");
        detached.assign(main);
        PathBranches.normalize(CrowdData.EMITTERS);
        WorldSystem.invalidate();
        require(spur.branchAt == null && secondSpur.branchAt == null && PathBranches.owner(spur) == spur,
                "detached paths and their points are preserved");
        edited = new PlannerLayout(main);
        require(PathBranches.detach(edited, 2, CrowdData.EMITTERS) == -1
                && edited.removeNode(2) == PlannerLayout.Removal.REMOVED, "next deletion removes the original node");
        edited.assign(main);
        PathBranches.normalize(CrowdData.EMITTERS);
        WorldSystem.invalidate();
        require(spur.branchAt == null && PathBranches.owner(spur) == spur, "removed junction detaches existing spur");

        CrowdData.EMITTERS.clear();
        WorldSystem.invalidate();
        var loop = path("loop", point(0, 0), point(8, 0), point(8, 8), point(0, 8), point(0, 0));
        var loopSpur = path("loop-spur", point(8, 0), point(14, 0));
        var loopLink = PathBranches.join(new PlannerLayout(loop), 1, new PlannerLayout(loopSpur), 0);
        require(loopLink != null, "closed main road accepts a branch");
        loopLink.parent().assign(loop);
        loopLink.child().assign(loopSpur);
        CrowdData.EMITTERS.addAll(List.of(loop, loopSpur));
        PathBranches.normalize(CrowdData.EMITTERS);
        WorldSystem.invalidate();
        require(NodeGeometry.closed(loop) && PathBranches.owner(loopSpur) == loop, "loop remains closed");
        var reconnect = PathBranches.join(new PlannerLayout(loop), 2, new PlannerLayout(loopSpur), 1);
        require(reconnect != null, "outer endpoint can reconnect to the same road network");
        reconnect.parent().assign(loop);
        reconnect.child().assign(loopSpur);
        PathBranches.normalize(CrowdData.EMITTERS);
        WorldSystem.invalidate();
        require(loopSpur.branchEndAt != null && PlannerTopology.same(loopSpur.path.getLast(), loop.path.get(2)),
                "joined second endpoint followed its junction");
        require(PathBranches.roads(loop).size() == 2 && CrowdEdits.valid(loopSpur),
                "crossover retains one shared road network and a valid save record");
        String farLink = loopSpur.branchEndAt;
        var disconnect = new PlannerLayout(loop);
        require(PathBranches.detach(disconnect, 1, CrowdData.EMITTERS) == 1, "disconnect the first crossover junction");
        disconnect.assign(loop);
        PathBranches.normalize(CrowdData.EMITTERS);
        WorldSystem.invalidate();
        require(farLink.equals(loopSpur.branchAt) && loopSpur.branchEndAt == null
                && PlannerTopology.same(loopSpur.path.getFirst(), loop.path.get(2)),
                "crossover keeps its other connection after first junction is disconnected");
        System.out.println("Path branch topology, inheritance, graph movement and persistence passed");
    }

    private static void verifyShoulder() {
        var row = path("shoulder", point(0, 0), point(40, 0));
        row.width = 5;
        require(PathBranches.shoulderWidth(row) == 1, "five blocks reserve one on each flank");
        require(!PathBranches.travelSegment(row, 20, 2, 20, 3.1, .3, false)
                && PathBranches.travelSegment(row, 20, 2, 20, 3.1, .3, true), "only avoidance can enter the shoulder");
        require(PathBranches.travelSegment(row, 20, -3.1, 20, -2, .3, false), "ordinary movement can return from the shoulder");
        require(!PathBranches.insideTravelArea(row, -3.1, 0, .3), "shoulders extend the sides of an open road");
        row.width = 10;
        require(PathBranches.shoulderWidth(row) == 2 && PathBranches.insideTravelArea(row, 20, -6.65, .3)
                && !PathBranches.insideTravelArea(row, 20, 6.8, .3), "ten blocks reserve exactly two per flank");
        for (int i = 0; i < 64; i++) {
            var seed = PathBranches.spawn(row, i, .3);
            require(PathBranches.inside(row, seed[0], seed[2], .3), "spawn remains in the displayed route");
        }
    }

    private static double[] walk(CrowdData.Emitter row, int index, double x, double z, int direction, int steps) {
        var flow = PathBranches.create(row, index);
        flow.lane = 0;
        flow.direction = direction;
        PathBranches.attach(row, flow, x, 64, z);
        for (int step = 0; step < steps; step++) {
            var velocity = PathBranches.velocity(row, flow, x, z, .3);
            double nx = x + velocity[0] / 20, nz = z + velocity[1] / 20;
            require(PathBranches.segment(row, x, z, nx, nz, .3), "continuous route remains in the network");
            PathBranches.moved(row, flow, nx, nz, Math.hypot(nx - x, nz - z));
            x = nx;
            z = nz;
        }
        return new double[]{x, z};
    }

    private static CrowdData.Emitter path(String id, double[]... points) {
        var row = new CrowdData.Emitter(id, "line");
        row.path = new ArrayList<>(List.of(points));
        row.a = points[0].clone();
        row.b = points[points.length - 1].clone();
        row.applyDensity();
        return row;
    }

    private static double[] point(double x, double z) { return new double[]{x, 64, z}; }

    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }
}
