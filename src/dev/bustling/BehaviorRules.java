package dev.bustling;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import dev.bustling.EnvironmentPopulation.Condition;

/** A world owns its rules. Only bounded, recognized properties can enter a save. */
final class BehaviorRules {
    boolean environment = true;
    int chance = 20;
    final Map<String, CrowdSeat.Height> seats = new LinkedHashMap<>();
    final Map<Condition,Integer> percentages = new EnumMap<>(Condition.class);

    static BehaviorRules parse(String text) {
        var p = new Properties();
        if (text.length() > 12000) throw new IllegalArgumentException("Oversized behavior profile");
        try { p.load(new java.io.StringReader(text)); }
        catch (java.io.IOException ex) { throw new IllegalArgumentException(ex); }
        var r = new BehaviorRules();
        r.environment = Boolean.parseBoolean(p.getProperty("environment", "true"));
        r.chance = Math.clamp(Integer.parseInt(p.getProperty("chance", "20")), 0, 100);
        for (var c : Condition.values())
            r.percentages.put(c, Math.clamp(Integer.parseInt(p.getProperty(c.key(), ""+c.defaultPercent)), 0, 100));
        for (var h : CrowdSeat.Height.values()) CrowdSeat.read(r.seats, p.getProperty(h.name(), ""), h);
        return r;
    }

    String encode() {
        var out = new StringBuilder("environment=").append(environment).append("\nchance=").append(chance).append('\n');
        for (var c : Condition.values()) out.append(c.key()).append('=').append(percent(c)).append('\n');
        for (var h : CrowdSeat.Height.values()) {
            out.append(h.name()).append('=');
            for (var entry : seats.entrySet()) if (entry.getValue() == h) out.append(entry.getKey()).append(',');
            out.append('\n');
        }
        return out.toString();
    }

    int percent(Condition c) { return percentages.getOrDefault(c, c.defaultPercent); }
    private double ratio(Condition c) { return percent(c) * .01; }

    double target(Level level, BlockPos position) {
        var dimension = level.dimensionType();
        if (!environment || !dimension.hasSkyLight()) return 1;
        double daylight = dimension.hasFixedTime() ? 1 : EnvironmentPopulation.daylight(level.getDayTime(),
                ratio(Condition.DAWN), ratio(Condition.DAY), ratio(Condition.DUSK), ratio(Condition.NIGHT));
        double clear = ratio(Condition.CLEAR);
        float rain = level.getRainLevel(1);
        if (rain <= 0 || position == null || !level.hasChunkAt(position)) return daylight * clear;
        var surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, position);
        double wet = switch (level.getBiome(surface).value().getPrecipitationAt(surface)) {
            case RAIN -> ratio(Condition.RAIN);
            case SNOW -> ratio(Condition.SNOW);
            case NONE -> clear;
        };
        return daylight * EnvironmentPopulation.precipitation(rain, clear, wet);
    }
}
