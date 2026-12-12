package dev.bustling;

import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.biome.Biome.Precipitation;
import net.minecraft.world.level.dimension.DimensionType;

public final class EnvironmentPopulationRegression {
    private static final Minecraft CLIENT = Minecraft.getInstance();

    public static void main(String[] args) throws Exception {
        if (args.length != 0 && args[0].startsWith("preset")) {
            presets(args[0].equals("preset-reload"));
            return;
        }
        if (args.length != 0) {
            WorldSystem.load();
            WorldSystem.setLocalWorld(true);
            require(WorldSystem.ragdollCombat && !WorldSystem.serverComputeActive, "local ragdolls survive restart");
            require(UmbrellaStyle.percent == 73 && UmbrellaStyle.palette().equals("navy,plum"), "umbrella settings survived restart");
            require(!WorldSystem.environmentEnabled, "disabled setting survived restart");
            require(WorldSystem.navigationBudget == 4 && WorldSystem.footsteps && !WorldSystem.showEquipment, "render preferences survive restart");
            return;
        }
        umbrellas();
        activityLimit();
        curves();
        allocation();
        ragdollModes();
        System.out.println("PASS daylight and weather curves, easing, local caps and settings");
    }

    private static void ragdollModes() {
        int[] requests = {0};
        WorldSystem.onRagdollCombatToggled = enabled -> requests[0]++;
        WorldSystem.setLocalWorld(true);
        WorldSystem.setRagdollCombat(true);
        WorldSystem.applyRagdollState(false, false);
        require(WorldSystem.ragdollCombat && !WorldSystem.serverComputeActive && requests[0] == 0,
                "local ragdolls ignore server state and send no toggle");
        WorldSystem.setRagdollCombat(false);
        require(!WorldSystem.ragdollCombat, "local toggle disables immediately");
        WorldSystem.setRagdollCombat(true);
        WorldSystem.setLocalWorld(false);
        WorldSystem.setRagdollCombat(true);
        require(!WorldSystem.ragdollCombat && requests[0] == 0, "joining multiplayer clears local combat");
        WorldSystem.serverComputeActive = true;
        WorldSystem.applyRagdollState(false, true);
        WorldSystem.setRagdollCombat(true);
        require(!WorldSystem.ragdollCombat && requests[0] == 1, "shared toggle waits for server acknowledgement");
        WorldSystem.applyRagdollState(true, false);
        WorldSystem.setRagdollCombat(false);
        require(WorldSystem.ragdollCombat && requests[0] == 1, "shared permission is enforced");
        WorldSystem.serverComputeActive = false;
        WorldSystem.applyRagdollState(false, false);
        WorldSystem.setLocalWorld(true);
        require(WorldSystem.ragdollCombat && !WorldSystem.serverComputeActive, "singleplayer restores local setting");
    }

    private static void umbrellas() {
        UmbrellaStyle.load(100, null);
        require(UmbrellaStyle.colors.size() == 6, "old configs have the default canopy and all colors");
        int min = 100, max = 0, count = 0;
        for (int i = 0; i < 1000; i++) {
            long seed = UmbrellaStyle.seed("plaza", i);
            require(UmbrellaStyle.selected(seed), "100% selects everyone");
            min = Math.min(min, UmbrellaStyle.delay(seed));
            max = Math.max(max, UmbrellaStyle.delay(seed));
        }
        require(min == 4 && max == 52, "members stagger across the reaction window");
        UmbrellaStyle.load(60, "plum");
        for (int i = 0; i < 1000; i++) {
            long seed = UmbrellaStyle.seed("plaza", i);
            if (UmbrellaStyle.selected(seed)) count++;
            require(UmbrellaStyle.color(seed) == UmbrellaStyle.Color.PLUM, "canopy subset respected");
        }
        require(count > 540 && count < 660, "mixed crowd approximates the requested share");
        UmbrellaStyle.load(0, null);
        require(!UmbrellaStyle.selected(0), "zero disables umbrellas");
        UmbrellaStyle.load(100, "");
        require(!UmbrellaStyle.selected(0), "empty palette disables umbrellas");
        near(UmbrellaStyle.arm(0), 0);
        near(UmbrellaStyle.canopy(.3f), 0);
        near(UmbrellaStyle.arm(.6f), 1);
        near(UmbrellaStyle.canopy(1), 1);
        require(UmbrellaStyle.arm(.5f) > UmbrellaStyle.canopy(.5f), "lift before unfurling");
        var motion = new UmbrellaStyle.Motion();
        motion.target(true, 100, 8);
        near(motion.blend(108), 0);
        near(motion.blend(116), .5);
        motion.target(false, 116, 0);
        near(motion.blend(116), .5);
        near(motion.blend(124), 0);
        motion.target(true, 124, 4);
        near(motion.blend(144), 1);
    }

