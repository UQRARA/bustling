package dev.bustling;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.WeakHashMap;

/** Effective contours shared by rendering, sampling and movement. The saved control points stay intact. */
final class NodeGeometry {
    static final double MIN_RADIUS = .25;
    static final double MAX_RADIUS = 64;
    private static final ThreadLocal<Map<CrowdData.Emitter, Cached>> CACHE = ThreadLocal.withInitial(WeakHashMap::new);

    private record Cached(List<double[]> source, Map<Integer, Double> radii, List<double[]> contour) {}
    private record Corner(double[] point, double ux, double uz, double vx, double vz, double dyIn, double dyOut,
                          double turn, double trimPerRadius, double limit) {
        double radius(double requested) {
            return Math.min(requested, limit / trimPerRadius);
        }

        void append(List<double[]> points, double radius) {
            double trim = radius * trimPerRadius;
            double startX = point[0] - ux * trim, startZ = point[2] - uz * trim;
            double startY = point[1] - dyIn * trim, endY = point[1] + dyOut * trim;
            double direction = Math.signum(turn);
            double centerX = startX - uz * radius * direction, centerZ = startZ + ux * radius * direction;
            double offsetX = startX - centerX, offsetZ = startZ - centerZ;
            int segments = ForgeJdk.clamp((int)Math.ceil(Math.abs(turn) * Math.max(16 / Math.PI, radius / 1.6)), 2, 64);
            points.add(new double[]{startX, startY, startZ});
            for (int i = 1; i < segments; i++) {
                double progress = i / (double) segments;
                double angle = turn * progress;
                double sin = Math.sin(angle), cos = Math.cos(angle);
                points.add(new double[]{centerX + offsetX * cos - offsetZ * sin,
                        startY + (endY - startY) * progress, centerZ + offsetX * sin + offsetZ * cos});
            }
            points.add(new double[]{point[0] + vx * trim, endY, point[2] + vz * trim});
        }
    }

    private record Bend(int first, int last, double radius, double turnSign) {}
    private record BendSpan(double start, double end, double radius, double turnSign) {}

    private static final class Contour extends AbstractList<double[]> implements RandomAccess {
        private final List<double[]> points;
        private final IdentityHashMap<double[], Boolean> samples;
        private final List<BendSpan> bends;
        private final int[] edges;
        private final boolean ring;
        private final double total;

        Contour(List<double[]> points, IdentityHashMap<double[], Boolean> samples, List<Bend> corners,
                List<Integer> edges, boolean ring) {
            this.points = List.copyOf(points);
            this.samples = samples;
            this.edges = edges.stream().mapToInt(Integer::intValue).toArray();
            this.ring = ring;
            if (corners.isEmpty()) {
                bends = List.of();
                total = 0;
                return;
            }
            double[] progress = new double[points.size()];
            for (int i = 1; i < progress.length; i++) {
                double[] prev = points.get(i - 1), next = points.get(i);
                progress[i] = progress[i - 1] + Math.hypot(next[0] - prev[0], next[2] - prev[2]);
            }
            total = progress[progress.length - 1];
            bends = corners.stream().map(bend ->
                    new BendSpan(progress[bend.first], progress[bend.last], bend.radius, bend.turnSign)).toList();
        }

        double normalize(double progress) {
            return ring ? (progress % total + total) % total : ForgeJdk.clamp(progress, 0, total);
        }

        double distance(BendSpan bend, double progress) {
            if (progress < bend.start) {
                double direct = bend.start - progress;
                return ring ? Math.min(direct, total - bend.end + progress) : direct;
            }
            if (progress > bend.end) {
                double direct = progress - bend.end;
                return ring ? Math.min(direct, total - progress + bend.start) : direct;
            }
            return 0;
        }

        @Override public double[] get(int index) { return points.get(index); }
        @Override public int size() { return points.size(); }
    }

    static boolean sample(List<double[]> points, double[] node) {
        return points instanceof Contour contour && contour.samples.containsKey(node);
    }

    static int controlEdge(List<double[]> points, int segment) {
        return points instanceof Contour contour ? contour.edges[segment] : segment;
    }

