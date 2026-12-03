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
    public static double width = 3.0;
    public static double size = 1.875;
    public static double speed = 1.0;
    public static double spacing = 0.9;
    public static boolean ground = true;
    public static int laneCount = 3;
    public static double groundMin = 5.0;
    public static double groundMax = 10.0;
    public static boolean avoid = true;
    public static boolean pushEnabled = true;
    public static double pushRadius = 6.0;
    public static int slowLevel = 0;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ToolConfig() {
    }

    public static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("bustling-tool.json");
    }

    public static void load() {
        try {
            Path path = ToolConfig.file();
            if (!Files.exists(path)) {
                ToolConfig.save();
                return;
            }
            Root root = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Root.class);
            if (root == null) {
                return;
            }
            if (root.mode != null) {
                mode = root.mode;
            }
            density = (int)ToolConfig.clamp(root.count, 1.0, 200.0, 10.0);
            width = ToolConfig.clamp(root.width, 1.0, 20.0, 3.0);
            pushEnabled = root.pushEnabled;
            pushRadius = ToolConfig.clamp(root.pushRadius, 3.0, 30.0, 6.0);
            slowLevel = (int)ToolConfig.clamp(root.slowLevel, 0.0, 3.0, 0.0);
            size = ToolConfig.clamp(root.size, 0.5, 4.0, 1.875);
            speed = ToolConfig.clamp(root.speed, 0.1, 6.0, 1.0);
            spacing = ToolConfig.clamp(root.spacing, 0.2, 5.0, 0.9);
            ground = root.ground;
            laneCount = root.laneCount;
            groundMin = root.groundMin;
            groundMax = root.groundMax;
            avoid = root.avoid;
        }
        catch (Exception exception) {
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
            root.width = width;
            root.pushEnabled = pushEnabled;
            root.pushRadius = pushRadius;
            root.slowLevel = slowLevel;
            root.size = size;
            root.speed = speed;
            root.spacing = spacing;
            root.ground = ground;
            root.laneCount = laneCount;
            root.groundMin = groundMin;
            root.groundMax = groundMax;
            root.avoid = avoid;
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        }
        catch (Exception exception) {
            Bustling.LOGGER.error("[Bustling] Could not save tool settings: {}", exception.toString());
        }
    }

    private static double clamp(double value, double min, double max, double fallback) {
        return Double.isFinite(value) && value >= min && value <= max ? value : fallback;
    }

    public static final class Root {
        public Mode mode = Mode.AREA;
        public int count = 200;
        public double size = 1.875;
        public double speed = 1.0;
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
