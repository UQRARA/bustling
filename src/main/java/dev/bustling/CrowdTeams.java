package dev.bustling;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Groups bind movement to the object entries edited on a layout. */
final class CrowdTeams {
    static final int MAX_GROUPS = 16;
    static final int MAX_MEMBERS = 16;
    static final int MAX_COPIES = 32;
    static final int DEFAULT_TEAM_SIZE = 6;
    static final int WEDGE_SIZE = 5;
    static final int MAX_ID_LENGTH = 32;
    private static final int MAX_OBJECTS = 512;
    static final ObjectKey STEVE = new ObjectKey("bustling:steve", "");
    static final ObjectKey ALEX = new ObjectKey("bustling:alex", "");

    enum Mode { WANDER, COLUMN, DOUBLE_COLUMN, WEDGE, DIAMOND }
    record ObjectKey(String id, String variant, String entryId) {
        ObjectKey(String id, String variant) { this(id, variant, null); }
        static ObjectKey of(CrowdData.Emitter.MobWeight object) {
            if (object.nbt == null || object.nbt.isEmpty()) return new ObjectKey(object.id, "", object.entryId);
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(object.nbt.getBytes(StandardCharsets.UTF_8));
                return new ObjectKey(object.id, HexFormat.of().formatHex(digest), object.entryId);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        boolean valid() {
            return id != null && !id.isBlank() && id.length() <= 240 && variant != null && ObjectEntries.validId(entryId)
                    && (variant.isEmpty() || variant.length() == 64 && variant.chars().allMatch(c -> Character.digit(c, 16) >= 0));
        }
    }
    record Team(Mode mode, int members, List<ObjectKey> objects, int number, String id,
                Integer copies, Integer size, List<Double> shares, CrowdLoadouts.Profile equipment) {
        Team(Mode mode, int members, List<ObjectKey> objects, int number, String id, Integer copies, Integer size,
             List<Double> shares) { this(mode, members, objects, number, id, copies, size, shares, null); }
        Team(Mode mode, int members) { this(mode, members, null, 0, null, null, null, null); }
        Team(Mode mode, List<ObjectKey> objects) { this(mode, 0, List.copyOf(objects), 0, null, null, null, null); }
        boolean byObject() { return objects != null; }
        int copiesCount() { return copies == null ? 1 : copies; }
        int sizePerCopy() { return mode == Mode.WEDGE ? WEDGE_SIZE : size == null ? DEFAULT_TEAM_SIZE : size; }
        double share(int index, double legacy) { return shares == null ? legacy : shares.get(index); }
        Team withMode(Mode next) { return new Team(next, members, objects, number, id, copies, size, shares, equipment); }
        Team withId(String next) { return new Team(mode, members, objects, number, next, copies, size, shares, equipment); }
        Team withObjects(List<ObjectKey> next) {
            return new Team(mode, members, List.copyOf(next), number, id, copies, size,
                    shares == null ? null : next.stream().map(key -> shares.get(objects.indexOf(key))).toList(), equipment);
        }
        Team withPopulation(int groups, Integer people) { return new Team(mode, members, objects, number, id, groups, people, shares, equipment); }
        Team withShares(List<Double> next) { return new Team(mode, members, objects, number, id, copies, size, List.copyOf(next), equipment); }
        Team withEquipment(CrowdLoadouts.Profile next) {
            return new Team(mode, members, objects, number, id, copies, size, shares, next);
        }
        Team movement() { return byObject() ? new Team(mode, 0, objects, 0, null, copies, size, null) : this; }
    }
    record Slot(double across, double ahead) {}
    record Extent(double across, double ahead, double rotation) {}
    record Pattern(List<Slot> slots, Extent extent, boolean reversible) {}
    private static final Pattern[][] PATTERNS = patterns();

    private CrowdTeams() {}

    static List<Team> of(CrowdData.Emitter row) { return row.teams == null ? List.of() : row.teams; }

    static boolean valid(CrowdData.Emitter row) { return valid(of(row)); }

