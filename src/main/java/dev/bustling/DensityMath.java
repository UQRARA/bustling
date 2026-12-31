package dev.bustling;

import java.util.List;

/** Fractional crowd density helpers: supports 1/10..1/2 (1 walker per N chunks) and 1..200. */
public final class DensityMath {
    public static final int MAX_DENOM = 10;
    public static final double MIN_FRACTION = 1.0 / MAX_DENOM;
    public static final double MAX_DENSITY = 200.0;

    private static final double[] FRACTION_LADDER_POSITIVE = {
            1.0 / 10.0, 1.0 / 9.0, 1.0 / 8.0, 1.0 / 7.0, 1.0 / 6.0,
            1.0 / 5.0, 1.0 / 4.0, 1.0 / 3.0, 1.0 / 2.0, 1.0
    };

    private static final double[] FRACTION_LADDER_ZERO = {
            0.0, 1.0 / 10.0, 1.0 / 9.0, 1.0 / 8.0, 1.0 / 7.0, 1.0 / 6.0,
            1.0 / 5.0, 1.0 / 4.0, 1.0 / 3.0, 1.0 / 2.0, 1.0
    };

    private DensityMath() {}

    public static double effective(CrowdData.Emitter emitter) {
        if (emitter == null) return 10.0;
        if (emitter.densityExact != null && Double.isFinite(emitter.densityExact)) {
            double v = emitter.densityExact;
            if (v > 0.0 && v < 0.999) {
                int denom = Compat1201.clamp((int) Math.round(1.0 / v), 2, MAX_DENOM);
                return 1.0 / denom;
            }
            if (v >= 0.999) {
                return Compat1201.clamp((int) Math.round(v), 1, 200);
            }
        }
        return Compat1201.clamp(emitter.density, 0, 200);
    }

    public static void set(CrowdData.Emitter emitter, double value) {
        if (emitter == null) return;
        if (!Double.isFinite(value) || value <= 0.001) {
            emitter.density = 0;
            emitter.densityExact = null;
            return;
        }
        if (value < 0.999) {
            int denom = Compat1201.clamp((int) Math.round(1.0 / value), 2, MAX_DENOM);
            emitter.densityExact = 1.0 / denom;
            emitter.density = 1;
            return;
        }
        emitter.density = Compat1201.clamp((int) Math.round(value), 1, 200);
        emitter.densityExact = null;
    }

    public static double normalize(double value, double min, double max) {
        if (!Double.isFinite(value)) return Math.max(min, 1.0);
        double lo = Math.max(0.0, min);
        double hi = Math.max(lo, Math.min(MAX_DENSITY, max));
        if (lo <= 0.0 && value < 0.05) return 0.0;
        double clamped = Math.max(lo, Math.min(hi, value));
        if (clamped <= 0.001) return 0.0;
        if (clamped < 0.999) {
            int denom = Compat1201.clamp((int) Math.round(1.0 / clamped), 2, MAX_DENOM);
            double snapped = 1.0 / denom;
            return Math.max(lo, Math.min(hi, snapped));
        }
        return Compat1201.clamp(Math.round(clamped), (int) Math.ceil(Math.max(1.0, lo)), (int) Math.floor(hi));
    }

    public static double step(double current, double dir, int mult, double min, double max) {
        double[] ladder = min <= 0.0 ? FRACTION_LADDER_ZERO : FRACTION_LADDER_POSITIVE;
        int sign = dir > 0 ? 1 : (dir < 0 ? -1 : 0);
        if (sign == 0) return normalize(current, min, max);
        double cur = normalize(current, min, max);
        if (cur < 0.999 || (cur <= 1.001 && sign < 0)) {
            int idx = nearestIndex(ladder, cur);
            int delta = sign * (mult > 1 ? 3 : 1);
            int nextIdx = idx + delta;
            if (nextIdx < 0) return ladder[0];
            if (nextIdx >= ladder.length) {
                int overflow = nextIdx - (ladder.length - 1);
                return normalize(1.0 + overflow * (mult > 1 ? 3.0 : 1.0), min, max);
            }
            return normalize(ladder[nextIdx], min, max);
        }
        double next = Math.round(cur) + sign * mult;
        if (next < 1.0) {
            if (mult <= 1) return normalize(0.5, min, max);
            return normalize(min <= 0.0 ? 0.0 : MIN_FRACTION, min, max);
        }
        return normalize(next, min, max);
    }

