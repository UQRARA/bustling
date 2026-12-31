package dev.bustling;

import java.util.List;

/**
 * Server-safe tactical combat coordinator and solid combat spacing solver shared by
 * client {@link CrowdNavigation} and server {@link ServerCrowdCompute}.
 *
 * <p>Provides:
 * <ul>
 *   <li>Solid body hitbox clearance with asymmetric overlap yield (prevents clumping AND eliminates
 *       synchronized magnetic ping-pong bouncing between teammates).</li>
 *   <li>Pin + Left/Right Pincer + Rear-Flank (绕后/包夹) curved melee envelopment with organic per-unit
 *       variance and concentric inner/outer rings for large groups.</li>
 *   <li>Crescent firing-line fanning (半月远射阵线) with individualized standoff hysteresis bands and
 *       friendly-fire lane clearance sidestepping.</li>
 * </ul>
 */
final class CombatTactics {
    static final int ROLE_FRONT_PIN = 0;
    static final int ROLE_LEFT_PINCER = 1;
    static final int ROLE_RIGHT_PINCER = 2;
    static final int ROLE_REAR_FLANK = 3;
    static final int ROLE_OUTER_RING = 4;
    static final int ROLE_SHIELD_VANGUARD = 5;
    static final int ROLE_RANGED_GUARD = 6;
    static final int ROLE_CAVALRY_CHARGE = 7;
    static final int ROLE_CAVALRY_STANDBY = 8;

    static final int STATE_HOLD = 0;
    static final int STATE_MOVE = 1;
    static final int STATE_KITE = 2;

    static final int CAV_APPROACH = 0;
    static final int CAV_GALLOP = 1;
    static final int CAV_OVERSHOOT = 2;
    static final int CAV_STANDBY = 3;

    static final double CAV_GALLOP_MAX_TURN_RAD_PER_SEC = 0.45;
    static final double CAV_DODGE_ANGLE_RAD = 0.56;
    static final double CAV_CHARGE_STRIKE_MIN_SPEED = 5.0;

    static final double MELEE_TOO_CLOSE_FOOT = 1.48;
    static final double MELEE_TOO_CLOSE_SHIELD = 1.38;

    static final int INNER_FOOT_CAPACITY = 6;
    static final int INNER_MOUNTED_CAPACITY = 5;

    private static final double FOOT_SHOULDER_PAD = 0.08;
    private static final double MOUNT_SHOULDER_PAD = 0.16;

    private CombatTactics() {}

    static double wrapAngle(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
    }

    /** Deterministic per-unit organic variance in [-1.0, +1.0] so units feel human, not synchronized clones. */
    static double unitVariance(long unitId, int salt) {
        long h = unitId * 0x9E3779B97F4A7C15L ^ (salt * 0xBF58476D1CE4E5B9L);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h = h ^ (h >>> 31);
        return ((h & 0xFFFFL) / 32767.5) - 1.0;
    }

    /** Converts Minecraft entity head yaw (degrees, 0=+Z, 90=-X) into Bustling heading (rad, atan2(dx, dz)). */
    static double minecraftYawToHeading(float yawDegrees) {
        return wrapAngle(-Math.toRadians(yawDegrees));
    }

    /** Full combat hitbox clearance between two bodies (never reduced to 0.58x same-formation overlap). */
    static double combatClearance(CrowdSpacing.Body a, CrowdSpacing.Body b) {
        double sum = a.radius + b.radius;
        boolean wide = a.radius >= 0.55 || b.radius >= 0.55;
        return sum + (wide ? MOUNT_SHOULDER_PAD : FOOT_SHOULDER_PAD);
    }

    /**
     * Checks whether moving {@code self} from {@code (ax, az)} by {@code (dx, dz)} violates solid combat
     * hitbox clearance against any living neighbor (including same-squad teammates and their reserved targets).
     *
     * <p>If {@code self} is already overlapping a neighbor (e.g. exiting a 1-block doorway), steps that
     * genuinely increase separation from that neighbor are permitted so bodies peel apart cleanly.
     */
    static boolean blocksCombatStep(CrowdSpacing.Body self, List<CrowdSpacing.Body> neighbors,
                                    double ax, double az, double dx, double dz) {
        return blocksCombatStep(self, neighbors, ax, az, dx, dz, false);
    }

    /**
     * Overload supporting cavalry rank-parting: when {@code allowCavalryPartFoot} is true for a mounted horse
     * ({@code self.radius >= 0.55}), friendly unmounted foot infantry ({@code other.radius < 0.55}) yield out of
     * the charge/withdrawal path instead of trapping cavalry inside an infantry surround, while horse-to-horse
     * clearance remains strictly solid.
     */
    static boolean blocksCombatStep(CrowdSpacing.Body self, List<CrowdSpacing.Body> neighbors,
                                    double ax, double az, double dx, double dz, boolean allowCavalryPartFoot) {
        if (self == null || neighbors == null || neighbors.isEmpty()) return false;
        boolean mountedSelf = allowCavalryPartFoot && self.radius >= 0.55;
        double nx = ax + dx, nz = az + dz;
        for (int i = 0, n = neighbors.size(); i < n; i++) {
            CrowdSpacing.Body other = neighbors.get(i);
            if (other == null || other == self) continue;
            if (mountedSelf && other.radius < 0.55) continue;
            if (Math.abs(self.y - other.y) >= Math.max(self.height, other.height) * 0.92) continue;
            double clear = combatClearance(self, other);
            double clearSq = clear * clear;

            if (violatesPoint(ax, az, nx, nz, other.x, other.z, clearSq)) return true;
            if (Math.abs(other.targetX - other.x) > 1e-4 || Math.abs(other.targetZ - other.z) > 1e-4) {
                if (violatesPoint(ax, az, nx, nz, other.targetX, other.targetZ, clearSq)) return true;
            }
        }
        return false;
    }

    private static boolean violatesPoint(double ax, double az, double nx, double nz,
                                         double ox, double oz, double clearSq) {
        double curDx = ax - ox, curDz = az - oz;
        double curSq = curDx * curDx + curDz * curDz;
        double nxtDx = nx - ox, nxtDz = nz - oz;
        double nxtSq = nxtDx * nxtDx + nxtDz * nxtDz;
        if (nxtSq >= clearSq) return false;
        // Already inside clearance: allow only steps that genuinely increase separation
        if (curSq < clearSq) {
            return nxtSq <= curSq + 0.008;
        }
        return true;
    }

