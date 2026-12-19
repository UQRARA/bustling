package dev.bustling;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;
import java.util.function.ToDoubleFunction;

/** Bounded search for an actual exit when the usual short steering probes hit a wall. */
final class CrowdDetour {
    static final double PROBE_STEP = .5;
    private static final int RANGE = 11;
    private static final int MAX_VISITS = 64;
    private static final int[][] DIRECTIONS = {{1,0}, {-1,0}, {0,1}, {0,-1}, {1,1}, {1,-1}, {-1,1}, {-1,-1}};
    private record Cell(int x, int z, long floor) {}
    record Point(double x, double y, double z) {}
    private record Node(Cell cell, Point point, double length, double goal, Node previous) {
        double priority() { return length + goal * 1.17; }
    }
    @FunctionalInterface interface Probe { double floor(Point from, double x, double z); }

    private CrowdDetour() {}

    static List<Point> find(Point start, double x, double z, Probe probe, BooleanSupplier available) {
        if (start == null || !Double.isFinite(start.x) || !Double.isFinite(start.y) || !Double.isFinite(start.z)
                || !Double.isFinite(x) || !Double.isFinite(z)) return List.of();
        double gx = x - start.x, gz = z - start.z;
        double fullDistance = Math.hypot(gx, gz);
        if (fullDistance < PROBE_STEP) return List.of();
        double range = Math.min(4.9, fullDistance);
        double targetX = start.x + gx * range / fullDistance, targetZ = start.z + gz * range / fullDistance;
        return search(start, point -> Math.hypot(targetX - point.x, targetZ - point.z), .68, .72, probe, available);
    }

    static List<Point> escape(Point start, ToDoubleFunction<Point> depth, Probe probe, BooleanSupplier available) {
        return search(start, depth, .02, 0, probe, available);
    }

    private static List<Point> search(Point start, ToDoubleFunction<Point> estimate, double progress,
                                      double goalThreshold, Probe probe, BooleanSupplier available) {
        double startingGoal = estimate.applyAsDouble(start);
        if (!Double.isFinite(startingGoal)) return List.of();
        double gridX = Math.round(start.x / PROBE_STEP) * PROBE_STEP;
        double gridZ = Math.round(start.z / PROBE_STEP) * PROBE_STEP;
        var queue = new PriorityQueue<Node>(Comparator.comparingDouble(Node::priority).thenComparingDouble(Node::goal));
        var costs = new HashMap<Cell, Double>();
        var root = new Node(new Cell(0, 0, Math.round(start.y * 8)), start, 0, startingGoal, null);
        queue.add(root);
        costs.put(root.cell, 0d);
        Node best = null;
        for (int visit = 0; visit < MAX_VISITS && !queue.isEmpty() && available.getAsBoolean(); visit++) {
            Node current = queue.remove();
            if (current.length > costs.getOrDefault(current.cell, Double.POSITIVE_INFINITY)) continue;
            double improvement = startingGoal - current.goal - current.length * .08;
            if (current.previous != null && (improvement > progress || goalThreshold == 0 && current.goal == 0)) {
                best = current;
                progress = improvement;
                if (current.goal <= goalThreshold) break;
            }
            for (int[] direction : DIRECTIONS) {
                int nx = current.cell.x + direction[0], nz = current.cell.z + direction[1];
                if (Math.abs(nx) > RANGE || Math.abs(nz) > RANGE || !available.getAsBoolean()) continue;
                if (current.previous != null && current.previous.cell.x == nx && current.previous.cell.z == nz) continue;
                double px = gridX + nx * PROBE_STEP, pz = gridZ + nz * PROBE_STEP;
                double length = current.length + Math.hypot(current.point.x - px, current.point.z - pz);
                if (length > 13) continue;
                double py = probe.floor(current.point, px, pz);
                if (!Double.isFinite(py)) continue;
                var cell = new Cell(nx, nz, Math.round(py * 8));
                if (costs.getOrDefault(cell, Double.POSITIVE_INFINITY) <= length) continue;
                costs.put(cell, length);
                var point = new Point(px, py, pz);
                queue.add(new Node(cell, point, length, estimate.applyAsDouble(point), current));
            }
        }
        if (best == null) return List.of();
        var route = new ArrayList<Point>();
        for (Node current = best; current.previous != null; current = current.previous) route.add(current.point);
        Collections.reverse(route);
        return List.copyOf(route);
    }
}
