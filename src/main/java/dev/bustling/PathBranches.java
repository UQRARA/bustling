package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Saved junctions own the geometry. A connected network runs as one crowd under its main road. */
final class PathBranches {
    private record Key(String dimension, String tag) {}
    private record Anchor(CrowdData.Emitter road, int node) {}
    record Join(PlannerLayout parent, PlannerLayout child) {}

    private static final double LOOK_AHEAD = .9;
    private static final double CROSSING_RADIUS = .43;
    private static final double LEAVE_RADIUS = 1.6;
    private static final Map<CrowdData.Emitter, CrowdData.Emitter> OWNERS = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Network> NETWORKS = new IdentityHashMap<>();
    private static long revision = Long.MIN_VALUE;
    static volatile java.util.function.LongSupplier clientRevision = () -> 0L;
    static volatile java.util.function.ToLongFunction<CrowdData.Emitter> clientSignature = PathBranches::serverRoadSignature;
    private static final ThreadLocal<List<CrowdData.Emitter>> SERVER_EMITTERS = new ThreadLocal<>();
    private static final ThreadLocal<Integer> SERVER_SCOPE_DEPTH = new ThreadLocal<>();
    private static final Map<CrowdData.Emitter, CrowdData.Emitter> SERVER_OWNERS = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Network> SERVER_NETWORKS = new IdentityHashMap<>();
    private static List<CrowdData.Emitter> lastServerRows;
    private static long serverRevision = Long.MIN_VALUE;

    static boolean inServerScope() { return SERVER_EMITTERS.get() != null; }

    static List<CrowdData.Emitter> activeEmitters() {
        var server = SERVER_EMITTERS.get();
        return server != null ? server : CrowdData.EMITTERS;
    }

    static long activeRevision() {
        return inServerScope() ? serverRevision : clientRevision.getAsLong();
    }

    /** Reentrant server-scope guard: nested packet/event handlers will never clear an outer tick's server scope. */
    static void enterServerScope(List<CrowdData.Emitter> rows, long rev) {
        Integer depth = SERVER_SCOPE_DEPTH.get();
        SERVER_SCOPE_DEPTH.set(depth == null ? 1 : depth + 1);
        SERVER_EMITTERS.set(rows == null ? List.of() : rows);
        if (serverRevision != rev || rows != lastServerRows) {
            lastServerRows = rows;
            SpawnPoints.clearServerPlans();
            PointCoverage.clearServer();
            PointInfluence.clearServer();
            JurisdictionZones.invalidateServerBridgeCache();
            serverRevision = rev;
            SERVER_OWNERS.clear();
            SERVER_NETWORKS.clear();
            refreshInto(rows == null ? List.of() : rows, SERVER_OWNERS, SERVER_NETWORKS);
        }
    }

    static void clearServer() {
        SERVER_EMITTERS.remove();
        SERVER_SCOPE_DEPTH.remove();
        SERVER_OWNERS.clear();
        SERVER_NETWORKS.clear();
        lastServerRows = null;
        serverRevision = Long.MIN_VALUE;
        SpawnPoints.clearServerPlans();
        PointCoverage.clearServer();
        PointInfluence.clearServer();
        JurisdictionZones.invalidateServerBridgeCache();
    }

    static void exitServerScope() {
        Integer depth = SERVER_SCOPE_DEPTH.get();
        if (depth == null || depth <= 1) {
            SERVER_SCOPE_DEPTH.remove();
            SERVER_EMITTERS.remove();
        } else {
            SERVER_SCOPE_DEPTH.set(depth - 1);
        }
    }

    private PathBranches() {}

    static boolean junction(PlannerLayout layout, int index) {
        return layout.path && index >= 0 && index < layout.nodes.size() && !layout.endpoint(index);
    }

    static boolean pair(PlannerLayout a, int first, PlannerLayout b, int second) {
        return a.path && b.path && !a.id.equals(b.id) && a.dimension.equals(b.dimension)
                && (junction(a, first) && b.endpoint(second) || junction(b, second) && a.endpoint(first));
    }

    static String mark(PlannerLayout parent, int index) {
        return parent.junctions.computeIfAbsent(index, ignored -> UUID.randomUUID().toString());
    }

    static Join join(PlannerLayout a, int first, PlannerLayout b, int second) {
        if (!pair(a, first, b, second)) return null;
        boolean firstIsParent = junction(a, first);
        var parent = firstIsParent ? a : b;
        var child = firstIsParent ? b : a;
        int parentNode = firstIsParent ? first : second;
        int childNode = firstIsParent ? second : first;
        var known = anchors(CrowdData.EMITTERS);
        double[] point = parent.nodes.get(parentNode);
        if (child.branchAt != null && childNode == child.nodes.size() - 1) {
            var owner = root(known, parent.original);
            if (owner == null || owner != root(known, child.original)) return null;
            String junction = mark(parent, parentNode);
            if (junction.equals(child.branchAt) || PlannerTopology.same(point, Compat1201.first(child.nodes))) return null;
            child.branchEndAt = null;
            if (!PlannerTopology.same(point, Compat1201.last(child.nodes)) && !child.add(child.nodes.size(), point.clone())) return null;
            child.nodes.set(child.nodes.size() - 1, point.clone());
            child.branchEndAt = junction;
            return new Join(parent, child);
        }
        if (ancestryIncludes(known, parent.original, child.original)) return null;

        // Preserve the selected end, adding a connector only if the two nodes are apart.
        if (childNode != 0) PlannerTopology.arc(child, child.nodes.size() - 1, child.nodes.size(), true).apply(child, false);
        if (!PlannerTopology.same(point, Compat1201.first(child.nodes)) && !child.add(0, point.clone())) return null;
        child.nodes.set(0, point.clone());
        if (child.nodes.size() < 2 || NodeGeometry.pathLength(child.preview()) < .05) return null;
        child.branchAt = mark(parent, parentNode);
        return new Join(parent, child);
    }

    /** Returns the retained node's index, or -1 when this node has no branch connection. */
    static int detach(PlannerLayout layout, int index, List<CrowdData.Emitter> rows) {
        if (!layout.path || index < 0 || index >= layout.nodes.size()) return -1;
        String junction = layout.junctions.get(index);
        boolean attachedHere = junction != null && rows.stream().anyMatch(road -> road != null
                && layout.dimension.equals(road.dim) && (junction.equals(road.branchAt) || junction.equals(road.branchEndAt)));
        if (attachedHere) layout.junctions.remove(index);
        if (index == 0 && layout.branchAt != null) {
            var known = anchors(rows);
            if (known.containsKey(new Key(layout.dimension, layout.branchAt))) return detachStart(layout, known);
        }
        if (index == layout.nodes.size() - 1 && layout.branchEndAt != null) {
            var known = anchors(rows);
            if (known.containsKey(new Key(layout.dimension, layout.branchEndAt))) {
                layout.branchEndAt = null;
                return index;
            }
        }
        return attachedHere ? index : -1;
    }

