package dev.bustling;

import java.io.IOException;
import java.io.Reader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.stream.Collectors;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.fabricmc.loader.api.FabricLoader;

/** Local world-panel preferences. No setting here is included in server metadata. */
public final class WorldSystem {
    public static boolean enabled = true;
    public static boolean useEmitterCounts = true;
    public static boolean shadows = false;
    public static boolean activeEnabled = true;
    public static boolean environmentEnabled = true;
    private static final boolean DEFAULT_AVOIDANCE = true;
    private static final int DEFAULT_PLAYER_RADIUS = 6;
    public static boolean avoidBlocks = DEFAULT_AVOIDANCE, avoidPlayers = DEFAULT_AVOIDANCE;
    public static int playerRadius = DEFAULT_PLAYER_RADIUS;
    public static int maxTotal = 512;
    public static int activeRadius = 12;
    public static int visibleRadius = 160;
    public static int navigationBudget = 1;
    public static boolean footsteps = false;
    public static boolean showEquipment = true;
    public static boolean ragdollCombat = false;
    public static boolean ragdollDismember;
    static boolean mayManageRagdolls;
    static boolean localWorld;
    private static boolean localRagdolls;
    static final EnumSet<CrowdSettings.Field> copyFields = CrowdSettings.copyOptions();
    public static double standingFraction = .35;
    static int detailRange = 32; // Zero preserves full detail throughout the visible range.
    public static final double DEFAULT_STANDING_FRACTION = .35;
    public static final int MAX_ACTIVE_RADIUS = 96;
    private static final int CIRCULAR_ACTIVE_RADIUS = 64;
    public static final int MIN_VISIBLE_RADIUS = 64;
    public static final int MAX_VISIBLE_RADIUS = 512;
    public static final int MAX_NAVIGATION_BUDGET = 4;
    public static final int MAX_PLAYER_RADIUS = 30;
    public static final int MAX_TOTAL = 1_000_000;

    /** Installed by client init; item/registry classes stay safe on dedicated servers. */
    public static Runnable onRuntimeReset;
    public static Runnable onRagdollDisabled;
    public static java.util.function.Consumer<Boolean> onRagdollCombatToggled;
    public static volatile boolean serverComputeActive;

    static {
        PathBranches.clientSignature = CrowdFlow::signature;
        PathBranches.clientRevision = WorldSystem::allocationRevision;
        CrowdRoster.clientCompatDisabled = WorldSystem::isCompatDisabled;
    }
    private static final java.util.Set<String> DISABLED_COMPAT = new java.util.HashSet<>();
    private static boolean loaded;
    private static boolean appliedEnabled = enabled;
    private static final EnvironmentPopulation ENVIRONMENT = new EnvironmentPopulation();
    private static final java.util.EnumMap<EnvironmentPopulation.Condition, Integer> ENVIRONMENT_PERCENT =
            new java.util.EnumMap<>(EnvironmentPopulation.Condition.class);
    private static ClientLevel environmentWorld;
    private static long environmentTick;
    private static ClientLevel allocationWorld;
    private static long allocationTick = Long.MIN_VALUE;
    private static final List<CrowdData.Emitter> GROUPS = new ArrayList<>();
    private static final Map<CrowdData.Emitter, Integer> ALLOCATION = new IdentityHashMap<>();
    private static long requestedTotal, formationTotal;
    private static long plannedTotal = -1;
    private static PerformancePreset preset;
    private static Preferences custom;

    private record Preferences(boolean enabled, boolean useEmitterCounts, boolean shadows, boolean activeEnabled,
                               boolean environmentEnabled, boolean avoidBlocks, boolean avoidPlayers, boolean footsteps,
                               int maxTotal, int activeRadius, int visibleRadius, int navigationBudget, double standingFraction, int detailRange) {
        static Preferences capture() {
            return new Preferences(WorldSystem.enabled, WorldSystem.useEmitterCounts, WorldSystem.shadows,
                    WorldSystem.activeEnabled, WorldSystem.environmentEnabled, WorldSystem.avoidBlocks, WorldSystem.avoidPlayers,
                    WorldSystem.footsteps, WorldSystem.maxTotal, WorldSystem.activeRadius, WorldSystem.visibleRadius,
                    WorldSystem.navigationBudget, WorldSystem.standingFraction, WorldSystem.detailRange);
        }

        void apply() {
            WorldSystem.enabled = enabled;
            WorldSystem.useEmitterCounts = useEmitterCounts;
            WorldSystem.shadows = shadows;
            WorldSystem.activeEnabled = activeEnabled;
            WorldSystem.environmentEnabled = environmentEnabled;
            WorldSystem.avoidBlocks = avoidBlocks;
            WorldSystem.avoidPlayers = avoidPlayers;
            WorldSystem.footsteps = footsteps;
            WorldSystem.maxTotal = maxTotal;
            WorldSystem.activeRadius = activeRadius;
            WorldSystem.visibleRadius = visibleRadius;
            WorldSystem.navigationBudget = navigationBudget;
            WorldSystem.standingFraction = standingFraction;
            WorldSystem.detailRange = detailRange;
        }
    }

