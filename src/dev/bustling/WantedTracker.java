package dev.bustling;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Lightweight, server-safe multi-target aggro ledger shared by server and client simulations.
 * - Accumulates total damage per attacker per scope and selects the highest-damage valid target.
 * - Sustains wanted state while seen; 30s full hold + 30s drain when unseen (60s total for players).
 * - Decoupled from civilians: drives armed formations & HUD status without stalling civilian flow.
 */
final class WantedTracker {
    static final long HOLD_TICKS = 600L;   // 30s full after losing sight
    static final long DECAY_TICKS = 600L;  // 30s draining from 100% -> 0%
    static final long TOTAL_TICKS = HOLD_TICKS + DECAY_TICKS; // 60s total unseen
    static final long MOB_TIMEOUT_TICKS = 320L;
    static final double SIGHT_RANGE_SQ = 64.0 * 64.0;

    static final WantedTracker SERVER = new WantedTracker();
    static final WantedTracker CLIENT = new WantedTracker();

    /** Instance-level scope resolver (thread-safe across integrated server & client). */
    private volatile ScopeResolver scopeResolver = (emitter, x, z) -> defaultScope(emitter);

    void setScopeResolver(ScopeResolver resolver) {
        this.scopeResolver = resolver == null ? (emitter, x, z) -> defaultScope(emitter) : resolver;
    }

    String scopeFor(CrowdData.Emitter emitter, double x, double z) {
        if (emitter == null) return null;
        ScopeResolver resolver = this.scopeResolver;
        return resolver != null ? resolver.resolve(emitter, x, z) : defaultScope(emitter);
    }

    @FunctionalInterface
    interface ScopeResolver {
        String resolve(CrowdData.Emitter emitter, double x, double z);
    }

    record ScopeStatus(double progress, boolean activelySeen, boolean draining, int topAttackerId, float topDamage) {}

    private static final class Entry {
        long lastSeenTick;
        long lastAttackTick;
        boolean isPlayer;
        float totalDamage;

        Entry(long tick, boolean isPlayer, float damage) {
            this.lastSeenTick = tick;
            this.lastAttackTick = tick;
            this.isPlayer = isPlayer;
            this.totalDamage = Math.max(0.1f, damage);
        }
    }

    private final Map<String, Map<Integer, Entry>> scopes = new HashMap<>();

    private WantedTracker() {}

    static String defaultScope(CrowdData.Emitter emitter) {
        if (emitter == null) return null;
        String dim = emitter.dim == null || emitter.dim.isBlank() ? "minecraft:overworld" : emitter.dim;
        return "layout:" + dim + ":" + emitter.id;
    }

    static String scopeOf(CrowdData.Emitter emitter, double x, double z) {
        return PathBranches.inServerScope() ? SERVER.scopeFor(emitter, x, z) : CLIENT.scopeFor(emitter, x, z);
    }

    synchronized boolean isWanted(String scope, int attackerId, long tick) {
        if (scope == null || attackerId < 0 || scopes.isEmpty()) return false;
        Map<Integer, Entry> map = scopes.get(scope);
        if (map == null) return false;
        Entry entry = map.get(attackerId);
        if (entry == null) return false;
        long limit = entry.isPlayer ? TOTAL_TICKS : MOB_TIMEOUT_TICKS;
        return tick - entry.lastSeenTick < limit;
    }

    synchronized void markSeen(String scope, int attackerId, long tick) {
        if (scope == null || attackerId < 0 || scopes.isEmpty()) return;
        Map<Integer, Entry> map = scopes.get(scope);
        if (map == null) return;
        Entry entry = map.get(attackerId);
        if (entry != null && tick > entry.lastSeenTick) entry.lastSeenTick = tick;
    }

    synchronized void clear() {
        scopes.clear();
    }

    synchronized void reportOffense(String scope, int attackerId, boolean isPlayer, float damage, long tick) {
        if (scope == null || attackerId < 0) return;
        float dmg = Float.isFinite(damage) && damage > 0f ? damage : 1.0f;
        Map<Integer, Entry> map = scopes.computeIfAbsent(scope, ignored -> new HashMap<>());
        Entry entry = map.get(attackerId);
        if (entry == null) {
            map.put(attackerId, new Entry(tick, isPlayer, dmg));
        } else {
            long limit = (entry.isPlayer || isPlayer) ? TOTAL_TICKS : MOB_TIMEOUT_TICKS;
            if (tick - entry.lastSeenTick >= limit) {
                entry.totalDamage = dmg;
            } else {
                entry.totalDamage = Math.min(1_000_000f, entry.totalDamage + dmg);
            }
            entry.lastSeenTick = tick;
            entry.lastAttackTick = tick;
            entry.isPlayer = entry.isPlayer || isPlayer;
        }
    }

    synchronized void markSeenAllScopes(int attackerId, long tick) {
        if (attackerId < 0 || scopes.isEmpty()) return;
        for (Map<Integer, Entry> map : scopes.values()) {
            Entry entry = map.get(attackerId);
            if (entry != null && tick > entry.lastSeenTick) {
                entry.lastSeenTick = tick;
            }
        }
    }

