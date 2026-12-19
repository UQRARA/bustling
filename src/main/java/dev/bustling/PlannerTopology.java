package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

final class PlannerTopology {
    private PlannerTopology() {}

    record Chain(List<double[]> points, Map<Integer, Double> radii, Map<Integer, String> junctions) {
        void apply(PlannerLayout layout, boolean closed) { layout.replace(points, radii, junctions, closed); }
    }

    static Chain arc(PlannerLayout layout, int start, int count, boolean reverse) {
        var points = new ArrayList<double[]>(count);
        var radii = new HashMap<Integer, Double>();
        var junctions = new HashMap<Integer, String>();
        for (int i = 0; i < count; i++) {
            int index = Math.floorMod(start + (reverse ? -i : i), layout.nodes.size());
            points.add(layout.nodes.get(index).clone());
            Double radius = layout.radii.get(index);
            if (radius != null) radii.put(i, radius);
            String junction = layout.junctions.get(index);
            if (junction != null) junctions.put(i, junction);
        }
        return new Chain(points, radii, junctions);
    }

    static Chain join(PlannerLayout first, int a, PlannerLayout second, int b) {
        Chain left = arc(first, a == 0 ? first.nodes.size() - 1 : 0, first.nodes.size(), a == 0);
        Chain right = arc(second, b, second.nodes.size(), b != 0);
        var points = new ArrayList<>(left.points);
        var radii = new HashMap<>(left.radii);
        var junctions = new HashMap<>(left.junctions);
        boolean sameEnd = same(ForgeJdk.last(left.points), ForgeJdk.first(right.points));
        int start = sameEnd ? 1 : 0;
        int offset = points.size() - start;
        points.addAll(right.points.subList(start, right.points.size()));
        right.radii.forEach((index, radius) -> radii.merge(offset + index, radius, Math::max));
        right.junctions.forEach((index, tag) -> junctions.putIfAbsent(offset + index, tag));
        return new Chain(points, radii, junctions);
    }

    static boolean same(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[2] - b[2]) < .05 && Math.abs(a[1] - b[1]) < .05;
    }

    static boolean simpleChain(List<double[]> points) {
        if (points.size() < 2) return false;
        var coordinates = new HashSet<List<Double>>();
        for (double[] point : points) if (!coordinates.add(List.of(point[0], point[2]))) return false;
        for (int i = 0; i + 1 < points.size(); i++) {
            for (int j = i + 2; j + 1 < points.size(); j++) {
                if (intersects(points.get(i), points.get(i + 1), points.get(j), points.get(j + 1))) return false;
            }
        }
        return true;
    }

    static boolean intersects(double[] a, double[] b, double[] c, double[] d) {
        double u = orientation(a, b, c), v = orientation(a, b, d);
        double w = orientation(c, d, a), x = orientation(c, d, b);
        if (u * v < 0 && w * x < 0) return true;
        double epsilon = 1e-8;
        return Math.abs(u) < epsilon && onSegment(c, a, b)
                || Math.abs(v) < epsilon && onSegment(d, a, b)
                || Math.abs(w) < epsilon && onSegment(a, c, d)
                || Math.abs(x) < epsilon && onSegment(b, c, d);
    }

    private static boolean onSegment(double[] p, double[] a, double[] b) {
        return p[0] >= Math.min(a[0],b[0]) && p[0] <= Math.max(a[0],b[0])
                && p[2] >= Math.min(a[2],b[2]) && p[2] <= Math.max(a[2],b[2]);
    }

    private static double orientation(double[] a, double[] b, double[] c) {
        return (b[0]-a[0]) * (c[2]-a[2]) - (b[2]-a[2]) * (c[0]-a[0]);
    }
}