    /**
     * Computes a gentle radial separation steering nudge for actively moving combat units so teammates
     * organically flow around one another without harsh magnetic bouncing.
     *
     * @return maximum penetration overlap (0 when completely clear)
     */
    static double separationPush(CrowdSpacing.Body self, List<CrowdSpacing.Body> neighbors,
                                 double ax, double az, double[] outXZ) {
        outXZ[0] = 0.0;
        outXZ[1] = 0.0;
        if (self == null || neighbors == null || neighbors.isEmpty()) return 0.0;
        double px = 0.0, pz = 0.0;
        double maxOverlap = 0.0;
        for (int i = 0, n = neighbors.size(); i < n; i++) {
            CrowdSpacing.Body other = neighbors.get(i);
            if (other == null || other == self) continue;
            if (Math.abs(self.y - other.y) >= Math.max(self.height, other.height) * 0.92) continue;
            double clear = combatClearance(self, other);
            double softRange = clear + 0.12;
            double ox = (other.x + other.targetX) * 0.5;
            double oz = (other.z + other.targetZ) * 0.5;
            double dx = ax - ox, dz = az - oz;
            double distSq = dx * dx + dz * dz;
            if (distSq >= softRange * softRange) continue;
            double dist = Math.sqrt(distSq);
            double ux, uz;
            if (dist < 1e-4) {
                double tieAngle = ((self.id * 2654435761L) & 1023L) * (Math.PI * 2.0 / 1024.0);
                ux = Math.sin(tieAngle);
                uz = Math.cos(tieAngle);
            } else {
                ux = dx / dist;
                uz = dz / dist;
            }
            if (dist < clear) {
                double pen = clear - dist;
                maxOverlap = Math.max(maxOverlap, pen);
                double w = 0.55 + pen * 1.4;
                px += ux * w;
                pz += uz * w;
            } else {
                double frac = 1.0 - (dist - clear) / 0.12;
                px += ux * (frac * 0.25);
                pz += uz * (frac * 0.25);
            }
        }
        double len = Math.hypot(px, pz);
        if (len > 0.90) {
            px = px / len * 0.90;
            pz = pz / len * 0.90;
        }
        outXZ[0] = px;
        outXZ[1] = pz;
        return maxOverlap;
    }

    /**
     * Asymmetric overlap check for stationary/holding fighters: only triggers when two bodies genuinely
     * clip deeply (&gt; 0.16m) AND only the higher-ID unit yields — completely eliminating synchronized
     * mutual back-and-forth bouncing!
     */
    static double asymmetricOverlapPush(CrowdSpacing.Body self, List<CrowdSpacing.Body> neighbors,
                                           double ax, double az, double[] outXZ) {
        outXZ[0] = 0.0;
        outXZ[1] = 0.0;
        if (self == null || neighbors == null || neighbors.isEmpty()) return 0.0;
        double px = 0.0, pz = 0.0;
        double maxYieldPen = 0.0;
        for (int i = 0, n = neighbors.size(); i < n; i++) {
            CrowdSpacing.Body other = neighbors.get(i);
            if (other == null || other == self) continue;
            if (Math.abs(self.y - other.y) >= Math.max(self.height, other.height) * 0.92) continue;
            // Asymmetric tie-break: lower-ID fighter holds stance steadily while higher-ID steps aside cleanly
            if (self.id <= other.id) continue;
            double clear = combatClearance(self, other);
            double dx = ax - other.x, dz = az - other.z;
            double dist = Math.hypot(dx, dz);
            double pen = clear - dist;
            if (pen <= 0.16) continue;
            maxYieldPen = Math.max(maxYieldPen, pen);
            double ux, uz;
            if (dist < 1e-4) {
                double tieAngle = ((self.id * 2654435761L) & 1023L) * (Math.PI * 2.0 / 1024.0);
                ux = Math.sin(tieAngle);
                uz = Math.cos(tieAngle);
            } else {
                ux = dx / dist;
                uz = dz / dist;
            }
            px += ux * (0.6 + pen);
            pz += uz * (0.6 + pen);
        }
        double len = Math.hypot(px, pz);
        if (len > 1.0) {
            px /= len;
            pz /= len;
        }
        outXZ[0] = px;
        outXZ[1] = pz;
        return maxYieldPen;
    }

    /**
     * Checks if any living neighbor sits directly inside the firing corridor between shooter
     * {@code (ax, az)} and target {@code (tx, tz)}.
     *
     * @return {@code +1} if shooter should sidestep right (positive angle), {@code -1} for left, {@code 0} if clear
     */
    static int firingLaneBlockedSide(CrowdSpacing.Body self, List<CrowdSpacing.Body> neighbors,
                                     double ax, double az, double tx, double tz) {
        if (self == null || neighbors == null || neighbors.isEmpty()) return 0;
        double dx = tx - ax, dz = tz - az;
        double dist = Math.hypot(dx, dz);
        if (dist < 1.8) return 0;
        double fwdX = dx / dist, fwdZ = dz / dist;
        double rightX = fwdZ, rightZ = -fwdX;
        double nearestProj = Double.MAX_VALUE;
        int clearSide = 0;
        for (int i = 0, n = neighbors.size(); i < n; i++) {
            CrowdSpacing.Body other = neighbors.get(i);
            if (other == null || other == self) continue;
            if (Math.abs(self.y - other.y) >= Math.max(self.height, other.height) * 1.05) continue;
            double ox = other.x - ax, oz = other.z - az;
            double proj = ox * fwdX + oz * fwdZ;
            if (proj <= 1.35 || proj >= dist - 0.85) continue;
            double lat = ox * rightX + oz * rightZ;
            double corridor = other.radius + 0.34;
            if (Math.abs(lat) < corridor && proj < nearestProj) {
                nearestProj = proj;
                if (Math.abs(lat) < 0.08) {
                    clearSide = ((self.id & 1L) == 0L) ? 1 : -1;
                } else {
                    clearSide = lat > 0 ? -1 : 1;
                }
            }
        }
        return clearSide;
    }

    /** Backward-compatible overload for unshielded melee goal computation. */
    static void computeMeleeGoal(long unitId, double actorX, double actorZ, boolean mounted,
                                 double targetX, double targetZ, double targetFacing, double anchorHeading,
                                 int meleeRank, int meleeCount, int stallTicks, double orbitPhase,
                                 double[] outGoal) {
        computeMeleeGoal(unitId, actorX, actorZ, mounted, false, 0,
                targetX, targetZ, targetFacing, anchorHeading, meleeRank, meleeCount, stallTicks, orbitPhase, outGoal);
    }

