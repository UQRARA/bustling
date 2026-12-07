package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Formation population and appearance selection share the same fixed actor index ranges. */
final class CrowdRoster {
    record TeamRange(CrowdTeams.Team team, int first, int end, Choices models) {}
    private record Plan(long revision, List<CrowdTeams.Team> sourceTeams, List<TeamRange> teams, int groupCount, int formationCount, Choices regular) {}
    private static final Map<CrowdData.Emitter, Plan> cache = new WeakHashMap<>();

    static final class Choices {
        private final List<CrowdData.Emitter.MobWeight> models = new ArrayList<>();
        private final List<Double> cumulative = new ArrayList<>();
        private double total;

        void add(CrowdData.Emitter.MobWeight model, double weight) {
            models.add(model);
            total += Math.max(0, weight);
            cumulative.add(total);
        }

        CrowdData.Emitter.MobWeight pick(double roll) {
            if (models.isEmpty()) return null;
            if (total <= 0) return models.get(Math.min(models.size() - 1, (int)(roll * models.size())));
            double value = roll * total;
            int left = 0, right = models.size() - 1;
            while (left < right) {
                int mid = (left + right) >>> 1;
                if (value < cumulative.get(mid)) right = mid;
                else left = mid + 1;
            }
            return models.get(left);
        }
    }

    private CrowdRoster() {}

    private static Plan plan(CrowdData.Emitter row) {
        if (PathBranches.owner(row) != row || row.teams == null || row.teams.isEmpty() || InfoPoints.isPoint(row)) return null;
        long revision = WorldSystem.allocationRevision();
        var previous = cache.get(row);
        if (previous != null && previous.revision == revision && previous.sourceTeams == row.teams) return previous;
        var teams = new ArrayList<TeamRange>();
        var regular = new Choices();
        var wandering = new ArrayList<TeamRange>();
        int end = 0, groupCount = 0;
        if (CrowdTeams.of(row).stream().anyMatch(CrowdTeams.Team::byObject) && !AppearanceModes.isWhite(row)) {
            var models = new HashMap<CrowdTeams.ObjectKey, CrowdData.Emitter.MobWeight>();
            var available = AppearanceModes.rows(row);
            for (var model : available) models.put(CrowdTeams.ObjectKey.of(model), model);
            var grouped = new HashSet<CrowdData.Emitter.MobWeight>();
            for (var team : CrowdTeams.of(row)) {
                if (!team.byObject()) continue;
                var choices = new Choices();
                for (int i = 0; i < team.objects().size(); i++) {
                    var model = models.get(team.objects().get(i));
                    if (model == null) continue;
                    grouped.add(model);
                    choices.add(model, team.share(i, model.weight));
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
        // Formation indices come first so ambient population changes can trim the tail without touching teams.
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
        var result = new Plan(revision, row.teams, List.copyOf(teams), groupCount, formationCount, regular);
        cache.put(row, result);
        return result;
    }

    static List<TeamRange> teams(CrowdData.Emitter row) {
        var plan = plan(row);
        return plan == null ? List.of() : plan.teams;
    }

    static int requested(CrowdData.Emitter row) {
        if (NodeGeometry.inverted(row)) return 0;
        var plan = plan(row);
        if (plan == null || plan.groupCount == 0) return PathBranches.population(row);
        return Math.min(20_000, plan.groupCount + (plan.regular.models.isEmpty() ? 0 : PathBranches.population(row)));
    }

    static int formationCount(CrowdData.Emitter row) {
        var plan = plan(row);
        return plan == null ? 0 : Math.min(requested(row), plan.formationCount);
    }

    static int regularCount(CrowdData.Emitter row) {
        var plan = plan(row);
        return requested(row) - (plan == null ? 0 : plan.groupCount);
    }

    static CrowdLoadouts.Profile equipment(CrowdData.Emitter row, int index) {
        for (var range : teams(row)) {
            if (index >= range.first && index < range.end) return range.team.equipment();
        }
        return null;
    }

    static CrowdTeams.Mount mount(CrowdData.Emitter row, int index) {
        for (var range : teams(row)) {
            if (index >= range.first && index < range.end) return range.team.mount();
        }
        return null;
    }

    static CrowdData.Emitter.MobWeight pick(CrowdData.Emitter row, int index) {
        var override = SpawnPoints.overrideModel(row, index);
        if (override != null) return override;
        var plan = plan(row);
        if (plan == null || plan.groupCount == 0) return AppearanceModes.pickMob(row, index);
        long seed = row.id.hashCode() * 31L + index - 7046029254386353131L;
        seed = (seed ^ seed >>> 30) * -4658895280553007687L;
        seed = (seed ^ seed >>> 27) * -7723592293110705685L;
        double roll = ((seed ^ seed >>> 31) >>> 11) * 0x1.0p-53;
        for (var group : plan.teams) if (index < group.end)
            return (group.models == null ? plan.regular : group.models).pick(roll);
        return plan.regular.pick(roll);
    }
}
