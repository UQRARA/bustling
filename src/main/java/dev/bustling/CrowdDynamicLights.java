package dev.bustling;
import net.minecraftforge.event.TickEvent;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Near-range, lock-free client dynamic lighting engine compatible with Vanilla, Sodium 0.8+, and Iris Shaders.
 *
 * <p>Design highlights for zero server impact and silky-smooth client FPS:
 * <ul>
 *   <li>100% client-only rendering layer: never places light blocks, never touches server light engine or saves</li>
 *   <li>Near-range instant scope (32 blocks around camera/player, max 16 merged clusters)</li>
 *   <li>3x3x3-block spatial clustering merges crowded torch/lantern squads into single equivalent lights</li>
 *   <li>Wall-clock millisecond throttle (100ms base, 200ms under backlog) — immune to Flashback replay fast-forward</li>
 *   <li>Hard per-tick chunk section rebuild budget (max 16 {@code setSectionDirty} calls per tick)</li>
 *   <li>User-toggleable directly from the Shadow row in Client Settings ({@link #isEnabled()} / {@link #toggle()})</li>
 * </ul>
 */
public final class CrowdDynamicLights {
    static final double NEAR_RANGE = 32.0;
    private static final double NEAR_RANGE_SQ = NEAR_RANGE * NEAR_RANGE;
    static final int MAX_CLUSTERS = 16;
    static final int CLUSTER_CELL_SIZE = 3;
    static final int MAX_DIRTY_PER_TICK = 16;
    private static final long MIN_MOVE_REBUILD_NS = 100_000_000L; // 100ms wall-clock (10Hz max, replay-safe)
    private static final long BACKOFF_REBUILD_NS = 200_000_000L;  // 200ms when dirty queue has backlog

    private static final class LightSnapshot {
        final int count;
        final double[] sx, sy, sz;
        final int[] level;
        final double[] radiusSq;
        final double[] invRadius;
        final int minBx, maxBx, minBy, maxBy, minBz, maxBz;

        LightSnapshot(int count, double[] sx, double[] sy, double[] sz, int[] level,
                      double[] radiusSq, double[] invRadius,
                      int minBx, int maxBx, int minBy, int maxBy, int minBz, int maxBz) {
            this.count = count;
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
            this.level = level;
            this.radiusSq = radiusSq;
            this.invRadius = invRadius;
            this.minBx = minBx;
            this.maxBx = maxBx;
            this.minBy = minBy;
            this.maxBy = maxBy;
            this.minBz = minBz;
            this.maxBz = maxBz;
        }
    }

    private static final LightSnapshot EMPTY = new LightSnapshot(
            0, new double[0], new double[0], new double[0], new int[0], new double[0], new double[0],
            Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE,
            Integer.MAX_VALUE, Integer.MIN_VALUE);

    private static volatile LightSnapshot SNAPSHOT = EMPTY;
    private static volatile boolean enabled = true;
    private static boolean prefLoaded;

    private record RawEmitter(double x, double y, double z, int level, double camDistSq, boolean priority) {}
    private record QuantizedCluster(int bx, int by, int bz, int level, int radBlocks) {}

    private static final List<RawEmitter> RAW_EMITTERS = new ArrayList<>(64);
    private static final List<CrowdNavigation.ActiveActor> SCRATCH_ACTORS = new ArrayList<>(128);
    private static double[] scratchInX = new double[64], scratchInY = new double[64], scratchInZ = new double[64];
    private static int[] scratchInLvl = new int[64];
    private static final double[] SCRATCH_OUT_X = new double[MAX_CLUSTERS];
    private static final double[] SCRATCH_OUT_Y = new double[MAX_CLUSTERS];
    private static final double[] SCRATCH_OUT_Z = new double[MAX_CLUSTERS];
    private static final int[] SCRATCH_OUT_LVL = new int[MAX_CLUSTERS];
    private static final Long2ObjectOpenHashMap<QuantizedCluster> PREV_CLUSTERS = new Long2ObjectOpenHashMap<>(32);
    private static final Long2ObjectOpenHashMap<QuantizedCluster> NEXT_CLUSTERS = new Long2ObjectOpenHashMap<>(32);
    private static final LongOpenHashSet ALL_LIT_SECTIONS = new LongOpenHashSet(64);
    private static final LongArrayFIFOQueue DIRTY_QUEUE = new LongArrayFIFOQueue(64);
    private static final LongOpenHashSet DIRTY_QUEUED_SET = new LongOpenHashSet(64);
    private static ClientLevel lastLevel;
    private static long lastMoveRebuildNs;

    // Optional reflective Iris shaderpack state check (no hard dependency on Iris)
    private static boolean irisChecked;
    private static Method irisGetInstance;
    private static Method irisIsShaderPackInUse;

    private CrowdDynamicLights() {}

    public static boolean isEnabled() {
        ensurePrefLoaded();
        return enabled;
    }

    public static void setEnabled(boolean value) {
        ensurePrefLoaded();
        if (enabled == value) return;
        enabled = value;
        savePref();
        if (!value) {
            clear();
        }
    }

    public static void toggle() {
        setEnabled(!isEnabled());
    }

    private static Path prefFile() {
        try {
            return WorldSystem.file().resolveSibling("dynamic_lights.properties");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void ensurePrefLoaded() {
        if (prefLoaded) return;
        prefLoaded = true;
        Path p = prefFile();
        if (p == null || !Files.exists(p)) return;
        try {
            String raw = Files.readString(p, StandardCharsets.UTF_8);
            for (String line : raw.lines().toList()) {
                String trimmed = line.trim();
                if (trimmed.startsWith("enabled=")) {
                    enabled = !"false".equalsIgnoreCase(trimmed.substring("enabled=".length()).trim());
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void savePref() {
        Path p = prefFile();
        if (p == null) return;
        try {
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            Files.writeString(p, "enabled=" + enabled + "\n", StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {}
    }

    /** Smooth illumination radius in blocks for a given block-light emission (1..15). */
    public static double effectiveRadius(int lightLevel) {
        if (lightLevel <= 0) return 0.0;
        return Math.min(8.5, 2.2 + Math.min(15, lightLevel) * 0.42);
    }

    /** Pure distance-attenuated block-light formula (0..15). */
    public static int attenuate(int lightLevel, double distSq) {
        if (lightLevel <= 0) return 0;
        double radius = effectiveRadius(lightLevel);
        if (distSq >= radius * radius) return 0;
        double dist = Math.sqrt(Math.max(0.0, distSq));
        int v = (int) Math.round(lightLevel * (1.0 - dist / radius));
        return Compat1201.clamp(v, 0, 15);
    }

    /**
     * Pure seam-free spatial clustering helper: merges nearby dynamic emitters within {@code 3.0} blocks
     * into weighted centroid clusters taking the maximum emission level (zero grid-boundary seam splits).
     * Returns merged cluster count in {@code [0..maxOut]}.
     */
    static int clusterSources(double[] inX, double[] inY, double[] inZ, int[] inLvl, int inCount,
                              double[] outX, double[] outY, double[] outZ, int[] outLvl, int maxOut) {
        if (inCount <= 0 || maxOut <= 0) return 0;
        double mergeDistSq = (double) CLUSTER_CELL_SIZE * CLUSTER_CELL_SIZE;
        double[] sumX = new double[maxOut];
        double[] sumY = new double[maxOut];
        double[] sumZ = new double[maxOut];
        int[] weights = new int[maxOut];
        int outCount = 0;

        for (int i = 0; i < inCount; i++) {
            int lvl = inLvl[i];
            if (lvl <= 0) continue;
            double x = inX[i], y = inY[i], z = inZ[i];
            int match = -1;
            double bestDistSq = mergeDistSq;
            for (int s = 0; s < outCount; s++) {
                double invW = 1.0 / weights[s];
                double dx = x - sumX[s] * invW;
                double dy = y - sumY[s] * invW;
                double dz = z - sumZ[s] * invW;
                double dSq = dx * dx + dy * dy + dz * dz;
                if (dSq <= bestDistSq) {
                    bestDistSq = dSq;
                    match = s;
                }
            }
            if (match >= 0) {
                sumX[match] += x * lvl;
                sumY[match] += y * lvl;
                sumZ[match] += z * lvl;
                weights[match] += lvl;
                if (lvl > outLvl[match]) outLvl[match] = lvl;
            } else if (outCount < maxOut) {
                int s = outCount++;
                sumX[s] = x * lvl;
                sumY[s] = y * lvl;
                sumZ[s] = z * lvl;
                weights[s] = lvl;
                outLvl[s] = lvl;
            }
        }
        for (int s = 0; s < outCount; s++) {
            double invW = weights[s] > 0 ? (1.0 / weights[s]) : 1.0;
            outX[s] = sumX[s] * invW;
            outY[s] = sumY[s] * invW;
            outZ[s] = sumZ[s] * invW;
        }
        return outCount;
    }

    /** Fast, lock-free dynamic block-light query called from Vanilla &amp; Sodium chunk meshing + entity rendering. */
    public static int sampleBlockLight(BlockPos pos) {
        if (pos == null) return 0;
        return sampleBlockLight(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Lock-free primitive-coordinate dynamic block-light query (0..15). */
    public static int sampleBlockLight(int bx, int by, int bz) {
        if (!enabled) return 0;
        LightSnapshot snap = SNAPSHOT;
        if (snap.count == 0) return 0;
        if (bx < snap.minBx || bx > snap.maxBx || by < snap.minBy || by > snap.maxBy
                || bz < snap.minBz || bz > snap.maxBz) {
            return 0;
        }
        double cx = bx + 0.5;
        double cy = by + 0.5;
        double cz = bz + 0.5;
        int best = 0;
        for (int i = 0, n = snap.count; i < n; i++) {
            int lvl = snap.level[i];
            if (lvl <= best) continue;
            double dx = cx - snap.sx[i];
            double dy = cy - snap.sy[i];
            double dz = cz - snap.sz[i];
            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq >= snap.radiusSq[i]) continue;
            int contrib = (int) Math.round(lvl * (1.0 - Math.sqrt(dSq) * snap.invRadius[i]));
            if (contrib > best) {
                best = contrib;
                if (best >= 15) return 15;
            }
        }
        return best;
    }

    /** Returns self-emission block light (0..15) for a real entity holding a glowing block/item or District Tool. */
    public static int entitySelfLight(Entity entity) {
        if (!enabled || entity == null || !entity.isAlive()) return 0;
        if (entity instanceof LivingEntity le) {
            int main = CrowdLoadouts.stackLightEmission(le.getMainHandItem());
            if (main >= 15) return 15;
            int off = CrowdLoadouts.stackLightEmission(le.getOffhandItem());
            return Math.max(main, off);
        }
        if (entity instanceof ItemEntity ie) {
            return CrowdLoadouts.stackLightEmission(ie.getItem());
        }
        return 0;
    }

    /** Returns true when Iris is installed AND an active shaderpack is currently loaded. */
    static boolean isIrisShaderActive() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> apiCls = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisGetInstance = apiCls.getMethod("getInstance");
                irisIsShaderPackInUse = apiCls.getMethod("isShaderPackInUse");
            } catch (Throwable ignored) {
                irisGetInstance = null;
                irisIsShaderPackInUse = null;
            }
        }
        if (irisGetInstance == null || irisIsShaderPackInUse == null) return false;
        try {
            Object api = irisGetInstance.invoke(null);
            return api != null && Boolean.TRUE.equals(irisIsShaderPackInUse.invoke(api));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ensurePrefLoaded();
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (!enabled || level == null || mc.player == null) {
            if (SNAPSHOT.count > 0 || !PREV_CLUSTERS.isEmpty() || !ALL_LIT_SECTIONS.isEmpty()) {
                clear();
            }
            return;
        }
        if (level != lastLevel) {
            clear(false);
            lastLevel = level;
        }
        if (mc.isPaused()) return;

        // Always drain budgeted dirty-section queue smoothly (max 16 sections/tick)
        flushDirtyBudget(mc);

        Vec3 cam = mc.gameRenderer.getMainCamera().isInitialized()
                ? mc.gameRenderer.getMainCamera().getPosition()
                : mc.player.getEyePosition();

        RAW_EMITTERS.clear();
        boolean shaderActive = isIrisShaderActive();

        // 1. Local player handheld light (District Tool lantern = 15 or glowing blocks when shaders are OFF)
        if (!shaderActive) {
            int pLight = entitySelfLight(mc.player);
            if (pLight > 0) {
                double py = mc.player.getY() + mc.player.getBbHeight() * 0.65;
                RAW_EMITTERS.add(new RawEmitter(mc.player.getX(), py, mc.player.getZ(), pLight, -1.0, true));
            }
        }

        // 2. Near-range (32m) real-world LivingEntities holding glowing blocks/items in mainhand or offhand
        for (Entity e : level.entitiesForRendering()) {
            if (e == mc.player || !(e instanceof LivingEntity le) || !le.isAlive() || le.isSpectator()) continue;
            double dSq = le.position().distanceToSqr(cam);
            if (dSq > NEAR_RANGE_SQ) continue;
            int eLight = entitySelfLight(le);
            if (eLight <= 0) continue;
            double ly = le.getY() + Math.max(0.6, le.getBbHeight() * 0.62);
            RAW_EMITTERS.add(new RawEmitter(le.getX(), ly, le.getZ(), eLight, dSq, false));
        }

        // 3. Near-range (32m) active Bustling crowd NPCs holding glowing blocks/items in mainhand or offhand
        if (WorldSystem.enabled) {
            SCRATCH_ACTORS.clear();
            try {
                CrowdNavigation.collectActiveActors(level, SCRATCH_ACTORS::add);
                for (int i = 0, n = SCRATCH_ACTORS.size(); i < n; i++) {
                    CrowdNavigation.ActiveActor a = SCRATCH_ACTORS.get(i);
                    int emit = CrowdLoadouts.actorHeldLightEmission(a.emitter(), a.index());
                    if (emit <= 0) continue;
                    var frame = SablePlots.frame(level, a.emitter(), true);
                    if (a.emitter().subLevel != null && frame == null) continue;
                    double wx, wy, wz;
                    if (frame == null) {
                        wx = a.x();
                        wy = a.y() + Math.max(0.65, a.height() * 0.62);
                        wz = a.z();
                    } else {
                        Vec3 w = frame.toWorld(new Vec3(a.x(), a.y() + Math.max(0.65, a.height() * 0.62), a.z()));
                        wx = w.x; wy = w.y; wz = w.z;
                    }
                    double dx = wx - cam.x, dy = wy - cam.y, dz = wz - cam.z;
                    double dSq = dx * dx + dy * dy + dz * dz;
                    if (dSq > NEAR_RANGE_SQ) continue;
                    RAW_EMITTERS.add(new RawEmitter(wx, wy, wz, emit, dSq, false));
                }
            } finally {
                SCRATCH_ACTORS.clear();
            }
        }

        if (RAW_EMITTERS.isEmpty()) {
            if (SNAPSHOT.count != 0 || !ALL_LIT_SECTIONS.isEmpty()) {
                SNAPSHOT = EMPTY;
                PREV_CLUSTERS.clear();
                for (LongIterator it = ALL_LIT_SECTIONS.iterator(); it.hasNext(); ) {
                    enqueueDirtySection(it.nextLong());
                }
                ALL_LIT_SECTIONS.clear();
            }
            return;
        }

        // Prioritize closest emitters first, then spatially cluster into 3x3x3 cells (max 16 clusters)
        if (RAW_EMITTERS.size() > 1) {
            RAW_EMITTERS.sort(Comparator.comparingDouble(RawEmitter::camDistSq));
        }
        int rawN = RAW_EMITTERS.size();
        if (scratchInX.length < rawN) {
            int cap = Math.max(rawN, scratchInX.length * 2);
            scratchInX = new double[cap];
            scratchInY = new double[cap];
            scratchInZ = new double[cap];
            scratchInLvl = new int[cap];
        }
        for (int i = 0; i < rawN; i++) {
            RawEmitter r = RAW_EMITTERS.get(i);
            scratchInX[i] = r.x(); scratchInY[i] = r.y(); scratchInZ[i] = r.z(); scratchInLvl[i] = r.level();
        }
        int count = clusterSources(scratchInX, scratchInY, scratchInZ, scratchInLvl, rawN,
                SCRATCH_OUT_X, SCRATCH_OUT_Y, SCRATCH_OUT_Z, SCRATCH_OUT_LVL, MAX_CLUSTERS);
        if (count == 0) return;

        // Wall-clock millisecond throttle (100ms base, 200ms when queue has backlog) — immune to Flashback fast-forward
        long nowNs = System.nanoTime();
        long minInterval = DIRTY_QUEUE.size() > MAX_DIRTY_PER_TICK ? BACKOFF_REBUILD_NS : MIN_MOVE_REBUILD_NS;
        boolean allowMoveRebuild = (nowNs - lastMoveRebuildNs) >= minInterval;

        LightSnapshot oldSnap = SNAPSHOT;
        boolean snapSame = oldSnap.count == count;
        if (snapSame) {
            for (int i = 0; i < count; i++) {
                if (oldSnap.level[i] != SCRATCH_OUT_LVL[i]
                        || Math.abs(oldSnap.sx[i] - SCRATCH_OUT_X[i]) > 0.04
                        || Math.abs(oldSnap.sy[i] - SCRATCH_OUT_Y[i]) > 0.04
                        || Math.abs(oldSnap.sz[i] - SCRATCH_OUT_Z[i]) > 0.04) {
                    snapSame = false;
                    break;
                }
            }
        }

        NEXT_CLUSTERS.clear();
        boolean anyMoved = false;

        for (int i = 0; i < count; i++) {
            double rad = effectiveRadius(SCRATCH_OUT_LVL[i]);
            int radInt = (int) Math.ceil(rad);
            int bx = (int) Math.floor(SCRATCH_OUT_X[i]);
            int by = (int) Math.floor(SCRATCH_OUT_Y[i]);
            int bz = (int) Math.floor(SCRATCH_OUT_Z[i]);

            // LOD quantization: 1-block step within 20m, 2-block step from 20..32m to halve distant chunk rebuilds
            double dCamSq = (SCRATCH_OUT_X[i] - cam.x) * (SCRATCH_OUT_X[i] - cam.x)
                    + (SCRATCH_OUT_Z[i] - cam.z) * (SCRATCH_OUT_Z[i] - cam.z);
            int qx = dCamSq > 400.0 ? (bx & ~1) : bx;
            int qy = dCamSq > 400.0 ? (by & ~1) : by;
            int qz = dCamSq > 400.0 ? (bz & ~1) : bz;
            long clusterKey = (((long) Math.floorDiv(bx, CLUSTER_CELL_SIZE) & 0x1F_FFFFL) << 42)
                    | (((long) Math.floorDiv(by, CLUSTER_CELL_SIZE) & 0xFFFFFL) << 22)
                    | ((long) Math.floorDiv(bz, CLUSTER_CELL_SIZE) & 0x3F_FFFFL);
            if (NEXT_CLUSTERS.containsKey(clusterKey)) {
                clusterKey = (((long) qx & 0x1F_FFFFL) << 42)
                        | (((long) qy & 0xFFFFFL) << 22)
                        | ((long) qz & 0x3F_FFFFL) ^ 0x5A5A5A5A5A5A5A5AL;
            }

            QuantizedCluster prev = PREV_CLUSTERS.get(clusterKey);
            QuantizedCluster cur = new QuantizedCluster(qx, qy, qz, SCRATCH_OUT_LVL[i], radInt);
            if (prev == null) {
                enqueueSectionsAround(bx, by, bz, radInt);
                NEXT_CLUSTERS.put(clusterKey, cur);
                anyMoved = true;
            } else if (prev.bx() != qx || prev.by() != qy || prev.bz() != qz || prev.level() != SCRATCH_OUT_LVL[i]) {
                if (allowMoveRebuild) {
                    enqueueSectionsAround(prev.bx(), prev.by(), prev.bz(), prev.radBlocks());
                    enqueueSectionsAround(bx, by, bz, radInt);
                    NEXT_CLUSTERS.put(clusterKey, cur);
                    anyMoved = true;
                } else {
                    NEXT_CLUSTERS.put(clusterKey, prev);
                }
            } else {
                NEXT_CLUSTERS.put(clusterKey, prev);
            }
        }

        for (var it = PREV_CLUSTERS.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
            Long2ObjectMap.Entry<QuantizedCluster> entry = it.next();
            if (!NEXT_CLUSTERS.containsKey(entry.getLongKey())) {
                QuantizedCluster old = entry.getValue();
                enqueueSectionsAround(old.bx(), old.by(), old.bz(), old.radBlocks());
                anyMoved = true;
            }
        }

        if (!snapSame || anyMoved) {
            double[] sx = new double[count], sy = new double[count], sz = new double[count];
            int[] lvl = new int[count];
            double[] radSq = new double[count], invRad = new double[count];
            int minBx = Integer.MAX_VALUE, maxBx = Integer.MIN_VALUE;
            int minBy = Integer.MAX_VALUE, maxBy = Integer.MIN_VALUE;
            int minBz = Integer.MAX_VALUE, maxBz = Integer.MIN_VALUE;
            for (int i = 0; i < count; i++) {
                double rad = effectiveRadius(SCRATCH_OUT_LVL[i]);
                int radInt = (int) Math.ceil(rad);
                sx[i] = SCRATCH_OUT_X[i]; sy[i] = SCRATCH_OUT_Y[i]; sz[i] = SCRATCH_OUT_Z[i]; lvl[i] = SCRATCH_OUT_LVL[i];
                radSq[i] = rad * rad;
                invRad[i] = rad > 1e-6 ? (1.0 / rad) : 0.0;
                int bx = (int) Math.floor(sx[i]);
                int by = (int) Math.floor(sy[i]);
                int bz = (int) Math.floor(sz[i]);
                if (bx - radInt < minBx) minBx = bx - radInt;
                if (bx + radInt > maxBx) maxBx = bx + radInt;
                if (by - radInt < minBy) minBy = by - radInt;
                if (by + radInt > maxBy) maxBy = by + radInt;
                if (bz - radInt < minBz) minBz = bz - radInt;
                if (bz + radInt > maxBz) maxBz = bz + radInt;
            }
            SNAPSHOT = new LightSnapshot(count, sx, sy, sz, lvl, radSq, invRad,
                    minBx, maxBx, minBy, maxBy, minBz, maxBz);
        }

        if (anyMoved) {
            PREV_CLUSTERS.clear();
            PREV_CLUSTERS.putAll(NEXT_CLUSTERS);
            if (allowMoveRebuild) lastMoveRebuildNs = nowNs;
            ALL_LIT_SECTIONS.clear();
            for (QuantizedCluster qc : NEXT_CLUSTERS.values()) {
                addSectionsAround(qc.bx(), qc.by(), qc.bz(), qc.radBlocks(), ALL_LIT_SECTIONS);
            }
        }
        NEXT_CLUSTERS.clear();
    }

    private static void enqueueDirtySection(long sec) {
        if (DIRTY_QUEUED_SET.add(sec)) {
            DIRTY_QUEUE.enqueue(sec);
        }
    }

    private static void enqueueSectionsAround(int bx, int by, int bz, int rad) {
        int minSx = SectionPos.blockToSectionCoord(bx - rad);
        int maxSx = SectionPos.blockToSectionCoord(bx + rad);
        int minSy = SectionPos.blockToSectionCoord(by - rad);
        int maxSy = SectionPos.blockToSectionCoord(by + rad);
        int minSz = SectionPos.blockToSectionCoord(bz - rad);
        int maxSz = SectionPos.blockToSectionCoord(bz + rad);
        for (int sx = minSx; sx <= maxSx; sx++) {
            for (int sy = minSy; sy <= maxSy; sy++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    enqueueDirtySection(SectionPos.asLong(sx, sy, sz));
                }
            }
        }
    }

    private static void flushDirtyBudget(Minecraft mc) {
        if (DIRTY_QUEUE.isEmpty() || mc == null || mc.levelRenderer == null) return;
        int budget = MAX_DIRTY_PER_TICK;
        while (budget-- > 0 && !DIRTY_QUEUE.isEmpty()) {
            long sec = DIRTY_QUEUE.dequeueLong();
            DIRTY_QUEUED_SET.remove(sec);
            mc.levelRenderer.setSectionDirty(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
        }
    }

    private static void addSectionsAround(int bx, int by, int bz, int rad, LongOpenHashSet out) {
        int minSx = SectionPos.blockToSectionCoord(bx - rad);
        int maxSx = SectionPos.blockToSectionCoord(bx + rad);
        int minSy = SectionPos.blockToSectionCoord(by - rad);
        int maxSy = SectionPos.blockToSectionCoord(by + rad);
        int minSz = SectionPos.blockToSectionCoord(bz - rad);
        int maxSz = SectionPos.blockToSectionCoord(bz + rad);
        for (int sx = minSx; sx <= maxSx; sx++) {
            for (int sy = minSy; sy <= maxSy; sy++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    out.add(SectionPos.asLong(sx, sy, sz));
                }
            }
        }
    }

    static void clear() {
        clear(true);
    }

    static void clear(boolean dirtySections) {
        SNAPSHOT = EMPTY;
        if (dirtySections) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.level != null && mc.levelRenderer != null) {
                for (LongIterator it = ALL_LIT_SECTIONS.iterator(); it.hasNext(); ) {
                    long sec = it.nextLong();
                    mc.levelRenderer.setSectionDirty(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
                }
                while (!DIRTY_QUEUE.isEmpty()) {
                    long sec = DIRTY_QUEUE.dequeueLong();
                    mc.levelRenderer.setSectionDirty(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
                }
            }
        }
        PREV_CLUSTERS.clear();
        NEXT_CLUSTERS.clear();
        ALL_LIT_SECTIONS.clear();
        DIRTY_QUEUE.clear();
        DIRTY_QUEUED_SET.clear();
        RAW_EMITTERS.clear();
        SCRATCH_ACTORS.clear();
        lastLevel = null;
    }
}