    static boolean valid(List<Team> teams) {
        if (teams.size() > MAX_GROUPS) return false;
        Set<ObjectKey> seen = new HashSet<>();
        Set<Integer> numbers = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (var team : teams) {
            if (team == null || team.mode == null || !CrowdLoadouts.valid(team.equipment)) return false;
            if (!team.byObject()) {
                if (team.members < 1 || team.members > MAX_MEMBERS || team.number != 0 || team.id != null
                        || team.copies != null || team.size != null || team.shares != null || team.equipment != null) return false;
                continue;
            }
            if (team.number < 0 || team.number > 9999 || team.number > 0 && !numbers.add(team.number)) return false;
            if (team.id != null && (team.id.isBlank() || !team.id.equals(team.id.strip()) || team.id.length() > MAX_ID_LENGTH
                    || team.id.chars().anyMatch(Character::isISOControl) || !ids.add(team.id.toLowerCase(Locale.ROOT)))) return false;
            if (team.members != 0 || team.objects.isEmpty() || team.objects.size() > MAX_OBJECTS) return false;
            if (team.copiesCount() < 1 || team.copiesCount() > MAX_COPIES || team.size != null && (team.size < 1 || team.size > MAX_MEMBERS)
                    || team.shares != null && (team.shares.size() != team.objects.size() || team.shares.stream().anyMatch(
                        weight -> weight == null || !Double.isFinite(weight) || weight < 0 || weight > 1))) return false;
            for (var object : team.objects) {
                if (object == null || !object.valid() || !seen.add(object) || seen.size() > MAX_OBJECTS) return false;
            }
        }
        for (var team : teams) if (team.byObject() && team.id != null) {
            for (var other : teams) if (other.byObject() && other != team && other.id == null
                    && defaultLabel(team.id, numberOf(teams, other))) return false;
        }
        return true;
    }

    static int numberOf(List<Team> teams, Team target) {
        if (target.number > 0) return target.number;
        int number = 0;
        for (var team : teams) if (team.byObject() && team.number == 0) {
            do { number++; } while (hasNumber(teams, number));
            if (team == target || team.equals(target)) return number;
        }
        return 1;
    }

    private static boolean hasNumber(List<Team> teams, int number) {
        for (var team : teams) if (team.number == number) return true;
        return false;
    }

    private static boolean defaultLabel(String id, int number) {
        String label = id.replace(" ", "");
        return label.equals("组" + number) || label.equalsIgnoreCase("group" + number);
    }

    static List<Team> detach(List<Team> teams, Set<ObjectKey> selection) {
        List<Team> result = new ArrayList<>(teams.size());
        for (var team : teams) {
            if (!team.byObject() || team.objects.stream().noneMatch(selection::contains)) {
                result.add(team);
                continue;
            }
            var remaining = team.objects.stream().filter(object -> !selection.contains(object)).toList();
            if (!remaining.isEmpty()) result.add(team.withObjects(remaining));
        }
        return List.copyOf(result);
    }

    static List<Team> create(List<Team> teams, Set<ObjectKey> selection) {
        if (selection.isEmpty() || selection.size() > MAX_OBJECTS || selection.stream().anyMatch(key -> !key.valid())) return teams;
        var next = new ArrayList<Team>(detach(teams, selection));
        if (next.size() >= MAX_GROUPS) return teams;
        int number = 1;
        while (usesNumber(next, number)) number++;
        next.add(new Team(Mode.WANDER, 0, List.copyOf(selection), number, null, null, null, null));
        return valid(next) ? List.copyOf(next) : teams;
    }

    private static boolean usesNumber(List<Team> teams, int number) {
        for (var team : teams) if (team.byObject() && (numberOf(teams, team) == number
                || team.id != null && defaultLabel(team.id, number))) return true;
        return false;
    }

