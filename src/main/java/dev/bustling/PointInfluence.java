package dev.bustling;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

final class PointInfluence {
    record Aim(CrowdData.Emitter point, double x, double z) {}
    private static final class Index {
        final java.util.IdentityHashMap<CrowdData.Emitter, Long2ObjectOpenHashMap<List<CrowdData.Emitter>>> byOwner = new java.util.IdentityHashMap<>();
        final java.util.IdentityHashMap<CrowdData.Emitter, Long2ObjectOpenHashMap<List<CrowdData.Emitter>>> byDistrict = new java.util.IdentityHashMap<>();
        Level level;
        long revision = Long.MIN_VALUE, epoch;
        void clear() { byOwner.clear(); byDistrict.clear(); level = null; revision = Long.MIN_VALUE; epoch++; }
    }
    private static final Index CLIENT = new Index(), SERVER = new Index();
    private static Index index() { return PathBranches.inServerScope() ? SERVER : CLIENT; }
    private static final double VERTICAL_REACH = 2.5;
    private static final double[] INTEREST_RING = {1, .60, .25, 0};
    private static final double[] GUIDE_END = {.6, 0, -.6, -1.2, -2};


    static final class Visit {
        Aim aim;
        private long epoch = Long.MIN_VALUE, leaveAt, retryAt;
        private String avoidance;
        private int side;
        private boolean drewStanding;

        boolean refresh() {
            long revision = index().epoch;
            if (epoch == revision) return false;
            epoch = revision;
            clear();
            return true;
        }

        void pass(long tick, int index) {
            aim = null;
            leaveAt = 0;
            retryAt = tick + 100 + Math.floorMod(index * 17, 81);
        }

        void stop(long tick) {
            int seconds = InfoPoints.stay(aim.point);
            leaveAt = seconds == 0 ? Long.MAX_VALUE : tick + seconds * 20L;
        }

        boolean staying() { return leaveAt != 0; }

        boolean activeForStanding(long tick) { return drewStanding && (aim != null || tick < retryAt); }

        int side(CrowdData.Emitter point, double cross, int index) {
            if (!point.id.equals(avoidance)) {
                avoidance = point.id;
                side = Math.abs(cross) < .15 ? (index & 1) == 0 ? 1 : -1 : cross > 0 ? 1 : -1;
            }
            return side;
        }

        void switchSide() { side = -side; }

        private void clear() {
            aim = null;
            leaveAt = retryAt = 0;
            avoidance = null;
            drewStanding = false;
        }
    }

    private PointInfluence() {}

    static void clear() { CLIENT.clear(); }
    static void clearServer() { SERVER.clear(); }

    // Server rows are indexed once across dimensions. Each owner belongs to exactly one dimension.
    static void refresh(Level world, long nextRevision) {
        Index index = index();
        if (index.level == world && index.revision == nextRevision) return;
        index.clear();
        index.level = world;
        index.revision = nextRevision;
        String dimension = world == null ? null : world.dimension().location().toString();
        for (var row : PathBranches.activeEmitters()) {
            if (!InfoPoints.isPoint(row) || !row.enabled || dimension != null && !dimension.equals(row.dim)
                    || InfoPoints.weight(row) == 0 || !PointCoverage.reachable(row)) continue;
            var type = InfoPoints.type(row);
            if (type == InfoPoints.Type.SPAWN || type == InfoPoints.Type.WAYPOINT) continue;
            var district = PointCoverage.pointDistrict(row);
            var directOwner = PointCoverage.owner(row);
            var owner = directOwner == null ? null : PathBranches.owner(directOwner);
            double radius = InfoPoints.radius(row) + 5;
            if (district != null) {
                var sections = index.byDistrict.computeIfAbsent(district, k -> new Long2ObjectOpenHashMap<>());
                for (int x = chunk(row.a[0] - radius); x <= chunk(row.a[0] + radius); x++) {
                    for (int z = chunk(row.a[2] - radius); z <= chunk(row.a[2] + radius); z++) {
                        long ck = ChunkPos.asLong(x, z);
                        List<CrowdData.Emitter> bucket = sections.get(ck);
                        if (bucket == null) {
                            bucket = new ArrayList<>();
                            sections.put(ck, bucket);
                        }
                        bucket.add(row);
                    }
                }
            }
            if (owner != null && (district == null || JurisdictionZones.bridgeDistrict(PathBranches.activeEmitters(), owner) != district)) {
                var sections = index.byOwner.computeIfAbsent(owner, k -> new Long2ObjectOpenHashMap<>());
                for (int x = chunk(row.a[0] - radius); x <= chunk(row.a[0] + radius); x++) {
                    for (int z = chunk(row.a[2] - radius); z <= chunk(row.a[2] + radius); z++) {
                        long ck = ChunkPos.asLong(x, z);
                        List<CrowdData.Emitter> bucket = sections.get(ck);
                        if (bucket == null) {
                            bucket = new ArrayList<>();
                            sections.put(ck, bucket);
                        }
                        bucket.add(row);
                    }
                }
            }
        }
    }

