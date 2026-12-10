package dev.bustling;

import java.util.HashSet;
import java.util.List;

public final class CrowdRoutesRegression {
    public static void main(String[] args) {
        var start = new CrowdDetour.Point(-2.13, 64, -.83);
        var found = CrowdDetour.find(start, 2.8, -.83, CrowdRoutesRegression::oneBlockDoor, () -> true);
        check(!found.isEmpty() && found.getLast().x() > .9, "route goes through the offset one-block opening");
        check(found.stream().anyMatch(p -> p.x() >= 0 && p.x() <= 1 && Math.abs(p.z() - .5) <= .19),
                "narrow route samples the exact center of the opening");
        check(CrowdDetour.find(start, 2.8, -.83, (from, x, z) -> Double.NaN, () -> true).isEmpty(),
                "sealed area does not produce a direction or a route");
        var escape = CrowdDetour.escape(start, point -> Math.max(0, 2.4 - point.x()),
                CrowdRoutesRegression::oneBlockDoor, () -> true);
        check(!escape.isEmpty() && escape.getLast().x() >= 2.4,
                "aversion recovery finds an exit through an offset opening");
        for (var mode : CrowdTeams.Mode.values()) {
            for (int size = 1; size <= CrowdTeams.MAX_MEMBERS; size++) {
                var slots = CrowdTeams.slots(mode, size);
                int expected = mode == CrowdTeams.Mode.WANDER ? 0 : size;
                check(slots.size() == expected && new HashSet<>(slots).size() == expected, "unique formation slots");
                if (expected > 0) {
                    var followers = CrowdTeams.leaderSlots(CrowdTeams.pattern(mode, size));
                    check(followers.getFirst().equals(new CrowdTeams.Slot(0, 0)), "the front member is the anchor");
                    check(followers.stream().allMatch(slot -> slot.ahead() <= 0), "all slots stay level with or behind the leader");
                }
                for (int i = 0; i < slots.size(); i++) for (int j = 0; j < i; j++) {
                    var a = slots.get(i);
                    var b = slots.get(j);
                    check(Math.hypot(a.across() - b.across(), a.ahead() - b.ahead()) >= 1, "formation keeps body clearance");
                }
            }
        }
        check(CrowdTeams.reversible(CrowdTeams.slots(CrowdTeams.Mode.COLUMN, 4)), "single file can reverse without sweeping across a corridor");
        check(!CrowdTeams.reversible(CrowdTeams.slots(CrowdTeams.Mode.WEDGE, 4)), "a wedge keeps its front");
        var strip = new CrowdData.Emitter("qa-lanes", "line");
        strip.path = List.of(new double[]{0, 64, 0}, new double[]{20, 64, 0});
        strip.width = 1;
        double radius = NodeGeometry.bodyRadius(strip);
        double narrow = NodeGeometry.laneRoom(strip, radius);
        boolean left = false, right = false;
        for (int i = 0; i < 32; i++) {
            strip.width = 1;
            double tight = NodeGeometry.initialLane(strip, i);
            strip.width = 9;
            double wide = NodeGeometry.initialLane(strip, i);
            check(Math.abs(tight) <= narrow && Math.abs(wide) <= NodeGeometry.laneRoom(strip, radius), "lane centers keep body clearance");
            check(Math.signum(wide) == Math.signum(tight) && Math.abs(wide) >= Math.abs(tight) * 20, "wider strips scale each stable lane");
            left |= wide < -2;
            right |= wide > 2;
        }
        check(left && right, "wide strips use both sides");
        check(NodeGeometry.pathLength(strip) == 20 && !NodeGeometry.closed(strip), "formation length follows the real path geometry");
        strip.width = 5;
        double gap = CrowdTeams.gap(.9, radius);
        check(Math.abs(gap - .9 - 2 * radius) < 1e-9, "formation gaps gain one body width");
        var wedgeSlots = CrowdTeams.leaderSlots(CrowdTeams.pattern(CrowdTeams.Mode.WEDGE, CrowdTeams.WEDGE_SIZE));
        check(wedgeSlots.size() == 5 && wedgeSlots.stream().noneMatch(slot -> slot.ahead() < 0 && slot.across() == 0),
                "five-person wedge keeps only its two wings behind the leader");
        double lastSpawn = -10;
        for (int copy = 0; copy < 6; copy++) {
            double progress = CrowdTeams.spreadProgress(60, copy, 6, 0, 117 + copy);
            check(progress > copy * 10 && progress < (copy + 1) * 10 && progress - lastSpawn > 6,
                    "path teams use different portions of the route");
            lastSpawn = progress;
        }
        check(CrowdTeams.spreadProgress(60, 0, 6, 0, 117) != CrowdTeams.spreadProgress(60, 0, 6, 1, 117),
                "a blocked spawn can retry on another section");
        check(CrowdTeams.cadence(5) != CrowdTeams.cadence(6) && CrowdTeams.gaitOffset(5) != CrowdTeams.gaitOffset(6)
                && CrowdTeams.cadence(5) >= .94 && CrowdTeams.cadence(5) <= 1.06,
                "individual animation cadence and phase are subtly different and stable");
        var trail = new FormationTrail();
        trail.reset(0, 0, 0);
        for (int i = 1; i <= 10; i++) trail.advance(0, i * .2, 4);
        for (int i = 1; i <= 4; i++) trail.advance(i * .2, 2, 4);
        var follower = trail.slot(1.5, 0, 0);
        check(Math.abs(follower.x()) < .06 && follower.z() < 2 && Math.abs(follower.yaw()) < .25,
                "leader has turned while the follower is still on the entry leg");
        for (int i = 5; i <= 13; i++) trail.advance(i * .2, 2, 4);
        follower = trail.slot(1.5, 0, 0);
        check(follower.x() > .95 && Math.abs(follower.z() - 2) < .06 && Math.abs(follower.yaw() - Math.PI / 2) < .25,
                "the follower turns when it reaches the bend");
        var stopped = follower;
        trail.advance(2.6, 2, 4);
        check(trail.slot(1.5, 0, 0).equals(stopped), "turning in place does not move the followers' slot");
        double slotsAcross = NodeGeometry.laneRoom(strip, radius) / gap;
        check(CrowdTeams.fit(CrowdTeams.Mode.WEDGE, 16, slotsAcross, 8) >= 6, "wide strip can host a triangular wedge section");
        check(CrowdTeams.fit(CrowdTeams.Mode.DIAMOND, 16, slotsAcross, 8) == 9, "wide strip can host a complete diamond section");
        check(CrowdTeams.fit(CrowdTeams.Mode.COLUMN, 16, slotsAcross, 2) == 5, "short paths limit queue length");
        check(CrowdTeams.fit(CrowdTeams.Mode.DOUBLE_COLUMN, 16, narrow / gap, 6) == 1, "one-block strips cannot fit two people across");
        var wedge = CrowdTeams.fittedPattern(CrowdTeams.Mode.WEDGE, 12, slotsAcross);
        var diamond = CrowdTeams.fittedPattern(CrowdTeams.Mode.DIAMOND, 12, slotsAcross);
        check(wedge.slots().size() == 12 && diamond.slots().size() == 12 && !wedge.slots().equals(diamond.slots())
                && wedge.extent().across() <= slotsAcross && diamond.extent().across() <= slotsAcross,
                "keep a configured group intact while fitting distinct shapes to the normal strip");
        var villager = new CrowdData.Emitter.MobWeight("minecraft:villager", .25, "", "Villager");
        var pig = new CrowdData.Emitter.MobWeight("minecraft:pig", .25, "", "Pig");
        var cow = new CrowdData.Emitter.MobWeight("minecraft:cow", .5, "", "Cow");
        strip.mobs.addAll(List.of(villager, pig, cow));
        strip.appearance = "entity";
        strip.teams = List.of(new CrowdTeams.Team(CrowdTeams.Mode.DOUBLE_COLUMN, List.of(
                CrowdTeams.ObjectKey.of(villager), CrowdTeams.ObjectKey.of(pig))).withPopulation(2, 6).withShares(List.of(1d, 0d)));
        strip.count = 7;
        var roster = CrowdRoster.teams(strip).getFirst();
        check(CrowdRoster.requested(strip) == 19 && CrowdRoster.regularCount(strip) == 7 && roster.end() == 12,
                "exact copy counts and group size add independently to the standard density");
        for (int i = 0; i < 19; i++) check(CrowdRoster.pick(strip, i) == (i < 12 ? villager : cow),
                "group and ungrouped IDs use separate model weights");
        strip.count = 0;
        check(CrowdRoster.requested(strip) == 12 && CrowdRoster.regularCount(strip) == 0, "zero standard density keeps both configured groups");
        var roaming = new CrowdTeams.Team(CrowdTeams.Mode.WANDER, List.of(CrowdTeams.ObjectKey.of(pig))).withPopulation(1, 7);
        var defaultWedge = new CrowdTeams.Team(CrowdTeams.Mode.WEDGE, List.of(CrowdTeams.ObjectKey.of(villager)));
        var customWedge = defaultWedge.withPopulation(1, 8);
        check(defaultWedge.sizePerCopy() == 5 && customWedge.sizePerCopy() == 8
                && customWedge.withMode(CrowdTeams.Mode.WANDER).sizePerCopy() == 8,
                "wedge defaults to five when unset and supports custom member counts");
        strip.teams = List.of(roaming, customWedge, new CrowdTeams.Team(CrowdTeams.Mode.COLUMN, 3));
        strip.count = 10;
        WorldSystem.invalidate();
        check(CrowdRoster.requested(strip) == 25 && CrowdRoster.formationCount(strip) == 11,
                "environment reserves formed groups, including legacy columns, and budgets ordinary walkers separately");
        check(CrowdRoster.formationMember(strip, 10) && !CrowdRoster.formationMember(strip, 11)
                && !CrowdRoster.formationMember(strip, 18), "wandering groups and ungrouped actors are civilians");
        check(CrowdRoster.pick(strip, 1) == villager && CrowdRoster.pick(strip, 9) == cow && CrowdRoster.pick(strip, 12) == pig,
                "formation prefix keeps each roster's own weighted models");
        check(EnvironmentPopulation.daylight(0, .25, .9, .65, .22) == .25
                && EnvironmentPopulation.daylight(14_000, .25, .9, .65, .22) == .65
                && Math.abs(EnvironmentPopulation.precipitation(1, .8, .3) - .3) < 1e-8, "environment ratios use the configured anchors");
        System.out.println("PASS bounded city detours, one-block clearance, lane widths and distinct formations");
    }

    private static double oneBlockDoor(CrowdDetour.Point from, double x, double z) {
        for (int step = 0; step <= 20; step++) {
            double u = step / 20d;
            double px = from.x() + (x - from.x()) * u;
            double pz = from.z() + (z - from.z()) * u;
            if (px > -.3 && px < 1.3 && (pz < .30 || pz > .70)) return Double.NaN;
        }
        return 64;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
