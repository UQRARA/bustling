package dev.bustling;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.phys.Vec3;

/** Height along a path or within the triangles of a polygon. */
final class LayoutSurface {
    private record Surface(List<double[]> nodes, List<int[]> triangles) {}
    private static final Map<CrowdData.Emitter, Surface> SURFACES = new WeakHashMap<>();

    private LayoutSurface() {}

    static void bounds(CrowdData.Emitter row) {
        var first = ForgeJdk.first(row.polygon);
        row.a = first.clone();
        row.b = first.clone();
        for (var point : row.polygon) {
            for (int axis = 0; axis < 3; axis++) {
                row.a[axis] = Math.min(row.a[axis], point[axis]);
                row.b[axis] = Math.max(row.b[axis], point[axis]);
            }
        }
    }

    static double height(CrowdData.Emitter row, double x, double z) {
        if (!row.isLine() && (row.polygon == null || row.polygon.isEmpty())) return row.a[1];
        if (!row.isLine() && !NodeGeometry.openBoundary(row)) {
            var nodes = NodeGeometry.polygon(row);
            var surface = SURFACES.get(row);
            if (surface == null || surface.nodes != nodes) {
                surface = new Surface(nodes, triangulatePolygon(nodes));
                SURFACES.put(row, surface);
            }
            for (int[] triangle : surface.triangles) {
                var a = nodes.get(triangle[0]);
                var b = nodes.get(triangle[1]);
                var c = nodes.get(triangle[2]);
                double area = cross(b[0] - a[0], b[2] - a[2], c[0] - a[0], c[2] - a[2]);
                if (Math.abs(area) < 1e-9) continue;
                double u = cross(x - a[0], z - a[2], c[0] - a[0], c[2] - a[2]) / area;
                double v = cross(b[0] - a[0], b[2] - a[2], x - a[0], z - a[2]) / area;
                if (u >= -1e-8 && v >= -1e-8 && u + v <= 1 + 1e-8) return a[1] + u * (b[1] - a[1]) + v * (c[1] - a[1]);
            }
        }
        var nearest = LayoutSegments.nearest(row, x, z);
        return nearest == null ? row.a[1] : nearest.y();
    }

    static double hitDistance(CrowdData.Emitter row, Vec3 point, boolean nearby) {
        if (row.isLine() || NodeGeometry.openBoundary(row)) {
            var edge = LayoutSegments.nearest(row, point.x, point.z);
            if (edge == null) return Double.POSITIVE_INFINITY;
            double width = row.isLine() ? Math.max(.5, row.width) * .5 : 0;
            double horizontal = Math.max(0, Math.sqrt(edge.distanceSquared()) - width);
            return hitDistance(horizontal, point.y - edge.y(), nearby);
        }
        boolean inside = CrowdBounds.inside(row, point.x, point.z, 0);
        double horizontal = 0;
        if (!inside) {
            var edge = LayoutSegments.nearest(row, point.x, point.z);
            if (edge == null) return Double.POSITIVE_INFINITY;
            horizontal = Math.sqrt(edge.distanceSquared());
        }
        return hitDistance(horizontal, point.y - height(row, point.x, point.z), nearby);
    }

    private static double hitDistance(double horizontal, double vertical, boolean nearby) {
        if (horizontal > (nearby ? 1.25 : 1e-6) || Math.abs(vertical) > (nearby ? 1.25 : 1.75)) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.hypot(horizontal, vertical);
    }

    static boolean previewFar(Vec3 camera, CrowdData.Emitter row) {
        double dx = axisGap(camera.x, row.a[0], row.b[0]);
        double dy = axisGap(camera.y, row.a[1], row.b[1]);
        double dz = axisGap(camera.z, row.a[2], row.b[2]);
        return dx * dx + dy * dy + dz * dz > 128 * 128;
    }

    private static double axisGap(double value, double a, double b) {
        return Math.max(0, Math.max(Math.min(a, b) - value, value - Math.max(a, b)));
    }

    static float renderHeight(double[] point) { return (float)(point[1] + .04); }

    private static List<int[]> triangulatePolygon(List<double[]> nodes) {
        var triangles = new java.util.ArrayList<int[]>();
        int count = nodes == null ? 0 : nodes.size();
        if (count < 3) return triangles;
        var indices = new java.util.ArrayList<Integer>(count);
        double area2 = 0;
        for (int i = 0; i < count; i++) {
            indices.add(i);
            double[] a = nodes.get(i), b = nodes.get((i + 1) % count);
            area2 += a[0] * b[2] - b[0] * a[2];
        }
        double sign = area2 >= 0 ? 1.0 : -1.0;
        while (indices.size() > 3) {
            boolean clipped = false;
            int m = indices.size();
            for (int i = 0; i < m; i++) {
                int i0 = indices.get((i + m - 1) % m);
                int i1 = indices.get(i);
                int i2 = indices.get((i + 1) % m);
                double[] a = nodes.get(i0), b = nodes.get(i1), c = nodes.get(i2);
                if (sign * cross(b[0] - a[0], b[2] - a[2], c[0] - b[0], c[2] - b[2]) <= 1e-9) continue;
                boolean empty = true;
                for (int j = 0; j < m; j++) {
                    int idx = indices.get(j);
                    if (idx == i0 || idx == i1 || idx == i2) continue;
                    double[] p = nodes.get(idx);
                    if (pointInTriangleXZ(p[0], p[2], a, b, c, sign)) { empty = false; break; }
                }
                if (!empty) continue;
                triangles.add(new int[]{i0, i1, i2});
                indices.remove(i);
                clipped = true;
                break;
            }
            if (!clipped) break;
        }
        if (indices.size() == 3) triangles.add(new int[]{indices.get(0), indices.get(1), indices.get(2)});
        return triangles;
    }

    private static boolean pointInTriangleXZ(double px, double pz, double[] a, double[] b, double[] c, double sign) {
        return sign * cross(b[0] - a[0], b[2] - a[2], px - a[0], pz - a[2]) >= -1e-9
                && sign * cross(c[0] - b[0], c[2] - b[2], px - b[0], pz - b[2]) >= -1e-9
                && sign * cross(a[0] - c[0], a[2] - c[2], px - c[0], pz - c[2]) >= -1e-9;
    }

    private static double cross(double ax, double az, double bx, double bz) { return ax * bz - az * bx; }
}
