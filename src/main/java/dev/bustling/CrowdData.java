package dev.bustling;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;

public final class CrowdData {
    public static Runnable reloadListener;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final List<Emitter> EMITTERS = new ArrayList<>();

    private CrowdData() {}

    public static boolean serverActive() {
        try {
            return ServerLifecycleHooks.getCurrentServer() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String worldKey() {
        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                String raw = server.getWorldData().getLevelName();
                String clean = raw.replaceAll("[^a-zA-Z0-9_.-]", "_");
                if (!clean.matches(".*[a-zA-Z0-9].*")) {
                    clean = "world-" + Integer.toHexString(raw.hashCode());
                }
                return clean;
            }
        } catch (Throwable ignored) {
        }
        return "local";
    }

    public static Path file() {
        return ClientCrowdStore.file();
    }

    public static void load() {
        EMITTERS.clear();
        Path target = file();
        try {
            Path configDir = FMLPaths.CONFIGDIR.get();
            Path current = file();
            if (!Files.exists(current)) {
                for (String legacyName : new String[]{"bustling.json", "crowdflow.json"}) {
                    Path legacy = configDir.resolve(legacyName);
                    if (Files.exists(legacy)) {
                        Files.createDirectories(current.getParent());
                        Files.copy(legacy, current);
                        Bustling.LOGGER.info("[Bustling] 已从 {} 迁移配置到 {}", legacyName, current);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        try {
            if (!Files.exists(target)) {
                save();
                return;
            }
            String raw = Files.readString(target, StandardCharsets.UTF_8);
            Root root = GSON.fromJson(raw, Root.class);
            if (root != null && root.emitters != null) {
                EMITTERS.addAll(root.emitters);
                for (Emitter emitter : EMITTERS) {
                    if (emitter != null) emitter.normalizeType();
                }
            }
        } catch (Exception ex) {
            Bustling.LOGGER.error("[Bustling] 读取配置失败: {}", ex.toString());
        }
        adoptLegacyIfEmpty();
    }

    private static void adoptLegacyIfEmpty() {
        if (!EMITTERS.isEmpty()) return;
        try {
            Path configDir = FMLPaths.CONFIGDIR.get();
            for (String legacyName : new String[]{"bustling.json", "crowdflow.json"}) {
                Path legacy = configDir.resolve(legacyName);
                if (!Files.exists(legacy)) continue;
                String raw = Files.readString(legacy, StandardCharsets.UTF_8);
                Root root = GSON.fromJson(raw, Root.class);
                if (root != null && root.emitters != null && !root.emitters.isEmpty()) {
                    EMITTERS.addAll(root.emitters);
                    for (Emitter emitter : EMITTERS) {
                        if (emitter != null) emitter.normalizeType();
                    }
                    Bustling.LOGGER.info("[Bustling] 从旧配置 {} 接管了 {} 条", legacyName, EMITTERS.size());
                    save();
                    return;
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static void save() {
        ClientCrowdStore.save();
    }

    public static String toJson() {
        Root root = new Root();
        root.emitters = EMITTERS;
        return GSON.toJson(root);
    }

    public static void applyJson(String json) {
        if (json == null || json.isBlank()) return;
        if (json.equals(toJson())) return;
        try {
            Root root = GSON.fromJson(json, Root.class);
            EMITTERS.clear();
            if (root != null && root.emitters != null) {
                EMITTERS.addAll(root.emitters);
                for (Emitter emitter : EMITTERS) {
                    if (emitter != null) emitter.normalizeType();
                }
            }
            if (reloadListener != null) {
                reloadListener.run();
            }
        } catch (Exception ex) {
            Bustling.LOGGER.error("[Bustling] 应用同步配置失败: {}", ex.toString());
        }
    }

    public static int totalCount() {
        int total = 0;
        for (Emitter emitter : EMITTERS) {
            if (emitter != null && emitter.enabled && !SoundDeviceData.isSoundDevice(emitter)) {
                total += Math.max(0, emitter.count);
            }
        }
        return total;
    }

    public static void clear() {
        EMITTERS.clear();
        save();
    }

    public static final class Emitter {
        public String id = "crowd";
        public String type = "region";
        public String dim = "minecraft:overworld";
        public double[] a = new double[]{0.0, 64.0, 0.0};
        public double[] b = new double[]{8.0, 64.0, 8.0};
        public List<double[]> path = new ArrayList<>();
        public int density = 10;
        public Double densityExact;
        public int count = 200;
        public double speed = 1.0;
        public double spread = 1.2;
        public double width = 3.0;
        public double size = 1.875;
        public String appearance = "white";
        public List<SkinWeight> skins = new ArrayList<>();
        public List<MobWeight> mobs = new ArrayList<>();
        public boolean ground = true;
        public List<String> groundBlocks;
        public int groundMode;
        public long bornAt;
        public double groundMin = 5.0;
        public double groundMax = 10.0;
        public boolean avoid = true;
        public double spacing = 0.9;
        public boolean collide = true;
        public boolean pushEnabled = true;
        public double pushRadius = 6.0;
        public int slowLevel = 0;
        public double alpha = 0.35;
        public double maxDist = 96.0;
        public int color = 0xE8F4FF;
        public boolean enabled = true;
        public List<double[]> polygon;
        public double stepHeight;
        public double diffuserRadius;
        public double diffuserDecay;
        public int diffuserLimit;
        public Boolean redstoneControlled;
        public Boolean redstoneTiered;
        public transient int redstonePower;
        public Double speedMin;
        public Double speedMax;
        public Map<Integer, Double> nodeRadii;
        public Map<Integer, String> pathJunctions;
        public String branchAt;
        public String branchEndAt;
        public Boolean openBoundary;
        public UUID subLevel;
        public String pointType;
        public Double pointWeight;
        public Double pointRadius;
        public Integer pointStay;
        public Double pointYaw;
        public String spawnTarget;
        public Integer spawnCount;
        public String spawnMode;
        public String waypointChain;
        public Integer waypointOrder;
        public Boolean waypointClosed;
        public CrowdLoadouts.Profile equipment;
        public List<CrowdTeams.Team> teams;
        public Map<String, String> objectSizes;
        public Boolean inverted;
        public String soundId;
        public String soundMode;
        public Double soundVolume;
        public Double soundRadius;
        public String soundMount;
        public String soundSpace;
        public Boolean soundOcclusion;
        public List<String> soundEvents;
        public Double soundEventInterval;
        public Boolean soundCrowdLink;
        public String soundAlertId;
        public String soundSchedule;
        public String soundChannel;
        // Sound Field Device v3 optional acoustic fields (backward-compatible nullable JSON)
        public String soundNightId;
        public String soundFallbackId;
        public Double soundPitch;
        public Boolean soundReverb;
        public Boolean soundDirectional;
        public String soundRedstoneMode;
        public String soundSprinkleLayer;
        public Integer soundNodeIndex;

        public Emitter() {
            this.stepHeight = 1.0;
            this.diffuserRadius = 8.0;
            this.diffuserDecay = 1.0;
            this.diffuserLimit = 256;
        }

        public Emitter(String id, String type) {
            this.id = id;
            this.type = type;
            this.stepHeight = 1.0;
            this.diffuserRadius = 8.0;
            this.diffuserDecay = 1.0;
            this.diffuserLimit = 256;
        }

        public boolean isLine() {
            return "line".equals(this.type) || "path".equals(this.type);
        }

        public boolean isRegion() {
            return "region".equals(this.type) || "scatter".equals(this.type);
        }

        public void normalizeType() {
            if ("path".equals(this.type)) {
                this.type = "line";
            } else if ("scatter".equals(this.type)) {
                this.type = "region";
            }
        }

        public void applyDensity() {
            DensityMath.applyDensity(this);
        }

        public double pathLength() {
            if (this.path != null && this.path.size() >= 2) {
                double length = 0.0;
                for (int i = 0; i + 1 < this.path.size(); i++) {
                    double[] p0 = this.path.get(i);
                    double[] p1 = this.path.get(i + 1);
                    double dx = p1[0] - p0[0];
                    double dy = p1[1] - p0[1];
                    double dz = p1[2] - p0[2];
                    length += Math.sqrt(dx * dx + dy * dy + dz * dz);
                }
                return length;
            }
            return 0.0;
        }

        public static final class MobWeight {
            public String id = "minecraft:cow";
            public double weight = 1.0;
            public String nbt = "";
            public String name = "";
            public String entryId;

            public MobWeight() {}

            public MobWeight(String id, double weight) {
                this.id = id;
                this.weight = weight;
            }

            public MobWeight(String id, double weight, String nbt, String name) {
                this.id = id;
                this.weight = weight;
                this.nbt = nbt == null ? "" : nbt;
                this.name = name == null ? "" : name;
            }
        }

        public static final class SkinWeight {
            public String id = "steve";
            public double weight = 1.0;

            public SkinWeight() {}

            public SkinWeight(String id, double weight) {
                this.id = id;
                this.weight = weight;
            }
        }
    }

    public static final class Root {
        public List<Emitter> emitters = new ArrayList<>();
    }
}
