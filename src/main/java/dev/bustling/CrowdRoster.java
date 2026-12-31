package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Formation population and appearance selection share the same fixed actor index ranges. */
final class CrowdRoster {
    static volatile java.util.function.Predicate<String> clientCompatDisabled = id -> false;
    static volatile java.util.function.BiPredicate<CrowdData.Emitter, Integer> clientMountDeadCheck = (row, idx) -> false;
    record TeamRange(CrowdTeams.Team team, int first, int end, Choices models) {}
    private record Plan(long revision, List<CrowdTeams.Team> sourceTeams, String sourceTarget, int sourceCount,
                        List<TeamRange> teams, int groupCount, int formationCount, Choices regular) {}
    private static final Map<CrowdData.Emitter, Plan> cache = new WeakHashMap<>();
    private static final Map<CrowdData.Emitter, Plan> serverCache = new WeakHashMap<>();

    static final class Choices {
        private final List<CrowdData.Emitter.MobWeight> models = new ArrayList<>();
        private final List<CrowdTeams.CombatRole> roles = new ArrayList<>();
        private final List<CrowdLoadouts.Profile> equipments = new ArrayList<>();
        private final List<Double> cumulative = new ArrayList<>();
        private double total;

        void add(CrowdData.Emitter.MobWeight model, double weight) {
            add(model, weight, null, null);
        }

        void add(CrowdData.Emitter.MobWeight model, double weight, CrowdTeams.CombatRole role) {
            add(model, weight, role, null);
        }

        void add(CrowdData.Emitter.MobWeight model, double weight, CrowdTeams.CombatRole role, CrowdLoadouts.Profile equip) {
            models.add(model);
            roles.add(role);
            equipments.add(equip);
            total += Math.max(0, weight);
            cumulative.add(total);
        }

        private int pickIndex(double roll) {
            if (models.isEmpty()) return -1;
            if (total <= 0) return Math.min(models.size() - 1, (int)(roll * models.size()));
            double value = roll * total;
            int left = 0, right = models.size() - 1;
            while (left < right) {
                int mid = (left + right) >>> 1;
                if (value < cumulative.get(mid)) right = mid;
                else left = mid + 1;
            }
            return left;
        }

        CrowdData.Emitter.MobWeight pick(double roll) {
            int idx = pickIndex(roll);
            return idx < 0 ? null : models.get(idx);
        }

        CrowdTeams.CombatRole pickRole(double roll) {
            int idx = pickIndex(roll);
            return idx < 0 ? null : roles.get(idx);
        }

        CrowdLoadouts.Profile pickEquipment(double roll) {
            int idx = pickIndex(roll);
            return idx < 0 ? null : equipments.get(idx);
        }
    }

    private CrowdRoster() {}

    private static Plan planDistrictArmedSpawn(CrowdData.Emitter spawnPoint, long revision,
                                               Map<CrowdData.Emitter, Plan> map) {
        var previous = map.get(spawnPoint);
        int spawnMult = Math.max(1, InfoPoints.spawnCount(spawnPoint));
        if (previous != null && previous.revision == revision
                && java.util.Objects.equals(previous.sourceTarget, spawnPoint.spawnTarget)
                && previous.sourceCount == spawnMult) {
            return previous;
        }
        var rows = PathBranches.activeEmitters();
        CrowdData.Emitter district = JurisdictionZones.districtArmedDistrict(rows, spawnPoint);
        CrowdTeams.Team team = district == null ? null : JurisdictionZones.districtArmedTeam(rows, spawnPoint);
        if (district == null || team == null) return null;
        int copies = spawnMult * (team.byObject() ? team.copiesCount() : 1);
        var choices = new Choices();
        if (team.byObject()) {
            var models = new HashMap<CrowdTeams.ObjectKey, CrowdData.Emitter.MobWeight>();
            for (var model : mobRows(district)) models.put(CrowdTeams.ObjectKey.of(model), model);
            if (district.mobs != null) {
                for (var model : district.mobs) {
                    if (model != null && model.entryId != null) models.putIfAbsent(CrowdTeams.ObjectKey.of(model), model);
                }
            }
            for (int i = 0; i < team.objects().size(); i++) {
                var model = models.get(team.objects().get(i));
                if (model != null) choices.add(model, team.share(i, model.weight), team.role(i), team.effectiveUnitEquipment(i));
            }
        }
        if (choices.models.isEmpty()) {
            for (var m : DEFAULT_MOBS) choices.add(m, m.weight);
        }
        int perCopy = team.byObject() ? Math.max(1, team.sizePerCopy()) : Math.max(1, team.members());
        int cappedCopies = Math.max(1, Math.min(copies, Math.max(1, 200 / perCopy)));
        CrowdTeams.Team scaled = team.byObject()
                ? team.withPopulation(cappedCopies, perCopy)
                : new CrowdTeams.Team(team.mode(), Math.min(CrowdTeams.MAX_MEMBERS, cappedCopies * perCopy));
        int total = scaled.byObject() ? scaled.copiesCount() * scaled.sizePerCopy() : scaled.members();
        int formationCount = scaled.mode() == CrowdTeams.Mode.WANDER ? 0 : total;
        var range = new TeamRange(scaled, 0, total, choices);
        var result = new Plan(revision, district.teams, spawnPoint.spawnTarget, spawnMult,
                List.of(range), total, formationCount, choices);
        map.put(spawnPoint, result);
        return result;
    }

