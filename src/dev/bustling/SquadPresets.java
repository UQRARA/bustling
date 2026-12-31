package dev.bustling;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Persistent local library of reusable Armed Squad Presets (武装编组预设).
 * Presets capture formation mode, copies, size, spacing, mob models/weights/NBT,
 * full 6-slot equipment loadouts (including TaCZ guns), and mount settings.
 * Applicable uniformly to Area layouts, Path layouts, and District armed forces.
 */
final class SquadPresets {
    static final int MAX_PRESETS = 64;
    static final int MAX_NAME_LEN = CrowdTeams.MAX_ID_LENGTH;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Optional override used by offline unit tests so FMLPaths is not needed. */
    static volatile Path customFile;

    record MobSpec(String id, double weight, String nbt, String name, Double share,
                   CrowdTeams.CombatRole role, CrowdLoadouts.Profile equipment) {
        MobSpec(String id, double weight, String nbt, String name, Double share, CrowdTeams.CombatRole role) {
            this(id, weight, nbt, name, share, role, null);
        }
        MobSpec(String id, double weight, String nbt, String name, Double share) {
            this(id, weight, nbt, name, share, null, null);
        }
    }

    record Preset(String id, String name, CrowdTeams.Mode mode, int copies, int size,
                  Double spacing, List<MobSpec> mobs, CrowdLoadouts.Profile equipment,
                  CrowdTeams.Mount mount) {
        int totalMembers() {
            return Math.max(1, copies) * Math.max(1, size);
        }

        boolean armed() {
            if (JurisdictionZones.hasEquipment(equipment)) return true;
            if (mobs != null) {
                for (var m : mobs) if (m != null && JurisdictionZones.hasEquipment(m.equipment)) return true;
            }
            return false;
        }
    }

    private static final class Store {
        int version = 1;
        List<Preset> presets = new ArrayList<>();
    }

    private static List<Preset> cache;

    private SquadPresets() {}

    static Path file() {
        Path override = customFile;
        return override != null ? override : FMLPaths.CONFIGDIR.get().resolve("bustling-squad-presets.json");
    }

    static synchronized void reload() {
        cache = null;
        loadIfNeeded();
    }