    /**
     * Computes a tactical melee envelopment waypoint (Shield Vanguard Front-Wall / Front Pin / Left-Right Pincer /
     * Rear-Flank / Outer Ring) with organic per-unit variance.
     *
     * <p>When {@code hasShield} is true, the unit takes aggressive vanguard priority directly on the enemy's front
     * (forming a shield wall when multiple shield-bearers are present) while unshielded melee teammates
     * automatically swing around the flanks and rear behind the shield line.
     *
     * @param unitId        stable entity/body ID for organic individual radius &amp; angle variation
     * @param hasShield     true when this melee unit carries an offhand shield
     * @param shieldCount   number of alive melee shield-bearers engaging this target (ranked first)
     * @param outGoal       output array length &gt;= 4: {@code [goalX, goalZ, ringRadius, roleCode]}
     */
    static void computeMeleeGoal(long unitId, double actorX, double actorZ, boolean mounted,
                                 boolean hasShield, int shieldCount,
                                 double targetX, double targetZ, double targetFacing, double anchorHeading,
                                 int meleeRank, int meleeCount, int stallTicks, double orbitPhase,
                                 double[] outGoal) {
        int count = Math.max(1, meleeCount);
        int rank = Math.max(0, meleeRank);
        int shields = Math.max(0, Math.min(shieldCount, count));
        int innerCap = mounted ? INNER_MOUNTED_CAPACITY : INNER_FOOT_CAPACITY;

        // Per-unit human variance: breaks geometric compass symmetry so soldiers look alive
        double radVar = unitVariance(unitId, 11) * (mounted ? 0.34 : 0.24);
        double angVar = unitVariance(unitId, 23) * Math.toRadians(mounted ? 11.0 : 10.0);
        double innerRadius = (mounted ? 2.65 : 2.08) + radVar;

        double actorAngle = Math.atan2(actorX - targetX, actorZ - targetZ);
        double frontRef = Double.isFinite(targetFacing) ? targetFacing : anchorHeading;
        double approachRef = Double.isFinite(anchorHeading) ? anchorHeading : actorAngle;

        double sectorAngle;
        double ringRadius;
        int roleCode;
        int flankSign = (rank & 1) == 0 ? 1 : -1;

        if (hasShield && rank < Math.min(5, Math.max(3, innerCap))) {
            // Shield-bearers rush to the very front to intercept enemy blows and form a front shield wall!
            ringRadius = (mounted ? 2.45 : 1.78) + radVar * 0.65;
            int shieldSlot = Math.min(rank, Math.max(0, shields - 1));
            double wallOffset;
            if (shields <= 1 || shieldSlot == 0) {
                wallOffset = 0.0;
            } else {
                int tier = (shieldSlot + 1) / 2;
                int side = (shieldSlot & 1) == 1 ? 1 : -1;
                wallOffset = side * Math.toRadians(Math.min(82.0, tier * (mounted ? 38.0 : 28.0)));
            }
            sectorAngle = wrapAngle(frontRef + wallOffset + angVar * 0.45);
            roleCode = ROLE_SHIELD_VANGUARD;
        } else if (rank < innerCap) {
            ringRadius = innerRadius;
            if (shields > 0) {
                // Shield-bearers already anchor the front: unshielded melee teammates specialize in flanking & rear backstabs!
                int flankRank = Math.max(0, rank - shields);
                double[] flankDegs = {180.0, 96.0, -96.0, 142.0, -142.0, 62.0, -62.0};
                double deg = flankDegs[Math.min(flankRank, flankDegs.length - 1)];
                sectorAngle = wrapAngle(frontRef + Math.toRadians(deg) + angVar);
                if (flankRank == 0) {
                    roleCode = ROLE_REAR_FLANK;
                    flankSign = ((unitId & 1L) == 0L) ? 1 : -1;
                } else {
                    roleCode = deg >= 0 ? ROLE_LEFT_PINCER : ROLE_RIGHT_PINCER;
                    flankSign = deg >= 0 ? 1 : -1;
                }
            } else if (count == 1) {
                sectorAngle = wrapAngle(approachRef + angVar * 0.5);
                roleCode = ROLE_FRONT_PIN;
            } else if (count == 2) {
                if (rank == 0) {
                    sectorAngle = wrapAngle(approachRef + angVar * 0.5);
                    roleCode = ROLE_FRONT_PIN;
                } else {
                    sectorAngle = wrapAngle(frontRef + Math.PI + angVar);
                    roleCode = ROLE_REAR_FLANK;
                }
            } else if (count == 3) {
                if (rank == 0) {
                    sectorAngle = wrapAngle(approachRef + angVar * 0.5);
                    roleCode = ROLE_FRONT_PIN;
                } else if (rank == 1) {
                    sectorAngle = wrapAngle(frontRef + Math.toRadians(118.0) + angVar);
                    roleCode = ROLE_LEFT_PINCER;
                    flankSign = 1;
                } else {
                    sectorAngle = wrapAngle(frontRef - Math.toRadians(118.0) + angVar);
                    roleCode = ROLE_RIGHT_PINCER;
                    flankSign = -1;
                }
            } else if (count == 4) {
                switch (rank) {
                    case 0 -> { sectorAngle = wrapAngle(frontRef + angVar * 0.6); roleCode = ROLE_FRONT_PIN; }
                    case 1 -> { sectorAngle = wrapAngle(frontRef + Math.toRadians(92.0) + angVar); roleCode = ROLE_LEFT_PINCER; flankSign = 1; }
                    case 2 -> { sectorAngle = wrapAngle(frontRef - Math.toRadians(92.0) + angVar); roleCode = ROLE_RIGHT_PINCER; flankSign = -1; }
                    default -> { sectorAngle = wrapAngle(frontRef + Math.PI + angVar); roleCode = ROLE_REAR_FLANK; flankSign = 1; }
                }
            } else {
                int innerTotal = Math.min(count, innerCap);
                if (innerTotal == 5) {
                    double[] degs = {0.0, 180.0, 76.0, -76.0, 136.0};
                    sectorAngle = wrapAngle(frontRef + Math.toRadians(degs[rank]) + angVar);
                } else {
                    double[] degs = {0.0, 180.0, 68.0, -68.0, 130.0, -130.0};
                    sectorAngle = wrapAngle(frontRef + Math.toRadians(degs[rank]) + angVar);
                }
                if (rank == 0) roleCode = ROLE_FRONT_PIN;
                else if (rank == 1) roleCode = ROLE_REAR_FLANK;
                else roleCode = (rank & 1) == 0 ? ROLE_LEFT_PINCER : ROLE_RIGHT_PINCER;
                flankSign = (rank & 1) == 0 ? 1 : -1;
            }
        } else {
            // Outer containment reserve: rock-steady grounded positions anchored to approach axis (NO restless orbiting!)
            int outerIdx = rank - innerCap;
            int layer = outerIdx / 8;
            int posInLayer = outerIdx % 8;
            int countInLayer = Math.min(8, Math.max(1, count - innerCap - layer * 8));
            ringRadius = (mounted ? 4.25 : 3.45) + layer * (mounted ? 1.55 : 1.25) + radVar * 1.1;
            double step = (Math.PI * 2.0) / Math.max(4, countInLayer);
            double halfOffset = step * 0.5 + angVar;
            // Anchor to world-stable approachRef so enemy head-turning doesn't drag outer reserves in circles
            sectorAngle = wrapAngle(approachRef + halfOffset + posInLayer * step);
            roleCode = ROLE_OUTER_RING;
        }

        // Wall / narrow corridor graceful fallback when stalled
        if (stallTicks >= 10) {
            double pull = Math.min(0.92, (stallTicks - 8) * 0.14);
            sectorAngle = wrapAngle(sectorAngle + wrapAngle(actorAngle - sectorAngle) * pull);
        } else if (stallTicks >= 4) {
            flankSign = -flankSign;
        }

        double curDist = Math.hypot(actorX - targetX, actorZ - targetZ);
        double angDiff = wrapAngle(sectorAngle - actorAngle);
        if (Math.abs(Math.abs(angDiff) - Math.PI) < 0.22) {
            angDiff = flankSign * Math.PI;
        } else if (stallTicks >= 4 && stallTicks < 10 && Math.abs(angDiff) > 0.75) {
            if (Math.signum(angDiff) != flankSign) {
                angDiff = flankSign * (Math.PI * 2.0 - Math.abs(angDiff));
            }
        }

        double goalAngle;
        double goalRadius;
        double absAng = Math.abs(angDiff);
        if (absAng > 0.68 && curDist < ringRadius + 10.5 && stallTicks < 10 && roleCode != ROLE_SHIELD_VANGUARD) {
            double stepArc = Compat1201.clamp(angDiff, -0.82, 0.82);
            goalAngle = wrapAngle(actorAngle + stepArc);
            double sweepBoost = (mounted ? 2.45 : 1.75) * Compat1201.clamp((absAng - 0.45) / 1.75, 0.25, 1.0);
            goalRadius = Math.max(ringRadius + sweepBoost, Math.min(curDist, ringRadius + sweepBoost + 1.2));
        } else if (roleCode == ROLE_SHIELD_VANGUARD && absAng > 0.85 && curDist < ringRadius + 6.0 && stallTicks < 10) {
            // Shield-bearer quickly steps around to intercept the enemy's front without cutting through enemy center
            double stepArc = Compat1201.clamp(angDiff, -0.95, 0.95);
            goalAngle = wrapAngle(actorAngle + stepArc);
            goalRadius = ringRadius + (mounted ? 1.45 : 1.05);
        } else {
            goalAngle = sectorAngle;
            goalRadius = ringRadius;
        }

        outGoal[0] = targetX + Math.sin(goalAngle) * goalRadius;
        outGoal[1] = targetZ + Math.cos(goalAngle) * goalRadius;
        outGoal[2] = ringRadius;
        outGoal[3] = roleCode;
    }

