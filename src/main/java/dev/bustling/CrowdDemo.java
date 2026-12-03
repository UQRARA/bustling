package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

public final class CrowdDemo {
   private static final String PREFIX = "demo-";
   private static boolean autoDone = false;
   private static int autoTicks = 0;

   private CrowdDemo() {
   }

   public static void onTick(ClientTickEvent var0) {
        if (var0.phase != net.minecraftforge.event.TickEvent.Phase.END) return;

      if (!autoDone && System.getProperty("bustling.demo") != null) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != null && var1.player != null) {
            if (++autoTicks >= 40) {
               autoDone = true;
               int var2 = spawn();
               if (var2 > 0) {
                  Bustling.LOGGER.info("[Bustling][demo] auto demo spawned: {} ghosts", var2);
               }
            }
         }
      }
   }

   public static int spawn() {
      Minecraft var0 = Minecraft.getInstance();
      if (var0.level != null && var0.player != null) {
         double var1 = var0.player.getX();
         double var3 = var0.player.getY();
         double var5 = var0.player.getZ();
         double var7 = Math.toRadians(var0.player.getYRot());
         double var9 = -Math.sin(var7);
         double var11 = Math.cos(var7);
         double var13 = -var11;
         double var15 = var9;
         CrowdData.EMITTERS.removeIf(var0x -> var0x.id != null && var0x.id.startsWith("demo-"));
         double var17 = var1 + var9 * 20.0;
         double var19 = var5 + var11 * 20.0;
         CrowdData.Emitter var21 = new CrowdData.Emitter("demo-plaza", "region");
         double var22 = 13.0;
         double var24 = areaGround(var0, var17, var19, var22, var22, var3);
         var21.a = new double[]{var17 - var22, var24, var19 - var22};
         var21.b = new double[]{var17 + var22, var24, var19 + var22};
         var21.count = 120;
         var21.speed = 0.85;
         var21.alpha = 0.45;
         var21.size = 1.875;
         var21.maxDist = 96.0;
         CrowdData.EMITTERS.add(var21);
         CrowdData.Emitter var26 = new CrowdData.Emitter("demo-street", "line");
         ArrayList var27 = new ArrayList();
         double[][] var28 = new double[][]{{8.0, 4.5}, {16.0, -4.5}, {25.0, 4.5}, {34.0, -4.0}};

         for (double[] var32 : var28) {
            double var33 = var1 + var9 * var32[0] + var13 * var32[1];
            double var35 = var5 + var11 * var32[0] + var15 * var32[1];
            var27.add(new double[]{var33, ground(var0, var33, var35, var3), var35});
         }

         var26.path = var27;
         var26.count = 45;
         var26.speed = 1.4;
         var26.spread = 1.4;
         var26.alpha = 0.5;
         var26.size = 1.875;
         var26.maxDist = 96.0;
         CrowdData.EMITTERS.add(var26);
         double var37 = var1 + var9 * 7.0 + var13 * 7.0;
         double var38 = var5 + var11 * 7.0 + var15 * 7.0;
         CrowdData.Emitter var39 = new CrowdData.Emitter("demo-group", "region");
         double var34 = areaGround(var0, var37, var38, 2.5, 2.5, var3);
         var39.a = new double[]{var37 - 2.5, var34, var38 - 2.5};
         var39.b = new double[]{var37 + 2.5, var34, var38 + 2.5};
         var39.count = 25;
         var39.speed = 0.6;
         var39.alpha = 0.72;
         var39.size = 1.875;
         var39.maxDist = 96.0;
         CrowdData.EMITTERS.add(var39);
         CrowdData.save();
         return var21.count + var26.count + var39.count;
      } else {
         return 0;
      }
   }

   private static double ground(Minecraft var0, double var1, double var3, double var5) {
      int var7 = (int)Math.floor(var1);
      int var8 = (int)Math.floor(var3);
      int var9 = var0.level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, var7, var8);
      if (var9 <= var0.level.getMinBuildHeight()) {
         return var5;
      } else {
         BlockPos var10 = new BlockPos(var7, var9, var8);
         if (!var0.level.getBlockState(var10).isAir()) {
            var9++;
         }

         return Math.abs(var9 - var5) <= 24.0 ? var9 : var5;
      }
   }

   private static double areaGround(Minecraft var0, double var1, double var3, double var5, double var7, double var9) {
      double[] var11 = new double[]{
         ground(var0, var1 - var5, var3 - var7, var9),
         ground(var0, var1 + var5, var3 - var7, var9),
         ground(var0, var1 - var5, var3 + var7, var9),
         ground(var0, var1 + var5, var3 + var7, var9),
         ground(var0, var1, var3, var9)
      };
      Arrays.sort(var11);
      return var11[2];
   }
}
