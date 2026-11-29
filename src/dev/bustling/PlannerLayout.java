package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A detached layout edit. Node indices follow the control points, including after insertion. */
final class PlannerLayout {
    static final double INSERT_SPACING = 1;

    enum Removal { REMOVED, MINIMUM, INVALID }

    final String id;
    final String dimension;
    final boolean path;
    final CrowdData.Emitter original;
    final List<double[]> nodes = new ArrayList<>();
    final Map<Integer, Double> radii = new HashMap<>();
    private final List<double[]> originalNodes;
    private final Map<Integer, Double> originalRadii;
    private final boolean originalClosed;
    boolean closed;

    PlannerLayout(String dimension, boolean path) {
        this.original = null;
        this.dimension = dimension;
        this.path = path;
        this.id = (path ? "line-" : "polygon-") + UUID.randomUUID().toString().substring(0, 8);
        originalNodes = List.of();
        originalRadii = Map.of();
        originalClosed = false;
        closed = !path;
    }

    PlannerLayout(CrowdData.Emitter emitter) { this(emitter, true); }

    PlannerLayout(CrowdData.Emitter emitter, boolean saved) {
        original = saved ? emitter : null;
        id = emitter.id;
        dimension = emitter.dim;
        path = emitter.isLine();
        List<double[]> controls = !saved && !path && emitter.polygon != null
                ? emitter.polygon : NodeGeometry.controls(emitter);
        closed = path ? controls.size() < emitter.path.size() : !NodeGeometry.openBoundary(emitter);
        for (double[] point : controls) nodes.add(point.clone());
        if (emitter.nodeRadii != null) radii.putAll(emitter.nodeRadii);
        originalNodes = copyNodes();
        originalRadii = Map.copyOf(radii);
        originalClosed = closed;
    }

    boolean canApplyTo(CrowdData.Emitter row) {
        if (row == null || !dimension.equals(row.dim) || !id.equals(row.id) || row.isLine() != path) return false;
        List<double[]> current = NodeGeometry.controls(row);
        boolean closed = path ? current.size() < row.path.size() : !NodeGeometry.openBoundary(row);
        if (originalClosed != closed) return false;
        if (current.size() != originalNodes.size()) return false;
        if (!originalRadii.equals(row.nodeRadii == null ? Map.of() : row.nodeRadii)) return false;
        for (int i = 0; i < current.size(); i++) if (!Arrays.equals(current.get(i), originalNodes.get(i))) return false;
        return true;
    }

    boolean dirty() {
        return geometryChanged() || !radii.equals(originalRadii);
    }

    boolean geometryChanged() {
        if (original == null) return !nodes.isEmpty();
        if (closed != originalClosed || nodes.size() != originalNodes.size()) return true;
        for (int i = 0; i < nodes.size(); i++) if (!Arrays.equals(nodes.get(i), originalNodes.get(i))) return true;
        return false;
    }

    boolean add(int index, double[] point) {
        if (nodes.size() >= (path ? (closed ? 1023 : 1024) : 64) || duplicate(point, -1)) return false;
        if (index < nodes.size()) {
            Map<Integer, Double> shifted = new HashMap<>();
            radii.forEach((node, radius) -> shifted.put(node >= index ? node + 1 : node, radius));
            radii.clear();
            radii.putAll(shifted);
        }
        nodes.add(index, point);
        return true;
    }

    boolean move(int index, double[] point) {
        if (index < 0 || index >= nodes.size() || duplicate(point, index) || Arrays.equals(point, nodes.get(index))) return false;
        nodes.set(index, point);
        return true;
    }

    private boolean duplicate(double[] point, int excluded) {
        for (int i = 0; i < nodes.size(); i++) {
            if (i == excluded) continue;
            double[] other = nodes.get(i);
            if (Math.hypot(point[0] - other[0], point[2] - other[2]) < .05
                    && (!path || Math.abs(point[1] - other[1]) < .05)) return true;
        }
        return false;
    }

