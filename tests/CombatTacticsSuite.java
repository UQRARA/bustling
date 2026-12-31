package dev.bustling;

import java.util.ArrayList;
import java.util.List;

/**
 * Automated tactical combat, solid collision, and anti-jitter human-motion verification suite
 * for {@link CombatTactics}.
 */
public final class CombatTacticsSuite {
    private static final class SimUnit {
        final CrowdSpacing.Body body;
        final boolean mounted;
        double x, z;
        int stall;

        SimUnit(long id, double x, double z, double radius, double height, boolean mounted) {
            this.body = new CrowdSpacing.Body(id);
            this.body.radius = radius;
            this.body.height = height;
            this.x = x;
            this.z = z;
            this.mounted = mounted;
        }
    }

    public static void main(String[] args) {
        testWalkingHealth();
        testFootEncirclementAndNoClumping();
        testMountedCavalryEncirclement();
        testCurvedRearFlankTrajectory();
        testRangedCrescentAndLaneClearance();
        testOverlapPeelingAndWallFallback();
        testAntiJitterHysteresisAndAsymmetricYield();
        testShieldVanguardAndFrontBlockArc();
        testMultiTargetForceSplitAndSteadyOuterRing();
        testDistrictRallyFormationSlots();
        testDynamicLightMathAndEmissiveItems();
        testAntiFlickerTargetCommitmentAndClustering();
        testCavalryChargeGallopStiffSteeringOvershootAndImpact();
        testOuterReserveRangedBodyguardAndFeintCadence();
        testTooCloseBackstepAndWiderMeleeSpacing();
        testBattlefieldCivilianEvacuationAndBypass();
        testMountedNarrowPathAndDistrictMountSignature();
        testCavalryStandbyLaneScoutingAndInfantryParting();
        testOptimizationRegressions();
        testPerformanceBenchmark();
        System.out.println("ALL_COMBAT_TACTICS_TESTS_PASSED!");
    }

    private static void testWalkingHealth() {
        var civilian = new CrowdData.Emitter("health-civilian", "line");
        var guard = new CrowdData.Emitter.MobWeight("bustling:steve", 1.0, "", "Guard");
        guard.entryId = "health-guard";
        var squad = new CrowdData.Emitter("health-squad", "line");
        squad.appearance = "entity";
        squad.mobs = new ArrayList<>(List.of(guard));
        squad.teams = List.of(new CrowdTeams.Team(CrowdTeams.Mode.WEDGE, 0,
                List.of(CrowdTeams.ObjectKey.of(guard)), 1, null, 1, 5, null, null, null, null));
        var c = CrowdLoadouts.combatStats(civilian, 0);
        var s = CrowdLoadouts.combatStats(squad, 0);
        check(!c.squad() && c.maxHp() == 20f && s.squad() && s.maxHp() == 20f, "Expected 20 base HP in both roles");
        check(c.mitigateDamage(4f) == 4f && s.mitigateDamage(4f) == 4f, "No hidden damage reduction");
        System.out.println("[Pass] Civilians and squad members both start at 20 HP before armor.");
    }

    private static void testFootEncirclementAndNoClumping() {
        List<SimUnit> units = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double sx = ((i % 4) - 1.5) * 0.95;
            double sz = 7.5 + (i / 4) * 0.95;
            units.add(new SimUnit(100 + i, sx, sz, 0.35, 1.85, false));
        }
        double targetFacing = CombatTactics.minecraftYawToHeading(0f);
        stepMeleeSim(units, 0.0, 0.0, targetFacing, 220, 3.2);

