package dev.bustling;

import java.util.ArrayList;

/** Positions indexed by distance walked by the leader. Turns in place do not change the followers' route. */
final class FormationTrail {
    record Position(double x, double z, double yaw) {}
    private record Mark(double distance, Position position) {}
    private final ArrayList<Mark> marks = new ArrayList<>();
    private int first;
    private double distance;
    private Position head;

    boolean isInitialized() {
        return head != null && !marks.isEmpty();
    }

    void reset(double x, double z, double yaw) {
        marks.clear();
        first = 0;
        distance = 0;
        head = new Position(x, z, yaw);
        marks.add(new Mark(0, head));
    }

    void advance(double x, double z, double reach) {
        if (!Double.isFinite(x) || !Double.isFinite(z)) return;
        if (head == null || marks.isEmpty()) {
            reset(x, z, 0);
            return;
        }
        double dx = x - head.x, dz = z - head.z;
        double step = Math.hypot(dx, dz);
        if (step < 1e-6) return;
        distance += step;
        double yaw = Math.atan2(dx, dz);
        var last = ForgeJdk.last(marks);
        double turn = yaw - last.position.yaw;
        if (distance - last.distance >= .24 || distance - last.distance >= .09 && Math.cos(turn) < .94) {
            marks.add(new Mark(distance, new Position(x, z, yaw)));
        }
        head = new Position(x, z, yaw);
        while (first + 1 < marks.size() && marks.get(first + 1).distance < distance - reach - .65) first++;
        if (first >= 32) {
            marks.subList(0, first).clear();
            first = 0;
        }
    }

    Position slot(double behind, double across, double turningDelay) {
        if (head == null || marks.isEmpty()) return null;
        var base = at(behind);
        double yaw = turningDelay > behind ? at(turningDelay).yaw : base.yaw;
        return new Position(base.x + across * Math.cos(yaw), base.z - across * Math.sin(yaw), yaw);
    }

    private Position at(double behind) {
        double target = distance - behind;
        if (target >= distance - 1e-6 || marks.isEmpty()) return head;
        int startIdx = Math.max(0, Math.min(first, marks.size() - 1));
        var oldest = marks.get(startIdx);
        if (target <= oldest.distance) {
            var point = oldest.position;
            double extra = target - oldest.distance;
            return new Position(point.x + Math.sin(point.yaw) * extra, point.z + Math.cos(point.yaw) * extra, point.yaw);
        }
        int low = startIdx, high = marks.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (marks.get(middle).distance <= target) low = middle;
            else high = middle - 1;
        }
        var start = marks.get(low);
        var end = low + 1 < marks.size() ? marks.get(low + 1) : new Mark(distance, head);
        double span = end.distance - start.distance;
        double fraction = span > 1e-9 ? (target - start.distance) / span : 1.0;
        var a = start.position;
        var b = end.position;
        double yaw = a.yaw + Math.atan2(Math.sin(b.yaw - a.yaw), Math.cos(b.yaw - a.yaw)) * fraction;
        return new Position(a.x + (b.x - a.x) * fraction, a.z + (b.z - a.z) * fraction, yaw);
    }
}
