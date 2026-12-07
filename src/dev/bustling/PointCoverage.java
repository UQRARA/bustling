package dev.bustling;

import java.util.IdentityHashMap;
import net.minecraft.world.phys.Vec3;

/** Coverage is layout metadata shared by navigation and both editing views. */
final class PointCoverage {
    private static final IdentityHashMap<CrowdData.Emitter, CrowdData.Emitter> OWNERS = new IdentityHashMap<>();
    private static long revision = Long.MIN_VALUE;

    private PointCoverage() {}

    static boolean reachable(CrowdData.Emitter point) {
        return owner(point) != null;
    }

    static CrowdData.Emitter owner(CrowdData.Emitter point) {
        long current = WorldSystem.allocationRevision();
        if (current != revision) {
            OWNERS.clear();
            revision = current;
        }
        return OWNERS.computeIfAbsent(point, PointCoverage::findOwner);
    }

    static CrowdData.Emitter ownerAt(String dimension, Vec3 position) {
        if (dimension == null || position == null) return null;
        var probe = InfoPoints.create(dimension, position);
        return findOwner(probe);
    }

    private static CrowdData.Emitter findOwner(CrowdData.Emitter point) {
        for (var layout : CrowdData.EMITTERS) {
            if (InfoPoints.coveredBy(point, layout)) return layout;
        }
        return null;
    }

    static void clear() { OWNERS.clear(); }
}