    private NodeGeometry() {}

    static List<double[]> path(CrowdData.Emitter emitter) {
        return rounded(emitter) && emitter.isLine() ? effective(emitter, emitter.path) : emitter.path;
    }

    static List<double[]> polygon(CrowdData.Emitter emitter) {
        return rounded(emitter) && !emitter.isLine() ? effective(emitter, emitter.polygon) : emitter.polygon;
    }

    private static boolean rounded(CrowdData.Emitter emitter) {
        return emitter.nodeRadii != null && !emitter.nodeRadii.isEmpty();
    }

    private static List<double[]> effective(CrowdData.Emitter emitter, List<double[]> source) {
        var cache = CACHE.get();
        Cached cached = cache.get(emitter);
        if (cached != null && cached.source == source && cached.radii == emitter.nodeRadii) return cached.contour;
        List<double[]> contour = build(emitter, emitter.nodeRadii);
        cache.put(emitter, new Cached(source, emitter.nodeRadii, contour));
        return contour;
    }

    static List<double[]> controls(CrowdData.Emitter emitter) {
        if (DiffuserData.isDiffuser(emitter)) return List.of();
        if (emitter.isLine()) {
            if (emitter.path == null) return List.of();
            return ring(emitter.path) ? emitter.path.subList(0, emitter.path.size() - 1) : emitter.path;
        }
        if (emitter.polygon != null && emitter.polygon.size() >= (openBoundary(emitter) ? 2 : 3)) return emitter.polygon;
        double minX = Math.min(emitter.a[0], emitter.b[0]), maxX = Math.max(emitter.a[0], emitter.b[0]);
        double minZ = Math.min(emitter.a[2], emitter.b[2]), maxZ = Math.max(emitter.a[2], emitter.b[2]);
        double y = Math.min(emitter.a[1], emitter.b[1]);
        return List.of(new double[]{minX, y, minZ}, new double[]{maxX, y, minZ},
                new double[]{maxX, y, maxZ}, new double[]{minX, y, maxZ});
    }

    static double requested(CrowdData.Emitter emitter, int index) {
        return rounded(emitter) ? storedRadius(emitter.nodeRadii, index) : 0;
    }

    private static double storedRadius(Map<Integer, Double> radii, int index) {
        Double radius = radii.get(index);
        return radius != null && Double.isFinite(radius) && radius >= MIN_RADIUS && radius <= MAX_RADIUS ? radius : 0;
    }

    static double maxRadius(CrowdData.Emitter emitter, List<double[]> controls, int index) {
        if (emitter.pathJunctions != null && emitter.pathJunctions.containsKey(index)) return 0;
        Corner corner = corner(controls, index, closed(emitter));
        return corner == null ? 0 : corner.radius(MAX_RADIUS);
    }

    static boolean set(CrowdData.Emitter emitter, int index, double radius) {
        if (radius == requested(emitter, index)) return false;
        emitter.nodeRadii = changed(emitter, index, radius);
        return true;
    }

    private static Map<Integer, Double> changed(CrowdData.Emitter emitter, int index, double radius) {
        var radii = new HashMap<Integer, Double>();
        if (rounded(emitter)) radii.putAll(emitter.nodeRadii);
        if (radius > 0) radii.put(index, radius);
        else radii.remove(index);
        return radii.isEmpty() ? null : Map.copyOf(radii);
    }

    static boolean valid(CrowdData.Emitter emitter) {
        if (!rounded(emitter)) return true;
        List<double[]> points = controls(emitter);
        if (emitter.nodeRadii.size() > points.size()) return false;
        for (var entry : emitter.nodeRadii.entrySet()) {
            Integer index = entry.getKey();
            Double radius = entry.getValue();
            if (index == null || radius == null || !Double.isFinite(radius) || radius < MIN_RADIUS
                    || radius > MAX_RADIUS || maxRadius(emitter, points, index) <= 0) return false;
        }
        return true;
    }

    static List<double[]> preview(CrowdData.Emitter emitter, int index, double radius) {
        return build(emitter, changed(emitter, index, radius));
    }

