package dev.bustling;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;

/** Shared Java 17 & Minecraft 1.20.1 server-safe compatibility helpers for Forge and Fabric ports. */
public final class Compat1201 {
    private Compat1201() {}

    // --- Java 21 Math.clamp backports ---
    public static int clamp(long value, int min, int max) {
        if (min > max) throw new IllegalArgumentException(min + " > " + max);
        return (int) Math.min(max, Math.max(value, min));
    }

    public static long clamp(long value, long min, long max) {
        if (min > max) throw new IllegalArgumentException(min + " > " + max);
        return Math.min(max, Math.max(value, min));
    }

    public static float clamp(float value, float min, float max) {
        if (min > max) throw new IllegalArgumentException(min + " > " + max);
        return Math.min(max, Math.max(value, min));
    }

    public static double clamp(double value, double min, double max) {
        if (min > max) throw new IllegalArgumentException(min + " > " + max);
        return Math.min(max, Math.max(value, min));
    }

    // --- Java 21 SequencedCollection / SequencedMap backports ---
    public static <T> T first(List<T> list) {
        return list.get(0);
    }

    public static <T> T first(Deque<T> deque) {
        return deque.getFirst();
    }

    public static <T> T first(Collection<T> col) {
        return col.iterator().next();
    }

    public static <T> T last(List<T> list) {
        return list.get(list.size() - 1);
    }

    public static <T> T last(Deque<T> deque) {
        return deque.getLast();
    }

    public static <T> T removeFirst(List<T> list) {
        return list.remove(0);
    }

    public static <T> T removeFirst(Deque<T> deque) {
        return deque.removeFirst();
    }

    public static <T> T removeFirst(Collection<T> col) {
        Iterator<T> it = col.iterator();
        T val = it.next();
        it.remove();
        return val;
    }

    public static <T> T removeLast(List<T> list) {
        return list.remove(list.size() - 1);
    }

    public static <T> T removeLast(Deque<T> deque) {
        return deque.removeLast();
    }

    public static <T> List<T> reversed(List<T> list) {
        ArrayList<T> copy = new ArrayList<>(list);
        Collections.reverse(copy);
        return copy;
    }

    public static <K, V> Map.Entry<K, V> pollFirstEntry(LinkedHashMap<K, V> map) {
        if (map == null || map.isEmpty()) return null;
        Iterator<Map.Entry<K, V>> it = map.entrySet().iterator();
        Map.Entry<K, V> entry = it.next();
        Map.Entry<K, V> copy = Map.entry(entry.getKey(), entry.getValue());
        it.remove();
        return copy;
    }

    // --- MC 1.21 ResourceLocation factory backports ---
    public static ResourceLocation rl(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    public static ResourceLocation mcRl(String path) {
        return new ResourceLocation("minecraft", path);
    }

    public static ResourceLocation parseRl(String raw) {
        return new ResourceLocation(raw);
    }

    public static ResourceLocation tryParseRl(String raw) {
        return ResourceLocation.tryParse(raw);
    }

    // --- MC 1.20.1 ItemStack NBT helper ---
    public static CompoundTag getTag(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : stack.getTag();
    }

    public static CompoundTag getOrCreateTag(ItemStack stack) {
        return stack.getOrCreateTag();
    }

    public static void setTag(ItemStack stack, CompoundTag tag) {
        stack.setTag(tag);
    }

    // --- MC 1.20.1 Explosion radius accessor ---
    public static float explosionRadius(Explosion explosion) {
        return explosion == null ? 0.0F : ((dev.bustling.mixin.ExplosionAccessor) explosion).bustling$radius();
    }
}