    static boolean hasPoints(CrowdData.Emitter layout) {
        Index idx = index();
        if (layout == null || layout.subLevel != null) return false;
        if (!idx.byOwner.isEmpty() && idx.byOwner.containsKey(PathBranches.owner(layout))) return true;
        if (!idx.byDistrict.isEmpty()) {
            var district = JurisdictionZones.bridgeDistrict(PathBranches.activeEmitters(), layout);
            if (district != null && idx.byDistrict.containsKey(district)) return true;
        }
        return false;
    }

    private static List<CrowdData.Emitter> local(CrowdData.Emitter layout, double x, double z) {
        Index idx = index();
        if (layout == null || layout.subLevel != null) return List.of();
        long key = ChunkPos.asLong(chunk(x), chunk(z));
        List<CrowdData.Emitter> owned = List.of();
        if (!idx.byOwner.isEmpty()) {
            var sections = idx.byOwner.get(PathBranches.owner(layout));
            if (sections != null) owned = sections.getOrDefault(key, List.of());
        }
        List<CrowdData.Emitter> bridged = List.of();
        if (!idx.byDistrict.isEmpty()) {
            var district = JurisdictionZones.bridgeDistrict(PathBranches.activeEmitters(), layout);
            if (district != null) {
                var sections = idx.byDistrict.get(district);
                if (sections != null) bridged = sections.getOrDefault(key, List.of());
            }
        }
        if (bridged.isEmpty()) return owned;
        if (owned.isEmpty()) return bridged;
        var merged = new ArrayList<CrowdData.Emitter>(owned.size() + bridged.size());
        merged.addAll(owned);
        merged.addAll(bridged);
        return merged;
    }

    static CrowdData.Emitter aversionAt(CrowdData.Emitter group, double x, double y, double z) {
        CrowdData.Emitter deepest = null;
        double strongest = 0;
        for (var point : local(group, x, z)) {
            if (InfoPoints.type(point) != InfoPoints.Type.AVERSION) continue;
            double weight = aversionDepth(point, x, y, z) * InfoPoints.weight(point);
            if (weight > strongest) {
                strongest = weight;
                deepest = point;
            }
        }
        return deepest;
    }

    static double aversionDepth(CrowdData.Emitter point, double x, double y, double z) {
        return !atHeight(point, y) ? 0 : Math.max(0, avoidedRadius(point) - distance(point, x, z));
    }

    private static double avoidedRadius(CrowdData.Emitter point) {
        return InfoPoints.radius(point) * (.30 + .70 * InfoPoints.weight(point));
    }

    static double outwardHeading(CrowdData.Emitter point, double x, double z, int index) {
        double dx = x - point.a[0], dz = z - point.a[2];
        return Math.hypot(dx, dz) > 1e-6 ? Math.atan2(dx, dz) : index * 2.3999632297 % (Math.PI * 2.0);
    }

    /** Test the route segment against the circle, allowing a walker caught inside to leave. */
    static boolean blocks(CrowdData.Emitter group, double x, double y, double z, double nx, double nz, double bodyRadius) {
        for (var point : local(group, x, z)) {
            if (InfoPoints.type(point) == InfoPoints.Type.AVERSION && atHeight(point, y)
                    && crosses(point, x, z, nx, nz, bodyRadius)) return true;
        }
        return false;
    }

    private static boolean crosses(CrowdData.Emitter point, double x, double z, double nx, double nz, double bodyRadius) {
        double radius = avoidedRadius(point) + bodyRadius;
        double from = distance(point, x, z);
        if (from < radius - .01) return distance(point, nx, nz) < from - .01;
        double dx = nx - x, dz = nz - z;
        double squared = dx * dx + dz * dz;
        if (squared < 1e-8) return false;
        double at = Compat1201.clamp(((point.a[0] - x) * dx + (point.a[2] - z) * dz) / squared, 0, 1);
        return distance(point, x + dx * at, z + dz * at) < radius - .02;
    }

    static Aim avoidance(CrowdData.Emitter group, double x, double y, double z, double r, double vx, double vz) {
        double speed = Math.hypot(vx, vz);
        if (speed < .01) return null;
        double ahead = Compat1201.clamp(speed * .8, 1.2, 2.8);
        CrowdData.Emitter best = null;
        double gap = Double.POSITIVE_INFINITY;
        for (var point : local(group, x, z)) {
            if (InfoPoints.type(point) != InfoPoints.Type.AVERSION || !atHeight(point, y)
                    || !crosses(point, x, z, x + vx * ahead / speed, z + vz * ahead / speed, r)) continue;
            double distance = distance(point, x, z) - avoidedRadius(point);
            if (distance < gap) { best = point; gap = distance; }
        }
        return best == null ? null : new Aim(best, 0, 0);
    }

    static Aim bypass(CrowdData.Emitter point, Visit visit, int index, double x, double z,
                      double r, double vx, double vz) {
        double ax = x - point.a[0], az = z - point.a[2], length = Math.hypot(ax, az);
        if (length < .01) return null;
        int direction = visit.side(point, ax * vz - az * vx, index);
        double ux = ax / length, uz = az / length;
        double ring = Math.max(length, avoidedRadius(point) + r) + .65;
        double tangent = Compat1201.clamp(ring * .65, 1.25, 2.3);
        return new Aim(point, point.a[0] + ux * ring - uz * direction * tangent,
                point.a[2] + uz * ring + ux * direction * tangent);
    }