    static double bodyRadius(CrowdData.Emitter emitter) {
        return ForgeJdk.clamp(.30 * emitter.size / 1.875, .18, 1.2);
    }

    static double laneRoom(CrowdData.Emitter emitter, double radius) {
        return Math.max(0, emitter.width * .5 - radius - .055);
    }

    static double initialLane(CrowdData.Emitter emitter, int index) {
        // Each actor keeps the same side of the contour when its direction reverses.
        double sample = Integer.toUnsignedLong(emitter.id.hashCode()) * 0x1.0p-32 + index * .6180339887498949;
        return (2 * (sample - Math.floor(sample)) - 1) * .92 * laneRoom(emitter, bodyRadius(emitter));
    }

    static double pathLength(CrowdData.Emitter emitter) {
        var points = path(emitter);
        if (points == null || points.size() < 2) return 0;
        double length = 0;
        double[] previous = ForgeJdk.first(points);
        for (int i = 1; i < points.size(); i++) {
            var next = points.get(i);
            length += Math.hypot(next[0] - previous[0], next[2] - previous[2]);
            previous = next;
        }
        return length;
    }

    static double lane(double offset, CrowdData.Emitter emitter, double progress) {
        if (offset == 0 || !rounded(emitter) || !(path(emitter) instanceof Contour contour) || contour.bends.isEmpty()) return offset;
        double route = contour.normalize(progress);
        double distanceFromCenter = Math.abs(offset);
        double lane = distanceFromCenter;
        for (BendSpan bend : contour.bends) {
            if (offset * bend.turnSign <= 0 || distanceFromCenter <= bend.radius * .55) continue;
            // An inside offset greater than the radius reverses direction along the arc.
            double taper = ForgeJdk.clamp(distanceFromCenter * 2.5, 1.5, 8);
            double relaxed = bend.radius * .55 + (distanceFromCenter - bend.radius * .55)
                    * ease(contour.distance(bend, route) / taper);
            lane = Math.min(lane, relaxed);
        }
        return Math.copySign(lane, offset);
    }

    static double bendSpeed(CrowdData.Emitter emitter, double progress, double speed) {
        if (!rounded(emitter) || !(path(emitter) instanceof Contour contour) || contour.bends.isEmpty()) return speed;
        double route = contour.normalize(progress);
        double lead = ForgeJdk.clamp(speed * .65, 1, 3.5);
        double result = speed;
        for (BendSpan bend : contour.bends) {
            double cap = Math.max(.55, bend.radius * 2.4);
            if (cap >= speed) continue;
            double limit = cap + (speed - cap) * ease(contour.distance(bend, route) / lead);
            result = Math.min(result, limit);
        }
        return result;
    }