    private static void activityLimit() {
        WorldSystem.activeRadius = 64;
        require(!WorldSystem.viewPrioritizedActivity(), "64 uses circular activity");
        WorldSystem.activeRadius = 65;
        require(WorldSystem.viewPrioritizedActivity(), "65 switches to camera activity");
        WorldSystem.activeRadius = 110;
        WorldSystem.normalize();
        require(WorldSystem.activeRadius == 96, "96 is the maximum active distance");
        WorldSystem.activeRadius = 12;
    }

    private static void presets(boolean reloaded) {
        WorldSystem.load();
        if (reloaded) {
            require(WorldSystem.performancePreset() == PerformancePreset.QUALITY && WorldSystem.detailRange == 0 && WorldSystem.shadows,
                    "selected quality preset survived restart");
            require(WorldSystem.activeRadius == 64 && WorldSystem.visibleRadius == 384 && WorldSystem.maxTotal == 1024 && WorldSystem.navigationBudget == 4,
                    "quality settings applied after load");
            WorldSystem.togglePreset(PerformancePreset.QUALITY);
            require(WorldSystem.performancePreset() == null && WorldSystem.detailRange == 16 && !WorldSystem.avoidPlayers && !WorldSystem.enabled
                    && WorldSystem.activeRadius == 19 && WorldSystem.visibleRadius == 310 && WorldSystem.maxTotal == 813 && WorldSystem.navigationBudget == 3
                    && WorldSystem.playerRadius == -14, "custom settings restore after restart and retain live interaction radius");
            near(WorldSystem.standingFraction, .27);
            System.out.println("PASS performance presets round trip and retain custom settings");
            return;
        }
        WorldSystem.enabled = false;
        WorldSystem.avoidPlayers = false;
        WorldSystem.activeRadius = 19;
        WorldSystem.visibleRadius = 310;
        WorldSystem.maxTotal = 813;
        WorldSystem.navigationBudget = 3;
        WorldSystem.standingFraction = .27;
        WorldSystem.detailRange = 16;
        WorldSystem.save();
        WorldSystem.togglePreset(PerformancePreset.PERFORMANCE);
        require(WorldSystem.enabled && WorldSystem.avoidPlayers && !WorldSystem.shadows && !WorldSystem.footsteps
                && WorldSystem.detailRange == 16 && WorldSystem.activeRadius == 12 && WorldSystem.visibleRadius == 96 && WorldSystem.maxTotal == 192 && WorldSystem.navigationBudget == 1,
                "performance applies the lowest limits");
        WorldSystem.playerRadius = -14;
        WorldSystem.save();
        WorldSystem.togglePreset(PerformancePreset.BALANCED);
        require(WorldSystem.detailRange == 32 && WorldSystem.activeRadius == 24 && WorldSystem.visibleRadius == 192 && WorldSystem.maxTotal == 512 && WorldSystem.navigationBudget == 2
                && WorldSystem.footsteps && WorldSystem.playerRadius == -14, "balanced applies without changing interaction radius");
        WorldSystem.togglePreset(PerformancePreset.QUALITY);
        WorldSystem.setStandingFraction(.9);
        near(WorldSystem.standingFraction, .20);
    }