    private static void loadIfNeeded() {
        if (cache != null) return;
        cache = new ArrayList<>();
        Path path = file();
        if (!Files.isRegularFile(path)) return;
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            Store store = GSON.fromJson(raw, Store.class);
            if (store != null && store.presets != null) {
                for (Preset p : store.presets) {
                    Preset clean = sanitize(p);
                    if (clean != null && cache.size() < MAX_PRESETS) cache.add(clean);
                }
            }
        } catch (IOException | RuntimeException e) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING,
                    "Could not load armed squad presets: " + e.getMessage());
        }
    }

    private static void save() {
        loadIfNeeded();
        Store store = new Store();
        store.presets = new ArrayList<>(cache);
        Path path = file();
        try {
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(store), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING,
                    "Could not save armed squad presets: " + e.getMessage());
        }
    }

    static String cleanName(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (!Character.isISOControl(c)) sb.append(c);
        }
        String trimmed = sb.toString().strip();
        if (trimmed.length() > MAX_NAME_LEN) trimmed = trimmed.substring(0, MAX_NAME_LEN).strip();
        return trimmed;
    }

    private static Preset sanitize(Preset p) {
        if (p == null) return null;
        String id = p.id == null || p.id.isBlank() ? UUID.randomUUID().toString() : p.id.trim();
        String name = cleanName(p.name);
        if (name.isEmpty()) name = "Squad";
        CrowdTeams.Mode mode = p.mode == null ? CrowdTeams.Mode.COLUMN : p.mode;
        int copies = Math.clamp(p.copies <= 0 ? 1 : p.copies, 1, CrowdTeams.MAX_COPIES);
        int size = Math.clamp(p.size <= 0 ? CrowdTeams.DEFAULT_TEAM_SIZE : p.size, 1, CrowdTeams.MAX_MEMBERS);
        Double spacing = p.spacing != null && Double.isFinite(p.spacing)
                ? Math.round(Math.clamp(p.spacing, CrowdTeams.MIN_SPACING, CrowdTeams.MAX_SPACING) * 100.0) / 100.0
                : null;
        List<MobSpec> cleanMobs = new ArrayList<>();
        if (p.mobs != null) {
            for (MobSpec m : p.mobs) {
                if (m == null || m.id == null || m.id.isBlank() || m.id.length() > 240) continue;
                double w = Double.isFinite(m.weight) && m.weight > 0 ? m.weight : 1.0;
                String nbt = m.nbt == null ? "" : m.nbt;
                String mName = m.name == null ? "" : m.name;
                Double sh = m.share != null && Double.isFinite(m.share) && m.share >= 0 && m.share <= 1 ? m.share : null;
                CrowdLoadouts.Profile unitEq = m.equipment != null && CrowdLoadouts.valid(m.equipment) ? m.equipment : null;
                cleanMobs.add(new MobSpec(m.id, w, nbt, mName, sh, m.role, unitEq));
            }
        }
        if (cleanMobs.isEmpty()) {
            cleanMobs.add(new MobSpec("bustling:steve", 1.0, "", "Guard", 1.0));
        }
        CrowdLoadouts.Profile equip = p.equipment != null && CrowdLoadouts.valid(p.equipment) ? p.equipment : null;
        CrowdTeams.Mount mount = p.mount != null && p.mount.valid() ? p.mount : null;
        return new Preset(id, name, mode, copies, size, spacing, List.copyOf(cleanMobs), equip, mount);
    }

    static synchronized List<Preset> list() {
        loadIfNeeded();
        return List.copyOf(cache);
    }

    static synchronized Preset findById(String id) {
        if (id == null) return null;
        loadIfNeeded();
        for (Preset p : cache) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    /** Captures a squad from any Area, Path, or District and persists it (overwriting if same name exists). */
    static synchronized Preset capture(String rawName, CrowdData.Emitter source, CrowdTeams.Team team) {
        if (source == null || team == null) return null;
        loadIfNeeded();
        String name = cleanName(rawName);
        if (name.isEmpty()) {
            if (team.byObject() && team.id() != null && !team.id().isBlank()) {
                name = cleanName(team.id());
            }
            if (name.isEmpty()) {
                name = "Squad #" + (cache.size() + 1);
            }
        }

        List<MobSpec> specs = new ArrayList<>();
        if (team.byObject()) {
            Map<CrowdTeams.ObjectKey, CrowdData.Emitter.MobWeight> lookup = new HashMap<>();
            for (var m : CrowdRoster.mobRows(source)) {
                if (m != null) lookup.put(CrowdTeams.ObjectKey.of(m), m);
            }
            if (source.mobs != null) {
                for (var m : source.mobs) {
                    if (m != null) lookup.putIfAbsent(CrowdTeams.ObjectKey.of(m), m);
                }
            }
            List<CrowdTeams.ObjectKey> objs = team.objects();
            for (int i = 0; i < objs.size(); i++) {
                CrowdTeams.ObjectKey key = objs.get(i);
                CrowdData.Emitter.MobWeight srcMob = lookup.get(key);
                Double sh = team.shares() != null && i < team.shares().size() ? team.shares().get(i) : null;
                CrowdTeams.CombatRole r = team.role(i);
                CrowdLoadouts.Profile uEq = team.effectiveUnitEquipment(i);
                if (srcMob != null) {
                    specs.add(new MobSpec(srcMob.id, srcMob.weight > 0 ? srcMob.weight : 1.0,
                            srcMob.nbt == null ? "" : srcMob.nbt,
                            srcMob.name == null ? "" : srcMob.name, sh, r, uEq));
                } else {
                    specs.add(new MobSpec(key.id(), 1.0, "", "", sh, r, uEq));
                }
            }
        }
        if (specs.isEmpty()) {
            specs.add(new MobSpec("bustling:steve", 1.0, "", "Guard", 1.0));
        }

        int copies = team.byObject() ? team.copiesCount() : 1;
        int size = team.byObject() ? team.sizePerCopy() : Math.clamp(team.members(), 1, CrowdTeams.MAX_MEMBERS);
        CrowdTeams.Mode mode = team.mode() == null ? CrowdTeams.Mode.COLUMN : team.mode();

        int existingIdx = -1;
        String keepId = null;
        for (int i = 0; i < cache.size(); i++) {
            if (cache.get(i).name.equalsIgnoreCase(name)) {
                existingIdx = i;
                keepId = cache.get(i).id;
                break;
            }
        }
        if (existingIdx < 0 && cache.size() >= MAX_PRESETS) return null;

        Preset created = sanitize(new Preset(
                keepId != null ? keepId : UUID.randomUUID().toString(),
                name, mode, copies, size, team.spacing(), specs, team.equipment(), team.mount()));
        if (created == null) return null;
        if (existingIdx >= 0) cache.set(existingIdx, created);
        else cache.add(created);
        save();
        return created;
    }

    static synchronized Preset saveEdited(Preset edited) {
        if (edited == null) return null;
        loadIfNeeded();
        Preset clean = sanitize(edited);
        if (clean == null) return null;
        for (int i = 0; i < cache.size(); i++) {
            if (clean.id.equals(cache.get(i).id)) {
                cache.set(i, clean);
                save();
                return clean;
            }
        }
        if (cache.size() >= MAX_PRESETS) return null;
        cache.add(clean);
        save();
        return clean;
    }

    static synchronized Preset createBlank(String rawName) {
        loadIfNeeded();
        if (cache.size() >= MAX_PRESETS) return null;
        String name = cleanName(rawName);
        if (name.isEmpty()) name = "预设 " + (cache.size() + 1);
        Preset created = sanitize(new Preset(
                UUID.randomUUID().toString(), name, CrowdTeams.Mode.COLUMN, 1, 4, null,
                List.of(new MobSpec("bustling:steve", 1.0, "", "Steve", 1.0, CrowdTeams.CombatRole.MELEE, null)),
                null, null));
        if (created == null) return null;
        cache.add(created);
        save();
        return created;
    }

    static synchronized boolean delete(String presetId) {
        if (presetId == null) return false;
        loadIfNeeded();
        boolean removed = cache.removeIf(p -> presetId.equals(p.id));
        if (removed) save();
        return removed;
    }

    private static boolean collidesDefaultLabel(String id, Set<Integer> usedNums, int nextNum) {
        String compact = id.replace(" ", "");
        if (compact.equals("组" + nextNum) || compact.equalsIgnoreCase("group" + nextNum)) return true;
        for (int n : usedNums) {
            if (compact.equals("组" + n) || compact.equalsIgnoreCase("group" + n)) return true;
        }
        return false;
    }

    /**
     * Applies a saved preset to ANY Area, Path, or District emitter.
     * - For Areas/Paths: adds the preset as a new group with cloned MobWeight entries and switches to entity mode if white.
     * - For Districts: adds the preset to the district's armed squad pool (promoting WANDER to COLUMN so it patrols in formation).
     */
    static boolean applyTo(Preset preset, CrowdData.Emitter target) {
        if (preset == null || target == null) return false;
        if (DiffuserData.isDiffuser(target) || InfoPoints.isPoint(target)
                || NodeGeometry.inverted(target) || NodeGeometry.openBoundary(target)) {
            return false;
        }
        List<CrowdTeams.Team> existing = new ArrayList<>(CrowdTeams.of(target));
        if (existing.size() >= CrowdTeams.MAX_GROUPS) return false;

        boolean isDistrict = JurisdictionZones.isJurisdiction(target);
        List<CrowdData.Emitter.MobWeight> targetMobs = target.mobs == null
                ? new ArrayList<>() : new ArrayList<>(target.mobs);
        List<CrowdTeams.ObjectKey> assigned = new ArrayList<>(preset.mobs.size());
        List<Double> shares = new ArrayList<>(preset.mobs.size());
        List<CrowdTeams.CombatRole> roles = new ArrayList<>(preset.mobs.size());
        List<CrowdLoadouts.Profile> unitEqs = new ArrayList<>(preset.mobs.size());
        boolean hasAllShares = true;
        boolean anyRole = false;
        boolean anyUnitEq = false;

        for (MobSpec spec : preset.mobs) {
            CrowdData.Emitter.MobWeight mob = new CrowdData.Emitter.MobWeight(
                    spec.id, spec.weight > 0 ? spec.weight : 1.0,
                    spec.nbt == null ? "" : spec.nbt,
                    spec.name == null ? "" : spec.name);
            mob.entryId = UUID.randomUUID().toString();
            targetMobs.add(mob);
            assigned.add(CrowdTeams.ObjectKey.of(mob));
            if (spec.share != null && Double.isFinite(spec.share) && spec.share >= 0 && spec.share <= 1) {
                shares.add(spec.share);
            } else {
                hasAllShares = false;
            }
            if (spec.role != null) anyRole = true;
            roles.add(spec.role);
            CrowdLoadouts.Profile uEq = spec.equipment != null ? spec.equipment : preset.equipment;
            if (uEq != null) anyUnitEq = true;
            unitEqs.add(uEq);
        }
        if (assigned.isEmpty()) return false;

        Set<Integer> usedNums = new HashSet<>();
        Set<String> usedIds = new HashSet<>();
        for (var t : existing) {
            if (t.byObject()) {
                usedNums.add(CrowdTeams.numberOf(existing, t));
                if (t.id() != null) usedIds.add(t.id().toLowerCase(Locale.ROOT));
            }
        }
        int nextNum = 1;
        while (usedNums.contains(nextNum)) nextNum++;

        String baseName = cleanName(preset.name);
        String nextId = null;
        if (!baseName.isEmpty() && !collidesDefaultLabel(baseName, usedNums, nextNum)) {
            if (!usedIds.contains(baseName.toLowerCase(Locale.ROOT))) {
                nextId = baseName;
            } else {
                for (int suffix = 2; suffix <= 99; suffix++) {
                    String tag = " " + suffix;
                    String trim = baseName.length() + tag.length() > MAX_NAME_LEN
                            ? baseName.substring(0, MAX_NAME_LEN - tag.length()).strip()
                            : baseName;
                    String cand = trim + tag;
                    if (!usedIds.contains(cand.toLowerCase(Locale.ROOT))
                            && !collidesDefaultLabel(cand, usedNums, nextNum)) {
                        nextId = cand;
                        break;
                    }
                }
            }
        }

        CrowdTeams.Mode mode = preset.mode == null ? CrowdTeams.Mode.COLUMN : preset.mode;
        if (isDistrict && mode == CrowdTeams.Mode.WANDER) {
            mode = CrowdTeams.Mode.COLUMN;
        }
        int copies = Math.clamp(preset.copies <= 0 ? 1 : preset.copies, 1, CrowdTeams.MAX_COPIES);
        int size = Math.clamp(preset.size <= 0 ? CrowdTeams.DEFAULT_TEAM_SIZE : preset.size, 1, CrowdTeams.MAX_MEMBERS);
        List<Double> finalShares = hasAllShares && shares.size() == assigned.size() ? List.copyOf(shares) : null;

        List<CrowdTeams.CombatRole> finalRoles = anyRole ? java.util.Collections.unmodifiableList(roles) : null;
        List<CrowdLoadouts.Profile> finalUnitEqs = anyUnitEq ? java.util.Collections.unmodifiableList(unitEqs) : null;
        CrowdTeams.Team team = new CrowdTeams.Team(
                mode, 0, List.copyOf(assigned), nextNum, nextId,
                copies, size, finalShares, anyUnitEq ? null : preset.equipment, preset.mount, preset.spacing,
                finalRoles, finalUnitEqs);
        existing.add(team);
        if (!CrowdTeams.valid(existing)) return false;

        target.mobs = targetMobs;
        if (CrowdRoster.isWhiteAppearance(target)) target.appearance = "entity";
        target.teams = List.copyOf(existing);
        return true;
    }
}
