package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Renders live combat target-lock tethers and target reticles for engaged squad/formation crowd units
 * whenever the player holds any Bustling tool, with smooth 0.24s target-switch endpoint sweeps.
 */
public final class CombatTargetRenderer {
    private static final int ARC_STEPS = 8;
    private static final int RING_SEGMENTS = 24;
    private static final long SWITCH_SMOOTH_NS = 240_000_000L; // 0.24s cubic ease-out sweep on target switch
    private static final long STALE_PRUNE_NS = 3_000_000_000L;
    private static final double[] COS = new double[RING_SEGMENTS + 1];
    private static final double[] SIN = new double[RING_SEGMENTS + 1];
    private static final List<CrowdNavigation.LockedTargetInfo> LOCKS = new ArrayList<>();
    private static final Set<Integer> DRAWN_TARGETS = new HashSet<>();
    private static final Map<Long, TetherState> TETHER_STATES = new HashMap<>();
    private static long lastPruneNs;

    private static final class TetherState {
        int targetId;
        double fromX, fromY, fromZ;
        double curX, curY, curZ;
        long switchNs;
        long seenNs;
    }

    static {
        for (int i = 0; i <= RING_SEGMENTS; i++) {
            double a = (Math.PI * 2.0 * i) / RING_SEGMENTS;
            COS[i] = Math.cos(a);
            SIN[i] = Math.sin(a);
        }
    }

    private CombatTargetRenderer() {}

    static void clear() {
        TETHER_STATES.clear();
    }

