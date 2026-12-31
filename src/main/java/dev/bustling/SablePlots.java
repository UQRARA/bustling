package dev.bustling;

import java.lang.System.Logger;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

final class SablePlots {
   static volatile Predicate<String> clientCompatDisabled = var0 -> false;
   private static final Logger LOGGER = System.getLogger("Bustling");

   private SablePlots() {
   }

   static boolean available() {
      return SablePlots.Api.INSTANCE != null && (PathBranches.inServerScope() || !clientCompatDisabled.test("sable"));
   }

   static boolean collisionAvailable() {
      return available() && SablePlots.Queries.INSTANCE != null;
   }

   static UUID plotAt(Level var0, double var1, double var3) {
      SablePlots.Api var5 = SablePlots.Api.INSTANCE;
      if (var5 != null && var0 != null) {
         Object var6 = invoke(var5.containing, var5.helper, var0, var1, var3);
         return var6 == null ? null : (UUID)invoke(var5.id, var6);
      } else {
         return null;
      }
   }

   static boolean reserved(Level var0, double var1, double var3) {
      SablePlots.Api var5 = SablePlots.Api.INSTANCE;
      return var5 != null && var0 != null && Boolean.TRUE.equals(invoke(var5.reserved, var5.helper, var0, Mth.floor(var1) >> 4, Mth.floor(var3) >> 4));
   }

   static boolean validSpace(Level var0, CrowdData.Emitter var1, UUID var2) {
      if (!available()) {
         return var2 == null;
      } else {
         List<double[]> var3 = var1.isLine() && var1.path != null && !var1.path.isEmpty()
            ? var1.path
            : (var1.polygon != null && !var1.polygon.isEmpty() ? var1.polygon : List.of(var1.a, var1.b));
         return var3.stream().allMatch(var2x -> var2 == null ? !reserved(var0, var2x[0], var2x[2]) : var2.equals(plotAt(var0, var2x[0], var2x[2])));
      }
   }

