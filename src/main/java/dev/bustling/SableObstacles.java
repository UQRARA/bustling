package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;

/** Tests motion against nearby foreign Sable collision shapes, keeping caches local to one simulation tick. */
final class SableObstacles {
    private static final double EPSILON = 1e-6;
    private static final double MOTION_THRESHOLD = .045;
    private static final Matrix3dc IDENTITY = new Matrix3d();
    private static final Map<Long, List<SablePlots.Structure>> SECTIONS = new HashMap<>();
    private static final Map<AABB, List<AABB>> SHAPES = new HashMap<>();
    private static final Map<UUID, SablePlots.Structure> NEARBY = new LinkedHashMap<>();
    private static Level level;
    private static SablePlots.Structure blocker;

    private SableObstacles() {}

    static void begin(Level world) {
        clear();
        if (SablePlots.collisionAvailable()) level = world;
    }

    static void clear() {
        level = null;
        SECTIONS.clear();
        SHAPES.clear();
        NEARBY.clear();
        blocker = null;
    }

    static boolean enabled() { return level != null; }
    static void startSweep() { blocker = null; }
    static SablePlots.Structure blocker() { return blocker; }

    static boolean nearby(UUID owner, SablePlots.Frame space, AABB local) {
        return level != null && collect(owner, space == null ? local : space.worldBounds(local));
    }

    static boolean blocks(UUID owner, SablePlots.Frame space, AABB body, double dx, double dy, double dz) {
        if (level == null) return false;
        AABB sweep = body.expandTowards(dx, dy, dz);
        AABB search = space == null ? sweep : space.worldBounds(sweep);
        if (!collect(owner, search)) return false;
        var moving = new Box(body, space);
        Vec3 motion = space == null ? new Vec3(dx, dy, dz)
                : space.toWorld(body.getCenter().add(dx, dy, dz)).subtract(moving.center);
        for (var obstacle : NEARBY.values()) {
            var frame = obstacle.frame();
            AABB probe = frame.plotBounds(search);
            AABB cells = new AABB(Mth.floor(probe.minX), Mth.floor(probe.minY), Mth.floor(probe.minZ),
                    Math.ceil(probe.maxX), Math.ceil(probe.maxY), Math.ceil(probe.maxZ));
            for (AABB shape : SHAPES.computeIfAbsent(cells, SableObstacles::readShapes)) {
                if (shape.intersects(probe) && collides(moving, motion, new Box(shape, frame))) {
                    blocker = obstacle;
                    return true;
                }
            }
        }
        return false;
    }

    static SablePlots.Structure find(UUID id, UUID owner, SablePlots.Frame space, AABB around) {
        return nearby(owner, space, around) ? NEARBY.get(id) : null;
    }

    record CollisionHit(SablePlots.Structure obstacle, Vec3 impactVelocity, double speedPerTick) {}

    static CollisionHit highSpeedHit(UUID owner, SablePlots.Frame space, AABB actorBox, double minSpeedPerTick) {
        if (level == null || actorBox == null) return null;
        AABB search = space == null ? actorBox.inflate(1.1) : space.worldBounds(actorBox.inflate(1.1));
        if (!collect(owner, search)) return null;
        var body = new Box(actorBox, space);
        for (var obstacle : NEARBY.values()) {
            double spd = speed(obstacle);
            if (spd < minSpeedPerTick) continue;
            var frame = obstacle.frame();
            AABB probe = frame.plotBounds(search.inflate(0.6));
            AABB cells = new AABB(Mth.floor(probe.minX), Mth.floor(probe.minY), Mth.floor(probe.minZ),
                    Math.ceil(probe.maxX), Math.ceil(probe.maxY), Math.ceil(probe.maxZ));
            Vec3 motion = obstacle.motion();
            for (AABB shape : SHAPES.computeIfAbsent(cells, SableObstacles::readShapes)) {
                if (!shape.intersects(probe)) continue;
                var part = new Box(shape, frame);
                if (collides(body, motion.scale(-1.0), part) || shape.intersects(frame.plotBounds(actorBox.inflate(0.12)))) {
                    Vec3 out = body.center.subtract(part.center);
                    out = new Vec3(out.x, 0, out.z);
                    if (out.lengthSqr() < 1e-4) out = new Vec3(1, 0, 0);
                    else out = out.normalize();
                    Vec3 vel = motion.lengthSqr() >= 1e-4
                            ? motion.scale(20.0).add(out.scale(Math.max(1.5, obstacle.edgeSpeed() * 14.0)))
                            : out.scale(Math.max(4.0, spd * 20.0));
                    return new CollisionHit(obstacle, vel, spd);
                }
            }
        }
        return null;
    }

