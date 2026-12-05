package dev.bustling;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Persistent layout records that influence nearby crowds without emitting any actors. */
final class InfoPoints {
    static final int MAX_RADIUS = 64;
    static final int[] STAY_SECONDS = {5, 10, 30, 0};
    static final int UNREACHABLE_COLOR = 0xff777c;
    enum Type {
        INTEREST(0x8bd8a5), AVERSION(0xe98d91), GUIDE(0x9ebfff);

        private static final Type[] TYPES = values();
        final int color;
        private final String key;

        Type(int color) {
            this.color = color;
            key = name().toLowerCase(Locale.ROOT);
        }

        String key() { return key; }

        static Type fromKey(String key) {
            if (key == null || "dwell".equals(key)) return INTEREST;
            for (Type type : TYPES) if (type.key.equals(key)) return type;
            return null;
        }
    }

    private InfoPoints() {}

    static boolean isPoint(CrowdData.Emitter row) { return row != null && "point".equals(row.type); }
    static Type type(CrowdData.Emitter row) {
        Type type = Type.fromKey(row.pointType);
        return type == null ? Type.INTEREST : type;
    }
    static double weight(CrowdData.Emitter row) { return row.pointWeight == null ? .65 : row.pointWeight; }
    static double radius(CrowdData.Emitter row) { return row.pointRadius == null ? 8 : row.pointRadius; }
    static int stay(CrowdData.Emitter row) { return row.pointStay == null ? 5 : row.pointStay; }

    static CrowdData.Emitter create(String dimension, Vec3 position) {
        var row = new CrowdData.Emitter("point-" + UUID.randomUUID(), "point");
        row.type = "point";
        row.dim = dimension;
        row.a = new double[]{position.x, position.y, position.z};
        row.b = row.a.clone();
        row.count = 0;
        return row;
    }

    static boolean valid(CrowdData.Emitter row) {
        double strength = weight(row), distance = radius(row);
        return row.id.startsWith("point-") && row.count == 0 && row.subLevel == null && Arrays.equals(row.a, row.b)
                && CrowdTeams.of(row).isEmpty()
                && (row.path == null || row.path.isEmpty()) && (row.polygon == null || row.polygon.isEmpty())
                && (row.nodeRadii == null || row.nodeRadii.isEmpty()) && !NodeGeometry.openBoundary(row)
                && Type.fromKey(row.pointType) != null
                && Arrays.stream(STAY_SECONDS).anyMatch(seconds -> seconds == stay(row))
                && strength >= 0 && strength <= 1 && distance >= 1 && distance <= MAX_RADIUS;
    }

    static double hitDistance(CrowdData.Emitter row, Vec3 point) {
        double vertical = Math.abs(point.y - row.a[1]);
        double horizontal = Math.hypot(point.x - row.a[0], point.z - row.a[2]);
        return vertical <= 1.1 && horizontal <= .85 ? Math.hypot(vertical, horizontal) : Double.POSITIVE_INFINITY;
    }

    static boolean coveredBy(CrowdData.Emitter point, CrowdData.Emitter layout) {
        if (layout == null || !point.dim.equals(layout.dim) || layout.subLevel != null
                || PathBranches.owner(layout) != layout || CrowdRoster.requested(layout) <= 0
                || InfoPoints.isPoint(layout) || NodeGeometry.openBoundary(layout)) return false;
        boolean diffuser = DiffuserData.isDiffuser(layout);
        if ((!layout.enabled && !(diffuser && Boolean.TRUE.equals(layout.redstoneControlled)))
                || layout.isLine() && (layout.path == null || layout.path.size() < 2)) return false;
        var a = point.a;
        if (layout.isLine()) {
            double width = Math.max(.5, layout.width) * .5;
            for (var road : PathBranches.roads(layout)) {
                var edge = LayoutSegments.nearest(road, a[0], a[2], a[1] - 1.75, a[1] + 1.75);
                if (edge != null && edge.distanceSquared() <= width * width) return true;
            }
            return false;
        }
        if (!CrowdBounds.inside(layout, a[0], a[2], 0)) return false;
        if (diffuser) return Math.abs(a[1] - layout.a[1]) <= 2.5;
        return Double.isFinite(LayoutSurface.hitDistance(layout, new Vec3(a[0], a[1], a[2]), false));
    }
}
