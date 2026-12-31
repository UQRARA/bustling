package dev.bustling;

/** One temporary departure from the authored layout. Preserve the original road/branch cursor. */
final class CrowdExcursion {
    boolean active, returning;
    double x, z;
    long unseenSince = -1;
    int observed = -1;
    int returnStuckTicks;

    boolean start(double px, double pz) {
        if (active && !returning) return false;
        if (!active) { x = px; z = pz; }
        active = true;
        returning = false;
        returnStuckTicks = 0;
        return true;
    }

    boolean back(CrowdData.Emitter layout, double px, double pz, double radius) {
        return PathBranches.inside(layout, px, pz, radius)
                || (Math.hypot(px - x, pz - z) < .55 && PathBranches.insideTravelArea(layout, px, pz, radius));
    }

    boolean lost(int target, long now, boolean visible) {
        if (target != observed || visible) unseenSince = -1;
        observed = target;
        if (!visible && unseenSince < 0) unseenSince = now;
        return unseenSince >= 0 && now - unseenSince >= 60;
    }

    void clear() {
        active = returning = false;
        unseenSince = -1;
        observed = -1;
        returnStuckTicks = 0;
    }
}
