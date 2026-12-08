package dev.bustling;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Per-entity body scale preset (Small ~1.5m, Medium standard ~1.875m, Large ~2.5m). */
final class CrowdSizes {
    enum Tier {
        MEDIUM("medium", 1.875f, "edit.size.medium", UiIcons.SIZE_MEDIUM, 0xa0b4be),
        LARGE("large", 2.5f, "edit.size.large", UiIcons.SIZE_LARGE, 0xf2bd74),
        SMALL("small", 1.5f, "edit.size.small", UiIcons.SIZE_SMALL, 0x7de3c8);

        final String id;
        final float renderedHeight;
        final String key;
        final int icon;
        final int tint;

        Tier(String id, float renderedHeight, String key, int icon, int tint) {
            this.id = id;
            this.renderedHeight = renderedHeight;
            this.key = key;
            this.icon = icon;
            this.tint = tint;
        }

        Tier next() {
            Tier[] all = values();
            return all[(ordinal() + 1) % all.length];
        }

        float scaleFactor() {
            return renderedHeight / 1.875f;
        }
    }

    private CrowdSizes() {}

    static Tier parse(String raw) {
        if ("large".equalsIgnoreCase(raw)) return Tier.LARGE;
        if ("small".equalsIgnoreCase(raw)) return Tier.SMALL;
        return Tier.MEDIUM;
    }

    static boolean valid(Map<String, String> sizes) {
        if (sizes == null) return true;
        if (sizes.size() > 512) return false;
        for (var entry : sizes.entrySet()) {
            String key = entry.getKey(), value = entry.getValue();
            if (key == null || key.isBlank() || key.length() > 300) return false;
            if (!("small".equals(value) || "large".equals(value) || "medium".equals(value))) return false;
        }
        return true;
    }

    static Tier get(CrowdData.Emitter row, CrowdData.Emitter.MobWeight mob) {
        if (row == null || mob == null || row.objectSizes == null) return Tier.MEDIUM;
        String key = ObjectEntries.key(mob);
        String raw = row.objectSizes.get(key);
        if (raw == null && mob.entryId != null) raw = row.objectSizes.get(mob.id + "|" + (mob.nbt == null ? "" : mob.nbt));
        return parse(raw);
    }

    static void set(CrowdData.Emitter row, CrowdData.Emitter.MobWeight mob, Tier tier) {
        if (row == null || mob == null) return;
        String key = ObjectEntries.key(mob);
        if (tier == null || tier == Tier.MEDIUM) {
            if (row.objectSizes != null) {
                row.objectSizes.remove(key);
                if (row.objectSizes.isEmpty()) row.objectSizes = null;
            }
            return;
        }
        if (row.objectSizes == null) row.objectSizes = new HashMap<>();
        row.objectSizes.put(key, tier.id);
    }

    static void prune(CrowdData.Emitter row) {
        if (row == null || row.objectSizes == null) return;
        Set<String> valid = new HashSet<>();
        if (row.mobs != null) {
            for (var mob : row.mobs) if (mob != null) valid.add(ObjectEntries.key(mob));
        }
        valid.add("bustling:steve|");
        valid.add("bustling:alex|");
        row.objectSizes.keySet().retainAll(valid);
        if (row.objectSizes.isEmpty()) row.objectSizes = null;
    }

    static CrowdData.Emitter.MobWeight pickedModel(CrowdData.Emitter row, int index) {
        if (row == null || AppearanceModes.isWhite(row)) return null;
        var model = CrowdRoster.pick(row, index);
        if (model != null) return model;
        var rows = AppearanceModes.rows(row);
        if (rows.isEmpty()) return null;
        if (rows.size() == 2 && AppearanceModes.isDefault(rows.get(0)) && AppearanceModes.isDefault(rows.get(1))) {
            return rows.get((index & 1) == 0 ? 0 : 1);
        }
        return ForgeJdk.first(rows);
    }

    static Tier tierFor(CrowdData.Emitter row, int index) {
        if (row == null || row.objectSizes == null || AppearanceModes.isWhite(row)) return Tier.MEDIUM;
        return get(row, pickedModel(row, index));
    }

    static boolean isSmall(CrowdData.Emitter row, int index) {
        return tierFor(row, index) == Tier.SMALL;
    }

    static boolean isLarge(CrowdData.Emitter row, int index) {
        return tierFor(row, index) == Tier.LARGE;
    }

    static double paceMultiplier(CrowdData.Emitter row, int index) {
        return tierFor(row, index) == Tier.LARGE ? 0.72 : 1.0;
    }

    static double gaitMultiplier(CrowdData.Emitter row, int index) {
        return switch (tierFor(row, index)) {
            case SMALL -> 1.24;
            case MEDIUM -> 1.0;
            case LARGE -> 0.68;
        };
    }

    static float scaleFactor(CrowdData.Emitter row, int index) {
        return tierFor(row, index).scaleFactor();
    }

    /** ASM target called by patched CrowdRenderer instead of Ghost.size(). */
    public static float renderedSize(CrowdSampler.Ghost ghost, CrowdData.Emitter row) {
        if (ghost == null) return 1.875f;
        Tier tier = tierFor(row, ghost.idx());
        return tier == Tier.MEDIUM ? ghost.size() : ghost.size() * tier.scaleFactor();
    }
}
