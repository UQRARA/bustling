package dev.bustling;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraftforge.fml.loading.FMLPaths;

public final class ToolConfig {
    public static Mode mode = Mode.AREA;
    public static int density = 10;
    public static double densityExact = 10.0;
    public static double width = 3.0;
    public static double size = 1.875;
    public static double speed = 1.0;
    static Double speedMin, speedMax;
    public static double spacing = 0.9;
    public static boolean ground = true;
    public static int laneCount = 3;
    public static double groundMin = 5.0;
    public static double groundMax = 10.0;
    public static boolean avoid = true;
    public static boolean invertedArea = false;
    public static boolean pushEnabled = true;
    public static double pushRadius = 6.0;
    public static int slowLevel = 0;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ToolConfig() {}

    public static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("bustling-tool.json");
    }

    public static double effectiveDensity() {
        if (Double.isFinite(densityExact) && densityExact >= DensityMath.MIN_FRACTION && densityExact < 0.999) {
            return DensityMath.normalize(densityExact, DensityMath.MIN_FRACTION, DensityMath.MAX_DENSITY);
        }
        return Compat1201.clamp(density, 1, 200);
    }

    public static void setDensity(double value) {
        double normalized = DensityMath.normalize(value, DensityMath.MIN_FRACTION, DensityMath.MAX_DENSITY);
        densityExact = normalized;
        density = normalized < 0.999 ? 1 : Compat1201.clamp((int) Math.round(normalized), 1, 200);
    }

    public static void load() {
        try {
            Path path = ToolConfig.file();
            if (!Files.exists(path)) {
                ToolConfig.save();
                return;
            }
            Root root = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Root.class);
            if (root == null) return;
            if (root.mode != null) mode = root.mode;
            int loadedInt = (int) ToolConfig.clamp(root.count, 1.0, 200.0, 10.0);
            if (root.densityExact != null && Double.isFinite(root.densityExact)
                    && root.densityExact >= DensityMath.MIN_FRACTION && root.densityExact <= DensityMath.MAX_DENSITY) {
                setDensity(root.densityExact);
            } else {
                setDensity(loadedInt);
            }
            width = ToolConfig.clamp(root.width, 1.0, 20.0, 3.0);
            pushEnabled = root.pushEnabled;
            pushRadius = ToolConfig.clamp(root.pushRadius, 3.0, 30.0, 6.0);
            slowLevel = (int) ToolConfig.clamp(root.slowLevel, 0.0, 3.0, 0.0);
            size = ToolConfig.clamp(root.size, 0.5, 4.0, 1.875);
            speed = ToolConfig.clamp(root.speed, 0.1, 6.0, 1.0);
            if (root.speedMin != null && root.speedMax != null) {
                speedMin = CrowdSpeed.bound(root.speedMin);
                speedMax = Math.max(speedMin, CrowdSpeed.bound(root.speedMax));
                speed = (speedMin + speedMax) * .5;
            } else {
                speedMin = speedMax = null;
            }
            spacing = ToolConfig.clamp(root.spacing, 0.2, 5.0, 0.9);
            ground = root.ground;
            laneCount = root.laneCount;
            groundMin = root.groundMin;
            groundMax = root.groundMax;
            avoid = root.avoid;
            invertedArea = root.invertedArea;
        } catch (Exception exception) {
            Bustling.LOGGER.error("[Bustling] Could not load tool settings: {}", exception.toString());
        }
    }

    public static void save() {
        try {
            Path path = ToolConfig.file();
            Files.createDirectories(path.getParent());
            Root root = new Root();
            root.mode = mode;
            root.count = density;
            root.densityExact = effectiveDensity() < 0.999 ? effectiveDensity() : null;
            root.width = width;
            root.pushEnabled = pushEnabled;
            root.pushRadius = pushRadius;
            root.slowLevel = slowLevel;
            root.size = size;
            root.speed = speed;
            root.speedMin = speedMin;
            root.speedMax = speedMax;
            root.spacing = spacing;
            root.ground = ground;
            root.laneCount = laneCount;
            root.groundMin = groundMin;
            root.groundMax = groundMax;
            root.avoid = avoid;
            root.invertedArea = invertedArea;
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            Bustling.LOGGER.error("[Bustling] Could not save tool settings: {}", exception.toString());
        }
    }

    private static double clamp(double value, double min, double max, double fallback) {
        return Double.isFinite(value) && value >= min && value <= max ? value : fallback;
    }

    public static final class Root {
        public Mode mode = Mode.AREA;
        public int count = 200;
        public Double densityExact;
        public double size = 1.875;
        public double speed = 1.0;
        public Double speedMin, speedMax;
        public double spacing = 0.9;
        public double width = 3.0;
        public boolean pushEnabled = true;
        public double pushRadius = 6.0;
        public int slowLevel = 0;
        public boolean ground = true;
        public int laneCount = 3;
        public double groundMin = 5.0;
        public double groundMax = 10.0;
        public boolean avoid = true;
        public boolean invertedArea = false;
    }

    static void readSpeed(CrowdData.Emitter row) {
        if (row != null) {
            setDensity(Math.max(DensityMath.MIN_FRACTION, DensityMath.effective(row)));
        }
        speed = row.speed;
        speedMin = row.speedMin;
        speedMax = row.speedMax;
    }

    /** Called by SelectionTool.applyToolSettings and EditTool.applyTo: applies both speed and exact density. */
    static void applySpeed(CrowdData.Emitter row) {
        if (row != null && !NodeGeometry.inverted(row)) {
            DensityMath.set(row, effectiveDensity());
            row.applyDensity();
        }
        applySpeedOnly(row);
    }

    /** Applies only speed fields without touching density (used by ToolScreen speed inputs). */
    static void applySpeedOnly(CrowdData.Emitter row) {
        if (row == null) return;
        row.speed = speed;
        row.speedMin = speedMin;
        row.speedMax = speedMax;
    }

    static void resetSpeed() {
        speed = 1;
        speedMin = speedMax = null;
    }

    static double lowerSpeed() { return CrowdSpeed.bound(speedMin == null ? speed : speedMin); }

    static double upperSpeed() { return CrowdSpeed.bound(speedMax == null ? speed : speedMax); }

    static void setLowerSpeed(double value) {
        value = CrowdSpeed.bound(value);
        setSpeed(value, Math.max(value, upperSpeed()));
    }

    static void setUpperSpeed(double value) {
        value = CrowdSpeed.bound(value);
        setSpeed(Math.min(value, lowerSpeed()), value);
    }

    private static void setSpeed(double lower, double upper) {
        speedMin = lower;
        speedMax = upper;
        speed = (lower + upper) * .5;
    }

    static Mode settingsMode() {
        return mode == Mode.NODES ? Mode.DELETE : mode;
    }

    public enum Mode {
        AREA,
        PATH,
        DELETE,
        NODES
    }
}