    private static void curves() {
        near(EnvironmentPopulation.daylight(0), 0.7);
        near(EnvironmentPopulation.daylight(6000), 1);
        near(EnvironmentPopulation.daylight(18000), 0.4);
        near(EnvironmentPopulation.daylight(24000), EnvironmentPopulation.daylight(0));
        require(Math.abs(EnvironmentPopulation.daylight(-1) - EnvironmentPopulation.daylight(0)) < .001,
                "dawn is continuous at midnight tick wrap");
        near(EnvironmentPopulation.precipitation(0, .5), 1);
        near(EnvironmentPopulation.precipitation(.5, .5), .75);
        near(EnvironmentPopulation.precipitation(1, .7), .7);
        near(EnvironmentPopulation.precipitation(1, .5), .5);

        EnvironmentPopulation filtered = new EnvironmentPopulation();
        filtered.advance(.2, 1);
        double firstDrop = 1 - filtered.ratio();
        require(firstDrop > 0 && firstDrop < .01, "gradual departure from full population");
        double previous = filtered.ratio();
        filtered.advance(.2, 1);
        require(previous - filtered.ratio() > firstDrop, "eases into the decrease");
        for (int i = 0; i < 180; i++) {
            previous = filtered.ratio();
            filtered.advance(.2, 1);
            require(filtered.ratio() <= previous + 1e-10, "monotonic decrease for a fixed target");
        }
        near(filtered.ratio(), .2);
        for (int i = 0; i < 180; i++) {
            previous = filtered.ratio();
            filtered.advance(1, 1);
            require(filtered.ratio() >= previous - 1e-10, "monotonic recovery for a fixed target");
        }
        near(filtered.ratio(), 1);

        EnvironmentPopulation everyTick = new EnvironmentPopulation();
        EnvironmentPopulation skipped = new EnvironmentPopulation();
        for (int i = 0; i < 37; i++) everyTick.advance(.4, 1);
        skipped.advance(.4, 37);
        near(everyTick.ratio(), skipped.ratio());
    }