    record Approach(SablePlots.Structure obstacle, double heading, double urgency) {}

    static double clearance(SablePlots.Structure obstacle) {
        if (speed(obstacle) < MOTION_THRESHOLD) return .20;
        double size = Math.max(obstacle.bounds().getXsize(), obstacle.bounds().getZsize());
        return 1.15 + Math.min(2.8, size * .065 + obstacle.edgeSpeed() * 4);
    }

    static double speed(SablePlots.Structure obstacle) {
        return obstacle.motion().length() + obstacle.edgeSpeed();
    }

    static Approach approaching(AABB body) {
        if (level == null || !collect(null, body.inflate(15, 9, 15))) return null;
        Approach closest = null;
        for (var obstacle : NEARBY.values()) {
            var caution = approach(body, obstacle);
            if (caution != null && (closest == null || caution.urgency > closest.urgency)
                    && visibleFrom(body, obstacle)) closest = caution;
        }
        return closest;
    }

    private static Approach approach(AABB body, SablePlots.Structure obstacle) {
        if (speed(obstacle) < MOTION_THRESHOLD) return null;
        var prediction = obstacle.motion().scale(10);
        if (prediction.lengthSqr() > 121) prediction = prediction.normalize().scale(11);
        double buffer = clearance(obstacle);
        var hazard = obstacle.bounds().expandTowards(prediction).inflate(buffer, .08, buffer);
        if (!hazard.intersects(body)) return null;
        var center = body.getCenter();
        AABB protectedArea = hazard.inflate(body.getXsize() * .5, 0, body.getZsize() * .5);
        double left = center.x - protectedArea.minX, right = protectedArea.maxX - center.x;
        double front = center.z - protectedArea.minZ, back = protectedArea.maxZ - center.z;
        double nearest = Math.min(Math.min(left, right), Math.min(front, back));
        double heading = nearest == left ? -Math.PI / 2 : nearest == right ? Math.PI / 2 : nearest == front ? Math.PI : 0;
        double urgency = Math.min(1, nearest * .45 + speed(obstacle) * .9);
        return new Approach(obstacle, heading, urgency);
    }

    private static boolean visibleFrom(AABB body, SablePlots.Structure obstacle) {
        Vec3 eye = new Vec3(body.getCenter().x, Mth.lerp(.84, body.minY, body.maxY), body.getCenter().z);
        AABB box = obstacle.bounds();
        Vec3 near = new Vec3(ForgeJdk.clamp(eye.x, box.minX, box.maxX), ForgeJdk.clamp(eye.y, box.minY, box.maxY),
                ForgeJdk.clamp(eye.z, box.minZ, box.maxZ));
        return visibleRay(eye, near.lerp(box.getCenter(), .08), obstacle.id())
                || visibleRay(eye, box.getCenter(), obstacle.id());
    }

    private static boolean visibleRay(Vec3 eye, Vec3 target, UUID obstacle) {
        var hit = level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
        if (hit.getType() == HitResult.Type.MISS) return true;
        Vec3 location = hit.getLocation();
        return obstacle.equals(SablePlots.plotAt(level, location.x, location.z))
                || eye.distanceToSqr(location) >= eye.distanceToSqr(target) - .01;
    }

    record Bypass(UUID id, double heading, int side, int stage) {}

    /** Front and side limits of the hull projected onto the actor's approach axes. */
    record Footprint(double near, double far, double left, double right, double x, double z) {
        static Footprint of(SablePlots.Structure structure, SablePlots.Frame space, double heading) {
            double x = Math.sin(heading), z = Math.cos(heading);
            double near = Double.POSITIVE_INFINITY, far = Double.NEGATIVE_INFINITY;
            double left = Double.POSITIVE_INFINITY, right = Double.NEGATIVE_INFINITY;
            AABB box = structure.plotBounds();
            for (int i = 0; i < 8; i++) {
                Vec3 point = structure.frame().toWorld(new Vec3((i & 1) == 0 ? box.minX : box.maxX,
                        (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ));
                if (space != null) point = space.toPlot(point);
                double along = x * point.x + z * point.z, side = z * point.x - x * point.z;
                near = Math.min(near, along); far = Math.max(far, along);
                left = Math.min(left, side); right = Math.max(right, side);
            }
            return new Footprint(near, far, left, right, x, z);
        }

        Vec3 point(double along, double side, double y) { return new Vec3(x * along + z * side, y, z * along - x * side); }
        double along(double px, double pz) { return x * px + z * pz; }
        double side(double px, double pz) { return z * px - x * pz; }
    }