    private static int detachStart(PlannerLayout layout, Map<Key, Anchor> known) {
        var end = layout.branchEndAt == null ? null : known.get(new Key(layout.dimension, layout.branchEndAt));
        boolean keepEnd = end != null && !ancestryIncludes(known, end.road, layout.original);
        layout.branchAt = keepEnd ? layout.branchEndAt : null;
        layout.branchEndAt = null;
        if (!keepEnd) return 0;
        int last = layout.nodes.size() - 1;
        PlannerTopology.arc(layout, last, layout.nodes.size(), true).apply(layout, false);
        return last;
    }

    static boolean valid(CrowdData.Emitter row) {
        if (row.branchAt == null && row.branchEndAt == null && row.pathJunctions == null) return true;
        if (!row.isLine() || row.subLevel != null || row.path == null || row.path.size() < 2) return false;
        var controls = NodeGeometry.controls(row);
        if (row.branchAt != null && (!token(row.branchAt) || NodeGeometry.closed(row))) return false;
        if (row.branchEndAt != null && (!token(row.branchEndAt) || row.branchAt == null
                || row.branchEndAt.equals(row.branchAt))) return false;
        if (row.pathJunctions == null) return true;
        if (row.pathJunctions.size() > controls.size()) return false;
        var used = new HashSet<String>();
        for (var item : row.pathJunctions.entrySet()) {
            if (item.getKey() == null || item.getKey() < 0 || item.getKey() >= controls.size()
                    || !token(item.getValue()) || !used.add(item.getValue()) || item.getValue().equals(row.branchAt)
                    || item.getValue().equals(row.branchEndAt)) return false;
        }
        return true;
    }

    private static boolean token(String tag) {
        return tag != null && tag.length() <= 64 && !tag.isBlank();
    }

    private static Map<Key, Anchor> anchors(List<CrowdData.Emitter> rows) {
        var anchors = new HashMap<Key, Anchor>();
        for (var row : rows) {
            if (row == null || !row.isLine() || row.pathJunctions == null || row.path == null || row.subLevel != null) continue;
            int size = NodeGeometry.controls(row).size();
            for (var tag : row.pathJunctions.entrySet()) {
                if (tag.getKey() >= 0 && tag.getKey() < size) {
                    anchors.putIfAbsent(new Key(row.dim, tag.getValue()), new Anchor(row, tag.getKey()));
                }
            }
        }
        return anchors;
    }

    private static Anchor parent(Map<Key, Anchor> anchors, CrowdData.Emitter row) {
        return row.branchAt == null ? null : anchors.get(new Key(row.dim, row.branchAt));
    }

    private static boolean ancestryIncludes(Map<Key, Anchor> anchors, CrowdData.Emitter row, CrowdData.Emitter target) {
        var seen = new HashSet<CrowdData.Emitter>();
        for (var current = row; current != null && seen.add(current);) {
            if (current == target) return true;
            var link = parent(anchors, current);
            current = link == null ? null : link.road;
        }
        return false;
    }

    private static CrowdData.Emitter root(Map<Key, Anchor> anchors, CrowdData.Emitter row) {
        var current = row;
        var seen = new HashSet<CrowdData.Emitter>();
        while (current != null && current.branchAt != null) {
            if (!seen.add(current)) return null;
            var anchor = parent(anchors, current);
            if (anchor == null) break;
            current = anchor.road;
        }
        return current;
    }

    /** Called before the editor creates a single journal transaction. */
    static void normalize(List<CrowdData.Emitter> rows) {
        var anchors = anchors(rows);
        boolean remapped = false;
        for (var row : rows) {
            if (row == null || row.branchAt == null || row.branchEndAt == null || !valid(row)
                    || parent(anchors, row) != null) continue;
            var layout = new PlannerLayout(row);
            detachStart(layout, anchors);
            layout.assign(row);
            remapped = true;
        }
        if (remapped) anchors = anchors(rows);
        var done = new HashSet<CrowdData.Emitter>();
        for (var row : rows) {
            if (row == null || row.branchAt == null) continue;
            if (!valid(row)) continue;
            var owner = root(anchors, row);
            if (owner == null) {
                row.branchAt = null;
                row.branchEndAt = null;
                continue;
            }
            var chain = new ArrayList<CrowdData.Emitter>();
            var current = row;
            while (current.branchAt != null && !done.contains(current)) {
                chain.add(current);
                var attachment = parent(anchors, current);
                if (attachment == null) break;
                current = attachment.road;
            }
            for (var branch : Compat1201.reversed(chain)) {
                var attachment = parent(anchors, branch);
                if (attachment == null) {
                    branch.branchAt = null;
                    branch.branchEndAt = null;
                } else {
                    double[] point = NodeGeometry.controls(attachment.road).get(attachment.node);
                    if (PlannerTopology.same(point, branch.path.get(1))) {
                        branch.branchAt = null;
                        branch.branchEndAt = null;
                        done.add(branch);
                        continue;
                    }
                    if (!Arrays.equals(Compat1201.first(branch.path), point)) {
                        var path = new ArrayList<>(branch.path);
                        path.set(0, point.clone());
                        branch.path = path;
                        branch.a = point.clone();
                    }
                    resolveEnd(anchors, branch, owner);
                    CrowdSettings.paste(branch, owner);
                    double half = DensityMath.effective(owner) * .5;
                    branch.count = (int)Compat1201.clamp(Math.round(half * densityUnits(NodeGeometry.path(branch))), 0, 20_000);
                    DensityMath.set(branch, half);
                }
                done.add(branch);
            }
        }
        var used = new HashSet<Key>();
        for (var row : rows) {
            if (row != null && row.branchAt != null) used.add(new Key(row.dim, row.branchAt));
            if (row != null && row.branchEndAt != null) used.add(new Key(row.dim, row.branchEndAt));
        }
        for (var row : rows) {
            if (row == null || row.pathJunctions == null) continue;
            var kept = new HashMap<>(row.pathJunctions);
            kept.values().removeIf(tag -> !used.contains(new Key(row.dim, tag)));
            if (kept.size() != row.pathJunctions.size()) row.pathJunctions = kept.isEmpty() ? null : Map.copyOf(kept);
        }
    }

    private static void resolveEnd(Map<Key, Anchor> anchors, CrowdData.Emitter branch, CrowdData.Emitter owner) {
        if (branch.branchEndAt == null) return;
        var end = anchors.get(new Key(branch.dim, branch.branchEndAt));
        if (end == null || root(anchors, end.road) != owner) {
            branch.branchEndAt = null;
            return;
        }
        var point = NodeGeometry.controls(end.road).get(end.node);
        int last = branch.path.size() - 1;
        if (PlannerTopology.same(point, Compat1201.first(branch.path)) || PlannerTopology.same(point, branch.path.get(last - 1))) {
            branch.branchEndAt = null;
            return;
        }
        if (!Arrays.equals(Compat1201.last(branch.path), point)) {
            var path = new ArrayList<>(branch.path);
            path.set(last, point.clone());
            branch.path = path;
            branch.b = point.clone();
        }
    }

