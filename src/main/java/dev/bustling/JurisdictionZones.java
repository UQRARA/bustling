package dev.bustling;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-safe heightless 2D districts (辖区):
 * - Polygon geometry, non-overlap/no-nesting validation, ray-wall hit tests.
 * - Governance of internal paths, areas, diffusers (total population & movement/diffuser settings).
 * - Uncovered spawn points inside a district act as Free Spawn Points (自由生成点).
 * - District-owned Armed Squads spawn directly via dedicated Armed Spawn Points (never occupying path/area settings).
 * - Hostile mob spawn blocking query ({@link #blocksMobSpawnAt}).
 */
final class JurisdictionZones {
    static final String POINT_TYPE = "jurisdiction";
    static final String DISTRICT_TEAM_PREFIX = "district_team:";
    static final int DEFAULT_COLOR = 0x4DA6FF;
    static final int DEFAULT_TOTAL_POP = 1000;
    static final int DEFAULT_FREE_POP = 20;
    static final int MAX_POP = 20_000;
    static final double FREE_ROAM_RADIUS = 120.0;
    static final int[] PRESET_COLORS = {
            0x4DA6FF, // Sky Blue
            0x4ADE80, // Emerald
            0xFBBF24, // Amber
            0xFB7185, // Coral Red
            0xC084FC, // Violet
            0x2DD4BF, // Teal
            0xFB923C, // Orange
            0xE2E8F0  // Silver White
    };

    record ArmedGroupEntry(CrowdData.Emitter source, CrowdTeams.Team team, int teamIndex,
                           String label, int members, boolean armed) {}


    private JurisdictionZones() {}

    static boolean isJurisdiction(CrowdData.Emitter row) {
        return row != null && "region".equals(row.type) && POINT_TYPE.equals(row.pointType);
    }

    static int color(CrowdData.Emitter row) {
        if (row == null) return DEFAULT_COLOR;
        int rgb = row.color & 0x00FFFFFF;
        return rgb == 0 ? DEFAULT_COLOR : rgb;
    }

    static String prompt(CrowdData.Emitter row) {
        if (row == null || row.spawnTarget == null) return "";
        return row.spawnTarget.trim();
    }

    static void setPrompt(CrowdData.Emitter row, String text) {
        if (row == null) return;
        String clean = text == null ? "" : text.trim();
        if (clean.length() > 160) clean = clean.substring(0, 160);
        row.spawnTarget = clean.isEmpty() ? null : clean;
    }

    static String leavePrompt(CrowdData.Emitter row) {
        if (row == null || row.spawnMode == null) return "";
        return row.spawnMode.trim();
    }

    static void setLeavePrompt(CrowdData.Emitter row, String text) {
        if (row == null) return;
        String clean = text == null ? "" : text.trim();
        if (clean.length() > 160) clean = clean.substring(0, 160);
        row.spawnMode = clean.isEmpty() ? null : clean;
    }

    static boolean showInfoHud(CrowdData.Emitter row) {
        return isJurisdiction(row) && Boolean.TRUE.equals(row.waypointClosed);
    }

    static void setShowInfoHud(CrowdData.Emitter row, boolean enabled) {
        if (row == null) return;
        row.waypointClosed = enabled ? Boolean.TRUE : null;
    }

    static boolean blocksMobSpawn(CrowdData.Emitter row) {
        return isJurisdiction(row) && Boolean.TRUE.equals(row.redstoneControlled);
    }

    static void setBlocksMobSpawn(CrowdData.Emitter row, boolean enabled) {
        if (row == null) return;
        row.redstoneControlled = enabled ? Boolean.TRUE : null;
        mobBlockIndex = new MobBlockIndex(null, Map.of());
    }

    private record DistrictBox(CrowdData.Emitter emitter, double minX, double minZ, double maxX, double maxZ) {
        boolean contains(double x, double z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ
                    && pointInPolygonXZ(emitter.polygon, x, z);
        }
    }

    private record MobBlockIndex(List<CrowdData.Emitter> rowsRef, Map<String, List<DistrictBox>> byDim) {}
    private static volatile MobBlockIndex mobBlockIndex = new MobBlockIndex(null, Map.of());

    private static DistrictBox boxOf(CrowdData.Emitter row) {
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        if (row.polygon != null) {
            for (double[] p : row.polygon) {
                if (p == null || p.length < 3) continue;
                if (p[0] < minX) minX = p[0];
                if (p[0] > maxX) maxX = p[0];
                if (p[2] < minZ) minZ = p[2];
                if (p[2] > maxZ) maxZ = p[2];
            }
        }
        return new DistrictBox(row, minX, minZ, maxX, maxZ);
    }

    /**
     * Thread-safe &amp; server-safe check: true if (dim, x, z) falls inside any enabled district that blocks hostile mob spawns.
     * Uses an immutable volatile AABB index keyed by rows snapshot identity so chunk-generation worker threads
     * pay O(1) when no blocking districts exist and never iterate non-district emitters.
     */
    static boolean blocksMobSpawnAt(List<CrowdData.Emitter> rows, String dim, double x, double z) {
        if (rows == null || rows.isEmpty() || dim == null) return false;
        MobBlockIndex idx = mobBlockIndex;
        if (idx.rowsRef != rows) {
            Map<String, List<DistrictBox>> built = new HashMap<>();
            for (int i = 0, n = rows.size(); i < n; i++) {
                CrowdData.Emitter row = rows.get(i);
                if (isJurisdiction(row) && row.enabled && Boolean.TRUE.equals(row.redstoneControlled)
                        && row.subLevel == null && row.dim != null && row.polygon != null && row.polygon.size() >= 3) {
                    built.computeIfAbsent(row.dim, ignored -> new ArrayList<>()).add(boxOf(row));
                }
            }
            idx = new MobBlockIndex(rows, built.isEmpty() ? Map.of() : built);
            mobBlockIndex = idx;
        }
        List<DistrictBox> boxes = idx.byDim.get(dim);
        if (boxes == null || boxes.isEmpty()) return false;
        for (int i = 0, n = boxes.size(); i < n; i++) {
            DistrictBox box = boxes.get(i);
            if (box.emitter.enabled && Boolean.TRUE.equals(box.emitter.redstoneControlled) && box.contains(x, z)) {
                return true;
            }
        }
        return false;
    }

    static void setColor(CrowdData.Emitter row, int rgb) {
        if (row == null) return;
        int clean = rgb & 0x00FFFFFF;
        row.color = clean == 0 ? DEFAULT_COLOR : clean;
    }

    static int totalPopulation(CrowdData.Emitter row) {
        if (row == null) return DEFAULT_TOTAL_POP;
        return row.spawnCount == null ? DEFAULT_TOTAL_POP : Compat1201.clamp(row.spawnCount, 0, MAX_POP);
    }

    static void setTotalPopulation(CrowdData.Emitter row, int value) {
        if (row == null) return;
        int total = Compat1201.clamp(value, 0, MAX_POP);
        row.spawnCount = total;
        if (row.diffuserLimit > total) row.diffuserLimit = total;
    }

    static int freeSpawnPopulation(CrowdData.Emitter row) {
        if (row == null) return 0;
        int total = totalPopulation(row);
        return Math.min(total, Compat1201.clamp(row.diffuserLimit, 0, MAX_POP));
    }

    static void setFreeSpawnPopulation(CrowdData.Emitter row, int value) {
        if (row == null) return;
        row.diffuserLimit = Compat1201.clamp(value, 0, totalPopulation(row));
    }

    static double diffuserRadius(CrowdData.Emitter row) {
        if (row == null || !Double.isFinite(row.diffuserRadius) || row.diffuserRadius < DiffuserData.MIN_RADIUS) {
            return DiffuserData.RESET_RADIUS;
        }
        return Compat1201.clamp(row.diffuserRadius, DiffuserData.MIN_RADIUS, DiffuserData.MAX_RADIUS);
    }

    static void setDiffuserRadius(CrowdData.Emitter row, double value) {
        if (row == null) return;
        row.diffuserRadius = Compat1201.clamp(Double.isFinite(value) ? value : DiffuserData.RESET_RADIUS,
                DiffuserData.MIN_RADIUS, DiffuserData.MAX_RADIUS);
    }

    static CrowdData.Emitter init(CrowdData.Emitter row, int rgb, String promptText) {
        row.type = "region";
        row.pointType = POINT_TYPE;
        row.count = 0;
        row.density = 0;
        row.inverted = null;
        row.openBoundary = null;
        row.enabled = true;
        if (row.spawnCount == null) row.spawnCount = DEFAULT_TOTAL_POP;
        if (row.diffuserLimit <= 0) row.diffuserLimit = Math.min(row.spawnCount, DEFAULT_FREE_POP);
        if (!Double.isFinite(row.diffuserRadius) || row.diffuserRadius < DiffuserData.MIN_RADIUS) {
            row.diffuserRadius = DiffuserData.RESET_RADIUS;
        }
        if (!Double.isFinite(row.diffuserDecay) || row.diffuserDecay < 0) {
            row.diffuserDecay = DiffuserData.RESET_DECAY;
        }
        if (!Double.isFinite(row.spacing) || row.spacing < 0.2) row.spacing = 1.0;
        if (!Double.isFinite(row.stepHeight) || row.stepHeight < 0) row.stepHeight = 1.0;
        setColor(row, rgb);
        setPrompt(row, promptText);
        return row;
    }

    static CrowdData.Emitter create(String dim, List<double[]> polygon) {
        String id = "jurisdiction-" + UUID.randomUUID().toString().substring(0, 8);
        var row = new CrowdData.Emitter(id, "region");
        row.dim = dim == null || dim.isBlank() ? "minecraft:overworld" : dim;
        row.polygon = new ArrayList<>(polygon.size());
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        double y = 64;
        for (double[] p : polygon) {
            row.polygon.add(p.clone());
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
            y = p[1];
        }
        row.a = new double[]{minX, y, minZ};
        row.b = new double[]{maxX, y, maxZ};
        return init(row, DEFAULT_COLOR, "");
    }

    static boolean valid(CrowdData.Emitter row) {
        if (!isJurisdiction(row)) return true;
        if (!"region".equals(row.type) || NodeGeometry.openBoundary(row) || NodeGeometry.inverted(row)) return false;
        if (row.count != 0) return false;
        if (row.polygon == null || row.polygon.size() < 3 || row.polygon.size() > 64) return false;
        if (row.spawnCount != null && (row.spawnCount < 0 || row.spawnCount > MAX_POP)) return false;
        if (row.diffuserLimit < 0 || row.diffuserLimit > MAX_POP) return false;
        if (!Double.isFinite(row.diffuserRadius) || row.diffuserRadius < 0 || row.diffuserRadius > DiffuserData.MAX_RADIUS) return false;
        if (!Double.isFinite(row.diffuserDecay) || row.diffuserDecay < 0 || row.diffuserDecay > 4.0) return false;
        if (row.spawnTarget != null && row.spawnTarget.length() > 160) return false;
        return row.spawnMode == null || row.spawnMode.length() <= 160;
    }

    /** Heightless 2D containment test (ignores Y completely). */
    static boolean containsXZ(CrowdData.Emitter row, double x, double z) {
        if (!isJurisdiction(row) || !row.enabled || row.polygon == null || row.polygon.size() < 3) return false;
        return pointInPolygonXZ(row.polygon, x, z);
    }

    static boolean containsXZIgnoreEnabled(CrowdData.Emitter row, double x, double z) {
        if (!isJurisdiction(row) || row.polygon == null || row.polygon.size() < 3) return false;
        return pointInPolygonXZ(row.polygon, x, z);
    }

    static boolean pointInPolygonXZ(List<double[]> poly, double x, double z) {
        if (poly == null || poly.size() < 3) return false;
        int n = poly.size();
        boolean inside = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = poly.get(i)[0], zi = poly.get(i)[2];
            double xj = poly.get(j)[0], zj = poly.get(j)[2];
            if ((zi > z) != (zj > z) && x < (xj - xi) * (z - zi) / (zj - zi + 1e-12) + xi) {
                inside = !inside;
            }
        }
        return inside;
    }

    static CrowdData.Emitter findAt(List<CrowdData.Emitter> rows, String dim, double x, double z) {
        if (rows == null || rows.isEmpty() || dim == null) return null;
        if (rows == PathBranches.activeEmitters()) {
            List<DistrictBox> boxes = cachedDistrictBoxes(rows, dim);
            for (int i = 0, n = boxes.size(); i < n; i++) {
                DistrictBox box = boxes.get(i);
                if (box.emitter.enabled && box.contains(x, z)) return box.emitter;
            }
            return null;
        }
        for (CrowdData.Emitter row : rows) {
            if (isJurisdiction(row) && row.enabled && row.subLevel == null && dim.equals(row.dim) && containsXZ(row, x, z)) {
                return row;
            }
        }
        return null;
    }

    static CrowdData.Emitter findAtAnyEnabled(List<CrowdData.Emitter> rows, String dim, double x, double z) {
        if (rows == null || rows.isEmpty() || dim == null) return null;
        if (rows == PathBranches.activeEmitters()) {
            List<DistrictBox> boxes = cachedDistrictBoxes(rows, dim);
            for (int i = 0, n = boxes.size(); i < n; i++) {
                DistrictBox box = boxes.get(i);
                if (box.contains(x, z)) return box.emitter;
            }
            return null;
        }
        for (CrowdData.Emitter row : rows) {
            if (isJurisdiction(row) && row.subLevel == null && dim.equals(row.dim) && containsXZIgnoreEnabled(row, x, z)) {
                return row;
            }
        }
        return null;
    }

    /**
     * Ray-intersects against all districts' vertical boundary walls in (dim) so DistrictTool can select/delete
     * districts cleanly even when aiming at the translucent energy wall from outside or looking at the sky.
     */
    static CrowdData.Emitter rayHitDistrict(List<CrowdData.Emitter> rows, String dim,
                                            double ox, double oy, double oz,
                                            double dx, double dy, double dz, double maxDist) {
        if (rows == null || dim == null) return null;
        double bestT = maxDist;
        CrowdData.Emitter best = null;
        for (CrowdData.Emitter row : rows) {
            if (!isJurisdiction(row) || row.subLevel != null || !dim.equals(row.dim)
                    || row.polygon == null || row.polygon.size() < 3) continue;
            List<double[]> poly = row.polygon;
            int n = poly.size();
            for (int i = 0; i < n; i++) {
                double[] a = poly.get(i);
                double[] b = poly.get((i + 1) % n);
                double ex = b[0] - a[0], ez = b[2] - a[2];
                double denom = dx * ez - dz * ex;
                if (Math.abs(denom) < 1e-8) continue;
                double qpx = a[0] - ox, qpz = a[2] - oz;
                double t = (qpx * ez - qpz * ex) / denom;
                double u = (qpx * dz - qpz * dx) / denom;
                if (t > 0.05 && t < bestT && u >= -1e-4 && u <= 1.0 + 1e-4) {
                    bestT = t;
                    best = row;
                }
            }
        }
        return best;
    }

    private static double orient2D(double ax, double az, double bx, double bz, double cx, double cz) {
        return (bx - ax) * (cz - az) - (bz - az) * (cx - ax);
    }

    private static boolean onSegment2D(double ax, double az, double bx, double bz, double px, double pz) {
        return px >= Math.min(ax, bx) - 1e-6 && px <= Math.max(ax, bx) + 1e-6
                && pz >= Math.min(az, bz) - 1e-6 && pz <= Math.max(az, bz) + 1e-6;
    }

    static boolean segmentsIntersect2D(double ax, double az, double bx, double bz,
                                       double cx, double cz, double dx, double dz) {
        double o1 = orient2D(ax, az, bx, bz, cx, cz);
        double o2 = orient2D(ax, az, bx, bz, dx, dz);
        double o3 = orient2D(cx, cz, dx, dz, ax, az);
        double o4 = orient2D(cx, cz, dx, dz, bx, bz);
        if (((o1 > 1e-7 && o2 < -1e-7) || (o1 < -1e-7 && o2 > 1e-7))
                && ((o3 > 1e-7 && o4 < -1e-7) || (o3 < -1e-7 && o4 > 1e-7))) {
            return true;
        }
        if (Math.abs(o1) <= 1e-7 && onSegment2D(ax, az, bx, bz, cx, cz)) return true;
        if (Math.abs(o2) <= 1e-7 && onSegment2D(ax, az, bx, bz, dx, dz)) return true;
        if (Math.abs(o3) <= 1e-7 && onSegment2D(cx, cz, dx, dz, ax, az)) return true;
        return Math.abs(o4) <= 1e-7 && onSegment2D(cx, cz, dx, dz, bx, bz);
    }

    /** True if segment (p0 -> p1) enters or crosses any existing district in (dim). */
    static boolean segmentCrossesAny(List<CrowdData.Emitter> rows, String dim,
                                     double[] p0, double[] p1, String excludeId) {
        if (rows == null || dim == null || p0 == null || p1 == null) return false;
        double mx = (p0[0] + p1[0]) * 0.5, mz = (p0[2] + p1[2]) * 0.5;
        for (CrowdData.Emitter row : rows) {
            if (!isJurisdiction(row) || row.subLevel != null || !dim.equals(row.dim)
                    || row.polygon == null || row.polygon.size() < 3) continue;
            if (excludeId != null && excludeId.equals(row.id)) continue;
            if (pointInPolygonXZ(row.polygon, p1[0], p1[2]) || pointInPolygonXZ(row.polygon, mx, mz)) return true;
            int n = row.polygon.size();
            for (int i = 0; i < n; i++) {
                double[] a = row.polygon.get(i), b = row.polygon.get((i + 1) % n);
                if (segmentsIntersect2D(p0[0], p0[2], p1[0], p1[2], a[0], a[2], b[0], b[2])) return true;
            }
        }
        return false;
    }

    /** True if candidate polygon overlaps, touches inside, contains, or is contained inside any existing district. */
    static boolean overlapsAny(List<CrowdData.Emitter> rows, String dim, List<double[]> poly, String excludeId) {
        if (rows == null || dim == null || poly == null || poly.size() < 3) return false;
        double cMinX = Double.POSITIVE_INFINITY, cMaxX = Double.NEGATIVE_INFINITY;
        double cMinZ = Double.POSITIVE_INFINITY, cMaxZ = Double.NEGATIVE_INFINITY;
        double cx = 0, cz = 0;
        for (double[] p : poly) {
            cMinX = Math.min(cMinX, p[0]); cMaxX = Math.max(cMaxX, p[0]);
            cMinZ = Math.min(cMinZ, p[2]); cMaxZ = Math.max(cMaxZ, p[2]);
            cx += p[0]; cz += p[2];
        }
        cx /= poly.size(); cz /= poly.size();
        for (CrowdData.Emitter row : rows) {
            if (!isJurisdiction(row) || row.subLevel != null || !dim.equals(row.dim)
                    || row.polygon == null || row.polygon.size() < 3) continue;
            if (excludeId != null && excludeId.equals(row.id)) continue;
            List<double[]> other = row.polygon;
            double oMinX = Double.POSITIVE_INFINITY, oMaxX = Double.NEGATIVE_INFINITY;
            double oMinZ = Double.POSITIVE_INFINITY, oMaxZ = Double.NEGATIVE_INFINITY;
            double ox = 0, oz = 0;
            for (double[] p : other) {
                oMinX = Math.min(oMinX, p[0]); oMaxX = Math.max(oMaxX, p[0]);
                oMinZ = Math.min(oMinZ, p[2]); oMaxZ = Math.max(oMaxZ, p[2]);
                ox += p[0]; oz += p[2];
            }
            if (cMaxX < oMinX - 1e-6 || oMaxX < cMinX - 1e-6 || cMaxZ < oMinZ - 1e-6 || oMaxZ < cMinZ - 1e-6) continue;
            ox /= other.size(); oz /= other.size();
            if (pointInPolygonXZ(other, cx, cz) || pointInPolygonXZ(poly, ox, oz)) return true;
            for (double[] p : poly) {
                if (pointInPolygonXZ(other, p[0], p[2])) return true;
            }
            for (double[] p : other) {
                if (pointInPolygonXZ(poly, p[0], p[2])) return true;
            }
            int pn = poly.size(), on = other.size();
            for (int i = 0; i < pn; i++) {
                double[] a = poly.get(i), b = poly.get((i + 1) % pn);
                if (pointInPolygonXZ(other, (a[0] + b[0]) * 0.5, (a[2] + b[2]) * 0.5)) return true;
                for (int j = 0; j < on; j++) {
                    double[] c = other.get(j), d = other.get((j + 1) % on);
                    if (segmentsIntersect2D(a[0], a[2], b[0], b[2], c[0], c[2], d[0], d[2])) return true;
                }
            }
        }
        return false;
    }

    /** Cleans up district-armed spawn points when a district is deleted: unbinds layout-covered ones, removes standalone ones. */
    static void cleanupRemovedDistrictSpawns(List<CrowdData.Emitter> rows, CrowdData.Emitter deleted) {
        if (rows == null || deleted == null || !isJurisdiction(deleted) || deleted.polygon == null) return;
        String dim = deleted.dim == null || deleted.dim.isBlank() ? "minecraft:overworld" : deleted.dim;
        var it = rows.iterator();
        while (it.hasNext()) {
            CrowdData.Emitter row = it.next();
            if (!isDistrictArmedSpawn(row) || row.a == null) continue;
            String rDim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
            if (!dim.equals(rDim) || !pointInPolygonXZ(deleted.polygon, row.a[0], row.a[2])) continue;
            if (coveredByNormalLayout(rows, row)) {
                row.spawnTarget = null;
            } else {
                it.remove();
            }
        }
    }

    static CrowdData.Emitter findForEmitter(List<CrowdData.Emitter> rows, CrowdData.Emitter emitter, double x, double z) {
        if (emitter == null) return null;
        if (isJurisdiction(emitter)) return emitter;
        if (rows == PathBranches.activeEmitters()) {
            CrowdData.Emitter bridged = bridgeDistrict(rows, emitter);
            if (bridged != null) return bridged;
        } else if (InfoPoints.isSpawn(emitter)) {
            CrowdData.Emitter owned = independentSpawnDistrict(rows, emitter);
            if (owned != null) return owned;
        } else if (!InfoPoints.isPoint(emitter)) {
            CrowdData.Emitter owned = governingDistrict(rows, PathBranches.owner(emitter));
            if (owned != null) return owned;
        }
        String dim = emitter.dim == null || emitter.dim.isBlank() ? "minecraft:overworld" : emitter.dim;
        CrowdData.Emitter direct = findAt(rows, dim, x, z);
        if (direct != null) return direct;
        double[] anchor = layoutAnchorXZ(emitter);
        return findAt(rows, dim, anchor[0], anchor[1]);
    }

    static String scopeKey(List<CrowdData.Emitter> rows, CrowdData.Emitter emitter, double x, double z) {
        if (emitter == null) return null;
        CrowdData.Emitter j = findForEmitter(rows, emitter, x, z);
        if (rows == PathBranches.activeEmitters()) {
            BridgeCache cache = bridgeCache(rows);
            if (j != null) {
                String cached = cache.districtScopeKeys.get(j);
                if (cached == null) {
                    String dim = emitter.dim == null || emitter.dim.isBlank() ? "minecraft:overworld" : emitter.dim;
                    cached = "jurisdiction:" + dim + ":" + j.id;
                    cache.districtScopeKeys.put(j, cached);
                }
                return cached;
            }
            String cached = cache.layoutScopeKeys.get(emitter);
            if (cached == null) {
                String dim = emitter.dim == null || emitter.dim.isBlank() ? "minecraft:overworld" : emitter.dim;
                cached = "layout:" + dim + ":" + emitter.id;
                cache.layoutScopeKeys.put(emitter, cached);
            }
            return cached;
        }
        String dim = emitter.dim == null || emitter.dim.isBlank() ? "minecraft:overworld" : emitter.dim;
        if (j != null) return "jurisdiction:" + dim + ":" + j.id;
        return "layout:" + dim + ":" + emitter.id;
    }

    static boolean isJurisdictionScope(String scope) {
        return scope != null && scope.startsWith("jurisdiction:");
    }

    // -------------------------------------------------------------------------
    // District Governance: internal paths, areas, diffusers & free spawn points
    // -------------------------------------------------------------------------

    static boolean isGovernableLayout(CrowdData.Emitter row) {
        return row != null && row.subLevel == null
                && !InfoPoints.isPoint(row) && !isJurisdiction(row)
                && !SoundDeviceData.isSoundDevice(row)
                && !NodeGeometry.openBoundary(row) && !NodeGeometry.inverted(row)
                && PathBranches.owner(row) == row
                && (DiffuserData.isDiffuser(row) || row.isLine() || "region".equals(row.type));
    }

    static double[] layoutAnchorXZ(CrowdData.Emitter row) {
        if (row == null) return new double[]{0, 0};
        if (DiffuserData.isDiffuser(row) || InfoPoints.isPoint(row)) {
            return row.a != null ? new double[]{row.a[0], row.a[2]} : new double[]{0, 0};
        }
        List<double[]> pts = row.isLine() ? row.path : row.polygon;
        if (pts != null && !pts.isEmpty()) {
            double sx = 0, sz = 0;
            for (double[] p : pts) {
                sx += p[0];
                sz += p[2];
            }
            return new double[]{sx / pts.size(), sz / pts.size()};
        }
        if (row.a != null && row.b != null) {
            return new double[]{(row.a[0] + row.b[0]) * 0.5, (row.a[2] + row.b[2]) * 0.5};
        }
        return row.a != null ? new double[]{row.a[0], row.a[2]} : new double[]{0, 0};
    }

    static boolean containsLayout(CrowdData.Emitter district, CrowdData.Emitter layout) {
        return containsLayout(district, layout, false);
    }

    static boolean containsLayout(CrowdData.Emitter district, CrowdData.Emitter layout, boolean ignoreDistrictEnabled) {
        if (!isJurisdiction(district) || !isGovernableLayout(layout)) return false;
        if (!ignoreDistrictEnabled && !district.enabled) return false;
        String dDim = district.dim == null || district.dim.isBlank() ? "minecraft:overworld" : district.dim;
        String lDim = layout.dim == null || layout.dim.isBlank() ? "minecraft:overworld" : layout.dim;
        if (!dDim.equals(lDim)) return false;
        double[] anchor = layoutAnchorXZ(layout);
        if (pointInPolygonXZ(district.polygon, anchor[0], anchor[1])) return true;
        if (layout.a != null && pointInPolygonXZ(district.polygon, layout.a[0], layout.a[2])) return true;
        List<double[]> pts = layout.isLine() ? layout.path : layout.polygon;
        if (pts != null && !pts.isEmpty()) {
            double[] mid = pts.get(pts.size() / 2);
            if (pointInPolygonXZ(district.polygon, mid[0], mid[2])) return true;
        }
        return false;
    }

    static CrowdData.Emitter governingDistrict(List<CrowdData.Emitter> rows, CrowdData.Emitter layout) {
        if (rows == null || !isGovernableLayout(layout)) return null;
        for (CrowdData.Emitter row : rows) {
            if (isJurisdiction(row) && row.enabled && containsLayout(row, layout, false)) {
                return row;
            }
        }
        return null;
    }

    static List<CrowdData.Emitter> governedLayouts(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !isJurisdiction(district)) return List.of();
        var list = new ArrayList<CrowdData.Emitter>();
        for (CrowdData.Emitter row : rows) {
            if (containsLayout(district, row, true)) list.add(row);
        }
        list.sort(Comparator.comparing(r -> r.id == null ? "" : r.id));
        return list;
    }

    /** True if the spawn point is covered by any normal path/region/diffuser (without calling CrowdRoster.requested). */
    static boolean coveredByNormalLayout(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        if (rows == null || point == null || !InfoPoints.isPoint(point)) return false;
        for (CrowdData.Emitter layout : rows) {
            if (!isGovernableLayout(layout)) continue;
            boolean diffuser = DiffuserData.isDiffuser(layout);
            if (!layout.enabled && !(diffuser && Boolean.TRUE.equals(layout.redstoneControlled))) continue;
            if (InfoPoints.containsGeometry(point, layout)) return true;
        }
        return false;
    }

    static boolean isDistrictArmedSpawn(CrowdData.Emitter point) {
        return InfoPoints.isSpawn(point) && point.spawnTarget != null
                && point.spawnTarget.startsWith(DISTRICT_TEAM_PREFIX);
    }

    static int districtArmedTeamNumber(CrowdData.Emitter point) {
        if (!isDistrictArmedSpawn(point)) return -1;
        try {
            return Integer.parseInt(point.spawnTarget.substring(DISTRICT_TEAM_PREFIX.length()).trim());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    /** Returns the enabled district governing a district-armed spawn point (works even if placed atop a path/area). */
    static CrowdData.Emitter districtArmedDistrict(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        if (rows == null || !isDistrictArmedSpawn(point) || !point.enabled || point.subLevel != null || point.a == null) {
            return null;
        }
        String dim = point.dim == null || point.dim.isBlank() ? "minecraft:overworld" : point.dim;
        CrowdData.Emitter d = findAt(rows, dim, point.a[0], point.a[2]);
        if (d == null || CrowdTeams.of(d).isEmpty()) return null;
        return d;
    }

    /** Resolves the bound district armed squad for a spawn point, or null if invalid/missing. */
    static CrowdTeams.Team districtArmedTeam(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        CrowdData.Emitter d = districtArmedDistrict(rows, point);
        if (d == null) return null;
        List<CrowdTeams.Team> teams = CrowdTeams.of(d);
        if (teams.isEmpty()) return null;
        int want = districtArmedTeamNumber(point);
        if (want > 0) {
            for (int i = 0; i < teams.size(); i++) {
                CrowdTeams.Team t = teams.get(i);
                int num = t.byObject() ? CrowdTeams.numberOf(teams, t) : (i + 1);
                if (num == want) return t;
            }
            return null;
        }
        return Compat1201.first(teams);
    }

    static List<CrowdData.Emitter> armedSpawnPoints(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !isJurisdiction(district) || district.polygon == null) return List.of();
        String dim = district.dim == null || district.dim.isBlank() ? "minecraft:overworld" : district.dim;
        var list = new ArrayList<CrowdData.Emitter>();
        for (CrowdData.Emitter row : rows) {
            if (!isDistrictArmedSpawn(row) || row.subLevel != null || row.a == null) continue;
            String rDim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
            if (!dim.equals(rDim)) continue;
            if (pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) list.add(row);
        }
        list.sort(Comparator.comparing(r -> r.id == null ? "" : r.id));
        return list;
    }

    static List<CrowdData.Emitter> allSpawnPointsInDistrict(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !isJurisdiction(district) || district.polygon == null) return List.of();
        String dim = district.dim == null || district.dim.isBlank() ? "minecraft:overworld" : district.dim;
        var list = new ArrayList<CrowdData.Emitter>();
        for (CrowdData.Emitter row : rows) {
            if (!InfoPoints.isSpawn(row) || row.subLevel != null || row.a == null) continue;
            String rDim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
            if (!dim.equals(rDim)) continue;
            if (pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) list.add(row);
        }
        list.sort(Comparator.comparing(r -> r.id == null ? "" : r.id));
        return list;
    }

    static int countBoundSpawns(List<CrowdData.Emitter> rows, CrowdData.Emitter district, int teamNumber) {
        int count = 0;
        for (CrowdData.Emitter pt : armedSpawnPoints(rows, district)) {
            if (pt.enabled && districtArmedTeamNumber(pt) == teamNumber) count++;
        }
        return count;
    }

    /** Returns the enabled district governing this free spawn point, or null if not a free spawn point. */
    static CrowdData.Emitter freeSpawnDistrict(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        if (rows == null || point == null || !InfoPoints.isSpawn(point) || !point.enabled || point.subLevel != null || point.a == null) {
            return null;
        }
        if (isDistrictArmedSpawn(point)) return null;
        if (coveredByNormalLayout(rows, point)) return null;
        String dim = point.dim == null || point.dim.isBlank() ? "minecraft:overworld" : point.dim;
        return findAt(rows, dim, point.a[0], point.a[2]);
    }

    static boolean isFreeSpawnPoint(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        return freeSpawnDistrict(rows, point) != null;
    }

    /** True for any spawn point running independently under a district (free civilian spawn OR district armed spawn). */
    static CrowdData.Emitter independentSpawnDistrict(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        if (rows == null || point == null || !InfoPoints.isSpawn(point)) return null;
        if (rows == PathBranches.activeEmitters()) {
            return bridgeDistrict(rows, point);
        }
        CrowdData.Emitter armed = districtArmedDistrict(rows, point);
        if (armed != null) return armed;
        return freeSpawnDistrict(rows, point);
    }

    private static CrowdData.Emitter computeIndependentSpawnDistrict(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        CrowdData.Emitter armed = districtArmedDistrict(rows, point);
        if (armed != null) return armed;
        return freeSpawnDistrict(rows, point);
    }

    static boolean isIndependentSpawnPoint(List<CrowdData.Emitter> rows, CrowdData.Emitter point) {
        return independentSpawnDistrict(rows, point) != null;
    }

    static List<CrowdData.Emitter> freeSpawnPoints(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !isJurisdiction(district)) return List.of();
        if (rows == PathBranches.activeEmitters()) {
            BridgeCache cache = bridgeCache(rows);
            List<CrowdData.Emitter> cached = cache.freeSpawnsByDistrict.get(district);
            if (cached != null) return cached;
            List<CrowdData.Emitter> built = computeFreeSpawnPoints(rows, district);
            cache.freeSpawnsByDistrict.put(district, built);
            return built;
        }
        return computeFreeSpawnPoints(rows, district);
    }

    private static List<CrowdData.Emitter> computeFreeSpawnPoints(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        String dim = district.dim == null || district.dim.isBlank() ? "minecraft:overworld" : district.dim;
        var list = new ArrayList<CrowdData.Emitter>();
        for (CrowdData.Emitter row : rows) {
            if (!InfoPoints.isSpawn(row) || !row.enabled || row.subLevel != null || row.a == null) continue;
            if (isDistrictArmedSpawn(row)) continue;
            String rDim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
            if (!dim.equals(rDim)) continue;
            if (!pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) continue;
            if (!coveredByNormalLayout(rows, row)) list.add(row);
        }
        list.sort(Comparator.comparing(r -> r.id == null ? "" : r.id));
        return list.isEmpty() ? List.of() : list;
    }

    static int freeSpawnQuota(List<CrowdData.Emitter> rows, CrowdData.Emitter spawnPoint) {
        if (rows == null || spawnPoint == null || !InfoPoints.isSpawn(spawnPoint) || !spawnPoint.enabled) return 0;
        if (rows == PathBranches.activeEmitters()) {
            BridgeCache cache = bridgeCache(rows);
            Integer cached = cache.freeSpawnQuotaCache.get(spawnPoint);
            if (cached != null) return cached;
            int quota = computeFreeSpawnQuota(rows, spawnPoint);
            cache.freeSpawnQuotaCache.put(spawnPoint, quota);
            return quota;
        }
        return computeFreeSpawnQuota(rows, spawnPoint);
    }

    private static int computeFreeSpawnQuota(List<CrowdData.Emitter> rows, CrowdData.Emitter spawnPoint) {
        CrowdData.Emitter district = freeSpawnDistrict(rows, spawnPoint);
        if (district == null) return 0;
        int budget = freeSpawnPopulation(district);
        if (budget <= 0) return 0;
        List<CrowdData.Emitter> points = freeSpawnPoints(rows, district);
        if (points.isEmpty()) return 0;
        Map<CrowdData.Emitter, Integer> alloc = distributeProportional(points, budget,
                pt -> Math.max(1, InfoPoints.spawnCount(pt)));
        return alloc.getOrDefault(spawnPoint, 0);
    }

    /**
     * Universal Bridge & Cap Governance:
     * Does NOT hijack or overwrite internal layout populations when total <= district cap (default 1000).
     * Only proportionally caps layouts if the sum of internal layouts + free spawns hits the district population wall.
     */
    static int governedCount(List<CrowdData.Emitter> rows, CrowdData.Emitter layout, int rawRequested) {
        if (rows == null || layout == null) return rawRequested;
        if (!layout.enabled) return 0;
        boolean useCache = rows == PathBranches.activeEmitters();
        CrowdData.Emitter district = useCache ? bridgeDistrict(rows, layout) : governingDistrict(rows, layout);
        if (district == null) return rawRequested;
        int cap = totalPopulation(district);
        if (cap <= 0) return 0;

        List<CrowdData.Emitter> allGoverned;
        if (useCache) {
            BridgeCache cache = bridgeCache(rows);
            allGoverned = cache.governedLayoutsByDistrict.get(district);
            if (allGoverned == null) {
                allGoverned = governedLayouts(rows, district);
                cache.governedLayoutsByDistrict.put(district, allGoverned);
            }
        } else {
            allGoverned = governedLayouts(rows, district);
        }

        // Fast-path cached governance allocation keyed by (district, dynamic enabled/raw signature)
        if (useCache) {
            BridgeCache cache = bridgeCache(rows);
            long dynSig = 17L * cap + 31L * freeSpawnPopulation(district);
            for (int i = 0, n = allGoverned.size(); i < n; i++) {
                CrowdData.Emitter cand = allGoverned.get(i);
                dynSig = dynSig * 31L + (cand.enabled ? 1L : 0L) + (DiffuserData.isDiffuser(cand) ? cand.redstonePower * 7L : 0L);
            }
            Long prevSig = cache.districtGovSig.get(district);
            Map<CrowdData.Emitter, Integer> prevAlloc = cache.districtGovAlloc.get(district);
            if (prevSig != null && prevSig == dynSig && prevAlloc != null) {
                Integer capped = prevAlloc.get(layout);
                return capped != null ? capped : rawRequested;
            }
            List<CrowdData.Emitter> freePts = freeSpawnPoints(rows, district);
            int freeUsed = freePts.isEmpty() ? 0 : Math.min(cap, freeSpawnPopulation(district));
            int layoutPool = Math.max(0, cap - freeUsed);
            Map<CrowdData.Emitter, Integer> computed = computeDistrictGovAlloc(allGoverned, layoutPool);
            cache.districtGovSig.put(district, dynSig);
            cache.districtGovAlloc.put(district, computed);
            Integer capped = computed.get(layout);
            return capped != null ? capped : rawRequested;
        }

        List<CrowdData.Emitter> freePts = freeSpawnPoints(rows, district);
        int freeUsed = freePts.isEmpty() ? 0 : Math.min(cap, freeSpawnPopulation(district));
        int layoutPool = Math.max(0, cap - freeUsed);
        if (layoutPool <= 0) return 0;
        Map<CrowdData.Emitter, Integer> computed = computeDistrictGovAlloc(allGoverned, layoutPool);
        Integer capped = computed.get(layout);
        return capped != null ? capped : rawRequested;
    }

    private static Map<CrowdData.Emitter, Integer> computeDistrictGovAlloc(
            List<CrowdData.Emitter> allGoverned, int layoutPool) {
        if (layoutPool <= 0) {
            Map<CrowdData.Emitter, Integer> zero = new IdentityHashMap<>(allGoverned.size());
            for (CrowdData.Emitter m : allGoverned) zero.put(m, 0);
            return zero;
        }
        List<CrowdData.Emitter> members = new ArrayList<>(allGoverned.size());
        long sumRaw = 0;
        for (int i = 0, n = allGoverned.size(); i < n; i++) {
            CrowdData.Emitter candidate = allGoverned.get(i);
            if (!candidate.enabled) continue;
            members.add(candidate);
            sumRaw += Math.max(0, CrowdRoster.rawRequested(candidate));
        }
        if (members.isEmpty()) return Map.of();
        // Below the district population wall: empty map sentinel means every enabled layout keeps its own rawRequested!
        if (sumRaw <= layoutPool) return Map.of();

        long totalFormations = 0;
        Map<CrowdData.Emitter, Integer> formations = new IdentityHashMap<>(members.size());
        Map<CrowdData.Emitter, Integer> weights = new IdentityHashMap<>(members.size());
        for (CrowdData.Emitter m : members) {
            int fm = CrowdRoster.rawFormationCount(m);
            int raw = Math.max(0, CrowdRoster.rawRequested(m));
            formations.put(m, fm);
            totalFormations += fm;
            weights.put(m, Math.max(0, raw - fm));
        }
        Map<CrowdData.Emitter, Integer> result = new IdentityHashMap<>(members.size());
        int reservedBudget = (int) Math.min(layoutPool, totalFormations);
        if (reservedBudget > 0 && totalFormations > 0) {
            Map<CrowdData.Emitter, Integer> fmAlloc = distributeProportional(members, reservedBudget,
                    m -> formations.getOrDefault(m, 0));
            fmAlloc.forEach((k, v) -> result.merge(k, v, Integer::sum));
        }
        int ambientBudget = Math.max(0, layoutPool - reservedBudget);
        if (ambientBudget > 0) {
            Map<CrowdData.Emitter, Integer> ambAlloc = distributeProportional(members, ambientBudget,
                    m -> weights.getOrDefault(m, 0));
            ambAlloc.forEach((k, v) -> result.merge(k, v, Integer::sum));
        }
        for (CrowdData.Emitter m : members) result.putIfAbsent(m, 0);
        return result;
    }

    // -------------------------------------------------------------------------
    // Cached Universal Bridge (blurring path/area boundaries inside a district)
    // -------------------------------------------------------------------------
    private static final class BridgeCache {
        long revision = Long.MIN_VALUE;
        List<CrowdData.Emitter> rowsRef;
        final IdentityHashMap<CrowdData.Emitter, CrowdData.Emitter> layoutToDistrict = new IdentityHashMap<>();
        final IdentityHashMap<CrowdData.Emitter, double[]> districtAabb = new IdentityHashMap<>();
        final HashMap<String, List<InvertedZones.Zone>> invertedByDim = new HashMap<>();
        final HashMap<String, List<DistrictBox>> districtsByDim = new HashMap<>();
        final IdentityHashMap<CrowdData.Emitter, List<CrowdData.Emitter>> freeSpawnsByDistrict = new IdentityHashMap<>();
        final IdentityHashMap<CrowdData.Emitter, Integer> freeSpawnQuotaCache = new IdentityHashMap<>();
        final IdentityHashMap<CrowdData.Emitter, List<CrowdData.Emitter>> governedLayoutsByDistrict = new IdentityHashMap<>();
        final IdentityHashMap<CrowdData.Emitter, Long> districtGovSig = new IdentityHashMap<>();
        final IdentityHashMap<CrowdData.Emitter, Map<CrowdData.Emitter, Integer>> districtGovAlloc = new IdentityHashMap<>();
        final IdentityHashMap<CrowdData.Emitter, String> districtScopeKeys = new IdentityHashMap<>();
        final IdentityHashMap<CrowdData.Emitter, String> layoutScopeKeys = new IdentityHashMap<>();

        void clearAll() {
            layoutToDistrict.clear();
            districtAabb.clear();
            invertedByDim.clear();
            districtsByDim.clear();
            freeSpawnsByDistrict.clear();
            freeSpawnQuotaCache.clear();
            governedLayoutsByDistrict.clear();
            districtGovSig.clear();
            districtGovAlloc.clear();
            districtScopeKeys.clear();
            layoutScopeKeys.clear();
        }
    }
    private static final BridgeCache CLIENT_BRIDGE = new BridgeCache();
    private static final BridgeCache SERVER_BRIDGE = new BridgeCache();
    private static final CrowdData.Emitter NO_DISTRICT = new CrowdData.Emitter("__none__", "region");

    static void invalidateBridgeCache() {
        CLIENT_BRIDGE.revision = Long.MIN_VALUE;
        CLIENT_BRIDGE.rowsRef = null;
        CLIENT_BRIDGE.clearAll();
        mobBlockIndex = new MobBlockIndex(null, Map.of());
    }

    static void invalidateServerBridgeCache() {
        SERVER_BRIDGE.revision = Long.MIN_VALUE;
        SERVER_BRIDGE.rowsRef = null;
        SERVER_BRIDGE.clearAll();
        mobBlockIndex = new MobBlockIndex(null, Map.of());
    }

    private static BridgeCache bridgeCache() {
        return bridgeCache(PathBranches.activeEmitters());
    }

    private static BridgeCache bridgeCache(List<CrowdData.Emitter> rows) {
        boolean server = PathBranches.inServerScope();
        BridgeCache cache = server ? SERVER_BRIDGE : CLIENT_BRIDGE;
        long rev = PathBranches.activeRevision();
        if (cache.revision != rev || cache.rowsRef != rows) {
            cache.revision = rev;
            cache.rowsRef = rows;
            cache.clearAll();
        }
        return cache;
    }

    private static List<DistrictBox> cachedDistrictBoxes(List<CrowdData.Emitter> rows, String dim) {
        BridgeCache cache = bridgeCache(rows);
        List<DistrictBox> hit = cache.districtsByDim.get(dim);
        if (hit != null) return hit;
        List<DistrictBox> built = new ArrayList<>();
        for (int i = 0, n = rows.size(); i < n; i++) {
            CrowdData.Emitter row = rows.get(i);
            if (isJurisdiction(row) && row.subLevel == null && dim.equals(row.dim)
                    && row.polygon != null && row.polygon.size() >= 3) {
                built.add(boxOf(row));
            }
        }
        List<DistrictBox> stored = built.isEmpty() ? List.of() : built;
        cache.districtsByDim.put(dim, stored);
        return stored;
    }

    private static List<InvertedZones.Zone> cachedInvertedZones(List<CrowdData.Emitter> rows, String dim) {
        if (rows == null || rows.isEmpty()) return List.of();
        String key = dim == null || dim.isBlank() ? "minecraft:overworld" : dim;
        BridgeCache cache = bridgeCache(rows);
        List<InvertedZones.Zone> cached = cache.invertedByDim.get(key);
        if (cached != null) return cached;
        List<InvertedZones.Zone> built = InvertedZones.buildZones(key, rows);
        cache.invertedByDim.put(key, built);
        return built;
    }

    /** Fast O(1)-cached lookup of the enabled district bridging this layout or independent spawn point. */
    static CrowdData.Emitter bridgeDistrict(List<CrowdData.Emitter> rows, CrowdData.Emitter row) {
        if (rows == null || row == null || row.subLevel != null || isJurisdiction(row)) return null;
        BridgeCache cache = bridgeCache(rows);
        CrowdData.Emitter hit = cache.layoutToDistrict.get(row);
        if (hit != null) return hit == NO_DISTRICT ? null : hit;
        CrowdData.Emitter found;
        if (InfoPoints.isSpawn(row)) {
            found = computeIndependentSpawnDistrict(rows, row);
        } else if (InfoPoints.isPoint(row)) {
            found = row.a != null ? findAt(rows, row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim, row.a[0], row.a[2]) : null;
        } else {
            CrowdData.Emitter owner = PathBranches.owner(row);
            found = governingDistrict(rows, owner);
        }
        cache.layoutToDistrict.put(row, found == null ? NO_DISTRICT : found);
        return found;
    }

    private static double[] districtBounds(BridgeCache cache, CrowdData.Emitter district) {
        double[] b = cache.districtAabb.get(district);
        if (b != null) return b;
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        if (district.polygon != null) {
            for (double[] p : district.polygon) {
                minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
                minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
            }
        }
        b = new double[]{minX, minZ, maxX, maxZ};
        cache.districtAabb.put(district, b);
        return b;
    }

    /** True if (x, z) lies within the district polygon bridging row's paths, areas, and info points. */
    static boolean insideUniversalBridge(List<CrowdData.Emitter> rows, CrowdData.Emitter row, double x, double z, double radius) {
        CrowdData.Emitter district = bridgeDistrict(rows, row);
        if (district == null || !district.enabled || district.polygon == null || district.polygon.size() < 3) return false;
        BridgeCache cache = bridgeCache();
        double[] b = districtBounds(cache, district);
        double pad = Math.max(0.0, -radius);
        if (x < b[0] - pad || x > b[2] + pad || z < b[1] - pad || z > b[3] + pad) return false;
        if (!pointInPolygonXZ(district.polygon, x, z)) {
            return radius < 0 && CrowdBounds.edgeDistance(district.polygon, x, z) <= -radius;
        }
        return radius <= 0 || CrowdBounds.edgeDistance(district.polygon, x, z) >= Math.min(radius, 0.35);
    }

    private static Map<CrowdData.Emitter, Integer> distributeProportional(
            List<CrowdData.Emitter> items, int budget, java.util.function.ToIntFunction<CrowdData.Emitter> weightFn) {
        Map<CrowdData.Emitter, Integer> out = new IdentityHashMap<>();
        if (budget <= 0 || items.isEmpty()) return out;
        long totalWeight = 0;
        for (CrowdData.Emitter item : items) totalWeight += Math.max(0, weightFn.applyAsInt(item));
        if (totalWeight <= 0) return out;
        record Rem(CrowdData.Emitter row, long rem) {}
        List<Rem> remainders = new ArrayList<>(items.size());
        int used = 0;
        for (CrowdData.Emitter item : items) {
            int w = Math.max(0, weightFn.applyAsInt(item));
            if (w == 0) continue;
            long scaled = (long) budget * w;
            int share = (int) (scaled / totalWeight);
            long rem = scaled % totalWeight;
            if (share > 0) out.put(item, share);
            used += share;
            remainders.add(new Rem(item, rem));
        }
        remainders.sort(Comparator.comparingLong(Rem::rem).reversed()
                .thenComparing(r -> r.row.id == null ? "" : r.row.id));
        int left = Math.min(budget - used, remainders.size());
        for (int i = 0; i < left; i++) {
            out.merge(remainders.get(i).row, 1, Integer::sum);
        }
        return out;
    }

    /** Pushes the district's movement and diffuser settings onto all internal paths, areas, and diffusers. */
    static int syncGovernedSettings(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !isJurisdiction(district)) return 0;
        int updated = 0;
        double minSpd = CrowdSpeed.lower(district);
        double maxSpd = CrowdSpeed.upper(district);
        double spacing = Double.isFinite(district.spacing) ? Compat1201.clamp(district.spacing, 0.2, 5.0) : 1.0;
        double step = Double.isFinite(district.stepHeight) ? Compat1201.clamp(district.stepHeight, 0.0, 2.0) : 1.0;
        double diffRad = diffuserRadius(district);
        double diffDecay = Double.isFinite(district.diffuserDecay) ? Compat1201.clamp(district.diffuserDecay, 0.0, 4.0) : DiffuserData.RESET_DECAY;
        for (CrowdData.Emitter target : governedLayouts(rows, district)) {
            CrowdSpeed.setLower(target, minSpd);
            CrowdSpeed.setUpper(target, maxSpd);
            target.spacing = spacing;
            target.stepHeight = step;
            if (DiffuserData.isDiffuser(target)) {
                target.diffuserRadius = diffRad;
                target.diffuserDecay = diffDecay;
                DiffuserData.refresh(target);
            }
            updated++;
        }
        for (CrowdData.Emitter pt : armedSpawnPoints(rows, district)) {
            syncSpawnPointSettings(district, pt);
        }
        for (CrowdData.Emitter pt : freeSpawnPoints(rows, district)) {
            syncSpawnPointSettings(district, pt);
        }
        return updated;
    }

    static void syncSpawnPointSettings(CrowdData.Emitter district, CrowdData.Emitter point) {
        if (district == null || point == null) return;
        CrowdSpeed.setLower(point, CrowdSpeed.lower(district));
        CrowdSpeed.setUpper(point, CrowdSpeed.upper(district));
        point.spacing = Double.isFinite(district.spacing) ? Compat1201.clamp(district.spacing, 0.2, 5.0) : 1.0;
        point.stepHeight = Double.isFinite(district.stepHeight) ? Compat1201.clamp(district.stepHeight, 0.0, 2.0) : 1.0;
        point.ground = true;
    }

    /** Initializes a newly created district without hijacking existing layouts' counts or speeds. */
    static void takeoverOnCreate(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !isJurisdiction(district)) return;
        List<CrowdData.Emitter> layouts = governedLayouts(rows, district);
        int sumPop = 0;
        CrowdData.Emitter sampleDiffuser = null;
        for (CrowdData.Emitter l : layouts) {
            if (l.enabled) sumPop += Math.max(0, CrowdRoster.rawRequested(l));
            if (sampleDiffuser == null && DiffuserData.isDiffuser(l)) sampleDiffuser = l;
        }
        List<CrowdData.Emitter> freePts = freeSpawnPoints(rows, district);
        int freeSum = 0;
        for (CrowdData.Emitter pt : freePts) freeSum += Math.max(1, InfoPoints.spawnCount(pt));
        int total = sumPop + freeSum;
        setTotalPopulation(district, Math.max(DEFAULT_TOTAL_POP, total));
        setFreeSpawnPopulation(district, freeSum > 0 ? freeSum : Math.min(totalPopulation(district), DEFAULT_FREE_POP));
        if (!layouts.isEmpty()) {
            CrowdData.Emitter first = Compat1201.first(layouts);
            CrowdSpeed.setLower(district, CrowdSpeed.lower(first));
            CrowdSpeed.setUpper(district, CrowdSpeed.upper(first));
            district.spacing = first.spacing;
            district.stepHeight = first.stepHeight;
        }
        if (sampleDiffuser != null) {
            setDiffuserRadius(district, sampleDiffuser.diffuserRadius);
            district.diffuserDecay = sampleDiffuser.diffuserDecay;
        }
    }

    // -------------------------------------------------------------------------
    // Armed Forces (武装力量) single-group listing & drag-and-drop assignment
    // -------------------------------------------------------------------------

    static boolean hasEquipment(CrowdLoadouts.Profile profile) {
        if (profile == null || profile.rows() == null) return false;
        for (var slotRow : profile.rows()) {
            if (slotRow == null) continue;
            for (var choice : slotRow) {
                if (choice != null && !choice.empty() && choice.percent() > 0) return true;
            }
        }
        return false;
    }

    /**
     * Recognizes ALL grouped squads inside the district by default:
     * 1) District's own unassigned / spawn-bound squads (source == district)
     * 2) Every existing group inside all governed paths & areas in this district (source == layout)
     */
    static List<ArmedGroupEntry> collectArmedGroups(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !isJurisdiction(district)) return List.of();
        var list = new ArrayList<ArmedGroupEntry>();
        addGroupsFrom(district, list);
        for (CrowdData.Emitter layout : governedLayouts(rows, district)) {
            if (DiffuserData.isDiffuser(layout)) continue;
            addGroupsFrom(layout, list);
        }
        return list;
    }

    static int teamNumber(CrowdData.Emitter owner, CrowdTeams.Team team, int fallbackIndex) {
        if (owner == null || team == null) return fallbackIndex + 1;
        List<CrowdTeams.Team> all = CrowdTeams.of(owner);
        return team.byObject() ? CrowdTeams.numberOf(all, team) : (fallbackIndex + 1);
    }

    /**
     * Overwrites/binds an existing spawn point to spawn a district armed squad directly (zero path/area mutation).
     * Always defaults to STANDARD patrol mode, clears any stale waypoint route, and syncs district movement settings.
     */
    static boolean bindSpawnPointToSquad(CrowdData.Emitter district, CrowdTeams.Team team, int teamIndex, CrowdData.Emitter spawnPoint) {
        if (!isJurisdiction(district) || team == null || !InfoPoints.isSpawn(spawnPoint)) return false;
        int num = teamNumber(district, team, teamIndex);
        spawnPoint.spawnTarget = DISTRICT_TEAM_PREFIX + num;
        spawnPoint.appearance = "entity";
        spawnPoint.enabled = true;
        spawnPoint.spawnMode = InfoPoints.SpawnMode.STANDARD.key();
        spawnPoint.waypointChain = null;
        spawnPoint.spawnCount = 1;
        syncSpawnPointSettings(district, spawnPoint);
        return true;
    }

    /** Creates a new dedicated spawn point inside the district directly bound to a district armed squad. */
    static CrowdData.Emitter createArmedSpawnPoint(CrowdData.Emitter district, CrowdTeams.Team team, int teamIndex,
                                                   double x, double y, double z) {
        if (!isJurisdiction(district) || team == null || !pointInPolygonXZ(district.polygon, x, z)) return null;
        String dim = district.dim == null || district.dim.isBlank() ? "minecraft:overworld" : district.dim;
        CrowdData.Emitter pt = InfoPoints.create(dim, new net.minecraft.world.phys.Vec3(x, y, z));
        pt.pointType = InfoPoints.Type.SPAWN.key();
        pt.spawnMode = InfoPoints.SpawnMode.STANDARD.key();
        pt.spawnCount = 1;
        pt.pointYaw = 0d;
        pt.ground = true;
        bindSpawnPointToSquad(district, team, teamIndex, pt);
        return pt;
    }

    private static void addGroupsFrom(CrowdData.Emitter owner, List<ArmedGroupEntry> out) {
        List<CrowdTeams.Team> teams = CrowdTeams.of(owner);
        if (teams.isEmpty()) return;
        for (int i = 0; i < teams.size(); i++) {
            CrowdTeams.Team team = teams.get(i);
            if (team == null) continue;
            int members = team.byObject() ? team.copiesCount() * team.sizePerCopy() : team.members();
            String label;
            if (team.byObject()) {
                int num = CrowdTeams.numberOf(teams, team);
                label = team.id() != null && !team.id().isBlank() ? team.id() : "组 " + num;
            } else {
                label = "组 " + (i + 1);
            }
            boolean armed = team.hasAnyEquipment();
            out.add(new ArmedGroupEntry(owner, team, i, label, members, armed));
        }
    }

    /**
     * Adds a copy of the dragged armed-force group onto targetLayout (a path or area).
     * Copies any missing MobWeight entries referenced by the team so models resolve cleanly.
     */
    static boolean assignArmedGroup(CrowdData.Emitter source, CrowdTeams.Team team, CrowdData.Emitter target) {
        if (source == null || team == null || target == null) return false;
        if (source == target || DiffuserData.isDiffuser(target) || InfoPoints.isPoint(target) || isJurisdiction(target)) {
            return false;
        }
        List<CrowdTeams.Team> existing = new ArrayList<>(CrowdTeams.of(target));
        if (existing.size() >= CrowdTeams.MAX_GROUPS) return false;

        if (!team.byObject()) {
            CrowdTeams.Team copy = new CrowdTeams.Team(team.mode(), Compat1201.clamp(team.members(), 1, CrowdTeams.MAX_MEMBERS));
            existing.add(copy);
            if (!CrowdTeams.valid(existing)) return false;
            target.teams = List.copyOf(existing);
            return true;
        }

        List<CrowdData.Emitter.MobWeight> targetMobs = target.mobs == null
                ? new ArrayList<>() : new ArrayList<>(target.mobs);
        Set<CrowdTeams.ObjectKey> targetKeys = new HashSet<>();
        for (var m : targetMobs) {
            if (m != null) targetKeys.add(CrowdTeams.ObjectKey.of(m));
        }
        Set<CrowdTeams.ObjectKey> usedByOtherTeams = new HashSet<>();
        for (var t : existing) {
            if (t.byObject()) usedByOtherTeams.addAll(t.objects());
        }

        Map<CrowdTeams.ObjectKey, CrowdData.Emitter.MobWeight> sourceLookup = new HashMap<>();
        for (var m : CrowdRoster.mobRows(source)) {
            sourceLookup.put(CrowdTeams.ObjectKey.of(m), m);
        }
        if (source.mobs != null) {
            for (var m : source.mobs) {
                if (m != null) sourceLookup.putIfAbsent(CrowdTeams.ObjectKey.of(m), m);
            }
        }
        List<CrowdTeams.ObjectKey> assignedObjects = new ArrayList<>(team.objects().size());
        for (CrowdTeams.ObjectKey key : team.objects()) {
            CrowdData.Emitter.MobWeight srcMob = sourceLookup.get(key);
            if (usedByOtherTeams.contains(key) || targetKeys.contains(key)) {
                String newEntryId = UUID.randomUUID().toString();
                String mobId = srcMob != null ? srcMob.id : key.id();
                double weight = srcMob != null ? srcMob.weight : 1.0;
                String nbt = srcMob != null ? srcMob.nbt : "";
                String name = srcMob != null ? srcMob.name : "";
                CrowdData.Emitter.MobWeight cloned = new CrowdData.Emitter.MobWeight(mobId, weight, nbt, name);
                cloned.entryId = newEntryId;
                targetMobs.add(cloned);
                assignedObjects.add(CrowdTeams.ObjectKey.of(cloned));
            } else {
                CrowdData.Emitter.MobWeight cloned = srcMob != null
                        ? new CrowdData.Emitter.MobWeight(srcMob.id, srcMob.weight, srcMob.nbt, srcMob.name)
                        : new CrowdData.Emitter.MobWeight(key.id(), 1.0, "", "");
                cloned.entryId = srcMob != null && srcMob.entryId != null ? srcMob.entryId : UUID.randomUUID().toString();
                targetMobs.add(cloned);
                CrowdTeams.ObjectKey outKey = CrowdTeams.ObjectKey.of(cloned);
                targetKeys.add(outKey);
                assignedObjects.add(outKey);
            }
        }
        if (assignedObjects.isEmpty()) return false;

        int nextNumber = 1;
        Set<Integer> usedNums = new HashSet<>();
        Set<String> usedIds = new HashSet<>();
        for (var t : existing) {
            if (t.byObject()) {
                usedNums.add(CrowdTeams.numberOf(existing, t));
                if (t.id() != null) usedIds.add(t.id().toLowerCase(Locale.ROOT));
            }
        }
        while (usedNums.contains(nextNumber)) nextNumber++;
        String nextId = team.id();
        if (nextId != null && usedIds.contains(nextId.toLowerCase(Locale.ROOT))) {
            nextId = null;
        }
        List<CrowdTeams.CombatRole> clonedRoles = team.roles() != null && team.roles().size() == assignedObjects.size()
                ? java.util.Collections.unmodifiableList(new ArrayList<>(team.roles())) : null;
        List<CrowdLoadouts.Profile> clonedUnitEq = team.unitEquipment() != null && team.unitEquipment().size() == assignedObjects.size()
                ? java.util.Collections.unmodifiableList(new ArrayList<>(team.unitEquipment())) : null;
        CrowdTeams.Team copy = new CrowdTeams.Team(
                team.mode(), 0, List.copyOf(assignedObjects), nextNumber, nextId,
                team.copies(), team.size(), team.shares(), team.equipment(), team.mount(), team.spacing(),
                clonedRoles, clonedUnitEq);
        existing.add(copy);
        if (!CrowdTeams.valid(existing)) return false;
        target.mobs = targetMobs;
        if (CrowdRoster.isWhiteAppearance(target)) target.appearance = "entity";
        target.teams = List.copyOf(existing);
        return true;
    }

    /** Creates a fresh armed squad in the district's reserve pool ready to be dragged onto any path or area. */
    static boolean createReserveSquad(CrowdData.Emitter district) {
        if (!isJurisdiction(district)) return false;
        List<CrowdTeams.Team> existing = new ArrayList<>(CrowdTeams.of(district));
        if (existing.size() >= CrowdTeams.MAX_GROUPS) return false;
        List<CrowdData.Emitter.MobWeight> mobs = district.mobs == null
                ? new ArrayList<>() : new ArrayList<>(district.mobs);
        int nextNum = 1;
        Set<Integer> usedNums = new HashSet<>();
        for (var t : existing) if (t.byObject()) usedNums.add(CrowdTeams.numberOf(existing, t));
        while (usedNums.contains(nextNum)) nextNum++;

        CrowdData.Emitter.MobWeight mob = new CrowdData.Emitter.MobWeight(
                "bustling:steve", 1.0, "", "Guard");
        mob.entryId = UUID.randomUUID().toString();
        mobs.add(mob);

        // Default armed loadout: iron sword in mainhand + iron chestplate so squad is immediately armed
        List<CrowdLoadouts.Choice> mainhand = List.of(
                new CrowdLoadouts.Choice("minecraft:iron_sword", 100),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0)
        );
        List<CrowdLoadouts.Choice> chest = List.of(
                new CrowdLoadouts.Choice("minecraft:iron_chestplate", 100),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0),
                new CrowdLoadouts.Choice(CrowdLoadouts.EMPTY, 0)
        );
        CrowdLoadouts.Profile armedProfile = new CrowdLoadouts.Profile(List.of(
                mainhand, List.of(), List.of(), chest, List.of(), List.of()));

        CrowdTeams.Team created = new CrowdTeams.Team(
                CrowdTeams.Mode.COLUMN, 0, List.of(CrowdTeams.ObjectKey.of(mob)),
                nextNum, null, 1, 6, null, armedProfile, null, null);
        existing.add(created);
        if (!CrowdTeams.valid(existing)) return false;
        district.mobs = mobs;
        district.appearance = "entity";
        district.teams = List.copyOf(existing);
        return true;
    }

    static boolean cycleSquadMode(CrowdData.Emitter owner, int teamIndex) {
        if (owner == null) return false;
        List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        CrowdTeams.Team cur = list.get(teamIndex);
        CrowdTeams.Mode[] modes = isJurisdiction(owner)
                ? new CrowdTeams.Mode[]{CrowdTeams.Mode.COLUMN, CrowdTeams.Mode.DOUBLE_COLUMN, CrowdTeams.Mode.WEDGE, CrowdTeams.Mode.DIAMOND}
                : CrowdTeams.Mode.values();
        int curIdx = 0;
        for (int i = 0; i < modes.length; i++) if (modes[i] == cur.mode()) { curIdx = i; break; }
        CrowdTeams.Mode next = modes[(curIdx + 1) % modes.length];
        list.set(teamIndex, cur.withMode(next));
        if (!CrowdTeams.valid(list)) return false;
        owner.teams = List.copyOf(list);
        return true;
    }

    static boolean setSquadSize(CrowdData.Emitter owner, int teamIndex, int targetSize) {
        if (owner == null) return false;
        List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        CrowdTeams.Team cur = list.get(teamIndex);
        int clamped = Compat1201.clamp(targetSize, 1, CrowdTeams.MAX_MEMBERS);
        CrowdTeams.Team updated;
        if (cur.byObject()) {
            if (clamped == cur.sizePerCopy()) return false;
            updated = cur.withPopulation(cur.copiesCount(), clamped);
        } else {
            if (clamped == cur.members()) return false;
            updated = new CrowdTeams.Team(cur.mode(), clamped);
        }
        list.set(teamIndex, updated);
        if (!CrowdTeams.valid(list)) return false;
        owner.teams = List.copyOf(list);
        return true;
    }

    static boolean adjustSquadSize(CrowdData.Emitter owner, int teamIndex, int delta) {
        if (owner == null || delta == 0) return false;
        List<CrowdTeams.Team> list = CrowdTeams.of(owner);
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        CrowdTeams.Team cur = list.get(teamIndex);
        int base = cur.byObject() ? cur.sizePerCopy() : cur.members();
        return setSquadSize(owner, teamIndex, base + delta);
    }

    static CrowdData.Emitter.MobWeight resolveSquadUnit(CrowdData.Emitter owner, CrowdTeams.ObjectKey key) {
        if (owner == null || key == null) return null;
        if (owner.mobs != null) {
            for (var m : owner.mobs) {
                if (m != null && key.equals(CrowdTeams.ObjectKey.of(m))) return m;
            }
        }
        for (var m : CrowdRoster.mobRows(owner)) {
            if (m != null && key.equals(CrowdTeams.ObjectKey.of(m))) return m;
        }
        return null;
    }

    static boolean setSquadUnitRole(CrowdData.Emitter owner, int teamIndex, int unitIndex, CrowdTeams.CombatRole role) {
        if (owner == null) return false;
        List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        CrowdTeams.Team cur = list.get(teamIndex);
        if (!cur.byObject() || unitIndex < 0 || unitIndex >= cur.objects().size()) return false;
        CrowdTeams.Team updated = cur.withRole(unitIndex, role);
        list.set(teamIndex, updated);
        if (!CrowdTeams.valid(list)) return false;
        owner.teams = List.copyOf(list);
        return true;
    }

    static boolean setSquadUnitEquipment(CrowdData.Emitter owner, int teamIndex, int unitIndex, CrowdLoadouts.Profile profile) {
        if (owner == null || !CrowdLoadouts.valid(profile)) return false;
        List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        CrowdTeams.Team cur = list.get(teamIndex);
        if (!cur.byObject() || unitIndex < 0 || unitIndex >= cur.objects().size()) return false;
        CrowdTeams.Team updated = cur.withUnitEquipment(unitIndex, profile);
        list.set(teamIndex, updated);
        if (!CrowdTeams.valid(list)) return false;
        owner.teams = List.copyOf(list);
        return true;
    }

    /** Adds or replaces a model/skin unit inside an armed squad cleanly with a fresh 36-char UUID entryId. */
    static boolean applyModelToSquad(CrowdData.Emitter owner, int teamIndex, String mobId, String nbt, String displayName, boolean replaceAll) {
        if (owner == null || mobId == null || mobId.isBlank()) return false;
        List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        CrowdTeams.Team cur = list.get(teamIndex);
        List<CrowdData.Emitter.MobWeight> mobs = owner.mobs == null ? new ArrayList<>() : new ArrayList<>(owner.mobs);
        CrowdData.Emitter.MobWeight created = new CrowdData.Emitter.MobWeight(mobId, 1.0, nbt == null ? "" : nbt, displayName == null ? "" : displayName);
        created.entryId = UUID.randomUUID().toString();
        mobs.add(created);
        CrowdTeams.ObjectKey newKey = CrowdTeams.ObjectKey.of(created);

        CrowdTeams.Team updated;
        if (replaceAll || !cur.byObject()) {
            CrowdTeams.CombatRole keepRole = cur.byObject() && !cur.objects().isEmpty() ? cur.role(0) : null;
            List<CrowdTeams.CombatRole> roles = keepRole == null ? null : java.util.Collections.singletonList(keepRole);
            CrowdLoadouts.Profile keepEq = cur.byObject() && !cur.objects().isEmpty() ? cur.unitEquipmentAt(0) : null;
            List<CrowdLoadouts.Profile> unitEqs = keepEq == null ? null : java.util.Collections.singletonList(keepEq);
            int num = cur.byObject() ? CrowdTeams.numberOf(list, cur) : (teamIndex + 1);
            int size = cur.byObject() ? cur.sizePerCopy() : Compat1201.clamp(cur.members(), 1, CrowdTeams.MAX_MEMBERS);
            int copies = cur.byObject() ? cur.copiesCount() : 1;
            if (cur.byObject()) {
                Set<CrowdTeams.ObjectKey> oldKeys = new HashSet<>(cur.objects());
                mobs.removeIf(m -> m != null && oldKeys.contains(CrowdTeams.ObjectKey.of(m)));
            }
            updated = new CrowdTeams.Team(cur.mode(), 0, List.of(newKey), num, cur.byObject() ? cur.id() : null,
                    copies, size, null, cur.equipment(), cur.mount(), cur.spacing(), roles, unitEqs);
        } else {
            List<CrowdTeams.ObjectKey> objs = new ArrayList<>(cur.objects());
            objs.add(newKey);
            List<Double> shares = null;
            if (cur.shares() != null) {
                int newN = objs.size();
                double scalePrev = (newN - 1.0) / newN;
                shares = new ArrayList<>(newN);
                for (double s : cur.shares()) shares.add(s * scalePrev);
                shares.add(1.0 / newN);
            }
            List<CrowdTeams.CombatRole> roles = null;
            if (cur.roles() != null) {
                roles = new ArrayList<>(cur.roles());
                roles.add(null);
                roles = java.util.Collections.unmodifiableList(roles);
            }
            List<CrowdLoadouts.Profile> unitEqs = null;
            if (cur.unitEquipment() != null) {
                unitEqs = new ArrayList<>(cur.unitEquipment());
                unitEqs.add(null);
                unitEqs = java.util.Collections.unmodifiableList(unitEqs);
            }
            updated = new CrowdTeams.Team(cur.mode(), 0, List.copyOf(objs), cur.number(), cur.id(),
                    cur.copies(), cur.size(), shares == null ? null : List.copyOf(shares),
                    cur.equipment(), cur.mount(), cur.spacing(), roles, unitEqs);
        }
        list.set(teamIndex, updated);
        if (!CrowdTeams.valid(list)) return false;
        owner.mobs = mobs;
        owner.appearance = "entity";
        owner.teams = List.copyOf(list);
        return true;
    }

    static boolean removeUnitFromSquad(CrowdData.Emitter owner, int teamIndex, int unitIndex) {
        if (owner == null) return false;
        List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        CrowdTeams.Team cur = list.get(teamIndex);
        if (!cur.byObject() || cur.objects().size() <= 1 || unitIndex < 0 || unitIndex >= cur.objects().size()) return false;
        CrowdTeams.ObjectKey removed = cur.objects().get(unitIndex);
        List<CrowdTeams.ObjectKey> remaining = new ArrayList<>(cur.objects());
        remaining.remove(unitIndex);
        CrowdTeams.Team updated = cur.withObjects(remaining);
        list.set(teamIndex, updated);
        if (!CrowdTeams.valid(list)) return false;
        if (owner.mobs != null) {
            boolean stillReferenced = false;
            for (CrowdTeams.Team t : list) {
                if (t.byObject() && t.objects().contains(removed)) {
                    stillReferenced = true;
                    break;
                }
            }
            if (!stillReferenced) {
                List<CrowdData.Emitter.MobWeight> mobs = new ArrayList<>(owner.mobs);
                mobs.removeIf(m -> m != null && removed.equals(CrowdTeams.ObjectKey.of(m)));
                owner.mobs = mobs;
            }
        }
        owner.teams = List.copyOf(list);
        return true;
    }

    static boolean removeSquad(CrowdData.Emitter owner, int teamIndex) {
        if (owner == null) return false;
        List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return false;
        list.remove(teamIndex);
        owner.teams = list.isEmpty() ? null : List.copyOf(list);
        return true;
    }

    /** Removes a district squad AND deletes any dedicated armed spawn points bound exclusively to it. */
    static int removeSquadAndCleanupSpawns(List<CrowdData.Emitter> rows, CrowdData.Emitter district, int teamIndex) {
        if (!isJurisdiction(district)) return -1;
        List<CrowdTeams.Team> before = CrowdTeams.of(district);
        if (teamIndex < 0 || teamIndex >= before.size()) return -1;
        int removedNum = teamNumber(district, before.get(teamIndex), teamIndex);
        if (!removeSquad(district, teamIndex)) return -1;
        if (rows == null || district.polygon == null || removedNum <= 0) return 0;
        String dim = district.dim == null || district.dim.isBlank() ? "minecraft:overworld" : district.dim;
        int removedSpawns = 0;
        var it = rows.iterator();
        while (it.hasNext()) {
            CrowdData.Emitter row = it.next();
            if (!isDistrictArmedSpawn(row) || row.a == null) continue;
            String rDim = row.dim == null || row.dim.isBlank() ? "minecraft:overworld" : row.dim;
            if (!dim.equals(rDim)) continue;
            if (districtArmedTeamNumber(row) == removedNum
                    && pointInPolygonXZ(district.polygon, row.a[0], row.a[2])) {
                if (coveredByNormalLayout(rows, row)) {
                    row.spawnTarget = null;
                } else {
                    it.remove();
                }
                removedSpawns++;
            }
        }
        return removedSpawns;
    }

    /**
     * Secondary assignment onto a path or area:
     * - Unassigned district reserve squads (0 bound spawn points, unless keepReserve=true) MOVE onto target.
     * - Bound district squads or existing path/area groups COPY onto target (preserving originals & spawn links).
     */
    static boolean deployArmedGroup(List<CrowdData.Emitter> rows, CrowdData.Emitter district, CrowdData.Emitter source,
                                    int teamIndex, CrowdTeams.Team team, CrowdData.Emitter target, boolean keepReserve) {
        if (!assignArmedGroup(source, team, target)) return false;
        if (source == district && !keepReserve) {
            int teamNum = teamNumber(district, team, teamIndex);
            if (countBoundSpawns(rows, district, teamNum) == 0) {
                removeSquad(district, teamIndex);
            }
        }
        return true;
    }

    /**
     * Ensures a squad exists on {@code district} so a spawn point can bind to it directly without
     * mutating the source path/area. Returns the index inside {@code district.teams}, or -1 on failure.
     */
    static int ensureDistrictSquadIndex(CrowdData.Emitter district, CrowdData.Emitter source,
                                        int sourceTeamIndex, CrowdTeams.Team team) {
        if (!isJurisdiction(district) || source == null || team == null) return -1;
        if (source == district) {
            List<CrowdTeams.Team> own = CrowdTeams.of(district);
            if (sourceTeamIndex >= 0 && sourceTeamIndex < own.size()) return sourceTeamIndex;
            return own.indexOf(team);
        }
        List<CrowdTeams.Team> existing = new ArrayList<>(CrowdTeams.of(district));
        // Reuse an already-imported identical district squad instead of duplicating cards on multi-point deploy.
        CrowdTeams.Mode wantMode = team.mode() == null || team.mode() == CrowdTeams.Mode.WANDER
                ? CrowdTeams.Mode.COLUMN : team.mode();
        int wantSize = team.byObject() ? team.sizePerCopy() : Compat1201.clamp(team.members(), 1, CrowdTeams.MAX_MEMBERS);
        int wantCopies = team.byObject() ? team.copiesCount() : 1;
        String wantId = team.byObject() ? team.id() : null;
        List<String> wantMobIds = teamMobIds(source, team);
        for (int i = 0; i < existing.size(); i++) {
            CrowdTeams.Team cand = existing.get(i);
            if (cand == null || !cand.byObject()) continue;
            boolean idMatches = wantId == null ? cand.id() == null : wantId.equalsIgnoreCase(cand.id());
            if (idMatches && cand.mode() == wantMode && cand.sizePerCopy() == wantSize && cand.copiesCount() == wantCopies
                    && java.util.Objects.equals(cand.equipment(), team.equipment()) && java.util.Objects.equals(cand.unitEquipment(), team.unitEquipment()) && java.util.Objects.equals(cand.roles(), team.roles())
                    && java.util.Objects.equals(cand.mount(), team.mount())
                    && java.util.Objects.equals(cand.roles(), team.roles())
                    && wantMobIds.equals(teamMobIds(district, cand))) {
                return i;
            }
        }
        if (existing.size() >= CrowdTeams.MAX_GROUPS) return -1;
        List<CrowdData.Emitter.MobWeight> dstMobs = district.mobs == null
                ? new ArrayList<>() : new ArrayList<>(district.mobs);
        List<CrowdTeams.ObjectKey> clonedObjects = new ArrayList<>();
        if (team.byObject()) {
            Map<CrowdTeams.ObjectKey, CrowdData.Emitter.MobWeight> srcLookup = new HashMap<>();
            for (var m : CrowdRoster.mobRows(source)) srcLookup.put(CrowdTeams.ObjectKey.of(m), m);
            if (source.mobs != null) {
                for (var m : source.mobs) if (m != null) srcLookup.putIfAbsent(CrowdTeams.ObjectKey.of(m), m);
            }
            for (CrowdTeams.ObjectKey key : team.objects()) {
                CrowdData.Emitter.MobWeight srcMob = srcLookup.get(key);
                CrowdData.Emitter.MobWeight copy = new CrowdData.Emitter.MobWeight(
                        srcMob != null ? srcMob.id : key.id(),
                        srcMob != null ? srcMob.weight : 1.0,
                        srcMob != null ? srcMob.nbt : "",
                        srcMob != null ? srcMob.name : "");
                copy.entryId = UUID.randomUUID().toString();
                dstMobs.add(copy);
                clonedObjects.add(CrowdTeams.ObjectKey.of(copy));
            }
        }
        if (clonedObjects.isEmpty()) {
            CrowdData.Emitter.MobWeight guard = new CrowdData.Emitter.MobWeight("bustling:steve", 1.0, "", "Guard");
            guard.entryId = UUID.randomUUID().toString();
            dstMobs.add(guard);
            clonedObjects.add(CrowdTeams.ObjectKey.of(guard));
        }
        int nextNum = 1;
        Set<Integer> usedNums = new HashSet<>();
        Set<String> usedIds = new HashSet<>();
        for (var t : existing) {
            if (t.byObject()) {
                usedNums.add(CrowdTeams.numberOf(existing, t));
                if (t.id() != null) usedIds.add(t.id().toLowerCase(Locale.ROOT));
            }
        }
        while (usedNums.contains(nextNum)) nextNum++;
        CrowdTeams.Mode combatMode = team.mode() == null || team.mode() == CrowdTeams.Mode.WANDER
                ? CrowdTeams.Mode.COLUMN : team.mode();
        int size = team.byObject() ? team.sizePerCopy() : Compat1201.clamp(team.members(), 1, CrowdTeams.MAX_MEMBERS);
        int copies = team.byObject() ? team.copiesCount() : 1;
        String nextId = team.byObject() ? team.id() : null;
        if (nextId != null && usedIds.contains(nextId.toLowerCase(Locale.ROOT))) nextId = null;
        List<Double> shares = (team.byObject() && team.shares() != null && team.shares().size() == clonedObjects.size())
                ? List.copyOf(team.shares()) : null;
        List<CrowdTeams.CombatRole> importedRoles = (team.byObject() && team.roles() != null && team.roles().size() == clonedObjects.size())
                ? java.util.Collections.unmodifiableList(new ArrayList<>(team.roles())) : null;
        List<CrowdLoadouts.Profile> importedUnitEq = (team.byObject() && team.unitEquipment() != null && team.unitEquipment().size() == clonedObjects.size())
                ? java.util.Collections.unmodifiableList(new ArrayList<>(team.unitEquipment())) : null;
        CrowdTeams.Team imported = new CrowdTeams.Team(
                combatMode, 0, List.copyOf(clonedObjects), nextNum, nextId,
                copies, size, shares, team.equipment(), team.mount(), team.spacing(), importedRoles, importedUnitEq);
        existing.add(imported);
        if (!CrowdTeams.valid(existing)) return -1;
        district.mobs = dstMobs;
        district.appearance = "entity";
        district.teams = List.copyOf(existing);
        return existing.size() - 1;
    }

    private static List<String> teamMobIds(CrowdData.Emitter owner, CrowdTeams.Team team) {
        if (owner == null || team == null || !team.byObject()) return List.of("bustling:steve");
        var out = new ArrayList<String>(team.objects().size());
        for (var key : team.objects()) {
            out.add(key.id() + "|" + (key.variant() == null ? "" : key.variant()));
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Free Spawn Point Geometry & Roaming Helpers (compact ±120m radius inside district)
    // -------------------------------------------------------------------------

    static boolean insideFreeSpawn(List<CrowdData.Emitter> rows, CrowdData.Emitter spawnPoint, double x, double z, double radius) {
        CrowdData.Emitter district = independentSpawnDistrict(rows, spawnPoint);
        return insideFreeSpawnWithDistrict(district, spawnPoint, x, z, radius);
    }

    private static boolean insideFreeSpawnWithDistrict(CrowdData.Emitter district, CrowdData.Emitter spawnPoint,
                                                       double x, double z, double radius) {
        if (district == null || spawnPoint == null || spawnPoint.a == null
                || district.polygon == null || district.polygon.size() < 3) return false;
        double limit = Math.max(4.0, FREE_ROAM_RADIUS - Math.max(0.0, radius));
        double dx = x - spawnPoint.a[0], dz = z - spawnPoint.a[2];
        if (dx * dx + dz * dz > limit * limit) return false;
        if (!pointInPolygonXZ(district.polygon, x, z)) {
            return radius < 0 && CrowdBounds.edgeDistance(district.polygon, x, z) <= -radius;
        }
        return radius <= 0 || CrowdBounds.edgeDistance(district.polygon, x, z) >= Math.min(radius, 0.35);
    }

    static double[] projectFreeSpawn(List<CrowdData.Emitter> rows, CrowdData.Emitter spawnPoint, double x, double z, double radius) {
        if (spawnPoint == null || spawnPoint.a == null) return null;
        CrowdData.Emitter district = independentSpawnDistrict(rows, spawnPoint);
        return projectFreeSpawnWithDistrict(district, spawnPoint, x, z, radius);
    }

    private static double[] projectFreeSpawnWithDistrict(CrowdData.Emitter district, CrowdData.Emitter spawnPoint,
                                                         double x, double z, double radius) {
        if (spawnPoint == null || spawnPoint.a == null) return null;
        if (insideFreeSpawnWithDistrict(district, spawnPoint, x, z, radius)) return new double[]{x, z};
        double ox = spawnPoint.a[0], oz = spawnPoint.a[2];
        double lo = 0.0, hi = 1.0;
        for (int i = 0; i < 8; i++) {
            double mid = (lo + hi) * 0.5;
            double tx = ox + (x - ox) * mid;
            double tz = oz + (z - oz) * mid;
            if (insideFreeSpawnWithDistrict(district, spawnPoint, tx, tz, radius)) lo = mid;
            else hi = mid;
        }
        double bestX = ox + (x - ox) * lo, bestZ = oz + (z - oz) * lo;
        double bestD2 = (bestX - x) * (bestX - x) + (bestZ - z) * (bestZ - z);
        if (district != null && district.polygon != null && district.polygon.size() >= 3) {
            double inset = Math.max(0.38, Math.min(radius, 0.35) + 0.06);
            int n = district.polygon.size();
            for (int i = 0; i < n; i++) {
                double[] a = district.polygon.get(i), b = district.polygon.get((i + 1) % n);
                double ex = b[0] - a[0], ez = b[2] - a[2], len2 = ex * ex + ez * ez;
                if (len2 < 1e-9) continue;
                double t = Compat1201.clamp(((x - a[0]) * ex + (z - a[2]) * ez) / len2, 0.0, 1.0);
                double px = a[0] + ex * t, pz = a[2] + ez * t;
                double len = Math.sqrt(len2);
                double nx = -ez / len, nz = ex / len;
                for (int s = 0; s < 2; s++) {
                    int sign = s == 0 ? 1 : -1;
                    double cx = px + nx * sign * inset, cz = pz + nz * sign * inset;
                    if (!insideFreeSpawnWithDistrict(district, spawnPoint, cx, cz, radius)) continue;
                    double d2 = (cx - x) * (cx - x) + (cz - z) * (cz - z);
                    if (d2 < bestD2) {
                        bestD2 = d2;
                        bestX = cx;
                        bestZ = cz;
                    }
                }
            }
        }
        return new double[]{bestX, bestZ};
    }

    static double[] freeSpawnSeed(List<CrowdData.Emitter> rows, CrowdData.Emitter spawnPoint, int index, double radius) {
        if (spawnPoint == null || spawnPoint.a == null) return null;
        double ox = spawnPoint.a[0], oy = spawnPoint.a[1], oz = spawnPoint.a[2];
        CrowdData.Emitter district = independentSpawnDistrict(rows, spawnPoint);
        var zones = cachedInvertedZones(rows, spawnPoint.dim);
        for (int attempt = 0; attempt < 6; attempt++) {
            double angle = (index + 1 + attempt * 7) * 2.399963229728653;
            double dist = Math.min(8.0, 0.75 + Math.sqrt(index + 1 + attempt * 3) * 0.85);
            double sx = ox + Math.cos(angle) * dist;
            double sz = oz + Math.sin(angle) * dist;
            double[] safe = projectFreeSpawnWithDistrict(district, spawnPoint, sx, sz, radius);
            if (safe != null && (zones.isEmpty() || !InvertedZones.blocksMovement(zones, spawnPoint, safe[0], oy, safe[1], radius))) {
                return new double[]{safe[0], oy, safe[1]};
            }
        }
        double[] safe = projectFreeSpawnWithDistrict(district, spawnPoint, ox, oz, radius);
        if (safe == null) return new double[]{ox, oy, oz};
        return new double[]{safe[0], oy, safe[1]};
    }

    static double[] freeSpawnVelocity(List<CrowdData.Emitter> rows, CrowdData.Emitter spawnPoint,
                                      CrowdFlow.State flow, double x, double z, double radius) {
        CrowdData.Emitter district = independentSpawnDistrict(rows, spawnPoint);
        if (district == null || spawnPoint == null || spawnPoint.a == null || flow == null) {
            return new double[]{0, 0};
        }
        double ox = spawnPoint.a[0], oy = spawnPoint.a[1], oz = spawnPoint.a[2];
        var zones = cachedInvertedZones(rows, spawnPoint.dim);
        double speed = Compat1201.clamp((CrowdSpeed.lower(district) + CrowdSpeed.upper(district)) * 0.5, 0.25, 4.0);
        boolean needTarget = flow.stuck > 6
                || !Double.isFinite(flow.targetX) || !Double.isFinite(flow.targetZ)
                || (flow.targetX == 0 && flow.targetZ == 0)
                || Math.hypot(flow.targetX - x, flow.targetZ - z) < 2.0
                || !insideFreeSpawnWithDistrict(district, spawnPoint, flow.targetX, flow.targetZ, radius + 0.4)
                || (!zones.isEmpty() && InvertedZones.blocksMovement(zones, spawnPoint, flow.targetX, oy, flow.targetZ, radius + 0.3));
        if (needTarget) {
            flow.stuck = 0;
            long seed = Double.doubleToLongBits(x * 17.3 + z * 31.7 + flow.progress * 101.0)
                    ^ (spawnPoint.id.hashCode() * 0x9E3779B97F4A7C15L);
            flow.progress += 1.0;
            double chosenX = Double.NaN, chosenZ = Double.NaN;
            for (int attempt = 0; attempt < 20; attempt++) {
                seed = (seed ^ (seed >>> 30)) * -4658895280553007687L;
                double ang = (((seed >>> 11) & 0xFFFF) / 65536.0) * Math.PI * 2.0;
                seed = (seed ^ (seed >>> 27)) * -7723592293110705685L;
                double dist = attempt < 12
                        ? (8.0 + (((seed >>> 11) & 0xFFFF) / 65536.0) * 20.0)
                        : (3.2 + (((seed >>> 11) & 0xFFFF) / 65536.0) * 6.0);
                double tx = x + Math.sin(ang) * dist;
                double tz = z + Math.cos(ang) * dist;
                double pad = radius + (attempt < 12 ? 0.8 : 0.35);
                if (insideFreeSpawnWithDistrict(district, spawnPoint, tx, tz, pad)
                        && PathBranches.segment(spawnPoint, x, z, tx, tz, radius + 0.25)
                        && (zones.isEmpty() || !InvertedZones.blocksSegment(zones, spawnPoint, x, oy, z, tx, tz, radius + 0.25))) {
                    chosenX = tx;
                    chosenZ = tz;
                    break;
                }
            }
            if (!Double.isFinite(chosenX)) {
                double[] centroid = layoutAnchorXZ(district);
                double[] toward = projectFreeSpawnWithDistrict(district, spawnPoint, centroid[0], centroid[1], radius + 0.4);
                if (toward != null && Math.hypot(toward[0] - x, toward[1] - z) >= 2.2
                        && (zones.isEmpty() || !InvertedZones.blocksMovement(zones, spawnPoint, toward[0], oy, toward[1], radius))) {
                    chosenX = toward[0];
                    chosenZ = toward[1];
                } else {
                    chosenX = ox;
                    chosenZ = oz;
                }
            }
            flow.targetX = chosenX;
            flow.targetZ = chosenZ;
        }
        double dx = flow.targetX - x, dz = flow.targetZ - z;
        double d = Math.hypot(dx, dz);
        if (d < 0.05) return new double[]{0, 0};
        flow.heading = Math.atan2(dx, dz);
        return new double[]{dx * speed / d, dz * speed / d};
    }

    static double[] freeSpawnBounds(List<CrowdData.Emitter> rows, CrowdData.Emitter spawnPoint) {
        if (spawnPoint == null || spawnPoint.a == null) return new double[]{0, 0, 0, 0};
        double ox = spawnPoint.a[0], oz = spawnPoint.a[2];
        double minX = ox - FREE_ROAM_RADIUS, maxX = ox + FREE_ROAM_RADIUS;
        double minZ = oz - FREE_ROAM_RADIUS, maxZ = oz + FREE_ROAM_RADIUS;
        CrowdData.Emitter district = independentSpawnDistrict(rows, spawnPoint);
        if (district != null && district.polygon != null && district.polygon.size() >= 3) {
            double dMinX = Double.POSITIVE_INFINITY, dMaxX = Double.NEGATIVE_INFINITY;
            double dMinZ = Double.POSITIVE_INFINITY, dMaxZ = Double.NEGATIVE_INFINITY;
            for (double[] p : district.polygon) {
                dMinX = Math.min(dMinX, p[0]); dMaxX = Math.max(dMaxX, p[0]);
                dMinZ = Math.min(dMinZ, p[2]); dMaxZ = Math.max(dMaxZ, p[2]);
            }
            minX = Math.max(minX, dMinX);
            maxX = Math.min(maxX, dMaxX);
            minZ = Math.max(minZ, dMinZ);
            maxZ = Math.min(maxZ, dMaxZ);
        }
        if (minX > maxX) { minX = ox - 4; maxX = ox + 4; }
        if (minZ > maxZ) { minZ = oz - 4; maxZ = oz + 4; }
        return new double[]{minX, minZ, maxX, maxZ};
    }
}
