package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

final class PlannerLayout {
   static final double INSERT_SPACING = 1.0;
   final String id;
   final String dimension;
   final boolean path;
   final boolean jurisdiction;
   final CrowdData.Emitter original;
   final List<double[]> nodes = new ArrayList<>();
   final Map<Integer, Double> radii = new HashMap<>();
   final Map<Integer, String> junctions = new HashMap<>();
   private final List<double[]> originalNodes;
   private final Map<Integer, Double> originalRadii;
   private final Map<Integer, String> originalJunctions;
   private final String originalBranchAt;
   private final String originalBranchEndAt;
   private final boolean originalClosed;
   boolean closed;
   String branchAt;
   String branchEndAt;

   PlannerLayout(String var1, boolean var2) {
      this(var1, var2, false);
   }

   PlannerLayout(String var1, boolean var2, boolean var3) {
      this.original = null;
      this.dimension = var1;
      this.path = var2;
      this.jurisdiction = !var2 && var3;
      this.id = (var2 ? "line-" : (this.jurisdiction ? "jurisdiction-" : "polygon-")) + UUID.randomUUID().toString().substring(0, 8);
      this.originalNodes = List.of();
      this.originalRadii = Map.of();
      this.originalJunctions = Map.of();
      this.originalBranchAt = null;
      this.originalBranchEndAt = null;
      this.originalClosed = false;
      this.closed = !var2;
   }

   PlannerLayout(CrowdData.Emitter var1) {
      this(var1, true);
   }

   PlannerLayout(CrowdData.Emitter var1, boolean var2) {
      this.original = var2 ? var1 : null;
      this.id = var1.id;
      this.dimension = var1.dim;
      this.path = var1.isLine();
      this.jurisdiction = JurisdictionZones.isJurisdiction(var1);
      List<double[]> var3 = !var2 && !this.path && var1.polygon != null ? var1.polygon : NodeGeometry.controls(var1);
      this.closed = this.path ? var3.size() < var1.path.size() : !NodeGeometry.openBoundary(var1);

      for (double[] var5 : var3) {
         this.nodes.add((double[])var5.clone());
      }

      if (var1.nodeRadii != null) {
         this.radii.putAll(var1.nodeRadii);
      }

      if (this.path && var1.pathJunctions != null) {
         this.junctions.putAll(var1.pathJunctions);
      }

      this.branchAt = this.path ? var1.branchAt : null;
      this.branchEndAt = this.path ? var1.branchEndAt : null;
      this.originalNodes = this.copyNodes();
      this.originalRadii = Map.copyOf(this.radii);
      this.originalJunctions = Map.copyOf(this.junctions);
      this.originalBranchAt = this.branchAt;
      this.originalBranchEndAt = this.branchEndAt;
      this.originalClosed = this.closed;
   }