    private static Plan plan(CrowdData.Emitter row) {
        if (row == null || SoundDeviceData.isSoundDevice(row)) return null;
        long revision = PathBranches.activeRevision();
        var map = PathBranches.inServerScope() ? serverCache : cache;
        if (InfoPoints.isPoint(row)) {
            if (!JurisdictionZones.isDistrictArmedSpawn(row)) return null;
            return planDistrictArmedSpawn(row, revision, map);
        }
        if (PathBranches.owner(row) != row || row.teams == null || row.teams.isEmpty()) return null;
        var previous = map.get(row);
        if (previous != null && previous.revision == revision && previous.sourceTeams == row.teams) return previous;
        var teams = new ArrayList<TeamRange>();
        var regular = new Choices();
        var wandering = new ArrayList<TeamRange>();
        int end = 0, groupCount = 0;
        if (CrowdTeams.of(row).stream().anyMatch(CrowdTeams.Team::byObject) && !isWhiteAppearance(row)) {
            var models = new HashMap<CrowdTeams.ObjectKey, CrowdData.Emitter.MobWeight>();
            var available = mobRows(row);
            for (var model : available) models.put(CrowdTeams.ObjectKey.of(model), model);
            if (row.mobs != null) {
                for (var model : row.mobs) {
                    if (model != null && model.entryId != null) models.putIfAbsent(CrowdTeams.ObjectKey.of(model), model);
                }
            }
            var grouped = new HashSet<CrowdData.Emitter.MobWeight>();
            for (var team : CrowdTeams.of(row)) {
                if (!team.byObject()) continue;
                var choices = new Choices();
                for (int i = 0; i < team.objects().size(); i++) {
                    var model = models.get(team.objects().get(i));
                    if (model == null) continue;
                    grouped.add(model);
                    choices.add(model, team.share(i, model.weight), team.role(i), team.effectiveUnitEquipment(i));
                }
                if (choices.models.isEmpty()) continue;
                int size = team.copiesCount() * team.sizePerCopy();
                groupCount += size;
                if (team.mode() == CrowdTeams.Mode.WANDER) wandering.add(new TeamRange(team, 0, size, choices));
                else {
                    teams.add(new TeamRange(team, end, end + size, choices));
                    end += size;
                }
            }
            for (var model : available) if (!grouped.contains(model)) regular.add(model, model.weight);
        }
        int ordinaryLeft = groupCount == 0 || !regular.models.isEmpty() ? PathBranches.population(row) : 0;
        for (var team : CrowdTeams.of(row)) {
            if (team.byObject() || team.mode() == CrowdTeams.Mode.WANDER || ordinaryLeft == 0) continue;
            int size = Math.min(team.members(), ordinaryLeft);
            if (team.mode() == CrowdTeams.Mode.WEDGE) size -= size % CrowdTeams.WEDGE_SIZE;
            if (size == 0) continue;
            teams.add(new TeamRange(team, end, end + size, null));
            end += size;
            ordinaryLeft -= size;
        }
        int formationCount = end;
        for (var range : wandering) {
            teams.add(new TeamRange(range.team, end, end + range.end, range.models));
            end += range.end;
        }
        var result = new Plan(revision, row.teams, null, 0, List.copyOf(teams), groupCount, formationCount, regular);
        map.put(row, result);
        return result;
    }

