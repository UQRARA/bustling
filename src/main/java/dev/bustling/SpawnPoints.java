package dev.bustling;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Manages spawn-point quota allocation and lettered waypoint chains (A-Z) per layout. */
final class SpawnPoints {
    static volatile java.util.function.Function<CrowdData.Emitter.MobWeight, String> mobLabelResolver =
            mob -> mob == null || mob.id == null ? "" : mob.id;
    static volatile java.util.function.BiFunction<String, Object[], String> trResolver =
            (key, args) -> key;
    record TargetOption(String key, String label, int slotsPerUnit, boolean team) {}

    record Assignment(CrowdData.Emitter point, double x, double y, double z, double yaw,
                      InfoPoints.SpawnMode mode, List<double[]> waypoints, boolean routeLoop,
                      CrowdData.Emitter.MobWeight modelOverride) {}

    private static final class Plan {
        final long revision;
        final long signature;
        final Map<Integer, Assignment> byIndex = new HashMap<>();

        Plan(long revision, long signature) {
            this.revision = revision;
            this.signature = signature;
        }
    }

    private static final Map<CrowdData.Emitter, Plan> PLANS = new IdentityHashMap<>();
    private static final Map<CrowdData.Emitter, Plan> SERVER_PLANS = new IdentityHashMap<>();
    private static long clientPlanRevision = Long.MIN_VALUE;

    private SpawnPoints() {}

    static void clear() {
        PLANS.clear();
        clientPlanRevision = Long.MIN_VALUE;
    }

    static void clearServerPlans() { SERVER_PLANS.clear(); }

    static CrowdData.Emitter chainOwner(CrowdData.Emitter point) {
        if (point == null) return null;
        var district = PointCoverage.pointDistrict(point);
        if (district != null) return district;
        var active = PointCoverage.owner(point);
        if (active != null) return active;
        for (var layout : PathBranches.activeEmitters()) {
            if (InfoPoints.containsGeometry(point, layout)) return layout;
        }
        return null;
    }

    static CrowdData.Emitter chainOwnerAt(String dimension, double x, double y, double z) {
        if (dimension == null) return null;
        var probe = InfoPoints.create(dimension, new net.minecraft.world.phys.Vec3(x, y, z));
        return chainOwner(probe);
    }

    static List<String> chains(CrowdData.Emitter layout, String dimension) {
        return chains(layout, dimension, false);
    }

    static List<String> availableChains(CrowdData.Emitter layout, String dimension) {
        var district = JurisdictionZones.bridgeDistrict(PathBranches.activeEmitters(), layout);
        if (district != null) {
            var set = new java.util.TreeSet<String>(chains(layout, dimension, false));
            set.addAll(districtChains(district, dimension));
            return List.copyOf(set);
        }
        return chains(layout, dimension, false);
    }

    private static List<String> chains(CrowdData.Emitter layout, String dimension, boolean includeWorld) {
        Set<String> letters = new HashSet<>();
        for (var row : PathBranches.activeEmitters()) {
            if (!InfoPoints.isWaypoint(row) || !Objects.equals(dimension, row.dim)) continue;
            if (!includeWorld && chainOwner(row) != layout) continue;
            String chain = InfoPoints.waypointChain(row);
            if (chain != null) letters.add(chain);
        }
        var result = new ArrayList<>(letters);
        result.sort(String::compareTo);
        return List.copyOf(result);
    }

    static String nextFreeChain(CrowdData.Emitter layout, String dimension) {
        Set<String> used = new HashSet<>(chains(layout, dimension));
        for (char c = 'A'; c <= 'Z'; c++) {
            String letter = String.valueOf(c);
            if (!used.contains(letter)) return letter;
        }
        return null;
    }

    static List<CrowdData.Emitter> waypoints(CrowdData.Emitter layout, String dimension, String chain) {
        if (!InfoPoints.validChain(chain)) return List.of();
        var owned = new ArrayList<CrowdData.Emitter>();
        for (var row : PathBranches.activeEmitters()) {
            if (!InfoPoints.isWaypoint(row) || !Objects.equals(dimension, row.dim)) continue;
            if (!chain.equals(InfoPoints.waypointChain(row))) continue;
            if (chainOwner(row) == layout) owned.add(row);
        }
        owned.sort(Comparator.comparingInt(InfoPoints::waypointOrder).thenComparing(row -> row.id));
        return List.copyOf(owned);
    }

