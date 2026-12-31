package dev.bustling;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

final class InfoPoints {
   static final int MAX_RADIUS = 64;
   static final int MAX_SPAWN_COUNT = 64;
   static final int[] STAY_SECONDS = new int[]{5, 10, 30, 0};
   static final int UNREACHABLE_COLOR = 16742268;

   private InfoPoints() {
   }

   static boolean isPoint(CrowdData.Emitter var0) {
      return var0 != null && "point".equals(var0.type);
   }

   static InfoPoints.Type type(CrowdData.Emitter var0) {
      InfoPoints.Type var1 = InfoPoints.Type.fromKey(var0.pointType);
      return var1 == null ? InfoPoints.Type.INTEREST : var1;
   }

   static boolean isSpawn(CrowdData.Emitter var0) {
      return isPoint(var0) && type(var0) == InfoPoints.Type.SPAWN;
   }

   static boolean isWaypoint(CrowdData.Emitter var0) {
      return isPoint(var0) && type(var0) == InfoPoints.Type.WAYPOINT;
   }

   static double weight(CrowdData.Emitter var0) {
      return var0.pointWeight == null ? 0.65 : var0.pointWeight;
   }

   static double radius(CrowdData.Emitter var0) {
      return var0.pointRadius == null ? 8.0 : var0.pointRadius;
   }

   static int stay(CrowdData.Emitter var0) {
      return var0.pointStay == null ? 5 : var0.pointStay;
   }

   static double yawDegrees(CrowdData.Emitter var0) {
      double var1 = var0.pointYaw != null && Double.isFinite(var0.pointYaw) ? var0.pointYaw : 0.0;
      double var3 = var1 % 360.0;
      return var3 < 0.0 ? var3 + 360.0 : var3;
   }

   static double yawRadians(CrowdData.Emitter var0) {
      return Math.toRadians(yawDegrees(var0));
   }

   static int spawnCount(CrowdData.Emitter var0) {
      return var0.spawnCount == null ? 1 : var0.spawnCount;
   }

   static InfoPoints.SpawnMode spawnMode(CrowdData.Emitter var0) {
      InfoPoints.SpawnMode var1 = InfoPoints.SpawnMode.fromKey(var0.spawnMode);
      return var1 == null ? InfoPoints.SpawnMode.STANDARD : var1;
   }

   static boolean validChain(String var0) {
      return var0 != null && var0.length() == 1 && var0.charAt(0) >= 'A' && var0.charAt(0) <= 'Z';
   }

   static String waypointChain(CrowdData.Emitter var0) {
      return validChain(var0.waypointChain) ? var0.waypointChain : null;
   }

   static int waypointOrder(CrowdData.Emitter var0) {
      return var0.waypointOrder == null ? 0 : var0.waypointOrder;
   }

   static boolean waypointClosed(CrowdData.Emitter var0) {
      return Boolean.TRUE.equals(var0.waypointClosed);
   }

   static CrowdData.Emitter create(String var0, Vec3 var1) {
      CrowdData.Emitter var2 = new CrowdData.Emitter("point-" + UUID.randomUUID(), "point");
      var2.type = "point";
      var2.dim = var0;
      var2.a = new double[]{var1.x, var1.y, var1.z};
      var2.b = (double[])var2.a.clone();
      var2.count = 0;
      return var2;
   }

   static boolean valid(CrowdData.Emitter var0) {
      double var1 = weight(var0);
      double var3 = radius(var0);
      InfoPoints.Type var5 = InfoPoints.Type.fromKey(var0.pointType);
      boolean var6 = var0.id.startsWith("point-")
         && var0.count == 0
         && var0.subLevel == null
         && Arrays.equals(var0.a, var0.b)
         && CrowdTeams.of(var0).isEmpty()
         && (var0.path == null || var0.path.isEmpty())
         && (var0.polygon == null || var0.polygon.isEmpty())
         && (var0.nodeRadii == null || var0.nodeRadii.isEmpty())
         && !NodeGeometry.openBoundary(var0)
         && var5 != null
         && Arrays.stream(STAY_SECONDS).anyMatch(var1x -> var1x == stay(var0))
         && var1 >= 0.0
         && var1 <= 1.0
         && var3 >= 1.0
         && var3 <= 64.0
         && (var0.pointYaw == null || Double.isFinite(var0.pointYaw) && var0.pointYaw >= -360.0 && var0.pointYaw <= 360.0)
         && (var0.spawnCount == null || var0.spawnCount >= 1 && var0.spawnCount <= 64)
         && (var0.spawnMode == null || InfoPoints.SpawnMode.fromKey(var0.spawnMode) != null)
         && (var0.spawnTarget == null || var0.spawnTarget.length() <= 320)
         && (var0.waypointChain == null || validChain(var0.waypointChain))
         && (var0.waypointOrder == null || var0.waypointOrder >= 1 && var0.waypointOrder <= 512)
         && (var0.waypointClosed == null || var5 == InfoPoints.Type.WAYPOINT);
      if (!var6) {
         return false;
      } else {
         return var5 == InfoPoints.Type.WAYPOINT ? validChain(var0.waypointChain) && var0.waypointOrder != null && var0.waypointOrder >= 1 : true;
      }
   }

