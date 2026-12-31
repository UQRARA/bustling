package dev.bustling;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Separate rows can refer to the same model while retaining their own weight and group. */
final class ObjectEntries {
    static volatile java.util.function.Consumer<String> clientDropGroup = id -> {};
    static volatile java.util.function.BiConsumer<CrowdData.Emitter, CrowdData.Emitter.MobWeight> squadPickHook;
    private static final int LIMIT = 512;

    private ObjectEntries() {}

    static String key(CrowdData.Emitter.MobWeight row) {
        return row.entryId == null ? row.id + "|" + (row.nbt == null ? "" : row.nbt) : "entry:" + row.entryId;
    }

    static boolean validId(String id) {
        if (id == null) return true;
        if (id.length() != 36) return false;
        try {
            return UUID.fromString(id).toString().equals(id);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    static boolean valid(List<CrowdData.Emitter.MobWeight> rows) {
        if (rows == null) return true;
        if (rows.size() > LIMIT) return false;
        var ids = new HashSet<String>();
        for (var row : rows) {
            if (row == null || row.id == null || !Double.isFinite(row.weight) || !validId(row.entryId)
                    || row.entryId != null && !ids.add(row.entryId)) return false;
        }
        return true;
    }

    static CrowdData.Emitter.MobWeight copy(CrowdData.Emitter.MobWeight row) {
        var clone = new CrowdData.Emitter.MobWeight(row.id, row.weight, row.nbt, row.name);
        clone.entryId = row.entryId;
        return clone;
    }

    static boolean append(CrowdData.Emitter row, String id, String nbt, String name) {
        if (row == null || id == null || CrowdRoster.isWhiteAppearance(row)
                || id.equals("bustling:steve") || id.equals("bustling:alex")) return false;
        if (row.mobs == null) row.mobs = new ArrayList<>();
        if (squadPickHook == null) row.mobs.removeIf(mob -> mob == null || mob.id.equals("bustling:steve") || mob.id.equals("bustling:alex"));
        if (row.mobs.size() >= LIMIT) return false;
        var entry = new CrowdData.Emitter.MobWeight(id, 1, nbt == null ? "" : nbt, name == null ? "" : name);
        entry.entryId = UUID.randomUUID().toString();
        row.mobs.add(entry);
        var hook = squadPickHook;
        if (hook != null) hook.accept(row, entry);
        return true;
    }

    static void addMob(CrowdData.Emitter row, String id, String nbt, String name) {
        if (append(row, id, nbt, name)) finishAdding(row, 1);
    }

    static void finishAdding(CrowdData.Emitter row, int added) {
        int existing = row.mobs.size() - added;
        double total = 0;
        for (int i = 0; i < existing; i++) total += row.mobs.get(i).weight;
        double newShare = 1.0 / row.mobs.size();
        for (int i = 0; i < row.mobs.size(); i++) {
            var mob = row.mobs.get(i);
            mob.weight = i < existing && total > 1e-6
                    ? mob.weight / total * (1 - added * newShare) : newShare;
        }
        save(row);
    }

    static void removeMob(CrowdData.Emitter row, String id) {
        if (row == null || row.mobs == null) return;
        for (int i = row.mobs.size() - 1; i >= 0; i--) {
            var mob = row.mobs.get(i);
            if (mob == null || !mob.id.equals(id)) continue;
            row.mobs.remove(i);
            var groups = CrowdTeams.detach(CrowdTeams.of(row), Set.of(CrowdTeams.ObjectKey.of(mob)));
            row.teams = groups.isEmpty() ? null : groups;
            balance(row.mobs, null, 0);
            save(row);
            break;
        }
    }

    static void setMobWeightByKey(CrowdData.Emitter row, String key, double weight) {
        if (row == null || row.mobs == null || !Double.isFinite(weight)) return;
        for (var mob : row.mobs) if (mob != null && key(mob).equals(key)) {
            balance(row.mobs, mob, Math.clamp(weight, 0, 1));
            CrowdData.save();
            return;
        }
    }

    private static void balance(List<CrowdData.Emitter.MobWeight> rows,
                                CrowdData.Emitter.MobWeight selected, double weight) {
        double total = 0;
        int others = 0;
        for (var row : rows) if (row != null && row != selected) {
            total += row.weight;
            others++;
        }
        for (var row : rows) if (row != null) {
            if (row == selected) row.weight = others == 0 ? 1 : weight;
            else row.weight = (1 - weight) * (total > 1e-6 ? row.weight / total : 1.0 / others);
        }
    }

    private static void save(CrowdData.Emitter row) {
        clientDropGroup.accept(row.id);
        CrowdData.save();
    }
}