    static Aim destination(CrowdData.Emitter group, int index, double x, double y, double z, double bodyRadius,
                           long tick, Visit visit, boolean standing, double vx, double vz) {
        visit.refresh();
        if (visit.aim != null) {
            var aim = visit.aim;
            double reach = InfoPoints.radius(aim.point) + 3;
            if (!atHeight(aim.point, y) || distance(aim.point, x, z) > reach || visit.staying() && tick >= visit.leaveAt) {
                visit.pass(tick, index);
            } else return aim;
        }
        if (tick < visit.retryAt) return null;
        visit.drewStanding = false;
        Aim best = null;
        double strength = 0;
        for (var point : local(group, x, z)) {
            var type = InfoPoints.type(point);
            if (type == InfoPoints.Type.AVERSION || !atHeight(point, y)) continue;
            double radius = InfoPoints.radius(point), distance = distance(point, x, z);
            double weight = InfoPoints.weight(point);
            double reach = type == InfoPoints.Type.GUIDE ? radius + Math.min(1.5, radius * .25) : radius;
            double participation = standing ? type == InfoPoints.Type.INTEREST ? (weight - .8) * 5 : 0 : weight;
            if (distance > reach || phase(point, index) >= participation) continue;
            double score = weight * (1 - .65 * distance / reach);
            if (score <= strength) continue;
            Aim candidate = type == InfoPoints.Type.GUIDE
                    ? guide(group, point, x, z, bodyRadius, vx, vz)
                    : interest(group, point, index, x, z, bodyRadius);
            if (candidate != null) { best = candidate; strength = score; }
        }
        visit.aim = best;
        visit.drewStanding = standing && best != null;
        return best;
    }

    static CrowdData.Emitter interestFocus(CrowdData.Emitter group, int index, double x, double y, double z) {
        CrowdData.Emitter best = null;
        double strength = 0;
        for (var point : local(group, x, z)) {
            if (InfoPoints.type(point) != InfoPoints.Type.INTEREST || !atHeight(point, y)
                    || phase(point, index) >= InfoPoints.weight(point)) continue;
            double distance = distance(point, x, z), radius = InfoPoints.radius(point);
            if (distance > radius) continue;
            double score = InfoPoints.weight(point) * (1 - .65 * distance / radius);
            if (score > strength) {
                best = point;
                strength = score;
            }
        }
        return best;
    }

    private static Aim interest(CrowdData.Emitter group, CrowdData.Emitter point, int index,
                                double x, double z, double bodyRadius) {
        double offset = (Math.floorMod(index * 73, 31) - 15) * .036;
        double angle = outwardHeading(point, x, z, index) + offset;
        double reach = Math.min(InfoPoints.radius(point) * .72, 1.65 + (index & 7) * .27);
        for (double scale : INTEREST_RING) {
            double gx = point.a[0] + Math.sin(angle) * reach * scale;
            double gz = point.a[2] + Math.cos(angle) * reach * scale;
            if (PathBranches.inside(group, gx, gz, bodyRadius)
                    && aversionAt(group, gx, point.a[1], gz) == null) return new Aim(point, gx, gz);
        }
        return null;
    }

    /** Carry the incoming lane through the circle rather than targeting the marker. */
    static Aim guide(CrowdData.Emitter group, CrowdData.Emitter point, double x, double z,
                     double bodyRadius, double vx, double vz) {
        double speed = Math.hypot(vx, vz);
        if (speed < .01) return null;
        double ux = vx / speed, uz = vz / speed;
        double dx = point.a[0] - x, dz = point.a[2] - z;
        double along = dx * ux + dz * uz;
        double across = dx * uz - dz * ux;
        double radius = InfoPoints.radius(point);
        if (along < 0 || Math.abs(across) >= radius + Math.min(1, radius * .3)) return null;
        double lane = Compat1201.clamp(across, -radius * .85, radius * .85);
        double correction = Math.abs(across) < radius * .94 ? 0 : across - lane;
        double length = along + Math.sqrt(radius * radius - lane * lane);
        for (double extra : GUIDE_END) {
            double t = length + extra;
            if (t <= .8 || t <= along + .25) break;
            double gx = x + ux * t + uz * correction, gz = z + uz * t - ux * correction;
            if (PathBranches.segment(group, x, z, gx, gz, bodyRadius)) return new Aim(point, gx, gz);
        }
        return null;
    }

    private static double phase(CrowdData.Emitter point, int index) {
        return Math.floorMod(index * 37L + point.id.hashCode(), 997) / 997d;
    }

    private static boolean atHeight(CrowdData.Emitter point, double y) {
        return Math.abs(point.a[1] - y) < VERTICAL_REACH;
    }

    private static double distance(CrowdData.Emitter point, double x, double z) {
        return Math.hypot(point.a[0] - x, point.a[2] - z);
    }

    private static int chunk(double position) { return Mth.floor(position) >> 4; }
}
