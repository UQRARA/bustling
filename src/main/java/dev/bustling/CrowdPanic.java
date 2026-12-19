package dev.bustling;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Only the simulation owner chooses cover. Viewers interpolate the supplied pose. */
final class CrowdPanic {
    static final float CROUCH = -5;
    private static final double COVER_REACH = 1.65;
    private static final double DANGER_DISTANCE = 3;
    boolean active, crouching;
    private boolean covered;
    private long nextProbe = Long.MIN_VALUE, fleeUntil = Long.MIN_VALUE;
    private double threatX, threatZ, shelteredX, shelteredZ, probeX, probeY, probeZ;

    void reset() {
        active = crouching = covered = false;
        nextProbe = fleeUntil = Long.MIN_VALUE;
    }

    boolean fleeing(long tick) { return tick < fleeUntil; }

    double facing(double x, double z, double fallback) {
        // Running and waiting in the open both retain the navigation heading.
        if (!active || !crouching) return fallback;
        double dx = threatX - x, dz = threatZ - z;
        return dx*dx + dz*dz < 1e-6 ? fallback : Math.atan2(dx,dz);
    }

    boolean hide(Level level, long tick, int index, double x, double y, double z,
                 double sourceX, double sourceY, double sourceZ, boolean grounded) {
        active = true;
        threatX = sourceX;
        threatZ = sourceZ;
        double dx = x - sourceX, dz = z - sourceZ;
        double distance = Math.hypot(dx,dz);
        // Compare the source's two positions against the same walker. Shuffling
        // behind cover must not count as the threat approaching.
        if (covered && distance + .20 < Math.hypot(x-shelteredX,z-shelteredZ))
            fleeUntil = tick + 24;
        if (!grounded || distance < DANGER_DISTANCE || tick < fleeUntil) {
            if (distance < DANGER_DISTANCE) fleeUntil = tick + 24;
            nextProbe = Long.MIN_VALUE;
            return crouching = covered = false;
        }
        if (tick >= nextProbe || covered && (Math.abs(probeY-y) > .1
                || Math.abs(probeX-x) + Math.abs(probeZ-z) > .20
                || Math.abs(sourceX-shelteredX) + Math.abs(sourceZ-shelteredZ) > .5)) {
            nextProbe = tick + 5 + (index & 1);
            probeX = x; probeY = y; probeZ = z;
            Vec3 eyes = new Vec3(x, y + 1.23, z);
            // Only a nearby obstacle between the walker and source provides cover.
            // A distant wall, unloaded chunk or the ground at the source cannot hide us.
            double t = Math.min(1, COVER_REACH / distance);
            Vec3 toward = new Vec3(x-dx*t, eyes.y + (sourceY-eyes.y)*t, z-dz*t);
            boolean wasCovered = covered;
            covered = blocked(level, eyes, toward);
            if (!covered) {
                Vec3 waist = eyes.add(0, -.42, 0);
                covered = (blocked(level, waist, waist.add(.92,0,0)) || blocked(level, waist, waist.add(-.92,0,0)))
                        && (blocked(level, waist, waist.add(0,0,.92)) || blocked(level, waist, waist.add(0,0,-.92)));
            }
            if (covered && !wasCovered) {
                shelteredX = sourceX;
                shelteredZ = sourceZ;
            }
        }
        return crouching = covered;
    }

    private static boolean blocked(Level level, Vec3 from, Vec3 to) {
        if (!level.hasChunksAt(BlockPos.containing(from),BlockPos.containing(to))) return false;
        var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, (net.minecraft.world.entity.Entity) null));
        return hit.getType() == HitResult.Type.BLOCK && hit.getDirection().getAxis().isHorizontal();
    }
}
