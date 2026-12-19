package dev.bustling;

import java.util.IdentityHashMap;
import net.minecraft.world.phys.Vec3;

/** Coverage is layout metadata shared by navigation and both editing views. */
final class PointCoverage {
    private static final IdentityHashMap<CrowdData.Emitter, CrowdData.Emitter> OWNERS = new IdentityHashMap<>();
    private static long revision = Long.MIN_VALUE;
    private static final IdentityHashMap<CrowdData.Emitter, CrowdData.Emitter> SERVER_OWNERS = new IdentityHashMap<>();
    private static long serverRevision = Long.MIN_VALUE;

    private PointCoverage() {}

    static boolean reachable(CrowdData.Emitter point) {
        return owner(point) != null;
    }

    static CrowdData.Emitter owner(CrowdData.Emitter point) {
        boolean server = PathBranches.inServerScope();
        long current = PathBranches.activeRevision();
        var map = server ? SERVER_OWNERS : OWNERS;
        if (server) {
            if (current != serverRevision) {
                SERVER_OWNERS.clear();
                serverRevision = current;
            }
        } else if (current != revision) {
            OWNERS.clear();
            revision = current;
        }
        return map.computeIfAbsent(point, PointCoverage::findOwner);
    }

    static CrowdData.Emitter ownerAt(String dimension, Vec3 position) {
        if (dimension == null || position == null) return null;
        var probe = InfoPoints.create(dimension, position);
        return findOwner(probe);
    }

    private static CrowdData.Emitter findOwner(CrowdData.Emitter point) {
        for (var layout : PathBranches.activeEmitters()) {
            if (InfoPoints.coveredBy(point, layout)) return layout;
        }
        return null;
    }

    static void clearServer() { SERVER_OWNERS.clear(); serverRevision = Long.MIN_VALUE; }
    static void clear() { OWNERS.clear(); }
}