    static boolean hasAnyMount(CrowdData.Emitter row) {
        var plan = plan(row);
        if (plan == null) return false;
        for (int i = 0, n = plan.teams.size(); i < n; i++) {
            var m = plan.teams.get(i).team.mount();
            if (m != null && m.valid()) return true;
        }
        return false;
    }

    static List<TeamRange> teams(CrowdData.Emitter row) {
        var plan = plan(row);
        return plan == null ? List.of() : plan.teams;
    }

    static int rawRequested(CrowdData.Emitter row) {
        if (row == null || SoundDeviceData.isSoundDevice(row) || NodeGeometry.inverted(row) || JurisdictionZones.isJurisdiction(row)) return 0;
        var plan = plan(row);
        if (plan == null || plan.groupCount == 0) return PathBranches.population(row);
        return Math.min(20_000, plan.groupCount + (plan.regular.models.isEmpty() ? 0 : PathBranches.population(row)));
    }

    static int rawFormationCount(CrowdData.Emitter row) {
        var plan = plan(row);
        return plan == null ? 0 : Math.min(rawRequested(row), plan.formationCount);
    }

    static int requested(CrowdData.Emitter row) {
        if (row == null || SoundDeviceData.isSoundDevice(row) || NodeGeometry.inverted(row) || JurisdictionZones.isJurisdiction(row)) return 0;
        if (InfoPoints.isPoint(row)) {
            if (JurisdictionZones.isDistrictArmedSpawn(row)) {
                var plan = plan(row);
                return plan == null ? 0 : plan.groupCount;
            }
            return JurisdictionZones.freeSpawnQuota(PathBranches.activeEmitters(), row);
        }
        int raw = rawRequested(row);
        return JurisdictionZones.governedCount(PathBranches.activeEmitters(), row, raw);
    }

    static int formationCount(CrowdData.Emitter row) {
        return Math.min(requested(row), rawFormationCount(row));
    }

    static boolean formationMember(CrowdData.Emitter row, int index) {
        return row != null && index >= 0 && index < formationCount(row);
    }

    static int regularCount(CrowdData.Emitter row) {
        var plan = plan(row);
        return requested(row) - (plan == null ? 0 : plan.groupCount);
    }

    static CrowdLoadouts.Profile equipment(CrowdData.Emitter row, int index) {
        var plan = plan(row);
        if (plan == null || row == null || row.id == null) return null;
        long seed = row.id.hashCode() * 31L + index - 7046029254386353131L;
        seed = (seed ^ seed >>> 30) * -4658895280553007687L;
        seed = (seed ^ seed >>> 27) * -7723592293110705685L;
        double roll = ((seed ^ seed >>> 31) >>> 11) * 0x1.0p-53;
        for (var range : plan.teams) {
            if (index >= range.first && index < range.end) {
                if (range.models != null) {
                    CrowdLoadouts.Profile unitEq = range.models.pickEquipment(roll);
                    if (unitEq != null) return unitEq;
                }
                return range.team.equipment();
            }
        }
        return null;
    }

    static CrowdTeams.Mount mount(CrowdData.Emitter row, int index) {
        if (row != null && !PathBranches.inServerScope() && clientMountDeadCheck.test(row, index)) {
            return null;
        }
        for (var range : teams(row)) {
            if (index >= range.first && index < range.end) return range.team.mount();
        }
        return null;
    }

