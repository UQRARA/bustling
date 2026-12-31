package dev.bustling;

import java.util.List;

/**
 * Silent Jurisdiction Universal Bridge home-area anti-empty policy (shared by client & server, 100% server-safe).
 *
 * Keeps bridged home layouts lively while respecting the Jurisdiction total population cap, AND
 * strictly suspends replenishment / home-return whenever the player clears an area through combat,
 * weapon intimidation, panic/fear, or zero spawn target ("杀出一片空城").
 */
public final class BridgeHomePolicy {
    static final double ROAM_CAP_RATIO = 0.40;
    static final double HOME_FLOOR_RATIO = 0.72;
    static final double HOME_TARGET_RATIO = 0.88;
    static final double MAX_OVERFLOW_RATIO = 0.40;
    static final double MAX_ROAM_DIST_SQ = 36.0 * 36.0;
    static final long COMBAT_CLEAR_COOLDOWN_TICKS = 2400L; // 2 minutes after combat/panic/kill

    private BridgeHomePolicy() {}

    /** True if row is a normal home layout (region/path/diffuser) bridged by an enabled Jurisdiction. */
    static boolean isBridgedHome(List<CrowdData.Emitter> rows, CrowdData.Emitter row) {
        if (rows == null || row == null || !row.enabled || row.subLevel != null) return false;
        if (JurisdictionZones.isJurisdiction(row) || InfoPoints.isPoint(row)
                || SoundDeviceData.isSoundDevice(row) || NodeGeometry.inverted(row)) {
            return false;
        }
        return JurisdictionZones.bridgeDistrict(rows, row) != null;
    }

    /** Max peaceful walkers from this home layout allowed to roam outside its own bounds simultaneously. */
    public static int maxRoamers(int baseCount) {
        if (baseCount <= 1) return 0;
        return Math.max(1, (int) Math.floor(baseCount * ROAM_CAP_RATIO));
    }

    /** Whether a walker inside home is allowed to pick a bridge wander target outside its home bounds. */
    public static boolean allowLeavingHome(int baseCount, int outsidePeaceful, boolean panicked, boolean aggro) {
        if (panicked || aggro) return true; // Fleeing / fighting walkers NEVER blocked inside home
        return outsidePeaceful < maxRoamers(baseCount);
    }

    /** Whether an outside-home walker should gently steer back toward its home layout. */
    public static boolean shouldPullHome(int actorIndex, int baseCount, int outsidePeaceful,
                                         int outsideTicks, double homeDistSq, boolean panicked, boolean aggro) {
        if (panicked || aggro) return false; // Fleeing / fighting walkers NEVER pulled back!
        if (outsideTicks <= 0) return false;
        int dwell = 400 + Math.floorMod(actorIndex * 73, 300); // 20..35s natural roam window
        return outsideTicks >= dwell
                || homeDistSq >= MAX_ROAM_DIST_SQ
                || outsidePeaceful > maxRoamers(baseCount);
    }

    /** Computes remaining population headroom inside the jurisdiction's total cap. */
    public static int districtHeadroom(CrowdData.Emitter district, int currentDistrictPop) {
        if (district == null) return 0;
        int cap = JurisdictionZones.totalPopulation(district);
        return Math.max(0, cap - Math.max(0, currentDistrictPop));
    }

    /**
     * Computes desired silent replenishment slots for a bridged home layout.
     * Strictly returns 0 whenever combat/fear/kills occurred, wanted threat is active, or baseCount <= 0.
     */
    public static int computeReplenishTarget(int baseCount, int inHomePeaceful, int outsidePeaceful,
                                             int killedCount, int panickedCount,
                                             boolean combatCleared, boolean wantedActive, int districtHeadroom) {
        if (baseCount <= 0 || combatCleared || wantedActive || killedCount > 0 || panickedCount > 0) {
            return 0;
        }
        if (outsidePeaceful <= 0 || districtHeadroom <= 0) {
            return 0;
        }
        int floor = (int) Math.ceil(baseCount * HOME_FLOOR_RATIO);
        if (inHomePeaceful >= floor) {
            return 0;
        }
        int targetHome = (int) Math.ceil(baseCount * HOME_TARGET_RATIO);
        int deficit = Math.max(0, targetHome - inHomePeaceful);
        int maxOverflow = Math.max(1, (int) Math.ceil(baseCount * MAX_OVERFLOW_RATIO));
        int desired = Math.min(outsidePeaceful, Math.min(deficit, maxOverflow));
        return Math.min(desired, districtHeadroom);
    }

    /** Smoothly steps current replenishment bonus toward target (instant drop to 0 on combat clearance). */
    public static int stepSmoothBonus(int currentBonus, int desiredBonus, boolean combatCleared) {
        if (combatCleared) return 0;
        if (desiredBonus > currentBonus) return currentBonus + 1;
        if (desiredBonus < currentBonus) return Math.max(0, currentBonus - 1);
        return currentBonus;
    }
}