    private WorldSystem() {}

    public static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("bustling-world.properties");
    }

    public static void normalize() {
        playerRadius = Java17.clamp(playerRadius, -MAX_PLAYER_RADIUS, MAX_PLAYER_RADIUS);
        activeRadius = Math.max(1, Math.min(MAX_ACTIVE_RADIUS, activeRadius));
        visibleRadius = Java17.clamp(visibleRadius, MIN_VISIBLE_RADIUS, MAX_VISIBLE_RADIUS);
        navigationBudget = Java17.clamp(navigationBudget, 1, MAX_NAVIGATION_BUDGET);
        maxTotal = Math.max(0, Math.min(MAX_TOTAL, maxTotal));
        standingFraction = Double.isFinite(standingFraction)
                ? Math.max(0, Math.min(1, standingFraction)) : .35;
    }

    static int playerInfluenceRadius() {
        return avoidPlayers ? (playerRadius < 0 ? Math.max(2, -playerRadius) : playerRadius) : 0;
    }

    static PerformancePreset performancePreset() { return preset; }

    static void togglePreset(PerformancePreset next) {
        if (next == preset) {
            if (custom == null) return;
            custom.apply();
            custom = null;
            preset = null;
        } else applyPreset(next);
        save();
    }

    private static void applyPreset(PerformancePreset next) {
        if (custom == null) {
            normalize();
            custom = Preferences.capture();
        }
        preset = next;
        new Preferences(true, false, next.shadows, true, true, true, true, next.footsteps,
                next.count, next.radius, next.visibleRadius, next.budget, next.standing, next.detailRange).apply();
    }

    private static boolean bool(Properties p, String name, boolean fallback) {
        String value = p.getProperty("worldSystem." + name);
        if (value == null) return fallback;
        if (value.trim().equalsIgnoreCase("true")) return true;
        if (value.trim().equalsIgnoreCase("false")) return false;
        return fallback;
    }

    private static int integer(Properties p, String name, int fallback) {
        try { return Integer.parseInt(p.getProperty("worldSystem." + name, "").trim()); }
        catch (NumberFormatException bad) { return fallback; }
    }

    public static void load() {
        if (loaded) return;
        loaded = true;
        Path path = file();
        boolean migrateSeats = false;
        if (Files.exists(path)) {
            Properties p = new Properties();
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                p.load(reader);
                enabled = bool(p, "enabled", enabled);
                localRagdolls = bool(p, "localRagdolls", false);
                useEmitterCounts = bool(p, "useEmitterCounts", useEmitterCounts);
                shadows = bool(p, "shadows", shadows);
                activeEnabled = bool(p, "activeEnabled", activeEnabled);
                environmentEnabled = bool(p, "environmentEnabled", true);
                for (var condition : EnvironmentPopulation.Condition.values()) {
                    ENVIRONMENT_PERCENT.put(condition, Java17.clamp(integer(p, "environment." + condition.key(), condition.defaultPercent), 0, 100));
                }
                String fullSeats = p.getProperty("worldSystem.fullHeightSeatBlocks");
                String halfSeats = p.getProperty("worldSystem.halfHeightSeatBlocks");
                CrowdSeat.load(p.getProperty("worldSystem.seatBlocks", ""), fullSeats, halfSeats, integer(p, "seatChance", 20));
                UmbrellaStyle.load(integer(p, "umbrellaChance", UmbrellaStyle.DEFAULT_PERCENT), p.getProperty("worldSystem.umbrella.standard.colors"));
                migrateSeats = fullSeats == null && halfSeats == null;
                avoidBlocks = bool(p, "avoidBlocks", avoidBlocks);
                avoidPlayers = bool(p, "avoidPlayers", avoidPlayers);
                playerRadius = integer(p, "playerRadius", playerRadius);
                maxTotal = integer(p, "maxTotal", maxTotal);
                activeRadius = integer(p, "activeRadius", activeRadius);
                visibleRadius = integer(p, "visibleRadius", visibleRadius);
                navigationBudget = integer(p, "navigationBudget", 1);
                footsteps = bool(p, "footsteps", false);
                showEquipment = bool(p, "showEquipment", true);
                var disabled = java.util.Arrays.asList(p.getProperty("copyTool.disabledFields", "").split(","));
                copyFields.removeIf(field -> disabled.contains(field.name()));
                DISABLED_COMPAT.clear();
                for (String token : p.getProperty("worldSystem.disabledCompat", "").split(",")) {
                    String trimmed = token.trim();
                    if (!trimmed.isEmpty()) DISABLED_COMPAT.add(trimmed);
                }
                LayoutFilter.load(p.getProperty("tool.hiddenLayoutTypes", ""));
                try { standingFraction = Double.parseDouble(p.getProperty("worldSystem.standingFraction", Double.toString(standingFraction))); }
                catch (NumberFormatException bad) { standingFraction = .35; }
                detailRange = switch (integer(p, "detailRange", 32)) { case 0 -> 0; case 16 -> 16; default -> 32; };
                var storedPreset = PerformancePreset.read(p.getProperty("worldSystem.performancePreset", ""));
                if (storedPreset != null) applyPreset(storedPreset);
            } catch (IOException | IllegalArgumentException bad) {
                System.getLogger("Bustling").log(System.Logger.Level.WARNING,
                        "Could not read local world-panel settings: " + bad);
            }
        }
        normalize();
        appliedEnabled = enabled;
        invalidate();
        if (!Files.exists(path) || migrateSeats) save();
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        save();
    }

    /** Global overrides are locked while the original region/path counts are selected. */
    public static void setMaxTotal(int value) {
        if (useEmitterCounts || preset != null) return;
        maxTotal = value;
        save();
    }

    public static void setStandingFraction(double value) {
        if (useEmitterCounts || preset != null) return;
        standingFraction = value;
        save();
    }

    public static void setRagdollCombat(boolean value) {
        if (localWorld) {
            localRagdolls = value;
            applyCombat(value);
            save();
        } else if (serverComputeActive && mayManageRagdolls && onRagdollCombatToggled != null) {
            onRagdollCombatToggled.accept(value);
        }
    }

    static void applyRagdollState(boolean value, boolean mayManage) {
        if (localWorld) return;
        mayManageRagdolls = serverComputeActive && mayManage;
        applyCombat(serverComputeActive && value);
    }

    static void setLocalWorld(boolean local) {
        if (localWorld == local) return;
        localWorld = local;
        serverComputeActive = false;
        mayManageRagdolls = false;
        applyCombat(local && localRagdolls);
    }

    private static void applyCombat(boolean active) {
        boolean disabling = ragdollCombat && !active;
        ragdollDismember = ragdollCombat = active;
        if (disabling && onRagdollDisabled != null) onRagdollDisabled.run();
    }

    public static boolean isCompatDisabled(String modId) {
        return modId != null && DISABLED_COMPAT.contains(modId);
    }

    public static boolean toggleCompat(String modId) {
        if (modId == null || modId.isBlank()) return true;
        if (DISABLED_COMPAT.contains(modId)) DISABLED_COMPAT.remove(modId);
        else DISABLED_COMPAT.add(modId);
        save();
        return !DISABLED_COMPAT.contains(modId);
    }

    /** Original mode has no per-emitter standing setting, so it uses the neutral default. */
    public static double effectiveStandingFraction() {
        if (useEmitterCounts) return DEFAULT_STANDING_FRACTION;
        return Double.isFinite(standingFraction)
                ? Math.max(0, Math.min(1, standingFraction)) : DEFAULT_STANDING_FRACTION;
    }

    static EnumSet<CrowdSettings.Field> disabledCopyFields() {
        var disabled = CrowdSettings.copyOptions();
        disabled.removeAll(copyFields);
        return disabled;
    }

    /** Restore and persist local defaults in one transaction. */
    public static void resetDefaults() {
        preset = null;
        detailRange = 32;
        custom = null;
        enabled = true;
        useEmitterCounts = true;
        shadows = false;
        activeEnabled = true;
        environmentEnabled = true;
        avoidBlocks = avoidPlayers = DEFAULT_AVOIDANCE;
        playerRadius = DEFAULT_PLAYER_RADIUS;
        maxTotal = 512;
        activeRadius = 12;
        visibleRadius = 160;
        navigationBudget = 1;
        footsteps = false;
        showEquipment = true;
        localRagdolls = false;
        if (localWorld) applyCombat(false);
        DISABLED_COMPAT.clear();
        standingFraction = DEFAULT_STANDING_FRACTION;
        ENVIRONMENT_PERCENT.clear();
        CrowdSeat.load("", "", "", 20);
        UmbrellaStyle.load(UmbrellaStyle.DEFAULT_PERCENT, null);
        LayoutFilter.reset();
        save();
    }

    public static void save() {
        normalize();
        boolean reset = appliedEnabled != enabled;
        appliedEnabled = enabled;
        invalidate();
        if (reset && onRuntimeReset != null) onRuntimeReset.run();
        Preferences stored = custom == null ? Preferences.capture() : custom;
        String text = "# Bustling client-local world panel; restart the client after editing this file.\n"
                + "# These preferences are never sent to the server.\n"
                + "# Values below are the retained custom settings. A preset overrides them while selected.\n"
                + "worldSystem.detailRange=" + stored.detailRange + "\n"
                + "worldSystem.performancePreset=" + (preset == null ? "custom" : preset.key()) + "\n"
                + "worldSystem.enabled=" + stored.enabled + "\n"
                + "# Original-count mode locks global maxTotal and standingFraction overrides.\n"
                + "worldSystem.useEmitterCounts=" + stored.useEmitterCounts + "\n"
                + "# maxTotal applies only when useEmitterCounts=false; 0 hides all crowds.\n"
                + "worldSystem.maxTotal=" + stored.maxTotal + "\n"
                + "# Active simulation radius: 1..64 blocks, measured from the local player.\n"
                + "worldSystem.activeEnabled=" + stored.activeEnabled + "\n"
                + "worldSystem.activeRadius=" + stored.activeRadius + "\n"
                + "worldSystem.visibleRadius=" + stored.visibleRadius + "\n"
                + "# Local collision budget multiplier: 1..4. Higher settings use more CPU.\n"
                + "worldSystem.navigationBudget=" + stored.navigationBudget + "\n"
                + "worldSystem.footsteps=" + stored.footsteps + "\n"
                + "worldSystem.localRagdolls=" + localRagdolls + "\n"
                + "worldSystem.showEquipment=" + showEquipment + "\n"
                + "worldSystem.disabledCompat=" + String.join(",", DISABLED_COMPAT) + "\n"
                + "tool.hiddenLayoutTypes=" + LayoutFilter.hidden() + "\n"
                + "copyTool.disabledFields=" + disabledCopyFields().stream().map(Enum::name)
                        .collect(Collectors.joining(",")) + "\n"
                + "# Scale the planned population with daylight and local precipitation.\n"
                + "worldSystem.environmentEnabled=" + stored.environmentEnabled + "\n"
                + java.util.Arrays.stream(EnvironmentPopulation.Condition.values()).map(condition ->
                        "worldSystem.environment." + condition.key() + "=" + environmentPercent(condition) + "\n")
                        .collect(Collectors.joining())
                + "# Comma-separated block IDs for full-height and half-height seats. Half-height takes priority for duplicate IDs.\n"
                + "worldSystem.fullHeightSeatBlocks=" + CrowdSeat.blockIds(CrowdSeat.Height.FULL) + "\n"
                + "worldSystem.halfHeightSeatBlocks=" + CrowdSeat.blockIds(CrowdSeat.Height.HALF) + "\n"
                + "worldSystem.umbrellaChance=" + UmbrellaStyle.percent + "\n"
                + "worldSystem.umbrella.standard.colors=" + UmbrellaStyle.palette() + "\n"
                + "worldSystem.seatChance=" + CrowdSeat.chance() + "\n"
                + "# Shadows are off by default. Shader packs control their final appearance.\n"
                + "worldSystem.shadows=" + stored.shadows + "\n"
                + "worldSystem.avoidBlocks=" + stored.avoidBlocks + "\n"
                + "worldSystem.avoidPlayers=" + stored.avoidPlayers + "\n"
                + "# Player radius: positive avoids, negative approaches, 0 disables interaction.\n"
                + "worldSystem.playerRadius=" + playerRadius + "\n"
                + "# Custom-mode standing share: 0..1; preserved but inactive in original-count mode.\n"
                + "# Original-count mode uses the fixed neutral standing share 0.35.\n"
                + "worldSystem.standingFraction=" + stored.standingFraction + "\n";
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temporary, text, StandardCharsets.UTF_8);
            try { Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unavailable) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException bad) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING,
                    "Could not save local world-panel settings: " + bad);
        }
    }

    public static void invalidate() {
        allocationRevision++;
        PathBranches.invalidate();
        allocationTick = Long.MIN_VALUE;
        allocationWorld = null;
        GROUPS.clear();
        ALLOCATION.clear();
    }

    private static long allocationRevision;

    static long allocationRevision() {
        return allocationRevision;
    }

    public static void resetEnvironment() {
        environmentWorld = null;
    }

    static boolean viewPrioritizedActivity() {
        return activeRadius > CIRCULAR_ACTIVE_RADIUS;
    }

    public static boolean active(double x, double y, double z) {
        if (!enabled || !activeEnabled) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        double dx = x - mc.player.getX(), dy = y - mc.player.getY(), dz = z - mc.player.getZ();
        int radius = Math.max(1, Math.min(MAX_ACTIVE_RADIUS, activeRadius));
        return dx * dx + dy * dy + dz * dz <= (double) radius * radius;
    }

    public static boolean standing(CrowdData.Emitter emitter, int index) {
        return BehaviorRules.standing(emitter, index, effectiveStandingFraction());
    }

    private record Share(CrowdData.Emitter emitter, int count, long remainder) {
        static Share of(CrowdData.Emitter emitter, int requested, long limit, long total) {
            if (limit <= Long.MAX_VALUE / requested) {
                long scaled = limit * requested;
                return new Share(emitter, (int) (scaled / total), scaled % total);
            }
            BigInteger scaled = BigInteger.valueOf(limit).multiply(BigInteger.valueOf(requested));
            BigInteger[] share = scaled.divideAndRemainder(BigInteger.valueOf(total));
            return new Share(emitter, share[0].intValueExact(), share[1].longValueExact());
        }
    }

    private static double environmentTarget(ClientLevel level) {
        var dimension = level.dimensionType();
        if (!environmentEnabled || !dimension.hasSkyLight()) return 1.0;
        double daylight = dimension.hasFixedTime() ? 1.0 : EnvironmentPopulation.daylight(level.getDayTime(),
                environmentRatio(EnvironmentPopulation.Condition.DAWN), environmentRatio(EnvironmentPopulation.Condition.DAY),
                environmentRatio(EnvironmentPopulation.Condition.DUSK), environmentRatio(EnvironmentPopulation.Condition.NIGHT));
        double clear = environmentRatio(EnvironmentPopulation.Condition.CLEAR);
        float rain = level.getRainLevel(1.0f);
        var player = Minecraft.getInstance().player;
        if (rain <= 0 || player == null || !level.hasChunkAt(player.blockPosition())) return daylight * clear;
        BlockPos surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, player.blockPosition());
        double wetRatio = switch (level.getBiome(surface).value().getPrecipitationAt(surface)) {
            case RAIN -> environmentRatio(EnvironmentPopulation.Condition.RAIN);
            case SNOW -> environmentRatio(EnvironmentPopulation.Condition.SNOW);
            case NONE -> clear;
        };
        return daylight * EnvironmentPopulation.precipitation(rain, clear, wetRatio);
    }

    static int environmentPercent(EnvironmentPopulation.Condition condition) {
        return ENVIRONMENT_PERCENT.getOrDefault(condition, condition.defaultPercent);
    }

    static void setEnvironmentPercent(EnvironmentPopulation.Condition condition, int percent) {
        ENVIRONMENT_PERCENT.put(condition, Java17.clamp(percent, 0, 100));
        save();
    }

    static void resetEnvironmentPercentages() {
        ENVIRONMENT_PERCENT.clear();
        save();
    }

    private static double environmentRatio(EnvironmentPopulation.Condition condition) {
        return environmentPercent(condition) / 100.0;
    }

    private static double environmentRatio(ClientLevel level, long tick) {
        if (environmentWorld != level) {
            environmentWorld = level;
            environmentTick = tick;
            ENVIRONMENT.reset(environmentTarget(level));
        } else if (environmentTick != tick) {
            ENVIRONMENT.advance(environmentTarget(level), Math.max(1, tick - environmentTick));
            environmentTick = tick;
        }
        return ENVIRONMENT.ratio();
    }

    public static int environmentPercent() {
        ClientLevel level = Minecraft.getInstance().level;
        return !enabled || level == null ? 100 : (int) Math.round(100 * environmentRatio(level, level.getGameTime()));
    }

    /** Total planned display population for the panel, excluding other dimensions. */
    public static long totalPlanned() {
        ClientLevel level = Minecraft.getInstance().level;
        if (!enabled || level == null) return 0;
        if (serverComputeActive) return CrowdNavigation.serverAllocatedTotal();
        updateAllocation(level);
        return plannedTotal;
    }

    /** Deterministic proportional cap across enabled groups in the current dimension. */
    public static int count(CrowdData.Emitter emitter) {
        if (!enabled || emitter == null || !emitter.enabled || CrowdRoster.requested(emitter) <= 0) return 0;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return 0;
        if (serverComputeActive) return CrowdNavigation.serverAllocatedCount(emitter);
        updateAllocation(level);
        return ALLOCATION.getOrDefault(emitter, 0);
    }

    private static void updateAllocation(ClientLevel level) {
        long tick = level.getGameTime();
        if (allocationWorld != level) {
            allocationWorld = level;
            allocationTick = Long.MIN_VALUE;
            plannedTotal = -1;
            requestedTotal = formationTotal = 0;
            GROUPS.clear();
            String dimension = level.dimension().location().toString();
            for (CrowdData.Emitter e : CrowdData.EMITTERS) {
                if (e == null || !e.enabled || NodeGeometry.openBoundary(e) || NodeGeometry.inverted(e)) continue;
                int requested = CrowdRoster.requested(e);
                if (requested == 0) continue;
                if (e.subLevel != null && !DiffuserData.isDiffuser(e)) continue;
                boolean legacyDimension = useEmitterCounts && (e.dim == null || e.dim.isBlank());
                if (!legacyDimension && !dimension.equals(e.dim)) continue;
                if (e.isLine() && (e.path == null || e.path.size() < 2)) continue;
                if (e.subLevel == null && !SablePlots.validSpace(level, e, null)) continue;
                GROUPS.add(e);
                requestedTotal += requested;
                formationTotal += CrowdRoster.formationCount(e);
            }
        }
        if (allocationTick == tick) return;
        allocationTick = tick;
        long baseline = useEmitterCounts ? requestedTotal : Math.min(requestedTotal, Java17.clamp(maxTotal, 0, MAX_TOTAL));
        long reserved = Math.min(baseline, formationTotal);
        long ambient = Math.round((baseline - reserved) * environmentRatio(level, tick));
        long limit = reserved + ambient;
        if (limit == plannedTotal) return;
        plannedTotal = limit;
        ALLOCATION.clear();
        if (limit == 0) return;
        if (limit == requestedTotal) {
            for (CrowdData.Emitter emitter : GROUPS) ALLOCATION.put(emitter, CrowdRoster.requested(emitter));
            return;
        }

        allocateShares(reserved, formationTotal, true);
        allocateShares(ambient, requestedTotal - formationTotal, false);
    }

    private static void allocateShares(long limit, long total, boolean formations) {
        if (limit == 0) return;
        List<Share> shares = new ArrayList<>(GROUPS.size());
        long used = 0;
        for (CrowdData.Emitter emitter : GROUPS) {
            int members = CrowdRoster.formationCount(emitter);
            int requested = formations ? members : CrowdRoster.requested(emitter) - members;
            if (requested == 0) continue;
            Share share = Share.of(emitter, requested, limit, total);
            shares.add(share);
            if (share.count() > 0) ALLOCATION.merge(emitter, share.count(), Integer::sum);
            used += share.count();
        }
        shares.sort(Comparator.comparingLong(Share::remainder).reversed()
                .thenComparing(share -> share.emitter().id == null ? "" : share.emitter().id));
        for (int i = 0; i < limit - used; i++) {
            Share share = shares.get(i);
            ALLOCATION.merge(share.emitter(), 1, Integer::sum);
        }
    }
}