    static void removeObjectType(CrowdData.Emitter row, String id) {
        var groups = of(row);
        if (groups.isEmpty()) return;
        Set<ObjectKey> removed = new HashSet<>();
        for (var group : groups) if (group.byObject()) {
            for (var object : group.objects) if (object.id.equals(id)) removed.add(object);
        }
        if (removed.isEmpty()) return;
        var next = detach(groups, removed);
        row.teams = next.isEmpty() ? null : next;
    }

    static Pattern pattern(Mode mode, int members) { return PATTERNS[mode.ordinal()][members]; }

    static List<Slot> slots(Mode mode, int members) { return pattern(mode, members).slots; }

    static List<Slot> leaderSlots(Pattern pattern) {
        if (pattern.slots.isEmpty()) return List.of();
        var leader = pattern.slots.get(0);
        return pattern.slots.stream()
                .map(slot -> new Slot(slot.across - leader.across, slot.ahead - leader.ahead))
                .toList();
    }


    static Pattern fittedPattern(Mode mode, int members, double lateralSlots) {
        var normal = pattern(mode, members);
        if (normal.extent.across <= lateralSlots) return normal;
        int columns = (int)Math.floor(lateralSlots * 2) + 1;
        if (columns < 2) return pattern(Mode.COLUMN, members);
        var rows = new ArrayList<Integer>();
        if (mode == Mode.WEDGE) {
            for (int width = 1; members > 0; width++) {
                int used = Math.min(members, Math.min(width, columns));
                rows.add(used);
                members -= used;
            }
        } else if (mode == Mode.DIAMOND) {
            var outer = new ArrayList<Integer>();
            for (int width = 1; width < columns && members >= 2 * width + 1; width++) {
                outer.add(width);
                members -= 2 * width;
            }
            rows.addAll(outer);
            int middle = (members + columns - 1) / columns;
            for (int i = 0; i < middle; i++) rows.add(members / middle + (i < members % middle ? 1 : 0));
            for (int i = outer.size() - 1; i >= 0; i--) rows.add(outer.get(i));
        } else return pattern(Mode.COLUMN, members);
        var slots = fromRows(rows);
        return new Pattern(slots, extent(slots), reversible(slots));
    }

    private static Pattern[][] patterns() {
        var modes = Mode.values();
        var result = new Pattern[modes.length][MAX_MEMBERS + 1];
        for (var mode : modes) for (int members = 1; members <= MAX_MEMBERS; members++) {
            var slots = makeSlots(mode, members);
            result[mode.ordinal()][members] = new Pattern(slots, extent(slots), reversible(slots));
        }
        return result;
    }

    private static List<Slot> makeSlots(Mode mode, int members) {
        if (mode == Mode.WEDGE && members == WEDGE_SIZE) {
            return List.of(new Slot(0, 1), new Slot(-.5, 0), new Slot(.5, 0), new Slot(-1, -1), new Slot(1, -1));
        }
        List<Integer> rows = new ArrayList<>();
        int remaining = members;
        switch (mode) {
            case WANDER -> { return List.of(); }
            case COLUMN, DOUBLE_COLUMN -> {
                int columns = mode == Mode.COLUMN ? 1 : 2;
                while (remaining > 0) {
                    int width = Math.min(columns, remaining);
                    rows.add(width);
                    remaining -= width;
                }
            }
            case WEDGE -> {
                for (int width = 1; remaining > 0; width++) {
                    int used = Math.min(width, remaining);
                    if (remaining - used < used) used = remaining;
                    rows.add(used);
                    remaining -= used;
                }
            }
            case DIAMOND -> {
                if (members == 6) rows.addAll(List.of(1, 2, 2, 1));
                else if (members == 8) rows.addAll(List.of(1, 2, 2, 2, 1));
                else {
                int peak = (int)Math.sqrt(members);
                for (int width = 1; width < peak; width++) rows.add(width);
                int extra = members - peak * peak;
                int center = Math.min(extra, 2 - (extra & 1));
                rows.add(peak + center);
                for (int width = peak - 1; width > 0; width--) rows.add(width);
                for (int pair = 1; pair <= (extra - center) / 2; pair++) {
                    rows.set(peak - 1 - pair, rows.get(peak - 1 - pair) + 1);
                    rows.set(peak - 1 + pair, rows.get(peak - 1 + pair) + 1);
                }
                }
            }
        }
        return fromRows(rows);
    }

