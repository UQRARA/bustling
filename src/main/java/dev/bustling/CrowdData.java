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
   public static final List<CrowdData.Emitter> EMITTERS = new ArrayList<>();

   private CrowdData() {
   }

   public static boolean serverActive() {
      try {
         return ServerLifecycleHooks.getCurrentServer() != null;
      } catch (Throwable var1) {
         return false;
      }
   }

   public static String worldKey() {
      try {
         MinecraftServer var0 = ServerLifecycleHooks.getCurrentServer();
         if (var0 != null) {
            String var1 = var0.getWorldData().getLevelName();
            String var2 = var1.replaceAll("[^a-zA-Z0-9_.-]", "_");
            if (!var2.matches(".*[a-zA-Z0-9].*")) {
               var2 = "world-" + Integer.toHexString(var1.hashCode());
            }

            return var2;
         }
      } catch (Throwable var3) {
      }

      return "local";
   }

   public static Path file() {
      return ClientCrowdStore.file();
   }

   public static void load() {
      EMITTERS.clear();
      Path var0 = file();

      try {
         Path var1 = FMLPaths.CONFIGDIR.get();
         Path var2 = file();
         if (!Files.exists(var2)) {
            for (String var6 : new String[]{"bustling.json", "crowdflow.json"}) {
               Path var7 = var1.resolve(var6);
               if (Files.exists(var7)) {
                  Files.createDirectories(var2.getParent());
                  Files.copy(var7, var2);
                  Bustling.LOGGER.info("[Bustling] 已从 {} 迁移配置到 {}", var6, var2);
                  break;
               }
            }
         }
      } catch (Exception var9) {
      }

      try {
         if (!Files.exists(var0)) {
            save();
            return;
         }

         String var10 = Files.readString(var0, StandardCharsets.UTF_8);
         CrowdData.Root var11 = (CrowdData.Root)GSON.fromJson(var10, CrowdData.Root.class);
         if (var11 != null && var11.emitters != null) {
            EMITTERS.addAll(var11.emitters);

            for (CrowdData.Emitter var13 : EMITTERS) {
               var13.normalizeType();
            }
         }
      } catch (Exception var8) {
         Bustling.LOGGER.error("[Bustling] 读取配置失败: {}", var8.toString());
      }

      adoptLegacyIfEmpty();
   }

   private static void adoptLegacyIfEmpty() {
      if (EMITTERS.isEmpty()) {
         try {
            Path var0 = FMLPaths.CONFIGDIR.get();

            for (String var4 : new String[]{"bustling.json", "crowdflow.json"}) {
               Path var5 = var0.resolve(var4);
               if (Files.exists(var5)) {
                  String var6 = Files.readString(var5, StandardCharsets.UTF_8);
                  CrowdData.Root var7 = (CrowdData.Root)GSON.fromJson(var6, CrowdData.Root.class);
                  if (var7 != null && var7.emitters != null && !var7.emitters.isEmpty()) {
                     EMITTERS.addAll(var7.emitters);

                     for (CrowdData.Emitter var9 : EMITTERS) {
                        var9.normalizeType();
                     }

                     Bustling.LOGGER.info("[Bustling] 从旧配置 {} 接管了 {} 组", var4, EMITTERS.size());
                     save();
                     return;
                  }
               }
            }
         } catch (Exception var10) {
         }
      }
   }

   public static void save() {
      ClientCrowdStore.save();
   }

   public static String toJson() {
      CrowdData.Root var0 = new CrowdData.Root();
      var0.emitters = EMITTERS;
      return GSON.toJson(var0);
   }

   public static void applyJson(String var0) {
      if (var0 != null && !var0.isBlank()) {
         if (!var0.equals(toJson())) {
            try {
               CrowdData.Root var1 = (CrowdData.Root)GSON.fromJson(var0, CrowdData.Root.class);
               EMITTERS.clear();
               if (var1 != null && var1.emitters != null) {
                  EMITTERS.addAll(var1.emitters);

                  for (CrowdData.Emitter var3 : EMITTERS) {
                     var3.normalizeType();
                  }
               }

               if (reloadListener != null) {
                  reloadListener.run();
               }
            } catch (Exception var4) {
               Bustling.LOGGER.error("[Bustling] 应用同步数据失败: {}", var4.toString());
            }
         }
      }
   }

   public static int totalCount() {
      int var0 = 0;

      for (CrowdData.Emitter var2 : EMITTERS) {
         if (var2.enabled) {
            var0 += Math.max(0, var2.count);
         }
      }

      return var0;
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
      public int count = 200;
      public double speed = 1.0;
      public double spread = 1.2;
      public double width = 3.0;
      public double size = 1.875;
      public String appearance = "white";
      public List<CrowdData.Emitter.SkinWeight> skins = new ArrayList<>();
      public List<CrowdData.Emitter.MobWeight> mobs = new ArrayList<>();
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
      public int color = 15266559;
      public boolean enabled = true;
      public List<double[]> polygon;
      public double stepHeight;
      public double diffuserRadius;
      public double diffuserDecay;
      public int diffuserLimit;
      public Boolean redstoneControlled;
      public Map<Integer, Double> nodeRadii;
      public Map<Integer, String> pathJunctions;
      public String branchAt, branchEndAt;
      public Double speedMin, speedMax;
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

      public Emitter() {
         this.stepHeight = 1.0;
         this.diffuserRadius = 8.0;
         this.diffuserDecay = 1.0;
         this.diffuserLimit = 256;
      }

      public Emitter(String var1, String var2) {
         this.id = var1;
         this.type = var2;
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
         CrowdBounds.density(this);
      }

      public double pathLength() {
         if (this.path != null && this.path.size() >= 2) {
            double var1 = 0.0;

            for (int var3 = 0; var3 + 1 < this.path.size(); var3++) {
               double[] var4 = this.path.get(var3);
               double[] var5 = this.path.get(var3 + 1);
               double var6 = var5[0] - var4[0];
               double var8 = var5[1] - var4[1];
               double var10 = var5[2] - var4[2];
               var1 += Math.sqrt(var6 * var6 + var8 * var8 + var10 * var10);
            }

            return var1;
         } else {
            return 0.0;
         }
      }

      public static final class MobWeight {
         public String id = "minecraft:cow";
         public String entryId;
         public double weight = 1.0;
         public String nbt = "";
         public String name = "";

         public MobWeight() {
         }

         public MobWeight(String var1, double var2) {
            this.id = var1;
            this.weight = var2;
         }

         public MobWeight(String var1, double var2, String var4, String var5) {
            this.id = var1;
            this.weight = var2;
            this.nbt = var4 == null ? "" : var4;
            this.name = var5 == null ? "" : var5;
         }
      }

      public static final class SkinWeight {
         public String id = "steve";
         public double weight = 1.0;

         public SkinWeight() {
         }

         public SkinWeight(String var1, double var2) {
            this.id = var1;
            this.weight = var2;
         }
      }
   }

   public static final class Root {
      public List<CrowdData.Emitter> emitters = new ArrayList<>();
   }
}
