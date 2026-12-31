package dev.bustling;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class CrowdSpacing {
   private static final double CELL = 2.0;
   private static final double COMFORT_PADDING = 0.06;
   private static final double MAX_MOVE = 1.1;
   private static final double EPSILON = 1.0E-8;
   private final Map<Long, List<CrowdSpacing.Body>> cells = new HashMap<>();
   private final ArrayDeque<List<CrowdSpacing.Body>> spareBuckets = new ArrayDeque<>();
   private double largestRadius;
   private double longestReservation;

   void clear() {
      for (List var1 : this.cells.values()) {
         var1.clear();
         if (this.spareBuckets.size() < 512) {
            this.spareBuckets.addLast(var1);
         }
      }

      this.cells.clear();
      this.largestRadius = this.longestReservation = 0.0;
   }

   void add(CrowdSpacing.Body var1, double var2, double var4, double var6, double var8, double var10, double var12, double var14) {
      var1.x = var2;
      var1.y = var4;
      var1.z = var6;
      var1.radius = var8;
      var1.height = var10;
      this.largestRadius = Math.max(this.largestRadius, var8);
      this.reserve(var1, var12, var14);
      this.cells
         .computeIfAbsent(
            key(cell(var2), cell(var6)), var1x -> (List<CrowdSpacing.Body>)(this.spareBuckets.isEmpty() ? new ArrayList<>() : Compat1201.removeLast(this.spareBuckets))
         )
         .add(var1);
   }

   void reserve(CrowdSpacing.Body var1, double var2, double var4) {
      var1.targetX = var2;
      var1.targetZ = var4;
      var1.reservationLength = Math.hypot(var2 - var1.x, var4 - var1.z);
      this.longestReservation = Math.max(this.longestReservation, var1.reservationLength);
   }

   void remove(CrowdSpacing.Body var1) {
      List var2 = this.cells.get(key(cell(var1.x), cell(var1.z)));
      if (var2 != null) {
         var2.remove(var1);
      }
   }

   void nearby(CrowdSpacing.Body var1, double var2, double var4, double var6, List<CrowdSpacing.Body> var8) {
      this.nearby(var1, var2, var4, var6, 0.0, false, var8);
   }

   void nearby(CrowdSpacing.Body var1, double var2, double var4, double var6, double var8, List<CrowdSpacing.Body> var10) {
      this.nearby(var1, var2, var4, var6, var8, false, var10);
   }

   void nearbyIncludingFormation(CrowdSpacing.Body var1, double var2, double var4, double var6, List<CrowdSpacing.Body> var8) {
      this.nearby(var1, var2, var4, var6, 0.0, true, var8);
   }

   private void nearby(CrowdSpacing.Body var1, double var2, double var4, double var6, double var8, boolean var10, List<CrowdSpacing.Body> var11) {
      var11.clear();
      double var12 = var1.radius + this.largestRadius + 0.06 + 1.1 + this.longestReservation + var8;
      int var14 = cell(var2 - var12);
      int var15 = cell(var2 + var12);
      int var16 = cell(var6 - var12);
      int var17 = cell(var6 + var12);

      for (int var18 = var14; var18 <= var15; var18++) {
         for (int var19 = var16; var19 <= var17; var19++) {
            List<CrowdSpacing.Body> var20 = this.cells.get(key(var18, var19));
            if (var20 != null) {
               for (CrowdSpacing.Body var21 : var20) {
                  if (var21 != var1
                     && (var10 || !var1.cohesive || !var21.cohesive || var1.formation != var21.formation)
                     && !(var21.y + var21.height <= var4 + 0.1)
                     && !(var4 + var1.height <= var21.y + 0.1)) {
                     double var23 = var2 - var21.x;
                     double var25 = var6 - var21.z;
                     double var27 = clearance(var1, var21) + 0.06 + 1.1 + var21.reservationLength + var8;
                     if (var23 * var23 + var25 * var25 < var27 * var27) {
                        var11.add(var21);
                     }
                  }
               }
            }
         }
      }
   }

   boolean canPlace(CrowdSpacing.Body var1, double var2, double var4, double var6, List<CrowdSpacing.Body> var8) {
      this.nearbyIncludingFormation(var1, var2, var4, var6, var8);

      for (CrowdSpacing.Body var9 : var8) {
         double var11 = clearance(var1, var9) + 0.015;
         double var13 = var2 - var9.x;
         double var15 = var6 - var9.z;
         if (var13 * var13 + var15 * var15 < var11 * var11 - 1.0E-8
            || entersClearance(var13, var15, var9.x - var9.targetX, var9.z - var9.targetZ, var11 * var11)) {
            return false;
         }
      }

      return true;
   }

   static double pressure(CrowdSpacing.Body var0, List<CrowdSpacing.Body> var1, double var2, double var4, double[] var6) {
      return pressure(var0, var1, var2, var4, var6, false);
   }

   static double pressure(CrowdSpacing.Body var0, List<CrowdSpacing.Body> var1, double var2, double var4, double[] var6, boolean var7) {
      double var8 = 0.0;
      double var10 = 0.0;
      double var12 = 0.0;

      for (CrowdSpacing.Body var14 : var1) {
         if (!var7 || var14.formation == null) {
            double var16 = var2 - var14.x;
            double var18 = var4 - var14.z;
            double var20 = clearance(var0, var14);
            double var22 = var20 + 0.06;
            double var24 = var16 * var16 + var18 * var18;
            if (!(var24 >= var22 * var22)) {
               var12 += Math.max(0.0, var20 * var20 - var24);
               if (var24 < 1.0E-8) {
                  long var26 = Math.min(var0.id, var14.id);
                  long var28 = Math.max(var0.id, var14.id);
                  double var30 = Math.floorMod(var26 * 73856093L + var28 * 19349663L, 6283) / 1000.0;
                  double var32 = var0.id < var14.id ? 1 : -1;
                  var8 += Math.cos(var30) * var32 * var22;
                  var10 += Math.sin(var30) * var32 * var22;
               } else {
                  double var36 = Math.sqrt(var24);
                  double var37 = (var22 - var36) / var36;
                  var8 += var16 * var37;
                  var10 += var18 * var37;
               }
            }
         }
      }

      double var34 = Math.hypot(var8, var10);
      double var35 = var34 > 0.25 ? 0.25 / var34 : 1.0;
      var6[0] = var8 * var35;
      var6[1] = var10 * var35;
      return var12;
   }

   static boolean permits(CrowdSpacing.Body var0, List<CrowdSpacing.Body> var1, double var2, double var4, double var6, double var8) {
      return permits(var0, var1, var2, var4, var6, var8, 0.0);
   }

   static boolean permits(CrowdSpacing.Body var0, List<CrowdSpacing.Body> var1, double var2, double var4, double var6, double var8, double var10) {
      double var12 = 0.0;
      double var14 = 0.0;

      for (CrowdSpacing.Body var16 : var1) {
         double var18 = var2 - var16.x;
         double var20 = var4 - var16.z;
         double var22 = var2 - var16.targetX;
         double var24 = var4 - var16.targetZ;
         double var26 = clearance(var0, var16);
         double var28 = var26 * var26;
         double var30 = Math.max(var26 - 0.035, var26 * 0.95);
         double var32 = var10 > 0.0 ? Math.max(var30 * var30, var28 - var10 * 0.6) : var28;
         if (entersClearance(var18, var20, var6, var8, var32)
            || entersClearance(var22, var24, var6, var8, var32)
            || entersClearance(var18, var20, var6 + var22 - var18, var8 + var24 - var20, var32)) {
            return false;
         }

         var12 += Math.max(0.0, var28 - (var18 * var18 + var20 * var20));
         var14 += Math.max(0.0, var28 - ((var18 + var6) * (var18 + var6) + (var20 + var8) * (var20 + var8)));
      }

      return var10 > 0.0 ? var14 < var10 - 1.0E-8 : var14 <= var12 + 1.0E-8;
   }

   static boolean blocksStep(CrowdSpacing.Body var0, CrowdSpacing.Body var1, double var2, double var4, double var6, double var8) {
      return blocksStep(var0, var1, var2, var4, var6, var8, 1.0);
   }

   static boolean blocksStep(CrowdSpacing.Body var0, CrowdSpacing.Body var1, double var2, double var4, double var6, double var8, double var10) {
      double var12 = var2 - var1.x;
      double var14 = var4 - var1.z;
      double var16 = var2 - var1.targetX;
      double var18 = var4 - var1.targetZ;
      double var20 = clearance(var0, var1) * var10;
      double var22 = var20 * var20;
      return entersClearance(var12, var14, var6, var8, var22)
         || entersClearance(var16, var18, var6, var8, var22)
         || entersClearance(var12, var14, var6 + var16 - var12, var8 + var18 - var14, var22)
         || Math.max(0.0, var22 - ((var12 + var6) * (var12 + var6) + (var14 + var8) * (var14 + var8)))
            > Math.max(0.0, var22 - (var12 * var12 + var14 * var14)) + 1.0E-8;
   }

   static boolean clearsAlongside(
      CrowdSpacing.Body var0, CrowdSpacing.Body var1, double var2, double var4, double var6, double var8, double var10, double var12, double var14
   ) {
      double var16 = var1.x - var2;
      double var18 = var1.z - var4;
      double var20 = var10 - var6;
      double var22 = var12 - var8;
      double var24 = var14 * (var0.radius + var1.radius);
      double var26 = var24 * var24;
      double var28 = var16 * var16 + var18 * var18;
      double var30 = var20 * var20 + var22 * var22;
      return var28 < var26 ? var30 > var28 + 0.015 : var30 >= var26 && !entersClearance(var16, var18, var20 - var16, var22 - var18, var26);
   }

   static CrowdSpacing.Yield yieldForFormation(CrowdSpacing.Body var0, List<CrowdSpacing.Body> var1, double var2, double var4) {
      if (var0.formation != null) {
         return null;
      } else {
         double var6 = 0.0;
         CrowdSpacing.Yield var8 = null;

         for (CrowdSpacing.Body var9 : var1) {
            if (var9.formation != null) {
               double var11 = var9.targetX - var9.x;
               double var13 = var9.targetZ - var9.z;
               double var15 = Math.hypot(var11, var13);
               if (var15 <= 0.02 && var9.leader) {
                  var11 = var9.intentX;
                  var13 = var9.intentZ;
                  var15 = Math.hypot(var11, var13);
               }

               double var17 = var2 - var9.x;
               double var19 = var4 - var9.z;
               double var21 = clearance(var0, var9) + 0.34;
               if (var15 > 0.02) {
                  var11 /= var15;
                  var13 /= var15;
                  double var23 = var17 * var11 + var19 * var13;
                  double var25 = var17 * var13 - var19 * var11;
                  if (!(var23 < -0.18) && !(var23 > (var9.leader ? 1.9 : 1.65))) {
                     double var27 = (var21 - Math.abs(var25)) * (1.0 - Math.max(0.0, var23) * 0.24);
                     if (!(var27 <= var6)) {
                        double var29 = Math.abs(var25) < 0.04 ? (var0.id < var9.id ? -1 : 1) : Math.signum(var25);
                        var6 = var27;
                        var8 = new CrowdSpacing.Yield(var29 * var13 + 0.32 * var11, -var29 * var11 + 0.32 * var13, var11, var13, var25);
                     }
                  }
               } else {
                  double var33 = Math.hypot(var17, var19);
                  double var34 = var21 * 0.72 - var33;
                  if (!(var34 <= var6)) {
                     var6 = var34;
                     var8 = new CrowdSpacing.Yield(
                        var33 > 0.001 ? var17 / var33 : (var0.id < var9.id ? -1 : 1), var33 > 0.001 ? var19 / var33 : 0.0, 0.0, 0.0, 0.0
                     );
                  }
               }
            }
         }

         return var8;
      }
   }

   static boolean yieldForRetreat(CrowdSpacing.Body var0, List<CrowdSpacing.Body> var1, double var2, double var4, double var6, double var8, double[] var10) {
      double var11 = var2 - var6;
      double var13 = var4 - var8;
      double var15 = 0.0;

      for (CrowdSpacing.Body var17 : var1) {
         double var19 = var17.x - var6;
         double var21 = var17.z - var8;
         double var23 = Math.hypot(var19, var21);
         if (!(var23 < 0.001) && !(var23 >= 1.998)) {
            double var25 = var19 / var23;
            double var27 = var21 / var23;
            double var29 = var11 * var25 + var13 * var27;
            double var31 = -var11 * var27 + var13 * var25;
            double var33 = clearance(var0, var17) + 0.06;
            if (!(var29 < var23) && !(var29 > 2.2 + var33)) {
               double var35 = var33 - Math.abs(var31);
               if (!(var35 <= var15)) {
                  var15 = var35;
                  double var37 = Math.abs(var31) < 0.015 ? (var0.id < var17.id ? -1 : 1) : Math.signum(var31);
                  var10[0] = -var27 * var37 + var25 * 0.35;
                  var10[1] = var25 * var37 + var27 * 0.35;
               }
            }
         }
      }

      return var15 > 0.0;
   }

   static int approachSide(CrowdSpacing.Body var0, List<CrowdSpacing.Body> var1, double var2, double var4, double var6, double var8, int var10) {
      double var11 = 0.0;

      for (CrowdSpacing.Body var13 : var1) {
         double var15 = var13.targetX - var2;
         double var17 = var13.targetZ - var4;
         double var19 = var15 * var6 + var17 * var8;
         double var21 = -var15 * var8 + var17 * var6;
         double var23 = clearance(var0, var13);
         if (!(var19 < -var23 * 0.35) && !(var19 > var23 * 2.5) && !(Math.abs(var21) > var23 * 2.5)) {
            double var25 = Compat1201.clamp(1.0 - Math.abs(var19 - var23) / (1.5 * var23), 0.0, 1.0);
            var11 += var25 * Compat1201.clamp(var21 / var23, -1.0, 1.0);
         }
      }

      return Math.abs(var11) < 0.25 ? var10 : (var11 > 0.0 ? -1 : 1);
   }

   private static boolean entersClearance(double var0, double var2, double var4, double var6, double var8) {
      if (var0 * var0 + var2 * var2 < var8 - 1.0E-8) {
         return false;
      } else {
         double var10 = var4 * var4 + var6 * var6;
         if (var10 < 1.0E-8) {
            return false;
         } else {
            double var12 = Compat1201.clamp(-(var0 * var4 + var2 * var6) / var10, 0.0, 1.0);
            double var14 = var0 + var4 * var12;
            double var16 = var2 + var6 * var12;
            return var14 * var14 + var16 * var16 < var8 - 1.0E-8;
         }
      }
   }

   private static double clearance(CrowdSpacing.Body var0, CrowdSpacing.Body var1) {
      double var2 = var0.radius + var1.radius;
      return var0.formation != null && var0.formation == var1.formation ? 0.58 * var2 : var2;
   }

   private static int cell(double var0) {
      return (int)Math.floor(var0 / 2.0);
   }

   private static long key(int var0, int var1) {
      return (long)var0 << 32 ^ var1 & 4294967295L;
   }

   static final class Body {
      final long id;
      final CrowdSpacing.Passage passage = new CrowdSpacing.Passage();
      Object formation;
      boolean cohesive;
      boolean leader;
      double intentX;
      double intentZ;
      double x;
      double y;
      double z;
      double radius;
      double height;
      double targetX;
      double targetZ;
      double reservationLength;

      Body(long var1) {
         this.id = var1;
      }
   }

   static final class Passage {
      double fx;
      double fz;
      double originX;
      double originZ;
      double stepX;
      double stepZ;
      double exit;
      long until = Long.MIN_VALUE;
      long retry;
      long timeout;
      boolean yield;
      private CrowdSpacing.Passage.Window window;

      private void start(double var1, double var3, double var5, double var7, long var9, boolean var11) {
         this.originX = var1;
         this.originZ = var3;
         this.fx = var5;
         this.fz = var7;
         this.yield = var11;
         this.exit = 2.3;
         this.until = var9 + 38L;
         this.timeout = var9 + 122L;
      }

      boolean plan(
         CrowdSpacing.Body var1,
         List<CrowdSpacing.Body> var2,
         double var3,
         double var5,
         double var7,
         double var9,
         double var11,
         long var13,
         CrowdSpacing.Walkable var15
      ) {
         if (var13 > this.until) {
            if (var13 < this.retry) {
               return false;
            }

            for (CrowdSpacing.Body var16 : var2) {
               if (var16.formation == null) {
                  double var18 = var16.x - var3;
                  double var20 = var16.z - var5;
                  double var22 = var18 * var7 + var20 * var9;
                  if (!(var22 < 0.1) && !(var22 > 2.5) && !(Math.abs(var18 * var9 - var20 * var7) > CrowdSpacing.clearance(var1, var16))) {
                     CrowdSpacing.Passage var24 = var16.passage;
                     if (var13 <= var24.until && var7 * var24.fx + var9 * var24.fz > 0.8 && var22 < 1.25 && var24.timeout > var13 + 8L) {
                        this.start(var3, var5, var24.fx, var24.fz, var13, var24.yield);
                        this.timeout = var24.timeout;
                        this.window = var24.window;
                        double var38 = (var24.originX - var3) * this.fx + (var24.originZ - var5) * this.fz;
                        this.exit = Math.min(8.0, var24.exit + var38);
                        this.until = Math.min(this.timeout, var24.yield ? var24.until : var13 + (long)(this.exit / Math.max(var11, 0.04)) + 6L);
                        if (!this.yield) {
                           this.window.clearAt = Math.max(this.window.clearAt, this.until);
                        }
                        break;
                     }

                     if (var13 > var24.until && !((var16.targetX - var16.x) * var7 + (var16.targetZ - var16.z) * var9 > -0.005)) {
                        this.retry = var13 + 4L;
                        double var25 = Math.min(1.1, var22 * 0.65);
                        double var27 = var3 + var7 * var25;
                        double var29 = var5 + var9 * var25;
                        double var31 = CrowdSpacing.clearance(var1, var16) * 0.8;
                        if (var15.test(var27 + var9 * var31, var29 - var7 * var31)
                           || var15.test(var27 - var9 * var31, var29 + var7 * var31)
                           || !var15.test(var27, var29)) {
                           return false;
                        }

                        boolean var33 = var1.id > var16.id;
                        this.start(var3, var5, var7, var9, var13, var33);
                        var24.start(var16.x, var16.z, -var7, -var9, var13, !var33);
                        this.window = var24.window = new CrowdSpacing.Passage.Window();
                        this.window.clearAt = this.until;
                        break;
                     }
                  }
               }
            }
         }

         if (var13 > this.until) {
            return false;
         } else if (!(var7 * this.fx + var9 * this.fz < 0.3) && (this.yield || var15.test(var3 + this.fx * var11, var5 + this.fz * var11))) {
            double var34 = (var3 - this.originX) * this.fx + (var5 - this.originZ) * this.fz;
            double var35 = (var3 - this.originX) * this.fz - (var5 - this.originZ) * this.fx;
            this.stepX = this.stepZ = 0.0;
            if (!this.yield) {
               if (var34 > this.exit) {
                  this.until = var13 - 1L;
                  return false;
               }

               this.stepX = this.fx * var11;
               this.stepZ = this.fz * var11;
            } else {
               this.until = Math.max(this.until, Math.min(this.timeout + 28L, this.window.clearAt + 10L + (long)(5.0 * (this.exit - 2.3))));
               double var36 = this.until - var13 < 14L ? 0.0 : var1.radius * 2.0 + 0.22;
               if (var36 == 0.0 && Math.abs(var35) >= 1.0E-5) {
                  this.until = Math.max(this.until, Math.min(this.timeout + 35L, var13 + 3L));
               }

               double var37 = Compat1201.clamp(var36 - var35, -var11, var11);
               if (Math.abs(var37) < 1.0E-5) {
                  if (var36 == 0.0) {
                     this.yield = false;
                     this.until = var13 + Math.min(120L, (long)(this.exit / Math.max(0.04, var11)) + 8L);
                     this.timeout = this.until;
                     this.window = new CrowdSpacing.Passage.Window();
                  }

                  return true;
               }

               this.stepX = this.fz * var37;
               this.stepZ = -this.fx * var37;
               if (var37 > 0.0 && !var15.test(var3 + this.stepX, var5 + this.stepZ)) {
                  this.stepX = -this.fx * var11;
                  this.stepZ = -this.fz * var11;
               }
            }

            return true;
         } else {
            this.until = var13 - 1L;
            this.retry = var13 + 5L;
            return false;
         }
      }

      private static final class Window {
         long clearAt;
      }
   }

   static final class Traffic {
      private double forwardX;
      private double forwardZ;
      private double speed;
      private double look;
      private double positive;
      private double negative;
      private double closest;
      private double lateral;
      private double gap;
      private double closing;
      private boolean oncoming;

      void begin(double var1, double var3, double var5) {
         this.forwardX = var1;
         this.forwardZ = var3;
         this.speed = var5;
         this.look = Compat1201.clamp(var5 * 0.9 + 0.65, 1.65, 2.8);
         this.positive = this.negative = 0.0;
         this.closest = Double.POSITIVE_INFINITY;
      }

      void observe(double var1, double var3, double var5, double var7, double var9) {
         double var11 = var1 * this.forwardX + var3 * this.forwardZ;
         if (!(var11 < -0.15) && !(var11 > this.look)) {
            double var13 = var1 * this.forwardZ - var3 * this.forwardX;
            double var15 = Math.abs(var13);
            if (!(var15 > var9 + 0.95)) {
               if (var15 > 0.1) {
                  double var17 = (1.0 - Math.max(0.0, var11) / this.look) * Compat1201.clamp((var9 + 0.95 - var15) * 1.5, 0.0, 1.0);
                  if (var13 > 0.0) {
                     this.positive += var17;
                  } else {
                     this.negative += var17;
                  }
               }

               if (!(var11 <= 0.04) && !(var11 >= this.closest) && !(var15 >= var9 + 0.12)) {
                  double var22 = var5 * this.forwardX + var7 * this.forwardZ;
                  if (!(var22 >= this.speed * 0.88) && (!(var22 >= -0.15) || !(var15 >= var9))) {
                     double var19 = this.speed - var22;
                     boolean var21 = var22 < -0.15;
                     if (var21 || !(var11 > var9 + 0.18 + var19 * 0.62)) {
                        this.closest = var11;
                        this.lateral = var13;
                        this.gap = var9;
                        this.closing = var19;
                        this.oncoming = var21;
                     }
                  }
               }
            }
         }
      }

      double turn(int var1) {
         if (Double.isFinite(this.closest) && !(this.speed <= 0.05)) {
            int var2;
            if (Math.abs(this.lateral) > 0.16) {
               var2 = this.lateral > 0.0 ? -1 : 1;
            } else if (this.oncoming) {
               var2 = 1;
            } else if (Math.abs(this.positive - this.negative) > (var1 == 0 ? 0.18 : 0.43)) {
               var2 = this.positive < this.negative ? 1 : -1;
            } else {
               var2 = var1 == 0 ? 1 : var1;
            }

            double var3 = var2 > 0 ? this.positive : this.negative;
            if (!this.oncoming && var3 > 0.75 && this.closest > this.gap + 0.08) {
               return 0.0;
            } else {
               double var5 = this.gap + 0.12 + var2 * this.lateral;
               return var2 * Compat1201.clamp(Math.atan2(var5, Math.max(0.1, this.closest - this.gap * 0.65)), 0.12, 1.12);
            }
         } else {
            return 0.0;
         }
      }

      double paceScale() {
         if (Double.isFinite(this.closest) && !this.oncoming && !(Math.abs(this.lateral) > this.gap * 0.85)) {
            double var1 = Math.max(0.0, this.closest - this.gap - 0.1);
            double var3 = this.speed - this.closing + var1 * 2.2;
            return Compat1201.clamp(var3 / Math.max(0.05, this.speed), 0.28, 1.0);
         } else {
            return 1.0;
         }
      }

      double steer(CrowdSpacing.Body var1, List<CrowdSpacing.Body> var2, double var3, double var5, double var7, double var9, double var11, int var13) {
         this.begin(var7, var9, var11);

         for (CrowdSpacing.Body var14 : var2) {
            this.observe(
               var14.x - var3, var14.z - var5, (var14.targetX - var14.x) * 20.0, (var14.targetZ - var14.z) * 20.0, CrowdSpacing.clearance(var1, var14)
            );
         }

         return this.turn(var13);
      }
   }

   @FunctionalInterface
   interface Walkable {
      boolean test(double var1, double var3);
   }

   record Yield(double dx, double dz, double forwardX, double forwardZ, double across) {
   }
}