    static CrowdData.Emitter owner(CrowdData.Emitter row) {
        if (row == null || !row.isLine() || row.branchAt == null) return row;
        refresh();
        var owners = inServerScope() ? SERVER_OWNERS : OWNERS;
        return owners.getOrDefault(row, row);
    }

    static List<CrowdData.Emitter> roads(CrowdData.Emitter row) {
        if (row == null) return List.of();
        var network = network(row);
        return network == null ? List.of(row) : network.rows;
    }

    private static long serverRoadSignature(CrowdData.Emitter row) {
        long h = 31L * row.id.hashCode() + (row.isLine() ? 1L : 0L);
        h = 31L * h + Double.doubleToLongBits(row.width);
        h = 31L * h + Double.doubleToLongBits(row.size);
        if (row.path != null) for (double[] p : row.path) h = 31L * h + Arrays.hashCode(p);
        if (row.polygon != null) for (double[] p : row.polygon) h = 31L * h + Arrays.hashCode(p);
        return h;
    }

    static int population(CrowdData.Emitter row) {
        if (row == null) return 0;
        if (SoundDeviceData.isSoundDevice(row)) return 0;
        if (DiffuserData.isDiffuser(row)) return DiffuserData.effectiveCount(row);
        if (!row.isLine()) return Math.max(0, row.count);
        refresh();
        var owners = inServerScope() ? SERVER_OWNERS : OWNERS;
        var networks = inServerScope() ? SERVER_NETWORKS : NETWORKS;
        if (owners.containsKey(row)) return 0;
        var network = networks.get(row);
        return network == null ? Math.max(0, row.count) : network.population();
    }

    private static Network network(CrowdData.Emitter row) {
        if (row == null || !row.isLine()) return null;
        refresh();
        var networks = inServerScope() ? SERVER_NETWORKS : NETWORKS;
        return networks.get(row);
    }

    static void invalidate() {
        revision = Long.MIN_VALUE;
        OWNERS.clear();
        NETWORKS.clear();
        SpawnPoints.clear();
        PointCoverage.clear();
        JurisdictionZones.invalidateBridgeCache();
    }

    private static void refresh() {
        if (inServerScope()) return;
        long current = clientRevision.getAsLong();
        if (current == revision) return;
        revision = current;
        OWNERS.clear();
        NETWORKS.clear();
        refreshInto(CrowdData.EMITTERS, OWNERS, NETWORKS);
    }

    private static void refreshInto(List<CrowdData.Emitter> source,
                                    Map<CrowdData.Emitter, CrowdData.Emitter> ownersOut,
                                    Map<CrowdData.Emitter, Network> networksOut) {
        var anchors = anchors(source);
        if (anchors.isEmpty()) return;
        var layouts = new LinkedHashMap<CrowdData.Emitter, List<CrowdData.Emitter>>();
        for (var row : source) {
            if (row == null || row.branchAt == null || !valid(row)) continue;
            var root = root(anchors, row);
            if (root == null || root == row) continue;
            var attachment = parent(anchors, row);
            if (attachment == null || !PlannerTopology.same(
                    Compat1201.first(row.path), NodeGeometry.controls(attachment.road).get(attachment.node))) continue;
            ownersOut.put(row, root);
            layouts.computeIfAbsent(root, ignored -> new ArrayList<>()).add(row);
        }
        layouts.forEach((main, branches) -> networksOut.put(main, new Network(main, branches, anchors)));
    }

    private static final class Road {
        final CrowdData.Emitter row;
        final List<double[]> points;
        final List<Link> links = new ArrayList<>();
        final double length, minX, minZ, maxX, maxZ;
        final long densityUnits;
        final boolean closed;

        Road(CrowdData.Emitter row) {
            this.row = row;
            points = NodeGeometry.path(row);
            length = NodeGeometry.pathLength(row);
            densityUnits = densityUnits(points);
            closed = NodeGeometry.closed(row);
            double left = Double.POSITIVE_INFINITY, right = Double.NEGATIVE_INFINITY;
            double near = Double.POSITIVE_INFINITY, far = Double.NEGATIVE_INFINITY;
            for (double[] point : points) {
                left = Math.min(left, point[0]); right = Math.max(right, point[0]);
                near = Math.min(near, point[2]); far = Math.max(far, point[2]);
            }
            minX = left; maxX = right; minZ = near; maxZ = far;
        }

        boolean near(double x, double z, double extra) {
            return x >= minX - extra && x <= maxX + extra && z >= minZ - extra && z <= maxZ + extra;
        }

        double distanceTo(double[] marker) {
            double progress = 0;
            for (int i = 1; i < points.size(); i++) {
                double[] a = points.get(i - 1), b = points.get(i);
                if (a == marker || Arrays.equals(a, marker)) return progress;
                progress += Math.hypot(b[0] - a[0], b[2] - a[2]);
            }
            if (!points.isEmpty()) {
                double[] last = Compat1201.last(points);
                if (last == marker || Arrays.equals(last, marker)) return progress;
            }
            // Rounded corners (NodeGeometry.Contour) replace sharp control vertices with arc samples.
            // Project marker onto the nearest polyline segment instead of falling off to road.length.
            double bestDistSq = Double.POSITIVE_INFINITY;
            double bestProgress = progress;
            double accum = 0;
            for (int i = 1; i < points.size(); i++) {
                double[] a = points.get(i - 1), b = points.get(i);
                double dx = b[0] - a[0], dz = b[2] - a[2], lenSq = dx * dx + dz * dz;
                double segLen = Math.sqrt(lenSq);
                double t = lenSq < 1e-9 ? 0.0 : Compat1201.clamp(((marker[0] - a[0]) * dx + (marker[2] - a[2]) * dz) / lenSq, 0.0, 1.0);
                double px = a[0] + dx * t, pz = a[2] + dz * t;
                double dSq = (marker[0] - px) * (marker[0] - px) + (marker[2] - pz) * (marker[2] - pz);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestProgress = accum + segLen * t;
                }
                accum += segLen;
            }
            return bestProgress;
        }

        double until(double from, double to, int direction) {
            double gap = (to - from) * direction;
            if (closed && gap < -.07) return gap + length;
            return gap;
        }

