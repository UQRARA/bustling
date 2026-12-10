package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A tick-local grid of simulated bodies and their reserved destinations. */
final class CrowdSpacing {
    private static final double CELL = 2;
    private static final double COMFORT_PADDING = .06;
    private static final double MAX_MOVE = 1.1;
    private static final double EPSILON = 1e-8;
    private final Map<Long, List<Body>> cells = new HashMap<>();
    private final java.util.ArrayDeque<List<Body>> spareBuckets = new java.util.ArrayDeque<>();
    private double largestRadius, longestReservation;

    static final class Body {
        final long id;
        Object formation;
        boolean cohesive, leader;
        double intentX, intentZ;
        double x, y, z, radius, height, targetX, targetZ, reservationLength;

        Body(long id) {
            this.id = id;
        }
    }

    void clear() {
        for (List<Body> bucket : cells.values()) {
            bucket.clear();
            if (spareBuckets.size() < 512) spareBuckets.addLast(bucket);
        }
        cells.clear();
        largestRadius = longestReservation = 0;
    }

    void add(Body body, double x, double y, double z, double radius, double height, double targetX, double targetZ) {
        body.x = x;
        body.y = y;
        body.z = z;
        body.radius = radius;
        body.height = height;
        largestRadius = Math.max(largestRadius, radius);
        reserve(body, targetX, targetZ);
        cells.computeIfAbsent(key(cell(x), cell(z)), ignored -> spareBuckets.isEmpty() ? new ArrayList<>() : spareBuckets.removeLast()).add(body);
    }

    void reserve(Body body, double x, double z) {
        body.targetX = x;
        body.targetZ = z;
        body.reservationLength = Math.hypot(x - body.x, z - body.z);
        longestReservation = Math.max(longestReservation, body.reservationLength);
    }

    void remove(Body body) {
        var bucket = cells.get(key(cell(body.x), cell(body.z)));
        if (bucket != null) bucket.remove(body);
    }

    void nearby(Body actor, double x, double y, double z, List<Body> out) {
        nearby(actor, x, y, z, 0, false, out);
    }

    void nearby(Body actor, double x, double y, double z, double lookAhead, List<Body> out) {
        nearby(actor, x, y, z, lookAhead, false, out);
    }

    void nearbyIncludingFormation(Body actor, double x, double y, double z, List<Body> out) {
        nearby(actor, x, y, z, 0, true, out);
    }