    private static boolean collect(UUID owner, AABB search) {
        NEARBY.clear();
        for (int x = Mth.floor(search.minX) >> 4; x <= Mth.floor(search.maxX) >> 4; x++) {
            for (int y = Mth.floor(search.minY) >> 4; y <= Mth.floor(search.maxY) >> 4; y++) {
                for (int z = Mth.floor(search.minZ) >> 4; z <= Mth.floor(search.maxZ) >> 4; z++) {
                    long section = SectionPos.asLong(x, y, z);
                    for (var candidate : SECTIONS.computeIfAbsent(section, SableObstacles::readSection)) {
                        if (!candidate.id().equals(owner) && candidate.bounds().intersects(search)) {
                            NEARBY.putIfAbsent(candidate.id(), candidate);
                        }
                    }
                }
            }
        }
        return !NEARBY.isEmpty();
    }

    private static List<SablePlots.Structure> readSection(long key) {
        var section = SectionPos.of(key);
        var bounds = new AABB(section.minBlockX(), section.minBlockY(), section.minBlockZ(),
                section.maxBlockX() + 1, section.maxBlockY() + 1, section.maxBlockZ() + 1);
        return SablePlots.intersecting(level, bounds);
    }

    private static List<AABB> readShapes(AABB cells) {
        var boxes = new ArrayList<AABB>();
        for (var shape : level.getBlockCollisions(null, cells)) boxes.addAll(shape.toAabbs());
        return boxes;
    }

    private static final class Box {
        final Vec3 center;
        final Vector3d[] axes;
        final double x, y, z;

        Box(AABB box, SablePlots.Frame frame) {
            center = frame == null ? box.getCenter() : frame.toWorld(box.getCenter());
            var matrix = frame == null ? IDENTITY : frame.axes();
            axes = new Vector3d[]{matrix.getColumn(0, new Vector3d()), matrix.getColumn(1, new Vector3d()), matrix.getColumn(2, new Vector3d())};
            var scale = frame == null ? null : frame.scale();
            x = box.getXsize() * .5 * (scale == null ? 1 : Math.abs(scale.x()));
            y = box.getYsize() * .5 * (scale == null ? 1 : Math.abs(scale.y()));
            z = box.getZsize() * .5 * (scale == null ? 1 : Math.abs(scale.z()));
        }

        double radius(Vector3d axis) {
            return x * Math.abs(axis.dot(axes[0])) + y * Math.abs(axis.dot(axes[1])) + z * Math.abs(axis.dot(axes[2]));
        }
    }

    /** Intersects time intervals on the two boxes' face normals and their edge cross products. */
    private static boolean collides(Box body, Vec3 motion, Box target) {
        Vec3 offset = body.center.subtract(target.center);
        double entry = 0, exit = 1;
        double startDepth = Double.POSITIVE_INFINITY, endDepth = Double.POSITIVE_INFINITY;
        var cross = new Vector3d();
        for (int i = 0; i < 15; i++) {
            var axis = i < 3 ? body.axes[i] : i < 6 ? target.axes[i - 3]
                    : body.axes[(i - 6) / 3].cross(target.axes[(i - 6) % 3], cross);
            if (i >= 6) {
                if (axis.lengthSquared() < EPSILON * EPSILON) continue;
                axis.normalize();
            }
            double radius = body.radius(axis) + target.radius(axis) - EPSILON;
            double distance = axis.dot(offset.x, offset.y, offset.z);
            double velocity = axis.dot(motion.x, motion.y, motion.z);
            startDepth = Math.min(startDepth, radius - Math.abs(distance));
            endDepth = Math.min(endDepth, radius - Math.abs(distance + velocity));
            if (Math.abs(velocity) < EPSILON) {
                if (Math.abs(distance) >= radius) return false;
                continue;
            }
            double t0 = (-radius - distance) / velocity, t1 = (radius - distance) / velocity;
            entry = Math.max(entry, Math.min(t0, t1));
            exit = Math.min(exit, Math.max(t0, t1));
            if (entry >= exit) return false;
        }
        // A structure can move over an actor between ticks. Permit motion that reduces its penetration.
        return !(startDepth > 0 && endDepth < startDepth - EPSILON);
    }
}
