package dev.bustling;

import java.io.IOException;
import java.io.StringReader;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap.Types;

final class BehaviorRules {
   boolean environment = true;
   int chance = 20;
   int standingPercent;
   final Map<String, CrowdSeat.Height> seats = new LinkedHashMap<>();
   final Map<EnvironmentPopulation.Condition, Integer> percentages = new EnumMap<>(EnvironmentPopulation.Condition.class);

   static boolean standing(CrowdData.Emitter var0, int var1, double var2) {
      if (var2 <= 0.0) {
         return false;
      } else if (var2 >= 1.0) {
         return true;
      } else {
         long var4 = (var0.id == null ? 0 : var0.id.hashCode()) * 7919L + var1 * 104729L + 26536589849L;
         var4 = (var4 ^ var4 >>> 30) * -4658895280553007687L;
         var4 = (var4 ^ var4 >>> 27) * -7723592293110705685L;
         return ((var4 ^ var4 >>> 31) >>> 11) * 1.110223E-16F < var2;
      }
   }

   static BehaviorRules parse(String var0) {
      Properties var1 = new Properties();
      if (var0.length() > 12000) {
         throw new IllegalArgumentException("Oversized behavior profile");
      } else {
         try {
            var1.load(new StringReader(var0));
         } catch (IOException var7) {
            throw new IllegalArgumentException(var7);
         }

         BehaviorRules var2 = new BehaviorRules();
         var2.environment = Boolean.parseBoolean(var1.getProperty("environment", "true"));
         var2.standingPercent = Compat1201.clamp((long)Integer.parseInt(var1.getProperty("standing", "0")), 0, 100);
         var2.chance = Compat1201.clamp((long)Integer.parseInt(var1.getProperty("chance", "20")), 0, 100);

         EnvironmentPopulation.Condition[] var6;
         for (EnvironmentPopulation.Condition var3 : var6 = EnvironmentPopulation.Condition.values()) {
            var2.percentages.put(var3, Compat1201.clamp((long)Integer.parseInt(var1.getProperty(var3.key(), var3.defaultPercent + "")), 0, 100));
         }

         for (CrowdSeat.Height var8 : CrowdSeat.Height.values()) {
            CrowdSeat.read(var2.seats, var1.getProperty(var8.name(), ""), var8);
         }

         return var2;
      }
   }

   String encode() {
      StringBuilder var1 = new StringBuilder("environment=").append(this.environment).append("\nchance=").append(this.chance).append('\n');
      var1.append("standing=").append(this.standingPercent).append('\n');

      EnvironmentPopulation.Condition[] var5;
      for (EnvironmentPopulation.Condition var2 : var5 = EnvironmentPopulation.Condition.values()) {
         var1.append(var2.key()).append('=').append(this.percent(var2)).append('\n');
      }

      for (CrowdSeat.Height var8 : CrowdSeat.Height.values()) {
         var1.append(var8.name()).append('=');

         for (Entry var6 : this.seats.entrySet()) {
            if (var6.getValue() == var8) {
               var1.append((String)var6.getKey()).append(',');
            }
         }

         var1.append('\n');
      }

      return var1.toString();
   }

   int percent(EnvironmentPopulation.Condition var1) {
      return this.percentages.getOrDefault(var1, var1.defaultPercent);
   }

   private double ratio(EnvironmentPopulation.Condition var1) {
      return this.percent(var1) * 0.01;
   }

   double target(Level var1, BlockPos var2) {
      DimensionType var3 = var1.dimensionType();
      if (this.environment && var3.hasSkyLight()) {
         double var4 = var3.hasFixedTime()
            ? 1.0
            : EnvironmentPopulation.daylight(
               var1.getDayTime(),
               this.ratio(EnvironmentPopulation.Condition.DAWN),
               this.ratio(EnvironmentPopulation.Condition.DAY),
               this.ratio(EnvironmentPopulation.Condition.DUSK),
               this.ratio(EnvironmentPopulation.Condition.NIGHT)
            );
         double var6 = this.ratio(EnvironmentPopulation.Condition.CLEAR);
         float var8 = var1.getRainLevel(1.0F);
         if (!(var8 <= 0.0F) && var2 != null && var1.hasChunkAt(var2)) {
            BlockPos var9 = var1.getHeightmapPos(Types.MOTION_BLOCKING, var2);

            double var10 = switch (((Biome)var1.getBiome(var9).value()).getPrecipitationAt(var9)) {
               case NONE -> var6;
               case RAIN -> this.ratio(EnvironmentPopulation.Condition.RAIN);
               case SNOW -> this.ratio(EnvironmentPopulation.Condition.SNOW);
               default -> throw new IllegalStateException();
            };
            return var4 * EnvironmentPopulation.precipitation(var8, var6, var10);
         } else {
            return var4 * var6;
         }
      } else {
         return 1.0;
      }
   }
}
