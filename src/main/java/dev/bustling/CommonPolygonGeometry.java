package dev.bustling;

import java.util.ArrayList;
import java.util.List;

final class CommonPolygonGeometry {
   private static double cross(double[] var0, double[] var1, double[] var2) {
      return (var1[0] - var0[0]) * (var2[2] - var0[2]) - (var1[2] - var0[2]) * (var2[0] - var0[0]);
   }

   private static boolean triangle(double[] var0, double[] var1, double[] var2, double[] var3, double var4) {
      return cross(var0, var1, var3) * var4 >= -1.0E-9 && cross(var1, var2, var3) * var4 >= -1.0E-9 && cross(var2, var0, var3) * var4 >= -1.0E-9;
   }

   public static List<int[]> triangulate(List<double[]> var0) {
      ArrayList var1 = new ArrayList();
      ArrayList var2 = new ArrayList();
      double var3 = 0.0;

      for (int var5 = 0; var5 < var0.size(); var5++) {
         var2.add(var5);
         double[] var6 = (double[])var0.get(var5);
         double[] var7 = (double[])var0.get((var5 + 1) % var0.size());
         var3 += var6[0] * var7[2] - var7[0] * var6[2];
      }

      double var15 = var3 >= 0.0 ? 1 : -1;

      while (var2.size() > 3) {
         boolean var16 = false;

         for (int var8 = 0; var8 < var2.size(); var8++) {
            int var9 = (Integer)var2.get((var8 + var2.size() - 1) % var2.size());
            int var10 = (Integer)var2.get(var8);
            int var11 = (Integer)var2.get((var8 + 1) % var2.size());
            if (!(cross((double[])var0.get(var9), (double[])var0.get(var10), (double[])var0.get(var11)) * var15 <= 1.0E-9)) {
               boolean var12 = false;

               for (int var13 : (List<Integer>)var2) {
                  if (var13 != var9
                     && var13 != var10
                     && var13 != var11
                     && triangle((double[])var0.get(var9), (double[])var0.get(var10), (double[])var0.get(var11), (double[])var0.get(var13), var15)) {
                     var12 = true;
                     break;
                  }
               }

               if (!var12) {
                  var1.add(new int[]{var9, var10, var11});
                  var2.remove(var8);
                  var16 = true;
                  break;
               }
            }
         }

         if (!var16) {
            return List.of();
         }
      }

      if (var2.size() == 3) {
         var1.add(new int[]{(Integer)var2.get(0), (Integer)var2.get(1), (Integer)var2.get(2)});
      }

      return var1;
   }
}