    static int nextOrder(CrowdData.Emitter layout, String dimension, String chain) {
        var existing = waypoints(layout, dimension, chain);
        int max = 0;
        for (var row : existing) max = Math.max(max, InfoPoints.waypointOrder(row));
        return max + 1;
    }

    static void reindexChain(CrowdData.Emitter layout, String dimension, String chain) {
        var list = waypoints(layout, dimension, chain);
        boolean keepClosed = list.size() >= 3 && list.stream().anyMatch(InfoPoints::waypointClosed);
        for (int i = 0; i < list.size(); i++) {
            var row = list.get(i);
            row.waypointOrder = i + 1;
            row.waypointClosed = keepClosed ? Boolean.TRUE : null;
        }
    }

    static boolean isClosedChain(CrowdData.Emitter layout, String dimension, String chain) {
        var list = waypoints(layout, dimension, chain);
        if (list.size() >= 3 && list.stream().anyMatch(InfoPoints::waypointClosed)) return true;
        var district = JurisdictionZones.bridgeDistrict(PathBranches.activeEmitters(), layout);
        return district != null && isDistrictRouteClosed(district, dimension, chain);
    }

    static void setChainClosed(CrowdData.Emitter layout, String dimension, String chain, boolean closed) {
        var list = waypoints(layout, dimension, chain);
        boolean validClose = closed && list.size() >= 3;
        for (var row : list) row.waypointClosed = validClose ? Boolean.TRUE : null;
    }

    /** Returns +1 if tail endpoint, -1 if head endpoint (when >=2 points), 0 otherwise or if already closed. */
    static int endpointKind(CrowdData.Emitter point) {
        if (!InfoPoints.isWaypoint(point)) return 0;
        String chain = InfoPoints.waypointChain(point);
        if (chain == null) return 0;
        var owner = chainOwner(point);
        var list = waypoints(owner, point.dim, chain);
        if (list.isEmpty() || list.size() >= 3 && list.stream().anyMatch(InfoPoints::waypointClosed)) return 0;
        if (Compat1201.last(list) == point) return 1;
        if (list.size() >= 2 && Compat1201.first(list) == point) return -1;
        return 0;
    }

    static void insertAtFront(CrowdData.Emitter layout, String dimension, String chain, CrowdData.Emitter added) {
        var list = waypoints(layout, dimension, chain);
        for (var existing : list) existing.waypointOrder = InfoPoints.waypointOrder(existing) + 1;
        added.waypointChain = chain;
        added.waypointOrder = 1;
    }

    static String waypointLabel(CrowdData.Emitter point) {
        String chain = InfoPoints.waypointChain(point);
        int order = InfoPoints.waypointOrder(point);
        return (chain == null ? "?" : chain) + (order > 0 ? order : "?");
    }

    static Assignment assignment(CrowdData.Emitter layout, int index) {
        var plan = plan(layout);
        return plan == null ? null : plan.byIndex.get(index);
    }

    static CrowdData.Emitter.MobWeight overrideModel(CrowdData.Emitter layout, int index) {
        var assigned = assignment(layout, index);
        return assigned == null ? null : assigned.modelOverride;
    }

    static long signature(CrowdData.Emitter layout) {
        var plan = plan(layout);
        return plan == null ? 0L : plan.signature;
    }

    static List<TargetOption> districtTargetOptions(CrowdData.Emitter district) {
        if (!JurisdictionZones.isJurisdiction(district)) return List.of();
        var options = new ArrayList<TargetOption>();
        var teams = CrowdTeams.of(district);
        for (int i = 0; i < teams.size(); i++) {
            var team = teams.get(i);
            if (team == null) continue;
            int num = JurisdictionZones.teamNumber(district, team, i);
            int units = team.byObject() ? team.sizePerCopy() : team.members();
            String name = team.byObject() && team.id() != null && !team.id().isBlank()
                    ? team.id() : trResolver.apply("edit.group_default", new Object[]{num});
            String label = trResolver.apply("point.district_armed_option", new Object[]{name, units});
            options.add(new TargetOption(JurisdictionZones.DISTRICT_TEAM_PREFIX + num, label, units, true));
        }
        return List.copyOf(options);
    }