    private static double ease(double distance) {
        double t = ForgeJdk.clamp(distance, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static List<double[]> build(CrowdData.Emitter emitter, Map<Integer, Double> radii) {
        List<double[]> controls = controls(emitter);
        boolean strip = emitter.isLine();
        boolean closed = closed(emitter);
        var bends = new ArrayList<Bend>();
        var contour = new ArrayList<double[]>(controls.size() + (radii == null ? 0 : radii.size() * 8));
        var samples = new IdentityHashMap<double[], Boolean>();
        var edges = new ArrayList<Integer>();
        int count = controls.size();
        var corners = new Corner[count];
        var chosen = new double[count];
        var scale = new double[count];
        java.util.Arrays.fill(scale, 1);
        for (int index = 0; index < count; index++) {
            double radius = radii == null ? 0 : storedRadius(radii, index);
            if (radius == 0 || emitter.pathJunctions != null && emitter.pathJunctions.containsKey(index)) continue;
            Corner corner = corner(controls, index, closed);
            if (corner == null) continue;
            corners[index] = corner;
            chosen[index] = corner.radius(radius);
        }
        for (int i = 0; i < count - (closed ? 0 : 1); i++) {
            int next = (i + 1) % count;
            if (corners[i] == null || corners[next] == null) continue;
            double[] a = controls.get(i), b = controls.get(next);
            double span = Math.hypot(a[0] - b[0], a[2] - b[2]) * .94;
            double trim = chosen[i] * corners[i].trimPerRadius + chosen[next] * corners[next].trimPerRadius;
            double factor = Math.min(1, span / trim);
            scale[i] = Math.min(scale[i], factor);
            scale[next] = Math.min(scale[next], factor);
        }
        for (int index = 0; index < count; index++) {
            Corner corner = corners[index];
            if (corner == null) {
                contour.add(controls.get(index));
                edges.add(index);
            } else {
                int firstSample = contour.size();
                double actual = chosen[index] * scale[index];
                corner.append(contour, actual);
                if (strip) bends.add(new Bend(firstSample, contour.size() - 1, actual, Math.signum(corner.turn)));
                int lastSample = contour.size() - 1;
                for (int i = firstSample; i <= lastSample; i++) {
                    samples.put(contour.get(i), Boolean.TRUE);
                    edges.add((i - firstSample) * 2 + 1 < lastSample - firstSample
                            ? Math.floorMod(index - 1, count) : index);
                }
            }
        }
        if (closed && strip && !contour.isEmpty()) contour.add(ForgeJdk.first(contour));
        return new Contour(contour, samples, bends, edges, closed && strip);
    }

    private static boolean ring(List<double[]> points) {
        if (points == null || points.size() < 4) return false;
        double[] first = ForgeJdk.first(points), last = ForgeJdk.last(points);
        return Math.hypot(first[0] - last[0], first[2] - last[2]) < .05;
    }

    static boolean activeLayout(CrowdData.Emitter emitter) { return emitter.enabled && !openBoundary(emitter) && !inverted(emitter); }

    static boolean openBoundary(CrowdData.Emitter emitter) { return emitter != null && Boolean.TRUE.equals(emitter.openBoundary); }

    static boolean inverted(CrowdData.Emitter emitter) { return emitter != null && Boolean.TRUE.equals(emitter.inverted); }

    static boolean closed(CrowdData.Emitter emitter) {
        return emitter.isLine() ? ring(emitter.path) : !openBoundary(emitter);
    }

    private static Corner corner(List<double[]> points, int index, boolean closed) {
        int count = points.size();
        if (count < 3 || index < 0 || index >= count || !closed && (index == 0 || index == count - 1)) return null;
        int before = (index + count - 1) % count, after = (index + 1) % count;
        double[] a = points.get(before), p = points.get(index), b = points.get(after);
        double ux = p[0] - a[0], uz = p[2] - a[2], vx = b[0] - p[0], vz = b[2] - p[2];
        double in = Math.hypot(ux, uz), out = Math.hypot(vx, vz);
        if (in < .05 || out < .05) return null;
        ux /= in;
        uz /= in;
        vx /= out;
        vz /= out;
        double turn = Math.atan2(ux * vz - uz * vx, ux * vx + uz * vz);
        double angle = Math.abs(turn);
        if (angle < .01 || angle > Math.PI - .01) return null;

        double length = Math.min(in, out);
        double limit = length * .94;
        if (closed) {
            for (int i = 0; i < count; i++) {
                if (i == before || i == index) continue;
                double gap = distance(p, points.get(i), points.get((i + 1) % count));
                if (gap < length * .98) limit = Math.min(limit, gap * .45);
            }
        }
        if (limit < .02) return null;
        return new Corner(p, ux, uz, vx, vz, (p[1] - a[1]) / in, (b[1] - p[1]) / out,
                turn, Math.tan(angle * .5), limit);
    }

    private static double distance(double[] p, double[] a, double[] b) {
        double dx = b[0] - a[0], dz = b[2] - a[2];
        double square = dx * dx + dz * dz;
        double progress = square == 0 ? 0 : ForgeJdk.clamp(((p[0] - a[0]) * dx + (p[2] - a[2]) * dz) / square, 0, 1);
        return Math.hypot(p[0] - a[0] - dx * progress, p[2] - a[2] - dz * progress);
    }
}