    private static List<Slot> fromRows(List<Integer> rows) {
        List<Slot> slots = new ArrayList<>();
        for (int row = 0; row < rows.size(); row++) {
            int width = rows.get(row);
            for (int col = 0; col < width; col++) {
                slots.add(new Slot(col - (width - 1) * .5, (rows.size() - 1) * .5 - row));
            }
        }
        return List.copyOf(slots);
    }

    static boolean reversible(List<Slot> slots) {
        return slots.stream().allMatch(slot -> slots.stream().anyMatch(other ->
                Math.abs(slot.across + other.across) < 1e-8 && Math.abs(slot.ahead + other.ahead) < 1e-8));
    }

    /** Pick region origins with the greatest clearance from the formations already placed. */
    static List<double[]> spreadArea(CrowdData.Emitter row, int teams, double radius) {
        if (teams == 0) return List.of();
        int samples = ForgeJdk.clamp(teams * 8, 24, 2048);
        var options = new ArrayList<double[]>(samples);
        for (int i = 0; i < samples; i++) {
            double[] point = PathBranches.spawn(row, i, radius);
            if (point != null) options.add(point);
        }
        var selected = new ArrayList<double[]>(teams);
        double[] nearest = new double[options.size()];
        java.util.Arrays.fill(nearest, Double.POSITIVE_INFINITY);
        while (selected.size() < teams && selected.size() < options.size()) {
            int best = 0;
            for (int i = 1; i < options.size(); i++) if (nearest[i] > nearest[best]) best = i;
            var tile = options.get(best);
            selected.add(tile);
            nearest[best] = -1;
            for (int i = 0; i < options.size(); i++) {
                var other = options.get(i);
                double dx = other[0] - tile[0], dz = other[2] - tile[2];
                nearest[i] = Math.min(nearest[i], dx * dx + dz * dz);
            }
        }
        while (selected.size() < teams) selected.add(row.a);
        return selected;
    }

    static double spreadProgress(double length, int order, int groups, int attempt, long seed) {
        double phase = (order + .32 + .36 * unit(seed)) / Math.max(1, groups);
        phase += attempt * .3819660112501051;
        return (phase - Math.floor(phase)) * length;
    }

    static double cadence(long seed) { return .94 + .12 * unit(seed); }

    static double gaitOffset(long seed) { return (Math.PI * 2) * unit(seed ^ 0x9e3779b97f4a7c15L); }

    private static double unit(long seed) {
        seed = (seed ^ seed >>> 30) * 0xbf58476d1ce4e5b9L;
        seed = (seed ^ seed >>> 27) * 0x94d049bb133111ebL;
        return ((seed ^ seed >>> 31) >>> 11) * 0x1.0p-53;
    }

    static double gap(double spacing, double radius) {
        double bodyWidth = 2 * radius;
        return Math.max(bodyWidth + .12, ForgeJdk.clamp(spacing, .72, 1.3)) + bodyWidth;
    }

    static Extent extent(List<Slot> slots) {
        double across = 0, ahead = 0, rotation = 0;
        for (var slot : slots) {
            across = Math.max(across, Math.abs(slot.across));
            ahead = Math.max(ahead, Math.abs(slot.ahead));
            rotation = Math.max(rotation, Math.hypot(slot.across, slot.ahead));
        }
        return new Extent(across, ahead, rotation);
    }

    static int fit(Mode mode, int available, double lateralSlots, double axialSlots) {
        for (int members = Math.min(MAX_MEMBERS, available); members > 1; members--) {
            var extent = pattern(mode, members).extent;
            if (extent.across <= lateralSlots && extent.ahead <= axialSlots) return members;
        }
        return 1;
    }
}