    static List<TargetOption> targetOptions(CrowdData.Emitter layout) {
        if (layout == null) return List.of();
        var options = new ArrayList<TargetOption>();
        var allTeams = CrowdTeams.of(layout);
        var ranges = CrowdRoster.teams(layout);
        if (!allTeams.isEmpty()) {
            for (var range : ranges) {
                var team = range.team();
                int units = team.byObject() ? team.sizePerCopy() : (range.end() - range.first());
                if (units <= 0) continue;
                String name;
                String key;
                if (team.byObject()) {
                    int number = CrowdTeams.numberOf(allTeams, team);
                    key = "team:" + number;
                    name = team.id() != null ? team.id() : trResolver.apply("edit.group_default", new Object[]{number});
                } else {
                    int idx = allTeams.indexOf(team);
                    key = "team_idx:" + idx;
                    name = trResolver.apply("edit.group_default", new Object[]{idx + 1});
                }
                options.add(new TargetOption(key, trResolver.apply("point.spawn_group_option", new Object[]{name, units}), units, true));
            }
        }
        int regular = CrowdRoster.regularCount(layout);
        if (regular > 0) {
            options.add(new TargetOption("regular", trResolver.apply("point.spawn_regular_option", new Object[0]), 1, false));
            if (!CrowdRoster.isWhiteAppearance(layout)) {
                var grouped = groupedKeys(allTeams);
                for (var mob : CrowdRoster.mobRows(layout)) {
                    var objKey = CrowdTeams.ObjectKey.of(mob);
                    if (grouped.contains(objKey)) continue;
                    String token = mobToken(objKey);
                    options.add(new TargetOption("mob:" + token,
                            trResolver.apply("point.spawn_solo_option", new Object[]{mobLabelResolver.apply(mob)}), 1, false));
                }
            }
        }
        return List.copyOf(options);
    }

    static String resolveTargetKey(CrowdData.Emitter layout, String raw) {
        var options = targetOptions(layout);
        if (options.isEmpty()) return null;
        if (raw != null && !raw.isEmpty() && !"auto".equals(raw)) {
            for (var option : options) {
                if (option.key().equals(raw)) return raw;
            }
        }
        for (var option : options) {
            if (!option.team()) return option.key();
        }
        return Compat1201.first(options).key();
    }

    private static Set<CrowdTeams.ObjectKey> groupedKeys(List<CrowdTeams.Team> teams) {
        var grouped = new HashSet<CrowdTeams.ObjectKey>();
        for (var team : teams) {
            if (team.byObject()) grouped.addAll(team.objects());
        }
        return grouped;
    }

    private static String mobToken(CrowdTeams.ObjectKey key) {
        String id = key.id() == null ? "" : key.id();
        String variant = key.variant() == null ? "" : key.variant();
        String entry = key.entryId() == null ? "" : key.entryId();
        return id + "|" + variant + "|" + entry;
    }

    private static CrowdData.Emitter.MobWeight findMobByToken(CrowdData.Emitter layout, String token) {
        if (CrowdRoster.isWhiteAppearance(layout)) return null;
        var grouped = groupedKeys(CrowdTeams.of(layout));
        for (var mob : CrowdRoster.mobRows(layout)) {
            var key = CrowdTeams.ObjectKey.of(mob);
            if (!grouped.contains(key) && mobToken(key).equals(token)) return mob;
        }
        return null;
    }

    private static List<double[]> districtRoutePoints(CrowdData.Emitter district, String dimension, String chain) {
        if (!InfoPoints.validChain(chain) || !JurisdictionZones.isJurisdiction(district)) return List.of();
        var owned = new ArrayList<CrowdData.Emitter>();
        for (var row : PathBranches.activeEmitters()) {
            if (!InfoPoints.isWaypoint(row) || !row.enabled || !Objects.equals(dimension, row.dim) || row.a == null) continue;
            if (!chain.equals(InfoPoints.waypointChain(row))) continue;
            if (JurisdictionZones.pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) owned.add(row);
        }
        owned.sort(Comparator.comparingInt(InfoPoints::waypointOrder).thenComparing(row -> row.id));
        var pts = new ArrayList<double[]>(owned.size());
        for (var row : owned) pts.add(new double[]{row.a[0], row.a[1], row.a[2]});
        return List.copyOf(pts);
    }