   static SablePlots.Frame frame(Level var0, UUID var1, double var2, double var4, boolean var6) {
      SablePlots.Api var7 = SablePlots.Api.INSTANCE;
      if (var7 != null && var0 != null && var1 != null) {
         Object var8 = invoke(var7.containing, var7.helper, var0, var2, var4);
         if (var8 != null && var1.equals(invoke(var7.id, var8))) {
            Object var9 = invoke(var6 && var0.isClientSide() ? SablePlots.ClientApi.RENDER_POSE : var7.logicalPose, var8);
            return readFrame(var7, var9);
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static SablePlots.Frame readFrame(SablePlots.Api var0, Object var1) {
      return var1 == null
         ? null
         : new SablePlots.Frame(
            new Vector3d((Vector3dc)invoke(var0.position, var1)),
            new Vector3d((Vector3dc)invoke(var0.pivot, var1)),
            new Quaterniond((Quaterniondc)invoke(var0.orientation, var1)),
            new Vector3d((Vector3dc)invoke(var0.scale, var1))
         );
   }

   static SablePlots.Frame frame(Level var0, CrowdData.Emitter var1, boolean var2) {
      return var1.a == null ? null : frame(var0, var1.subLevel, var1.a[0], var1.a[2], var2);
   }

   static Vec3 project(Level var0, Vec3 var1) {
      SablePlots.Api var2 = SablePlots.Api.INSTANCE;
      if (var2 != null && var0 != null && var1 != null) {
         Object var3 = invoke(var2.containing, var2.helper, var0, var1.x, var1.z);
         if (var3 == null) {
            return var1;
         } else {
            Object var4 = invoke(var0.isClientSide() ? SablePlots.ClientApi.RENDER_POSE : var2.logicalPose, var3);
            return var4 == null ? var1 : (Vec3)invoke(var2.forward, var4, var1);
         }
      } else {
         return var1;
      }
   }

   static List<SablePlots.Structure> intersecting(Level var0, AABB var1) {
      SablePlots.Api var2 = SablePlots.Api.INSTANCE;
      SablePlots.Queries var3 = SablePlots.Queries.INSTANCE;
      if (var2 != null && var3 != null) {
         Object var4 = invoke(var3.box, var1);
         ArrayList var5 = new ArrayList();

         for (Object var6 : (Iterable)invoke(var3.intersecting, var2.helper, var0, var4)) {
            AABB var8 = (AABB)invoke(var3.toAabb, invoke(var3.bounds, var6));
            if (var1.intersects(var8)) {
               SablePlots.Frame var9 = readFrame(var2, invoke(var2.logicalPose, var6));
               if (var9 != null) {
                  AABB var10 = (AABB)invoke(var3.localAabb, invoke(var3.localBounds, invoke(var3.plot, var6)));
                  SablePlots.Frame var11 = var3.previous == null ? null : readFrame(var2, invoke(var3.previous, var6));
                  Vec3 var12 = var11 == null ? Vec3.ZERO : var9.toWorld(var10.getCenter()).subtract(var11.toWorld(var10.getCenter()));
                  if (!Double.isFinite(var12.lengthSqr()) || var12.lengthSqr() > 64.0) {
                     var12 = Vec3.ZERO;
                  }

                  double var13 = 0.0;
                  if (var11 != null) {
                     Quaterniondc var15 = var9.rotation;
                     Quaterniondc var16 = var11.rotation;
                     double var17 = Math.abs(var15.x() * var16.x() + var15.y() * var16.y() + var15.z() * var16.z() + var15.w() * var16.w());
                     double var19 = Math.hypot(Math.hypot(var8.getXsize(), var8.getYsize()), var8.getZsize());
                     var13 = var19 * Math.acos(Compat1201.clamp(var17, 0.0, 1.0));
                  }

                  var5.add(new SablePlots.Structure((UUID)invoke(var2.id, var6), var9, var8, var10, var12, var13));
               }
            }
         }

         return var5;
      } else {
         return List.of();
      }
   }

   private static Object invoke(MethodHandle var0, Object... var1) {
      try {
         return var0.invokeWithArguments(var1);
      } catch (RuntimeException | Error var3) {
         throw var3;
      } catch (Throwable var4) {
         throw new IllegalStateException("Could not read Sable plot state", var4);
      }
   }

   private static final class Api {
      static final SablePlots.Api INSTANCE = find();
      final Object helper;
      final MethodHandle containing;
      final MethodHandle reserved;
      final MethodHandle id;
      final MethodHandle logicalPose;
      final MethodHandle forward;
      final MethodHandle position;
      final MethodHandle pivot;
      final MethodHandle orientation;
      final MethodHandle scale;

      private Api() throws ReflectiveOperationException {
         Class var1 = Class.forName("dev.ryanhcode.sable.Sable", false, SablePlots.class.getClassLoader());
         this.helper = var1.getField("HELPER").get(null);
         Class var2 = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel", false, var1.getClassLoader());
         Class var3 = Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc", false, var1.getClassLoader());
         this.containing = method(this.helper.getClass(), "getContaining", Level.class, double.class, double.class);
         this.reserved = method(this.helper.getClass(), "isInPlotGrid", Level.class, int.class, int.class);
         this.id = method(var2, "getUniqueId");
         this.logicalPose = method(var2, "logicalPose");
         this.forward = method(var3, "transformPosition", Vec3.class);
         this.position = method(var3, "position");
         this.pivot = method(var3, "rotationPoint");
         this.orientation = method(var3, "orientation");
         this.scale = method(var3, "scale");
      }

      private static MethodHandle method(Class<?> var0, String var1, Class<?>... var2) throws ReflectiveOperationException {
         return MethodHandles.publicLookup().unreflect(var0.getMethod(var1, var2));
      }

      private static SablePlots.Api find() {
         ModList var0 = ModList.get();
         if (var0 != null && var0.isLoaded("sable")) {
            try {
               return new SablePlots.Api();
            } catch (LinkageError | ReflectiveOperationException var2) {
               SablePlots.LOGGER.log(java.lang.System.Logger.Level.WARNING, "Sable plot API is unavailable", var2);
               return null;
            }
         } else {
            return null;
         }
      }
   }

   private static final class ClientApi {
      static final MethodHandle RENDER_POSE = find();

      private static MethodHandle find() {
         try {
            return SablePlots.Api.method(Class.forName("dev.ryanhcode.sable.sublevel.ClientSubLevel"), "renderPose");
         } catch (LinkageError | ReflectiveOperationException var0) {
            return SablePlots.Api.INSTANCE.logicalPose;
         }
      }
   }

   record Frame(Vector3dc position, Vector3dc pivot, Quaterniondc rotation, Vector3dc scale, Matrix3dc axes) {
      Frame(Vector3dc position, Vector3dc pivot, Quaterniondc rotation, Vector3dc scale) {
         this(position, pivot, rotation, scale, new Matrix3d().rotation(rotation));
      }

      Vec3 toPlot(Vec3 var1) {
         Vector3d var2 = new Vector3d(var1.x, var1.y, var1.z).sub(this.position);
         this.rotation.transformInverse(var2, var2).mul(1.0 / this.scale.x(), 1.0 / this.scale.y(), 1.0 / this.scale.z()).add(this.pivot);
         return new Vec3(var2.x, var2.y, var2.z);
      }

      Vec3 toWorld(Vec3 var1) {
         Vector3d var2 = this.rotation.transform(new Vector3d(var1.x, var1.y, var1.z).sub(this.pivot).mul(this.scale)).add(this.position);
         return new Vec3(var2.x, var2.y, var2.z);
      }

      Vec3 toPlotDirection(Vec3 var1) {
         Vector3d var2 = new Vector3d(var1.x, var1.y, var1.z);
         this.rotation.transformInverse(var2, var2).mul(1.0 / this.scale.x(), 1.0 / this.scale.y(), 1.0 / this.scale.z());
         return new Vec3(var2.x, var2.y, var2.z);
      }

      AABB worldBounds(AABB var1) {
         Vec3 var2 = this.toWorld(var1.getCenter());
         double var3 = var1.getXsize() * 0.5 * Math.abs(this.scale.x());
         double var5 = var1.getYsize() * 0.5 * Math.abs(this.scale.y());
         double var7 = var1.getZsize() * 0.5 * Math.abs(this.scale.z());
         return around(
            var2,
            Math.abs(this.axes.m00()) * var3 + Math.abs(this.axes.m10()) * var5 + Math.abs(this.axes.m20()) * var7,
            Math.abs(this.axes.m01()) * var3 + Math.abs(this.axes.m11()) * var5 + Math.abs(this.axes.m21()) * var7,
            Math.abs(this.axes.m02()) * var3 + Math.abs(this.axes.m12()) * var5 + Math.abs(this.axes.m22()) * var7
         );
      }

      AABB plotBounds(AABB var1) {
         Vec3 var2 = this.toPlot(var1.getCenter());
         double var3 = var1.getXsize() * 0.5;
         double var5 = var1.getYsize() * 0.5;
         double var7 = var1.getZsize() * 0.5;
         return around(
            var2,
            (Math.abs(this.axes.m00()) * var3 + Math.abs(this.axes.m01()) * var5 + Math.abs(this.axes.m02()) * var7) / Math.abs(this.scale.x()),
            (Math.abs(this.axes.m10()) * var3 + Math.abs(this.axes.m11()) * var5 + Math.abs(this.axes.m12()) * var7) / Math.abs(this.scale.y()),
            (Math.abs(this.axes.m20()) * var3 + Math.abs(this.axes.m21()) * var5 + Math.abs(this.axes.m22()) * var7) / Math.abs(this.scale.z())
         );
      }

      private static AABB around(Vec3 var0, double var1, double var3, double var5) {
         return new AABB(var0.x - var1, var0.y - var3, var0.z - var5, var0.x + var1, var0.y + var3, var0.z + var5);
      }
   }

   private record Queries(
      MethodHandle intersecting,
      MethodHandle box,
      MethodHandle bounds,
      MethodHandle toAabb,
      MethodHandle plot,
      MethodHandle localBounds,
      MethodHandle localAabb,
      MethodHandle previous
   ) {
      static final SablePlots.Queries INSTANCE = find();

      private static SablePlots.Queries find() {
         if (!SablePlots.available()) {
            return null;
         } else {
            try {
               Class var0 = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
               Class var1 = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3d");
               Class var2 = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3dc");
               Class var3 = Class.forName("dev.ryanhcode.sable.sublevel.plot.LevelPlot");
               Class var4 = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3ic");

               MethodHandle var5;
               try {
                  var5 = SablePlots.Api.method(var0, "lastPose");
               } catch (NoSuchMethodException var6) {
                  var5 = null;
               }

               return new SablePlots.Queries(
                  SablePlots.Api.method(SablePlots.Api.INSTANCE.helper.getClass(), "getAllIntersecting", Level.class, var2),
                  MethodHandles.publicLookup().unreflectConstructor(var1.getConstructor(AABB.class)),
                  SablePlots.Api.method(var0, "boundingBox"),
                  SablePlots.Api.method(var2, "toMojang"),
                  SablePlots.Api.method(var0, "getPlot"),
                  SablePlots.Api.method(var3, "getBoundingBox"),
                  SablePlots.Api.method(var4, "toAABB"),
                  var5
               );
            } catch (LinkageError | ReflectiveOperationException var7) {
               SablePlots.LOGGER.log(java.lang.System.Logger.Level.WARNING, "Sable collision API is unavailable", var7);
               return null;
            }
         }
      }
   }

   record Structure(UUID id, SablePlots.Frame frame, AABB bounds, AABB plotBounds, Vec3 motion, double edgeSpeed) {
   }
}