    synchronized void clearTarget(int attackerId) {
        if (attackerId < 0 || scopes.isEmpty()) return;
        for (Iterator<Map.Entry<String, Map<Integer, Entry>>> it = scopes.entrySet().iterator(); it.hasNext(); ) {
            Map<Integer, Entry> map = it.next().getValue();
            map.remove(attackerId);
            if (map.isEmpty()) it.remove();
        }
    }

    synchronized void prune(long tick) {
        if (scopes.isEmpty()) return;
        for (Iterator<Map.Entry<String, Map<Integer, Entry>>> it = scopes.entrySet().iterator(); it.hasNext(); ) {
            Map<Integer, Entry> map = it.next().getValue();
            map.entrySet().removeIf(e -> {
                long limit = e.getValue().isPlayer ? TOTAL_TICKS : MOB_TIMEOUT_TICKS;
                return tick - e.getValue().lastSeenTick >= limit;
            });
            if (map.isEmpty()) it.remove();
        }
    }

    synchronized boolean hasAnyWanted(String scope, long tick) {
        if (scope == null || scopes.isEmpty()) return false;
        Map<Integer, Entry> map = scopes.get(scope);
        if (map == null || map.isEmpty()) return false;
        for (Entry entry : map.values()) {
            long limit = entry.isPlayer ? TOTAL_TICKS : MOB_TIMEOUT_TICKS;
            if (tick - entry.lastSeenTick < limit) return true;
        }
        return false;
    }

    synchronized Set<Integer> activeWantedPlayers(long tick) {
        if (scopes.isEmpty()) return Set.of();
        Set<Integer> out = null;
        for (Map<Integer, Entry> map : scopes.values()) {
            for (var item : map.entrySet()) {
                Entry entry = item.getValue();
                if (entry.isPlayer && tick - entry.lastSeenTick < TOTAL_TICKS) {
                    if (out == null) out = new HashSet<>();
                    out.add(item.getKey());
                }
            }
        }
        return out == null ? Set.of() : out;
    }

    /** Picks the alive valid target with the HIGHEST cumulative damage in this scope. */
    synchronized int pickTarget(String scope, Level level, double ax, double ay, double az,
                                int currentTargetId, long tick, Predicate<LivingEntity> validTarget) {
        if (scope == null || level == null || scopes.isEmpty()) return -1;
        Map<Integer, Entry> map = scopes.get(scope);
        if (map == null || map.isEmpty()) return -1;
        int bestId = -1;
        float bestDamage = -1f;
        double bestTieDist = Double.POSITIVE_INFINITY;
        for (Iterator<Map.Entry<Integer, Entry>> it = map.entrySet().iterator(); it.hasNext(); ) {
            var item = it.next();
            int id = item.getKey();
            Entry entry = item.getValue();
            long limit = entry.isPlayer ? TOTAL_TICKS : MOB_TIMEOUT_TICKS;
            if (tick - entry.lastSeenTick >= limit) {
                it.remove();
                continue;
            }
            Entity ent = level.getEntity(id);
            if (!(ent instanceof LivingEntity living) || !living.isAlive() || living.isSpectator()) {
                it.remove();
                continue;
            }
            if (validTarget != null && !validTarget.test(living)) continue;
            float dmg = entry.totalDamage;
            double dSq = living.distanceToSqr(ax, ay, az);
            double tieDist = id == currentTargetId ? dSq * 0.78 : dSq;
            if (bestId < 0 || dmg > bestDamage + 0.5f
                    || (Math.abs(dmg - bestDamage) <= 0.5f && tieDist < bestTieDist)) {
                bestId = id;
                bestDamage = dmg;
                bestTieDist = tieDist;
            }
        }
        if (map.isEmpty()) scopes.remove(scope);
        return bestId;
    }

    synchronized ScopeStatus scopeStatus(String scope, long tick) {
        if (scope == null || scopes.isEmpty()) return new ScopeStatus(0.0, false, false, -1, 0f);
        Map<Integer, Entry> map = scopes.get(scope);
        if (map == null || map.isEmpty()) return new ScopeStatus(0.0, false, false, -1, 0f);
        double bestProgress = 0.0;
        boolean anySeen = false;
        boolean anyInHold = false;
        boolean anyDraining = false;
        int topId = -1;
        float topDamage = 0f;
        for (var item : map.entrySet()) {
            Entry entry = item.getValue();
            long limit = entry.isPlayer ? TOTAL_TICKS : MOB_TIMEOUT_TICKS;
            long unseen = Math.max(0L, tick - entry.lastSeenTick);
            if (unseen >= limit) continue;
            double progress = entry.isPlayer
                    ? (unseen <= HOLD_TICKS ? 1.0 : Math.clamp(1.0 - (unseen - HOLD_TICKS) / (double) DECAY_TICKS, 0.0, 1.0))
                    : Math.clamp(1.0 - unseen / (double) MOB_TIMEOUT_TICKS, 0.0, 1.0);
            if (unseen <= 40L) anySeen = true;
            else if (entry.isPlayer && unseen <= HOLD_TICKS) anyInHold = true;
            else anyDraining = true;
            if (progress > bestProgress) bestProgress = progress;
            if (entry.totalDamage > topDamage) {
                topDamage = entry.totalDamage;
                topId = item.getKey();
            }
        }
        return new ScopeStatus(bestProgress, anySeen, anyDraining && !anySeen && !anyInHold, topId, topDamage);
    }
}