    private static boolean isDistrictRouteClosed(CrowdData.Emitter district, String dimension, String chain) {
        if (!InfoPoints.validChain(chain) || !JurisdictionZones.isJurisdiction(district)) return false;
        int count = 0;
        boolean closed = false;
        for (var row : PathBranches.activeEmitters()) {
            if (!InfoPoints.isWaypoint(row) || !Objects.equals(dimension, row.dim) || row.a == null) continue;
            if (!chain.equals(InfoPoints.waypointChain(row))) continue;
            if (JurisdictionZones.pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) {
                count++;
                if (InfoPoints.waypointClosed(row)) closed = true;
            }
        }
        return count >= 3 && closed;
    }

    static List<String> districtChains(CrowdData.Emitter district, String dimension) {
        if (!JurisdictionZones.isJurisdiction(district)) return List.of();
        Set<String> letters = new HashSet<>();
        for (var row : PathBranches.activeEmitters()) {
            if (!InfoPoints.isWaypoint(row) || !Objects.equals(dimension, row.dim) || row.a == null) continue;
            if (!JurisdictionZones.pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) continue;
            String chain = InfoPoints.waypointChain(row);
            if (chain != null) letters.add(chain);
        }
        var result = new ArrayList<>(letters);
        result.sort(String::compareTo);
        return List.copyOf(result);
    }

