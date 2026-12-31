package dev.bustling;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Tracks camera frustum & visible live actors globally so automatic/natural spawns and despawns
 * never pop in or vanish inside the player's camera view, while active UI/tool editing stays instant.
 */
final class CrowdPresence {
    private static final Map<CrowdData.Emitter, Map<Integer, Seen>> VISIBLE = new IdentityHashMap<>();
    private static final double SPAWN_MARGIN = 0.65;
    private static final long INTERACTIVE_EDIT_GRACE_MS = 1800L;

    private static ClientLevel level;
    private static Frustum frustum;
    private static Vec3 cameraPosition, forward;
    private static long frame;
    private static int frameVisibleCount, lastVisibleCount;
    private static long interactiveEditUntilMs;

    private static final class Seen {
        AABB box;
        long frame;
    }

    private CrowdPresence() {}

    static int visibleCount() {
        return WorldSystem.enabled ? lastVisibleCount : 0;
    }

    /** Marks a player-initiated UI or tool edit so crowd changes display immediately on screen. */
    static void markInteractiveEdit() {
        interactiveEditUntilMs = Util.getMillis() + INTERACTIVE_EDIT_GRACE_MS;
    }

    static boolean isBustlingEditScreen(Screen screen) {
        return screen instanceof UiScreen;
    }

    /**
     * True while the player is actively tuning settings in a Bustling UI or just used a Bustling tool.
     * In this mode changes show immediately; during normal walking/idle this is false.
     */
    static boolean immediateEditMode() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && isBustlingEditScreen(mc.screen)) return true;
        return Util.getMillis() < interactiveEditUntilMs;
    }

    /** True during normal walking/idle when natural spawns/despawns must strictly stay outside camera view. */
    static boolean deferNaturalVisibility() {
        return !immediateEditMode() && frustum != null && level != null;
    }

    static void clear() {
        VISIBLE.clear();
        frustum = null;
        cameraPosition = forward = null;
        level = null;
        frameVisibleCount = 0;
        lastVisibleCount = 0;
    }

    static void clearEmitter(CrowdData.Emitter emitter) {
        if (emitter != null) VISIBLE.remove(emitter);
    }

    static void begin(RenderLevelStageEvent event) {
        lastVisibleCount = WorldSystem.enabled ? frameVisibleCount : 0;
        frameVisibleCount = 0;
        CrowdRenderSpace.clear();
        ClientLevel current = Minecraft.getInstance().level;
        if (level != current) {
            clear();
            level = current;
        }
        frustum = event.getFrustum();
        var camera = event.getCamera();
        cameraPosition = camera.getPosition();
        if (WorldSystem.activeEnabled && WorldSystem.viewPrioritizedActivity()) {
            forward = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        } else {
            forward = null;
        }
        if (current != null) CrowdNavigation.beginFrame(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        frame++;
        // Always retain live visible-actor tracking regardless of environmentEnabled
        VISIBLE.values().removeIf(actors -> {
            actors.values().removeIf(actor -> actor.frame < frame - 2);
            return actors.isEmpty();
        });
    }

    static boolean visible(Frustum camera, AABB bounds, CrowdData.Emitter emitter, CrowdSampler.Ghost actor) {
        float swim = CrowdWater.swimBlend(actor.move());
        if (swim > .01f) {
            double reach = .4 * actor.size() * swim;
            bounds = bounds.inflate(reach, 0, reach);
        }
        AABB projected = CrowdRenderSpace.bounds(bounds);
        boolean visible = camera.isVisible(projected);
        if (visible) {
            frameVisibleCount++;
            Map<Integer, Seen> actors = VISIBLE.computeIfAbsent(emitter, ignored -> new HashMap<>());
            Seen seen = actors.computeIfAbsent(actor.idx(), ignored -> new Seen());
            seen.box = projected;
            seen.frame = frame;
        } else {
            Map<Integer, Seen> actors = VISIBLE.get(emitter);
            if (actors != null) actors.remove(actor.idx());
        }
        return visible;
    }

    static boolean outsideSpawnView(double x, double y, double z, float size, SablePlots.Frame space) {
        if (frustum == null) return false;
        double halfWidth = .48 * (size / 1.875) + SPAWN_MARGIN;
        var box = new AABB(x - halfWidth, y - SPAWN_MARGIN, z - halfWidth,
                x + halfWidth, y + size + SPAWN_MARGIN, z + halfWidth);
        return !frustum.isVisible(CrowdRenderSpace.bounds(box, space));
    }

    static boolean hasActivityView(ClientLevel current) {
        return frustum != null && level == current && forward != null;
    }

    static boolean inActivityView(AABB bounds, SablePlots.Frame space, double margin, boolean layout) {
        AABB projected = CrowdRenderSpace.bounds(bounds, space);
        var center = projected.getCenter();
        double depth = (center.x - cameraPosition.x) * forward.x + (center.y - cameraPosition.y) * forward.y
                + (center.z - cameraPosition.z) * forward.z;
        if (layout) {
            depth -= .5 * (projected.getXsize() * Math.abs(forward.x) + projected.getYsize() * Math.abs(forward.y)
                    + projected.getZsize() * Math.abs(forward.z));
        }
        return depth <= WorldSystem.activeRadius && frustum.isVisible(projected.inflate(margin));
    }

    static boolean keep(CrowdData.Emitter emitter, int index) {
        if (emitter == null || frustum == null || level == null) return false;
        Map<Integer, Seen> actors = VISIBLE.get(emitter);
        Seen seen = actors == null ? null : actors.get(index);
        return seen != null && frustum.isVisible(seen.box);
    }

    static boolean hasVisible(CrowdData.Emitter emitter) {
        if (emitter == null || frustum == null || level == null) return false;
        Map<Integer, Seen> actors = VISIBLE.get(emitter);
        if (actors == null || actors.isEmpty()) return false;
        for (Seen seen : actors.values()) {
            if (seen != null && seen.box != null && frustum.isVisible(seen.box)) return true;
        }
        return false;
    }
}