    /**
     * Checks whether an incoming hit along direction {@code (hitDirX, hitDirZ)} strikes the front shield arc
     * of a defender facing {@code defenderYaw} (Bustling heading rad).
     * Note: {@code hitDir} points FROM attacker TO defender, so incoming vector toward attacker is {@code (-hitDirX, -hitDirZ)}.
     */
    static boolean isFrontShieldArc(double defenderYaw, double hitDirX, double hitDirZ) {
        double len = Math.hypot(hitDirX, hitDirZ);
        if (len < 1e-5) return true;
        double toAttackerX = -hitDirX / len;
        double toAttackerZ = -hitDirZ / len;
        double fwdX = Math.sin(defenderYaw);
        double fwdZ = Math.cos(defenderYaw);
        // Generous ~170-degree front shield arc (cos(85 deg) ≈ 0.087; allow slight side block down to -0.12)
        return (fwdX * toAttackerX + fwdZ * toAttackerZ) >= -0.12;
    }

    /** Minimum commitment duration (ticks) before a unit re-evaluates switching to a different live target (4.5s base + per-unit stagger). */
    static final long MIN_TARGET_COMMIT_TICKS = 90L;

    /**
     * Determines whether an actively engaged unit should break its current target lock early.
     * Prevents multi-target aggro flickering while still allowing immediate response on target death
     * or point-blank self-defense when the current target is far away.
     */
    static boolean shouldBreakTargetLock(double curTargetDist, double newAttackerDist,
                                         boolean directHitSelf, boolean curTargetAlive,
                                         long tick, long commitUntil) {
        if (!curTargetAlive) return true;
        if (directHitSelf && newAttackerDist <= 3.2 && curTargetDist > 7.0) return true;
        return tick >= commitUntil;
    }

