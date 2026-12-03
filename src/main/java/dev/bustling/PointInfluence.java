package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

final class PointInfluence {
    record Steering(double x, double z, double hold) {}
    static final Steering NONE = new Steering(0, 0, 0);
    static final Steering STOP = new Steering(0, 0, 1);
    private static final HashMap<Long, List<CrowdData.Emitter>> SECTIONS = new HashMap<>();
    private static ClientLevel level;
    private static long revision;

    static final class Visit {
        private String stoppingAt;
        private long leaveAt, retryAt;

        void pass(long tick, int index) {
            stoppingAt = null;
            retryAt = tick + 100 + Math.floorMod(index * 17, 81);
        }

        private void stop(CrowdData.Emitter point, long tick) {
            stoppingAt = point.id;
            int seconds = InfoPoints.stay(point);
            leaveAt = seconds == 0 ? Long.MAX_VALUE : tick + seconds * 20L;
        }
    }

    private PointInfluence() {}

    static void clear() { SECTIONS.clear(); level = null; }

    static void refresh(ClientLevel world, long nextRevision) {
        if (level == world && revision == nextRevision) return;
        clear();
        level = world;
        revision = nextRevision;
        String dimension = world.dimension().location().toString();
        for (var row : CrowdData.EMITTERS) {
            if (!InfoPoints.isPoint(row) || !row.enabled || !dimension.equals(row.dim)
                    || InfoPoints.weight(row) == 0 || !PointCoverage.reachable(row)) continue;
            double radius = InfoPoints.radius(row) + (InfoPoints.type(row) == InfoPoints.Type.AVERSION ? .75 : 0);
            for (int x = chunk(row.a[0] - radius); x <= chunk(row.a[0] + radius); x++) {
                for (int z = chunk(row.a[2] - radius); z <= chunk(row.a[2] + radius); z++) {
                    SECTIONS.computeIfAbsent(ChunkPos.asLong(x, z), k -> new ArrayList<>()).add(row);
                }
            }
        }
    }

    static CrowdData.Emitter aversionAt(CrowdData.Emitter group, double x, double y, double z) {
        if (group.subLevel != null || SECTIONS.isEmpty()) return null;
        var points = SECTIONS.get(ChunkPos.asLong(chunk(x), chunk(z)));
        if (points == null) return null;
        CrowdData.Emitter deepest = null;
        double strongest = 0;
        for (var point : points) {
            if (InfoPoints.type(point) != InfoPoints.Type.AVERSION) continue;
            double depth = aversionDepth(point, x, y, z);
            double weight = depth * InfoPoints.weight(point);
            if (weight > strongest) {
                strongest = weight;
                deepest = point;
            }
        }
        return deepest;
    }

    static double aversionDepth(CrowdData.Emitter point, double x, double y, double z) {
        return Math.abs(point.a[1] - y) >= 2.5 ? 0
                : Math.max(0, InfoPoints.radius(point) - Math.hypot(point.a[0] - x, point.a[2] - z));
    }

    static double outwardHeading(CrowdData.Emitter point, double x, double z, int index) {
        double dx = x - point.a[0], dz = z - point.a[2];
        return Math.hypot(dx, dz) > 1e-6 ? Math.atan2(dx, dz) : index * 2.3999632297 % (Math.PI * 2);
    }

    static Steering nearby(CrowdData.Emitter group, int index, double x, double y, double z, double bodyRadius,
                           long tick, boolean mobile, Visit visit, double[] flow) {
        if (group.subLevel != null || SECTIONS.isEmpty()) return NONE;
        var points = SECTIONS.get(ChunkPos.asLong(chunk(x), chunk(z)));
        if (points == null) {
            if (visit.stoppingAt != null) visit.pass(tick, index);
            return NONE;
        }
        if (visit.stoppingAt != null && (tick >= visit.leaveAt || !mobile)) visit.pass(tick, index);
        double vx = 0, vz = 0, hold = 0;
        CrowdData.Emitter destination = null;
        double strength = 0, goalX = 0, goalZ = 0, remaining = 0;
        for (var point : points) {
            double dx = point.a[0] - x, dz = point.a[2] - z, dy = Math.abs(point.a[1] - y);
            double distance = Math.hypot(dx, dz), radius = InfoPoints.radius(point);
            var type = InfoPoints.type(point);
            if (type == InfoPoints.Type.AVERSION) radius += .75;
            if (dy >= 2.5 || distance >= radius || !point.enabled) continue;
            double falloff = InfoPoints.weight(point) * (1 - distance / radius) * (1 - dy / 2.5);
            if (type == InfoPoints.Type.GUIDE) {
                if (!mobile || falloff <= 0) continue;
                if (visit.stoppingAt != null || tick < visit.retryAt || falloff <= strength
                        || !CrowdBounds.segment(group, x, z, point.a[0], point.a[2], bodyRadius)) continue;
                if (group.isLine() && distance > .75
                        && dx * flow[0] + dz * flow[1] < 0) continue;
                destination = point;
                strength = falloff;
                goalX = dx;
                goalZ = dz;
                remaining = distance;
                continue;
            }
            double magnitude;
            if (type == InfoPoints.Type.INTEREST) {
                if (mobile && point.id.equals(visit.stoppingAt)) return STOP;
                if (tick < visit.retryAt || visit.stoppingAt != null) continue;
                if (!CrowdBounds.segment(group, x, z, point.a[0], point.a[2], bodyRadius)) continue;
                double ring = Math.min(radius * .5, 1.4 + (index & 3) * .20);
                if (mobile && (Math.abs(distance - ring) < .43 || radius <= 2 && distance < radius * .55)
                        && Math.floorMod(index * 37 + point.id.hashCode(), 100) < 100 * InfoPoints.weight(point)) {
                    visit.stop(point, tick);
                    return STOP;
                }
                magnitude = ForgeJdk.clamp((distance - ring) * 2.1, -1, 3.8) * falloff;
            } else {
                magnitude = -4 * falloff;
            }
            if (distance < 1e-6) {
                dx = Math.sin(index * 2.3999632297);
                dz = Math.cos(index * 2.3999632297);
                distance = 1;
            }
            vx += dx * magnitude / distance;
            vz += dz * magnitude / distance;
        }
        if (visit.stoppingAt != null) visit.pass(tick, index);
        if (destination != null) {
            if (remaining <= .70) visit.pass(tick, index);
            else {
                double pull = Math.min(4.2, remaining * 2.4) * strength / remaining;
                vx += goalX * pull;
                vz += goalZ * pull;
            }
        }
        double length = Math.hypot(vx, vz);
        return length < 1e-5 && hold == 0 ? NONE : length <= 4 ? new Steering(vx, vz, hold)
                : new Steering(vx * 4 / length, vz * 4 / length, hold);
    }

    private static int chunk(double position) { return Mth.floor(position) >> 4; }
}