    static CrowdTeams.CombatRole combatRole(CrowdData.Emitter row, int index) {
        var plan = plan(row);
        if (plan == null || plan.groupCount == 0 || row == null || row.id == null) return null;
        long seed = row.id.hashCode() * 31L + index - 7046029254386353131L;
        seed = (seed ^ seed >>> 30) * -4658895280553007687L;
        seed = (seed ^ seed >>> 27) * -7723592293110705685L;
        double roll = ((seed ^ seed >>> 31) >>> 11) * 0x1.0p-53;
        for (var group : plan.teams) {
            if (index >= group.first && index < group.end) {
                return group.models == null ? null : group.models.pickRole(roll);
            }
        }
        return null;
    }

    static CrowdTeams.CombatRole effectiveCombatRole(CrowdData.Emitter row, int index, boolean hasRangedWeapon) {
        CrowdTeams.CombatRole explicit = combatRole(row, index);
        return explicit != null ? explicit : (hasRangedWeapon ? CrowdTeams.CombatRole.RANGED : CrowdTeams.CombatRole.MELEE);
    }

    private static final List<CrowdData.Emitter.MobWeight> DEFAULT_MOBS = List.of(
            new CrowdData.Emitter.MobWeight("bustling:steve", 0.5, "", "Steve"),
            new CrowdData.Emitter.MobWeight("bustling:alex", 0.5, "", "Alex"));

    static boolean isWhiteAppearance(CrowdData.Emitter row) {
        return row == null || (!"entity".equalsIgnoreCase(row.appearance) && !"skin".equalsIgnoreCase(row.appearance));
    }

    private static boolean isDefaultMob(CrowdData.Emitter.MobWeight mob) {
        return mob != null && ("bustling:steve".equals(mob.id) || "bustling:alex".equals(mob.id));
    }

    static List<CrowdData.Emitter.MobWeight> mobRows(CrowdData.Emitter row) {
        if (row == null) return List.of();
        var list = new ArrayList<CrowdData.Emitter.MobWeight>();
        if (row.mobs != null) {
            for (var m : row.mobs) {
                if (m != null && !isDefaultMob(m)) list.add(m);
            }
        }
        return list.isEmpty() && !isWhiteAppearance(row) ? DEFAULT_MOBS : list;
    }

    private static CrowdData.Emitter.MobWeight pickUnplannedMob(CrowdData.Emitter row, int index) {
        if (isWhiteAppearance(row) || row.mobs == null || row.mobs.isEmpty()) return null;
        double total = 0;
        for (var m : row.mobs) {
            if (m != null && !isDefaultMob(m) && m.weight > 0) total += m.weight;
        }
        if (total <= 0) return null;
        long seed = row.id.hashCode() * 31L + index - 7046029254386353131L;
        seed = (seed ^ seed >>> 30) * -4658895280553007687L;
        seed = (seed ^ seed >>> 27) * -7723592293110705685L;
        double value = ((seed ^ seed >>> 31) >>> 11) * 0x1.0p-53 * total;
        double running = 0;
        CrowdData.Emitter.MobWeight last = null;
        for (var m : row.mobs) {
            if (m == null || isDefaultMob(m) || m.weight <= 0) continue;
            last = m;
            running += m.weight;
            if (value < running) return m;
        }
        return last;
    }

    static CrowdData.Emitter.MobWeight pick(CrowdData.Emitter row, int index) {
        var override = SpawnPoints.overrideModel(row, index);
        if (override != null) return filterCompat(override);
        var plan = plan(row);
        if (plan == null || plan.groupCount == 0) return filterCompat(pickUnplannedMob(row, index));
        long seed = row.id.hashCode() * 31L + index - 7046029254386353131L;
        seed = (seed ^ seed >>> 30) * -4658895280553007687L;
        seed = (seed ^ seed >>> 27) * -7723592293110705685L;
        double roll = ((seed ^ seed >>> 31) >>> 11) * 0x1.0p-53;
        for (var group : plan.teams) if (index < group.end)
            return filterCompat((group.models == null ? plan.regular : group.models).pick(roll));
        return filterCompat(plan.regular.pick(roll));
    }

    private static CrowdData.Emitter.MobWeight filterCompat(CrowdData.Emitter.MobWeight picked) {
        if (picked != null && picked.id != null && picked.id.startsWith("customnpcs:")
                && !PathBranches.inServerScope() && clientCompatDisabled.test("customnpcs")) {
            return null;
        }
        return picked;
    }
}
