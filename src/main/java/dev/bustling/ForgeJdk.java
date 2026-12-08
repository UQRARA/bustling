package dev.bustling;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

public final class ForgeJdk {
    private ForgeJdk() {}

    public static int clamp(long value, int min, int max) { return (int) Math.max(min, Math.min(value, max)); }
    public static long clamp(long value, long min, long max) { return Math.max(min, Math.min(value, max)); }
    public static float clamp(float value, float min, float max) { return Math.max(min, Math.min(value, max)); }
    public static double clamp(double value, double min, double max) { return Math.max(min, Math.min(value, max)); }

    public static <T> T first(List<T> values) { return values.get(0); }
    public static <T> T first(Deque<T> values) { return values.getFirst(); }

    public static <T> T last(List<T> values) { return values.get(values.size() - 1); }
    public static <T> T last(Deque<T> values) { return values.getLast(); }

    public static <T> List<T> reversed(List<T> values) {
        var copy = new ArrayList<>(values);
        Collections.reverse(copy);
        return copy;
    }
}