    private void nearby(Body actor, double x, double y, double z, double lookAhead,
                        boolean includeFormation, List<Body> out) {
        out.clear();
        // Account for the other body's radius and both remaining swept steps.
        double reach = actor.radius + largestRadius + COMFORT_PADDING + MAX_MOVE + longestReservation + lookAhead;
        int minX = cell(x - reach), maxX = cell(x + reach);
        int minZ = cell(z - reach), maxZ = cell(z + reach);
        for (int cx = minX; cx <= maxX; cx++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                List<Body> bucket = cells.get(key(cx, cz));
                if (bucket == null) continue;
                for (Body other : bucket) {
                    if (other == actor || !includeFormation && actor.cohesive && other.cohesive && actor.formation == other.formation
                            || other.y + other.height <= y + .1 || y + actor.height <= other.y + .1) continue;
                    double dx = x - other.x, dz = z - other.z;
                    double range = clearance(actor, other) + COMFORT_PADDING + MAX_MOVE + other.reservationLength + lookAhead;
                    if (dx * dx + dz * dz < range * range) out.add(other);
                }
            }
        }
    }

    boolean canPlace(Body actor, double x, double y, double z, List<Body> scratch) {
        nearbyIncludingFormation(actor, x, y, z, scratch);
        for (Body other : scratch) {
            double gap = clearance(actor, other) + .015;
            double rx = x - other.x, rz = z - other.z;
            if (rx * rx + rz * rz < gap * gap - EPSILON
                    || entersClearance(rx, rz, other.x - other.targetX, other.z - other.targetZ, gap * gap)) return false;
        }
        return true;
    }

    static double pressure(Body actor, List<Body> neighbors, double x, double z, double[] out) {
        return pressure(actor, neighbors, x, z, out, false);
    }

    static double pressure(Body actor, List<Body> neighbors, double x, double z, double[] out, boolean fixedWalker) {
        double sx = 0, sz = 0, overlap = 0;
        for (Body other : neighbors) {
            if (fixedWalker && other.formation != null) continue;
            double dx = x - other.x, dz = z - other.z;
            double hardGap = clearance(actor, other), gap = hardGap + COMFORT_PADDING;
            double distanceSquared = dx * dx + dz * dz;
            if (distanceSquared >= gap * gap) continue;
            overlap += Math.max(0, hardGap * hardGap - distanceSquared);
            if (distanceSquared < EPSILON) {
                long first = Math.min(actor.id, other.id), second = Math.max(actor.id, other.id);
                double angle = Math.floorMod(first * 73856093L + second * 19349663L, 6283) / 1000.0;
                double sign = actor.id < other.id ? 1 : -1;
                sx += Math.cos(angle) * sign * gap;
                sz += Math.sin(angle) * sign * gap;
            } else {
                double distance = Math.sqrt(distanceSquared), scale = (gap - distance) / distance;
                sx += dx * scale;
                sz += dz * scale;
            }
        }
        double length = Math.hypot(sx, sz);
        double scale = length > .25 ? .25 / length : 1;
        out[0] = sx * scale;
        out[1] = sz * scale;
        return overlap;
    }

    static boolean permits(Body actor, List<Body> neighbors, double x, double z, double dx, double dz) {
        return permits(actor, neighbors, x, z, dx, dz, 0);
    }

    static boolean permits(Body actor, List<Body> neighbors, double x, double z, double dx, double dz,
                           double recoveryOverlap) {
        double oldOverlap = 0, newOverlap = 0;
        for (Body other : neighbors) {
            double rx = x - other.x, rz = z - other.z;
            double tx = x - other.targetX, tz = z - other.targetZ;
            double gap = clearance(actor, other), limit = gap * gap;
            // During recovery allow slight contact with a third body if the total penetration drops.
            double contact = Math.max(gap - .035, gap * .95);
            double sweepLimit = recoveryOverlap > 0 ? Math.max(contact * contact, limit - recoveryOverlap * .6) : limit;
            if (entersClearance(rx, rz, dx, dz, sweepLimit)
                    || entersClearance(tx, tz, dx, dz, sweepLimit)
                    || entersClearance(rx, rz, dx + tx - rx, dz + tz - rz, sweepLimit)) return false;
            oldOverlap += Math.max(0, limit - (rx * rx + rz * rz));
            newOverlap += Math.max(0, limit - ((rx + dx) * (rx + dx) + (rz + dz) * (rz + dz)));
        }
        return recoveryOverlap > 0 ? newOverlap < recoveryOverlap - EPSILON : newOverlap <= oldOverlap + EPSILON;
    }

    static boolean blocksStep(Body actor, Body other, double x, double z, double dx, double dz) {
        return blocksStep(actor, other, x, z, dx, dz, 1);
    }

    static boolean blocksStep(Body actor, Body other, double x, double z, double dx, double dz, double clearanceScale) {
        double rx = x - other.x, rz = z - other.z, tx = x - other.targetX, tz = z - other.targetZ;
        double gap = clearance(actor, other) * clearanceScale, limit = gap * gap;
        return entersClearance(rx, rz, dx, dz, limit) || entersClearance(tx, tz, dx, dz, limit)
                || entersClearance(rx, rz, dx + tx - rx, dz + tz - rz, limit)
                || Math.max(0, limit - ((rx + dx) * (rx + dx) + (rz + dz) * (rz + dz)))
                    > Math.max(0, limit - (rx * rx + rz * rz)) + EPSILON;
    }

    static boolean clearsAlongside(Body mover, Body walker, double x, double z, double nx, double nz,
                                   double walkerX, double walkerZ, double scale) {
        double rx = walker.x - x, rz = walker.z - z;
        double tx = walkerX - nx, tz = walkerZ - nz;
        double safe = scale * (mover.radius + walker.radius), squared = safe * safe;
        double before = rx * rx + rz * rz, after = tx * tx + tz * tz;
        if (before < squared) return after > before + .015;
        return after >= squared && !entersClearance(rx, rz, tx - rx, tz - rz, squared);
    }

    record Yield(double dx, double dz, double forwardX, double forwardZ, double across) {}

    /** A leader's intended path is visible even when another body prevented its last reservation. */
    static Yield yieldForFormation(Body actor, List<Body> neighbors, double x, double z) {
        if (actor.formation != null) return null;
        double best = 0;
        Yield choice = null;
        for (Body other : neighbors) {
            if (other.formation == null) continue;
            double vx = other.targetX - other.x, vz = other.targetZ - other.z;
            double speed = Math.hypot(vx, vz);
            if (speed <= .02 && other.leader) {
                vx = other.intentX;
                vz = other.intentZ;
                speed = Math.hypot(vx, vz);
            }
            double rx = x - other.x, rz = z - other.z;
            double reach = clearance(actor, other) + .34;
            if (speed > .02) {
                vx /= speed;
                vz /= speed;
                double ahead = rx * vx + rz * vz, across = rx * vz - rz * vx;
                if (ahead < -.18 || ahead > (other.leader ? 1.9 : 1.65)) continue;
                double weight = (reach - Math.abs(across)) * (1 - Math.max(0, ahead) * .24);
                if (weight <= best) continue;
                double sign = Math.abs(across) < .04 ? (actor.id < other.id ? -1 : 1) : Math.signum(across);
                best = weight;
                choice = new Yield(sign * vz + .32 * vx, -sign * vx + .32 * vz, vx, vz, across);
            } else {
                double distance = Math.hypot(rx, rz);
                double weight = reach * .72 - distance;
                if (weight <= best) continue;
                best = weight;
                choice = new Yield(distance > .001 ? rx / distance : actor.id < other.id ? -1 : 1,
                        distance > .001 ? rz / distance : 0, 0, 0, 0);
            }
        }
        return choice;
    }

    /** Give an occupant of the outer ring a sideways direction if it blocks a retreating neighbor. */
    static boolean yieldForRetreat(Body actor, List<Body> neighbors, double x, double z,
                                   double playerX, double playerZ, double[] out) {
        double xFromPlayer = x - playerX, zFromPlayer = z - playerZ;
        double best = 0;
        for (Body other : neighbors) {
            double rx = other.x - playerX, rz = other.z - playerZ;
            double distance = Math.hypot(rx, rz);
            if (distance < .001 || distance >= PlayerApproach.HOLD_DISTANCE - .002) continue;
            double normalX = rx / distance, normalZ = rz / distance;
            double ahead = xFromPlayer * normalX + zFromPlayer * normalZ;
            double sideways = -xFromPlayer * normalZ + zFromPlayer * normalX;
            double gap = clearance(actor, other) + COMFORT_PADDING;
            if (ahead < distance || ahead > PlayerApproach.RETREAT_DISTANCE + gap) continue;
            double obstruction = gap - Math.abs(sideways);
            if (obstruction <= best) continue;
            best = obstruction;
            double side = Math.abs(sideways) < .015 ? (actor.id < other.id ? -1 : 1) : Math.signum(sideways);
            out[0] = -normalZ * side + normalX * .35;
            out[1] = normalX * side + normalZ * .35;
        }
        return best > 0;
    }

    /** Find the less occupied flank of the crowd facing inward toward the player. */
    static int approachSide(Body actor, List<Body> neighbors, double x, double z,
                            double inwardX, double inwardZ, int preferred) {
        double balance = 0;
        for (Body other : neighbors) {
            double dx = other.targetX - x, dz = other.targetZ - z;
            double ahead = dx * inwardX + dz * inwardZ;
            double across = -dx * inwardZ + dz * inwardX;
            double gap = clearance(actor, other);
            if (ahead < -gap * .35 || ahead > gap * 2.5 || Math.abs(across) > gap * 2.5) continue;
            double weight = Math.clamp(1 - Math.abs(ahead - gap) / (1.5 * gap), 0, 1);
            balance += weight * Math.clamp(across / gap, -1, 1);
        }
        return Math.abs(balance) < .25 ? preferred : balance > 0 ? -1 : 1;
    }

    /** Suggest a steering angle offset to weave around slower or blocking neighbors ahead. */
    static double overtakeTurn(Body actor, List<Body> neighbors, double x, double z,
                               double forwardX, double forwardZ, double speed, int preferredSide) {
        if (neighbors.isEmpty() || speed <= .05) return 0;
        double look = Math.clamp(speed * .70, 1.05, 2.8);
        double bestUrgency = 0;
        double blockerAcross = 0;
        double positiveLoad = 0, negativeLoad = 0;
        for (Body other : neighbors) {
            double dx = other.x - x, dz = other.z - z;
            double ahead = dx * forwardX + dz * forwardZ;
            double across = dx * forwardZ - dz * forwardX;
            double tx = other.targetX - x, tz = other.targetZ - z;
            double targetAhead = tx * forwardX + tz * forwardZ;
            double targetAcross = tx * forwardZ - tz * forwardX;
            double gap = clearance(actor, other) + COMFORT_PADDING;
            double minAhead = Math.min(ahead, targetAhead);
            double maxAhead = Math.max(ahead, targetAhead);
            if (maxAhead < -.05 || minAhead > look) continue;
            double lateralSpan = gap + 1.1;
            double loadAcross = Math.abs(across) <= Math.abs(targetAcross) ? across : targetAcross;
            if (Math.abs(loadAcross) < lateralSpan) {
                double proximity = Math.clamp(1 - Math.max(0, minAhead) / look, .15, 1.0);
                double load = proximity * Math.clamp(1 - Math.abs(loadAcross) / lateralSpan, .1, 1.0);
                if (loadAcross >= 0) positiveLoad += load;
                if (loadAcross <= 0) negativeLoad += load;
            }
            double corridor = gap + .22;
            boolean inCorridor = ahead > -.05 && Math.abs(across) < corridor
                    || targetAhead > -.05 && Math.abs(targetAcross) < corridor;
            if (!inCorridor) continue;
            double otherForwardSpeed = ((other.targetX - other.x) * forwardX + (other.targetZ - other.z) * forwardZ) * 20;
            boolean slowerOrCloser = otherForwardSpeed < speed * .88 || minAhead < gap + .12 && otherForwardSpeed <= speed;
            if (!slowerOrCloser) continue;
            double urgency = Math.clamp(1 - Math.max(0, minAhead - gap) / look, .20, 1.0);
            if (urgency > bestUrgency) {
                bestUrgency = urgency;
                blockerAcross = Math.abs(across) <= Math.abs(targetAcross) ? across : targetAcross;
            }
        }
        if (bestUrgency <= 0) return 0;
        int side;
        if (Math.abs(positiveLoad - negativeLoad) > .18) side = positiveLoad < negativeLoad ? 1 : -1;
        else if (Math.abs(blockerAcross) > .14) side = blockerAcross > 0 ? -1 : 1;
        else side = preferredSide != 0 ? preferredSide : (actor.id & 1) == 0 ? 1 : -1;
        return side * Math.clamp(.32 + bestUrgency * .62, .32, .94);
    }

    private static boolean entersClearance(double x, double z, double dx, double dz, double limit) {
        if (x * x + z * z < limit - EPSILON) return false;
        double length = dx * dx + dz * dz;
        if (length < EPSILON) return false;
        double closest = Math.clamp(-(x * dx + z * dz) / length, 0, 1);
        double nearX = x + dx * closest, nearZ = z + dz * closest;
        return nearX * nearX + nearZ * nearZ < limit - EPSILON;
    }

    private static double clearance(Body a, Body b) {
        double sum = a.radius + b.radius;
        return a.formation != null && a.formation == b.formation ? .58 * sum : sum;
    }

    private static int cell(double value) {
        return (int)Math.floor(value / CELL);
    }

    private static long key(int x, int z) {
        return ((long)x << 32) ^ (z & 0xffffffffL);
    }
}