    private static Plan plan(CrowdData.Emitter layout) {
        if (layout == null) return null;
        boolean server = PathBranches.inServerScope();
        long revision = PathBranches.activeRevision();
        if (!server && clientPlanRevision != revision) {
            PLANS.clear();
            clientPlanRevision = revision;
        }
        var plans = server ? SERVER_PLANS : PLANS;
        var cached = plans.get(layout);
        if (cached != null && cached.revision == revision) return cached;

        if (InfoPoints.isPoint(layout)) {
            if (!InfoPoints.isSpawn(layout) || !layout.enabled) return null;
            var district = JurisdictionZones.independentSpawnDistrict(PathBranches.activeEmitters(), layout);
            if (district == null) return null;
            boolean armed = JurisdictionZones.isDistrictArmedSpawn(layout);
            var mode = InfoPoints.spawnMode(layout);
            String chain = InfoPoints.waypointChain(layout);
            List<double[]> route = mode == InfoPoints.SpawnMode.ROUTE ? districtRoutePoints(district, layout.dim, chain) : List.of();
            boolean routeLoop = mode == InfoPoints.SpawnMode.ROUTE && route.size() >= 3
                    && isDistrictRouteClosed(district, layout.dim, chain);
            long sig = mixSpawn(17L, layout);
            for (var row : PathBranches.activeEmitters()) {
                if (!InfoPoints.isWaypoint(row) || !Objects.equals(layout.dim, row.dim) || row.a == null) continue;
                if (JurisdictionZones.pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) {
                    sig = mixWaypoint(sig, row);
                }
            }
            boolean formationTeam = false;
            if (armed) {
                var boundTeam = JurisdictionZones.districtArmedTeam(PathBranches.activeEmitters(), layout);
                if (boundTeam != null) {
                    formationTeam = boundTeam.mode() != null && boundTeam.mode() != CrowdTeams.Mode.WANDER;
                    sig = sig * 31L + (boundTeam.mode() == null ? 0 : boundTeam.mode().ordinal() + 1);
                    sig = sig * 31L + (boundTeam.byObject() ? boundTeam.sizePerCopy() : boundTeam.members());
                    sig = sig * 31L + (boundTeam.byObject() ? boundTeam.copiesCount() : 1);
                    sig = sig * 31L + Objects.hashCode(boundTeam.spacing());
                    sig = sig * 31L + Objects.hashCode(boundTeam.mount());
                }
            }
            var plan = new Plan(revision, sig);
            int total = CrowdRoster.requested(layout);
            double yaw = InfoPoints.yawRadians(layout);
            if (armed || mode == InfoPoints.SpawnMode.IDLE || (mode == InfoPoints.SpawnMode.ROUTE && !route.isEmpty())) {
                double[][] offsets = formationTeam ? null : soloOffsets(total, yaw);
                for (int i = 0; i < total; i++) {
                    double ox = offsets == null ? 0.0 : offsets[i][0];
                    double oz = offsets == null ? 0.0 : offsets[i][1];
                    plan.byIndex.put(i, new Assignment(layout, layout.a[0] + ox, layout.a[1], layout.a[2] + oz,
                            yaw, mode, route, routeLoop, null));
                }
            }
            plans.put(layout, plan);
            return plan;
        }
        if (PathBranches.owner(layout) != layout) return null;

        var bridgeDistrict = JurisdictionZones.bridgeDistrict(PathBranches.activeEmitters(), layout);
        var spawns = new ArrayList<CrowdData.Emitter>();
        long sig = 17L;
        for (var row : PathBranches.activeEmitters()) {
            if (!InfoPoints.isPoint(row) || !Objects.equals(layout.dim, row.dim)) continue;
            if (JurisdictionZones.isDistrictArmedSpawn(row)) continue;
            if (PointCoverage.owner(row) == layout) {
                if (InfoPoints.isSpawn(row) && row.enabled) {
                    spawns.add(row);
                    sig = mixSpawn(sig, row);
                } else if (InfoPoints.isWaypoint(row)) {
                    sig = mixWaypoint(sig, row);
                }
            } else if (bridgeDistrict != null && InfoPoints.isWaypoint(row) && row.a != null
                    && JurisdictionZones.pointInPolygonXZ(bridgeDistrict.polygon, row.a[0], row.a[2])) {
                sig = mixWaypoint(sig, row);
            }
        }
        if (spawns.isEmpty()) {
            var empty = new Plan(revision, 0L);
            plans.put(layout, empty);
            return empty;
        }
        spawns.sort(Comparator.comparing(row -> row.id));

        var plan = new Plan(revision, sig);
        var allTeams = CrowdTeams.of(layout);
        var teamRanges = CrowdRoster.teams(layout);
        int groupTotal = teamRanges.isEmpty() ? 0 : Compat1201.last(teamRanges).end();
        int totalRequested = CrowdRoster.requested(layout);
        int nextRegular = groupTotal;
        Map<CrowdRoster.TeamRange, Integer> teamCursor = new IdentityHashMap<>();
        Map<String, List<double[]>> routeCache = new HashMap<>();

        for (var spawn : spawns) {
            int count = InfoPoints.spawnCount(spawn);
            var mode = InfoPoints.spawnMode(spawn);
            String routeChain = InfoPoints.waypointChain(spawn);
            List<double[]> route = mode == InfoPoints.SpawnMode.ROUTE
                    ? routePoints(layout, spawn.dim, routeChain, routeCache)
                    : List.of();
            boolean routeLoop = mode == InfoPoints.SpawnMode.ROUTE && route.size() >= 3
                    && isClosedChain(layout, spawn.dim, routeChain);
            double yaw = InfoPoints.yawRadians(spawn);
            String target = spawn.spawnTarget;
            if (target == null || target.isEmpty() || "auto".equals(target)) {
                target = nextRegular < totalRequested ? "regular"
                        : !teamRanges.isEmpty() ? teamKey(allTeams, Compat1201.first(teamRanges).team()) : "regular";
            }

            if (target.startsWith("team:") || target.startsWith("team_idx:")) {
                CrowdRoster.TeamRange matched = matchTeamRange(allTeams, teamRanges, target);
                if (matched == null) continue;
                int unitSize = matched.team().byObject() ? matched.team().sizePerCopy() : (matched.end() - matched.first());
                if (unitSize <= 0) continue;
                int cursor = teamCursor.getOrDefault(matched, matched.first());
                for (int copy = 0; copy < count && cursor + unitSize <= matched.end(); copy++) {
                    for (int offset = 0; offset < unitSize; offset++) {
                        int idx = cursor + offset;
                        plan.byIndex.put(idx, new Assignment(spawn, spawn.a[0], spawn.a[1], spawn.a[2],
                                yaw, mode, route, routeLoop, null));
                    }
                    cursor += unitSize;
                }
                teamCursor.put(matched, cursor);
            } else {
                CrowdData.Emitter.MobWeight model = target.startsWith("mob:")
                        ? findMobByToken(layout, target.substring(4)) : null;
                int claimed = Math.max(0, Math.min(count, totalRequested - nextRegular));
                double[][] offsets = soloOffsets(claimed, yaw);
                for (int i = 0; i < claimed; i++) {
                    int idx = nextRegular++;
                    plan.byIndex.put(idx, new Assignment(spawn, spawn.a[0] + offsets[i][0], spawn.a[1],
                            spawn.a[2] + offsets[i][1], yaw, mode, route, routeLoop, model));
                }
            }
        }
        plans.put(layout, plan);
        return plan;
    }

