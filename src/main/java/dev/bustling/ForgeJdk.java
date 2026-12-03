package dev.bustling;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ForgeJdk {
    private ForgeJdk() {}

    public static int clamp(long value, int min, int max) { return (int) Math.max(min, Math.min(value, max)); }
    public static long clamp(long value, long min, long max) { return Math.max(min, Math.min(value, max)); }
    public static float clamp(float value, float min, float max) { return Math.max(min, Math.min(value, max)); }
    public static double clamp(double value, double min, double max) { return Math.max(min, Math.min(value, max)); }

    static <T> T last(List<T> values) { return values.get(values.size() - 1); }

    static <T> List<T> reversed(List<T> values) {
        var copy = new ArrayList<>(values);
        Collections.reverse(copy);
        return copy;
    }
}
