package dev.bustling;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Quaterniondc;
import org.joml.Quaterniond;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Optional access to Sable's plot identity and coordinate transforms. */
final class SablePlots {
    static volatile java.util.function.Predicate<String> clientCompatDisabled = id -> false;
    private static final System.Logger LOGGER = System.getLogger("Bustling");

    record Frame(Vector3dc position, Vector3dc pivot, Quaterniondc rotation, Vector3dc scale, Matrix3dc axes) {
        Frame(Vector3dc position, Vector3dc pivot, Quaterniondc rotation, Vector3dc scale) {
            this(position, pivot, rotation, scale, new Matrix3d().rotation(rotation));
        }

        Vec3 toPlot(Vec3 point) {
            var relative = new Vector3d(point.x, point.y, point.z).sub(position);
            rotation.transformInverse(relative, relative).mul(1 / scale.x(), 1 / scale.y(), 1 / scale.z()).add(pivot);
            return new Vec3(relative.x, relative.y, relative.z);
        }

        Vec3 toWorld(Vec3 point) {
            var world = rotation.transform(new Vector3d(point.x, point.y, point.z).sub(pivot).mul(scale)).add(position);
            return new Vec3(world.x, world.y, world.z);
        }

        Vec3 toPlotDirection(Vec3 direction) {
            var local = new Vector3d(direction.x, direction.y, direction.z);
            rotation.transformInverse(local, local).mul(1 / scale.x(), 1 / scale.y(), 1 / scale.z());
            return new Vec3(local.x, local.y, local.z);
        }

        AABB worldBounds(AABB local) {
            Vec3 center = toWorld(local.getCenter());
            double x = local.getXsize() * .5 * Math.abs(scale.x());
            double y = local.getYsize() * .5 * Math.abs(scale.y());
            double z = local.getZsize() * .5 * Math.abs(scale.z());
            return around(center, Math.abs(axes.m00()) * x + Math.abs(axes.m10()) * y + Math.abs(axes.m20()) * z,
                    Math.abs(axes.m01()) * x + Math.abs(axes.m11()) * y + Math.abs(axes.m21()) * z,
                    Math.abs(axes.m02()) * x + Math.abs(axes.m12()) * y + Math.abs(axes.m22()) * z);
        }

        AABB plotBounds(AABB world) {
            Vec3 center = toPlot(world.getCenter());
            double x = world.getXsize() * .5, y = world.getYsize() * .5, z = world.getZsize() * .5;
            return around(center, (Math.abs(axes.m00()) * x + Math.abs(axes.m01()) * y + Math.abs(axes.m02()) * z) / Math.abs(scale.x()),
                    (Math.abs(axes.m10()) * x + Math.abs(axes.m11()) * y + Math.abs(axes.m12()) * z) / Math.abs(scale.y()),
                    (Math.abs(axes.m20()) * x + Math.abs(axes.m21()) * y + Math.abs(axes.m22()) * z) / Math.abs(scale.z()));
        }

        private static AABB around(Vec3 center, double x, double y, double z) {
            return new AABB(center.x - x, center.y - y, center.z - z, center.x + x, center.y + y, center.z + z);
        }
    }

    record Structure(UUID id, Frame frame, AABB bounds, AABB plotBounds, Vec3 motion, double edgeSpeed) {}

    private SablePlots() {}

    static boolean available() { return Api.INSTANCE != null && (PathBranches.inServerScope() || !clientCompatDisabled.test("sable")); }
    static boolean collisionAvailable() { return available() && Queries.INSTANCE != null; }

    static UUID plotAt(Level level, double x, double z) {
        var api = Api.INSTANCE;
        if (api == null || level == null) return null;
        Object plot = invoke(api.containing, api.helper, level, x, z);
        return plot == null ? null : (UUID) invoke(api.id, plot);
    }

    static boolean reserved(Level level, double x, double z) {
        var api = Api.INSTANCE;
        return api != null && level != null && Boolean.TRUE.equals(invoke(api.reserved, api.helper, level,
                Mth.floor(x) >> 4, Mth.floor(z) >> 4));
    }

    static boolean validSpace(Level level, CrowdData.Emitter row, UUID id) {
        if (!available()) return id == null;
        List<double[]> points = row.isLine() && row.path != null && !row.path.isEmpty() ? row.path
                : row.polygon != null && !row.polygon.isEmpty() ? row.polygon : List.of(row.a, row.b);
        return points.stream().allMatch(point -> id == null ? !reserved(level, point[0], point[2])
                : id.equals(plotAt(level, point[0], point[2])));
    }

    static Frame frame(Level level, UUID id, double x, double z, boolean rendering) {
        var api = Api.INSTANCE;
        if (api == null || level == null || id == null) return null;
        Object plot = invoke(api.containing, api.helper, level, x, z);
        if (plot == null || !id.equals(invoke(api.id, plot))) return null;
        Object pose = invoke(rendering && level.isClientSide() ? ClientApi.RENDER_POSE : api.logicalPose, plot);
        return readFrame(api, pose);
    }

    private static Frame readFrame(Api api, Object pose) {
        return pose == null ? null : new Frame(new Vector3d((Vector3dc) invoke(api.position, pose)),
                new Vector3d((Vector3dc) invoke(api.pivot, pose)), new Quaterniond((Quaterniondc) invoke(api.orientation, pose)),
                new Vector3d((Vector3dc) invoke(api.scale, pose)));
    }

    static Frame frame(Level level, CrowdData.Emitter row, boolean rendering) {
        return row.a == null ? null : frame(level, row.subLevel, row.a[0], row.a[2], rendering);
    }

