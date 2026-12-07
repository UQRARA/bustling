package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

public final class PointNavigationRegression {
    public static void main(String[] args) {
        var row = new CrowdData.Emitter("point-regression-road", "line");
        row.dim = "minecraft:overworld";
        row.a = new double[]{-15, 64, 0};
        row.b = new double[]{15, 64, 0};
        row.path = new ArrayList<>(List.of(row.a, row.b));
        row.width = 24;
        row.count = 30;
        var interest = point(InfoPoints.Type.INTEREST);
        var aversion = point(InfoPoints.Type.AVERSION);
        var guide = point(InfoPoints.Type.GUIDE);
        var level = new ClientLevel();

        CrowdData.EMITTERS = new ArrayList<>(List.of(row, interest));
        PointInfluence.refresh(level, 1);
        var visit = new PointInfluence.Visit();
        var target = PointInfluence.destination(row, 11, -4.5, 64, 0, .30, 100, visit, true, 0, 0);
        require(target != null && target.point() == interest && visit.activeForStanding(100),
                "100-weight interest invites an idle person from within reach");
        require(Math.hypot(target.x(), target.z()) > 1, "use a destination around the point");
        visit.stop(140);
        require(PointInfluence.destination(row, 11, target.x(), 64, target.z(), .3, 210, visit, true, 0, 0) == target,
                "hold the destination through the configured visit");
        require(PointInfluence.destination(row, 11, target.x(), 64, target.z(), .3, 241, visit, true, 0, 0) == null,
                "release the route after the visit");

        CrowdData.EMITTERS = new ArrayList<>(List.of(row, aversion));
        PointInfluence.refresh(level, 2);
        require(PointInfluence.blocks(row, -6, 64, 0, 6, 0, .3), "crossing the exclusion circle is blocked");
        require(!PointInfluence.blocks(row, -6, 64, 5.6, 6, 5.6, .3), "route can pass around the circle");
        require(!PointInfluence.blocks(row, -6, 68, 0, 6, 0, .3), "other levels are unaffected");
        require(!PointInfluence.blocks(row, -2, 64, 0, -3, 0, .3), "walking outward from inside stays possible");
        require(PointInfluence.blocks(row, -2, 64, 0, -1, 0, .3), "walking deeper into the circle is rejected");

        var left = PointInfluence.guide(row, guide, -5.5, -1.6, .3, 1, 0);
        var right = PointInfluence.guide(row, guide, -5.5, 1.6, .3, 1, 0);
        require(left != null && right != null && left.x() > 5 && right.x() > 5, "guide target lies on the far side");
        require(left.z() == -1.6 && right.z() == 1.6, "guide retains established lanes");
        var nearMiss = PointInfluence.guide(row, guide, -2, 5.6, .3, 1, 0);
        require(nearMiss != null && nearMiss.x() > 0 && nearMiss.z() < 5.6, "nearby paths receive a forward correction");
        require(PointInfluence.guide(row, guide, 1.5, 0, .3, 1, 0) == null, "do not turn somebody back into the guide");

        // Waypoints A-Z cap, reindexing, and Spawn Point quota + route tests
        row.appearance = "entity";
        var villager = new CrowdData.Emitter.MobWeight("minecraft:villager", .5, "", "Villager");
        var husk = new CrowdData.Emitter.MobWeight("minecraft:husk", .5, "", "Husk");
        row.mobs.addAll(List.of(villager, husk));
        var team = new CrowdTeams.Team(CrowdTeams.Mode.WEDGE, List.of(CrowdTeams.ObjectKey.of(husk))).withPopulation(2, 5);
        row.teams = List.of(team);
        row.count = 4; // regular = 4, team = 2 * 5 = 10 -> total = 14
        CrowdData.EMITTERS = new ArrayList<>(List.of(row));
        WorldSystem.invalidate();
        for (int i = 0; i < 26; i++) {
            String letter = SpawnPoints.nextFreeChain(row, "minecraft:overworld");
            require(letter != null && letter.equals(String.valueOf((char)('A' + i))), "allocate letters A-Z sequentially");
            var wp = point(InfoPoints.Type.WAYPOINT);
            wp.a = new double[]{i * .2, 64, 0};
            wp.b = wp.a.clone();
            wp.waypointChain = letter;
            wp.waypointOrder = 1;
            require(InfoPoints.valid(wp), "waypoint record is valid");
            CrowdData.EMITTERS.add(wp);
        }
        require(SpawnPoints.nextFreeChain(row, "minecraft:overworld") == null, "limit to 26 letter chains per layout");
        // Append A2, A3, then remove A2 and verify reindexing to A1, A2
        var a2 = point(InfoPoints.Type.WAYPOINT);
        a2.a = new double[]{4, 64, 0}; a2.b = a2.a.clone(); a2.waypointChain = "A"; a2.waypointOrder = 2;
        var a3 = point(InfoPoints.Type.WAYPOINT);
        a3.a = new double[]{8, 64, 0}; a3.b = a3.a.clone(); a3.waypointChain = "A"; a3.waypointOrder = 3;
        CrowdData.EMITTERS.addAll(List.of(a2, a3));
        CrowdData.EMITTERS.remove(a2);
        SpawnPoints.reindexChain(row, "minecraft:overworld", "A");
        require(InfoPoints.waypointOrder(a3) == 2 && SpawnPoints.waypoints(row, "minecraft:overworld", "A").size() == 2,
                "deleting a middle waypoint reindexes remaining chain cleanly");

        var soloSpawn = point(InfoPoints.Type.SPAWN);
        soloSpawn.a = new double[]{-6, 64, 2}; soloSpawn.b = soloSpawn.a.clone();
        soloSpawn.pointYaw = 90d;
        soloSpawn.spawnTarget = "mob:minecraft:villager||";
        soloSpawn.spawnCount = 2;
        soloSpawn.spawnMode = "route";
        soloSpawn.waypointChain = "A";
        var teamSpawn = point(InfoPoints.Type.SPAWN);
        teamSpawn.a = new double[]{6, 64, -2}; teamSpawn.b = teamSpawn.a.clone();
        teamSpawn.pointYaw = 180d;
        teamSpawn.spawnTarget = "team:1";
        teamSpawn.spawnCount = 1;
        teamSpawn.spawnMode = "idle";
        CrowdData.EMITTERS.addAll(List.of(soloSpawn, teamSpawn));
        WorldSystem.invalidate();
        require(CrowdRoster.requested(row) == 14, "spawn points deduct from existing area quota without inflating headcount");
        for (int idx = 0; idx < 5; idx++) {
            var a = SpawnPoints.assignment(row, idx);
            require(a != null && a.mode() == InfoPoints.SpawnMode.IDLE && a.point() == teamSpawn,
                    "first copy of team 1 is claimed by team spawn point");
        }
        require(SpawnPoints.assignment(row, 5) == null, "second copy of team 1 remains free in the area");
        for (int idx = 10; idx < 12; idx++) {
            var a = SpawnPoints.assignment(row, idx);
            require(a != null && a.mode() == InfoPoints.SpawnMode.ROUTE && a.waypoints().size() == 2
                    && !a.routeLoop() && CrowdRoster.pick(row, idx) == villager,
                    "solo spawn claims from regular slots and overrides model");
        }
        var s0 = SpawnPoints.assignment(row, 10);
        var s1 = SpawnPoints.assignment(row, 11);
        require(Math.abs((s0.x() + s1.x()) * .5 - soloSpawn.a[0]) < 1e-6
                && Math.abs((s0.z() + s1.z()) * .5 - soloSpawn.a[2]) < 1e-6,
                "multiple solo spawns center symmetrically around spawn point");

        // Verify waypoint resume (prepend), closed loop propagation, and SpawnPoints loop flag.
        var b1 = point(InfoPoints.Type.WAYPOINT);
        b1.a = new double[]{0, 64, 0}; b1.b = b1.a.clone(); b1.waypointChain = "A"; b1.waypointOrder = 3;
        CrowdData.EMITTERS.add(b1);
        SpawnPoints.setChainClosed(row, "minecraft:overworld", "A", true);
        WorldSystem.invalidate();
        require(SpawnPoints.isClosedChain(row, "minecraft:overworld", "A"), "3+ waypoints support closing into loop");
        require(SpawnPoints.assignment(row, 10).routeLoop(), "closed waypoint loop propagates to spawn assignment");
        var b0 = point(InfoPoints.Type.WAYPOINT);
        b0.a = new double[]{-2, 64, 0}; b0.b = b0.a.clone();
        SpawnPoints.insertAtFront(row, "minecraft:overworld", "A", b0);
        CrowdData.EMITTERS.add(b0);
        require(InfoPoints.waypointOrder(b0) == 1 && InfoPoints.waypointOrder(a3) == 3,
                "prepending waypoint shifts existing order cleanly");
        // Verify strict point isolation between separate layouts (A vs B vs unowned external).
        var rowB = new CrowdData.Emitter("point-regression-other", "line");
        rowB.dim = "minecraft:overworld";
        rowB.a = new double[]{40, 64, 30};
        rowB.b = new double[]{60, 64, 30};
        rowB.path = new ArrayList<>(List.of(rowB.a, rowB.b));
        rowB.width = 16;
        rowB.count = 10;
        var wpB1 = point(InfoPoints.Type.WAYPOINT);
        wpB1.a = new double[]{45, 64, 30}; wpB1.b = wpB1.a.clone();
        wpB1.waypointChain = "A"; wpB1.waypointOrder = 1;
        var wpB2 = point(InfoPoints.Type.WAYPOINT);
        wpB2.a = new double[]{55, 64, 30}; wpB2.b = wpB2.a.clone();
        wpB2.waypointChain = "A"; wpB2.waypointOrder = 2;
        var spawnB = point(InfoPoints.Type.SPAWN);
        spawnB.a = new double[]{42, 64, 30}; spawnB.b = spawnB.a.clone();
        spawnB.pointYaw = 90d;
        spawnB.spawnCount = 2;
        spawnB.spawnMode = "route";
        spawnB.waypointChain = "A";
        var unownedWp = point(InfoPoints.Type.WAYPOINT);
        unownedWp.a = new double[]{100, 64, 100}; unownedWp.b = unownedWp.a.clone();
        unownedWp.waypointChain = "B"; unownedWp.waypointOrder = 2;
        CrowdData.EMITTERS.addAll(List.of(rowB, wpB1, wpB2, spawnB, unownedWp));
        WorldSystem.invalidate();
        require(!SpawnPoints.availableChains(rowB, "minecraft:overworld").contains("Z"),
                "layout B does not see layout A's waypoint chains");
        require(!SpawnPoints.availableChains(row, "minecraft:overworld").contains("B")
                        || SpawnPoints.waypoints(row, "minecraft:overworld", "B").size() == 1,
                "layout A does not absorb external unowned waypoints into its own B chain");
        var wpBinB = SpawnPoints.waypoints(rowB, "minecraft:overworld", "A");
        require(wpBinB.size() == 2 && wpBinB.contains(wpB1) && wpBinB.contains(wpB2),
                "layout B's chain A is completely isolated from layout A's chain A");
        require(SpawnPoints.assignment(rowB, 0).waypoints().size() == 2
                        && Math.abs(SpawnPoints.assignment(rowB, 0).waypoints().getFirst()[0] - 45) < 1e-6,
                "spawn in layout B follows layout B's waypoints only");
        // Verify PointInfluence isolation between strip A and a nearby strip B whose point radius overlaps strip A.
        var nearRowB = new CrowdData.Emitter("point-regression-near-b", "line");
        nearRowB.dim = "minecraft:overworld";
        nearRowB.a = new double[]{19, 64, 0}; nearRowB.b = new double[]{27, 64, 0};
        nearRowB.path = new ArrayList<>(List.of(nearRowB.a, nearRowB.b));
        nearRowB.width = 4;
        nearRowB.count = 10;
        var foreignInterest = point(InfoPoints.Type.INTEREST);
        foreignInterest.a = new double[]{20, 64, 0}; foreignInterest.b = foreignInterest.a.clone();
        foreignInterest.pointRadius = 10.0;
        CrowdData.EMITTERS = new ArrayList<>(List.of(nearRowB, row, foreignInterest));
        WorldSystem.invalidate();
        PointInfluence.refresh(level, 99);
        var aVisit = new PointInfluence.Visit();
        var bVisit = new PointInfluence.Visit();
        require(PointCoverage.owner(foreignInterest) == nearRowB, "foreign interest belongs to layout B");
        require(PointInfluence.destination(row, 1, 14, 64, 0, .3, 100, aVisit, true, 0, 0) == null,
                "crowd in layout A ignores interest point owned by layout B");
        require(PointInfluence.destination(nearRowB, 1, 22, 64, 0, .3, 100, bVisit, true, 0, 0) != null,
                "crowd in layout B still uses its own interest point");
        require(InfoPoints.Type.SPAWN.color == 0xb87cf6, "spawn point color updated to purple");
        System.out.println("PASS point approach and dwell, aversion crossing and guide lanes");
    }

    private static CrowdData.Emitter point(InfoPoints.Type type) {
        var point = InfoPoints.create("minecraft:overworld", new Vec3(0, 64, 0));
        point.pointType = type.key();
        point.pointWeight = 1.0;
        point.pointRadius = 5.0;
        point.pointStay = 5;
        return point;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