    boolean nearNode(double[] point, double spacing) {
        double squared = spacing * spacing;
        for (double[] other : nodes) {
            double dx = point[0] - other[0], dz = point[2] - other[2];
            if (dx * dx + dz * dz < squared && (!path || Math.abs(point[1] - other[1]) < .75)) return true;
        }
        return false;
    }

    boolean ready() {
        if (nodes.size() < (closed ? 3 : 2) || path && closed && nodes.size() >= 1024) return false;
        if (path) return !closed || CrowdBounds.area(nodes) >= .25;
        return closed ? CrowdBounds.validPolygon(nodes) : PlannerTopology.simpleChain(nodes);
    }

    Removal removeNode(int index) {
        if (index < 0 || index >= nodes.size()) return Removal.INVALID;
        if (nodes.size() <= (closed ? 3 : 2)) return Removal.MINIMUM;
        var point = nodes.get(index);
        var savedRadii = Map.copyOf(radii);
        remove(index);
        if (ready()) return Removal.REMOVED;
        nodes.add(index, point);
        radii.clear();
        radii.putAll(savedRadii);
        return Removal.INVALID;
    }

    String removalMessage(Removal result) {
        if (result != Removal.MINIMUM) return Texts.tr("planner.invalid");
        return Texts.tr(closed ? "planner.minimum_closed" : "planner.minimum_open");
    }

    static boolean validGeometry(CrowdData.Emitter row) {
        return CrowdEdits.valid(row) && (row.isLine() || NodeGeometry.openBoundary(row) || CrowdBounds.project(row,
                (row.a[0] + row.b[0]) * .5, (row.a[2] + row.b[2]) * .5,
                Math.clamp(.3 * row.size / 1.875, .18, 1.2)) != null);
    }

    CrowdData.Emitter preview() {
        var row = new CrowdData.Emitter(id, path ? "line" : "region");
        if (original != null) row.width = original.width;
        assign(row);
        return row;
    }

    void assign(CrowdData.Emitter row) {
        row.dim = dimension;
        row.openBoundary = !path && !closed ? Boolean.TRUE : null;
        var points = copyNodes();
        if (path) {
            row.path = points;
            if (closed && points.size() >= 3) points.add(points.getFirst().clone());
            if (!nodes.isEmpty()) {
                row.a = nodes.getFirst().clone();
                row.b = nodes.getLast().clone();
            }
        } else {
            row.polygon = points;
            if (!points.isEmpty()) {
                double minX = Double.POSITIVE_INFINITY, minZ = minX;
                double maxX = Double.NEGATIVE_INFINITY, maxZ = maxX;
                for (double[] node : points) {
                    minX = Math.min(minX, node[0]);
                    minZ = Math.min(minZ, node[2]);
                    maxX = Math.max(maxX, node[0]);
                    maxZ = Math.max(maxZ, node[2]);
                }
                double y = points.getFirst()[1];
                row.a = new double[]{minX, y, minZ};
                row.b = new double[]{maxX, y, maxZ};
            }
        }

        var cleaned = new HashMap<Integer, Double>();
        List<double[]> controls = NodeGeometry.controls(row);
        radii.forEach((index, radius) -> {
            if (NodeGeometry.maxRadius(row, controls, index) > 0) cleaned.put(index, radius);
        });
        row.nodeRadii = cleaned.isEmpty() ? null : Map.copyOf(cleaned);
    }

    boolean endpoint(int index) { return !closed && (index == 0 || index == nodes.size() - 1); }

    void remove(int index) {
        nodes.remove(index);
        radii.remove(index);
        var shifted = new HashMap<Integer, Double>();
        radii.forEach((node, radius) -> shifted.put(node > index ? node - 1 : node, radius));
        radii.clear();
        radii.putAll(shifted);
    }

    void replace(List<double[]> points, Map<Integer, Double> rounded, boolean close) {
        nodes.clear();
        nodes.addAll(points);
        radii.clear();
        radii.putAll(rounded);
        closed = close;
    }

    private ArrayList<double[]> copyNodes() {
        var copy = new ArrayList<double[]>(nodes.size());
        for (double[] point : nodes) copy.add(point.clone());
        return copy;
    }
}