    private static int nearestIndex(double[] ladder, double value) {
        int best = 0;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int i = 0; i < ladder.length; i++) {
            double dist = Math.abs(ladder[i] - value);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    public static String format(double value) {
        if (!Double.isFinite(value) || value <= 0.001) return "0";
        if (value < 0.999) {
            int denom = Compat1201.clamp((int) Math.round(1.0 / value), 2, MAX_DENOM);
            return "1/" + denom;
        }
        return Long.toString(Math.round(value));
    }

    public static double parse(String raw, double min, double max) {
        if (raw == null) return Double.NaN;
        String cleaned = raw.trim().replace(',', '.').replace('／', '/');
        if (cleaned.isEmpty()) return Double.NaN;
        try {
            double parsed;
            int slash = cleaned.indexOf('/');
            if (slash >= 0) {
                if (cleaned.indexOf('/', slash + 1) >= 0) return Double.NaN;
                String left = cleaned.substring(0, slash).trim();
                String right = cleaned.substring(slash + 1).trim();
                if (left.isEmpty() || right.isEmpty()) return Double.NaN;
                double num = Double.parseDouble(left);
                double den = Double.parseDouble(right);
                if (!Double.isFinite(num) || !Double.isFinite(den) || den <= 0.0) return Double.NaN;
                parsed = num / den;
            } else {
                parsed = Double.parseDouble(cleaned);
            }
            if (!Double.isFinite(parsed) || parsed < 0.0) return Double.NaN;
            return normalize(parsed, min, max);
        } catch (NumberFormatException ignored) {
            return Double.NaN;
        }
    }

    public static boolean valid(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.densityExact == null) return true;
        double v = emitter.densityExact;
        return Double.isFinite(v) && v >= 0.09 && v <= MAX_DENSITY;
    }

    public static void applyDensity(CrowdData.Emitter emitter) {
        if (emitter == null) return;
        if (SoundDeviceData.isSoundDevice(emitter)) {
            SoundDeviceData.refresh(emitter);
            return;
        }
        if (DiffuserData.isDiffuser(emitter)) {
            DiffuserData.refresh(emitter);
            return;
        }
        double exactChunks;
        double integerUnits;
        if (emitter.isLine()) {
            double len = 0.0;
            List<double[]> pts = NodeGeometry.path(emitter);
            if (pts != null) {
                for (int i = 1; i < pts.size(); i++) {
                    double[] p0 = pts.get(i - 1);
                    double[] p1 = pts.get(i);
                    double dx = p0[0] - p1[0];
                    double dy = p0[1] - p1[1];
                    double dz = p0[2] - p1[2];
                    len += Math.sqrt(dx * dx + dy * dy + dz * dz);
                }
            }
            exactChunks = len / 16.0;
            integerUnits = Math.max(1L, Math.round(len / 16.0));
        } else if (CrowdBounds.polygon(emitter)) {
            double area = CrowdBounds.area(NodeGeometry.polygon(emitter));
            exactChunks = area / 256.0;
            integerUnits = Math.max(1.0, Math.ceil(exactChunks));
        } else {
            double dx = Math.abs(emitter.b[0] - emitter.a[0]);
            double dz = Math.abs(emitter.b[2] - emitter.a[2]);
            exactChunks = (dx * dz) / 256.0;
            integerUnits = Math.max(1.0, Math.ceil(dx / 16.0)) * Math.max(1.0, Math.ceil(dz / 16.0));
        }

        double d = effective(emitter);
        if (d <= 0.001) {
            emitter.density = 0;
            emitter.densityExact = null;
            emitter.count = 0;
            return;
        }
        if (d < 0.999) {
            int denom = Compat1201.clamp((int) Math.round(1.0 / d), 2, MAX_DENOM);
            double frac = 1.0 / denom;
            emitter.densityExact = frac;
            emitter.density = 1;
            int computed = (int) Math.round(Math.max(0.0, exactChunks) * frac);
            emitter.count = Compat1201.clamp(Math.max(1, computed), 0, 20_000);
            return;
        }
        emitter.densityExact = null;
        emitter.density = Compat1201.clamp((int) Math.round(d), 1, 200);
        emitter.count = (int) Math.max(0.0, Math.min(20_000.0, emitter.density * integerUnits));
    }
}
