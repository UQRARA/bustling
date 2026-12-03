package dev.bustling;

import java.util.IdentityHashMap;

/** Coverage is layout metadata shared by navigation and both editing views. */
final class PointCoverage {
    private static final IdentityHashMap<CrowdData.Emitter, Boolean> CACHE = new IdentityHashMap<>();
    private static long revision = Long.MIN_VALUE;

    private PointCoverage() {}

    static boolean reachable(CrowdData.Emitter point) {
        long current = WorldSystem.allocationRevision();
        if (current != revision) {
            CACHE.clear();
            revision = current;
        }
        return CACHE.computeIfAbsent(point, PointCoverage::covered);
    }

    private static boolean covered(CrowdData.Emitter point) {
        for (var layout : CrowdData.EMITTERS) {
            if (InfoPoints.coveredBy(point, layout)) return true;
        }
        return false;
    }

    static void clear() { CACHE.clear(); }
}
