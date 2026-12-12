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
    boolean active, crouching;
    private boolean covered;
    private long nextProbe = Long.MIN_VALUE;

    void reset() {
        active = crouching = covered = false;
        nextProbe = Long.MIN_VALUE;
    }

    boolean hide(Level level, long tick, int index, double x, double y, double z,
                 double sourceX, double sourceY, double sourceZ, boolean grounded) {
        active = true;
        double dx = x - sourceX, dz = z - sourceZ;
        if (!grounded || dx*dx + dz*dz < 2.25) {
            reset();
            active = true;
            return false;
        }
        if (tick >= nextProbe) {
            nextProbe = tick + 5 + (index & 1);
            Vec3 eyes = new Vec3(x, y + 1.23, z);
            Vec3 source = new Vec3(sourceX, sourceY, sourceZ);
            // An unloaded chunk is not a wall. Do not load terrain to find cover.
            covered = level.hasChunksAt(BlockPos.containing(eyes), BlockPos.containing(source))
                    && blocked(level, eyes, source);
            if (!covered) {
                Vec3 waist = eyes.add(0, -.42, 0);
                covered = (blocked(level, waist, waist.add(.92,0,0)) || blocked(level, waist, waist.add(-.92,0,0)))
                        && (blocked(level, waist, waist.add(0,0,.92)) || blocked(level, waist, waist.add(0,0,-.92)));
            }
        }
        return crouching = covered;
    }

    private static boolean blocked(Level level, Vec3 from, Vec3 to) {
        return level.hasChunkAt(BlockPos.containing(to)) && level.clip(new ClipContext(from, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() == HitResult.Type.BLOCK;
    }
}
