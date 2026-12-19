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
        final Passage passage = new Passage();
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
            double weight = ForgeJdk.clamp(1 - Math.abs(ahead - gap) / (1.5 * gap), 0, 1);
            balance += weight * ForgeJdk.clamp(across / gap, -1, 1);
        }
        return Math.abs(balance) < .25 ? preferred : balance > 0 ? -1 : 1;
    }

    @FunctionalInterface
    interface Walkable { boolean test(double x, double z); }

    /** A short-lived right of way for a one-body opening. The yielding stream
     * steps off the centreline before entering, then rejoins after the pass. */
    static final class Passage {
        double fx, fz, originX, originZ, stepX, stepZ, exit;
        long until = Long.MIN_VALUE, retry, timeout;
        boolean yield;
        private static final class Window {
            long clearAt;
        }
        private Window window;
        private void start(double x, double z, double vx, double vz, long tick, boolean giveWay) {
            originX = x;
            originZ = z;
            fx = vx;
            fz = vz;
            yield = giveWay;
            exit = 2.3;
            until = tick + 38;
            timeout = tick + 122;
        }

        boolean plan(Body self, List<Body> neighbors, double x, double z, double vx, double vz,
                     double step, long tick, Walkable terrain) {
            if (tick > until) {
                if (tick < retry) return false;
                for (Body other : neighbors) {
                    if (other.formation != null) continue;
                    double dx = other.x-x, dz = other.z-z;
                    double ahead = dx*vx + dz*vz;
                    if (ahead < .10 || ahead > 2.5 || Math.abs(dx*vz-dz*vx) > clearance(self,other)) continue;
                    Passage peer = other.passage;
                    if (tick <= peer.until && vx*peer.fx + vz*peer.fz > .8 && ahead < 1.25
                            && peer.timeout > tick + 8) {
                        start(x,z,peer.fx,peer.fz,tick,peer.yield);
                        timeout = peer.timeout;
                        window = peer.window;
                        double separation = (peer.originX-x)*fx + (peer.originZ-z)*fz;
                        exit = Math.min(8, peer.exit + separation);
                        until = Math.min(timeout, peer.yield ? peer.until : tick + (long)(exit / Math.max(step, .04)) + 6);
                        if (!yield) window.clearAt = Math.max(window.clearAt, until);
                        break;
                    }
                    if (tick <= peer.until || (other.targetX-other.x)*vx+(other.targetZ-other.z)*vz > -.005) continue;
                    retry = tick + 4;
                    double probe = Math.min(1.1, ahead * .65);
                    double px = x+vx*probe, pz = z+vz*probe, flank = clearance(self,other)*.8;
                    if (terrain.test(px+vz*flank,pz-vx*flank) || terrain.test(px-vz*flank,pz+vx*flank)
                            || !terrain.test(px,pz)) return false;
                    // Both actors see the same winner independent of update order.
                    boolean giveWay = self.id > other.id;
                    start(x,z,vx,vz,tick,giveWay);
                    peer.start(other.x,other.z,-vx,-vz,tick,!giveWay);
                    window = peer.window = new Window();
                    window.clearAt = until;
                    break;
                }
            }
            if (tick > until) return false;
            // A turn, a changed goal or a new obstacle invalidates the old corridor.
            if (vx*fx + vz*fz < .3 || !yield && !terrain.test(x+fx*step,z+fz*step)) {
                until = tick - 1;
                retry = tick + 5;
                return false;
            }
            double along = (x-originX)*fx + (z-originZ)*fz;
            double across = (x-originX)*fz - (z-originZ)*fx;
            stepX = stepZ = 0;
            if (!yield) {
                if (along > exit) { until = tick-1; return false; }
                stepX = fx*step;
                stepZ = fz*step;
            } else {
                // The entire incoming stream must clear before rear walkers merge.
                // Bound the reservation so a stalled walker cannot hold a doorway forever.
                until = Math.max(until, Math.min(timeout + 28, window.clearAt + 10 + (long)(5*(exit - 2.3))));
                // Rejoin at the mouth of the opening instead of cutting the wall corner.
                double offset = until - tick < 14 ? 0 : self.radius * 2 + .22;
                if (offset == 0 && Math.abs(across) >= 1e-5) until = Math.max(until, Math.min(timeout + 35, tick + 3));
                double shift = ForgeJdk.clamp(offset - across, -step, step);
                if (Math.abs(shift) < 1e-5) {
                    if (offset == 0) {
                        // Keep the second stream aligned through the opening too.
                        yield = false;
                        until = tick + Math.min(120, (long)(exit / Math.max(.04,step)) + 8);
                        timeout = until;
                        window = new Window();
                    }
                    return true;
                }
                stepX = fz*shift;
                stepZ = -fx*shift;
                if (shift > 0 && !terrain.test(x+stepX,z+stepZ)) {
                    stepX = -fx*step;
                    stepZ = -fz*step;
                }
            }
            return true;
        }
    }

    /** Scratch for one mover. Use a common passing side for opposing streams, and
     * brake behind slow traffic instead of trying to overtake into a packed flank. */
    static final class Traffic {
        private double forwardX, forwardZ, speed, look;
        private double positive, negative, closest, lateral, gap, closing;
        private boolean oncoming;

        void begin(double fx, double fz, double pace) {
            forwardX = fx;
            forwardZ = fz;
            speed = pace;
            look = ForgeJdk.clamp(pace * .9 + .65, 1.65, 2.8);
            positive = negative = 0;
            closest = Double.POSITIVE_INFINITY;
        }

        void observe(double dx, double dz, double vx, double vz, double clearance) {
            double ahead = dx * forwardX + dz * forwardZ;
            if (ahead < -.15 || ahead > look) return;
            double across = dx * forwardZ - dz * forwardX;
            double abs = Math.abs(across);
            if (abs > clearance + .95) return;
            if (abs > .1) {
                double load = (1 - Math.max(0, ahead) / look) * ForgeJdk.clamp((clearance + .95 - abs) * 1.5, 0, 1);
                if (across > 0) positive += load;
                else negative += load;
            }
            if (ahead <= .04 || ahead >= closest || abs >= clearance + .12) return;
            double along = vx * forwardX + vz * forwardZ;
            if (along >= speed * .88 || along >= -.15 && abs >= clearance) return;
            double relative = speed - along;
            boolean opposite = along < -.15;
            if (!opposite && ahead > clearance + .18 + relative * .62) return;
            closest = ahead;
            lateral = across;
            gap = clearance;
            closing = relative;
            oncoming = opposite;
        }

        double turn(int preferred) {
            if (!Double.isFinite(closest) || speed <= .05) return 0;
            int side;
            if (Math.abs(lateral) > .16) side = lateral > 0 ? -1 : 1;
            else if (oncoming) side = 1;
            else if (Math.abs(positive - negative) > (preferred == 0 ? .18 : .43)) side = positive < negative ? 1 : -1;
            else side = preferred == 0 ? 1 : preferred;
            double room = (side > 0 ? positive : negative);
            if (!oncoming && room > .75 && closest > gap + .08) return 0;
            double offset = gap + .12 + side * lateral;
            return side * ForgeJdk.clamp(Math.atan2(offset, Math.max(.1, closest - gap * .65)), .12, 1.12);
        }

        double paceScale() {
            if (!Double.isFinite(closest) || oncoming || Math.abs(lateral) > gap * .85) return 1;
            double approach = Math.max(0, closest - gap - .10);
            double limit = speed - closing + approach * 2.2;
            return ForgeJdk.clamp(limit / Math.max(.05, speed), .28, 1);
        }

        double steer(Body actor, List<Body> neighbors, double x, double z,
                     double fx, double fz, double pace, int preferred) {
            begin(fx, fz, pace);
            for (Body other : neighbors) {
                observe(other.x - x, other.z - z, (other.targetX - other.x) * 20,
                        (other.targetZ - other.z) * 20, clearance(actor, other));
            }
            return turn(preferred);
        }
    }

    private static boolean entersClearance(double x, double z, double dx, double dz, double limit) {
        if (x * x + z * z < limit - EPSILON) return false;
        double length = dx * dx + dz * dz;
        if (length < EPSILON) return false;
        double closest = ForgeJdk.clamp(-(x * dx + z * dz) / length, 0, 1);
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
