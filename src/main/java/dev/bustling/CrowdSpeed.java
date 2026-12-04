package dev.bustling;

final class CrowdSpeed {
    static final double MIN = .1;
    static final double MAX = 6;

    private CrowdSpeed() {}

    static double lower(CrowdData.Emitter row) {
        return bound(row.speedMin == null ? row.speed : row.speedMin);
    }

    static double upper(CrowdData.Emitter row) {
        return bound(row.speedMax == null ? row.speed : row.speedMax);
    }

    static double bound(double speed) {
        return DiffuserData.clamp(speed, MIN, MAX, 1);
    }

    static void setLower(CrowdData.Emitter row, double value) {
        value = bound(value);
        set(row, value, Math.max(value, upper(row)));
    }

    static void setUpper(CrowdData.Emitter row, double value) {
        value = bound(value);
        set(row, Math.min(value, lower(row)), value);
    }

    static void set(CrowdData.Emitter row, double lower, double upper) {
        row.speedMin = lower;
        row.speedMax = upper;
        row.speed = (lower + upper) * .5;
    }

    static void reset(CrowdData.Emitter row) {
        row.speed = 1;
        row.speedMin = row.speedMax = null;
    }

    static boolean valid(CrowdData.Emitter row) {
        if (row.speedMin == null && row.speedMax == null) return true;
        return row.speedMin != null && row.speedMax != null && row.speedMin >= MIN
                && row.speedMax <= MAX && row.speedMin <= row.speedMax;
    }

    static boolean ranged(CrowdData.Emitter row) {
        return row.speedMin != null && row.speedMax != null;
    }

    static double pace(CrowdData.Emitter row, int index) {
        if (!ranged(row)) return row.speed;
        long bits = (row.id.hashCode() + 0x9e3779b97f4a7c15L * (index + 1L));
        bits = (bits ^ bits >>> 30) * 0xbf58476d1ce4e5b9L;
        bits = (bits ^ bits >>> 27) * 0x94d049bb133111ebL;
        double sample = ((bits ^ bits >>> 31) >>> 11) * 0x1.0p-53;
        return row.speedMin + (row.speedMax - row.speedMin) * sample;
    }

    static void applyPace(CrowdData.Emitter row, double[] velocity, double pace) {
        if (!ranged(row)) return;
        double speed = Math.hypot(velocity[0], velocity[1]);
        if (speed <= .01) return;
        velocity[0] *= pace / speed;
        velocity[1] *= pace / speed;
    }
}
