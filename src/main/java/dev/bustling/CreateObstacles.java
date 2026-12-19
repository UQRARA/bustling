package dev.bustling;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.fabricmc.loader.api.FabricLoader;

/** Optional collision for Create contraptions and carriage entities on either logical side. */
final class CreateObstacles {
    private record Footprint(AABB bounds, Vec3 corner) {}
    private record Sample(Footprint footprint, long tick) {}
    private record Obstacle(AABB solid, AABB approaching, Map<BlockPos, Boolean> sight) {}
    private final Map<Integer, Sample> previous = new HashMap<>();
    private final List<Obstacle> active = new ArrayList<>();
    private Boolean installed;
    private Class<?> contraptionType;
    private Level level;
    private record Geometry(Method contraption, Field bounds, Method global) {}
    private Geometry geometry;

    static final CreateObstacles CLIENT = new CreateObstacles();

    void clear() { previous.clear(); active.clear(); level = null; }
    boolean hasNearbyStructures() { return !active.isEmpty(); }

    private boolean isContraption(Entity entity) {
        return contraptionType != null && contraptionType.isInstance(entity);
    }

    void begin(Level level, Vec3 camera, long tick, double radius, boolean disabled) {
        active.clear();
        scan(level,camera,tick,radius,disabled);
    }

    void scan(Level level, Vec3 camera, long tick, double radius, boolean disabled) {
        if (disabled) {
            this.level = null;
            return;
        }
        if (installed == null) {
            installed = FabricLoader.getInstance().isModLoaded("create");
            if (installed) {
                try {
                    contraptionType = Class.forName("com.simibubi.create.content.contraptions.AbstractContraptionEntity");
                    var contraption = contraptionType.getMethod("getContraption");
                    geometry = new Geometry(contraption, contraption.getReturnType().getField("bounds"),
                            contraptionType.getMethod("toGlobalVector", Vec3.class, float.class));
                } catch (ReflectiveOperationException | LinkageError unavailable) {
                    geometry = null;
                }
            }
        }
        if (contraptionType == null) return;
        this.level = level;
        double reach = radius + 30;
        var window = new AABB(camera.x - reach, camera.y - reach, camera.z - reach,
                camera.x + reach, camera.y + reach, camera.z + reach);
        for (var entity : level.getEntities((Entity)null, window, this::isContraption)) {
            if (entity.isRemoved()) continue;
            var seen = previous.get(entity.getId());
            if (seen != null && seen.tick == tick && PathBranches.inServerScope()) continue;
            var footprint = footprint(entity);
            var bounds = footprint.bounds;
            if (bounds.getXsize() <= .01 || bounds.getYsize() <= .01 || bounds.getZsize() <= .01) continue;
            var before = previous.put(entity.getId(), new Sample(footprint, tick));
            AABB ahead = null;
            if (before != null && tick - before.tick <= 2) {
                var delta = bounds.getCenter().subtract(before.footprint.bounds.getCenter());
                double edgeSpeed = footprint.corner.subtract(before.footprint.corner).subtract(delta).length();
                double speed = delta.length() + edgeSpeed;
                if (speed > .035) {
                    double buffer = .60 + Math.min(1.4, speed * 3);
                    ahead = bounds.expandTowards(Java17.clamp(delta.x * 8, -14, 14), Java17.clamp(delta.y * 8, -6, 6),
                            Java17.clamp(delta.z * 8, -14, 14)).inflate(buffer, .25, buffer);
                }
            }
            active.add(new Obstacle(bounds, ahead, ahead == null ? Map.of() : new HashMap<>()));
        }
        previous.values().removeIf(sample -> tick - sample.tick > 2);
    }

