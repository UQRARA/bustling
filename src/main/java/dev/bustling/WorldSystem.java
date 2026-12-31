package dev.bustling;

import java.io.BufferedReader;
import java.io.IOException;
import java.lang.System.Logger.Level;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraftforge.fml.loading.FMLPaths;

public final class WorldSystem {
   public static boolean enabled = true;
   public static boolean useEmitterCounts = true;
   public static boolean shadows = false;
   public static boolean activeEnabled = true;
   public static boolean environmentEnabled = true;
   private static final boolean DEFAULT_AVOIDANCE = true;
   private static final int DEFAULT_PLAYER_RADIUS = 6;
   public static boolean avoidBlocks = true;
   public static boolean avoidPlayers = true;
   public static int playerRadius = 6;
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
   public static double standingFraction = 0.35;
   static int detailRange = 32;
   public static final double DEFAULT_STANDING_FRACTION = 0.35;
   public static final int MAX_ACTIVE_RADIUS = 96;
   private static final int CIRCULAR_ACTIVE_RADIUS = 64;
   public static final int MIN_VISIBLE_RADIUS = 64;
   public static final int MAX_VISIBLE_RADIUS = 512;
   public static final int MAX_NAVIGATION_BUDGET = 4;
   public static final int MAX_PLAYER_RADIUS = 30;
   public static final int MAX_TOTAL = 1000000;
   public static Runnable onRuntimeReset;
   public static Runnable onRagdollDisabled;
   public static Consumer<Boolean> onRagdollCombatToggled;
   public static volatile boolean serverComputeActive;
   private static final Set<String> DISABLED_COMPAT = CompatState.disabled;
   private static boolean loaded;
   private static boolean appliedEnabled = enabled;
   private static final EnvironmentPopulation ENVIRONMENT = new EnvironmentPopulation();
   private static final EnumMap<EnvironmentPopulation.Condition, Integer> ENVIRONMENT_PERCENT = new EnumMap<>(EnvironmentPopulation.Condition.class);
   private static ClientLevel environmentWorld;
   private static long environmentTick;
   private static ClientLevel allocationWorld;
   private static long allocationTick = Long.MIN_VALUE;
   private static final List<CrowdData.Emitter> GROUPS = new ArrayList<>();
   private static final Map<CrowdData.Emitter, Integer> ALLOCATION = new IdentityHashMap<>();
   private static long requestedTotal;
   private static long formationTotal;
   private static long plannedTotal = -1L;
   private static PerformancePreset preset;
   private static WorldSystem.Preferences custom;
   private static long allocationRevision;

   static {
      PathBranches.clientSignature = CrowdFlow::signature;
      PathBranches.clientRevision = WorldSystem::allocationRevision;
      CrowdRoster.clientCompatDisabled = WorldSystem::isCompatDisabled;
      new HashSet();
   }

   private WorldSystem() {
   }

   public static Path file() {
      return FMLPaths.CONFIGDIR.get().resolve("bustling-world.properties");
   }

   public static void normalize() {
      playerRadius = Compat1201.clamp((long)playerRadius, -30, 30);
      activeRadius = Math.max(1, Math.min(96, activeRadius));
      visibleRadius = Compat1201.clamp((long)visibleRadius, 64, 512);
      navigationBudget = Compat1201.clamp((long)navigationBudget, 1, 4);
      maxTotal = Math.max(0, Math.min(1000000, maxTotal));
      standingFraction = Double.isFinite(standingFraction) ? Math.max(0.0, Math.min(1.0, standingFraction)) : 0.35;
   }

   static int playerInfluenceRadius() {
      return avoidPlayers ? (playerRadius < 0 ? Math.max(2, -playerRadius) : playerRadius) : 0;
   }

   static PerformancePreset performancePreset() {
      return preset;
   }

   static void togglePreset(PerformancePreset var0) {
      if (var0 == preset) {
         if (custom == null) {
            return;
         }

         custom.apply();
         custom = null;
         preset = null;
      } else {
         applyPreset(var0);
      }

      save();
   }

   private static void applyPreset(PerformancePreset var0) {
      if (custom == null) {
         normalize();
         custom = WorldSystem.Preferences.capture();
      }

      preset = var0;
      new WorldSystem.Preferences(
            true,
            false,
            var0.shadows,
            true,
            true,
            true,
            true,
            var0.footsteps,
            var0.count,
            var0.radius,
            var0.visibleRadius,
            var0.budget,
            var0.standing,
            var0.detailRange
         )
         .apply();
   }

