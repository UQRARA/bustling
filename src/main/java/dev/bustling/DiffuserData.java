package dev.bustling;

import java.util.ArrayList;
import java.util.Objects;

public final class DiffuserData {
    public static final double RESET_STEP = 1;
    public static final double RESET_RADIUS = 8;
    public static final int RESET_DENSITY = 20;
    public static final int RESET_LIMIT = 256;
    public static final double RESET_DECAY = 1;
    public static final int MAX_TOTAL = 20_000;
    public static final int MIN_RADIUS = 2;
    public static final int MAX_RADIUS = 124;
    private static final String TYPE = "diffuser";

    private DiffuserData() {}

    public static boolean isDiffuser(CrowdData.Emitter emitter) {
        return emitter != null && TYPE.equals(emitter.type);
    }

    public static String key(String dimension, int x, int y, int z) {
        return "diffuser:" + dimension + "/" + x + "/" + y + "/" + z;
    }

    public static CrowdData.Emitter create(String dimension, int x, int y, int z) {
        var emitter = new CrowdData.Emitter(key(dimension, x, y, z), TYPE);
        emitter.dim = dimension;
        emitter.a = new double[]{x + .5, y + 1, z + .5};
        reset(emitter);
        return emitter;
    }

    public static void reset(CrowdData.Emitter emitter) {
        emitter.diffuserRadius = RESET_RADIUS;
        emitter.diffuserLimit = RESET_LIMIT;
        emitter.diffuserDecay = RESET_DECAY;
        emitter.density = RESET_DENSITY;
        emitter.densityExact = null;
        emitter.redstoneTiered = null;
        emitter.stepHeight = RESET_STEP;
        refresh(emitter);
    }

    public static double clamp(double value, double min, double max, double fallback) {
        return Double.isFinite(value) ? Compat1201.clamp(value, min, max) : fallback;
    }

    public static double climb(CrowdData.Emitter emitter) {
        return emitter == null ? RESET_STEP : clamp(emitter.stepHeight, 0, 2, RESET_STEP);
    }

    /** Maps redstone signal strength 0..15 to discrete population percentage tiers. */
    public static int signalPercent(int power) {
        int p = Compat1201.clamp(power, 0, 15);
        if (p <= 0) return 0;
        if (p <= 2) return 10;
        if (p <= 4) return 25;
        if (p <= 7) return 50;
        if (p <= 10) return 70;
        if (p <= 13) return 90;
        return 100;
    }

    /** Returns the active diffuser population; when redstone-controlled, defaults to 0 without power and auto-scales by signal strength 1..15. */
    public static int effectiveCount(CrowdData.Emitter emitter) {
        if (emitter == null) return 0;
        int base = Math.max(0, emitter.count);
        if (base <= 0) return 0;
        if (Boolean.TRUE.equals(emitter.redstoneControlled)) {
            if (!emitter.enabled || emitter.redstonePower <= 0) return 0;
            int pct = signalPercent(emitter.redstonePower);
            if (pct <= 0) return 0;
            return Math.max(1, (int) Math.round(base * (pct / 100.0)));
        }
        return emitter.enabled ? base : 0;
    }

    public static void refresh(CrowdData.Emitter emitter) {
        double radius = clamp(emitter.diffuserRadius, MIN_RADIUS, MAX_RADIUS, RESET_RADIUS);
        emitter.diffuserRadius = radius;
        emitter.diffuserDecay = clamp(emitter.diffuserDecay, 0, 4, RESET_DECAY);
        emitter.stepHeight = climb(emitter);
        emitter.diffuserLimit = Compat1201.clamp(emitter.diffuserLimit, 0, MAX_TOTAL);
        double d = DensityMath.effective(emitter);
        DensityMath.set(emitter, d);
        if (d <= 0.001 || emitter.diffuserLimit <= 0) {
            emitter.count = 0;
        } else {
            int raw = (int) Math.round(Math.PI * radius * radius * d / 256.0);
            emitter.count = Math.min(emitter.diffuserLimit, d < 0.999 ? Math.max(1, raw) : raw);
        }
        emitter.b = emitter.a.clone();
    }

    public static boolean valid(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.dim == null || emitter.a == null || emitter.a.length != 3) return false;
        double x = emitter.a[0], y = emitter.a[1], z = emitter.a[2];
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && x == Math.floor(x) + .5 && y == Math.floor(y) && z == Math.floor(z) + .5
                && key(emitter.dim, (int) Math.floor(x), (int) y - 1, (int) Math.floor(z)).equals(emitter.id);
    }

    public static double sampleRadius(double sample, double decay) {
        if (decay <= 0) return Math.sqrt(sample);
        double low = 0, high = 1;
        for (int iteration = 0; iteration < 15; iteration++) {
            double mid = (low + high) * .5;
            double cumulative = 1 - Math.pow(1 - mid, decay + 1) * (1 + (decay + 1) * mid);
            if (cumulative < sample) low = mid;
            else high = mid;
        }
        return (low + high) * .5;
    }

    public static void applyEdit(CrowdData.Emitter target, CrowdData.Emitter source) {
        target.diffuserRadius = source.diffuserRadius;
        target.diffuserLimit = source.diffuserLimit;
        target.diffuserDecay = source.diffuserDecay;
        target.stepHeight = source.stepHeight;
        target.density = source.density;
        target.densityExact = source.densityExact;
        target.redstoneTiered = source.redstoneTiered;
        target.appearance = "entity".equals(source.appearance) || "skin".equals(source.appearance) ? "entity" : "white";
        target.mobs = source.mobs == null ? new ArrayList<>() : new ArrayList<>(source.mobs);
        target.mobs.removeIf(Objects::isNull);
        target.groundBlocks = source.groundBlocks;
        target.groundMode = source.groundMode == 1 ? 1 : 0;
        refresh(target);
    }
}