    static Vec3 project(Level level, Vec3 local) {
        var api = Api.INSTANCE;
        if (api == null || level == null || local == null) return local;
        Object plot = invoke(api.containing, api.helper, level, local.x, local.z);
        if (plot == null) return local;
        Object pose = invoke(level.isClientSide() ? ClientApi.RENDER_POSE : api.logicalPose, plot);
        return pose == null ? local : (Vec3) invoke(api.forward, pose, local);
    }

    static List<Structure> intersecting(Level level, AABB search) {
        var api = Api.INSTANCE;
        var queries = Queries.INSTANCE;
        if (api == null || queries == null) return List.of();
        Object target = invoke(queries.box, search);
        var structures = new ArrayList<Structure>();
        for (Object plot : (Iterable<?>) invoke(queries.intersecting, api.helper, level, target)) {
            var bounds = (AABB) invoke(queries.toAabb, invoke(queries.bounds, plot));
            if (!search.intersects(bounds)) continue;
            var frame = readFrame(api, invoke(api.logicalPose, plot));
            if (frame == null) continue;
            var plotBounds = (AABB) invoke(queries.localAabb, invoke(queries.localBounds, invoke(queries.plot, plot)));
            var previous = queries.previous == null ? null : readFrame(api, invoke(queries.previous, plot));
            var movement = previous == null ? Vec3.ZERO : frame.toWorld(plotBounds.getCenter()).subtract(previous.toWorld(plotBounds.getCenter()));
            if (!Double.isFinite(movement.lengthSqr()) || movement.lengthSqr() > 64) movement = Vec3.ZERO;
            double rimSpeed = 0;
            if (previous != null) {
                var a = frame.rotation;
                var b = previous.rotation;
                double similarity = Math.abs(a.x() * b.x() + a.y() * b.y() + a.z() * b.z() + a.w() * b.w());
                double diameter = Math.hypot(Math.hypot(bounds.getXsize(), bounds.getYsize()), bounds.getZsize());
                rimSpeed = diameter * Math.acos(Math.clamp(similarity, 0, 1));
            }
            structures.add(new Structure((UUID) invoke(api.id, plot), frame, bounds, plotBounds, movement, rimSpeed));
        }
        return structures;
    }

    private static Object invoke(MethodHandle method, Object... args) {
        try {
            return method.invokeWithArguments(args);
        } catch (Error | RuntimeException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Could not read Sable plot state", failure);
        }
    }

    private static final class Api {
        static final Api INSTANCE = find();
        final Object helper;
        final MethodHandle containing, reserved, id, logicalPose, forward, position, pivot, orientation, scale;

        private Api() throws ReflectiveOperationException {
            Class<?> sable = Class.forName("dev.ryanhcode.sable.Sable", false, SablePlots.class.getClassLoader());
            helper = sable.getField("HELPER").get(null);
            Class<?> plot = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel", false, sable.getClassLoader());
            Class<?> pose = Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc", false, sable.getClassLoader());
            containing = method(helper.getClass(), "getContaining", Level.class, double.class, double.class);
            reserved = method(helper.getClass(), "isInPlotGrid", Level.class, int.class, int.class);
            id = method(plot, "getUniqueId");
            logicalPose = method(plot, "logicalPose");
            forward = method(pose, "transformPosition", Vec3.class);
            position = method(pose, "position");
            pivot = method(pose, "rotationPoint");
            orientation = method(pose, "orientation");
            scale = method(pose, "scale");
        }

        private static MethodHandle method(Class<?> owner, String name, Class<?>... args) throws ReflectiveOperationException {
            return MethodHandles.publicLookup().unreflect(owner.getMethod(name, args));
        }

        private static Api find() {
            var mods = ModList.get();
            if (mods == null || !mods.isLoaded("sable")) return null;
            try {
                return new Api();
            } catch (ReflectiveOperationException | LinkageError failure) {
                LOGGER.log(System.Logger.Level.WARNING, "Sable plot API is unavailable", failure);
                return null;
            }
        }
    }

    private static final class ClientApi {
        static final MethodHandle RENDER_POSE = find();

        private static MethodHandle find() {
            try {
                return Api.method(Class.forName("dev.ryanhcode.sable.sublevel.ClientSubLevel"), "renderPose");
            } catch (ReflectiveOperationException | LinkageError failure) {
                return Api.INSTANCE.logicalPose;
            }
        }
    }

    private record Queries(MethodHandle intersecting, MethodHandle box, MethodHandle bounds, MethodHandle toAabb,
                           MethodHandle plot, MethodHandle localBounds, MethodHandle localAabb, MethodHandle previous) {
        static final Queries INSTANCE = find();

        private static Queries find() {
            if (!available()) return null;
            try {
                Class<?> plot = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
                Class<?> box = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3d");
                Class<?> bounds = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3dc");
                Class<?> levelPlot = Class.forName("dev.ryanhcode.sable.sublevel.plot.LevelPlot");
                Class<?> local = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3ic");
                MethodHandle previous;
                try {
                    previous = Api.method(plot, "lastPose");
                } catch (NoSuchMethodException unavailable) {
                    previous = null;
                }
                return new Queries(Api.method(Api.INSTANCE.helper.getClass(), "getAllIntersecting", Level.class, bounds),
                        MethodHandles.publicLookup().unreflectConstructor(box.getConstructor(AABB.class)),
                        Api.method(plot, "boundingBox"), Api.method(bounds, "toMojang"), Api.method(plot, "getPlot"),
                        Api.method(levelPlot, "getBoundingBox"), Api.method(local, "toAABB"), previous);
            } catch (ReflectiveOperationException | LinkageError failure) {
                LOGGER.log(System.Logger.Level.WARNING, "Sable collision API is unavailable", failure);
                return null;
            }
        }
    }
}
