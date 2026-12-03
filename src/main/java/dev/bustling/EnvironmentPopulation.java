package dev.bustling;

/** Local population curve with a damped transition when conditions change abruptly. */
final class EnvironmentPopulation {
    enum Condition {
        DAWN(70), DAY(100), DUSK(70), NIGHT(40), CLEAR(100), RAIN(70), SNOW(50);
        final int defaultPercent;
        Condition(int defaultPercent) { this.defaultPercent = defaultPercent; }
        String key() { return name().toLowerCase(java.util.Locale.ROOT); }
    }
    private static final double RETENTION_PER_TICK = 0.92;
    private double first = 1.0;
    private double ratio = 1.0;

    static double daylight(long dayTime) {
        return daylight(dayTime, .7, 1, .7, .4);
    }

    static double daylight(long dayTime, double dawn, double day, double dusk, double night) {
        long time = Math.floorMod(dayTime, 24_000);
        if (time < 2_000) return transition(night, dawn, day, (time + 2_000) / 4_000.0);
        if (time < 12_000) return day;
        if (time < 16_000) return transition(day, dusk, night, (time - 12_000) / 4_000.0);
        if (time < 22_000) return night;
        return transition(night, dawn, day, (time - 22_000) / 4_000.0);
    }

    private static double transition(double from, double midpoint, double to, double amount) {
        double t = ease(amount);
        return t < .5 ? from + (midpoint - from) * t * 2 : midpoint + (to - midpoint) * (t * 2 - 1);
    }

    static double precipitation(double strength, double wetRatio) {
        return precipitation(strength, 1, wetRatio);
    }

    static double precipitation(double strength, double clear, double wet) {
        return clear + (wet - clear) * ease(strength);
    }

    private static double ease(double progress) {
        double t = ForgeJdk.clamp(progress, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    void reset(double target) {
        first = ratio = target;
    }

    void advance(double target, long ticks) {
        double retention = Math.pow(RETENTION_PER_TICK, ticks);
        // Two successive filters ease into and out of sudden time, weather, or setting changes.
        double firstOffset = first - target;
        first = target + retention * firstOffset;
        ratio = target + retention * (ratio - target + ticks * (1.0 - RETENTION_PER_TICK) * firstOffset);
        if (Math.abs(ratio - target) < 0.0001 && Math.abs(first - target) < 0.0001) reset(target);
    }

    double ratio() {
        return ratio;
    }
}
