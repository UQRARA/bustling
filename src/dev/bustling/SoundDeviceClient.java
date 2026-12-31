package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * World targeting, build-channel selection (A..H -> A1/A2/B1/B2), auto-numbering & inheritance on placement,
 * channel-tinted wireframe spheres, directional cone cue, and same-channel peer links for Sound Field Devices (v3).
 */
public final class SoundDeviceClient {
    private static final int SEGMENTS = 40;
    private static final double LAT_45 = Math.sqrt(0.5);
    private static final double[] COS = new double[SEGMENTS + 1];
    private static final double[] SIN = new double[SEGMENTS + 1];

    private record PendingChannel(String channel, long expiresMs) {}

    private static volatile String activeBuildChannel = "A";
    private static final Map<String, PendingChannel> PENDING_PLACEMENTS = new ConcurrentHashMap<>();
    private static volatile String highlightedNodeId;
    private static volatile long highlightUntilMs;

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = i * Math.PI * 2.0 / SEGMENTS;
            COS[i] = Math.cos(angle);
            SIN[i] = Math.sin(angle);
        }
    }

    private SoundDeviceClient() {}

    public static String activeChannel() {
        return activeBuildChannel;
    }

    public static int activeChannelColor() {
        return SoundDeviceData.channelColor(activeBuildChannel);
    }

    public static void setActiveChannel(String channel) {
        String clean = SoundDeviceData.sanitizeChannel(channel);
        if (!clean.isEmpty()) {
            activeBuildChannel = clean;
            ToolUi.flash();
        }
    }

    /** Cycles the handheld build channel A -> B -> ... -> H (triggered by Alt + Scroll while holding Sound Device). */
    public static void cycleBuildChannel(int delta) {
        String[] std = SoundDeviceData.STANDARD_CHANNELS;
        int cur = 0;
        for (int i = 0; i < std.length; i++) {
            if (std[i].equalsIgnoreCase(activeBuildChannel)) { cur = i; break; }
        }
        int next = Math.floorMod(cur + (delta >= 0 ? 1 : -1), std.length);
        activeBuildChannel = std[next];
        ToolSounds.step(true);
        ToolUi.flash();
        Minecraft mc = Minecraft.getInstance();
        String dim = mc.level != null ? mc.level.dimension().location().toString() : null;
        int nextIdx = SoundDeviceData.nextFreeNodeIndex(CrowdData.EMITTERS, dim, activeBuildChannel, null);
        String nextCode = activeBuildChannel + (nextIdx > 0 ? Integer.toString(nextIdx) : "…");
        ToolHud.notify(Texts.tr("sound_device.channel_switched", activeBuildChannel, nextCode));
    }

    /** Records the active build channel for a newly placed Sound Field Device block so it claims A1/A2/B1... on arrival. */
    public static void notePlacement(ClientLevel level, BlockPos pos) {
        if (level == null || pos == null) return;
        String key = SoundDeviceData.key(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
        PENDING_PLACEMENTS.put(key, new PendingChannel(activeBuildChannel, Util.getMillis() + 6000L));
    }

    /** Highlights a specific sound node in world space for 6 seconds (used by SoundFieldHubScreen Locate button). */
    public static void highlightNode(String emitterId) {
        highlightedNodeId = emitterId;
        highlightUntilMs = Util.getMillis() + 6000L;
    }

    /** Claims newly placed Sound Field Devices: assigns channel, sequential node number (A1/A2/B1...), and inherits shared channel config. */
    static void processPendingPlacements(ClientLevel level) {
        if (PENDING_PLACEMENTS.isEmpty() || level == null) return;
        long now = Util.getMillis();
        PENDING_PLACEMENTS.entrySet().removeIf(e -> now > e.getValue().expiresMs());
        if (PENDING_PLACEMENTS.isEmpty()) return;
        if (!ClientCrowdStore.planningReady()) return;

        boolean mutated = false;
        String notice = null;
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (!SoundDeviceData.isSoundDevice(e)) continue;
            PendingChannel pending = PENDING_PLACEMENTS.get(e.id);
            if (pending == null) continue;
            PENDING_PLACEMENTS.remove(e.id);

            String ch = pending.channel();
            CrowdData.Emitter existingTemplate = SoundDeviceData.findChannelTemplate(CrowdData.EMITTERS, e.dim, ch, e);
            SoundDeviceData.assignChannelAndNumber(CrowdData.EMITTERS, e, ch, true);
            // Smart initial defaults only when starting a brand-new empty channel
            if (existingTemplate == null) {
                String mount = SoundDeviceData.sanitizeMount(e.soundMount);
                if (mount != null && !SoundDeviceData.MOUNT_FLOOR.equals(mount) && !SoundDeviceData.MOUNT_CEILING.equals(mount)) {
                    e.soundDirectional = Boolean.TRUE;
                }
                if (SoundDevicePlayer.boundZoneFor(e) != null) {
                    e.soundSpace = SoundDeviceData.SPACE_ZONE;
                }
                SoundDeviceData.refresh(e);
            }
            mutated = true;
            String code = SoundDeviceData.nodeLabel(e);
            notice = existingTemplate != null
                    ? Texts.tr("sound_device.placed_inherited", code, ch)
                    : Texts.tr("sound_device.placed_new", code, ch);
        }
        if (mutated) {
            CrowdData.save();
            if (notice != null) ToolHud.notify(notice);
        }
    }

    private static String hudText, hudChannel, hudDim;
    private static long hudExpires, hudRevision;
    private static int hudCount;

    static void clearSession() {
        if (!PENDING_PLACEMENTS.isEmpty()) PENDING_PLACEMENTS.clear();
        highlightedNodeId = null;
        highlightUntilMs = 0L;
        hudText = null;
    }

    /** Concise HUD status line when holding the Sound Field Device item. */
    public static String hudStatus(ClientLevel level) {
        String dim = level != null ? level.dimension().location().toString() : null;
        String ch = activeBuildChannel;
        long now = Util.getMillis();
        long revision = WorldSystem.allocationRevision();
        if (hudText != null && now < hudExpires && revision == hudRevision && hudCount == CrowdData.EMITTERS.size()
                && ch.equals(hudChannel) && java.util.Objects.equals(dim, hudDim)) return hudText;
        hudChannel = ch;
        hudDim = dim;
        hudRevision = revision;
        hudCount = CrowdData.EMITTERS.size();
        hudExpires = now + 100L;
        int count = 0;
        java.util.BitSet used = new java.util.BitSet();
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (!SoundDeviceData.isSoundDevice(e) || (dim != null && !dim.equals(e.dim))
                    || !ch.equalsIgnoreCase(SoundDeviceData.channel(e))) continue;
            count++;
            used.set(SoundDeviceData.nodeIndex(e));
        }
        int nextIdx = used.nextClearBit(1);
        String nextCode = ch + (SoundDeviceData.isStandardChannel(ch) ? "" : "-")
                + (nextIdx <= SoundDeviceData.MAX_NODE_INDEX ? Integer.toString(nextIdx) : "…");
        if (count == 0) {
            return hudText = Texts.tr("sound_device.hud_channel_empty", ch, nextCode);
        }
        CrowdData.Emitter tmpl = SoundDeviceData.findChannelTemplate(CrowdData.EMITTERS, dim, ch, null);
        String track = (tmpl != null && tmpl.soundId != null && !tmpl.soundId.isBlank())
                ? SoundDevicePlayer.shortLabel(tmpl.soundId) : Texts.tr("sound_device.none");
        return hudText = Texts.tr("sound_device.hud_channel_active", ch, nextCode, count, track);
    }

    /** Cancels vanilla inside-block full-screen overlay when the player's head enters a compact Sound Field Device block. */
    static void onBlockScreenEffect(RenderBlockScreenEffectEvent event) {
        if (event.getOverlayType() == RenderBlockScreenEffectEvent.OverlayType.BLOCK
                && event.getBlockState().is(Blocks.SPAWNER)
                && ToolModels.rendersSoundDevice(event.getBlockPos())) {
            event.setCanceled(true);
        }
    }

    /**
     * Improved targeting for floor, ceiling, and wall-mounted Sound Field Devices:
     * 1. Exact block hit check;
     * 2. Direct 3D AABB ray intersection (fixes horizontal aiming at wall/ceiling lanterns);
     * 3. Fallback horizontal ring plane pick for distant acoustic fields.
     */
    static CrowdData.Emitter target(String dimension, Vec3 eye, Vec3 direction, Vec3 hit) {
        var level = Minecraft.getInstance().level;
        Vec3 projected = SablePlots.project(level, hit);
        double reach = projected == null ? 70.0 : Math.min(70.0, projected.subtract(eye).dot(direction) + 0.75);

        CrowdData.Emitter directHit = null;
        double bestBoxDist = Double.POSITIVE_INFINITY;
        CrowdData.Emitter closestPlane = null;
        double bestDepth = Double.POSITIVE_INFINITY;
        double bestCenter = Double.POSITIVE_INFINITY;

        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (!SoundDeviceData.isSoundDevice(e) || !dimension.equals(e.dim) || e.a == null || e.a.length != 3) continue;
            var frame = SablePlots.frame(level, e, true);
            if (e.subLevel != null && frame == null) continue;
            double x = e.a[0], y = e.a[1], z = e.a[2];
            if (hit != null && Math.abs(hit.x - x) <= 0.6 && Math.abs(hit.z - z) <= 0.6
                    && hit.y >= y - 1.05 && hit.y <= y + 0.05) {
                return e;
            }
            Vec3 localEye = frame == null ? eye : frame.toPlot(eye);
            Vec3 localRay = frame == null ? direction : frame.toPlotDirection(direction);
            Vec3 localEnd = localEye.add(localRay.scale(reach));

            AABB box = new AABB(x - 0.56, y - 1.04, z - 0.56, x + 0.56, y + 0.04, z + 0.56);
            var boxHit = box.clip(localEye, localEnd);
            if (boxHit.isPresent()) {
                double d = boxHit.get().distanceToSqr(localEye);
                if (d < bestBoxDist) {
                    bestBoxDist = d;
                    directHit = e;
                }
                continue;
            }

            if (Math.abs(localRay.y) < 1e-6) continue;
            double depth = (y - 0.5 - localEye.y) / localRay.y;
            if (depth < 0.0 || depth > reach || depth > bestDepth + 1e-6) continue;
            double radius = Math.min(6.0, SoundDeviceData.radius(e));
            double center = Math.hypot(localEye.x + depth * localRay.x - x, localEye.z + depth * localRay.z - z);
            if (center > radius || (Math.abs(depth - bestDepth) <= 1e-6 && center >= bestCenter)) continue;
            closestPlane = e;
            bestDepth = depth;
            bestCenter = center;
        }
        return directHit != null ? directHit : closestPlane;
    }

    public static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        boolean beaconActive = highlightedNodeId != null && Util.getMillis() < highlightUntilMs;
        if (mc.level == null || mc.player == null || (!ToolAim.holdingTool() && !beaconActive)
                || !RenderPolicy.allowToolRender()) return;
        String dimension = mc.level.dimension().location().toString();
        boolean deleting = ToolItems.isRegion(mc.player.getMainHandItem()) && ToolConfig.mode == ToolConfig.Mode.DELETE;
        CrowdData.Emitter hovered = null;
        if (deleting || ToolItems.isCopy(mc.player.getMainHandItem()) || ToolItems.isSoundDevice(mc.player.getMainHandItem())) {
            Vec3 solid = ClientOnly.raycast(mc.player, ToolAim.REACH);
            hovered = target(dimension, mc.player.getEyePosition(), mc.player.getViewVector(1.0f), solid);
        }
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.debugStructureQuads();
        VertexConsumer vertices = null;
        Matrix4f matrix = null;
        Map<String, List<double[]>> channelPeers = null;
        Map<String, Integer> channelRgb = null;

        try {
            for (CrowdData.Emitter emitter : CrowdData.EMITTERS) {
                if (!SoundDeviceData.isSoundDevice(emitter) || !dimension.equals(emitter.dim)
                        || emitter.a == null || emitter.a.length != 3) continue;
                boolean isBeacon = beaconActive && highlightedNodeId.equals(emitter.id);
                if (!ToolAim.holdingTool() && !isBeacon) continue;
                double cx = emitter.a[0], cy = emitter.a[1] - 0.5, cz = emitter.a[2];
                double radius = SoundDeviceData.radius(emitter);
                var frame = SablePlots.frame(mc.level, emitter, true);
                if (emitter.subLevel != null && frame == null) continue;
                Vec3 localCamera = frame == null ? camera : frame.toPlot(camera);
                double camDist = Math.sqrt(
                        (localCamera.x - cx) * (localCamera.x - cx)
                        + (localCamera.y - cy) * (localCamera.y - cy)
                        + (localCamera.z - cz) * (localCamera.z - cz));
                if (!isBeacon && camDist > radius + 48.0) continue;
                if (vertices == null) {
                    vertices = buffers.getBuffer(type);
                    pose.pushPose();
                    pose.translate(-camera.x, -camera.y, -camera.z);
                    matrix = pose.last().pose();
                }

                String ch = SoundDeviceData.channel(emitter);
                int rgb = SoundDeviceData.channelColor(ch);
                if (!ch.isEmpty() && ToolAim.holdingTool()) {
                    if (channelPeers == null) { channelPeers = new HashMap<>(); channelRgb = new HashMap<>(); }
                    String ck = ch.toLowerCase(Locale.ROOT);
                    double[] wp = new double[3];
                    project(frame, wp, cx, cy, cz);
                    channelPeers.computeIfAbsent(ck, k -> new ArrayList<>()).add(wp);
                    channelRgb.putIfAbsent(ck, rgb);
                }

                float red, green, blue, outline;
                double width;
                if (emitter == hovered && deleting) {
                    red = 1.0f; green = 0.26f; blue = 0.22f; outline = 1.0f; width = 0.068;
                } else if (emitter == hovered || isBeacon) {
                    red = 0.42f; green = 1.0f; blue = 0.62f; outline = 1.0f; width = 0.066;
                } else {
                    red = ((rgb >> 16) & 0xFF) / 255.0f;
                    green = ((rgb >> 8) & 0xFF) / 255.0f;
                    blue = (rgb & 0xFF) / 255.0f;
                    outline = 0.84f;
                    width = 0.042;
                }

                if (isBeacon) {
                    // Pulsing locate beacon around the located node
                    double pulse = 1.0 + 0.65 * Math.abs(Math.sin(Util.getMillis() / 260.0));
                    horizontalRing(vertices, matrix, camera, cx, cy, cz, pulse, red, green, blue, 1.0f, 0.08, frame);
                    verticalRing(vertices, matrix, camera, cx, cy, cz, pulse, true, red, green, blue, 0.9f, 0.07, frame);
                    verticalRing(vertices, matrix, camera, cx, cy, cz, pulse, false, red, green, blue, 0.9f, 0.07, frame);
                }

                String space = SoundDeviceData.spaceMode(emitter);
                if (SoundDeviceData.SPACE_ZONE.equals(space)) {
                    CrowdData.Emitter zone = SoundDevicePlayer.boundZoneFor(emitter);
                    if (zone != null) {
                        drawBoundZoneContour(vertices, matrix, camera, cx, cy, cz, zone, red, green, blue, outline, width, frame);
                        continue;
                    }
                }
                drawSparseSphere(vertices, matrix, camera, cx, cy, cz, radius, red, green, blue, outline, width, frame);
                if (SoundDeviceData.SPACE_POINT3D.equals(space) && SoundDeviceData.directionalEnabled(emitter)) {
                    drawDirectionalCone(vertices, matrix, camera, cx, cy, cz, Math.min(radius, 8.0),
                            emitter.soundMount, red, green, blue, outline, width, frame);
                }
            }

            // Draw channel-colored dashed links connecting same-channel peers (A1 <-> A2 <-> A3)
            if (vertices != null && channelPeers != null) {
                for (var entry : channelPeers.entrySet()) {
                    List<double[]> pts = entry.getValue();
                    if (pts.size() < 2) continue;
                    int rgb = channelRgb.getOrDefault(entry.getKey(), 0x45D6C8);
                    drawChannelPeerLinks(vertices, matrix, camera, pts, rgb);
                }
            }
        } finally {
            if (vertices != null) {
                pose.popPose();
                buffers.endBatch(type);
            }
        }
    }

    private static double distanceSquared(double[] a, double[] b) {
        double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        return dx * dx + dy * dy + dz * dz;
    }

    // Prim forest. Keep the nearest edge to each unvisited point and restart at disconnected clusters.
    static int[] linkParents(List<double[]> points) {
        int n = points.size();
        int[] parent = new int[n];
        java.util.Arrays.fill(parent, -1);
        double[] nearest = new double[n];
        java.util.Arrays.fill(nearest, 96.0 * 96.0);
        for (int step = 0; step < n; step++) {
            int u = -1;
            for (int v = 0; v < n; v++) {
                if (nearest[v] >= 0 && (u < 0 || nearest[v] < nearest[u])) u = v;
            }
            if (u < 0) break;
            nearest[u] = -1;
            double[] a = points.get(u);
            for (int v = 0; v < n; v++) {
                if (nearest[v] < 0) continue;
                double d2 = distanceSquared(a, points.get(v));
                if (d2 < nearest[v]) {
                    nearest[v] = d2;
                    parent[v] = u;
                }
            }
        }
        return parent;
    }

    /** Subtle segmented channel-colored beam connecting same-channel Sound Field Devices (MST chain, max 96m). */
    private static void drawChannelPeerLinks(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                             List<double[]> pts, int rgb) {
        float cr = ((rgb >> 16) & 0xFF) / 255.0f;
        float cg = ((rgb >> 8) & 0xFF) / 255.0f;
        float cb = (rgb & 0xFF) / 255.0f;
        int[] parents = linkParents(pts);
        double[] segA = new double[3], segB = new double[3];
        for (int bestV = 0; bestV < parents.length; bestV++) {
            int bestU = parents[bestV];
            if (bestU < 0) continue;
            double[] a = pts.get(bestU), b = pts.get(bestV);
            double dist = Math.sqrt(distanceSquared(a, b));
            if (dist < 0.8) continue;
            int dashes = Math.clamp((int) Math.round(dist / 2.2), 2, 24);
            for (int i = 0; i < dashes; i++) {
                double t0 = (i + 0.15) / dashes;
                double t1 = (i + 0.65) / dashes;
                segA[0] = a[0] + (b[0] - a[0]) * t0;
                segA[1] = a[1] + (b[1] - a[1]) * t0;
                segA[2] = a[2] + (b[2] - a[2]) * t0;
                segB[0] = a[0] + (b[0] - a[0]) * t1;
                segB[1] = a[1] + (b[1] - a[1]) * t1;
                segB[2] = a[2] + (b[2] - a[2]) * t1;
                SelectionRenderer.thickSeg(vertices, matrix, camera, segA, segB, cr, cg, cb, 0.72f, 0.038);
            }
        }
    }

    /** Draws a crisp 4-rib directional projection cone aligned to the lantern's outward mount direction. */
    private static void drawDirectionalCone(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                            double cx, double cy, double cz, double coneLen, String mount,
                                            float r, float g, float b, float outline, double width, SablePlots.Frame frame) {
        float[] dir = SoundDeviceData.mountDirectionVector(mount);
        double dx = dir[0], dy = dir[1], dz = dir[2];
        double ux, uy, uz, vx, vy, vz;
        if (Math.abs(dy) > 0.9) {
            ux = 1.0; uy = 0.0; uz = 0.0;
            vx = 0.0; vy = 0.0; vz = 1.0;
        } else {
            ux = -dz; uy = 0.0; uz = dx;
            vx = 0.0; vy = 1.0; vz = 0.0;
        }
        double coneR = coneLen * 0.68;
        double tipX = cx + dx * coneLen, tipY = cy + dy * coneLen, tipZ = cz + dz * coneLen;
        double[] origin = new double[3], rimPrev = new double[3], rimNext = new double[3];
        project(frame, origin, cx, cy, cz);
        int steps = 16;
        for (int i = 0; i <= steps; i++) {
            double ang = i * Math.PI * 2.0 / steps;
            double ca = Math.cos(ang) * coneR, sa = Math.sin(ang) * coneR;
            double rx = tipX + ux * ca + vx * sa;
            double ry = tipY + uy * ca + vy * sa;
            double rz = tipZ + uz * ca + vz * sa;
            project(frame, rimNext, rx, ry, rz);
            if (i > 0) {
                SelectionRenderer.thickSeg(vertices, matrix, camera, rimPrev, rimNext,
                        r, g, b, outline * 0.85f, width * 0.78);
            }
            if (i < steps && (i % 4 == 0)) {
                SelectionRenderer.thickSeg(vertices, matrix, camera, origin, rimNext,
                        r, g, b, outline * 0.75f, width * 0.72);
            }
            double[] swap = rimPrev;
            rimPrev = rimNext;
            rimNext = swap;
        }
    }

    /** Draws the bound region/path/district contour when the Sound Field Device is in Zone Contour mode. */
    private static void drawBoundZoneContour(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                             double cx, double cy, double cz, CrowdData.Emitter zone,
                                             float r, float g, float b, float outline, double width, SablePlots.Frame frame) {
        double drawY = cy + 0.05;
        if (zone.polygon != null && zone.polygon.size() >= 3) {
            int n = zone.polygon.size();
            double[] p0 = new double[3], p1 = new double[3];
            for (int i = 0; i < n; i++) {
                double[] a = zone.polygon.get(i), bp = zone.polygon.get((i + 1) % n);
                project(frame, p0, a[0], drawY, a[2]);
                project(frame, p1, bp[0], drawY, bp[2]);
                SelectionRenderer.thickSeg(vertices, matrix, camera, p0, p1, r, g, b, outline, width * 1.15);
            }
        } else if (zone.isLine() && zone.path != null && zone.path.size() >= 2) {
            double[] p0 = new double[3], p1 = new double[3];
            for (int i = 0; i + 1 < zone.path.size(); i++) {
                double[] a = zone.path.get(i), bp = zone.path.get(i + 1);
                project(frame, p0, a[0], a[1] + 0.15, a[2]);
                project(frame, p1, bp[0], bp[1] + 0.15, bp[2]);
                SelectionRenderer.thickSeg(vertices, matrix, camera, p0, p1, r, g, b, outline, width * 1.15);
            }
        } else if (zone.a != null && zone.b != null) {
            double x0 = Math.min(zone.a[0], zone.b[0]), x1 = Math.max(zone.a[0], zone.b[0]);
            double z0 = Math.min(zone.a[2], zone.b[2]), z1 = Math.max(zone.a[2], zone.b[2]);
            double[][] corners = {{x0, drawY, z0}, {x1, drawY, z0}, {x1, drawY, z1}, {x0, drawY, z1}};
            double[] p0 = new double[3], p1 = new double[3];
            for (int i = 0; i < 4; i++) {
                double[] a = corners[i], bp = corners[(i + 1) % 4];
                project(frame, p0, a[0], a[1], a[2]);
                project(frame, p1, bp[0], bp[1], bp[2]);
                SelectionRenderer.thickSeg(vertices, matrix, camera, p0, p1, r, g, b, outline, width * 1.15);
            }
        }
        horizontalRing(vertices, matrix, camera, cx, cy, cz, 1.25, r, g, b, outline * 0.9f, width * 0.85, frame);
    }

    /** Clean, uncluttered 5-ring 3D acoustic sphere wireframe (ZERO interior fill!). */
    private static void drawSparseSphere(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                         double cx, double cy, double cz, double radius,
                                         float r, float g, float b, float outline, double width, SablePlots.Frame frame) {
        horizontalRing(vertices, matrix, camera, cx, cy, cz, radius, r, g, b, outline, width, frame);
        double r45 = radius * LAT_45;
        double dy45 = radius * LAT_45;
        horizontalRing(vertices, matrix, camera, cx, cy + dy45, cz, r45, r, g, b, outline * 0.58f, width * 0.70, frame);
        horizontalRing(vertices, matrix, camera, cx, cy - dy45, cz, r45, r, g, b, outline * 0.58f, width * 0.70, frame);
        verticalRing(vertices, matrix, camera, cx, cy, cz, radius, true, r, g, b, outline * 0.74f, width * 0.80, frame);
        verticalRing(vertices, matrix, camera, cx, cy, cz, radius, false, r, g, b, outline * 0.74f, width * 0.80, frame);
    }

    private static void horizontalRing(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                       double cx, double cy, double cz, double radius,
                                       float r, float g, float b, float alpha, double width, SablePlots.Frame frame) {
        double[] prev = new double[3], next = new double[3];
        project(frame, prev, cx + radius, cy, cz);
        for (int i = 1; i <= SEGMENTS; i++) {
            project(frame, next, cx + radius * COS[i], cy, cz + radius * SIN[i]);
            SelectionRenderer.thickSeg(vertices, matrix, camera, prev, next, r, g, b, alpha, width);
            double[] swap = prev;
            prev = next;
            next = swap;
        }
    }

    private static void verticalRing(VertexConsumer vertices, Matrix4f matrix, Vec3 camera,
                                     double cx, double cy, double cz, double radius, boolean alongX,
                                     float r, float g, float b, float alpha, double width, SablePlots.Frame frame) {
        double[] prev = new double[3], next = new double[3];
        project(frame, prev, alongX ? cx + radius : cx, cy, alongX ? cz : cz + radius);
        for (int i = 1; i <= SEGMENTS; i++) {
            double h = radius * COS[i];
            double v = radius * SIN[i];
            project(frame, next, alongX ? cx + h : cx, cy + v, alongX ? cz : cz + h);
            SelectionRenderer.thickSeg(vertices, matrix, camera, prev, next, r, g, b, alpha, width);
            double[] swap = prev;
            prev = next;
            next = swap;
        }
    }

    private static void project(SablePlots.Frame frame, double[] out, double x, double y, double z) {
        Vec3 point = frame == null ? null : frame.toWorld(new Vec3(x, y, z));
        out[0] = point == null ? x : point.x;
        out[1] = point == null ? y : point.y;
        out[2] = point == null ? z : point.z;
    }
}
