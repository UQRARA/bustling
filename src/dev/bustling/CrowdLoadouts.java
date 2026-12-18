package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Six independent, bounded distributions. Profiles contain registry IDs and integer percentages. */
final class CrowdLoadouts {
    static final int CANDIDATES = 5;
    static final String EMPTY = "minecraft:air";
    private static final Set<String> ATTACHMENT_SLOTS = Set.of("SCOPE", "MUZZLE", "STOCK", "GRIP", "LASER", "EXTENDED_MAG");
    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    enum Slot { MAINHAND, OFFHAND, HEAD, CHEST, LEGS, FEET }

    record Attachment(String id, String skin) {
        boolean valid() { return validItemId(id) && (skin == null || validItemId(skin)); }
    }

    record Gun(String id, String display, Map<String, Attachment> attachments) {
        boolean valid() {
            return validItemId(id) && (display == null || validItemId(display))
                    && (attachments == null || attachments.size() <= ATTACHMENT_SLOTS.size()
                    && attachments.entrySet().stream().allMatch(entry -> ATTACHMENT_SLOTS.contains(entry.getKey())
                    && entry.getValue() != null && entry.getValue().valid()));
        }
    }

    record Choice(String item, int percent, Gun gun) {
        Choice(String item, int percent) { this(item, percent, null); }
        Choice withPercent(int value) { return new Choice(item, value, gun); }
        boolean empty() { return EMPTY.equals(item); }
    }
    private static final Choice DEFAULT_EMPTY = new Choice(EMPTY, 100 / CANDIDATES);
    private static final Choice LEGACY_EMPTY = new Choice(EMPTY, 0);

    record Profile(List<List<Choice>> rows) {}

    private CrowdLoadouts() {}

    static boolean valid(Profile profile) {
        if (profile == null) return true;
        if (profile.rows == null || profile.rows.size() != Slot.values().length) return false;
        for (var row : profile.rows) {
            if (row == null || !row.isEmpty() && row.size() != CANDIDATES) return false;
            if (row.isEmpty()) continue;
            var ids = new HashSet<Choice>();
            int total = 0;
            for (var choice : row) {
                if (choice == null) continue;
                if (!validItemId(choice.item) || choice.gun != null && (choice.empty() || !choice.gun.valid())
                        || !choice.empty() && !ids.add(choice.withPercent(0))
                        || choice.percent < 0 || choice.percent > 100) return false;
                total += choice.percent;
            }
            if (total != 100) return false;
        }
        return true;
    }

    static boolean validItemId(String id) {
        return id != null && id.length() <= 160 && ITEM_ID.matcher(id).matches();
    }

    static List<Choice> row(Profile profile, Slot slot) {
        return profile == null ? List.of() : profile.rows.get(slot.ordinal());
    }

    static Choice cell(List<Choice> row, int index) {
        if (row.isEmpty()) return DEFAULT_EMPTY;
        var choice = row.get(index);
        return choice == null ? LEGACY_EMPTY : choice;
    }

    private static List<Choice> editable(List<Choice> row) {
        var options = new ArrayList<Choice>(CANDIDATES);
        for (int i = 0; i < CANDIDATES; i++) options.add(cell(row, i));
        return options;
    }

    static Profile withRow(Profile profile, Slot slot, List<Choice> row) {
        var rows = new ArrayList<>(profile == null
                ? Collections.nCopies(Slot.values().length, List.<Choice>of()) : profile.rows);
        rows.set(slot.ordinal(), row);
        return rows.stream().allMatch(List::isEmpty) ? null : new Profile(List.copyOf(rows));
    }

    static List<Choice> setItem(List<Choice> row, int index, String id) { return setItem(row, index, id, null); }

    static List<Choice> setItem(List<Choice> row, int index, String id, Gun gun) {
        var current = cell(row, index);
        var next = new Choice(id == null ? EMPTY : id, current.percent, gun);
        if (!row.isEmpty() && current.equals(next)) return row;

        var options = editable(row);
        if (!next.empty()) {
            for (int i = 0; i < options.size(); i++) {
                var other = options.get(i);
                if (!other.item.equals(id) || !Objects.equals(other.gun, gun)) continue;
                Collections.swap(options, i, index);
                return List.copyOf(options);
            }
        }
        options.set(index, next);
        // Previously unused cells had no weight. Give a newly added item an initial chance.
        if (!next.empty() && !row.isEmpty() && row.get(index) == null) return distribute(options, index, DEFAULT_EMPTY.percent);
        return List.copyOf(options);
    }