    private static void allocation() throws Exception {
        Files.createDirectories(WorldSystem.file().getParent());
        Files.writeString(WorldSystem.file(), "worldSystem.activeRadius=24\n");
        WorldSystem.load();
        require(WorldSystem.activeRadius == 24 && WorldSystem.environmentEnabled, "default on for an old config");
        require(WorldSystem.navigationBudget == 1 && !WorldSystem.footsteps, "old settings get budget and audio defaults");

        CrowdData.Emitter area = emitter("a", "region", 59, "minecraft:overworld");
        CrowdData.Emitter diffuser = emitter("b", "diffuser", 41, "minecraft:overworld");
        emitter("outside", "region", 500, "minecraft:the_nether");
        emitter("draft", "line", 50, "minecraft:overworld");
        emitter("disabled", "region", 50, "minecraft:overworld").enabled = false;

        ClientLevel level = CLIENT.level;
        require(WorldSystem.totalPlanned() == 100, "sunny daytime uses the configured total");
        level.dayTime = 18000;
        level.gameTime++;
        require(WorldSystem.totalPlanned() > 40, "time jump eases toward night");
        require(settle(level) == 40, "night budget");
        require(WorldSystem.count(area) == 24 && WorldSystem.count(diffuser) == 16, "proportional allocation");

        level.rainLevel = 1;
        require(settle(level) == 28, "rain compounds with time of day");
        int reads = level.biomeReads;
        WorldSystem.environmentPercent();
        WorldSystem.count(area);
        require(level.biomeReads == reads, "one weather sample per game tick");
        level.precipitation = Precipitation.SNOW;
        require(settle(level) == 20, "snowy midnight has the twenty percent minimum");
        level.precipitation = Precipitation.NONE;
        require(settle(level) == 40, "dry biomes do not get the rain reduction");

        WorldSystem.useEmitterCounts = false;
        WorldSystem.setMaxTotal(50);
        require(WorldSystem.totalPlanned() == 20, "environment applies to the custom base limit");
        require(WorldSystem.maxTotal == 50 && area.count == 59 && diffuser.count == 41, "base counts unchanged");
        WorldSystem.setMaxTotal(0);
        require(WorldSystem.totalPlanned() == 0, "explicit zero cap stays zero");
        WorldSystem.setMaxTotal(50);

        CLIENT.level = new ClientLevel();
        CLIENT.level.dimensionType = new DimensionType(false, true);
        CLIENT.level.dayTime = 18000;
        require(WorldSystem.totalPlanned() == 50, "skyless dimensions start at full budget without retained weather");
        CLIENT.level = level;
        require(WorldSystem.totalPlanned() == 20, "return to Overworld reapplies its conditions");

        WorldSystem.environmentEnabled = false;
        WorldSystem.save();
        level.gameTime++;
        require(WorldSystem.totalPlanned() < 50, "disabling eases toward the base budget");
        require(settle(level) == 50, "disabled restores the base budget");
        area.teams = java.util.List.of(new CrowdTeams.Team(CrowdTeams.Mode.WANDER, 6),
                new CrowdTeams.Team(CrowdTeams.Mode.COLUMN, 10));
        WorldSystem.environmentEnabled = true;
        WorldSystem.save();
        require(settle(level) == 26 && WorldSystem.count(area) >= 10, "only the ambient share changes with the environment");
        WorldSystem.setEnvironmentPercent(EnvironmentPopulation.Condition.NIGHT, 0);
        require(settle(level) == 10 && WorldSystem.count(area) == 10 && WorldSystem.count(diffuser) == 0,
                "a zero ambient ratio preserves every configured formation member");
        WorldSystem.setMaxTotal(6);
        require(settle(level) == 6 && WorldSystem.count(area) == 6, "the explicit client cap can still limit formation population");
        WorldSystem.navigationBudget = 4;
        WorldSystem.footsteps = true;
        WorldSystem.setEnvironmentPercent(EnvironmentPopulation.Condition.SNOW, 16);
        WorldSystem.environmentEnabled = false;
        WorldSystem.resetEnvironmentPercentages();
        require(!WorldSystem.environmentEnabled, "environment reset leaves the existing on/off switch in place");
        for (var condition : EnvironmentPopulation.Condition.values()) {
            require(WorldSystem.environmentPercent(condition) == condition.defaultPercent, "environment reset restores every default");
        }
        WorldSystem.resetDefaults();
        require(WorldSystem.environmentEnabled, "reset restores the default switch state");
        require(WorldSystem.navigationBudget == 1 && !WorldSystem.footsteps && WorldSystem.showEquipment, "reset restores client rendering defaults");
        WorldSystem.environmentEnabled = false;
        require(UmbrellaStyle.percent == 60 && UmbrellaStyle.colors.size() == 6, "global reset restores umbrella defaults");
        UmbrellaStyle.load(73, "navy,plum");
        WorldSystem.navigationBudget = 9;
        WorldSystem.footsteps = true;
        WorldSystem.showEquipment = false;
        WorldSystem.save();
        require(WorldSystem.navigationBudget == 4, "safe upper limit for collision budget");
    }

    private static long settle(ClientLevel level) {
        for (int i = 0; i < 180; i++) {
            level.gameTime++;
            WorldSystem.totalPlanned();
        }
        return WorldSystem.totalPlanned();
    }

    private static CrowdData.Emitter emitter(String id, String type, int count, String dimension) {
        CrowdData.Emitter emitter = new CrowdData.Emitter(id, type);
        emitter.dim = dimension;
        emitter.count = count;
        CrowdData.EMITTERS.add(emitter);
        return emitter;
    }

    private static void near(double actual, double expected) {
        require(Math.abs(actual - expected) < 1e-10, "expected " + expected + ", got " + actual);
    }

    private static void require(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