        double sampleCount(CrowdData.Emitter main) {
            if (row == main) return Math.max(0, main.count);
            return densityUnits * DensityMath.effective(main) * .5;
        }
    }

    private static long densityUnits(List<double[]> points) {
        double length = 0;
        for (int i = 1; i < points.size(); i++) {
            double[] a = points.get(i - 1), b = points.get(i);
            length += Math.hypot(Math.hypot(a[0] - b[0], a[2] - b[2]), a[1] - b[1]);
        }
        return Math.max(1, Math.round(length / 16));
    }

    private record Link(Hub hub, double progress) {}
    private record Exit(Road road, double progress, int direction) {}

    private static final class Hub {
        final double[] point;
        final List<Exit> exits = new ArrayList<>();

        Hub(double[] point) { this.point = point; }

        void connect(Road road, double progress) {
            road.links.add(new Link(this, progress));
            if (road.closed || progress < road.length - .05) exits.add(new Exit(road, progress, 1));
            if (road.closed || progress > .05) exits.add(new Exit(road, progress, -1));
        }
    }

    private record Near(Road road, double x, double y, double z, double distance) {}

    private static final class Network {
        final List<CrowdData.Emitter> rows;
        final List<Road> roads;
        final Road main;
        final long signature;
        final double[] spawnWeights;

        Network(CrowdData.Emitter root, List<CrowdData.Emitter> branches, Map<Key, Anchor> anchors) {
            var entries = new ArrayList<CrowdData.Emitter>();
            entries.add(root);
            entries.addAll(branches);
            rows = List.copyOf(entries);
            var lanes = new IdentityHashMap<CrowdData.Emitter, Road>();
            roads = rows.stream().map(row -> {
                var road = new Road(row);
                lanes.put(row, road);
                return road;
            }).toList();
            main = Compat1201.first(roads);
            spawnWeights = new double[roads.size()];
            double weight = 0;
            for (int i = 0; i < roads.size(); i++) {
                weight += roads.get(i).sampleCount(main.row);
                spawnWeights[i] = weight;
            }
            var junctions = new HashMap<String, Hub>();
            long hash = 0;
            boolean server = inServerScope();
            for (Road road : roads) {
                hash = hash * 31 + (server ? serverRoadSignature(road.row) : clientSignature.applyAsLong(road.row));
                if (road == main) continue;
                hash = hash * 31 + road.row.branchAt.hashCode();
                connect(junctions, lanes, road, road.row.branchAt, parent(anchors, road.row), 0, Compat1201.first(road.points));
                if (road.row.branchEndAt != null) {
                    hash = hash * 31 + road.row.branchEndAt.hashCode();
                    connect(junctions, lanes, road, road.row.branchEndAt, anchors.get(new Key(road.row.dim, road.row.branchEndAt)),
                            road.length, Compat1201.last(road.points));
                }
            }
            signature = hash;
        }

        private static void connect(Map<String, Hub> junctions, Map<CrowdData.Emitter, Road> lanes, Road road,
                                    String tag, Anchor attachment, double progress, double[] endpoint) {
            if (attachment == null) return;
            Road other = lanes.get(attachment.road);
            if (other == null) return;
            double[] point = NodeGeometry.controls(other.row).get(attachment.node);
            if (!PlannerTopology.same(endpoint, point)) return;
            var hub = junctions.computeIfAbsent(tag, ignored -> {
                Hub result = new Hub(point);
                result.connect(other, other.distanceTo(point));
                return result;
            });
            hub.connect(road, progress);
        }

        int population() {
            return (int)Compat1201.clamp(Math.round(spawnWeights[spawnWeights.length - 1]), 0, 20_000);
        }

        Road spawnRoad(int index) {
            double weight = spawnWeights[spawnWeights.length - 1];
            if (weight <= 0) return main;
            double sample = ((hash(index) >>> 11) * 0x1.0p-53) * weight;
            int low = 0, high = spawnWeights.length - 1;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (sample < spawnWeights[mid]) high = mid;
                else low = mid + 1;
            }
            return roads.get(low);
        }

        Near nearest(double x, double y, double z) {
            Near result = null;
            for (var road : roads) {
                if (result != null && !road.near(x, z, Math.sqrt(result.distance))) continue;
                for (int i = 1; i < road.points.size(); i++) {
                    double[] a = road.points.get(i - 1), b = road.points.get(i);
                    double dx = b[0] - a[0], dz = b[2] - a[2], squared = dx * dx + dz * dz;
                    double t = squared < 1e-9 ? 0 : Compat1201.clamp(((x - a[0]) * dx + (z - a[2]) * dz) / squared, 0, 1);
                    double px = a[0] + dx * t, pz = a[2] + dz * t;
                    double dy = Double.isFinite(y) ? y - (a[1] + (b[1] - a[1]) * t) : 0;
                    double distance = (px - x) * (px - x) + (pz - z) * (pz - z) + dy * dy;
                    if (result == null || distance < result.distance) result = new Near(road, px, a[1] + (b[1] - a[1]) * t, pz, distance);
                }
            }
            return result;
        }

        Near nearest(double x, double z) { return nearest(x, Double.NaN, z); }

        boolean inside(double x, double z, double radius) {
            for (var road : roads) {
                double reach = Math.max(0, road.row.width * 0.5);
                if (road.near(x, z, reach) && CrowdBounds.inside(road.row, x, z, boundaryRadius(road.row, radius))) return true;
            }
            return false;
        }
    }

    static final class Route {
        final Network network;
        final int seed;
        Road road;
        Link pending;
        Exit chosen;
        Hub recent;
        double recentProgress;
        int recentDirection;
        boolean turning;
        int visits;
        int pendingTicks;
        boolean attached;

        Route(Network network, Road road, int seed) {
            this.network = network;
            this.road = road;
            this.seed = seed;
        }
    }

    /** Server navigation keeps its own distance cursor, but uses the same exits
     * and branching weights as local navigation. No client flow state is needed. */
    static final class Crossing {
        private Route route;
        private int approachDirection;
        private double recentProgress;

        record Turn(int index, double progress, int direction) {}

        Turn advance(CrowdData.Emitter row, int index, double progress, int direction,
                     double x, double z, int seed) {
            Network net = network(row);
            if (net == null || index >= net.roads.size()) { route = null; return null; }
            Road current = net.roads.get(index);
            if (route == null || route.network != net || route.road != current)
                route = new Route(net, current, seed);
            if (route.recent != null) {
                double clearDist = Math.max(LEAVE_RADIUS, Math.max(0.5, current.row.width) * 0.55);
                double clearProg = Math.min(LEAVE_RADIUS, current.length * .45);
                double progDelta = current.until(recentProgress, progress, direction);
                boolean leftProg = current.closed
                        ? (progDelta > clearProg && progDelta < current.length - clearProg)
                        : progDelta > clearProg;
                if (approachDirection != direction || (distance(route.recent, x, z) > clearDist && leftProg))
                    route.recent = null;
            }
            if (approachDirection != direction) {
                route.pending = null;
                route.chosen = null;
                route.pendingTicks = 0;
            }
            approachDirection = direction;
            if (route.pending == null) {
                double nearest = Math.max(1.35, current.row.width * 0.55);
                for (Link link : current.links) {
                    double gap = current.until(progress, link.progress, direction);
                    if (link.hub != route.recent && gap >= -.25 && gap <= nearest) {
                        route.pending = link;
                        nearest = gap;
                    }
                }
                if (route.pending == null) return null;
                route.pendingTicks = 0;
                route.chosen = choose(route, direction, route.pending.hub);
                if (route.chosen == null || route.chosen.road == current) {
                    route.recent = route.pending.hub;
                    recentProgress = route.pending.progress;
                    route.pending = null;
                    return null;
                }
            }
            Link link = route.pending;
            route.pendingTicks++;
            double gap = current.until(progress, link.progress, direction);
            double dist = distance(link.hub, x, z);
            int timeoutTicks = Math.max(20, (int) Math.ceil(current.row.width * 5.0));
            boolean timedOut = route.pendingTicks >= timeoutTicks || gap < -.65;
            if (!timedOut && (gap > .45 || dist > Math.max(.65, current.row.width * .5))) return null;
            Exit exit = route.chosen;
            if (timedOut && (exit == null || dist > Math.max(2.2, current.row.width + 0.7))) {
                route.recent = link.hub;
                recentProgress = progress;
                route.pending = null;
                route.chosen = null;
                route.pendingTicks = 0;
                return null;
            }
            route.road = exit.road;
            route.recent = link.hub;
            recentProgress = exit.progress;
            approachDirection = exit.direction;
            route.pending = null;
            route.chosen = null;
            route.pendingTicks = 0;
            return new Turn(net.roads.indexOf(exit.road), exit.progress, exit.direction);
        }

        double approach(double progress, int direction, double look) {
            if (route == null || route.pending == null) return look;
            double gap = route.road.until(progress, route.pending.progress, direction);
            return gap <= 0.15 ? Math.min(0.45, look) : Compat1201.clamp(gap, 0.2, look);
        }
        boolean turning() { return route != null && route.pending != null; }
        void reset() {
            if (route != null) {
                route.pending = null;
                route.chosen = null;
                route.recent = null;
                route.pendingTicks = 0;
                route.turning = false;
            }
        }
    }

    private static long hash(long seed) {
        seed = (seed ^ seed >>> 30) * -4658895280553007687L;
        seed = (seed ^ seed >>> 27) * -7723592293110705685L;
        return seed ^ seed >>> 31;
    }

    private static boolean isFreeSpawn(CrowdData.Emitter row) {
        return InfoPoints.isSpawn(row) && JurisdictionZones.isIndependentSpawnPoint(activeEmitters(), row);
    }

    static long signature(CrowdData.Emitter row) {
        if (isFreeSpawn(row)) {
            var d = JurisdictionZones.independentSpawnDistrict(activeEmitters(), row);
            long h = 31L * (row.id == null ? 0 : row.id.hashCode()) + (row.a != null ? Arrays.hashCode(row.a) : 0);
            if (d != null) {
                h = 31L * h + (d.id == null ? 0 : d.id.hashCode());
                h = 31L * h + Double.doubleToLongBits(d.spacing) + Double.doubleToLongBits(d.stepHeight);
                if (d.polygon != null) for (double[] p : d.polygon) h = 31L * h + Arrays.hashCode(p);
            }
            return h;
        }
        var network = network(row);
        return network == null ? (inServerScope() ? serverRoadSignature(row) : clientSignature.applyAsLong(row)) : network.signature;
    }

    static double formationLength(CrowdData.Emitter row) {
        var network = network(row);
        if (network == null) return NodeGeometry.pathLength(row);
        double length = network.main.length;
        for (int i = 1; i < network.roads.size(); i++) length += network.roads.get(i).length * .5;
        return length;
    }

    static CrowdData.Emitter positionFormation(CrowdData.Emitter row, CrowdFlow.State flow, double sample) {
        if (flow.branchRoute == null) {
            flow.progress = sample;
            return row;
        }
        for (var road : flow.branchRoute.network.roads) {
            double share = road.row == row ? 1 : .5;
            if (sample <= road.length * share) {
                flow.branchRoute.road = road;
                flow.progress = sample / share;
                return road.row;
            }
            sample -= road.length * share;
        }
        var last = Compat1201.last(flow.branchRoute.network.roads);
        flow.branchRoute.road = last;
        flow.progress = last.length;
        return last.row;
    }

    static void reverse(CrowdFlow.State flow) {
        if (flow == null) return;
        flow.direction = -flow.direction;
        var route = flow.branchRoute;
        if (route != null) {
            route.pending = null;
            route.chosen = null;
            route.pendingTicks = 0;
            route.turning = false;
        }
    }

    static double[] spawn(CrowdData.Emitter row, int index, double radius) {
        if (isFreeSpawn(row)) return JurisdictionZones.freeSpawnSeed(activeEmitters(), row, index, radius);
        var network = network(row);
        return CrowdFlow.spawn(network == null ? row : network.spawnRoad(index).row, index, radius);
    }

    static CrowdFlow.State create(CrowdData.Emitter row, int index) {
        if (isFreeSpawn(row)) {
            var flow = new CrowdFlow.State();
            long h = hash((row.id == null ? 0L : row.id.hashCode()) * 31L + index);
            flow.heading = (((h >>> 11) & 0xFFFF) / 65536.0) * Math.PI * 2.0;
            flow.direction = 1;
            flow.progress = index;
            return flow;
        }
        var flow = CrowdFlow.create(row, index);
        var network = network(row);
        if (network != null) flow.branchRoute = new Route(network, network.main, row.id.hashCode() ^ index * 104729);
        return flow;
    }

    static double[] at(CrowdData.Emitter row, CrowdFlow.State flow, double progress) {
        if (flow == null) return new double[]{0, 0, 0};
        return CrowdFlow.at(flow.branchRoute == null ? row : flow.branchRoute.road.row, flow, progress);
    }

    static void attach(CrowdData.Emitter row, CrowdFlow.State flow, double x, double y, double z) {
        if (row == null || flow == null || isFreeSpawn(row)) return;
        var route = flow.branchRoute;
        if (route != null) {
            Near near = route.network.nearest(x, y, z);
            if (near != null) route.road = near.road;
            route.pending = null;
            route.chosen = null;
            route.pendingTicks = 0;
            route.turning = false;
        }
        CrowdFlow.attach(route == null ? row : route.road.row, flow, x, z);
        if (route != null && !route.attached) {
            route.attached = true;
            double[] ahead = CrowdFlow.at(route.road.row, flow, flow.progress + flow.direction * .3);
            if (Math.hypot(ahead[0] - x, ahead[2] - z) > .04) flow.heading = Math.atan2(ahead[0] - x, ahead[2] - z);
        }
    }

    static void moved(CrowdData.Emitter row, CrowdFlow.State flow, double x, double z, double distance) {
        if (row == null || flow == null) return;
        if (isFreeSpawn(row)) {
            if (distance < 0.015) flow.stuck++;
            else flow.stuck = 0;
            return;
        }
        CrowdFlow.moved(flow.branchRoute == null ? row : flow.branchRoute.road.row, flow, x, z, distance);
    }

    static double bendSpeed(CrowdData.Emitter row, CrowdFlow.State flow, double speed) {
        if (row == null || flow == null) return speed;
        var route = flow.branchRoute;
        double atBend = NodeGeometry.bendSpeed(route == null ? row : route.road.row, flow.progress, speed);
        return turning(flow) ? atBend * .86 : atBend;
    }

    static boolean turning(CrowdFlow.State flow) {
        if (flow == null) return false;
        var route = flow.branchRoute;
        return route != null && (route.pending != null || route.recent != null && route.turning);
    }

    static double[] velocity(CrowdData.Emitter row, CrowdFlow.State flow, double x, double z, double radius) {
        if (isFreeSpawn(row)) return JurisdictionZones.freeSpawnVelocity(activeEmitters(), row, flow, x, z, radius);
        Route route = flow.branchRoute;
        if (route == null) {
            double[] v = CrowdFlow.velocity(row, flow, x, z, radius);
            if (row != null && row.isLine() && row.speed > 0.01 && Math.hypot(v[0], v[1]) < 0.01) {
                double len = NodeGeometry.pathLength(row);
                if (len >= 0.05) {
                    boolean closed = NodeGeometry.closed(row);
                    double look = Compat1201.clamp(row.speed * .6, .4, .9);
                    return recoverRoadVelocity(row, NodeGeometry.path(row), closed, len, flow, x, z, radius, look, null);
                }
            }
            return v;
        }

        if (route.recent != null) {
            boolean reversed = route.recentDirection != 0 && route.recentDirection != flow.direction;
            double clearDist = Math.max(LEAVE_RADIUS, Math.max(0.5, route.road.row.width) * 0.55);
            double clearProg = Math.min(LEAVE_RADIUS, route.road.length * 0.45);
            double progDelta = route.road.until(route.recentProgress, flow.progress, flow.direction);
            boolean leftProg = route.road.closed
                    ? (progDelta > clearProg && progDelta < route.road.length - clearProg)
                    : Math.abs(progDelta) > clearProg;
            if (reversed || (distance(route.recent, x, z) > clearDist && leftProg)) {
                route.recent = null;
                route.turning = false;
            }
        }
        double roadWidth = Math.max(0.5, route.road.row.width);
        double hubLookAhead = Math.max(LOOK_AHEAD, roadWidth * 0.55);
        if (route.pending != null && (route.road.until(flow.progress, route.pending.progress, flow.direction) < -.9
                || distance(route.pending.hub, x, z) > Math.max(3.0, roadWidth + 1.2))) {
            route.pending = null;
            route.chosen = null;
            route.pendingTicks = 0;
        }
        if (route.pending == null) {
            // If an off-road walker (e.g. pushed across a Jurisdiction Bridge) drifted much closer to another branch,
            // switch seamlessly so it does not stall aiming back across obstacles to a distant branch.
            double offLimit = Math.max(4.5, roadWidth + 2.5);
            if (!route.road.near(x, z, offLimit)) {
                Near near = route.network.nearest(x, z);
                if (near != null && near.road != route.road) {
                    route.road = near.road;
                    route.recent = null;
                    route.turning = false;
                    CrowdFlow.attach(route.road.row, flow, x, z);
                    roadWidth = Math.max(0.5, route.road.row.width);
                    hubLookAhead = Math.max(LOOK_AHEAD, roadWidth * 0.55);
                }
            }
            Link candidate = null;
            double nearest = hubLookAhead;
            for (Link link : route.road.links) {
                double gap = route.road.until(flow.progress, link.progress, flow.direction);
                if (link.hub != route.recent && gap >= -.12 && gap < nearest) {
                    candidate = link;
                    nearest = gap;
                }
            }
            if (candidate != null) {
                Exit exit = choose(route, flow.direction, candidate.hub);
                if (exit == null || exit.road == route.road) {
                    // Through traffic keeps its lane and leaves the junction center for turning traffic.
                    route.recent = candidate.hub;
                    route.recentProgress = candidate.progress;
                    route.recentDirection = flow.direction;
                    route.turning = false;
                } else {
                    route.pending = candidate;
                    route.chosen = exit;
                    route.pendingTicks = 0;
                }
            }
        }
        if (route.pending != null) {
            route.pendingTicks++;
            Hub hub = route.pending.hub;
            double separation = distance(hub, x, z);
            Exit exit = route.chosen;
            double exitWidth = exit == null ? roadWidth : Math.max(0.5, exit.road.row.width);
            // Switch once inside the narrower connected road's mouth so wide->narrow transitions stay inside bounds.
            double switchRadius = Math.max(CROSSING_RADIUS, Math.min(0.75, Math.min(roadWidth, exitWidth) * 0.30));
            int pendingLimit = Math.max(22, (int) Math.ceil(roadWidth * 6.0));
            boolean timedOut = route.pendingTicks >= pendingLimit;
            if (separation <= switchRadius || (timedOut && separation <= Math.max(2.0, roadWidth + 0.6))) {
                double hubExitProg = flow.progress;
                if (exit != null) {
                    route.road = exit.road;
                    flow.progress = exit.progress;
                    flow.direction = exit.direction;
                    hubExitProg = exit.progress;
                    // Sync progress to walker's actual position along the new branch so walkers past hub.point don't walk backwards!
                    CrowdFlow.moved(exit.road.row, flow, x, z, Math.max(0.5, separation));
                }
                route.pending = null;
                route.chosen = null;
                route.pendingTicks = 0;
                route.recent = hub;
                route.recentProgress = hubExitProg;
                route.recentDirection = flow.direction;
                route.turning = true;
            } else if (timedOut) {
                route.pending = null;
                route.chosen = null;
                route.pendingTicks = 0;
                route.recent = hub;
                route.recentProgress = flow.progress;
                route.recentDirection = flow.direction;
                route.turning = false;
            } else if (exit != null && separation > 1e-4) {
                double speed = Compat1201.clamp(row.speed, 0, 5);
                return new double[]{(hub.point[0] - x) * speed / separation, (hub.point[2] - z) * speed / separation};
            }
        }
        // If crowd pressure/relief pushed the walker past CrowdFlow.moved's 0.8m local window, resync progress along the current road.
        if (route.pending == null) {
            double[] curPt = CrowdFlow.at(route.road.row, flow, flow.progress);
            double lag = Math.hypot(x - curPt[0], z - curPt[2]);
            if (lag > Math.max(0.95, roadWidth * 0.5 + 0.35)) {
                CrowdFlow.moved(route.road.row, flow, x, z, Math.min(1.5, lag));
            }
        }
        if (!route.road.closed) {
            if (flow.progress >= route.road.length - .10 && flow.direction > 0) {
                flow.direction = -1;
                route.recent = null;
            } else if (flow.progress <= .10 && flow.direction < 0) {
                flow.direction = 1;
                route.recent = null;
            }
        }
        double lane = flow.lane;
        double lookAhead = Compat1201.clamp(row.speed * .6, .4, .9);
        // Clamp lane proportionally to the active branch width so wide->narrow transitions stay distributed instead of collapsing to centerline.
        double room = NodeGeometry.laneRoom(route.road.row, radius);
        flow.lane = room <= 0 ? 0 : Compat1201.clamp(lane, -room, room);
        if (route.recent != null && route.turning) {
            flow.lane *= 0.35 + 0.65 * Compat1201.clamp(distance(route.recent, x, z) / LEAVE_RADIUS, 0, 1);
        }
        double[] ahead;
        try {
            ahead = CrowdFlow.at(route.road.row, flow, flow.progress + flow.direction * lookAhead);
        } finally {
            flow.lane = lane;
        }
        double dx = ahead[0] - x, dz = ahead[2] - z, distance = Math.hypot(dx, dz);
        double speed = Compat1201.clamp(row.speed, 0, 5);
        if (distance < .03 && speed > 0.01 && route.road.length >= 0.05) {
            return recoverRoadVelocity(route.road.row, route.road.points, route.road.closed, route.road.length,
                    flow, x, z, radius, lookAhead, route);
        }
        return distance < .03 ? new double[]{0, 0} : new double[]{dx * speed / distance, dz * speed / distance};
    }

    /** Prevents spurious {0,0} endpoint or sharp-bend freezes when (x, z) coincides with the clamped look-ahead target. */
    private static double[] recoverRoadVelocity(CrowdData.Emitter roadRow, List<double[]> points, boolean closed,
                                                double length, CrowdFlow.State flow, double x, double z,
                                                double radius, double lookAhead, Route route) {
        double speed = Compat1201.clamp(roadRow.speed, 0, 5);
        if (speed <= 0.01 || length < 0.05) return new double[]{0, 0};
        if (!closed && ((flow.direction > 0 && flow.progress >= length - lookAhead - 0.25)
                || (flow.direction < 0 && flow.progress <= lookAhead + 0.25))) {
            flow.direction = -flow.direction;
            if (route != null) route.recent = null;
        }
        double savedLane = flow.lane;
        double room = NodeGeometry.laneRoom(roadRow, radius);
        flow.lane = room <= 0 ? 0 : Compat1201.clamp(savedLane, -room, room);
        try {
            double ext = Math.min(Math.max(lookAhead * 2.5, 1.8), Math.max(0.5, length * 0.45));
            for (double step : new double[]{lookAhead, ext}) {
                double[] ahead = CrowdFlow.at(roadRow, flow, flow.progress + flow.direction * step);
                double dx = ahead[0] - x, dz = ahead[2] - z, dist = Math.hypot(dx, dz);
                if (dist >= 0.03) return new double[]{dx * speed / dist, dz * speed / dist};
            }
        } finally {
            flow.lane = savedLane;
        }
        if (points != null && points.size() >= 2) {
            double accum = 0;
            double clamped = closed ? ((flow.progress % length) + length) % length : Compat1201.clamp(flow.progress, 0, length);
            for (int i = 1; i < points.size(); i++) {
                double[] a = points.get(i - 1), b = points.get(i);
                double dx = b[0] - a[0], dz = b[2] - a[2], seg = Math.hypot(dx, dz);
                if ((accum + seg >= clamped || i == points.size() - 1) && seg > 1e-6) {
                    return new double[]{(dx / seg) * flow.direction * speed, (dz / seg) * flow.direction * speed};
                }
                accum += seg;
            }
        }
        return new double[]{0, 0};
    }

    private static double distance(Hub hub, double x, double z) {
        return Math.hypot(x - hub.point[0], z - hub.point[2]);
    }

    private static Exit choose(Route route, int forward, Hub hub) {
        int total = 0;
        for (Exit exit : hub.exits) {
            if (exit.road == route.road && exit.direction != forward) continue;
            total += exit.road == route.network.main ? 2 : 1;
        }
        if (total == 0) return null;
        int next = Math.floorMod(hash(route.seed + ++route.visits * 1000003L), total);
        for (Exit exit : hub.exits) {
            if (exit.road == route.road && exit.direction != forward) continue;
            next -= exit.road == route.network.main ? 2 : 1;
            if (next < 0) return exit;
        }
        return null;
    }

    /** Caps layout-fence inset for wide mounted actors so narrow strips/areas never shrink to zero width while world collision stays full-size. */
    static double boundaryRadius(CrowdData.Emitter row, double radius) {
        if (row == null || radius <= 0.35) return radius;
        if (row.isLine()) {
            double halfW = Math.max(0.5, row.width) * 0.5;
            return Math.min(radius, Math.max(0.20, halfW - 0.28));
        }
        if (DiffuserData.isDiffuser(row)) {
            return Math.min(radius, Math.max(0.25, row.diffuserRadius * 0.4));
        }
        return Math.min(radius, 0.45);
    }

    /** Checks ONLY row's own home geometry (Region / Path network / Diffuser) without Jurisdiction Universal Bridge expansion. */
    static boolean insideHome(CrowdData.Emitter row, double x, double z, double radius) {
        if (row == null) return false;
        if (isFreeSpawn(row)) return JurisdictionZones.insideFreeSpawn(activeEmitters(), row, x, z, radius);
        double br = boundaryRadius(row, radius);
        var network = network(row);
        return network == null ? CrowdBounds.inside(row, x, z, br) : network.inside(x, z, br);
    }

    /** Projects (x, z) back onto row's own home geometry without Jurisdiction Universal Bridge expansion. */
    static double[] projectHome(CrowdData.Emitter row, double x, double z, double radius) {
        if (row == null) return null;
        if (isFreeSpawn(row)) return JurisdictionZones.projectFreeSpawn(activeEmitters(), row, x, z, radius);
        double br = boundaryRadius(row, radius);
        var network = network(row);
        if (network == null) return CrowdBounds.project(row, x, z, br);
        if (network.inside(x, z, br)) return new double[]{x, z};
        Near nearest = network.nearest(x, z);
        return nearest == null ? null : CrowdBounds.project(nearest.road.row, x, z, boundaryRadius(nearest.road.row, radius));
    }

    static double homeDistanceSq(CrowdData.Emitter row, double x, double z, double radius) {
        if (row == null || insideHome(row, x, z, radius)) return 0.0;
        double[] p = projectHome(row, x, z, radius);
        if (p == null) return 0.0;
        double dx = p[0] - x, dz = p[1] - z;
        return dx * dx + dz * dz;
    }

    static boolean inside(CrowdData.Emitter row, double x, double z, double radius) {
        if (row == null) return false;
        if (isFreeSpawn(row)) return JurisdictionZones.insideFreeSpawn(activeEmitters(), row, x, z, radius);
        double br = boundaryRadius(row, radius);
        var network = network(row);
        if (network == null ? CrowdBounds.inside(row, x, z, br) : network.inside(x, z, br)) return true;
        return JurisdictionZones.insideUniversalBridge(activeEmitters(), row, x, z, radius);
    }

    static boolean segment(CrowdData.Emitter row, double x, double z, double nextX, double nextZ, double radius) {
        if (row == null) return false;
        double span = Math.hypot(nextX - x, nextZ - z);
        if (isFreeSpawn(row)) {
            var rows = activeEmitters();
            int steps = Compat1201.clamp((int) Math.ceil(span / 0.5), 2, 24);
            for (int i = 1; i <= steps; i++) {
                double t = (double) i / steps;
                if (!JurisdictionZones.insideFreeSpawn(rows, row, x + (nextX - x) * t, z + (nextZ - z) * t, radius)) {
                    return false;
                }
            }
            return true;
        }
        var network = network(row);
        boolean baseOk;
        if (network == null) {
            baseOk = CrowdBounds.segment(row, x, z, nextX, nextZ, boundaryRadius(row, radius));
        } else {
            baseOk = true;
            int steps = Math.max(1, (int)Math.ceil(span / .24));
            for (int i = 1; i <= steps; i++) {
                double t = (double)i / steps;
                if (!network.inside(x + (nextX - x) * t, z + (nextZ - z) * t, radius)) { baseOk = false; break; }
            }
        }
        if (baseOk) return true;
        var rows = activeEmitters();
        int steps = Compat1201.clamp((int) Math.ceil(span / 0.5), 2, 24);
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            if (!JurisdictionZones.insideUniversalBridge(rows, row, x + (nextX - x) * t, z + (nextZ - z) * t, radius)) {
                return false;
            }
        }
        return true;
    }

    static double shoulderWidth(CrowdData.Emitter row) {
        return row != null && row.isLine() ? Math.max(.5, row.width) / 5 : 0;
    }

    static boolean insideTravelArea(CrowdData.Emitter row, double x, double z, double radius) {
        if (row == null) return false;
        if (inside(row, x, z, radius)) return true;
        if (!row.isLine()) return false;
        var network = network(row);
        if (network == null) {
            double br = boundaryRadius(row, radius);
            double reach = Math.max(.5, row.width) * .5 + shoulderWidth(row) - br - (br > 0 ? .015 : 0);
            return reach > 0 && besideRoad(NodeGeometry.path(row), NodeGeometry.closed(row), x, z, reach);
        }
        for (var road : network.roads) {
            double br = boundaryRadius(road.row, radius);
            double roadReach = Math.max(.5, road.row.width) * .5 + shoulderWidth(road.row) - br - (br > 0 ? .015 : 0);
            if (roadReach > 0 && road.near(x, z, roadReach) && besideRoad(road.points, road.closed, x, z, roadReach)) return true;
        }
        return false;
    }

    private static boolean besideRoad(List<double[]> points, boolean closed, double x, double z, double reach) {
        if (points == null) return false;
        double limit = reach * reach;
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            double dx = b[0] - a[0], dz = b[2] - a[2], squared = dx * dx + dz * dz;
            if (squared < 1e-9) continue;
            double progress = ((x - a[0]) * dx + (z - a[2]) * dz) / squared;
            if (!closed && (i == 1 && progress < 0 || i == points.size() - 1 && progress > 1)) continue;
            double t = Compat1201.clamp(progress, 0, 1);
            double px = x - a[0] - t * dx, pz = z - a[2] - t * dz;
            if (px * px + pz * pz <= limit + 1e-9) return true;
        }
        return false;
    }

    static boolean travelSegment(CrowdData.Emitter row, double x, double z, double nextX, double nextZ,
                                 double radius, boolean avoiding) {
        if (segment(row, x, z, nextX, nextZ, radius)) return true;
        if (!row.isLine() || !avoiding && inside(row, x, z, radius) || !insideTravelArea(row, x, z, radius)) return false;
        int steps = Math.max(1, (int)Math.ceil(Math.hypot(nextX - x, nextZ - z) / .24));
        for (int i = 1; i <= steps; i++) {
            double t = (double)i / steps;
            if (!insideTravelArea(row, x + (nextX - x) * t, z + (nextZ - z) * t, radius)) return false;
        }
        return true;
    }

    static double[] project(CrowdData.Emitter row, double x, double z, double radius) {
        if (row == null) return null;
        if (isFreeSpawn(row)) return JurisdictionZones.projectFreeSpawn(activeEmitters(), row, x, z, radius);
        if (JurisdictionZones.insideUniversalBridge(activeEmitters(), row, x, z, radius)) return new double[]{x, z};
        double br = boundaryRadius(row, radius);
        var network = network(row);
        if (network == null) return CrowdBounds.project(row, x, z, br);
        if (network.inside(x, z, br)) return new double[]{x, z};
        Near nearest = network.nearest(x, z);
        return nearest == null ? null : CrowdBounds.project(nearest.road.row, x, z, boundaryRadius(nearest.road.row, radius));
    }

    // Keep the intended deck at stacked intersections, including offset formation slots.
    static double spawnReference(CrowdData.Emitter row, double x, double y, double z) {
        if (row == null || DiffuserData.isDiffuser(row) || InfoPoints.isPoint(row)) return y;
        var network = network(row);
        Near near = network == null ? null : network.nearest(x, y, z);
        if (near != null) return near.y;
        if (!row.isLine()) return LayoutSurface.height(row, x, z);
        // At crossings of a single folded path the nearest XZ segment alone can be a bridge.
        var points = NodeGeometry.path(row);
        double best = Double.POSITIVE_INFINITY, height = y;
        for (int i=1; i<points.size(); i++) {
            var a = points.get(i-1);
            var b = points.get(i);
            double dx = b[0]-a[0], dz = b[2]-a[2], length = dx*dx + dz*dz;
            double t = length < 1e-9 ? 0 : Compat1201.clamp(((x-a[0])*dx+(z-a[2])*dz)/length,0,1);
            double py = a[1]+(b[1]-a[1])*t, ox = x-a[0]-dx*t, oz = z-a[2]-dz*t;
            double distance = ox*ox+oz*oz+(py-y)*(py-y);
            if (distance < best) { height = py; best = distance; }
        }
        return height;
    }

    static List<double[]> nearestLine(CrowdData.Emitter row, double x, double z) {
        var network = network(row);
        Near near = network == null ? null : network.nearest(x, z);
        return near == null ? NodeGeometry.path(row) : near.road.points;
    }
}
