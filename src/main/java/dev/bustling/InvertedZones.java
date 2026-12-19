package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Spatial cache, exclusion enforcement, active avoidance, and stripe geometry for inverted areas. */
final class InvertedZones {
    static final class Zone {
        final CrowdData.Emitter row;
        final String dimension;
        final List<double[]> contour;
        final double minX, maxX, minY, maxY, minZ, maxZ;

        Zone(CrowdData.Emitter row, List<double[]> contour) {
            this.row = row;
            this.dimension = row.dim;
            this.contour = contour;
            double x0 = Double.POSITIVE_INFINITY, x1 = Double.NEGATIVE_INFINITY;
            double y0 = Double.POSITIVE_INFINITY, y1 = Double.NEGATIVE_INFINITY;
            double z0 = Double.POSITIVE_INFINITY, z1 = Double.NEGATIVE_INFINITY;
            for (double[] p : contour) {
                x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]);
                y0 = Math.min(y0, p[1]); y1 = Math.max(y1, p[1]);
                z0 = Math.min(z0, p[2]); z1 = Math.max(z1, p[2]);
            }
            this.minX = x0; this.maxX = x1;
            this.minY = y0; this.maxY = y1;
            this.minZ = z0; this.maxZ = z1;
        }
    }

    private static final List<Zone> ZONES = new ArrayList<>();
    private static Level world;
    private static long revision = Long.MIN_VALUE;
    private static final double VERTICAL_TOLERANCE = 2.5;

    private InvertedZones() {}

    static void clear() {
        ZONES.clear();
        world = null;
        revision = Long.MIN_VALUE;
    }

    static List<Zone> buildZones(String dim, List<CrowdData.Emitter> emitters) {
        if (dim == null || emitters == null || emitters.isEmpty()) return List.of();
        var list = new ArrayList<Zone>();
        for (CrowdData.Emitter row : emitters) {
            if (!isInvertedZone(row) || row.subLevel != null) continue;
            if (row.dim != null && !row.dim.isBlank() && !dim.equals(row.dim)) continue;
            var contour = NodeGeometry.polygon(row);
            if (contour == null || contour.size() < 3) continue;
            list.add(new Zone(row, contour));
        }
        return list.isEmpty() ? List.of() : List.copyOf(list);
    }

    static Zone zoneAt(List<Zone> zones, CrowdData.Emitter owner, double x, double y, double z, double radius) {
        if (zones == null || zones.isEmpty() || owner != null && owner.subLevel != null) return null;
        Zone deepest = null;
        double best = 0;
        for (Zone zone : zones) {
            if (owner != null && owner.dim != null && zone.dimension != null && !owner.dim.equals(zone.dimension)) continue;
            double depth = penetrationDepth(zone, x, z, radius);
            if (depth > best && matchesHeight(zone, x, y, z)) {
                best = depth;
                deepest = zone;
            }
        }
        return deepest;
    }

    static boolean blocksMovement(List<Zone> zones, CrowdData.Emitter owner, double x, double y, double z, double radius) {
        return zoneAt(zones, owner, x, y, z, radius) != null;
    }

    static void refresh(Level level, long nextRevision) {
        if (level == world && revision == nextRevision) return;
        clear();
        world = level;
        revision = nextRevision;
        if (level == null) return;
        ZONES.addAll(buildZones(level.dimension().location().toString(), CrowdData.EMITTERS));
    }

    static boolean isInvertedZone(CrowdData.Emitter row) {
        return row != null && row.enabled && !row.isLine()
                && !NodeGeometry.openBoundary(row) && NodeGeometry.inverted(row);
    }

    private static boolean matchesHeight(Zone zone, double x, double y, double z) {
        if (y < zone.minY - VERTICAL_TOLERANCE || y > zone.maxY + VERTICAL_TOLERANCE) return false;
        double surface = LayoutSurface.height(zone.row, x, z);
        return !Double.isFinite(surface) || Math.abs(y - surface) <= VERTICAL_TOLERANCE + 1.0;
    }

    static double penetrationDepth(Zone zone, double x, double z, double radius) {
        if (x + radius < zone.minX || x - radius > zone.maxX
                || z + radius < zone.minZ || z - radius > zone.maxZ) return 0;
        double edgeDist = edgeDistance(zone.contour, x, z);
        if (pointInPolygon(zone.contour, x, z)) return edgeDist + radius;
        return Math.max(0, radius - edgeDist);
    }

    private static boolean pointInPolygon(List<double[]> polygon, double x, double z) {
        boolean inside = false;
        int n = polygon.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double[] a = polygon.get(i), b = polygon.get(j);
            if ((a[2] > z) != (b[2] > z) && x < (b[0] - a[0]) * (z - a[2]) / (b[2] - a[2]) + a[0]) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static double edgeDistance(List<double[]> polygon, double x, double z) {
        double best = Double.POSITIVE_INFINITY;
        int n = polygon.size();
        for (int i = 0; i < n; i++) {
            double[] a = polygon.get(i), b = polygon.get((i + 1) % n);
            double dx = b[0] - a[0], dz = b[2] - a[2];
            double len2 = dx * dx + dz * dz;
            double t = len2 < 1e-8 ? 0 : ForgeJdk.clamp(((x - a[0]) * dx + (z - a[2]) * dz) / len2, 0, 1);
            best = Math.min(best, Math.hypot(x - (a[0] + t * dx), z - (a[2] + t * dz)));
        }
        return best;
    }

    static Zone zoneAt(CrowdData.Emitter owner, double x, double y, double z, double radius) {
        if (ZONES.isEmpty() || owner != null && owner.subLevel != null) return null;
        Zone deepest = null;
        double best = 0;
        for (Zone zone : ZONES) {
            if (owner != null && owner.dim != null && zone.dimension != null && !owner.dim.equals(zone.dimension)) continue;
            double depth = penetrationDepth(zone, x, z, radius);
            if (depth > best && matchesHeight(zone, x, y, z)) {
                best = depth;
                deepest = zone;
            }
        }
        return deepest;
    }

    static boolean inside(CrowdData.Emitter owner, double x, double y, double z, double radius) {
        return zoneAt(owner, x, y, z, radius) != null;
    }

    static boolean nearby(CrowdData.Emitter owner, double x, double y, double z, double margin) {
        return zoneAt(owner, x, y, z, margin) != null;
    }

    static boolean blocksSpawn(CrowdData.Emitter owner, double x, double y, double z, double radius) {
        return zoneAt(owner, x, y, z, radius + 0.20) != null;
    }

    /** Hard barrier preventing entry into inverted zones while permitting trapped walkers to step strictly outward. */
    static boolean blocksStep(CrowdData.Emitter owner, double x, double y, double z, double nx, double nz, double radius) {
        return blocksStep(ZONES, owner, x, y, z, nx, nz, radius);
    }

    static boolean blocksStep(List<Zone> zones, CrowdData.Emitter owner, double x, double y, double z, double nx, double nz, double radius) {
        if (zones == null || zones.isEmpty() || owner != null && owner.subLevel != null) return false;
        double mx = (x + nx) * 0.5, mz = (z + nz) * 0.5;
        for (Zone zone : zones) {
            if (owner != null && owner.dim != null && zone.dimension != null && !owner.dim.equals(zone.dimension)) continue;
            if (!matchesHeight(zone, nx, y, nz) && !matchesHeight(zone, x, y, z)) continue;
            double dEnd = penetrationDepth(zone, nx, nz, radius);
            double dMid = penetrationDepth(zone, mx, mz, radius);
            double dMax = Math.max(dEnd, dMid);
            if (dMax <= 0) continue;
            double dStart = penetrationDepth(zone, x, z, radius);
            if (dStart <= 0 || dEnd >= dStart - 0.002) return true;
        }
        return false;
    }

    /** Compute nearest exit heading from inside or edge of an inverted zone. */
    static double outwardHeading(Zone zone, double x, double z, int seedIndex) {
        double bestDist = Double.POSITIVE_INFINITY;
        double outX = 0, outZ = 0;
        int n = zone.contour.size();
        for (int i = 0; i < n; i++) {
            double[] a = zone.contour.get(i), b = zone.contour.get((i + 1) % n);
            double dx = b[0] - a[0], dz = b[2] - a[2];
            double len2 = dx * dx + dz * dz;
            if (len2 < 1e-8) continue;
            double t = ForgeJdk.clamp(((x - a[0]) * dx + (z - a[2]) * dz) / len2, 0, 1);
            double px = a[0] + t * dx, pz = a[2] + t * dz;
            double ox = px - x, oz = pz - z;
            double d = Math.hypot(ox, oz);
            if (d < bestDist) {
                bestDist = d;
                if (d > 1e-5) {
                    boolean inside = pointInPolygon(zone.contour, x, z);
                    double sign = inside ? 1.0 : -1.0;
                    outX = (ox / d) * sign;
                    outZ = (oz / d) * sign;
                } else {
                    double len = Math.sqrt(len2);
                    double tx = dz / len, tz = -dx / len;
                    if (pointInPolygon(zone.contour, px + tx * 0.05, pz + tz * 0.05)) {
                        tx = -tx;
                        tz = -tz;
                    }
                    outX = tx;
                    outZ = tz;
                }
            }
        }
        return Math.hypot(outX, outZ) > 1e-5 ? Math.atan2(outX, outZ) : (seedIndex * 2.3999632297 % (Math.PI * 2.0));
    }

    /** True if any sample along horizontal segment (x,z)->(tx,tz) penetrates an inverted zone. */
    static boolean blocksSegment(CrowdData.Emitter owner, double x, double y, double z, double tx, double tz, double radius) {
        return blocksSegment(ZONES, owner, x, y, z, tx, tz, radius);
    }

    static boolean blocksSegment(List<Zone> zones, CrowdData.Emitter owner, double x, double y, double z, double tx, double tz, double radius) {
        if (zones == null || zones.isEmpty() || owner != null && owner.subLevel != null) return false;
        double len = Math.hypot(tx - x, tz - z);
        int samples = Math.max(2, (int)Math.ceil(len / 0.55));
        for (Zone zone : zones) {
            if (owner != null && owner.dim != null && zone.dimension != null && !owner.dim.equals(zone.dimension)) continue;
            if (!matchesHeight(zone, x, y, z) && !matchesHeight(zone, tx, y, tz)) continue;
            double pad = radius + 0.05;
            double segMinX = Math.min(x, tx) - pad, segMaxX = Math.max(x, tx) + pad;
            double segMinZ = Math.min(z, tz) - pad, segMaxZ = Math.max(z, tz) + pad;
            if (segMaxX < zone.minX || segMinX > zone.maxX || segMaxZ < zone.minZ || segMinZ > zone.maxZ) continue;
            for (int i = 1; i <= samples; i++) {
                double t = (double)i / samples;
                double sx = x + (tx - x) * t, sz = z + (tz - z) * t;
                if (penetrationDepth(zone, sx, sz, radius) > 0) return true;
            }
        }
        return false;
    }

    record Steering(double heading, int side) {}

    /** Suggest an avoidance tangent heading if current trajectory leads toward a nearby inverted zone. */
    static Double avoidHeading(CrowdData.Emitter owner, double x, double y, double z, double radius,
                              double vx, double vz, int seedIndex) {
        Steering s = steer(owner, x, y, z, radius, vx, vz, 0, seedIndex);
        return s == null ? null : s.heading();
    }

    /** Suggest a smooth, hysteretic tangent steering heading and perimeter side around nearby inverted zones. */
    static Steering steer(CrowdData.Emitter owner, double x, double y, double z, double radius,
                          double vx, double vz, int preferredSide, int seedIndex) {
        return steer(ZONES, owner, x, y, z, radius, vx, vz, preferredSide, seedIndex);
    }

    static Steering steer(List<Zone> zones, CrowdData.Emitter owner, double x, double y, double z, double radius,
                          double vx, double vz, int preferredSide, int seedIndex) {
        if (zones == null || zones.isEmpty() || owner != null && owner.subLevel != null) return null;
        double speed = Math.hypot(vx, vz);
        if (speed < 1e-4) return null;
        double ux = vx / speed, uz = vz / speed;
        double margin = radius + 0.45;
        Zone hitZone = null;
        for (double dist : new double[]{0.35, 0.90, 1.55}) {
            double sx = x + ux * dist, sz = z + uz * dist;
            for (Zone zone : zones) {
                if (owner != null && owner.dim != null && zone.dimension != null && !owner.dim.equals(zone.dimension)) continue;
                if (!matchesHeight(zone, sx, y, sz)) continue;
                if (penetrationDepth(zone, sx, sz, margin) > 0) {
                    hitZone = zone;
                    break;
                }
            }
            if (hitZone != null) break;
        }
        if (hitZone == null) return null;
        double out = outwardHeading(hitZone, x, z, seedIndex);
        double nx = Math.sin(out), nz = Math.cos(out);
        double movingOut = ux * nx + uz * nz;
        if (movingOut > 0.55 && penetrationDepth(hitZone, x, z, radius + 0.15) <= 0) return null;
        // Tangent T(side) = (-nz * side, +nx * side); dot(U, T) = side * (uz * nx - ux * nz).
        double aligned = uz * nx - ux * nz;
        int side = preferredSide != 0 ? (preferredSide > 0 ? 1 : -1)
                : (Math.abs(aligned) > 0.08 ? (aligned > 0 ? 1 : -1) : ((seedIndex & 1) == 0 ? 1 : -1));
        if (owner != null) {
            double probe = radius + 0.65;
            double px1 = x + (-nz * side + nx * 0.15) * probe;
            double pz1 = z + (nx * side + nz * 0.15) * probe;
            boolean ok1 = PathBranches.insideTravelArea(owner, px1, pz1, radius) && !blocksMovement(zones, owner, px1, y, pz1, radius);
            if (!ok1) {
                double px2 = x + (nz * side + nx * 0.15) * probe;
                double pz2 = z + (-nx * side + nz * 0.15) * probe;
                boolean ok2 = PathBranches.insideTravelArea(owner, px2, pz2, radius) && !blocksMovement(zones, owner, px2, y, pz2, radius);
                if (ok2) side = -side;
            }
        }
        double curDepth = penetrationDepth(hitZone, x, z, radius + 0.25);
        double pushOut = curDepth > 0 ? 0.35 : 0.08;
        double tx = -nz * side + nx * pushOut;
        double tz = nx * side + nz * pushOut;
        return new Steering(Math.atan2(tx, tz), side);
    }

    /** Push a candidate spawn point outside an enclosing inverted zone along shortest boundary exit, or null if impossible. */
    static double[] escapePoint(CrowdData.Emitter owner, double x, double y, double z, double radius) {
        return escapePoint(ZONES, owner, x, y, z, radius);
    }

    static double[] escapePoint(List<Zone> zones, CrowdData.Emitter owner, double x, double y, double z, double radius) {
        Zone zone = zoneAt(zones, owner, x, y, z, radius + 0.25);
        if (zone == null) return new double[]{x, z};
        double depth = penetrationDepth(zone, x, z, radius + 0.40);
        double heading = outwardHeading(zone, x, z, 0);
        double push = depth + 0.55;
        return new double[]{x + Math.sin(heading) * push, z + Math.cos(heading) * push};
    }

    /** Compute clipped 45-degree diagonal caution-stripe segments [x0, z0, x1, z1] inside a polygon XZ contour. */
    static List<double[]> diagonalStripesXZ(List<double[]> polygon, double spacing) {
        if (polygon == null || polygon.size() < 3 || spacing <= 0.05) return List.of();
        double minU = Double.POSITIVE_INFINITY, maxU = Double.NEGATIVE_INFINITY;
        for (double[] p : polygon) {
            double u = p[0] - p[2];
            minU = Math.min(minU, u);
            maxU = Math.max(maxU, u);
        }
        double span = maxU - minU;
        if (!Double.isFinite(span) || span < 1e-4) return List.of();
        double step = Math.max(spacing, span / 52.0);
        int n = polygon.size();
        var segments = new ArrayList<double[]>();
        double[] hits = new double[n];
        for (double u = Math.floor(minU / step) * step + step * 0.5; u < maxU; u += step) {
            int count = 0;
            for (int i = 0; i < n; i++) {
                double[] a = polygon.get(i), b = polygon.get((i + 1) % n);
                double ua = a[0] - a[2], ub = b[0] - b[2];
                // Half-open vertex rule avoids double-counting vertices on scanline
                if ((ua <= u && ub > u) || (ub <= u && ua > u)) {
                    double t = (u - ua) / (ub - ua);
                    double vx = a[0] + t * (b[0] - a[0]);
                    double vz = a[2] + t * (b[2] - a[2]);
                    hits[count++] = vx + vz;
                }
            }
            if (count < 2) continue;
            Arrays.sort(hits, 0, count);
            for (int i = 0; i + 1 < count; i += 2) {
                double v0 = hits[i], v1 = hits[i + 1];
                if (v1 - v0 < 0.15) continue;
                double x0 = 0.5 * (u + v0), z0 = 0.5 * (v0 - u);
                double x1 = 0.5 * (u + v1), z1 = 0.5 * (v1 - u);
                segments.add(new double[]{x0, z0, x1, z1});
            }
        }
        return segments;
    }
}