    private static String teamKey(List<CrowdTeams.Team> allTeams, CrowdTeams.Team team) {
        return team.byObject() ? "team:" + CrowdTeams.numberOf(allTeams, team)
                : "team_idx:" + allTeams.indexOf(team);
    }

    private static CrowdRoster.TeamRange matchTeamRange(List<CrowdTeams.Team> allTeams,
                                                        List<CrowdRoster.TeamRange> ranges, String target) {
        for (var range : ranges) {
            if (teamKey(allTeams, range.team()).equals(target)) return range;
        }
        return null;
    }

    private static List<double[]> routePoints(CrowdData.Emitter layout, String dimension, String chain,
                                            Map<String, List<double[]>> cache) {
        if (!InfoPoints.validChain(chain)) return List.of();
        return cache.computeIfAbsent(chain, key -> {
            var rows = waypoints(layout, dimension, key);
            if (!rows.isEmpty()) {
                var points = new ArrayList<double[]>(rows.size());
                for (var row : rows) {
                    if (row.enabled) points.add(new double[]{row.a[0], row.a[1], row.a[2]});
                }
                return List.copyOf(points);
            }
            var district = JurisdictionZones.bridgeDistrict(PathBranches.activeEmitters(), layout);
            return district != null ? districtRoutePoints(district, dimension, key) : List.of();
        });
    }

    private static long mixSpawn(long h, CrowdData.Emitter s) {
        h = h * 31 + s.id.hashCode();
        h = h * 31 + Double.doubleToLongBits(s.a[0]);
        h = h * 31 + Double.doubleToLongBits(s.a[1]);
        h = h * 31 + Double.doubleToLongBits(s.a[2]);
        h = h * 31 + Double.doubleToLongBits(InfoPoints.yawDegrees(s));
        h = h * 31 + Objects.hashCode(s.spawnTarget);
        h = h * 31 + InfoPoints.spawnCount(s);
        h = h * 31 + InfoPoints.spawnMode(s).ordinal();
        h = h * 31 + Objects.hashCode(s.waypointChain);
        return h;
    }

    private static double[][] soloOffsets(int count, double yaw) {
        var result = new double[count][2];
        if (count <= 1) return result;
        double spacing = .78;
        int cols = count <= 3 ? count : Math.min(6, (int)Math.ceil(Math.sqrt(count)));
        int rows = (count + cols - 1) / cols;
        double[] across = new double[count], ahead = new double[count];
        double sumAcross = 0, sumAhead = 0;
        for (int i = 0; i < count; i++) {
            int row = i / cols, col = i % cols;
            int inRow = row == rows - 1 ? count - row * cols : cols;
            across[i] = (col - (inRow - 1) * .5) * spacing;
            ahead[i] = ((rows - 1) * .5 - row) * spacing;
            sumAcross += across[i];
            sumAhead += ahead[i];
        }
        double meanAcross = sumAcross / count, meanAhead = sumAhead / count;
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        for (int i = 0; i < count; i++) {
            double a = across[i] - meanAcross, f = ahead[i] - meanAhead;
            result[i][0] = a * cos + f * sin;
            result[i][1] = f * cos - a * sin;
        }
        return result;
    }

    private static long mixWaypoint(long h, CrowdData.Emitter w) {
        h = h * 31 + w.id.hashCode();
        h = h * 31 + (w.enabled ? 1 : 0);
        h = h * 31 + (InfoPoints.waypointClosed(w) ? 1 : 0);
        h = h * 31 + Double.doubleToLongBits(w.a[0]);
        h = h * 31 + Double.doubleToLongBits(w.a[1]);
        h = h * 31 + Double.doubleToLongBits(w.a[2]);
        h = h * 31 + Objects.hashCode(w.waypointChain);
        h = h * 31 + InfoPoints.waypointOrder(w);
        return h;
    }
}
