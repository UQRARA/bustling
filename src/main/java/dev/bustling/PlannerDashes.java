package dev.bustling;

/** Clips a segment and carries a moving dash phase continuously across vertices. */
final class PlannerDashes {
    @FunctionalInterface
    interface Dash { void draw(double from, double to); }
    record Range(double start, double end) {}

    private PlannerDashes() {}

    static double phase(double period, double unitsPerSecond) {
        return (System.nanoTime() * 1e-9 * unitsPerSecond) % period;
    }

    static Range clip(double ax, double az, double bx, double bz, double minX, double minZ, double maxX, double maxZ) {
        double dx = bx - ax, dz = bz - az;
        if (dx == 0 && (ax < minX || ax > maxX) || dz == 0 && (az < minZ || az > maxZ)) return null;
        double u0 = 0, u1 = 1;
        if (dx != 0) {
            double first = (minX - ax) / dx, last = (maxX - ax) / dx;
            u0 = Math.max(u0, Math.min(first, last));
            u1 = Math.min(u1, Math.max(first, last));
        }
        if (dz != 0) {
            double first = (minZ - az) / dz, last = (maxZ - az) / dz;
            u0 = Math.max(u0, Math.min(first, last));
            u1 = Math.min(u1, Math.max(first, last));
        }
        return u1 > u0 ? new Range(u0, u1) : null;
    }

    static Range clipHeight(Range clip, double from, double to, double low, double high) {
        if (clip == null) return null;
        if (from == to) return from >= low && from <= high ? clip : null;
        double a = (low - from) / (to - from), b = (high - from) / (to - from);
        double start = Math.max(clip.start, Math.min(a, b));
        double end = Math.min(clip.end, Math.max(a, b));
        return end > start ? new Range(start, end) : null;
    }

    static void emit(Range clip, double distance, double offset, double period, double ink, Dash draw) {
        if (clip == null || distance < .001) return;
        double start = clip.start * distance, end = clip.end * distance;
        double first = Math.floor((start + offset) / period) * period - offset;
        for (double at = first; at < end; at += period) {
            double from = Math.max(at, start), to = Math.min(at + ink, end);
            if (to > from) draw.draw(from / distance, to / distance);
        }
    }
}
