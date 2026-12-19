package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Replays the previous color pass in Iris without running the crowd simulation again. */
public final class CachedShadowCaster {
    private static final int MAX_CASTERS = 2048;
    private static final double MAX_DISTANCE_SQUARED = 64 * 64;
    private static final IdentityHashMap<CrowdData.Emitter, Boolean> CURRENT = new IdentityHashMap<>();
    private static final HashMap<UUID, ShadowSpace> SPACES = new HashMap<>();

    private record ShadowSpace(SablePlots.Frame frame, Vec3 camera) {}

    private static final class Entry {
        CrowdData.Emitter emitter;
        CrowdSampler.Ghost ghost;
        Entity entity;
        boolean white;

        void clear() { emitter = null; ghost = null; entity = null; }
    }

    private static final class Frame {
        final ArrayList<Entry> entries = new ArrayList<>();
        int size, previousSize;

        void begin() { previousSize = size; size = 0; }
        void finish() { for (int i = size; i < previousSize; i++) entries.get(i).clear(); }
        void clear() { entries.clear(); size = previousSize = 0; }

        Entry next() {
            if (size == entries.size()) entries.add(new Entry());
            return entries.get(size++);
        }
    }

    private static Frame published = new Frame(), writing = new Frame();
    private static ClientLevel world;
    private static boolean recording, hookVisited;

    private CachedShadowCaster() {}

    public static void clear() {
        published.clear();
        writing.begin();
        CURRENT.clear();
        SPACES.clear();
        world = null;
        recording = false;
    }

    public static void beginFrame() {
        var level = Minecraft.getInstance().level;
        if (!WorldSystem.enabled || !WorldSystem.shadows || level == null) {
            clear();
            return;
        }
        if (world != level) {
            clear();
            world = level;
        }
        recording = true;
        writing.clear();
    }

    public static void capture(CrowdData.Emitter row, CrowdSampler.Ghost ghost, Entity entity) {
        if (!recording || !WorldSystem.enabled || !WorldSystem.shadows || row == null || ghost == null || writing.size >= MAX_CASTERS) return;
        if (!Double.isFinite(ghost.x()) || !Double.isFinite(ghost.y()) || !Double.isFinite(ghost.z())
                || !Float.isFinite(ghost.size()) || ghost.size() <= 0) return;
        var entry = writing.next();
        entry.emitter = row;
        entry.ghost = ghost;
        entry.white = AppearanceModes.isWhite(row);
        entry.entity = entry.white ? null : entity;
    }

    public static void endFrame() {
        if (!recording) return;
        recording = false;
        if (!WorldSystem.enabled || !WorldSystem.shadows || Minecraft.getInstance().level != world) {
            clear();
            return;
        }
        writing.finish();
        var old = published;
        published = writing;
        writing = old;
    }

    public static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, float partial, Frustum frustum,
                              double cameraX, double cameraY, double cameraZ) {
        if (!WorldSystem.enabled || !WorldSystem.shadows) return;
        hookVisited = true;
        var level = Minecraft.getInstance().level;
        if (level == null || level != world || published.size == 0) return;
        if (CrowdData.EMITTERS.isEmpty()) {
            clear();
            return;
        }
        CURRENT.clear();
        SPACES.clear();
        for (var row : CrowdData.EMITTERS) if (row != null && row.enabled) CURRENT.put(row, true);
        var camera = new Vec3(cameraX, cameraY, cameraZ);
        try {
            for (int index = 0; index < published.size; index++) {
                Entry entry = published.entries.get(index);
                var row = entry.emitter;
                if (!CURRENT.containsKey(row) || AppearanceModes.isWhite(row) != entry.white) continue;
                var space = row.subLevel == null ? null : SPACES.computeIfAbsent(row.subLevel, id -> {
                    var frame = SablePlots.frame(level, row, true);
                    return frame == null ? null : new ShadowSpace(frame, frame.toPlot(camera));
                });
                if (space == null && row.subLevel != null) continue;
                var ghost = entry.ghost;
                Vec3 localCamera = space == null ? camera : space.camera;
                if (localCamera.distanceToSqr(ghost.x(), ghost.y(), ghost.z()) > MAX_DISTANCE_SQUARED) continue;
                // Iris's terrain-adapted frustum can omit a moving plot. The shadow map clips its projected geometry.
                if (frustum != null && space == null) {
                    double radius = Math.max(.18, .3 * ghost.size() / 1.875), height = Math.max(.4, ghost.size());
                    if (!frustum.isVisible(new AABB(ghost.x() - radius, ghost.y() - .2, ghost.z() - radius,
                            ghost.x() + radius, ghost.y() + height + .2, ghost.z() + radius))) continue;
                }
                ShadowGeometry.render(row, ghost, entry.white, entry.entity, pose, buffers, partial,
                        localCamera, space == null ? null : space.frame);
            }
        } finally {
            CURRENT.clear();
            SPACES.clear();
        }
    }

    public static boolean hookVisited() { return hookVisited; }
    static int entryCount() { return published.size; }
}
