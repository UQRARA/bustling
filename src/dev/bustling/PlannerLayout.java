package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** A detached layout edit. Node indices follow the control points, including after insertion. */
final class PlannerLayout {
    static final double INSERT_SPACING = 1;

    enum Removal { REMOVED, MINIMUM, INVALID }

    final String id;
    final String dimension;
    final boolean path;
    final boolean jurisdiction;
    final CrowdData.Emitter original;
    final List<double[]> nodes = new ArrayList<>();
    final Map<Integer, Double> radii = new HashMap<>();
    final Map<Integer, String> junctions = new HashMap<>();
    private final List<double[]> originalNodes;
    private final Map<Integer, Double> originalRadii;
    private final Map<Integer, String> originalJunctions;
    private final String originalBranchAt;
    private final String originalBranchEndAt;
    private final boolean originalClosed;
    boolean closed;
    String branchAt;
    String branchEndAt;

    PlannerLayout(String dimension, boolean path) { this(dimension, path, false); }

    PlannerLayout(String dimension, boolean path, boolean jurisdiction) {
        this.original = null;
        this.dimension = dimension;
        this.path = path;
        this.jurisdiction = !path && jurisdiction;
        this.id = (path ? "line-" : this.jurisdiction ? "jurisdiction-" : "polygon-") + UUID.randomUUID().toString().substring(0, 8);
        originalNodes = List.of();
        originalRadii = Map.of();
        originalJunctions = Map.of();
        originalBranchAt = null;
        originalBranchEndAt = null;
        originalClosed = false;
        closed = !path;
    }

    PlannerLayout(CrowdData.Emitter emitter) { this(emitter, true); }

    PlannerLayout(CrowdData.Emitter emitter, boolean saved) {
        original = saved ? emitter : null;
        id = emitter.id;
        dimension = emitter.dim;
        path = emitter.isLine();
        jurisdiction = JurisdictionZones.isJurisdiction(emitter);
        List<double[]> controls = !saved && !path && emitter.polygon != null
                ? emitter.polygon : NodeGeometry.controls(emitter);
        closed = path ? controls.size() < emitter.path.size() : !NodeGeometry.openBoundary(emitter);
        for (double[] point : controls) nodes.add(point.clone());
        if (emitter.nodeRadii != null) radii.putAll(emitter.nodeRadii);
        if (path && emitter.pathJunctions != null) junctions.putAll(emitter.pathJunctions);
        branchAt = path ? emitter.branchAt : null;
        branchEndAt = path ? emitter.branchEndAt : null;
        originalNodes = copyNodes();
        originalRadii = Map.copyOf(radii);
        originalJunctions = Map.copyOf(junctions);
        originalBranchAt = branchAt;
        originalBranchEndAt = branchEndAt;
        originalClosed = closed;
    }

    boolean canApplyTo(CrowdData.Emitter row) {
        if (row == null || !dimension.equals(row.dim) || !id.equals(row.id) || row.isLine() != path) return false;
        List<double[]> current = NodeGeometry.controls(row);
        boolean closed = path ? current.size() < row.path.size() : !NodeGeometry.openBoundary(row);
        if (originalClosed != closed) return false;
        if (current.size() != originalNodes.size()) return false;
        if (!originalRadii.equals(row.nodeRadii == null ? Map.of() : row.nodeRadii)) return false;
        if (!originalJunctions.equals(row.pathJunctions == null ? Map.of() : row.pathJunctions)
                || !Objects.equals(originalBranchAt, row.branchAt)
                || !Objects.equals(originalBranchEndAt, row.branchEndAt)) return false;
        for (int i = 0; i < current.size(); i++) if (!Arrays.equals(current.get(i), originalNodes.get(i))) return false;
        return true;
    }

    boolean dirty() {
        return geometryChanged() || !radii.equals(originalRadii) || !junctions.equals(originalJunctions)
                || !Objects.equals(branchAt, originalBranchAt) || !Objects.equals(branchEndAt, originalBranchEndAt);
    }

    boolean geometryChanged() {
        if (original == null) return !nodes.isEmpty();
        if (closed != originalClosed || nodes.size() != originalNodes.size()) return true;
        for (int i = 0; i < nodes.size(); i++) if (!Arrays.equals(nodes.get(i), originalNodes.get(i))) return true;
        return false;
    }