    /**
     * Load-balanced multi-target force-splitting selector shared by client and server.
     * Ensures squads split cleanly across multiple hostile targets instead of dogpiling a single enemy,
     * prioritizes uncovered threats and close-quarters danger, spreads shield-bearers across fronts,
     * and preserves target stickiness to prevent wavering.
     *
     * @param targetIds        candidate entity IDs [0..targetCount)
     * @param targetX          candidate X positions
     * @param targetZ          candidate Z positions
     * @param targetPriority   extra priority bonus per target (e.g. +3.5 for wanted players or ranged mobs)
     * @param assignedCounts   current number of fighters already assigned to each candidate (NOT mutated)
     * @param shieldCounts     current number of shield-bearers assigned to each candidate (nullable)
     * @param targetCount      number of valid candidates (&gt;= 1)
     * @param actorX           unit X
     * @param actorZ           unit Z
     * @param currentTargetId  unit's current locked target ID (or -1)
     * @param isShield         true when this unit is a melee shield-bearer
     * @param maxPerTarget     soft capacity per target before strong overflow penalty kicks in
     * @return chosen index in {@code [0..targetCount)}, or {@code -1} if no candidates
     */
    static int selectSplitTargetIndex(int[] targetIds, double[] targetX, double[] targetZ,
                                      double[] targetPriority, int[] assignedCounts, int[] shieldCounts,
                                      int targetCount, double actorX, double actorZ,
                                      int currentTargetId, boolean isShield, int maxPerTarget) {
        if (targetCount <= 0) return -1;
        if (targetCount == 1) return 0;

        int cap = Math.max(1, maxPerTarget);
        int bestIdx = 0;
        double bestCost = Double.POSITIVE_INFINITY;
        for (int i = 0; i < targetCount; i++) {
            double dist = Math.hypot(targetX[i] - actorX, targetZ[i] - actorZ);
            int load = assignedCounts[i];
            // Uncovered enemy gets urgent priority so no hostile walks unchallenged;
            // crowded enemies incur progressive load penalty so fighters naturally split forces.
            double loadCost = load == 0 ? -10.0 : load * 5.2;
            if (load >= cap) loadCost += 11.0 + (load - cap) * 3.5;
            if (isShield && shieldCounts != null) {
                // Spread shield-bearers across separate fronts first before doubling up a shield wall
                loadCost += shieldCounts[i] == 0 ? -4.5 : shieldCounts[i] * 5.5;
            }
            // Immediate self-defense bonus if an enemy is right in this fighter's face
            double closeDanger = dist <= 3.2 ? -6.5 : 0.0;
            // Strong target commitment hysteresis prevents oscillating back & forth between comparable threats
            double sticky = (targetIds[i] == currentTargetId) ? -11.0 : 0.0;
            double prio = targetPriority != null ? targetPriority[i] : 0.0;
            double cost = dist + loadCost + closeDanger + sticky - prio;
            if (cost < bestCost) {
                bestCost = cost;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    /**
     * Computes a tactical ranged crescent firing-line slot (半月远射阵线) with individualized hysteresis
     * standoff thresholds so ranged units don't synchronously flip back and forth at a fixed distance!
     *
     * @param outGoal output array length &gt;= 5:
     *                {@code [goalX, goalZ, retreatTriggerDist, retreatExitDist, maxFireDist]}
     */
    static void computeRangedGoal(long unitId, double actorX, double actorZ, boolean mounted,
                                  double targetX, double targetZ, double anchorHeading,
                                  int rangedRank, int rangedCount, boolean hasMeleeAllies,
                                  int laneBlockedSide, int stallTicks, double[] outGoal) {
        int rank = Math.max(0, rangedRank);
        int count = Math.max(1, rangedCount);
        double distVar = unitVariance(unitId, 37) * (mounted ? 1.35 : 1.10);
        double angVar = unitVariance(unitId, 53) * Math.toRadians(7.5);

        // Clean hysteresis band: trigger retreat at ~7.0m, finish retreating only at ~11.0m (+3.8–4.5m gap!)
        double retreatTrigger = (mounted ? 8.2 : 7.0) + distVar * 0.75;
        double retreatExit = retreatTrigger + (mounted ? 4.4 : 3.8);
        double maxFire = (mounted ? 20.5 : 18.5) + distVar;
        double baseStand = (mounted ? 14.8 : 12.8) + distVar;
        double standoff = baseStand + ((rank & 1) == 0 ? -0.8 : 1.3) + (rank / 6) * 2.1;

        double actorAngle = Math.atan2(actorX - targetX, actorZ - targetZ);
        double baseAxis = Double.isFinite(anchorHeading) ? anchorHeading : actorAngle;

        double arcStepRad = Math.toRadians(mounted ? 25.0 : 21.0);
        int wingIdx = hasMeleeAllies ? (rank + 1) : rank;
        double offsetAngle;
        if (wingIdx == 0) {
            offsetAngle = 0.0;
        } else {
            int tier = (wingIdx + 1) / 2;
            int side = (wingIdx & 1) == 1 ? 1 : -1;
            double maxSpread = Math.toRadians(count <= 4 ? 72.0 : 108.0);
            offsetAngle = side * Math.min(maxSpread, tier * arcStepRad);
        }

        if (laneBlockedSide != 0 && Math.abs(wrapAngle((baseAxis + offsetAngle) - actorAngle)) <= Math.toRadians(15.0)) {
            // actorAngle is target->actor (opposite of fwd), so +dTheta moves along -right; subtract to step toward clearSide.
            // Only apply once near the assigned crescent slot so in-transit archers crossing paths never lock into a pinwheel chase.
            offsetAngle -= laneBlockedSide * Math.toRadians(11.0);
        }

        double sectorAngle = wrapAngle(baseAxis + offsetAngle + angVar);
        if (stallTicks >= 6) {
            sectorAngle = wrapAngle(sectorAngle + wrapAngle(actorAngle - sectorAngle) * 0.65);
        }

        outGoal[0] = targetX + Math.sin(sectorAngle) * standoff;
        outGoal[1] = targetZ + Math.cos(sectorAngle) * standoff;
        outGoal[2] = retreatTrigger;
        outGoal[3] = retreatExit;
        outGoal[4] = maxFire;
    }

    /**
     * Computes a non-overlapping tactical rally slot around {@code (rallyX, rallyZ)} facing {@code faceYaw}.
     * Shield-bearers anchor the forward arc, melee units fill the inner concentric rings, and ranged units
     * hold the rear support crescent so gathered squads assemble cleanly without stacking or jittering.
     *
     * @param rank     unit index within the rally batch (0-based, shields sorted first, ranged last)
     * @param total    total dispatched units in this rally batch
     * @param outXz    output array length &gt;= 2: {@code [slotX, slotZ]}
     */
    static void computeRallySlot(int rank, int total, boolean hasShield, boolean ranged,
                                 double rallyX, double rallyZ, double faceYaw, double[] outXz) {
        computeRallySlot(rank, total, hasShield, ranged, false, rallyX, rallyZ, faceYaw, outXz);
    }

    /** Mounted-aware rally slot solver: widens hexagonal rings for horses/mounts so cavalry never jam in 1.5m infantry slots. */
    static void computeRallySlot(int rank, int total, boolean hasShield, boolean ranged, boolean mounted,
                                 double rallyX, double rallyZ, double faceYaw, double[] outXz) {
        int r = Math.max(0, rank);
        int n = Math.max(1, total);
        double refYaw = Double.isFinite(faceYaw) ? faceYaw : 0.0;
        if (n == 1) {
            outXz[0] = rallyX;
            outXz[1] = rallyZ;
            return;
        }
        // Uniform concentric hexagonal rings (cap = 6, 12, 18, ...) guarantee >= 1.45m foot / >= 2.15m mounted spacing!
        int ring = 0;
        int idxInRing = r;
        int ringCap = 6;
        while (idxInRing >= ringCap) {
            idxInRing -= ringCap;
            ring++;
            ringCap = 6 * (ring + 1);
        }
        double baseRadius = (mounted ? 2.35 : 1.50) + ring * (mounted ? 2.15 : 1.45);
        boolean outermostRing = (r - idxInRing + ringCap) >= n;
        if (ranged && outermostRing) {
            baseRadius += mounted ? 0.45 : 0.35;
        }
        // Fan symmetrically from forward arc (0, +step, -step, +2*step, -2*step...) so shields anchor the front!
        double angleStep = (Math.PI * 2.0) / ringCap;
        double offset;
        if (idxInRing == 0) {
            offset = 0.0;
        } else {
            int tier = (idxInRing + 1) / 2;
            int side = (idxInRing & 1) == 1 ? 1 : -1;
            offset = side * tier * angleStep;
        }
        double angle = wrapAngle(refYaw + offset);
        outXz[0] = rallyX + Math.sin(angle) * baseRadius;
        outXz[1] = rallyZ + Math.cos(angle) * baseRadius;
    }

    /**
     * Gives outer-ring melee reserves active, grounded tactical roles so they never stand like idle statues
     * and never orbit endlessly:
     * <ul>
     *   <li>When friendly ranged units are engaged, the first two outer melee reserves peel off as
     *       {@link #ROLE_RANGED_GUARD} bodyguards (~2.6m ahead of the ranged centroid toward the threat).</li>
     *   <li>Remaining outer reserves hold their rock-steady containment anchor and perform staggered per-unit
     *       feint presses every 3.5–5.0s (stepping ~0.95m inward for ~0.8s with a taunt flourish, then settling back).</li>
     * </ul>
     *
     * @param outAction output array length &gt;= 5:
     *                  {@code [goalX, goalZ, effectiveRole, feintActive(0/1), feintCycleId]}
     */
    static void computeOuterReserveAction(long unitId, int outerIdx, long tick,
                                          double baseGoalX, double baseGoalZ,
                                          double targetX, double targetZ,
                                          boolean hasRangedAllies, double rangedCenterX, double rangedCenterZ,
                                          double[] outAction) {
        if (hasRangedAllies && outerIdx >= 0 && outerIdx < 2) {
            double toThreatX = targetX - rangedCenterX;
            double toThreatZ = targetZ - rangedCenterZ;
            double dist = Math.hypot(toThreatX, toThreatZ);
            if (dist > 3.5) {
                double fwdX = toThreatX / dist, fwdZ = toThreatZ / dist;
                double rightX = fwdZ, rightZ = -fwdX;
                double sideOffset = outerIdx == 0 ? -1.35 : 1.35;
                double screenDist = Math.min(2.65, dist * 0.35);
                outAction[0] = rangedCenterX + fwdX * screenDist + rightX * sideOffset;
                outAction[1] = rangedCenterZ + fwdZ * screenDist + rightZ * sideOffset;
                outAction[2] = ROLE_RANGED_GUARD;
                outAction[3] = 0.0;
                outAction[4] = 0.0;
                return;
            }
        }
        // Staggered feint press cycle (70..101 ticks / 3.5..5.0s per unit) so outer reserves look alert & threatening
        int period = 70 + (int) Math.floorMod(unitId * 17L + outerIdx * 13L, 32L);
        int phaseOffset = (int) Math.floorMod(unitId * 31L + outerIdx * 23L, period);
        long shifted = Math.max(0L, tick + phaseOffset);
        long cycleId = shifted / period;
        int phase = (int) (shifted % period);
        boolean feint = phase < 16;
        double gx = baseGoalX, gz = baseGoalZ;
        if (feint) {
            double toTx = targetX - baseGoalX, toTz = targetZ - baseGoalZ;
            double d = Math.hypot(toTx, toTz);
            if (d > 2.35) {
                double press = Math.min(0.95, d - 2.15);
                gx = baseGoalX + (toTx / d) * press;
                gz = baseGoalZ + (toTz / d) * press;
            }
        }
        outAction[0] = gx;
        outAction[1] = gz;
        outAction[2] = ROLE_OUTER_RING;
        outAction[3] = feint ? 1.0 : 0.0;
        outAction[4] = cycleId;
    }

    /**
     * Evaluates whether a mounted cavalryman has a clean charge corridor into {@code (targetX, targetZ)}
     * or if friendly infantry are swarming the target so tightly that cavalry should hold outer standby
     * and scout for an open flank.
     *
     * @param outEval output length &gt;= 4: {@code [laneClear(0/1), hasOpenFlank(0/1), bestApproachAngle, crowdedCount]}
     */
    static void evaluateCavalryLane(CrowdSpacing.Body self, List<CrowdSpacing.Body> neighbors,
                                    double actorX, double actorZ, double targetX, double targetZ,
                                    int targetFootMeleeCount, double[] outEval) {
        double dx = targetX - actorX, dz = targetZ - actorZ;
        double dist = Math.hypot(dx, dz);
        double curApproachAngle = Math.atan2(actorX - targetX, actorZ - targetZ);
        double fwdX = dist > 1e-4 ? dx / dist : 0.0;
        double fwdZ = dist > 1e-4 ? dz / dist : 1.0;
        double rightX = fwdZ, rightZ = -fwdX;

        int crowdedAroundTarget = Math.max(0, targetFootMeleeCount);
        int corridorBlockers = 0;
        int sectorMask = 0; // 8 radial 45-degree sectors around target occupied by friendly foot infantry
        if (neighbors != null && !neighbors.isEmpty()) {
            int localCrowd = 0;
            for (int i = 0, n = neighbors.size(); i < n; i++) {
                CrowdSpacing.Body other = neighbors.get(i);
                if (other == null || other == self) continue;
                if (self != null && Math.abs(self.y - other.y) >= Math.max(self.height, other.height) * 1.1) continue;
                double tdx = other.x - targetX, tdz = other.z - targetZ;
                double tDist = Math.hypot(tdx, tdz);
                if (tDist <= 4.2) {
                    if (other.radius < 0.55) {
                        localCrowd++;
                        double ang = wrapAngle(Math.atan2(tdx, tdz));
                        int sec = ((int) Math.floor((ang + Math.PI) / (Math.PI * 0.25))) & 7;
                        sectorMask |= (1 << sec);
                    }
                }
                if (dist > 2.5) {
                    double ox = other.x - actorX, oz = other.z - actorZ;
                    double proj = ox * fwdX + oz * fwdZ;
                    if (proj > 0.8 && proj < dist - 0.6) {
                        double lat = Math.abs(ox * rightX + oz * rightZ);
                        if (lat < other.radius + 0.72) corridorBlockers++;
                    }
                }
            }
            crowdedAroundTarget = Math.max(crowdedAroundTarget, localCrowd);
        }

        // Find widest open flank sector (prefer one closest to rider's current angle)
        boolean hasOpenFlank = false;
        double bestApproachAngle = curApproachAngle;
        double bestAngleCost = Double.POSITIVE_INFINITY;
        if (crowdedAroundTarget < 6) {
            for (int sec = 0; sec < 8; sec++) {
                if ((sectorMask & (1 << sec)) != 0) continue;
                // Require at least one adjacent sector clear too when 3+ infantry surround target (clean exit corridor!)
                int prev = (sec + 7) & 7, next = (sec + 1) & 7;
                boolean wideGap = (sectorMask & (1 << prev)) == 0 || (sectorMask & (1 << next)) == 0;
                if (crowdedAroundTarget >= 3 && !wideGap) continue;
                double secCenter = wrapAngle(-Math.PI + (sec + 0.5) * (Math.PI * 0.25));
                double diff = Math.abs(wrapAngle(secCenter - curApproachAngle));
                if (diff < bestAngleCost) {
                    bestAngleCost = diff;
                    bestApproachAngle = secCenter;
                    hasOpenFlank = true;
                }
            }
        }
        // Densely packed surround (5+ infantry around target) or blocked charge lane -> wait outside for an opening!
        boolean laneClear = corridorBlockers == 0 && crowdedAroundTarget < 4;
        if (!laneClear && corridorBlockers == 0 && hasOpenFlank && crowdedAroundTarget < 5
                && Math.abs(wrapAngle(curApproachAngle - bestApproachAngle)) <= 0.52) {
            laneClear = true;
        }
        outEval[0] = laneClear ? 1.0 : 0.0;
        outEval[1] = hasOpenFlank ? 1.0 : 0.0;
        outEval[2] = bestApproachAngle;
        outEval[3] = crowdedAroundTarget;
    }

    /** Backward-compatible 11-arg overload assuming an open charge lane. */
    static void stepCavalryCharge(long unitId, int curState, double curHeading, double curSpeed,
                                  boolean stateExpired, double actorX, double actorZ,
                                  double targetX, double targetZ, double dt, double[] outState) {
        stepCavalryCharge(unitId, curState, curHeading, curSpeed, stateExpired,
                actorX, actorZ, targetX, targetZ, dt, true, true,
                Math.atan2(actorX - targetX, actorZ - targetZ), outState);
    }

    /**
     * Steps a mounted melee cavalry unit through the realistic
     * Outer Standby ({@link #CAV_STANDBY}) -&gt; Trot/Align ({@link #CAV_APPROACH}) -&gt;
     * Gallop Charge ({@link #CAV_GALLOP}) -&gt; Rapid Withdrawal ({@link #CAV_OVERSHOOT}) cycle.
     *
     * <p>When friendly infantry crowd the target and no clean charge corridor exists, cavalry holds an outer
     * staging perimeter (10.5–14m) scouting for an open flank instead of getting wedged inside the melee blob;
     * after striking or overshooting, cavalry immediately bursts back out to 11m+ open ground before the next pass.
     *
     * @param outState output array length &gt;= 6:
     *                 {@code [nextState, nextHeading, nextSpeed, chargeImpactReady(0/1), dustIntensity(0..1), damageMult]}
     */
    static void stepCavalryCharge(long unitId, int curState, double curHeading, double curSpeed,
                                  boolean stateExpired, double actorX, double actorZ,
                                  double targetX, double targetZ, double dt,
                                  boolean laneClear, boolean hasOpenFlank, double openApproachAngle,
                                  double[] outState) {
        double safeDt = Compat1201.clamp(dt, 0.02, 0.25);
        double dx = targetX - actorX, dz = targetZ - actorZ;
        double dist = Math.hypot(dx, dz);
        double toTarget = dist > 1e-4 ? Math.atan2(dx, dz) : curHeading;
        double awayFromTarget = wrapAngle(toTarget + Math.PI);
        double curApproachAngle = Math.atan2(actorX - targetX, actorZ - targetZ);
        double heading = Double.isFinite(curHeading) ? curHeading : toTarget;
        double speed = Double.isFinite(curSpeed) ? Math.max(0.0, curSpeed) : 3.6;
        double angDiff = wrapAngle(toTarget - heading);

        double topGallop = 6.95 + unitVariance(unitId, 131) * 0.55; // 6.40..7.50 m/s
        double standbyRadius = 11.8 + unitVariance(unitId, 149) * 1.6; // 10.2..13.4m outer watch
        int nextState = curState;
        double nextHeading = heading;
        double nextSpeed = speed;
        double impactReady = 0.0;
        double dust = 0.0;
        double dmgMult = 1.0;

        if (curState == CAV_GALLOP) {
            // Stiff gallop steering: rider commits to charge line and cannot whip-turn!
            double maxTurn = CAV_GALLOP_MAX_TURN_RAD_PER_SEC * safeDt;
            nextHeading = wrapAngle(heading + Compat1201.clamp(angDiff, -maxTurn, maxTurn));
            nextSpeed = Math.min(topGallop, Math.max(3.8, speed) + 3.4 * safeDt);
            double newDiff = Math.abs(wrapAngle(toTarget - nextHeading));
            dust = nextSpeed >= 4.8 ? 0.85 : 0.35;

            // Check heavy charge strike window BEFORE lateral dodge abort so angled strikes (0.56..0.63 rad) land cleanly!
            if (!stateExpired && nextSpeed >= CAV_CHARGE_STRIKE_MIN_SPEED && dist <= 3.55 && newDiff <= 0.63) {
                impactReady = 1.0;
                dmgMult = 2.15 + Compat1201.clamp((nextSpeed - CAV_CHARGE_STRIKE_MIN_SPEED) / 2.5, 0.0, 1.0) * 0.55;
            } else if ((dist < 5.5 && newDiff > CAV_DODGE_ANGLE_RAD) || stateExpired) {
                // Target dodged laterally inside close range OR charge timed out -> immediate withdrawal overshoot!
                nextState = CAV_OVERSHOOT;
                nextHeading = heading;
                dust = 1.0;
            }
        } else if (curState == CAV_OVERSHOOT) {
            // Rapid post-charge withdrawal to 11m+ open ground; don't wheel back inward before 9.2m so chasing targets never trap rider!
            double exitHeading = heading;
            if (dist < 9.2) {
                double outBlend = wrapAngle(awayFromTarget - heading);
                exitHeading = wrapAngle(heading + Compat1201.clamp(outBlend, -1.25 * safeDt, 1.25 * safeDt));
                nextSpeed = dist < 6.5 ? Math.max(4.8, speed - 1.5 * safeDt) : Math.max(4.1, speed - 2.0 * safeDt);
            } else {
                nextSpeed = Math.max(3.6, speed - 2.4 * safeDt);
                if (speed < 4.9) {
                    double wheelTurn = 0.95 * safeDt;
                    exitHeading = wrapAngle(heading + Compat1201.clamp(angDiff, -wheelTurn, wheelTurn));
                }
            }
            nextHeading = exitHeading;
            dust = speed > 4.6 ? 0.95 : 0.25;
            if ((stateExpired && dist >= 6.0) || dist >= 11.2) {
                nextState = (laneClear || hasOpenFlank) ? CAV_APPROACH : CAV_STANDBY;
            }
        } else if (curState == CAV_STANDBY) {
            // Outer-perimeter lancer watch: stay cleanly at 10.2..13.4m, skirt tangentially around the melee blob, pounce on openings!
            if (dist < 8.0) {
                double peelDiff = wrapAngle(awayFromTarget - heading);
                nextHeading = wrapAngle(heading + Compat1201.clamp(peelDiff, -2.6 * safeDt, 2.6 * safeDt));
                nextSpeed = Math.min(5.2, Math.max(4.0, speed + 2.0 * safeDt));
                dust = 0.35;
            } else {
                double slotOffset = unitVariance(unitId, 163) * 0.55;
                double desiredAngle = Double.isFinite(openApproachAngle)
                        ? wrapAngle(openApproachAngle + slotOffset)
                        : wrapAngle(curApproachAngle + slotOffset);
                double arcDelta = wrapAngle(desiredAngle - curApproachAngle);
                // When target flank is across the melee blob (>1.2 rad), step tangentially around the perimeter instead of cutting through!
                double stepAngle = Math.abs(arcDelta) > 1.2
                        ? wrapAngle(curApproachAngle + Math.copySign(0.80, arcDelta))
                        : desiredAngle;
                double gx = targetX + Math.sin(stepAngle) * standbyRadius;
                double gz = targetZ + Math.cos(stepAngle) * standbyRadius;
                double toGx = gx - actorX, toGz = gz - actorZ;
                double toGDist = Math.hypot(toGx, toGz);
                if (toGDist > 2.2) {
                    double moveH = Math.atan2(toGx, toGz);
                    nextHeading = wrapAngle(heading + Compat1201.clamp(wrapAngle(moveH - heading), -2.0 * safeDt, 2.0 * safeDt));
                    nextSpeed = Compat1201.clamp(2.4 + toGDist * 0.25, 2.6, 4.0);
                } else {
                    nextHeading = wrapAngle(heading + Compat1201.clamp(angDiff, -2.0 * safeDt, 2.0 * safeDt));
                    nextSpeed = 0.0;
                }
                // Transition to approach ONLY when a real charge corridor opens or rider needs to swing to an open flank
                if (laneClear || (hasOpenFlank && Math.abs(wrapAngle(curApproachAngle - openApproachAngle)) > 0.55)) {
                    nextState = CAV_APPROACH;
                    nextSpeed = Math.max(3.6, nextSpeed);
                }
            }
        } else {
            // CAV_APPROACH: verify clear corridor before charging; peel out if too close or crowded
            if (!laneClear && !hasOpenFlank) {
                nextState = CAV_STANDBY;
                double peelDiff = wrapAngle(awayFromTarget - heading);
                nextHeading = wrapAngle(heading + Compat1201.clamp(peelDiff, -2.4 * safeDt, 2.4 * safeDt));
                nextSpeed = dist < 9.5 ? 4.8 : 3.2;
            } else if (dist < 5.6) {
                double peelSign = (unitId & 1L) == 0L ? 1.0 : -1.0;
                double peelHeading = wrapAngle(awayFromTarget + peelSign * 0.52);
                double peelDiff = wrapAngle(peelHeading - heading);
                nextHeading = wrapAngle(heading + Compat1201.clamp(peelDiff, -2.5 * safeDt, 2.5 * safeDt));
                nextSpeed = Math.min(5.2, Math.max(4.0, speed + 2.0 * safeDt));
                dust = 0.30;
            } else if (!laneClear && hasOpenFlank && Double.isFinite(openApproachAngle)) {
                // Swing tangentially at ~10.5m around to the open flank sector; settle into CAV_STANDBY if already there and still blocked!
                double arcDelta = wrapAngle(openApproachAngle - curApproachAngle);
                double stepAngle = Math.abs(arcDelta) > 1.2
                        ? wrapAngle(curApproachAngle + Math.copySign(0.80, arcDelta))
                        : openApproachAngle;
                double stageR = Math.max(9.8, Math.min(dist, 12.0));
                double stageX = targetX + Math.sin(stepAngle) * stageR;
                double stageZ = targetZ + Math.cos(stepAngle) * stageR;
                double stageDist = Math.hypot(stageX - actorX, stageZ - actorZ);
                if (Math.abs(arcDelta) <= 0.55 && stageDist < 1.8) {
                    nextState = CAV_STANDBY;
                    nextHeading = wrapAngle(heading + Compat1201.clamp(angDiff, -2.0 * safeDt, 2.0 * safeDt));
                    nextSpeed = 0.0;
                } else {
                    double stageH = Math.atan2(stageX - actorX, stageZ - actorZ);
                    nextHeading = wrapAngle(heading + Compat1201.clamp(wrapAngle(stageH - heading), -2.2 * safeDt, 2.2 * safeDt));
                    nextSpeed = Math.min(4.6, Math.max(3.4, speed + 1.6 * safeDt));
                }
            } else {
                double trotTurn = 2.25 * safeDt;
                nextHeading = wrapAngle(heading + Compat1201.clamp(angDiff, -trotTurn, trotTurn));
                nextSpeed = Math.min(4.4, Math.max(3.4, speed + 1.6 * safeDt));
                double alignedDiff = Math.abs(wrapAngle(toTarget - nextHeading));
                if (dist >= 5.2 && dist <= 28.0 && alignedDiff <= 0.42 && laneClear) {
                    nextState = CAV_GALLOP;
                    dust = 0.45;
                }
            }
        }

        outState[0] = nextState;
        outState[1] = nextHeading;
        outState[2] = nextSpeed;
        outState[3] = impactReady;
        outState[4] = dust;
        outState[5] = dmgMult;
    }

    /**
     * Evaluates proactive battlefield avoidance for non-formation unarmed civilians.
     *
     * @return {@code 2} when inside inner danger zone (&lt; 14m, urgent outward evacuation),
     *         {@code 1} when in outer caution buffer (14–22m, smooth tangential steer-around),
     *         {@code 0} when safely clear of active fighting.
     */
    static int battlefieldAvoidance(long unitId, double ax, double ay, double az,
                                    double[] hsX, double[] hsY, double[] hsZ, int hsCount,
                                    double travelHeading, double[] outDirXZ) {
        outDirXZ[0] = 0.0;
        outDirXZ[1] = 0.0;
        if (hsCount <= 0) return 0;

        double nearestDist = Double.MAX_VALUE;
        int nearestIdx = -1;
        double sumOutX = 0.0, sumOutZ = 0.0;
        for (int i = 0; i < hsCount; i++) {
            if (Math.abs(ay - hsY[i]) > 7.5) continue;
            double dx = ax - hsX[i], dz = az - hsZ[i];
            double dSq = dx * dx + dz * dz;
            if (dSq >= 22.0 * 22.0) continue;
            double d = Math.sqrt(dSq);
            if (d < nearestDist) {
                nearestDist = d;
                nearestIdx = i;
            }
            if (d < 16.5) {
                double inv = d > 1e-4 ? (1.0 / Math.max(1.5, d)) : 1.0;
                double ux = d > 1e-4 ? dx / d : Math.sin(unitId * 2.399963);
                double uz = d > 1e-4 ? dz / d : Math.cos(unitId * 2.399963);
                sumOutX += ux * inv;
                sumOutZ += uz * inv;
            }
        }
        if (nearestIdx < 0) return 0;

        if (nearestDist < 14.0) {
            double len = Math.hypot(sumOutX, sumOutZ);
            if (len < 1e-4) {
                double fallback = (unitId & 1023L) * (Math.PI * 2.0 / 1024.0);
                outDirXZ[0] = Math.sin(fallback);
                outDirXZ[1] = Math.cos(fallback);
            } else {
                outDirXZ[0] = sumOutX / len;
                outDirXZ[1] = sumOutZ / len;
            }
            return 2;
        }

        // 14m..22m buffer: detour tangentially around active skirmish so bystanders don't walk through gunfire
        double outX = (ax - hsX[nearestIdx]) / Math.max(1e-4, nearestDist);
        double outZ = (az - hsZ[nearestIdx]) / Math.max(1e-4, nearestDist);
        double fwdX = Double.isFinite(travelHeading) ? Math.sin(travelHeading) : outX;
        double fwdZ = Double.isFinite(travelHeading) ? Math.cos(travelHeading) : outZ;
        // If already heading decisively away from the skirmish beyond 16.5m, let them continue freely
        if (nearestDist > 16.5 && (fwdX * outX + fwdZ * outZ) > 0.35) return 0;

        // Tangent perpendiculars: (+outZ, -outX) and (-outZ, +outX); pick the side aligned with current travel
        double t1x = outZ, t1z = -outX;
        double dot1 = fwdX * t1x + fwdZ * t1z;
        double side = Math.abs(dot1) > 0.08 ? (dot1 >= 0 ? 1.0 : -1.0) : ((unitId & 1L) == 0L ? 1.0 : -1.0);
        double bx = outX * 0.42 + (t1x * side) * 0.72;
        double bz = outZ * 0.42 + (t1z * side) * 0.72;
        double blen = Math.hypot(bx, bz);
        outDirXZ[0] = blen > 1e-4 ? bx / blen : outX;
        outDirXZ[1] = blen > 1e-4 ? bz / blen : outZ;
        return 1;
    }
}