    public static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !WorldSystem.enabled
                || (!WorldSystem.ragdollCombat && !CrowdNavigation.hasActiveCommand())) return;
        if (!ToolAim.holdingTool() || !RenderPolicy.allowToolRender()) return;

        LOCKS.clear();
        CrowdNavigation.collectLockedTargets(mc.level, LOCKS::add);
        long nowNs = System.nanoTime();
        if (LOCKS.isEmpty()) {
            if (!TETHER_STATES.isEmpty() && nowNs - lastPruneNs > STALE_PRUNE_NS) {
                TETHER_STATES.clear();
                lastPruneNs = nowNs;
            }
            return;
        }
        if (nowNs - lastPruneNs > STALE_PRUNE_NS) {
            lastPruneNs = nowNs;
            TETHER_STATES.values().removeIf(st -> nowNs - st.seenNs > STALE_PRUNE_NS);
        }

        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = OverlayQuads.layer();
        VertexConsumer vertices = null;
        Matrix4f matrix = null;
        DRAWN_TARGETS.clear();
        double time = nowNs * 1e-9;
        double pulsePhase = (time * 1.45) % 1.0;

        try {
            double[] p0 = new double[3];
            double[] p1 = new double[3];
            for (int i = 0, n = LOCKS.size(); i < n; i++) {
                CrowdNavigation.LockedTargetInfo lock = LOCKS.get(i);
                Entity target = mc.level.getEntity(lock.targetId());
                if (target == null || !target.isAlive()) continue;

                var frame = SablePlots.frame(mc.level, lock.emitter(), true);
                if (lock.emitter().subLevel != null && frame == null) continue;
                Vec3 unitPos = frame == null
                        ? new Vec3(lock.x(), lock.y(), lock.z())
                        : frame.toWorld(new Vec3(lock.x(), lock.y(), lock.z()));
                if (unitPos.distanceToSqr(camera) > 72.0 * 72.0) continue;

                if (vertices == null) {
                    vertices = buffers.getBuffer(type);
                    pose.pushPose();
                    pose.translate(-camera.x, -camera.y, -camera.z);
                    matrix = pose.last().pose();
                }

                // Role-coded tactical colors:
                // Shield Vanguard = Cyan-Blue, Cavalry Charge = Fiery Orange-Red, Ranged Guard = Teal-Emerald,
                // Ranged = Violet, Flank/Pincer = Amber, Front/Reserve = Gold
                float r, g, b;
                if (lock.roleCode() == CombatTactics.ROLE_SHIELD_VANGUARD) {
                    r = 0.22f; g = 0.92f; b = 1.00f;
                } else if (lock.roleCode() == CombatTactics.ROLE_CAVALRY_CHARGE) {
                    r = 1.00f; g = 0.34f; b = 0.14f;
                } else if (lock.roleCode() == CombatTactics.ROLE_CAVALRY_STANDBY) {
                    r = 1.00f; g = 0.76f; b = 0.22f;
                } else if (lock.roleCode() == CombatTactics.ROLE_RANGED_GUARD) {
                    r = 0.22f; g = 0.88f; b = 0.68f;
                } else if (lock.roleCode() == -2) {
                    r = 0.78f; g = 0.42f; b = 1.00f;
                } else if (lock.roleCode() == CombatTactics.ROLE_LEFT_PINCER
                        || lock.roleCode() == CombatTactics.ROLE_RIGHT_PINCER
                        || lock.roleCode() == CombatTactics.ROLE_REAR_FLANK) {
                    r = 1.00f; g = 0.56f; b = 0.16f;
                } else {
                    r = 1.00f; g = 0.84f; b = 0.24f;
                }

                // #3: When tethers point at the local player in first-person, skim the floor & fade near the camera
                // so aggro tethers NEVER clutter or block first-person sightlines!
                boolean localFirstPerson = (target == mc.player && mc.options.getCameraType().isFirstPerson());
                double rawTx = target.getX();
                double rawTy = localFirstPerson ? (target.getY() + 0.08) : (target.getY() + target.getBbHeight() * 0.55);
                double rawTz = target.getZ();
                double horizApprox = Math.hypot(rawTx - unitPos.x, rawTz - unitPos.z);
                double sx = unitPos.x;
                double sy = localFirstPerson ? (unitPos.y + Compat1201.clamp(horizApprox * 0.16, 0.14, 1.05)) : (unitPos.y + 1.32);
                double sz = unitPos.z;

                // Smooth 0.24s endpoint sweep on target change so legitimate retargets feel fluid instead of snapping
                long unitKey = (((long) lock.emitter().id.hashCode()) << 24) ^ (lock.index() & 0xFF_FFFFL);
                TetherState st = TETHER_STATES.get(unitKey);
                double tx = rawTx, ty = rawTy, tz = rawTz;
                if (st == null) {
                    st = new TetherState();
                    st.targetId = lock.targetId();
                    st.fromX = st.curX = rawTx;
                    st.fromY = st.curY = rawTy;
                    st.fromZ = st.curZ = rawTz;
                    st.switchNs = 0L;
                    st.seenNs = nowNs;
                    TETHER_STATES.put(unitKey, st);
                } else {
                    if (st.targetId != lock.targetId()) {
                        st.targetId = lock.targetId();
                        st.fromX = st.curX;
                        st.fromY = st.curY;
                        st.fromZ = st.curZ;
                        st.switchNs = nowNs;
                    }
                    long elapsed = nowNs - st.switchNs;
                    if (st.switchNs > 0L && elapsed < SWITCH_SMOOTH_NS) {
                        double u = elapsed / (double) SWITCH_SMOOTH_NS;
                        double ease = 1.0 - (1.0 - u) * (1.0 - u) * (1.0 - u);
                        tx = st.fromX + (rawTx - st.fromX) * ease;
                        ty = st.fromY + (rawTy - st.fromY) * ease;
                        tz = st.fromZ + (rawTz - st.fromZ) * ease;
                    }
                    st.curX = tx;
                    st.curY = ty;
                    st.curZ = tz;
                    st.seenNs = nowNs;
                }

                double horiz = Math.hypot(tx - sx, tz - sz);
                double arcLift = localFirstPerson
                        ? Compat1201.clamp(horiz * 0.025, 0.04, 0.18)
                        : Compat1201.clamp(horiz * 0.11, 0.25, 2.2);

                // Sleek arched tactical lock tether from unit -> locked target
                double segWidth = lock.shieldBlocking() ? 0.038 : (lock.formation() ? 0.028 : 0.020);
                if (localFirstPerson) segWidth *= 0.82;
                p0[0] = sx; p0[1] = sy; p0[2] = sz;
                for (int s = 1; s <= ARC_STEPS; s++) {
                    double t = s / (double) ARC_STEPS;
                    double mid = (s - 0.5) / (double) ARC_STEPS;
                    p1[0] = sx + (tx - sx) * t;
                    p1[1] = sy + (ty - sy) * t + Math.sin(t * Math.PI) * arcLift;
                    p1[2] = sz + (tz - sz) * t;
                    double pulseDist = Math.abs(mid - pulsePhase);
                    float alpha = pulseDist < 0.16 ? 0.92f : 0.42f;
                    double w = pulseDist < 0.16 ? segWidth * 1.45 : segWidth;
                    boolean skipSeg = false;
                    if (localFirstPerson) {
                        double midX = (p0[0] + p1[0]) * 0.5;
                        double midZ = (p0[2] + p1[2]) * 0.5;
                        double distToLocal = Math.hypot(midX - tx, midZ - tz);
                        if (distToLocal < 1.1) {
                            skipSeg = true;
                        } else if (distToLocal < 2.6) {
                            alpha *= (float) ((distToLocal - 1.1) / 1.5);
                        }
                    }
                    if (!skipSeg && alpha > 0.02f) {
                        SelectionRenderer.thickSeg(vertices, matrix, camera, p0, p1, r, g, b, alpha, w);
                    }
                    p0[0] = p1[0]; p0[1] = p1[1]; p0[2] = p1[2];
                }

                // Small foot role ring on engaged unit (brighter cyan ring when actively blocking with shield)
                drawRing(vertices, matrix, camera, unitPos.x, unitPos.y + 0.04, unitPos.z,
                        lock.shieldBlocking() ? 0.58 : 0.42, r, g, b,
                        lock.shieldBlocking() ? 0.85f : 0.48f, lock.shieldBlocking() ? 0.036 : 0.022);

                // Draw shared crimson target-lock reticle + rotating tactical brackets once per locked target
                if (DRAWN_TARGETS.add(target.getId())) {
                    double tr = Math.max(0.55, target.getBbWidth() * 0.72);
                    double baseY = target.getY() + 0.05;
                    if (localFirstPerson) {
                        // First-person local player: subtle ground-edge warning ring only (zero chest ring / crosshair obstruction)
                        drawRing(vertices, matrix, camera, target.getX(), target.getY() + 0.04, target.getZ(),
                                tr * 1.15, 1.00f, 0.26f, 0.18f, 0.28f, 0.026);
                    } else {
                        drawRing(vertices, matrix, camera, target.getX(), baseY, target.getZ(),
                                tr, 1.00f, 0.22f, 0.18f, 0.88f, 0.045);
                        drawRing(vertices, matrix, camera, target.getX(), rawTy, target.getZ(),
                                tr * 0.85, 1.00f, 0.42f, 0.20f, 0.65f, 0.030);
                        double spin = time * 1.3;
                        for (int k = 0; k < 4; k++) {
                            double ang = spin + k * (Math.PI * 0.5);
                            double ca = Math.cos(ang), sa = Math.sin(ang);
                            p0[0] = target.getX() + ca * (tr * 0.72);
                            p0[1] = baseY + 0.02;
                            p0[2] = target.getZ() + sa * (tr * 0.72);
                            p1[0] = target.getX() + ca * (tr + 0.36);
                            p1[1] = baseY + 0.02;
                            p1[2] = target.getZ() + sa * (tr + 0.36);
                            SelectionRenderer.thickSeg(vertices, matrix, camera, p0, p1, 1.00f, 0.86f, 0.28f, 0.92f, 0.042);
                        }
                    }
                }
            }
        } finally {
            if (vertices != null) {
                pose.popPose();
                buffers.endBatch(type);
            }
        }
    }

    private static void drawRing(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                 double cx, double cy, double cz, double radius,
                                 float r, float g, float b, float alpha, double width) {
        double[] a = {cx + radius * COS[0], cy, cz + radius * SIN[0]};
        double[] next = new double[3];
        for (int i = 1; i <= RING_SEGMENTS; i++) {
            next[0] = cx + radius * COS[i];
            next[1] = cy;
            next[2] = cz + radius * SIN[i];
            SelectionRenderer.thickSeg(vertices, matrix, camera, a, next, r, g, b, alpha, width);
            a[0] = next[0]; a[1] = next[1]; a[2] = next[2];
        }
    }
}