    boolean add(int index, double[] point) {
        if (branchEndAt != null && index == nodes.size()) return false;
        if (nodes.size() >= (path ? (closed ? 1023 : 1024) : 64) || duplicate(point, -1)) return false;
        if (index < nodes.size()) {
            Map<Integer, Double> shifted = new HashMap<>();
            radii.forEach((node, radius) -> shifted.put(node >= index ? node + 1 : node, radius));
            radii.clear();
            radii.putAll(shifted);
            shiftJunctions(index, 1);
        }
        nodes.add(index, point);
        return true;
    }

    boolean move(int index, double[] point) {
        if (index == 0 && branchAt != null || index == nodes.size() - 1 && branchEndAt != null) return false;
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
        if (jurisdiction) return closed && nodes.size() >= 3 && CrowdBounds.validPolygon(nodes);
        return closed ? CrowdBounds.validPolygon(nodes) : PlannerTopology.simpleChain(nodes);
    }

    Removal removeNode(int index) {
        if (index < 0 || index >= nodes.size()) return Removal.INVALID;
        if (nodes.size() <= (closed ? 3 : 2)) return Removal.MINIMUM;
        var point = nodes.get(index);
        var savedRadii = Map.copyOf(radii);
        var savedJunctions = Map.copyOf(junctions);
        String savedBranch = branchAt;
        String savedEnd = branchEndAt;
        remove(index);
        if (ready()) return Removal.REMOVED;
        nodes.add(index, point);
        radii.clear();
        radii.putAll(savedRadii);
        junctions.clear();
        junctions.putAll(savedJunctions);
        branchAt = savedBranch;
        branchEndAt = savedEnd;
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
        if (original != null) {
            row.width = original.width;
            row.inverted = original.inverted;
            row.pointType = original.pointType;
            row.color = original.color;
            row.spawnTarget = original.spawnTarget;
            row.enabled = original.enabled;
        } else if (jurisdiction) {
            JurisdictionZones.init(row, JurisdictionZones.DEFAULT_COLOR, "");
        }
        assign(row);
        return row;
    }

    void assign(CrowdData.Emitter row) {
        row.dim = dimension;
        if (jurisdiction) {
            row.pointType = JurisdictionZones.POINT_TYPE;
            row.count = 0;
            row.density = 0;
            row.inverted = null;
        }
        row.openBoundary = !path && !closed && !jurisdiction ? Boolean.TRUE : null;
        var points = copyNodes();
        if (path) {
            row.path = points;
            row.branchAt = closed ? null : branchAt;
            row.branchEndAt = row.branchAt == null ? null : branchEndAt;
            row.pathJunctions = junctions.isEmpty() ? null : Map.copyOf(junctions);
            if (closed && points.size() >= 3) points.add(points.getFirst().clone());
            if (!nodes.isEmpty()) {
                row.a = nodes.getFirst().clone();
                row.b = nodes.getLast().clone();
            }
        } else {
            row.polygon = points;
            if (!points.isEmpty()) LayoutSurface.bounds(row);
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
        if (index == nodes.size() - 1 || index == 0) branchEndAt = null;
        nodes.remove(index);
        radii.remove(index);
        junctions.remove(index);
        shiftJunctions(index + 1, -1);
        if (index == 0) branchAt = null;
        var shifted = new HashMap<Integer, Double>();
        radii.forEach((node, radius) -> shifted.put(node > index ? node - 1 : node, radius));
        radii.clear();
        radii.putAll(shifted);
    }

    private void shiftJunctions(int index, int amount) {
        if (junctions.isEmpty()) return;
        var shifted = new HashMap<Integer, String>();
        junctions.forEach((node, tag) -> shifted.put(node >= index ? node + amount : node, tag));
        junctions.clear();
        junctions.putAll(shifted);
    }

    void replace(List<double[]> points, Map<Integer, Double> rounded, Map<Integer, String> tags, boolean close) {
        nodes.clear();
        nodes.addAll(points);
        radii.clear();
        radii.putAll(rounded);
        junctions.clear();
        junctions.putAll(tags);
        closed = close;
    }

    private ArrayList<double[]> copyNodes() {
        var copy = new ArrayList<double[]>(nodes.size());
        for (double[] point : nodes) copy.add(point.clone());
        return copy;
    }
}
