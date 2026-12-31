package dev.bustling;

import java.util.ArrayList;

final class FormationTrail {
   private final ArrayList<FormationTrail.Mark> marks = new ArrayList<>();
   private int first;
   private double distance;
   private FormationTrail.Position head;

   boolean isInitialized() {
      return this.head != null && !this.marks.isEmpty();
   }

   void reset(double var1, double var3, double var5) {
      this.marks.clear();
      this.first = 0;
      this.distance = 0.0;
      this.head = new FormationTrail.Position(var1, var3, var5);
      this.marks.add(new FormationTrail.Mark(0.0, this.head));
   }

   void advance(double var1, double var3, double var5) {
      if (Double.isFinite(var1) && Double.isFinite(var3)) {
         if (this.head != null && !this.marks.isEmpty()) {
            double var7 = var1 - this.head.x;
            double var9 = var3 - this.head.z;
            double var11 = Math.hypot(var7, var9);
            if (!(var11 < 1.0E-6)) {
               this.distance += var11;
               double var13 = Math.atan2(var7, var9);
               FormationTrail.Mark var15 = Compat1201.last(this.marks);
               double var16 = var13 - var15.position.yaw;
               if (this.distance - var15.distance >= 0.24 || this.distance - var15.distance >= 0.09 && Math.cos(var16) < 0.94) {
                  this.marks.add(new FormationTrail.Mark(this.distance, new FormationTrail.Position(var1, var3, var13)));
               }

               for (this.head = new FormationTrail.Position(var1, var3, var13); this.first + 1 < this.marks.size(); this.first++) {
                  double var10001 = this.distance - var5;
                  if (!(this.marks.get(this.first + 1).distance < var10001 - 0.65)) {
                     break;
                  }
               }

               if (this.first >= 32) {
                  this.marks.subList(0, this.first).clear();
                  this.first = 0;
               }
            }
         } else {
            this.reset(var1, var3, 0.0);
         }
      }
   }

   FormationTrail.Position slot(double var1, double var3, double var5) {
      if (this.head != null && !this.marks.isEmpty()) {
         FormationTrail.Position var7 = this.at(var1);
         double var8 = var5 > var1 ? this.at(var5).yaw : var7.yaw;
         return new FormationTrail.Position(var7.x + var3 * Math.cos(var8), var7.z - var3 * Math.sin(var8), var8);
      } else {
         return null;
      }
   }

   private FormationTrail.Position at(double var1) {
      double var3 = this.distance - var1;
      if (!(var3 >= this.distance - 1.0E-6) && !this.marks.isEmpty()) {
         int var5 = Math.max(0, Math.min(this.first, this.marks.size() - 1));
         FormationTrail.Mark var6 = this.marks.get(var5);
         if (var3 <= var6.distance) {
            FormationTrail.Position var19 = var6.position;
            double var20 = var3 - var6.distance;
            return new FormationTrail.Position(var19.x + Math.sin(var19.yaw) * var20, var19.z + Math.cos(var19.yaw) * var20, var19.yaw);
         } else {
            int var7 = var5;
            int var8 = this.marks.size() - 1;

            while (var7 < var8) {
               int var9 = var7 + var8 + 1 >>> 1;
               if (this.marks.get(var9).distance <= var3) {
                  var7 = var9;
               } else {
                  var8 = var9 - 1;
               }
            }

            FormationTrail.Mark var21 = this.marks.get(var7);
            FormationTrail.Mark var10 = var7 + 1 < this.marks.size() ? this.marks.get(var7 + 1) : new FormationTrail.Mark(this.distance, this.head);
            double var11 = var10.distance - var21.distance;
            double var13 = var11 > 1.0E-9 ? (var3 - var21.distance) / var11 : 1.0;
            FormationTrail.Position var15 = var21.position;
            FormationTrail.Position var16 = var10.position;
            double var17 = var15.yaw + Math.atan2(Math.sin(var16.yaw - var15.yaw), Math.cos(var16.yaw - var15.yaw)) * var13;
            return new FormationTrail.Position(var15.x + (var16.x - var15.x) * var13, var15.z + (var16.z - var15.z) * var13, var17);
         }
      } else {
         return this.head;
      }
   }

   private record Mark(double distance, FormationTrail.Position position) {
   }

   record Position(double x, double z, double yaw) {
   }
}