    static List<Choice> setPercent(List<Choice> row, int index, int value) {
        int percent = Math.clamp(value, 0, 100);
        if (!row.isEmpty() && cell(row, index).percent == percent) return row;
        return distribute(editable(row), index, percent);
    }

    private static List<Choice> distribute(List<Choice> options, int fixed, int percent) {
        int total = 100 - options.get(fixed).percent;
        int budget = 100 - percent;
        int denominator = total == 0 ? CANDIDATES - 1 : total;
        int[] allocations = new int[CANDIDATES], remainders = new int[CANDIDATES];
        Arrays.fill(remainders, -1);
        int remaining = budget;
        for (int i = 0; i < CANDIDATES; i++) {
            if (i == fixed) continue;
            int numerator = budget * (total == 0 ? 1 : options.get(i).percent);
            allocations[i] = numerator / denominator;
            remainders[i] = numerator % denominator;
            remaining -= allocations[i];
        }
        while (remaining-- > 0) {
            int largest = 0;
            for (int i = 1; i < remainders.length; i++) if (remainders[i] > remainders[largest]) largest = i;
            allocations[largest]++;
            remainders[largest] = -1;
        }
        var result = new ArrayList<Choice>(CANDIDATES);
        for (int i = 0; i < CANDIDATES; i++) {
            result.add(options.get(i).withPercent(i == fixed ? percent : allocations[i]));
        }
        return List.copyOf(result);
    }

    /** Returns the deterministic single item equipped in a slot for a squad unit, or null if empty. */
    static Choice singleChoice(Profile profile, Slot slot) {
        if (profile == null || slot == null) return null;
        List<Choice> r = row(profile, slot);
        if (r.isEmpty()) return null;
        Choice best = null;
        for (Choice c : r) {
            if (c == null || c.empty() || c.percent() <= 0) continue;
            if (best == null || c.percent() > best.percent()) best = c;
        }
        return best;
    }

    /** Sets a deterministic 100% single item (or clears the slot when id is null/air) without percentage pools. */
    static Profile withSingleItem(Profile profile, Slot slot, String id, Gun gun) {
        if (slot == null) return profile;
        if (id == null || id.isBlank() || EMPTY.equals(id)) {
            return withRow(profile, slot, List.of());
        }
        List<Choice> options = new ArrayList<>(CANDIDATES);
        options.add(new Choice(id, 100, gun));
        for (int i = 1; i < CANDIDATES; i++) options.add(LEGACY_EMPTY);
        return withRow(profile, slot, List.copyOf(options));
    }

    static boolean hasAnyItem(Profile profile) {
        if (profile == null || profile.rows == null) return false;
        for (var r : profile.rows) {
            if (r == null) continue;
            for (var c : r) {
                if (c != null && !c.empty() && c.percent() > 0) return true;
            }
        }
        return false;
    }

    static boolean hasRangedMainhand(Profile profile) {
        if (profile == null) return false;
        for (var c : row(profile, Slot.MAINHAND)) {
            if (c == null || c.empty() || c.percent() <= 0) continue;
            String id = c.item();
            if (c.gun() != null || id.startsWith("tacz:")
                    || "minecraft:bow".equals(id) || "minecraft:crossbow".equals(id) || "minecraft:trident".equals(id)) {
                return true;
            }
        }
        return false;
    }

    static Choice pick(List<Choice> row, String layout, int member, Slot slot) {
        if (row.isEmpty()) return null;
        long seed = layout.hashCode() * 31L + member * 0x9e3779b97f4a7c15L + slot.ordinal() * 0x632be59bd9b4e019L;
        seed = (seed ^ seed >>> 30) * 0xbf58476d1ce4e5b9L;
        seed = (seed ^ seed >>> 27) * 0x94d049bb133111ebL;
        int balance = (int)Long.remainderUnsigned(seed ^ seed >>> 31, 100);
        for (var choice : row) {
            if (choice == null) continue;
            balance -= choice.percent;
            if (balance < 0) return choice;
        }
        return null;
    }
}