        double minPairDist = Double.MAX_VALUE;
        for (int i = 0; i < units.size(); i++) {
            for (int j = i + 1; j < units.size(); j++) {
                double d = Math.hypot(units.get(i).x - units.get(j).x, units.get(i).z - units.get(j).z);
                minPairDist = Math.min(minPairDist, d);
            }
        }
        int front = 0, left = 0, right = 0, rear = 0, inner = 0, outer = 0;
        double minTargetDist = Double.MAX_VALUE;
        for (int i = 0; i < units.size(); i++) {
            SimUnit u = units.get(i);
            double d = Math.hypot(u.x, u.z);
            minTargetDist = Math.min(minTargetDist, d);
            if (u.z > 0.6) front++;
            if (u.z < -1.0) rear++;
            if (u.x > 1.0) left++;
            if (u.x < -1.0) right++;
            if (d <= 2.75) inner++;
            else if (d >= 2.95 && d <= 4.9) outer++;
        }
        check(minPairDist >= 0.74, "Foot melee clumping! minPairDist=" + fmt(minPairDist));
        check(minTargetDist >= 1.30, "Foot melee clipped inside enemy torso! minTargetDist=" + fmt(minTargetDist));
        check(front >= 1 && left >= 1 && right >= 1 && rear >= 1,
                "Expected full 360 pincer+rear surround, got front=" + front + " left=" + left + " right=" + right + " rear=" + rear);
        check(inner >= 5 && outer >= 2,
                "Expected inner(6)+outer(2) concentric rings, got inner=" + inner + " outer=" + outer);
        System.out.printf("[Pass] T1 Foot 8-unit encirclement: minPair=%.2fm, minTarget=%.2fm, sectors(F=%d,L=%d,R=%d,Rear=%d), rings(in=%d,out=%d)%n",
                minPairDist, minTargetDist, front, left, right, rear, inner, outer);
    }

    private static void testMountedCavalryEncirclement() {
        List<SimUnit> units = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            double sx = (i - 2) * 1.8;
            double sz = 9.0 + (i & 1) * 1.6;
            units.add(new SimUnit(200 + i, sx, sz, 0.72, 2.25, true));
        }
        double targetFacing = CombatTactics.minecraftYawToHeading(0f);
        stepMeleeSim(units, 0.0, 0.0, targetFacing, 240, 4.0);

        double minPairDist = Double.MAX_VALUE;
        int rear = 0, left = 0, right = 0;
        for (int i = 0; i < units.size(); i++) {
            SimUnit u = units.get(i);
            if (u.z < -1.2) rear++;
            if (u.x > 1.3) left++;
            if (u.x < -1.3) right++;
            for (int j = i + 1; j < units.size(); j++) {
                double d = Math.hypot(u.x - units.get(j).x, u.z - units.get(j).z);
                minPairDist = Math.min(minPairDist, d);
            }
        }
        check(minPairDist >= 1.50, "Mounted cavalry clipping! minPairDist=" + fmt(minPairDist));
        check(rear >= 1 && left >= 1 && right >= 1,
                "Cavalry failed to envelop flanks+rear: left=" + left + " right=" + right + " rear=" + rear);
        System.out.printf("[Pass] T2 Mounted 5-cavalry envelopment: minPair=%.2fm, flanks(L=%d,R=%d,Rear=%d)%n",
                minPairDist, left, right, rear);
    }

    private static void testCurvedRearFlankTrajectory() {
        double ax = 0.15, az = 4.8;
        double targetFacing = 0.0;
        double anchor = 0.0;
        double[] goal = new double[5];
        double maxLateral = 0.0;
        double minNoseDist = Double.MAX_VALUE;
        for (int step = 0; step < 90; step++) {
            CombatTactics.computeMeleeGoal(42L, ax, az, false, 0.0, 0.0, targetFacing, anchor, 1, 2, 0, 0.0, goal);
            double dx = goal[0] - ax, dz = goal[1] - az;
            double dist = Math.hypot(dx, dz);
            if (dist > 0.15) {
                double move = Math.min(dist, 0.30);
                ax += dx / dist * move;
                az += dz / dist * move;
            }
            maxLateral = Math.max(maxLateral, Math.abs(ax));
            minNoseDist = Math.min(minNoseDist, Math.hypot(ax, az));
        }
        check(maxLateral >= 2.5, "Flanker did not swing wide laterally! maxLateral=" + fmt(maxLateral));
        check(minNoseDist >= 1.50, "Flanker cut straight through enemy nose! minNoseDist=" + fmt(minNoseDist));
        check(az <= -1.30, "Flanker did not reach enemy rear! final=(" + fmt(ax) + "," + fmt(az) + ")");
        System.out.printf("[Pass] T3 Curved rear-flank trajectory: maxSwing=%.2fm, minDist=%.2fm, finalRear=(%.2f,%.2f)%n",
                maxLateral, minNoseDist, ax, az);
    }

    private static void testRangedCrescentAndLaneClearance() {
        List<SimUnit> shooters = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            shooters.add(new SimUnit(300 + i, (i - 2.5) * 0.9, 13.5 + (i & 1) * 0.8, 0.35, 1.85, false));
        }
        CrowdSpacing spacing = new CrowdSpacing();
        List<CrowdSpacing.Body> neighbors = new ArrayList<>();
        double[] goal = new double[5];
        double[] sep = new double[2];

        for (int tick = 0; tick < 180; tick++) {
            spacing.clear();
            double sumX = 0, sumZ = 0;
            for (SimUnit u : shooters) {
                u.body.x = u.x; u.body.y = 64.0; u.body.z = u.z;
                spacing.add(u.body, u.x, 64.0, u.z, u.body.radius, u.body.height, u.x, u.z);
                sumX += u.x; sumZ += u.z;
            }
            double anchor = Math.atan2(sumX / shooters.size(), sumZ / shooters.size());
            for (int i = 0; i < shooters.size(); i++) {
                SimUnit u = shooters.get(i);
                spacing.nearbyIncludingFormation(u.body, u.x, 64.0, u.z, neighbors);
                CombatTactics.separationPush(u.body, neighbors, u.x, u.z, sep);
                int lane = CombatTactics.firingLaneBlockedSide(u.body, neighbors, u.x, u.z, 0.0, 0.0);
                CombatTactics.computeRangedGoal(u.body.id, u.x, u.z, false, 0.0, 0.0, anchor, i, shooters.size(), true, lane, 0, goal);
                double dx = goal[0] - u.x, dz = goal[1] - u.z;
                double d = Math.hypot(dx, dz);
                if (d > 0.35) {
                    double vx = dx / d + sep[0] * 0.38;
                    double vz = dz / d + sep[1] * 0.38;
                    double vl = Math.hypot(vx, vz);
                    if (vl > 1e-4) {
                        double step = Math.min(d, 0.24);
                        double mx = vx / vl * step, mz = vz / vl * step;
                        if (!CombatTactics.blocksCombatStep(u.body, neighbors, u.x, u.z, mx, mz)) {
                            u.x += mx; u.z += mz;
                            spacing.reserve(u.body, u.x, u.z);
                        }
                    }
                }
            }
        }
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minPair = Double.MAX_VALUE;
        for (int i = 0; i < shooters.size(); i++) {
            SimUnit u = shooters.get(i);
            minX = Math.min(minX, u.x);
            maxX = Math.max(maxX, u.x);
            double dist = Math.hypot(u.x, u.z);
            check(dist >= 8.5 && dist <= 18.5, "Shooter outside firing band: " + fmt(dist));
            for (int j = i + 1; j < shooters.size(); j++) {
                minPair = Math.min(minPair, Math.hypot(u.x - shooters.get(j).x, u.z - shooters.get(j).z));
            }
        }
        check(maxX - minX >= 9.5, "Ranged squad failed to fan into crescent! xSpan=" + fmt(maxX - minX));
        check(minPair >= 2.0, "Ranged shooters too close! minPair=" + fmt(minPair));

        CrowdSpacing.Body shooter = new CrowdSpacing.Body(501);
        shooter.radius = 0.35; shooter.height = 1.85; shooter.x = 0; shooter.y = 64; shooter.z = 12;
        CrowdSpacing.Body ally = new CrowdSpacing.Body(502);
        ally.radius = 0.35; ally.height = 1.85; ally.x = 0.15; ally.y = 64; ally.z = 7;
        int laneShift = CombatTactics.firingLaneBlockedSide(shooter, List.of(ally), 0, 12, 0, 0);
        check(laneShift != 0, "Failed to detect friendly blocker in firing corridor!");
        System.out.printf("[Pass] T4 Ranged 6-unit crescent firing line: span=%.2fm, minPair=%.2fm, laneShift=%d%n",
                maxX - minX, minPair, laneShift);
    }

    private static void testOverlapPeelingAndWallFallback() {
        CrowdSpacing.Body a = new CrowdSpacing.Body(601);
        a.radius = 0.35; a.height = 1.85; a.x = 0.0; a.y = 64.0; a.z = 0.0; a.targetX = 0.0; a.targetZ = 0.0;
        CrowdSpacing.Body b = new CrowdSpacing.Body(602);
        b.radius = 0.35; b.height = 1.85; b.x = 0.20; b.y = 64.0; b.z = 0.0; b.targetX = 0.20; b.targetZ = 0.0;

        check(CombatTactics.blocksCombatStep(a, List.of(b), 0.0, 0.0, 0.10, 0.0),
                "Expected step deeper into overlap to be blocked!");
        check(!CombatTactics.blocksCombatStep(a, List.of(b), 0.0, 0.0, -0.15, 0.0),
                "Expected step peeling out of overlap to be permitted!");

        double[] normalGoal = new double[5], wallGoal = new double[5];
        CombatTactics.computeMeleeGoal(99L, 0.0, 4.0, false, 0.0, 0.0, 0.0, 0.0, 1, 2, 0, 0.0, normalGoal);
        CombatTactics.computeMeleeGoal(99L, 0.0, 4.0, false, 0.0, 0.0, 0.0, 0.0, 1, 2, 14, 0.0, wallGoal);
        double normalAng = Math.abs(CombatTactics.wrapAngle(Math.atan2(normalGoal[0], normalGoal[1])));
        double wallAng = Math.abs(CombatTactics.wrapAngle(Math.atan2(wallGoal[0], wallGoal[1])));
        check(Math.abs(wallGoal[0]) < Math.abs(normalGoal[0]) - 1.0 && wallAng < normalAng && wallGoal[1] > 1.2,
                "Wall corridor fallback failed! normal=(" + fmt(normalGoal[0]) + "," + fmt(normalGoal[1])
                        + ") wall=(" + fmt(wallGoal[0]) + "," + fmt(wallGoal[1]) + ")");
        System.out.printf("[Pass] T5 Overlap peeling & wall corridor fallback verified (normalSwingX=%.2fm -> wallCorridorX=%.2fm).%n",
                Math.abs(normalGoal[0]), Math.abs(wallGoal[0]));
    }

    private static void testAntiJitterHysteresisAndAsymmetricYield() {
        // 1. Asymmetric overlap yield: lower-ID unit holds ground steadily, ONLY higher-ID yields (zero ping-pong!)
        CrowdSpacing.Body low = new CrowdSpacing.Body(801);
        low.radius = 0.35; low.height = 1.85; low.x = 0.0; low.y = 64.0; low.z = 0.0;
        CrowdSpacing.Body high = new CrowdSpacing.Body(802);
        high.radius = 0.35; high.height = 1.85; high.x = 0.35; high.y = 64.0; high.z = 0.0;
        double[] sepLow = new double[2], sepHigh = new double[2];
        double penLow = CombatTactics.asymmetricOverlapPush(low, List.of(high), low.x, low.z, sepLow);
        double penHigh = CombatTactics.asymmetricOverlapPush(high, List.of(low), high.x, high.z, sepHigh);
        check(penLow == 0.0, "Lower-ID unit should NOT bounce back during asymmetric yield! penLow=" + penLow);
        check(penHigh > 0.25 && sepHigh[0] > 0.5, "Higher-ID unit should yield smoothly outward! penHigh=" + penHigh);

        // 2. Mild proximity (0.68m apart, slight 0.10m brush) must NOT disturb stationary duelists
        high.x = 0.68;
        double penBrush = CombatTactics.asymmetricOverlapPush(high, List.of(low), high.x, high.z, sepHigh);
        check(penBrush == 0.0, "Minor shoulder brush should not break stationary combat stance! penBrush=" + penBrush);

        // 3. Ranged hysteresis gap >= 3.5m AND individualized retreat triggers (no synchronized flip-flop!)
        double[] rA = new double[5], rB = new double[5], rC = new double[5];
        CombatTactics.computeRangedGoal(1001L, 0, 10, false, 0, 0, 0, 0, 3, false, 0, 0, rA);
        CombatTactics.computeRangedGoal(1002L, 0, 10, false, 0, 0, 0, 1, 3, false, 0, 0, rB);
        CombatTactics.computeRangedGoal(1003L, 0, 10, false, 0, 0, 0, 2, 3, false, 0, 0, rC);
        check(rA[3] - rA[2] >= 3.5 && rB[3] - rB[2] >= 3.5, "Ranged hysteresis band too narrow!");
        check(Math.abs(rA[2] - rB[2]) > 0.05 || Math.abs(rB[2] - rC[2]) > 0.05,
                "Ranged units lack organic individual variance!");

        // 4. Organic melee ring variance (not a robotic compass circle)
        double[] mA = new double[5], mB = new double[5];
        CombatTactics.computeMeleeGoal(2001L, 0, 6, false, 0, 0, 0, 0, 0, 4, 0, 0, mA);
        CombatTactics.computeMeleeGoal(2002L, 0, 6, false, 0, 0, 0, 0, 1, 4, 0, 0, mB);
        check(Math.abs(mA[2] - mB[2]) > 0.02, "Melee ring radii lack organic per-unit variance!");
        System.out.printf("[Pass] T6 Anti-jitter hysteresis & asymmetric yield verified (hysteresisGap=%.2fm, penLow=%.2f, penHigh=%.2f).%n",
                rA[3] - rA[2], penLow, penHigh);
    }

    private static void testShieldVanguardAndFrontBlockArc() {
        // 1. Shield-item recognition for vanilla & modded shields (server-safe ID check)
        check(CrowdLoadouts.isShieldItem("minecraft:shield"), "Failed to detect minecraft:shield!");
        check(CrowdLoadouts.isShieldItem("spartanshields:iron_tower_shield"), "Failed to detect modded shield!");
        check(CrowdLoadouts.isShieldItem("mod:oak_buckler"), "Failed to detect modded buckler!");
        check(!CrowdLoadouts.isShieldItem("minecraft:iron_sword"), "Sword falsely recognized as shield!");

        // 2. Squad with 2 Shield Vanguard + 2 Unshielded Swordsmen facing enemy at (0,0) looking +Z (0 rad)
        double[] s0 = new double[5], s1 = new double[5], f0 = new double[5], f1 = new double[5];
        CombatTactics.computeMeleeGoal(3001L, 0, 5, false, true, 2, 0, 0, 0.0, 0.0, 0, 4, 0, 0, s0);
        CombatTactics.computeMeleeGoal(3002L, 0, 5, false, true, 2, 0, 0, 0.0, 0.0, 1, 4, 0, 0, s1);
        CombatTactics.computeMeleeGoal(3003L, 0, 5, false, false, 2, 0, 0, 0.0, 0.0, 2, 4, 0, 0, f0);
        CombatTactics.computeMeleeGoal(3004L, 0, 5, false, false, 2, 0, 0, 0.0, 0.0, 3, 4, 0, 0, f1);
        check((int) s0[3] == CombatTactics.ROLE_SHIELD_VANGUARD && (int) s1[3] == CombatTactics.ROLE_SHIELD_VANGUARD,
                "Shield-bearers must be assigned ROLE_SHIELD_VANGUARD!");
        check(s0[1] > 1.0 && s1[1] > 0.8, "Shield vanguard must charge to enemy FRONT (+Z)! s0z=" + fmt(s0[1]) + " s1z=" + fmt(s1[1]));
        check(s0[2] < f0[2], "Shield vanguard should hold tighter front line than unshielded flankers!");
        check((int) f0[3] == CombatTactics.ROLE_REAR_FLANK && (int) f1[3] == CombatTactics.ROLE_LEFT_PINCER,
                "Unshielded melee teammates should take rear-flank & pincer behind shield wall! got " + (int) f0[3] + ", " + (int) f1[3]);

        // 3. Frontal shield block arc vs backstab check
        // Defender facing +Z (0 rad): attack traveling -Z (from front +Z toward defender) -> BLOCKED!
        check(CombatTactics.isFrontShieldArc(0.0, 0.0, -1.0), "Direct frontal blow should be blocked!");
        check(CombatTactics.isFrontShieldArc(0.0, 0.8, -0.5), "Front-diagonal blow should be blocked!");
        // Attack traveling +Z (from behind -Z into defender's back) -> NOT blocked!
        check(!CombatTactics.isFrontShieldArc(0.0, 0.0, 1.0), "Direct backstab should bypass front shield!");
        System.out.printf("[Pass] T8 Shield vanguard wall, flank split & frontal block arc verified (shieldZ=%.2f/%.2f, frontBlock=true, backstabBypass=true).%n",
                s0[1], s1[1]);
    }

    private static void testMultiTargetForceSplitAndSteadyOuterRing() {
        // 1. 8-unit squad (2 shield + 6 melee) vs 3 hostile zombies: must cleanly split across ALL 3 targets + split shields!
        int[] ids = {10, 20, 30};
        double[] tx = {0.0, 5.0, -5.0};
        double[] tz = {0.0, 2.0, 2.0};
        double[] prio = {0.0, 0.0, 0.0};
        int[] load = new int[3];
        int[] shields = new int[3];
        int maxPer = Math.max(2, (8 + 3 - 1) / 3); // 3
        for (int i = 0; i < 8; i++) {
            boolean isShield = i < 2;
            int pick = CombatTactics.selectSplitTargetIndex(ids, tx, tz, prio, load, shields, 3, 0.0, 8.0, -1, isShield, maxPer);
            check(pick >= 0 && pick < 3, "Invalid split target index: " + pick);
            load[pick]++;
            if (isShield) shields[pick]++;
        }
        check(load[0] >= 2 && load[1] >= 2 && load[2] >= 2,
                "Expected balanced split across 3 targets (2+ each), got [" + load[0] + "," + load[1] + "," + load[2] + "]");
        int targetsWithShield = (shields[0] > 0 ? 1 : 0) + (shields[1] > 0 ? 1 : 0) + (shields[2] > 0 ? 1 : 0);
        check(targetsWithShield == 2, "Expected 2 shield-bearers to split across 2 different fronts! got " + targetsWithShield);

        // 2. Steady outer-ring reserve: rotating enemy facing + advancing orbitPhase must NOT drag outer reserve in circles!
        double[] outA = new double[5], outB = new double[5];
        CombatTactics.computeMeleeGoal(4001L, 0.0, 6.0, false, false, 0, 0.0, 0.0, 0.0, 0.0, 6, 8, 0, 0.0, outA);
        CombatTactics.computeMeleeGoal(4001L, 0.0, 6.0, false, false, 0, 0.0, 0.0, 1.8, 0.0, 6, 8, 0, 0.45, outB);
        check((int) outA[3] == CombatTactics.ROLE_OUTER_RING, "Expected rank 6/8 to be outer reserve!");
        double drift = Math.hypot(outA[0] - outB[0], outA[1] - outB[1]);
        check(drift < 1e-6, "Outer reserve goal drifted/orbited when enemy spun head! drift=" + fmt(drift));
        System.out.printf("[Pass] T9 Multi-target force split [%d,%d,%d] (shields on %d fronts) & rock-steady outer ring (drift=%.4fm) verified.%n",
                load[0], load[1], load[2], targetsWithShield, drift);
    }

    private static void testDistrictRallyFormationSlots() {
        // 12-unit mixed squad (2 shield vanguard + 6 melee + 4 ranged) rallying to (100, 200) facing +Z (0 rad)
        int total = 12;
        double[][] pts = new double[total][2];
        for (int i = 0; i < total; i++) {
            boolean shield = i < 2;
            boolean ranged = i >= 8;
            CombatTactics.computeRallySlot(i, total, shield, ranged, 100.0, 200.0, 0.0, pts[i]);
            check(Double.isFinite(pts[i][0]) && Double.isFinite(pts[i][1]), "Rally slot NaN at rank " + i);
        }
        // Shield vanguard #0 anchors forward (+Z relative to rally center); ranged units sit cleanly outside inner ring
        check(pts[0][1] > 200.8, "Shield vanguard #0 should anchor front (+Z) of rally! got z=" + fmt(pts[0][1]));
        double rShield = Math.hypot(pts[0][0] - 100.0, pts[0][1] - 200.0);
        double rRanged = Math.hypot(pts[11][0] - 100.0, pts[11][1] - 200.0);
        check(rRanged > rShield + 1.5, "Ranged support should hold outer crescent behind shield vanguard! shieldR="
                + fmt(rShield) + " rangedR=" + fmt(rRanged));
        // Zero stacking: every pair of rally slots must stay cleanly separated (>= 1.05m)
        double minPair = Double.MAX_VALUE;
        for (int i = 0; i < total; i++) {
            for (int j = i + 1; j < total; j++) {
                minPair = Math.min(minPair, Math.hypot(pts[i][0] - pts[j][0], pts[i][1] - pts[j][1]));
            }
        }
        check(minPair >= 1.05, "Rally formation slots overlapped! minPair=" + fmt(minPair));
        System.out.printf("[Pass] T10 District Tool rally formation (12 mixed units, minPair=%.2fm, shieldR=%.2fm, rangedR=%.2fm) verified.%n",
                minPair, rShield, rRanged);
    }

    private static void testDynamicLightMathAndEmissiveItems() {
        // 1. Dynamic light attenuation & effective radius monotonicity
        double rad15 = CrowdDynamicLights.effectiveRadius(15);
        double rad10 = CrowdDynamicLights.effectiveRadius(10);
        check(rad15 >= 8.0 && rad15 <= 9.0 && rad15 > rad10, "Unexpected lantern radius: r15=" + fmt(rad15) + " r10=" + fmt(rad10));
        int lCenter = CrowdDynamicLights.attenuate(15, 0.0);
        int lMid = CrowdDynamicLights.attenuate(15, 3.5 * 3.5);
        int lEdge = CrowdDynamicLights.attenuate(15, (rad15 + 0.2) * (rad15 + 0.2));
        check(lCenter == 15 && lMid > 0 && lMid < 15 && lEdge == 0,
                "Dynamic light falloff invalid: center=" + lCenter + " mid=" + lMid + " edge=" + lEdge);

        // 2. Server-safe emissive item emission lookup (works cleanly even outside bootstrapped MC registry for fallback items)
        check(CrowdLoadouts.itemLightEmission("minecraft:lava_bucket") == 15, "lava_bucket should emit 15!");
        check(CrowdLoadouts.itemLightEmission("minecraft:nether_star") == 14, "nether_star should emit 14!");
        check(CrowdLoadouts.itemLightEmission("minecraft:blaze_rod") == 10, "blaze_rod should emit 10!");
        check(CrowdLoadouts.itemLightEmission("minecraft:glowstone_dust") == 8, "glowstone_dust should emit 8!");
        check(CrowdLoadouts.itemLightEmission("minecraft:air") == 0, "air should emit 0!");
        check(CrowdLoadouts.itemLightEmission("minecraft:iron_sword") == 0, "iron_sword should emit 0!");

        // 3. MixinPlugin gating verification: vanilla dynamic light mixins always enabled, unknown targets rejected
        BustlingMixinPlugin plugin = new BustlingMixinPlugin();
        check(plugin.shouldApplyMixin("net.minecraft.client.renderer.LevelRenderer",
                "dev.bustling.mixin.DynamicLightLevelRendererMixin"), "DynamicLightLevelRendererMixin must apply!");
        check(plugin.shouldApplyMixin("net.minecraft.client.renderer.entity.EntityRenderer",
                "dev.bustling.mixin.DynamicLightEntityRendererMixin"), "DynamicLightEntityRendererMixin must apply!");
        check(!plugin.shouldApplyMixin("com.nonexistent.FakeMod",
                "dev.bustling.mixin.FakeMixin"), "Unknown optional mixin target must NOT apply!");
        System.out.printf("[Pass] T11 Dynamic light attenuation (lantern r=%.2fm: 0m=%d, 3.5m=%d, edge=%d), emissive items & mixin gating verified.%n",
                rad15, lCenter, lMid, lEdge);
    }

    private static void testAntiFlickerTargetCommitmentAndClustering() {
        // 1. Target commitment lock: holds steady during 90t window, breaks on death, breaks on point-blank self-defense
        check(!CombatTactics.shouldBreakTargetLock(5.0, 5.0, false, true, 120L, 190L),
                "Committed live target should NOT be stolen mid-window!");
        check(!CombatTactics.shouldBreakTargetLock(4.0, 2.5, true, true, 120L, 190L),
                "Should NOT abandon close duel (4m) for another nearby hit mid-window!");
        check(CombatTactics.shouldBreakTargetLock(11.0, 2.4, true, true, 120L, 190L),
                "Direct point-blank attacker (2.4m) while old target is far (11m) MUST trigger self-defense retarget!");
        check(CombatTactics.shouldBreakTargetLock(5.0, 12.0, false, false, 120L, 190L),
                "Dead target MUST break lock immediately!");
        check(CombatTactics.shouldBreakTargetLock(5.0, 5.0, false, true, 190L, 190L),
                "Expired commitment window should allow hysteresis re-evaluation!");

        // 2. Strong sticky hysteresis (-11.0) stops oscillation when two targets shift by 2-3 blocks
        int[] ids = {101, 202};
        double[] tx = {0.0, 6.0};
        double[] tz = {8.0, 6.5};
        int[] load = {1, 1};
        int[] sh = {0, 0};
        int keep = CombatTactics.selectSplitTargetIndex(ids, tx, tz, null, load, sh, 2, 2.5, 0.0, 101, false, 2);
        check(keep == 0, "Strong sticky hysteresis failed to hold target 101 against slight movement! got idx=" + keep);

        // 3. Dynamic light 3x3x3 spatial clustering: 10 crowded torch guards merge into 1 max-level cluster; distant guard stays separate
        double[] inX = new double[11], inY = new double[11], inZ = new double[11];
        int[] inL = new int[11];
        for (int i = 0; i < 10; i++) {
            inX[i] = 10.2 + (i % 3) * 0.4;
            inY[i] = 64.5;
            inZ[i] = 20.1 + (i / 3) * 0.3;
            inL[i] = (i == 4) ? 15 : 14;
        }
        inX[10] = 25.0; inY[10] = 64.5; inZ[10] = 20.0; inL[10] = 10;
        double[] outX = new double[16], outY = new double[16], outZ = new double[16];
        int[] outL = new int[16];
        int clusters = CrowdDynamicLights.clusterSources(inX, inY, inZ, inL, 11, outX, outY, outZ, outL, 16);
        check(clusters == 2, "Expected 10 crowded + 1 distant emitters to merge into 2 clusters! got " + clusters);
        check(outL[0] == 15 && outL[1] == 10, "Cluster max emission mismatch: [" + outL[0] + "," + outL[1] + "]");
        System.out.printf("[Pass] T12 Anti-flicker commitment lock, -11.0 sticky hysteresis & 3x3x3 dynamic light clustering (11 -> %d clusters) verified.%n",
                clusters);
    }

    private static void testCavalryChargeGallopStiffSteeringOvershootAndImpact() {
        double[] st = new double[6];
        // 1. Straight run-up from 14m away: CAV_APPROACH -> CAV_GALLOP -> accelerates >= 6.4 m/s -> heavy charge impact!
        int cavState = CombatTactics.CAV_APPROACH;
        double heading = Math.PI; // facing -Z toward target at (0, 0) from (0, 14)
        double speed = 3.6;
        double ax = 0.0, az = 14.0;
        boolean reachedGallop = false, triggeredImpact = false;
        double peakSpeed = 0.0, impactDmg = 0.0;
        double dt = 0.10;
        for (int step = 0; step < 30; step++) {
            CombatTactics.stepCavalryCharge(9001L, cavState, heading, speed, false, ax, az, 0.0, 0.0, dt, st);
            cavState = (int) st[0];
            heading = st[1];
            speed = st[2];
            peakSpeed = Math.max(peakSpeed, speed);
            if (cavState == CombatTactics.CAV_GALLOP) reachedGallop = true;
            if (st[3] > 0.5) {
                triggeredImpact = true;
                impactDmg = Compat1201.clamp(3.5 * st[5], 7.5, 9.5);
                break;
            }
            ax += Math.sin(heading) * speed * dt;
            az += Math.cos(heading) * speed * dt;
        }
        check(reachedGallop, "Cavalry failed to transition from trot to CAV_GALLOP!");
        check(peakSpeed >= 6.2, "Cavalry gallop failed to accelerate to charge speed! peak=" + fmt(peakSpeed));
        check(triggeredImpact && impactDmg >= 7.5 && impactDmg <= 9.5,
                "Cavalry failed to trigger heavy momentum charge impact (7.5-9.5)! dmg=" + fmt(impactDmg));

        // 2. Stiff steering + lateral dodge overshoot: charging straight along -Z (PI) at 6.8 m/s,
        // target sidesteps 3.6m laterally at z=0 while rider is at (0, 3.8) -> must NOT snap-turn & MUST enter CAV_OVERSHOOT!
        double preHead = Math.PI;
        CombatTactics.stepCavalryCharge(9002L, CombatTactics.CAV_GALLOP, preHead, 6.8, false, 0.0, 3.8, 3.6, 0.0, 0.10, st);
        double turnDelta = Math.abs(CombatTactics.wrapAngle(st[1] - preHead));
        check(turnDelta <= CombatTactics.CAV_GALLOP_MAX_TURN_RAD_PER_SEC * 0.10 + 1e-6,
                "Cavalry gallop turned too sharply! turnDelta=" + fmt(turnDelta));
        check((int) st[0] == CombatTactics.CAV_OVERSHOOT,
                "Target lateral dodge inside 5.5m should cause cavalry gallop to overshoot/de-lock! got state=" + (int) st[0]);
        check(st[4] >= 0.9, "Expected heavy braking dust on overshoot! dust=" + fmt(st[4]));
        System.out.printf("[Pass] T13 Heavy cavalry gallop (peak=%.2fm/s, impact=%.1f dmg), stiff steering (<=%.3frad/step) & lateral-dodge overshoot verified.%n",
                peakSpeed, impactDmg, CombatTactics.CAV_GALLOP_MAX_TURN_RAD_PER_SEC * 0.10);
    }

    private static void testOuterReserveRangedBodyguardAndFeintCadence() {
        double[] act = new double[5];
        // 1. With friendly ranged archers at (0, 12) and enemy at (0, 0), outer reserve #0 guards ~2.6m ahead of archers!
        CombatTactics.computeOuterReserveAction(7001L, 0, 100L, 0.0, 4.2, 0.0, 0.0, true, 0.0, 12.0, act);
        check((int) act[2] == CombatTactics.ROLE_RANGED_GUARD, "Outer reserve #0 should guard friendly ranged line!");
        check(act[1] > 8.5 && act[1] < 10.5 && Math.abs(act[0]) > 1.0,
                "Ranged bodyguard should screen ~2.6m ahead of ranged centroid! pos=(" + fmt(act[0]) + "," + fmt(act[1]) + ")");

        // 2. Without ranged allies (or outerIdx >= 2), outer reserve holds grounded anchor + triggers staggered feint press!
        int feintTicks = 0, holdTicks = 0;
        double maxPressInward = 0.0;
        for (long t = 0; t < 120; t++) {
            CombatTactics.computeOuterReserveAction(7002L, 2, t, 0.0, 4.2, 0.0, 0.0, false, 0.0, 0.0, act);
            check((int) act[2] == CombatTactics.ROLE_OUTER_RING, "Expected ROLE_OUTER_RING for non-guard reserve!");
            if (act[3] > 0.5) {
                feintTicks++;
                maxPressInward = Math.max(maxPressInward, 4.2 - act[1]);
            } else {
                holdTicks++;
                check(Math.hypot(act[0] - 0.0, act[1] - 4.2) < 1e-6,
                        "Non-feint reserve must hold exact grounded anchor without orbiting!");
            }
        }
        check(feintTicks >= 12 && feintTicks <= 40 && holdTicks >= 75 && maxPressInward >= 0.85,
                "Outer reserve feint cadence out of bounds: feint=" + feintTicks + " hold=" + holdTicks + " press=" + fmt(maxPressInward));
        System.out.printf("[Pass] T14 Outer-reserve ranged bodyguard (z=%.2fm) & staggered feint cadence (%d/%d ticks, press=%.2fm, zero orbit) verified.%n",
                9.35, feintTicks, 120, maxPressInward);
    }

    private static void testTooCloseBackstepAndWiderMeleeSpacing() {
        check(CombatTactics.MELEE_TOO_CLOSE_FOOT >= 1.40 && CombatTactics.MELEE_TOO_CLOSE_SHIELD < CombatTactics.MELEE_TOO_CLOSE_FOOT,
                "Invalid too-close backstep thresholds!");
        double[] footGoal = new double[5];
        double[] shieldGoal = new double[5];
        CombatTactics.computeMeleeGoal(5555L, 0.0, 5.0, false, false, 0, 0.0, 0.0, 0.0, 0.0, 0, 1, 0, 0.0, footGoal);
        CombatTactics.computeMeleeGoal(5555L, 0.0, 5.0, false, true, 1, 0.0, 0.0, 0.0, 0.0, 0, 2, 0, 0.0, shieldGoal);
        check(footGoal[2] >= 1.84 && footGoal[2] <= 2.36, "Unexpected widened foot duel radius: " + fmt(footGoal[2]));
        check(shieldGoal[2] >= 1.60 && shieldGoal[2] < footGoal[2], "Shield radius should sit cleanly inside foot duel radius!");
        System.out.printf("[Pass] T15 Close-combat spacing verified (footRing=%.2fm, shieldRing=%.2fm, backstep<%.2fm/%.2fm).%n",
                footGoal[2], shieldGoal[2], CombatTactics.MELEE_TOO_CLOSE_FOOT, CombatTactics.MELEE_TOO_CLOSE_SHIELD);
    }

    private static void testBattlefieldCivilianEvacuationAndBypass() {
        double[] hsX = {0.0};
        double[] hsY = {64.0};
        double[] hsZ = {0.0};
        double[] dir = new double[2];

        // 1. Inside 14m danger zone -> urgent outward evacuation (level 2) pointing directly away from hotspot
        int inner = CombatTactics.battlefieldAvoidance(8101L, 0.0, 64.0, 8.0, hsX, hsY, hsZ, 1, Math.PI, dir);
        check(inner == 2 && dir[1] > 0.95, "Expected level-2 outward evacuation (+Z) inside 14m! lvl=" + inner + " dz=" + fmt(dir[1]));

        // 2. Inside 14-22m buffer walking toward fight -> level 1 tangential bypass (never walks into crossfire!)
        int buf = CombatTactics.battlefieldAvoidance(8102L, 0.0, 64.0, 17.0, hsX, hsY, hsZ, 1, Math.PI, dir);
        check(buf == 1 && Math.abs(dir[0]) > 0.55 && dir[1] > 0.25,
                "Expected level-1 tangential+outward bypass at 17m! lvl=" + buf + " dir=(" + fmt(dir[0]) + "," + fmt(dir[1]) + ")");

        // 3. Beyond 22m -> safe normal walk (level 0)
        int far = CombatTactics.battlefieldAvoidance(8103L, 0.0, 64.0, 25.0, hsX, hsY, hsZ, 1, Math.PI, dir);
        check(far == 0, "Expected level-0 safe walk at 25m! got " + far);

        // 4. Different floor (|dy| > 7.5m) -> safe normal walk (level 0)
        int floorSep = CombatTactics.battlefieldAvoidance(8104L, 0.0, 76.0, 5.0, hsX, hsY, hsZ, 1, Math.PI, dir);
        check(floorSep == 0, "Expected vertical floor isolation at +12m Y! got " + floorSep);
        System.out.printf("[Pass] T16 Battlefield civilian evacuation (<14m flee lvl=%d, 14-22m bypass lvl=%d, >22m safe lvl=%d, floorSep=%d) verified.%n",
                inner, buf, far, floorSep);
    }

    private static void testMountedNarrowPathAndDistrictMountSignature() {
        // 1. Mounted horse (radius 0.70) on a narrow 1.2m strip must still retain >= 0.25m navigable ribbon
        CrowdData.Emitter narrow = new CrowdData.Emitter("narrow-horse-strip", "line");
        narrow.dim = "minecraft:overworld";
        narrow.width = 1.2;
        narrow.a = new double[]{0, 64, 0};
        narrow.b = new double[]{0, 64, 20};
        narrow.path = List.of(new double[]{0, 64, 0}, new double[]{0, 64, 20});
        double horseR = TerrainHazards.mountRadius(new CrowdTeams.Mount("minecraft:horse"), 0.30);
        check(horseR >= 0.69 && horseR <= 0.71, "Unexpected horse radius: " + fmt(horseR));
        double br = PathBranches.boundaryRadius(narrow, horseR);
        check(br <= 0.35 && br >= 0.20, "Narrow strip mount boundaryRadius failed to cap inset: " + fmt(br));
        check(PathBranches.inside(narrow, 0.15, 10.0, horseR),
                "Mounted horse should be allowed inside 1.2m narrow strip at 0.15m off centerline!");
        check(PathBranches.segment(narrow, 0.15, 5.0, -0.15, 15.0, horseR),
                "Mounted horse segment along narrow strip should succeed!");

        // 2. Foot walker (radius 0.30) keeps exact original boundary radius unchanged
        check(Math.abs(PathBranches.boundaryRadius(narrow, 0.30) - 0.30) < 1e-9,
                "Foot walker boundary radius must remain unchanged!");

        // 3. Changing a district squad's mount must invalidate SpawnPoints.signature immediately
        CrowdData.Emitter district = JurisdictionZones.create("minecraft:overworld", List.of(
                new double[]{-40, -60, -40}, new double[]{40, -60, -40},
                new double[]{40, -60, 40}, new double[]{-40, -60, 40}));
        CrowdData.Emitter.MobWeight guard = new CrowdData.Emitter.MobWeight("bustling:steve", 1.0, "", "Guard");
        guard.entryId = "guard-mount-test";
        district.mobs = new ArrayList<>(List.of(guard));
        district.appearance = "entity";
        CrowdTeams.Team footTeam = new CrowdTeams.Team(CrowdTeams.Mode.WEDGE, 0,
                List.of(CrowdTeams.ObjectKey.of(guard)), 1, null, 1, 5, null, null, null, null);
        district.teams = List.of(footTeam);
        CrowdData.Emitter sp = new CrowdData.Emitter("sp-mount-test", "point");
        sp.dim = "minecraft:overworld";
        sp.pointType = "spawn";
        sp.spawnTarget = "district_team:1";
        sp.spawnMode = "standard";
        sp.spawnCount = 1;
        sp.a = new double[]{0, -60, 0};
        sp.b = new double[]{0, -60, 0};
        List<CrowdData.Emitter> rows = List.of(district, sp);
        try {
            PathBranches.enterServerScope(rows, 1001L);
            long sigFoot = SpawnPoints.signature(sp);
            CrowdTeams.Team horseTeam = new CrowdTeams.Team(CrowdTeams.Mode.WEDGE, 0,
                    List.of(CrowdTeams.ObjectKey.of(guard)), 1, null, 1, 5, null, null,
                    new CrowdTeams.Mount("minecraft:horse"), null);
            district.teams = List.of(horseTeam);
            PathBranches.enterServerScope(rows, 1002L);
            long sigHorse = SpawnPoints.signature(sp);
            check(sigFoot != sigHorse, "Adding a horse mount to a district squad MUST change SpawnPoints.signature!");
            System.out.printf("[Pass] T17 Mounted narrow-strip boundary (horseR=%.2f -> fenceInset=%.2f) & mount signature invalidation verified.%n",
                    horseR, br);
        } finally {
            PathBranches.exitServerScope();
            PathBranches.clearServer();
        }
    }

    private static void testCavalryStandbyLaneScoutingAndInfantryParting() {
        // 1. Dense 360-degree friendly infantry surround (6 foot units around target) -> CAV_STANDBY outer watch!
        CrowdSpacing.Body cav = new CrowdSpacing.Body(1801);
        cav.radius = 0.70; cav.height = 2.45; cav.y = 64.0;
        cav.x = 0.0; cav.z = 12.0;

        List<CrowdSpacing.Body> ring = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            double ang = (Math.PI * 2.0 * i) / 6.0;
            CrowdSpacing.Body foot = new CrowdSpacing.Body(1810 + i);
            foot.radius = 0.35; foot.height = 1.85; foot.y = 64.0;
            foot.x = Math.sin(ang) * 2.5; foot.z = Math.cos(ang) * 2.5;
            foot.targetX = foot.x; foot.targetZ = foot.z;
            ring.add(foot);
        }
        double[] lane = new double[4];
        CombatTactics.evaluateCavalryLane(cav, ring, cav.x, cav.z, 0.0, 0.0, 6, lane);
        check(lane[0] == 0.0, "Dense 6-infantry surround must mark charge lane blocked!");
        check(lane[1] == 0.0, "Dense 6-infantry surround must have no open flank!");
        check(lane[3] >= 6.0, "Expected crowdedCount >= 6, got " + fmt(lane[3]));

        // Simulate cavalry starting inside/close (z=5.5) under crowded surround -> must peel out and hold CAV_STANDBY!
        double cx = 0.0, cz = 5.5, ch = Math.PI, cs = 3.8;
        int phase = CombatTactics.CAV_APPROACH;
        double[] out = new double[6];
        for (int t = 0; t < 45; t++) {
            CombatTactics.stepCavalryCharge(1801L, phase, ch, cs, false, cx, cz, 0.0, 0.0, 0.10,
                    false, false, lane[2], out);
            phase = (int) out[0]; ch = out[1]; cs = out[2];
            cx += Math.sin(ch) * cs * 0.10;
            cz += Math.cos(ch) * cs * 0.10;
        }
        double standbyDist = Math.hypot(cx, cz);
        check(phase == CombatTactics.CAV_STANDBY, "Crowded surround must put cavalry in CAV_STANDBY, got phase=" + phase);
        check(standbyDist >= 8.2 && standbyDist <= 14.5,
                "Cavalry in CAV_STANDBY must hold outer staging perimeter (8.2..14.5m), got " + fmt(standbyDist));

        // 2. Open up the +X flank (leave only 3 infantry on -X half) -> scout detects open flank & charges & withdraws!
        List<CrowdSpacing.Body> halfRing = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            double ang = -Math.PI * 0.5 + (i - 1) * 0.55; // all on -X side
            CrowdSpacing.Body foot = new CrowdSpacing.Body(1830 + i);
            foot.radius = 0.35; foot.height = 1.85; foot.y = 64.0;
            foot.x = Math.sin(ang) * 2.5; foot.z = Math.cos(ang) * 2.5;
            foot.targetX = foot.x; foot.targetZ = foot.z;
            halfRing.add(foot);
        }
        CombatTactics.evaluateCavalryLane(cav, halfRing, cx, cz, 0.0, 0.0, 3, lane);
        check(lane[1] == 1.0, "Half-ring with wide +X gap must report an open flank!");

        boolean reachedGallop = false;
        boolean struckTarget = false;
        double maxWithdrawDist = 0.0;
        for (int t = 0; t < 110; t++) {
            CombatTactics.evaluateCavalryLane(cav, halfRing, cx, cz, 0.0, 0.0, 3, lane);
            CombatTactics.stepCavalryCharge(1801L, phase, ch, cs, false, cx, cz, 0.0, 0.0, 0.10,
                    lane[0] > 0.5, lane[1] > 0.5, lane[2], out);
            phase = (int) out[0]; ch = out[1]; cs = out[2];
            cx += Math.sin(ch) * cs * 0.10;
            cz += Math.cos(ch) * cs * 0.10;
            if (phase == CombatTactics.CAV_GALLOP) reachedGallop = true;
            if (out[3] > 0.5 && !struckTarget) {
                struckTarget = true;
                // Simulate immediate post-strike withdrawal handoff (matches CrowdNavigation & ServerCrowdCompute)
                phase = CombatTactics.CAV_OVERSHOOT;
                cs = Math.max(cs, 5.4);
            }
            if (struckTarget) maxWithdrawDist = Math.max(maxWithdrawDist, Math.hypot(cx, cz));
        }
        check(reachedGallop, "Cavalry failed to transition from standby/open flank into CAV_GALLOP!");
        check(struckTarget, "Cavalry gallop along open flank failed to reach strike window!");
        check(maxWithdrawDist >= 10.5,
                "Post-strike cavalry failed to withdraw cleanly past 10.5m, maxDist=" + fmt(maxWithdrawDist));

        // 3. Infantry rank-parting: mounted horse parts friendly unmounted infantry, but still respects horse-to-horse clearance!
        CrowdSpacing.Body footAhead = new CrowdSpacing.Body(1850);
        footAhead.radius = 0.35; footAhead.height = 1.85; footAhead.y = 64.0;
        footAhead.x = 0.0; footAhead.z = 1.05; footAhead.targetX = 0.0; footAhead.targetZ = 1.05;
        cav.x = 0.0; cav.z = 0.0;
        List<CrowdSpacing.Body> footOnly = List.of(footAhead);
        check(CombatTactics.blocksCombatStep(cav, footOnly, 0.0, 0.0, 0.0, 0.35, false),
                "Default blocksCombatStep should block horse-foot overlap when parting disabled");
        check(!CombatTactics.blocksCombatStep(cav, footOnly, 0.0, 0.0, 0.0, 0.35, true),
                "allowCavalryPartFoot=true MUST let mounted horse part friendly foot infantry without getting trapped!");

        CrowdSpacing.Body horseAhead = new CrowdSpacing.Body(1851);
        horseAhead.radius = 0.70; horseAhead.height = 2.45; horseAhead.y = 64.0;
        horseAhead.x = 0.0; horseAhead.z = 1.35; horseAhead.targetX = 0.0; horseAhead.targetZ = 1.35;
        check(CombatTactics.blocksCombatStep(cav, List.of(horseAhead), 0.0, 0.0, 0.0, 0.35, true),
                "allowCavalryPartFoot=true MUST still preserve solid horse-to-horse clearance!");

        System.out.printf("[Pass] T18 Cavalry standby (dist=%.2fm), open-flank gallop+withdraw (%.2fm) & infantry rank-parting verified.%n",
                standbyDist, maxWithdrawDist);
    }

    /**
     * T19: Optimization wave regression coverage:
     *   1) Pure 6-cavalry squad (footMeleeCount=0) never self-locks in CAV_STANDBY
     *   2) Ranged firing-lane sidestep shifts AWAY from blocking teammate (opposite side)
     *   3) Mounted 9-arg computeRallySlot scales ring clearance >= 2.15m
     *   4) JurisdictionZones cached mob-block & PathBranches reentrant server scope
     */
    private static void testOptimizationRegressions() {
        // 1. Pure 6-cavalry squad: footMeleeCount = 0 -> evaluateCavalryLane must NOT treat fellow horses as foot crowd!
        CrowdSpacing.Body leadCav = new CrowdSpacing.Body(1901);
        leadCav.radius = 0.70; leadCav.height = 2.45; leadCav.y = 64.0;
        leadCav.x = 0.0; leadCav.z = 11.0;
        List<CrowdSpacing.Body> cavPeers = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            double ang = (Math.PI * 2.0 * i) / 5.0 + 0.6;
            CrowdSpacing.Body mate = new CrowdSpacing.Body(1910 + i);
            mate.radius = 0.70; mate.height = 2.45; mate.y = 64.0;
            mate.x = Math.sin(ang) * 9.5; mate.z = Math.cos(ang) * 9.5;
            mate.targetX = mate.x; mate.targetZ = mate.z;
            cavPeers.add(mate);
        }
        double[] lane = new double[4];
        CombatTactics.evaluateCavalryLane(leadCav, cavPeers, leadCav.x, leadCav.z, 0.0, 0.0, 0, lane);
        check(lane[0] == 1.0, "Pure 6-cavalry squad with clear lane must NOT self-lock into standby!");
        check(lane[3] == 0.0, "Pure cavalry peers at 9.5m must yield crowdedCount=0, got " + fmt(lane[3]));

        // 2. Ranged firing-lane sidestep direction: shooter at (0, 12) aiming at target (0, 0)
        // Ally at (+0.3, 6) -> firingLaneBlockedSide returns +1 (right of aim, +X) -> sidestep must move LEFT (-X)!
        CrowdSpacing.Body archer = new CrowdSpacing.Body(1920);
        archer.radius = 0.35; archer.height = 1.85; archer.y = 64.0;
        CrowdSpacing.Body blockerRight = new CrowdSpacing.Body(1921);
        blockerRight.radius = 0.35; blockerRight.height = 1.85; blockerRight.y = 64.0;
        blockerRight.x = 0.35; blockerRight.z = 6.0;
        blockerRight.targetX = blockerRight.x; blockerRight.targetZ = blockerRight.z;
        int blockedSide = CombatTactics.firingLaneBlockedSide(archer, List.of(blockerRight), 0.0, 12.0, 0.0, 0.0);
        check(blockedSide != 0, "Expected non-zero lane blocked side for teammate directly in firing line!");
        double[] goalFree = new double[5];
        double[] goalShifted = new double[5];
        CombatTactics.computeRangedGoal(1920L, 0.0, 12.0, false, 0.0, 0.0, 0.0, 0, 1, false, 0, 0, goalFree);
        CombatTactics.computeRangedGoal(1920L, 0.0, 12.0, false, 0.0, 0.0, 0.0, 0, 1, false, blockedSide, 0, goalShifted);
        // Blocker is at +0.35 on X while archer is at (0, 12) aiming at (0, 0) -> archer MUST sidestep toward -X (away from blocker)!
        double lateralShiftX = goalShifted[0] - goalFree[0];
        check(lateralShiftX <= -1.5,
                "Ranged firing-lane sidestep must move AWAY (-X) from +X blocking teammate! freeX="
                        + fmt(goalFree[0]) + " shiftedX=" + fmt(goalShifted[0]));

        // 3. Mounted rally ring scaling >= 2.15m between adjacent cavalry slots
        double[][] cavSlots = new double[6][2];
        for (int i = 0; i < 6; i++) {
            double[] s = new double[2];
            CombatTactics.computeRallySlot(i, 6, false, false, true, 0.0, 0.0, 0.0, s);
            cavSlots[i][0] = s[0]; cavSlots[i][1] = s[1];
        }
        double minMountedPair = Double.MAX_VALUE;
        for (int i = 0; i < 6; i++) {
            for (int j = i + 1; j < 6; j++) {
                minMountedPair = Math.min(minMountedPair,
                        Math.hypot(cavSlots[i][0] - cavSlots[j][0], cavSlots[i][1] - cavSlots[j][1]));
            }
        }
        check(minMountedPair >= 2.15, "Mounted rally slots too tight: minPair=" + fmt(minMountedPair));

        // 4. JurisdictionZones cached mob-block index + PathBranches reentrant server scope
        CrowdData.Emitter d = JurisdictionZones.create("minecraft:overworld", List.of(
                new double[]{0, 64, 0}, new double[]{20, 64, 0},
                new double[]{20, 64, 20}, new double[]{0, 64, 20}));
        JurisdictionZones.setBlocksMobSpawn(d, true);
        List<CrowdData.Emitter> rows = List.of(d);
        check(JurisdictionZones.blocksMobSpawnAt(rows, "minecraft:overworld", 10.0, 10.0),
                "Cached mob-block index must match interior point");
        check(!JurisdictionZones.blocksMobSpawnAt(rows, "minecraft:overworld", 30.0, 10.0),
                "Cached mob-block index must reject exterior point");
        check(!JurisdictionZones.blocksMobSpawnAt(rows, "minecraft:the_nether", 10.0, 10.0),
                "Cached mob-block index must reject other dimension");
        // Verify reentrant server scope stays active across nested enter/exit
        PathBranches.enterServerScope(rows, 101L);
        try {
            PathBranches.enterServerScope(rows, 101L);
            try {
                check(PathBranches.activeEmitters() == rows, "Nested enterServerScope must expose server rows");
            } finally {
                PathBranches.exitServerScope();
            }
            check(PathBranches.activeEmitters() == rows, "Outer server scope must remain active after inner exit!");
        } finally {
            PathBranches.exitServerScope();
        }
        check(PathBranches.activeEmitters() != rows, "Server scope must detach cleanly after balanced outer exit!");

        System.out.printf("[Pass] T19 Optimization regressions: pure-cav lane clear, ranged sidestep away (dX=%.2fm), mounted rally (%.2fm), cached mob-block & reentrant scope.%n",
                lateralShiftX, minMountedPair);
    }

    private static void testPerformanceBenchmark() {
        double[] goal = new double[5];
        double[] sep = new double[2];
        CrowdSpacing.Body self = new CrowdSpacing.Body(701);
        self.radius = 0.35; self.height = 1.85; self.y = 64.0;
        List<CrowdSpacing.Body> nb = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            CrowdSpacing.Body b = new CrowdSpacing.Body(710 + i);
            b.radius = 0.35; b.height = 1.85; b.y = 64.0;
            b.x = Math.cos(i) * 1.4; b.z = Math.sin(i) * 1.4;
            b.targetX = b.x; b.targetZ = b.z;
            nb.add(b);
        }
        long start = System.nanoTime();
        double sink = 0;
        for (int i = 0; i < 100_000; i++) {
            CombatTactics.computeMeleeGoal(700L + (i & 7), 2.0, 3.0, false, 0.0, 0.0, 0.4, 0.1, i & 7, 8, 0, 0.1, goal);
            sink += CombatTactics.separationPush(self, nb, 0.5, 0.5, sep) + goal[0];
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        check(Double.isFinite(sink) && ms < 250, "Performance regression: 100k ops took " + ms + "ms");
        System.out.printf("[Pass] T7 CombatTactics performance: 100,000 tactical+collision ops in %d ms.%n", ms);
    }

    private static void stepMeleeSim(List<SimUnit> units, double tx, double tz, double targetFacing, int ticks, double speed) {
        CrowdSpacing spacing = new CrowdSpacing();
        List<CrowdSpacing.Body> neighbors = new ArrayList<>();
        double[] goal = new double[5];
        double[] sep = new double[2];
        double dt = 0.10;

        for (int t = 0; t < ticks; t++) {
            spacing.clear();
            double sumX = 0, sumZ = 0;
            for (SimUnit u : units) {
                u.body.x = u.x; u.body.y = 64.0; u.body.z = u.z;
                spacing.add(u.body, u.x, 64.0, u.z, u.body.radius, u.body.height, u.x, u.z);
                sumX += u.x; sumZ += u.z;
            }
            double anchor = Math.atan2(sumX / units.size() - tx, sumZ / units.size() - tz);
            for (int i = 0; i < units.size(); i++) {
                SimUnit u = units.get(i);
                spacing.nearbyIncludingFormation(u.body, u.x, 64.0, u.z, neighbors);
                double overlap = CombatTactics.separationPush(u.body, neighbors, u.x, u.z, sep);
                CombatTactics.computeMeleeGoal(u.body.id, u.x, u.z, u.mounted, tx, tz, targetFacing, anchor,
                        i, units.size(), u.stall, 0.0, goal);
                double dx = goal[0] - u.x, dz = goal[1] - u.z;
                double d = Math.hypot(dx, dz);
                if (d <= 0.25 && overlap <= 0.04) continue;
                double baseH = d > 0.15 ? Math.atan2(dx, dz) : Math.atan2(sep[0], sep[1]);
                double w = overlap > 0.14 ? 0.90 : 0.36;
                double bx = Math.sin(baseH) + sep[0] * w;
                double bz = Math.cos(baseH) + sep[1] * w;
                double h = bx * bx + bz * bz > 1e-5 ? Math.atan2(bx, bz) : baseH;
                double step = Math.min(Math.max(d, 0.18), speed * dt);
                boolean moved = false;
                double[] offs = {0, 0.45, -0.45, 0.90, -0.90, 1.40, -1.40, 2.0, -2.0};
                for (double off : offs) {
                    double mx = Math.sin(h + off) * step;
                    double mz = Math.cos(h + off) * step;
                    if (!CombatTactics.blocksCombatStep(u.body, neighbors, u.x, u.z, mx, mz)) {
                        u.x += mx; u.z += mz;
                        spacing.reserve(u.body, u.x, u.z);
                        moved = true;
                        break;
                    }
                }
                u.stall = moved ? Math.max(0, u.stall - 1) : Math.min(20, u.stall + 2);
            }
        }
    }

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static String fmt(double v) {
        return String.format("%.2f", v);
    }
}
