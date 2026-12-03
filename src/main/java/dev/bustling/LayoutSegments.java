package dev.bustling;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Picks the displayed segment and reports its corresponding control edge. */
final class LayoutSegments {
    private static final PlannerDashes.Range WHOLE = new PlannerDashes.Range(0, 1);
    record Hit(int edge, double x, double y, double z, double distanceSquared, double depth) {
        double[] point() { return new double[]{x, y, z}; }
    }

    private LayoutSegments() {}

    static List<double[]> contour(CrowdData.Emitter layout) {
        var outline = layout.isLine() ? NodeGeometry.path(layout) : NodeGeometry.polygon(layout);
        return outline == null ? NodeGeometry.controls(layout) : outline;
    }

    private static int segmentCount(CrowdData.Emitter layout, List<double[]> points) {
        return points.size() - (layout.isLine() || NodeGeometry.openBoundary(layout) ? 1 : 0);
    }

    static Hit nearest(CrowdData.Emitter layout, double x, double z) {
        return nearest(layout, x, z, Double.POSITIVE_INFINITY);
    }

    static PlannerDashes.Range below(double[] a, double[] b, double ceiling) {
        if (a[1] <= ceiling && b[1] <= ceiling) return WHOLE;
        if (a[1] > ceiling && b[1] > ceiling) return null;
        return PlannerDashes.clipHeight(WHOLE, a[1], b[1], Double.NEGATIVE_INFINITY, ceiling);
    }

    static Hit nearest(CrowdData.Emitter layout, double x, double z, double ceiling) {
        return nearest(layout, x, z, Double.NEGATIVE_INFINITY, ceiling);
    }

    static Hit nearest(CrowdData.Emitter layout, double x, double z, double floor, double ceiling) {
        var points = contour(layout);
        if (points.size() < 2) return null;
        Hit best = null;
        for (int i = 0; i < segmentCount(layout, points); i++) {
            var a = points.get(i);
            var b = points.get((i + 1) % points.size());
            var range = floor == Double.NEGATIVE_INFINITY ? below(a, b, ceiling)
                    : PlannerDashes.clipHeight(WHOLE, a[1], b[1], floor, ceiling);
            if (range == null) continue;
            double sx = b[0] - a[0], sz = b[2] - a[2], lengthSquared = sx * sx + sz * sz;
            if (lengthSquared < 1e-8) continue;
            double t = ForgeJdk.clamp(((x - a[0]) * sx + (z - a[2]) * sz) / lengthSquared, range.start(), range.end());
            double px = a[0] + sx * t, pz = a[2] + sz * t;
            double py = a[1] + (b[1] - a[1]) * t;
            double dx = x - px, dz = z - pz;
            double distance = dx * dx + dz * dz;
            if (best == null || distance < best.distanceSquared || distance == best.distanceSquared && py > best.y) {
                best = new Hit(NodeGeometry.controlEdge(points, i), px, py, pz, distance, 0);
            }
        }
        return best;
    }

    static Hit aim(CrowdData.Emitter layout, Vec3 eye, Vec3 direction, double reach, double tolerance) {
        var points = contour(layout);
        if (points.size() < 2) return null;
        Hit best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        double limit = tolerance * tolerance;
        for (int i = 0; i < segmentCount(layout, points); i++) {
            var a = points.get(i);
            var b = points.get((i + 1) % points.size());
            double ax = a[0] - eye.x, ay = a[1] + .08 - eye.y, az = a[2] - eye.z;
            double sx = b[0] - a[0], sy = b[1] - a[1], sz = b[2] - a[2];
            double depth = direction.x * ax + direction.y * ay + direction.z * az;
            double advance = direction.x * sx + direction.y * sy + direction.z * sz;
            double endDepth = depth + advance;
            if (Math.max(depth, endDepth) <= 0 || Math.min(depth, endDepth) > reach) continue;
            double min = 0, max = 1;
            if (advance > 0) {
                min = Math.max(0, -depth / advance);
                max = Math.min(1, (reach - depth) / advance);
            } else if (advance < 0) {
                min = Math.max(0, (reach - depth) / advance);
                max = Math.min(1, -depth / advance);
            }
            double width = sx * sx + sy * sy + sz * sz - advance * advance;
            double t = width > 1e-8
                    ? ForgeJdk.clamp((depth * advance - ax * sx - ay * sy - az * sz) / width, min, max)
                    : advance >= 0 ? min : max;
            double hitDepth = depth + advance * t;
            double dx = ax + sx * t - direction.x * hitDepth;
            double dy = ay + sy * t - direction.y * hitDepth;
            double dz = az + sz * t - direction.z * hitDepth;
            double distance = dx * dx + dy * dy + dz * dz;
            double score = distance + hitDepth * 1e-5;
            if (distance <= limit && score < bestScore) {
                bestScore = score;
                best = new Hit(NodeGeometry.controlEdge(points, i), a[0] + sx * t, a[1] + sy * t,
                        a[2] + sz * t, distance, hitDepth);
            }
        }
        return best;
    }
}
