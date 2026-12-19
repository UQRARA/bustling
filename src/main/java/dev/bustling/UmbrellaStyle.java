package dev.bustling;

import java.util.EnumSet;
import java.util.Locale;
import java.util.stream.Collectors;

/** The standard canopy has its own palette. Each walker keeps a stable choice. */
final class UmbrellaStyle {
    enum Color {
        SAGE(0x789781), NAVY(0x526b84), OCHRE(0xc09b60),
        CLAY(0xb67161), PLUM(0x90748b), CREAM(0xd4cbb4);
        final int rgb;
        Color(int rgb) { this.rgb = rgb; }
        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    static final int DEFAULT_PERCENT = 60;
    static final EnumSet<Color> colors = EnumSet.allOf(Color.class);
    static int percent = DEFAULT_PERCENT;
    static void load(int chance, String palette) {
        percent = ForgeJdk.clamp(chance, 0, 100);
        colors.clear();
        if (palette == null) colors.addAll(EnumSet.allOf(Color.class));
        else for (String key : palette.split(",")) {
            for (Color c : Color.values()) if (c.key().equals(key.trim())) colors.add(c);
        }
    }
    static String palette() { return colors.stream().map(Color::key).collect(Collectors.joining(",")); }

    static long seed(String layout, int actor) {
        long n = ((long)layout.hashCode() << 32) ^ Integer.toUnsignedLong(actor);
        n = (n ^ (n >>> 30)) * 0xbf58476d1ce4e5b9L;
        n = (n ^ (n >>> 27)) * 0x94d049bb133111ebL;
        return n ^ (n >>> 31);
    }
    static boolean selected(long seed) { return (seed >>> 1) % 100 < percent && !colors.isEmpty(); }
    static int delay(long seed) { return 4 + (int)((seed >>> 32) % 49); }
    static Color color(long seed) {
        int index = (int)((seed >>> 16) % colors.size());
        for (Color color : colors) if (index-- == 0) return color;
        throw new IllegalStateException("Empty umbrella palette");
    }

    // Lift the folded umbrella first. Closing folds the fabric before the wrist descends.
    private static float ease(float value) {
        float v = ForgeJdk.clamp(value, 0, 1);
        return v * v * (3 - 2 * v);
    }
    static float arm(float progress) { return ease(progress / .58f); }
    static float canopy(float progress) { return ease((progress - .36f) / .64f); }

    /** A reversal starts at the current openness, even midway through opening. Time is in game ticks. */
    static final class Motion {
        private boolean raised;
        private double start;
        private float from;
        void target(boolean next, double time, int delay) {
            if (raised == next) return;
            from = linear(time);
            raised = next;
            start = time + (raised ? delay : 0);
        }
        private float linear(double time) {
            float step = (float)(Math.max(0, time - start) / 16);
            return ForgeJdk.clamp(from + (raised ? step : -step), 0, 1);
        }
        float blend(double time) {
            float v = linear(time);
            return v * v * (3 - 2 * v);
        }
    }
}