   private static boolean bool(Properties var0, String var1, boolean var2) {
      String var3 = var0.getProperty("worldSystem." + var1);
      if (var3 == null) {
         return var2;
      } else if (var3.trim().equalsIgnoreCase("true")) {
         return true;
      } else {
         return var3.trim().equalsIgnoreCase("false") ? false : var2;
      }
   }

   private static int integer(Properties var0, String var1, int var2) {
      try {
         return Integer.parseInt(var0.getProperty("worldSystem." + var1, "").trim());
      } catch (NumberFormatException var3) {
         return var2;
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   public static void load() {
      if (!loaded) {
         loaded = true;
         Path var0 = file();
         boolean var1 = false;
         if (Files.exists(var0)) {
            Properties var2 = new Properties();

            try (BufferedReader var5 = Files.newBufferedReader(var0, StandardCharsets.UTF_8)) {
               var2.load(var5);
                     enabled = bool(var2, "enabled", enabled);
                     localRagdolls = bool(var2, "localRagdolls", false);
                     useEmitterCounts = bool(var2, "useEmitterCounts", useEmitterCounts);
                     shadows = bool(var2, "shadows", shadows);
                     activeEnabled = bool(var2, "activeEnabled", activeEnabled);
                     environmentEnabled = bool(var2, "environmentEnabled", true);

                     EnvironmentPopulation.Condition[] var9;
                     for (EnvironmentPopulation.Condition var6 : var9 = EnvironmentPopulation.Condition.values()) {
                        ENVIRONMENT_PERCENT.put(var6, Compat1201.clamp((long)integer(var2, "environment." + var6.key(), var6.defaultPercent), 0, 100));
                     }

                     String var26 = var2.getProperty("worldSystem.fullHeightSeatBlocks");
                     String var27 = var2.getProperty("worldSystem.halfHeightSeatBlocks");
                     CrowdSeat.load(var2.getProperty("worldSystem.seatBlocks", ""), var26, var27, integer(var2, "seatChance", 20));
                     UmbrellaStyle.load(integer(var2, "umbrellaChance", 60), var2.getProperty("worldSystem.umbrella.standard.colors"));
                     var1 = var26 == null && var27 == null;
                     avoidBlocks = bool(var2, "avoidBlocks", avoidBlocks);
                     avoidPlayers = bool(var2, "avoidPlayers", avoidPlayers);
                     playerRadius = integer(var2, "playerRadius", playerRadius);
                     maxTotal = integer(var2, "maxTotal", maxTotal);
                     activeRadius = integer(var2, "activeRadius", activeRadius);
                     visibleRadius = integer(var2, "visibleRadius", visibleRadius);
                     navigationBudget = integer(var2, "navigationBudget", 1);
                     footsteps = bool(var2, "footsteps", false);
                     showEquipment = bool(var2, "showEquipment", true);
                     List var28 = Arrays.asList(var2.getProperty("copyTool.disabledFields", "").split(","));
                     copyFields.removeIf(var1x -> var28.contains(var1x.name()));
                     DISABLED_COMPAT.clear();

                     String[] var12;
                     for (String var29 : var12 = var2.getProperty("worldSystem.disabledCompat", "").split(",")) {
                        String var13 = var29.trim();
                        if (!var13.isEmpty()) {
                           DISABLED_COMPAT.add(var13);
                        }
                     }

                     LayoutFilter.load(var2.getProperty("tool.hiddenLayoutTypes", ""));

                     try {
                        standingFraction = Double.parseDouble(var2.getProperty("worldSystem.standingFraction", Double.toString(standingFraction)));
                     } catch (NumberFormatException var22) {
                        standingFraction = 0.35;
                     }
                     detailRange = switch (integer(var2, "detailRange", 32)) {
                        case 0 -> 0;
                        case 16 -> 16;
                        default -> 32;
                     };
                     PerformancePreset var30 = PerformancePreset.read(var2.getProperty("worldSystem.performancePreset", ""));
                     if (var30 != null) {
                        applyPreset(var30);
                     }
            } catch (IllegalArgumentException | IOException var25) {
               System.getLogger("Bustling").log(Level.WARNING, "Could not read local world-panel settings: " + var25);
            }
         }

         normalize();
         appliedEnabled = enabled;
         invalidate();
         if (!Files.exists(var0) || var1) {
            save();
         }
      }
   }

   public static void setEnabled(boolean var0) {
      enabled = var0;
      save();
   }

   public static void setMaxTotal(int var0) {
      if (!useEmitterCounts && preset == null) {
         maxTotal = var0;
         save();
      }
   }

   public static void setStandingFraction(double var0) {
      if (!useEmitterCounts && preset == null) {
         standingFraction = var0;
         save();
      }
   }

   public static void setRagdollCombat(boolean var0) {
      if (localWorld) {
         localRagdolls = var0;
         applyCombat(var0);
         save();
      } else if (serverComputeActive && mayManageRagdolls && onRagdollCombatToggled != null) {
         onRagdollCombatToggled.accept(var0);
      }
   }

   static void applyRagdollState(boolean var0, boolean var1) {
      if (!localWorld) {
         mayManageRagdolls = serverComputeActive && var1;
         applyCombat(serverComputeActive && var0);
      }
   }

   static void setLocalWorld(boolean var0) {
      if (localWorld != var0) {
         localWorld = var0;
         serverComputeActive = false;
         mayManageRagdolls = false;
         applyCombat(var0 && localRagdolls);
      }
   }

   private static void applyCombat(boolean var0) {
      boolean var1 = ragdollCombat && !var0;
      ragdollCombat = var0;
      ragdollDismember = var0;
      if (var1 && onRagdollDisabled != null) {
         onRagdollDisabled.run();
      }
   }

   public static boolean isCompatDisabled(String var0) {
      return var0 != null && DISABLED_COMPAT.contains(var0);
   }

   public static boolean toggleCompat(String var0) {
      if (var0 != null && !var0.isBlank()) {
         if (DISABLED_COMPAT.contains(var0)) {
            DISABLED_COMPAT.remove(var0);
         } else {
            DISABLED_COMPAT.add(var0);
         }

         save();
         return !DISABLED_COMPAT.contains(var0);
      } else {
         return true;
      }
   }

   public static double effectiveStandingFraction() {
      if (useEmitterCounts) {
         return 0.35;
      } else {
         return Double.isFinite(standingFraction) ? Math.max(0.0, Math.min(1.0, standingFraction)) : 0.35;
      }
   }

   static EnumSet<CrowdSettings.Field> disabledCopyFields() {
      EnumSet var0 = CrowdSettings.copyOptions();
      var0.removeAll(copyFields);
      return var0;
   }

   public static void resetDefaults() {
      preset = null;
      detailRange = 32;
      custom = null;
      enabled = true;
      useEmitterCounts = true;
      shadows = false;
      activeEnabled = true;
      environmentEnabled = true;
      avoidPlayers = true;
      avoidBlocks = true;
      playerRadius = 6;
      maxTotal = 512;
      activeRadius = 12;
      visibleRadius = 160;
      navigationBudget = 1;
      footsteps = false;
      showEquipment = true;
      localRagdolls = false;
      if (localWorld) {
         applyCombat(false);
      }

      DISABLED_COMPAT.clear();
      standingFraction = 0.35;
      ENVIRONMENT_PERCENT.clear();
      CrowdSeat.load("", "", "", 20);
      UmbrellaStyle.load(60, null);
      LayoutFilter.reset();
      save();
   }

   public static void save() {
      normalize();
      boolean var0 = appliedEnabled ^ enabled;
      appliedEnabled = enabled;
      invalidate();
      if (var0 && onRuntimeReset != null) {
         onRuntimeReset.run();
      }

      WorldSystem.Preferences var1 = custom == null ? WorldSystem.Preferences.capture() : custom;
      String var2 = "# Bustling client-local world panel; restart the client after editing this file.\n# These preferences are never sent to the server.\n# Values below are the retained custom settings. A preset overrides them while selected.\nworldSystem.detailRange="
         + var1.detailRange
         + "\nworldSystem.performancePreset="
         + (preset == null ? "custom" : preset.key())
         + "\nworldSystem.enabled="
         + var1.enabled
         + "\n# Original-count mode locks global maxTotal and standingFraction overrides.\nworldSystem.useEmitterCounts="
         + var1.useEmitterCounts
         + "\n# maxTotal applies only when useEmitterCounts=false; 0 hides all crowds.\nworldSystem.maxTotal="
         + var1.maxTotal
         + "\n# Active simulation radius: 1..64 blocks, measured from the local player.\nworldSystem.activeEnabled="
         + var1.activeEnabled
         + "\nworldSystem.activeRadius="
         + var1.activeRadius
         + "\nworldSystem.visibleRadius="
         + var1.visibleRadius
         + "\n# Local collision budget multiplier: 1..4. Higher settings use more CPU.\nworldSystem.navigationBudget="
         + var1.navigationBudget
         + "\nworldSystem.footsteps="
         + var1.footsteps
         + "\nworldSystem.localRagdolls="
         + localRagdolls
         + "\nworldSystem.showEquipment="
         + showEquipment
         + "\nworldSystem.disabledCompat="
         + String.join(",", DISABLED_COMPAT)
         + "\ntool.hiddenLayoutTypes="
         + LayoutFilter.hidden()
         + "\ncopyTool.disabledFields="
         + disabledCopyFields().stream().map(Enum::name).collect(Collectors.joining(","))
         + "\n# Scale the planned population with daylight and local precipitation.\nworldSystem.environmentEnabled="
         + var1.environmentEnabled
         + "\n"
         + Arrays.stream(EnvironmentPopulation.Condition.values())
            .map(var0x -> "worldSystem.environment." + var0x.key() + "=" + environmentPercent(var0x) + "\n")
            .collect(Collectors.joining())
         + "# Comma-separated block IDs for full-height and half-height seats. Half-height takes priority for duplicate IDs.\nworldSystem.fullHeightSeatBlocks="
         + CrowdSeat.blockIds(CrowdSeat.Height.FULL)
         + "\nworldSystem.halfHeightSeatBlocks="
         + CrowdSeat.blockIds(CrowdSeat.Height.HALF)
         + "\nworldSystem.umbrellaChance="
         + UmbrellaStyle.percent
         + "\nworldSystem.umbrella.standard.colors="
         + UmbrellaStyle.palette()
         + "\nworldSystem.seatChance="
         + CrowdSeat.chance()
         + "\n# Shadows are off by default. Shader packs control their final appearance.\nworldSystem.shadows="
         + var1.shadows
         + "\nworldSystem.avoidBlocks="
         + var1.avoidBlocks
         + "\nworldSystem.avoidPlayers="
         + var1.avoidPlayers
         + "\n# Player radius: positive avoids, negative approaches, 0 disables interaction.\nworldSystem.playerRadius="
         + playerRadius
         + "\n# Custom-mode standing share: 0..1; preserved but inactive in original-count mode.\n# Original-count mode uses the fixed neutral standing share 0.35.\nworldSystem.standingFraction="
         + var1.standingFraction
         + "\n";
      Path var3 = file();

      try {
         Files.createDirectories(var3.getParent());
         Path var4 = var3.resolveSibling(var3.getFileName() + ".tmp");
         Files.writeString(var4, var2, StandardCharsets.UTF_8);

         try {
            Files.move(var4, var3, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var5) {
            Files.move(var4, var3, StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var6) {
         System.getLogger("Bustling").log(Level.WARNING, "Could not save local world-panel settings: " + var6);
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

   static long allocationRevision() {
      return allocationRevision;
   }

   public static void resetEnvironment() {
      environmentWorld = null;
   }

   static boolean viewPrioritizedActivity() {
      return activeRadius > 64;
   }

   public static boolean active(double var0, double var2, double var4) {
      if (enabled && activeEnabled) {
         Minecraft var6 = Minecraft.getInstance();
         if (var6.player != null && var6.level != null) {
            double var7 = var0 - var6.player.getX();
            double var9 = var2 - var6.player.getY();
            double var11 = var4 - var6.player.getZ();
            int var13 = Math.max(1, Math.min(96, activeRadius));
            return var7 * var7 + var9 * var9 + var11 * var11 <= (double)var13 * var13;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   public static boolean standing(CrowdData.Emitter var0, int var1) {
      return BehaviorRules.standing(var0, var1, effectiveStandingFraction());
   }

   private static double environmentTarget(ClientLevel var0) {
      DimensionType var1 = var0.dimensionType();
      if (environmentEnabled && var1.hasSkyLight()) {
         double var2 = var1.hasFixedTime()
            ? 1.0
            : EnvironmentPopulation.daylight(
               var0.getDayTime(),
               environmentRatio(EnvironmentPopulation.Condition.DAWN),
               environmentRatio(EnvironmentPopulation.Condition.DAY),
               environmentRatio(EnvironmentPopulation.Condition.DUSK),
               environmentRatio(EnvironmentPopulation.Condition.NIGHT)
            );
         double var4 = environmentRatio(EnvironmentPopulation.Condition.CLEAR);
         float var6 = var0.getRainLevel(1.0F);
         LocalPlayer var7 = Minecraft.getInstance().player;
         if (!(var6 <= 0.0F) && var7 != null && var0.hasChunkAt(var7.blockPosition())) {
            BlockPos var8 = var0.getHeightmapPos(Types.MOTION_BLOCKING, var7.blockPosition());

            double var9 = switch (((Biome)var0.getBiome(var8).value()).getPrecipitationAt(var8)) {
               case NONE -> var4;
               case RAIN -> environmentRatio(EnvironmentPopulation.Condition.RAIN);
               case SNOW -> environmentRatio(EnvironmentPopulation.Condition.SNOW);
               default -> throw new IllegalStateException();
            };
            return var2 * EnvironmentPopulation.precipitation(var6, var4, var9);
         } else {
            return var2 * var4;
         }
      } else {
         return 1.0;
      }
   }

   static int environmentPercent(EnvironmentPopulation.Condition var0) {
      return ENVIRONMENT_PERCENT.getOrDefault(var0, var0.defaultPercent);
   }

   static void setEnvironmentPercent(EnvironmentPopulation.Condition var0, int var1) {
      ENVIRONMENT_PERCENT.put(var0, Compat1201.clamp((long)var1, 0, 100));
      save();
   }

   static void resetEnvironmentPercentages() {
      ENVIRONMENT_PERCENT.clear();
      save();
   }

   private static double environmentRatio(EnvironmentPopulation.Condition var0) {
      return environmentPercent(var0) / 100.0;
   }

   private static double environmentRatio(ClientLevel var0, long var1) {
      if (environmentWorld != var0) {
         environmentWorld = var0;
         environmentTick = var1;
         ENVIRONMENT.reset(environmentTarget(var0));
      } else if (environmentTick != var1) {
         ENVIRONMENT.advance(environmentTarget(var0), Math.max(1L, var1 - environmentTick));
         environmentTick = var1;
      }

      return ENVIRONMENT.ratio();
   }

   public static int environmentPercent() {
      ClientLevel var0 = Minecraft.getInstance().level;
      return enabled && var0 != null ? (int)Math.round(100.0 * environmentRatio(var0, var0.getGameTime())) : 100;
   }

   public static long totalPlanned() {
      ClientLevel var0 = Minecraft.getInstance().level;
      if (!enabled || var0 == null) {
         return 0L;
      } else if (serverComputeActive) {
         return CrowdNavigation.serverAllocatedTotal();
      } else {
         updateAllocation(var0);
         return plannedTotal;
      }
   }

   public static int count(CrowdData.Emitter var0) {
      if (enabled && var0 != null && var0.enabled && CrowdRoster.requested(var0) > 0) {
         ClientLevel var1 = Minecraft.getInstance().level;
         if (var1 == null) {
            return 0;
         } else if (serverComputeActive) {
            return CrowdNavigation.serverAllocatedCount(var0);
         } else {
            updateAllocation(var1);
            return ALLOCATION.getOrDefault(var0, 0);
         }
      } else {
         return 0;
      }
   }

   private static void updateAllocation(ClientLevel var0) {
      long var1 = var0.getGameTime();
      if (allocationWorld != var0) {
         allocationWorld = var0;
         allocationTick = Long.MIN_VALUE;
         plannedTotal = -1L;
         formationTotal = 0L;
         requestedTotal = 0L;
         GROUPS.clear();
         String var3 = var0.dimension().location().toString();

         for (CrowdData.Emitter var4 : CrowdData.EMITTERS) {
            if (var4 != null && var4.enabled && !NodeGeometry.openBoundary(var4) && !NodeGeometry.inverted(var4)) {
               int var6 = CrowdRoster.requested(var4);
               if (var6 != 0 && (var4.subLevel == null || DiffuserData.isDiffuser(var4))) {
                  boolean var7 = useEmitterCounts && (var4.dim == null || var4.dim.isBlank());
                  if ((var7 || var3.equals(var4.dim))
                     && (!var4.isLine() || var4.path != null && var4.path.size() >= 2)
                     && (var4.subLevel != null || SablePlots.validSpace(var0, var4, null))) {
                     GROUPS.add(var4);
                     requestedTotal += var6;
                     formationTotal = formationTotal + CrowdRoster.formationCount(var4);
                  }
               }
            }
         }
      }

      if (allocationTick != var1) {
         allocationTick = var1;
         long var13 = useEmitterCounts ? requestedTotal : Math.min(requestedTotal, (long)Compat1201.clamp((long)maxTotal, 0, 1000000));
         long var14 = Math.min(var13, formationTotal);
         long var15 = Math.round((var13 - var14) * environmentRatio(var0, var1));
         long var9 = var14 + var15;
         if (var9 != plannedTotal) {
            plannedTotal = var9;
            ALLOCATION.clear();
            if (var9 != 0L) {
               if (var9 != requestedTotal) {
                  allocateShares(var14, formationTotal, true);
                  allocateShares(var15, requestedTotal - formationTotal, false);
               } else {
                  for (CrowdData.Emitter var11 : GROUPS) {
                     ALLOCATION.put(var11, CrowdRoster.requested(var11));
                  }
               }
            }
         }
      }
   }

   private static void allocateShares(long var0, long var2, boolean var4) {
      if (var0 != 0L) {
         ArrayList var5 = new ArrayList(GROUPS.size());
         long var6 = 0L;

         for (CrowdData.Emitter var8 : GROUPS) {
            int var10 = CrowdRoster.formationCount(var8);
            int var11 = var4 ? var10 : CrowdRoster.requested(var8) - var10;
            if (var11 != 0) {
               WorldSystem.Share var12 = WorldSystem.Share.of(var8, var11, var0, var2);
               var5.add(var12);
               if (var12.count() > 0) {
                  ALLOCATION.merge(var8, var12.count(), Integer::sum);
               }

               var6 += var12.count();
            }
         }

         var5.sort(
            Comparator.comparingLong(WorldSystem.Share::remainder).reversed().thenComparing(var0x -> var0x.emitter().id == null ? "" : var0x.emitter().id)
         );

         for (int var13 = 0; var13 < var0 - var6; var13++) {
            WorldSystem.Share var14 = (WorldSystem.Share)var5.get(var13);
            ALLOCATION.merge(var14.emitter(), 1, Integer::sum);
         }
      }
   }

   private record Preferences(
      boolean enabled,
      boolean useEmitterCounts,
      boolean shadows,
      boolean activeEnabled,
      boolean environmentEnabled,
      boolean avoidBlocks,
      boolean avoidPlayers,
      boolean footsteps,
      int maxTotal,
      int activeRadius,
      int visibleRadius,
      int navigationBudget,
      double standingFraction,
      int detailRange
   ) {
      static WorldSystem.Preferences capture() {
         return new WorldSystem.Preferences(
            WorldSystem.enabled,
            WorldSystem.useEmitterCounts,
            WorldSystem.shadows,
            WorldSystem.activeEnabled,
            WorldSystem.environmentEnabled,
            WorldSystem.avoidBlocks,
            WorldSystem.avoidPlayers,
            WorldSystem.footsteps,
            WorldSystem.maxTotal,
            WorldSystem.activeRadius,
            WorldSystem.visibleRadius,
            WorldSystem.navigationBudget,
            WorldSystem.standingFraction,
            WorldSystem.detailRange
         );
      }

      void apply() {
      }
   }

   private record Share(CrowdData.Emitter emitter, int count, long remainder) {
      static WorldSystem.Share of(CrowdData.Emitter var0, int var1, long var2, long var4) {
         if (var2 <= Long.MAX_VALUE / var1) {
            long var8 = var2 * var1;
            return new WorldSystem.Share(var0, (int)(var8 / var4), var8 % var4);
         } else {
            BigInteger var6 = BigInteger.valueOf(var2).multiply(BigInteger.valueOf(var1));
            BigInteger[] var7 = var6.divideAndRemainder(BigInteger.valueOf(var4));
            return new WorldSystem.Share(var0, var7[0].intValueExact(), var7[1].longValueExact());
         }
      }
   }
}
