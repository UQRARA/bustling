package dev.bustling;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Persistent layout records that influence nearby crowds without emitting any actors. */
final class InfoPoints {
    static final int MAX_RADIUS = 64;
    static final int MAX_SPAWN_COUNT = 64;
    static final int[] STAY_SECONDS = {5, 10, 30, 0};
    static final int UNREACHABLE_COLOR = 0xff777c;
    enum Type {
        INTEREST(0x8bd8a5), AVERSION(0xe98d91), GUIDE(0x9ebfff), SPAWN(0xb87cf6), WAYPOINT(0xf2f4f8);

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

    enum SpawnMode {
        IDLE("idle"), STANDARD("standard"), ROUTE("route");

        private static final SpawnMode[] MODES = values();
        private final String key;

        SpawnMode(String key) { this.key = key; }

        String key() { return key; }

        static SpawnMode fromKey(String key) {
            if (key == null) return STANDARD;
            for (SpawnMode mode : MODES) if (mode.key.equals(key)) return mode;
            return null;
        }
    }

    private InfoPoints() {}

    static boolean isPoint(CrowdData.Emitter row) { return row != null && "point".equals(row.type); }
    static Type type(CrowdData.Emitter row) {
        Type type = Type.fromKey(row.pointType);
        return type == null ? Type.INTEREST : type;
    }
    static boolean isSpawn(CrowdData.Emitter row) { return isPoint(row) && type(row) == Type.SPAWN; }
    static boolean isWaypoint(CrowdData.Emitter row) { return isPoint(row) && type(row) == Type.WAYPOINT; }
    static double weight(CrowdData.Emitter row) { return row.pointWeight == null ? .65 : row.pointWeight; }
    static double radius(CrowdData.Emitter row) { return row.pointRadius == null ? 8 : row.pointRadius; }
    static int stay(CrowdData.Emitter row) { return row.pointStay == null ? 5 : row.pointStay; }
    static double yawDegrees(CrowdData.Emitter row) {
        double raw = row.pointYaw == null || !Double.isFinite(row.pointYaw) ? 0 : row.pointYaw;
        double normalized = raw % 360;
        return normalized < 0 ? normalized + 360 : normalized;
    }
    static double yawRadians(CrowdData.Emitter row) { return Math.toRadians(yawDegrees(row)); }
    static int spawnCount(CrowdData.Emitter row) { return row.spawnCount == null ? 1 : row.spawnCount; }
    static SpawnMode spawnMode(CrowdData.Emitter row) {
        SpawnMode mode = SpawnMode.fromKey(row.spawnMode);
        return mode == null ? SpawnMode.STANDARD : mode;
    }
    static boolean validChain(String chain) {
        return chain != null && chain.length() == 1 && chain.charAt(0) >= 'A' && chain.charAt(0) <= 'Z';
    }
    static String waypointChain(CrowdData.Emitter row) {
        return validChain(row.waypointChain) ? row.waypointChain : null;
    }
    static int waypointOrder(CrowdData.Emitter row) { return row.waypointOrder == null ? 0 : row.waypointOrder; }
    static boolean waypointClosed(CrowdData.Emitter row) { return Boolean.TRUE.equals(row.waypointClosed); }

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
        Type type = Type.fromKey(row.pointType);
        boolean baseValid = row.id.startsWith("point-") && row.count == 0 && row.subLevel == null && Arrays.equals(row.a, row.b)
                && CrowdTeams.of(row).isEmpty()
                && (row.path == null || row.path.isEmpty()) && (row.polygon == null || row.polygon.isEmpty())
                && (row.nodeRadii == null || row.nodeRadii.isEmpty()) && !NodeGeometry.openBoundary(row)
                && type != null
                && Arrays.stream(STAY_SECONDS).anyMatch(seconds -> seconds == stay(row))
                && strength >= 0 && strength <= 1 && distance >= 1 && distance <= MAX_RADIUS
                && (row.pointYaw == null || Double.isFinite(row.pointYaw) && row.pointYaw >= -360 && row.pointYaw <= 360)
                && (row.spawnCount == null || row.spawnCount >= 1 && row.spawnCount <= MAX_SPAWN_COUNT)
                && (row.spawnMode == null || SpawnMode.fromKey(row.spawnMode) != null)
                && (row.spawnTarget == null || row.spawnTarget.length() <= 320)
                && (row.waypointChain == null || validChain(row.waypointChain))
                && (row.waypointOrder == null || row.waypointOrder >= 1 && row.waypointOrder <= 512)
                && (row.waypointClosed == null || type == Type.WAYPOINT);
        if (!baseValid) return false;
        if (type == Type.WAYPOINT) return validChain(row.waypointChain) && row.waypointOrder != null && row.waypointOrder >= 1;
        return true;
    }

    static double hitDistance(CrowdData.Emitter row, Vec3 point) {
        double vertical = Math.abs(point.y - row.a[1]);
        double horizontal = Math.hypot(point.x - row.a[0], point.z - row.a[2]);
        return vertical <= 1.1 && horizontal <= .85 ? Math.hypot(vertical, horizontal) : Double.POSITIVE_INFINITY;
    }

    static boolean coveredBy(CrowdData.Emitter point, CrowdData.Emitter layout) {
        if (layout == null || !point.dim.equals(layout.dim) || layout.subLevel != null
                || PathBranches.owner(layout) != layout || CrowdRoster.requested(layout) <= 0
                || InfoPoints.isPoint(layout) || NodeGeometry.openBoundary(layout) || NodeGeometry.inverted(layout)) return false;
        boolean diffuser = DiffuserData.isDiffuser(layout);
        if (!layout.enabled && !(diffuser && Boolean.TRUE.equals(layout.redstoneControlled))) return false;
        return containsGeometry(point, layout);
    }

    static boolean containsGeometry(CrowdData.Emitter point, CrowdData.Emitter layout) {
        if (layout == null || !point.dim.equals(layout.dim) || layout.subLevel != null
                || PathBranches.owner(layout) != layout
                || InfoPoints.isPoint(layout) || NodeGeometry.openBoundary(layout) || NodeGeometry.inverted(layout)) return false;
        boolean diffuser = DiffuserData.isDiffuser(layout);
        if (layout.isLine() && (layout.path == null || layout.path.size() < 2)) return false;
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