    private Footprint footprint(Entity entity) {
        var bridge = geometry;
        if (bridge != null) try {
            var contraption = bridge.contraption.invoke(entity);
            if (contraption != null && bridge.bounds.get(contraption) instanceof AABB local) {
                Vec3 cornerPosition = Vec3.ZERO;
                double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
                double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
                for (int corner = 0; corner < 8; corner++) {
                    var point = (Vec3)bridge.global.invoke(entity, new Vec3((corner & 1) == 0 ? local.minX : local.maxX,
                            (corner & 2) == 0 ? local.minY : local.maxY, (corner & 4) == 0 ? local.minZ : local.maxZ), 1f);
                    if (corner == 0) cornerPosition = point;
                    minX = Math.min(minX, point.x); minY = Math.min(minY, point.y); minZ = Math.min(minZ, point.z);
                    maxX = Math.max(maxX, point.x); maxY = Math.max(maxY, point.y); maxZ = Math.max(maxZ, point.z);
                }
                return new Footprint(new AABB(minX, minY, minZ, maxX, maxY, maxZ), cornerPosition);
            }
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            // An uninitialized carriage may have no transform during its first client tick.
        }
        var box = entity.getBoundingBox();
        return new Footprint(box, new Vec3(box.minX, box.minY, box.minZ));
    }

    boolean nearby(AABB body) {
        for (var obstacle : active) if (obstacle.solid.intersects(body)) return true;
        return false;
    }

    AABB threat(AABB body) {
        for (var obstacle : active) if (obstacle.solid.intersects(body)) return obstacle.solid;
        for (var obstacle : active) {
            if (obstacle.approaching != null && obstacle.approaching.intersects(body) && visible(body, obstacle)) return obstacle.approaching;
        }
        return null;
    }

    private boolean visible(AABB body, Obstacle obstacle) {
        Vec3 eye = new Vec3(body.getCenter().x, body.minY + body.getYsize() * .84, body.getCenter().z);
        return obstacle.sight.computeIfAbsent(BlockPos.containing(eye.scale(2)), key -> {
            var box = obstacle.solid;
            var center = box.getCenter();
            var near = new Vec3(Java17.clamp(eye.x, box.minX, box.maxX), Java17.clamp(eye.y, box.minY, box.maxY),
                    Java17.clamp(eye.z, box.minZ, box.maxZ));
            return visibleRay(eye, near.lerp(center, .08)) || visibleRay(eye, center);
        });
    }

    private boolean visibleRay(Vec3 eye, Vec3 target) {
        var hit = level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
        return hit.getType() == HitResult.Type.MISS || eye.distanceToSqr(hit.getLocation()) >= eye.distanceToSqr(target) - .01;
    }

    boolean blocks(AABB body, double dx, double dy, double dz) {
        if (active.isEmpty()) return false;
        AABB sweep = body.expandTowards(dx, dy, dz);
        AABB destination = body.move(dx, dy, dz);
        Vec3 start = body.getCenter(), end = start.add(dx, dy, dz);
        for (var obstacle : active) {
            var shape = obstacle.solid;
            if (!shape.intersects(sweep)) continue;
            if (shape.intersects(body)) {
                // A narrow strip may only permit movement along a farther face of the hull.
                if (shape.intersects(destination) && !movesOutward(start, end, shape)) return true;
                continue;
            }
            var volume = shape.inflate(body.getXsize() * .5, body.getYsize() * .5, body.getZsize() * .5);
            if (shape.intersects(destination) || volume.clip(start, end).isPresent()) return true;
        }
        return false;
    }

    private boolean movesOutward(Vec3 start, Vec3 end, AABB shape) {
        var center = shape.getCenter();
        return Math.abs(end.x - center.x) > Math.abs(start.x - center.x) + 1e-6
                || Math.abs(end.z - center.z) > Math.abs(start.z - center.z) + 1e-6;
    }

    static double escapeHeading(AABB body, AABB shape) {
        double west = body.maxX - shape.minX, east = shape.maxX - body.minX;
        double north = body.maxZ - shape.minZ, south = shape.maxZ - body.minZ;
        double nearest = Math.min(Math.min(west, east), Math.min(north, south));
        return nearest == west ? -Math.PI / 2 : nearest == east ? Math.PI / 2 : nearest == north ? Math.PI : 0;
    }
}