   boolean canApplyTo(CrowdData.Emitter var1) {
      if (var1 != null && this.dimension.equals(var1.dim) && this.id.equals(var1.id) && var1.isLine() == this.path) {
         List var2 = NodeGeometry.controls(var1);
         boolean var3 = this.path ? var2.size() < var1.path.size() : !NodeGeometry.openBoundary(var1);
         if (this.originalClosed != var3) {
            return false;
         } else if (var2.size() != this.originalNodes.size()) {
            return false;
         } else if (!this.originalRadii.equals(var1.nodeRadii == null ? Map.of() : var1.nodeRadii)) {
            return false;
         } else if (this.originalJunctions.equals(var1.pathJunctions == null ? Map.of() : var1.pathJunctions)
            && Objects.equals(this.originalBranchAt, var1.branchAt)
            && Objects.equals(this.originalBranchEndAt, var1.branchEndAt)) {
            for (int var4 = 0; var4 < var2.size(); var4++) {
               if (!Arrays.equals((double[])var2.get(var4), this.originalNodes.get(var4))) {
                  return false;
               }
            }

            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   boolean dirty() {
      return this.geometryChanged()
         || !this.radii.equals(this.originalRadii)
         || !this.junctions.equals(this.originalJunctions)
         || !Objects.equals(this.branchAt, this.originalBranchAt)
         || !Objects.equals(this.branchEndAt, this.originalBranchEndAt);
   }

   boolean geometryChanged() {
      if (this.original == null) {
         return !this.nodes.isEmpty();
      } else if (this.closed == this.originalClosed && this.nodes.size() == this.originalNodes.size()) {
         for (int var1 = 0; var1 < this.nodes.size(); var1++) {
            if (!Arrays.equals(this.nodes.get(var1), this.originalNodes.get(var1))) {
               return true;
            }
         }

         return false;
      } else {
         return true;
      }
   }

   boolean add(int var1, double[] var2) {
      if (this.branchEndAt != null && var1 == this.nodes.size()) {
         return false;
      } else if (this.nodes.size() < (this.path ? (this.closed ? 1023 : 1024) : 64) && !this.duplicate(var2, -1)) {
         if (var1 < this.nodes.size()) {
            HashMap var3 = new HashMap();
            this.radii.forEach((var2x, var3x) -> var3.put(var2x >= var1 ? var2x + 1 : var2x, var3x));
            this.radii.clear();
            this.radii.putAll(var3);
            this.shiftJunctions(var1, 1);
         }

         this.nodes.add(var1, var2);
         return true;
      } else {
         return false;
      }
   }

   boolean move(int var1, double[] var2) {
      if ((var1 != 0 || this.branchAt == null) && (var1 != this.nodes.size() - 1 || this.branchEndAt == null)) {
         if (var1 >= 0 && var1 < this.nodes.size() && !this.duplicate(var2, var1) && !Arrays.equals(var2, this.nodes.get(var1))) {
            this.nodes.set(var1, var2);
            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private boolean duplicate(double[] var1, int var2) {
      for (int var3 = 0; var3 < this.nodes.size(); var3++) {
         if (var3 != var2) {
            double[] var4 = this.nodes.get(var3);
            if (Math.hypot(var1[0] - var4[0], var1[2] - var4[2]) < 0.05 && (!this.path || Math.abs(var1[1] - var4[1]) < 0.05)) {
               return true;
            }
         }
      }

      return false;
   }

   boolean nearNode(double[] var1, double var2) {
      double var4 = var2 * var2;

      for (double[] var7 : this.nodes) {
         double var8 = var1[0] - var7[0];
         double var10 = var1[2] - var7[2];
         if (var8 * var8 + var10 * var10 < var4 && (!this.path || Math.abs(var1[1] - var7[1]) < 0.75)) {
            return true;
         }
      }

      return false;
   }

   boolean ready() {
      if (this.nodes.size() >= (this.closed ? 3 : 2) && (!this.path || !this.closed || this.nodes.size() < 1024)) {
         if (this.path) {
            return !this.closed || CrowdBounds.area(this.nodes) >= 0.25;
         } else if (!this.jurisdiction) {
            return this.closed ? CrowdBounds.validPolygon(this.nodes) : PlannerTopology.simpleChain(this.nodes);
         } else {
            return this.closed && this.nodes.size() >= 3 && CrowdBounds.validPolygon(this.nodes);
         }
      } else {
         return false;
      }
   }

   PlannerLayout.Removal removeNode(int var1) {
      if (var1 >= 0 && var1 < this.nodes.size()) {
         if (this.nodes.size() <= (this.closed ? 3 : 2)) {
            return PlannerLayout.Removal.MINIMUM;
         } else {
            double[] var2 = this.nodes.get(var1);
            Map var3 = Map.copyOf(this.radii);
            Map var4 = Map.copyOf(this.junctions);
            String var5 = this.branchAt;
            String var6 = this.branchEndAt;
            this.remove(var1);
            if (this.ready()) {
               return PlannerLayout.Removal.REMOVED;
            } else {
               this.nodes.add(var1, var2);
               this.radii.clear();
               this.radii.putAll(var3);
               this.junctions.clear();
               this.junctions.putAll(var4);
               this.branchAt = var5;
               this.branchEndAt = var6;
               return PlannerLayout.Removal.INVALID;
            }
         }
      } else {
         return PlannerLayout.Removal.INVALID;
      }
   }

   String removalMessage(PlannerLayout.Removal var1) {
      return var1 != PlannerLayout.Removal.MINIMUM ? Texts.tr("planner.invalid") : Texts.tr(this.closed ? "planner.minimum_closed" : "planner.minimum_open");
   }

   static boolean validGeometry(CrowdData.Emitter var0) {
      return CrowdEdits.valid(var0)
         && (
            var0.isLine()
               || NodeGeometry.openBoundary(var0)
               || CrowdBounds.project(var0, (var0.a[0] + var0.b[0]) * 0.5, (var0.a[2] + var0.b[2]) * 0.5, Compat1201.clamp(0.3 * var0.size / 1.875, 0.18, 1.2))
                  != null
         );
   }

   CrowdData.Emitter preview() {
      CrowdData.Emitter var1 = new CrowdData.Emitter(this.id, this.path ? "line" : "region");
      if (this.original != null) {
         var1.width = this.original.width;
         var1.inverted = this.original.inverted;
         var1.pointType = this.original.pointType;
         var1.color = this.original.color;
         var1.spawnTarget = this.original.spawnTarget;
         var1.enabled = this.original.enabled;
      } else if (this.jurisdiction) {
         JurisdictionZones.init(var1, 5089023, "");
      }

      this.assign(var1);
      return var1;
   }

   void assign(CrowdData.Emitter var1) {
      var1.dim = this.dimension;
      if (this.jurisdiction) {
         var1.pointType = "jurisdiction";
         var1.count = 0;
         var1.density = 0;
         var1.inverted = null;
      }

      var1.openBoundary = !this.path && !this.closed && !this.jurisdiction ? Boolean.TRUE : null;
      ArrayList var2 = this.copyNodes();
      if (this.path) {
         var1.path = var2;
         var1.branchAt = this.closed ? null : this.branchAt;
         var1.branchEndAt = var1.branchAt == null ? null : this.branchEndAt;
         var1.pathJunctions = this.junctions.isEmpty() ? null : Map.copyOf(this.junctions);
         if (this.closed && var2.size() >= 3) {
            var2.add((double[])((double[])Compat1201.first(var2)).clone());
         }

         if (!this.nodes.isEmpty()) {
            var1.a = (double[])Compat1201.first(this.nodes).clone();
            var1.b = (double[])Compat1201.last(this.nodes).clone();
         }
      } else {
         var1.polygon = var2;
         if (!var2.isEmpty()) {
            LayoutSurface.bounds(var1);
         }
      }

      HashMap var3 = new HashMap();
      List var4 = NodeGeometry.controls(var1);
      this.radii.forEach((var3x, var4x) -> {
         if (NodeGeometry.maxRadius(var1, var4, var3x) > 0.0) {
            var3.put(var3x, var4x);
         }
      });
      var1.nodeRadii = var3.isEmpty() ? null : Map.copyOf(var3);
   }

   boolean endpoint(int var1) {
      return !this.closed && (var1 == 0 || var1 == this.nodes.size() - 1);
   }

   void remove(int var1) {
      if (var1 == this.nodes.size() - 1 || var1 == 0) {
         this.branchEndAt = null;
      }

      this.nodes.remove(var1);
      this.radii.remove(var1);
      this.junctions.remove(var1);
      this.shiftJunctions(var1 + 1, -1);
      if (var1 == 0) {
         this.branchAt = null;
      }

      HashMap var2 = new HashMap();
      this.radii.forEach((var2x, var3) -> var2.put(var2x > var1 ? var2x - 1 : var2x, var3));
      this.radii.clear();
      this.radii.putAll(var2);
   }

   private void shiftJunctions(int var1, int var2) {
      if (!this.junctions.isEmpty()) {
         HashMap var3 = new HashMap();
         this.junctions.forEach((var3x, var4) -> var3.put(var3x >= var1 ? var3x + var2 : var3x, var4));
         this.junctions.clear();
         this.junctions.putAll(var3);
      }
   }

   void replace(List<double[]> var1, Map<Integer, Double> var2, Map<Integer, String> var3, boolean var4) {
      this.nodes.clear();
      this.nodes.addAll(var1);
      this.radii.clear();
      this.radii.putAll(var2);
      this.junctions.clear();
      this.junctions.putAll(var3);
      this.closed = var4;
   }

   private ArrayList<double[]> copyNodes() {
      ArrayList var1 = new ArrayList(this.nodes.size());

      for (double[] var3 : this.nodes) {
         var1.add((double[])var3.clone());
      }

      return var1;
   }

   static enum Removal {
      REMOVED,
      MINIMUM,
      INVALID;
   }
}
