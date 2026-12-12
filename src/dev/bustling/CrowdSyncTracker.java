package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static dev.bustling.LayoutPayloads.*;

/** Last sent state for one viewer and one group. The transport is ordered and reliable. */
final class CrowdSyncTracker {
    private final Map<Integer, SyncActor> sent = new HashMap<>();
    private int total = -1;
    private long day, lastFull;
    private List<SyncDeath> deaths = List.of();

    boolean hasActor(int index) { return sent.containsKey(index); }

    CrowdComputeSync update(String dim, String id, int count, long worldDay, long tick,
                            double px, double py, double pz, List<SyncActor> actors, List<SyncDeath> dead) {
        boolean full = count != total || worldDay != day || tick - lastFull >= 20
                || sent.size() != actors.size() || !deaths.equals(dead);
        if (!full) {
            for (var a : actors) {
                if (!sent.containsKey(a.index())) { full = true; break; }
            }
        }
        if (full) {
            total = count;
            day = worldDay;
            lastFull = tick;
            deaths = List.copyOf(dead);
            sent.clear();
            for (var a : actors) sent.put(a.index(), a);
            return new CrowdComputeSync(dim, id, count, worldDay, true, actors, dead);
        }
        List<SyncActor> changed = null;
        for (var a : actors) {
            var old = sent.get(a.index());
            boolean urgent = a.panic() != old.panic() || a.hurt() != old.hurt() || a.aggro() != old.aggro()
                    || a.aggroTarget() != old.aggroTarget() || (a.speed() == 0) != (old.speed() == 0)
                    || (a.speed() < 0 || old.speed() < 0) && a.speed() != old.speed();
            if (!urgent) {
                double dx = a.x() - px, dy = a.y() - py, dz = a.z() - pz;
                if (dx*dx + dy*dy + dz*dz > 36*36 && ((tick + a.index()) & 1) != 0) continue;
                if (Math.abs(a.x() - old.x()) < 1.0/256 && Math.abs(a.y() - old.y()) < 1.0/256
                        && Math.abs(a.z() - old.z()) < 1.0/256 && Math.abs(a.yaw() - old.yaw()) < .012
                        && Math.abs(a.speed() - old.speed()) < 1.0/64) continue;
            }
            if (changed == null) changed = new ArrayList<>();
            changed.add(a);
            sent.put(a.index(), a);
        }
        return changed == null ? null : new CrowdComputeSync(dim, id, count, worldDay, false, changed, List.of());
    }
}
