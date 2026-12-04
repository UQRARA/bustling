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