   static double hitDistance(CrowdData.Emitter var0, Vec3 var1) {
      double var2 = Math.abs(var1.y - var0.a[1]);
      double var4 = Math.hypot(var1.x - var0.a[0], var1.z - var0.a[2]);
      return var2 <= 1.1 && var4 <= 0.85 ? Math.hypot(var2, var4) : Double.POSITIVE_INFINITY;
   }

   static boolean coveredBy(CrowdData.Emitter var0, CrowdData.Emitter var1) {
      if (var1 != null
         && var0.dim.equals(var1.dim)
         && var1.subLevel == null
         && PathBranches.owner(var1) == var1
         && CrowdRoster.requested(var1) > 0
         && !isPoint(var1)
         && !NodeGeometry.openBoundary(var1)
         && !NodeGeometry.inverted(var1)) {
         boolean var2 = DiffuserData.isDiffuser(var1);
         return var1.enabled || var2 && Boolean.TRUE.equals(var1.redstoneControlled) ? containsGeometry(var0, var1) : false;
      } else {
         return false;
      }
   }

   static boolean containsGeometry(CrowdData.Emitter var0, CrowdData.Emitter var1) {
      if (var1 != null
         && var0.dim.equals(var1.dim)
         && var1.subLevel == null
         && PathBranches.owner(var1) == var1
         && !isPoint(var1)
         && !NodeGeometry.openBoundary(var1)
         && !NodeGeometry.inverted(var1)) {
         boolean var2 = DiffuserData.isDiffuser(var1);
         if (!var1.isLine() || var1.path != null && var1.path.size() >= 2) {
            double[] var3 = var0.a;
            if (var1.isLine()) {
               double var4 = Math.max(0.5, var1.width) * 0.5;

               for (CrowdData.Emitter var6 : PathBranches.roads(var1)) {
                  LayoutSegments.Hit var8 = LayoutSegments.nearest(var6, var3[0], var3[2], var3[1] - 1.75, var3[1] + 1.75);
                  if (var8 != null && var8.distanceSquared() <= var4 * var4) {
                     return true;
                  }
               }

               return false;
            } else if (!CrowdBounds.inside(var1, var3[0], var3[2], 0.0)) {
               return false;
            } else {
               return !var2
                  ? Double.isFinite(LayoutSurface.hitDistance(var1, new Vec3(var3[0], var3[1], var3[2]), false))
                  : Math.abs(var3[1] - var1.a[1]) <= 2.5;
            }
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   static enum SpawnMode {
      IDLE("idle"),
      STANDARD("standard"),
      ROUTE("route");

      private static final InfoPoints.SpawnMode[] MODES = values();
      private final String key;

      private SpawnMode(String var3) {
         this.key = var3;
      }

      String key() {
         return this.key;
      }

      static InfoPoints.SpawnMode fromKey(String var0) {
         if (var0 == null) {
            return STANDARD;
         } else {
            for (InfoPoints.SpawnMode var1 : MODES) {
               if (var1.key.equals(var0)) {
                  return var1;
               }
            }

            return null;
         }
      }
   }

   static enum Type {
      INTEREST(9164965),
      AVERSION(15306129),
      GUIDE(10403839),
      SPAWN(12090614),
      WAYPOINT(15922424);

      private static final InfoPoints.Type[] TYPES = values();
      final int color;
      private final String key;

      private Type(int var3) {
         this.color = var3;
         this.key = this.name().toLowerCase(Locale.ROOT);
      }

      String key() {
         return this.key;
      }

      static InfoPoints.Type fromKey(String var0) {
         if (var0 != null && !"dwell".equals(var0)) {
            for (InfoPoints.Type var1 : TYPES) {
               if (var1.key.equals(var0)) {
                  return var1;
               }
            }

            return null;
         } else {
            return INTEREST;
         }
      }
   }
}
