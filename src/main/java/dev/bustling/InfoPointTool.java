package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

public final class InfoPointTool {
    private record Label(Component text, float x, int color, Matrix4f pose) {}
    private record WaypointUndo(CrowdData.Emitter point, CrowdData.Emitter owner, String dimension,
                                String chain, boolean closedLoop) {}
    private static final InfoPoints.Type[] TYPES = InfoPoints.Type.values();
    private static final Deque<WaypointUndo> WAYPOINT_UNDO = new ArrayDeque<>();
    private static int mode;
    private static String activeChain;
    private static CrowdData.Emitter activeChainOwner;
    private static String activeChainDimension;
    private static boolean activeChainPrepend;
    private static CrowdData.Emitter selectedPoint;
    private static boolean movingPoint, moveDirty;
    private static boolean rotatingPoint, rotateDirty, altScrolled;
    private static Double preRotateYaw;
    private static Vec3 pendingAnchor;
    private static InfoPoints.Type pendingType;
    private static String pendingDimension;
    private static double pendingRadius = 8.0;

    private InfoPointTool() {}

    static boolean deleting() { return mode == TYPES.length; }
    static boolean waypointMode() { return !deleting() && TYPES[mode] == InfoPoints.Type.WAYPOINT; }
    static boolean hasActiveChain() { return waypointMode() && activeChain != null; }
    static boolean hasPendingRadius() { return pendingAnchor != null && pendingType != null; }

    static void cancelPendingRadius() {
        pendingAnchor = null;
        pendingType = null;
        pendingDimension = null;
        pendingRadius = 8.0;
    }

    private static boolean usesRadiusPlacement(InfoPoints.Type type) {
        return type == InfoPoints.Type.INTEREST || type == InfoPoints.Type.AVERSION || type == InfoPoints.Type.GUIDE;
    }

    private static double computePendingRadius(Minecraft mc) {
        if (mc.player == null || pendingAnchor == null) return pendingRadius;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1).normalize();
        double dy = pendingAnchor.y - eye.y;
        double raw = pendingRadius;
        if (Math.abs(look.y) > 0.03 && dy / look.y > 0.05) {
            double t = Math.min(96.0, dy / look.y);
            double hx = eye.x + look.x * t;
            double hz = eye.z + look.z * t;
            raw = Math.hypot(hx - pendingAnchor.x, hz - pendingAnchor.z);
        } else {
            Vec3 toCenter = pendingAnchor.subtract(eye);
            double dist = Math.max(2.0, toCenter.length());
            Vec3 dirCenter = toCenter.scale(1.0 / dist);
            double dot = Compat1201.clamp(dirCenter.dot(look), -1.0, 1.0);
            double angle = Math.acos(dot);
            raw = dist * Math.tan(Math.min(angle, 1.38));
        }
        double snapped = Math.round(raw * 2.0) * 0.5;
        return Compat1201.clamp(snapped, 1.0, InfoPoints.MAX_RADIUS);
    }

    static String modeKey() { return deleting() ? "common.delete" : "point." + TYPES[mode].key(); }

    static String hudDetail(Minecraft mc) {
        if (mc.level == null || mc.player == null) return Texts.tr("common.not_selected");
        String dim = mc.level.dimension().location().toString();
        if (hasPendingRadius()) {
            if (!dim.equals(pendingDimension)) {
                cancelPendingRadius();
            } else {
                pendingRadius = computePendingRadius(mc);
                return Texts.tr("point.confirm_radius_hud", String.format(java.util.Locale.ROOT, "%.1f", pendingRadius));
            }
        }
        CrowdData.Emitter hovered = target(mc);
        if (deleting()) {
            if (hovered == null) return Texts.tr("common.not_selected");
            if (InfoPoints.isWaypoint(hovered)) {
                var owner = SpawnPoints.chainOwner(hovered);
                String chain = InfoPoints.waypointChain(hovered);
                int count = chain == null ? 1 : SpawnPoints.waypoints(owner, dim, chain).size();
                return chain == null ? SpawnPoints.waypointLabel(hovered)
                        : Texts.tr("hud.path_points", Texts.tr("point.route_short", chain), count);
            }
            return pointTitle(hovered, InfoPoints.type(hovered));
        }
        if (hasActiveChain()) {
            var points = SpawnPoints.waypoints(activeChainOwner, dim, activeChain);
            return Texts.tr("hud.path_points", Texts.tr("point.route_short", activeChain), points.size());
        }
        CrowdData.Emitter focused = selectedPoint != null && CrowdData.EMITTERS.contains(selectedPoint)
                && dim.equals(selectedPoint.dim) ? selectedPoint : hovered;
        if (focused != null) {
            var type = InfoPoints.type(focused);
            if (type == InfoPoints.Type.WAYPOINT) {
                var owner = SpawnPoints.chainOwner(focused);
                String chain = InfoPoints.waypointChain(focused);
                int count = chain == null ? 1 : SpawnPoints.waypoints(owner, dim, chain).size();
                return Texts.tr("hud.path_points", SpawnPoints.waypointLabel(focused), count);
            }
            var owner = PointCoverage.owner(focused);
            String ownerName = owner == null ? Texts.tr("common.not_selected") : owner.id;
            if (type == InfoPoints.Type.SPAWN) {
                return ownerName + " · " + (int)Math.round(InfoPoints.yawDegrees(focused)) + "°";
            }
            return ownerName;
        }
        Vec3 aim = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        CrowdData.Emitter owner = aim == null ? null : PointCoverage.ownerAt(dim, aim);
        return owner == null ? Texts.tr("common.not_selected") : owner.id;
    }
    static int color() {
        if (deleting()) return 0xe95c64;
        return switch (TYPES[mode]) {
            case INTEREST -> 0x82e8ad;
            case AVERSION -> 0xeeb165;
            case GUIDE -> 0x82beff;
            case SPAWN -> 0xb87cf6;
            case WAYPOINT -> 0xf2f4f8;
        };
    }

    static void clearChain() {
        activeChain = null;
        activeChainOwner = null;
        activeChainDimension = null;
        activeChainPrepend = false;
    }

    static void clear() {
        clearChain();
        cancelPendingRadius();
        WAYPOINT_UNDO.clear();
        selectedPoint = null;
        movingPoint = false;
        moveDirty = false;
        rotatingPoint = false;
        rotateDirty = false;
        altScrolled = false;
        preRotateYaw = null;
    }

    static boolean active(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.screen == null
                && ToolItems.kind(mc.player.getMainHandItem()) == ToolItems.Kind.POINT
                && ClientCrowdStore.planningReady() && LayoutFilter.shows(LayoutFilter.Kind.POINT);
    }

    static void noteAltScrolled() {
        if (!rotatingPoint) return;
        altScrolled = true;
        if (selectedPoint != null) selectedPoint.pointYaw = preRotateYaw;
        rotateDirty = false;
    }

    static void tick(Minecraft mc) {
        if (hasPendingRadius()) {
            if (!active(mc) || mc.level == null || !mc.level.dimension().location().toString().equals(pendingDimension)) {
                cancelPendingRadius();
            } else {
                pendingRadius = computePendingRadius(mc);
            }
        }
        drag(mc);
    }

    public static void drag(Minecraft mc) {
        if (selectedPoint != null && (!CrowdData.EMITTERS.contains(selectedPoint) || !InfoPoints.isPoint(selectedPoint))) {
            selectedPoint = null;
        }
        if (!active(mc) || selectedPoint == null || !mc.isWindowActive()
                || !selectedPoint.dim.equals(mc.level.dimension().location().toString())) {
            if (movingPoint) finishMove();
            if (rotatingPoint) finishRotate();
            return;
        }
        if (Screen.hasControlDown()) {
            if (rotatingPoint) finishRotate();
            movingPoint = true;
        } else {
            if (movingPoint) finishMove();
            if (Screen.hasAltDown() && InfoPoints.isSpawn(selectedPoint)) {
                if (!rotatingPoint) {
                    rotatingPoint = true;
                    altScrolled = false;
                    rotateDirty = false;
                    preRotateYaw = selectedPoint.pointYaw;
                    orientToAim(mc);
                }
            } else if (rotatingPoint) {
                finishRotate();
            }
        }
    }

    public static void afterTurn(Minecraft mc) {
        if (!active(mc) || selectedPoint == null || !CrowdData.EMITTERS.contains(selectedPoint)) return;
        if (movingPoint) {
            Vec3 location = ToolAim.layoutRay(mc.player, ToolAim.REACH);
            if (location == null || !mc.level.getWorldBorder().isWithinBounds(location.x, location.z)) return;
            if (SablePlots.reserved(mc.level, location.x, location.z)) return;
            selectedPoint.a = new double[]{location.x, location.y, location.z};
            selectedPoint.b = selectedPoint.a.clone();
            moveDirty = true;
        } else if (rotatingPoint) {
            orientToAim(mc);
        }
    }

    private static void orientToAim(Minecraft mc) {
        if (!rotatingPoint || altScrolled || selectedPoint == null || !InfoPoints.isSpawn(selectedPoint)) return;
        Vec3 aim = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        double dx = 0, dz = 0;
        if (aim != null) {
            dx = aim.x - selectedPoint.a[0];
            dz = aim.z - selectedPoint.a[2];
        }
        if (Math.hypot(dx, dz) <= .20) {
            var look = mc.player.getViewVector(1);
            dx = look.x;
            dz = look.z;
        }
        if (Math.hypot(dx, dz) <= 1e-4) return;
        double deg = Math.round(Math.toDegrees(Math.atan2(dx, dz))) % 360;
        if (deg < 0) deg += 360;
        if (!Double.valueOf(deg).equals(selectedPoint.pointYaw)) {
            selectedPoint.pointYaw = deg;
            rotateDirty = true;
        }
    }

    private static void finishMove() {
        movingPoint = false;
        if (!moveDirty) return;
        moveDirty = false;
        PointCoverage.clear();
        CrowdData.save();
        ToolSounds.commit();
    }

    private static void finishRotate() {
        boolean save = rotatingPoint && !altScrolled && rotateDirty;
        rotatingPoint = false;
        rotateDirty = false;
        altScrolled = false;
        preRotateYaw = null;
        if (save) {
            CrowdData.save();
            ToolSounds.commit();
        }
    }

    static void finishChain() {
        if (activeChain == null) return;
        String finished = activeChain;
        clearChain();
        ToolSounds.commit();
        ToolHud.notify(Texts.tr("point.waypoint_finished", finished));
    }

    static void cycle(int direction) {
        cancelPendingRadius();
        mode = Math.floorMod(mode + direction, TYPES.length + 1);
        if (!waypointMode()) clearChain();
        ToolHud.flash();
        ToolSounds.pointMode(deleting(), mode);
    }

    static boolean scrollRotate(Minecraft mc, double delta) {
        if (mc.player == null || mc.level == null || mc.screen != null || delta == 0
                || Screen.hasAltDown() || !Screen.hasShiftDown()
                || ToolItems.kind(mc.player.getMainHandItem()) != ToolItems.Kind.POINT) return false;
        var point = target(mc);
        if (point == null || !InfoPoints.isSpawn(point) || !ClientCrowdStore.planningReady()) return false;
        double next = (InfoPoints.yawDegrees(point) + (delta > 0 ? 15 : -15)) % 360;
        if (next < 0) next += 360;
        point.pointYaw = next;
        CrowdData.save();
        ToolSounds.step(delta > 0);
        ToolHud.notify(Texts.tr("point.spawn_angle_hud", (int)Math.round(next)));
        return true;
    }

    static void key(InputEvent.Key event) {
        var mc = Minecraft.getInstance();
        if (event.getAction() != GLFW.GLFW_PRESS || !active(mc)) return;
        if (event.getKey() == GLFW.GLFW_KEY_ESCAPE && hasPendingRadius()) {
            cancelPendingRadius();
            ToolSounds.step(false);
            return;
        }
        if (event.getKey() != GLFW.GLFW_KEY_DELETE) return;
        CrowdData.Emitter victim = selectedPoint != null && CrowdData.EMITTERS.contains(selectedPoint)
                && InfoPoints.isPoint(selectedPoint) ? selectedPoint : target(mc);
        if (victim == null || !deleteSinglePoint(victim)) return;
        CrowdData.save();
        ToolSounds.remove();
        ToolHud.notify(Texts.tr("point.deleted"));
    }

    static void attack(Minecraft mc) {
        if (deleting()) {
            if (!ClientCrowdStore.planningReady() || !LayoutFilter.shows(LayoutFilter.Kind.POINT)) return;
            var row = target(mc);
            if (row == null) return;
            if (InfoPoints.isWaypoint(row)) {
                var owner = SpawnPoints.chainOwner(row);
                String dim = row.dim;
                String chain = InfoPoints.waypointChain(row);
                if (chain != null) {
                    var members = SpawnPoints.waypoints(owner, dim, chain);
                    if (members.isEmpty()) return;
                    for (var member : members) clearIfSelected(member);
                    CrowdData.EMITTERS.removeAll(members);
                    WAYPOINT_UNDO.removeIf(entry -> members.contains(entry.point())
                            || Objects.equals(entry.dimension(), dim) && entry.owner() == owner && chain.equals(entry.chain()));
                    if (chain.equals(activeChain) && owner == activeChainOwner && dim.equals(activeChainDimension)) {
                        clearChain();
                    }
                    CrowdData.save();
                    ToolSounds.remove();
                    ToolHud.notify(Texts.tr("point.waypoint_chain_deleted", chain));
                    return;
                }
            }
            if (!deleteSinglePoint(row)) return;
            CrowdData.save();
            ToolSounds.remove();
            ToolHud.notify(Texts.tr("point.deleted"));
        } else place(mc);
    }

    private static void clearIfSelected(CrowdData.Emitter row) {
        if (selectedPoint != row) return;
        selectedPoint = null;
        movingPoint = false;
        moveDirty = false;
        rotatingPoint = false;
        rotateDirty = false;
        altScrolled = false;
        preRotateYaw = null;
    }

    private static boolean deleteSinglePoint(CrowdData.Emitter row) {
        var owner = InfoPoints.isWaypoint(row) ? SpawnPoints.chainOwner(row) : null;
        String dim = row.dim;
        String chain = InfoPoints.isWaypoint(row) ? InfoPoints.waypointChain(row) : null;
        clearIfSelected(row);
        if (!CrowdData.EMITTERS.remove(row)) return false;
        WAYPOINT_UNDO.removeIf(entry -> entry.point() == row && !entry.closedLoop());
        if (chain != null) {
            SpawnPoints.reindexChain(owner, dim, chain);
            if (chain.equals(activeChain) && owner == activeChainOwner && dim.equals(activeChainDimension)
                    && SpawnPoints.waypoints(owner, dim, chain).isEmpty()) {
                clearChain();
            }
        }
        return true;
    }

    private static void place(Minecraft mc) {
        if (!ClientCrowdStore.planningReady()) return;
        String dimension = mc.level.dimension().location().toString();
        if (hasPendingRadius()) {
            if (!dimension.equals(pendingDimension)) {
                cancelPendingRadius();
                return;
            }
            double confirmedRadius = computePendingRadius(mc);
            var placedType = pendingType;
            var point = InfoPoints.create(pendingDimension, pendingAnchor);
            point.pointType = placedType.key();
            point.pointRadius = confirmedRadius;
            CrowdData.EMITTERS.add(point);
            selectedPoint = point;
            cancelPendingRadius();
            CrowdData.save();
            ToolSounds.commit();
            ToolHud.notify(Texts.tr("point.placed_radius", Texts.tr("point." + placedType.key()),
                    String.format(java.util.Locale.ROOT, "%.1f", confirmedRadius)));
            return;
        }
        var hoveredPoint = target(mc);
        Vec3 location = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        CrowdData.Emitter existing = hoveredPoint != null ? hoveredPoint : pick(mc, location);
        var type = TYPES[mode];

        if (existing != null) {
            if (type == InfoPoints.Type.WAYPOINT && InfoPoints.isWaypoint(existing)) {
                var owner = SpawnPoints.chainOwner(existing);
                String chain = InfoPoints.waypointChain(existing);
                if (chain != null && hasActiveChain() && chain.equals(activeChain) && owner == activeChainOwner
                        && dimension.equals(activeChainDimension)) {
                    var chainPoints = SpawnPoints.waypoints(owner, dimension, chain);
                    boolean closeMatch = !chainPoints.isEmpty() && (!activeChainPrepend
                            ? existing == Compat1201.first(chainPoints) : existing == Compat1201.last(chainPoints));
                    if (closeMatch && chainPoints.size() >= 3 && !SpawnPoints.isClosedChain(owner, dimension, chain)) {
                        SpawnPoints.setChainClosed(owner, dimension, chain, true);
                        WAYPOINT_UNDO.push(new WaypointUndo(existing, owner, dimension, chain, true));
                        CrowdData.save();
                        clearChain();
                        selectedPoint = existing;
                        ToolSounds.commit();
                        ToolHud.notify(Texts.tr("point.waypoint_closed", chain));
                        return;
                    }
                } else if (chain != null && !hasActiveChain()) {
                    int endpoint = SpawnPoints.endpointKind(existing);
                    if (endpoint != 0) {
                        activeChain = chain;
                        activeChainOwner = owner;
                        activeChainDimension = dimension;
                        activeChainPrepend = endpoint < 0;
                        selectedPoint = existing;
                        ToolSounds.step(true);
                        ToolHud.notify(Texts.tr("point.waypoint_resumed", SpawnPoints.waypointLabel(existing)));
                        return;
                    }
                }
            }
            selectedPoint = selectedPoint == existing && !movingPoint ? null : existing;
            ToolSounds.step(selectedPoint != null);
            return;
        }

        if (location == null) return;
        if (SablePlots.reserved(mc.level, location.x, location.z)) {
            ToolHud.notify(Texts.tr("notice.sable_devices_only"));
            return;
        }
        if (usesRadiusPlacement(type)) {
            pendingAnchor = location;
            pendingType = type;
            pendingDimension = dimension;
            pendingRadius = 1.0;
            ToolSounds.step(true);
            ToolHud.notify(Texts.tr("point.drag_radius_hint"));
            return;
        }
        var point = InfoPoints.create(dimension, location);
        point.pointType = type.key();
        if (type == InfoPoints.Type.SPAWN) {
            var look = mc.player.getViewVector(1);
            double yawDeg = Math.toDegrees(Math.atan2(look.x, look.z));
            double snapped = Math.round(yawDeg / 5.0) * 5.0 % 360;
            if (snapped < 0) snapped += 360;
            point.pointYaw = snapped;
            point.spawnMode = InfoPoints.SpawnMode.STANDARD.key();
            point.spawnCount = 1;
            var owner = PointCoverage.ownerAt(dimension, location);
            if (owner != null) point.spawnTarget = SpawnPoints.resolveTargetKey(owner, null);
        } else if (type == InfoPoints.Type.WAYPOINT) {
            var owner = SpawnPoints.chainOwnerAt(dimension, location.x, location.y, location.z);
            if (activeChain != null && (!dimension.equals(activeChainDimension)
                    || owner != activeChainOwner
                    || SpawnPoints.waypoints(owner, dimension, activeChain).isEmpty())) {
                clearChain();
            }
            if (activeChain == null) {
                String free = SpawnPoints.nextFreeChain(owner, dimension);
                if (free == null) {
                    ToolHud.notify(Texts.tr("point.waypoint_limit"));
                    return;
                }
                activeChain = free;
                activeChainOwner = owner;
                activeChainDimension = dimension;
                activeChainPrepend = false;
            }
            if (activeChainPrepend) {
                SpawnPoints.insertAtFront(owner, dimension, activeChain, point);
            } else {
                point.waypointChain = activeChain;
                point.waypointOrder = SpawnPoints.nextOrder(owner, dimension, activeChain);
            }
            if (SpawnPoints.isClosedChain(owner, dimension, activeChain)) point.waypointClosed = Boolean.TRUE;
            CrowdData.EMITTERS.add(point);
            WAYPOINT_UNDO.push(new WaypointUndo(point, owner, dimension, activeChain, false));
            selectedPoint = point;
            CrowdData.save();
            ToolSounds.commit();
            ToolHud.notify(Texts.tr("point.waypoint_placed", SpawnPoints.waypointLabel(point)));
            return;
        }
        CrowdData.EMITTERS.add(point);
        selectedPoint = point;
        CrowdData.save();
        ToolSounds.commit();
        ToolHud.notify(Texts.tr("point.placed"));
    }

    private static CrowdData.Emitter pick(Minecraft mc, Vec3 location) {
        if (location == null) return null;
        String dimension = mc.level.dimension().location().toString();
        CrowdData.Emitter target = null;
        double best = Double.POSITIVE_INFINITY;
        for (var point : CrowdData.EMITTERS) {
            if (!InfoPoints.isPoint(point) || !dimension.equals(point.dim)) continue;
            double distance = InfoPoints.hitDistance(point, location);
            if (distance >= best) continue;
            best = distance;
            target = point;
        }
        return target;
    }

    static void rightClick(Minecraft mc) {
        if (!ClientCrowdStore.planningReady() || !LayoutFilter.shows(LayoutFilter.Kind.POINT)) return;
        if (hasPendingRadius()) {
            cancelPendingRadius();
            ToolSounds.step(false);
            ToolHud.notify(Texts.tr("point.radius_cancelled"));
            return;
        }
        if (waypointMode() && Screen.hasAltDown()) {
            undoLastWaypoint(mc);
            return;
        }
        if (hasActiveChain()) {
            finishChain();
            return;
        }
        open(mc);
    }

    private static void undoLastWaypoint(Minecraft mc) {
        String dim = mc.level.dimension().location().toString();
        while (!WAYPOINT_UNDO.isEmpty()) {
            var action = WAYPOINT_UNDO.pop();
            if (!Objects.equals(dim, action.dimension())) continue;
            if (action.closedLoop()) {
                var points = SpawnPoints.waypoints(action.owner(), dim, action.chain());
                if (points.size() < 3 || !SpawnPoints.isClosedChain(action.owner(), dim, action.chain())) continue;
                SpawnPoints.setChainClosed(action.owner(), dim, action.chain(), false);
                activeChain = action.chain();
                activeChainOwner = action.owner();
                activeChainDimension = dim;
                activeChainPrepend = false;
                selectedPoint = Compat1201.last(points);
                CrowdData.save();
                ToolSounds.step(false);
                ToolHud.notify(Texts.tr("history.undone"));
                return;
            }
            if (CrowdData.EMITTERS.contains(action.point())) {
                deleteSinglePoint(action.point());
                if (action.chain() != null) {
                    var remaining = SpawnPoints.waypoints(action.owner(), dim, action.chain());
                    if (!remaining.isEmpty()) {
                        activeChain = action.chain();
                        activeChainOwner = action.owner();
                        activeChainDimension = dim;
                        selectedPoint = activeChainPrepend ? Compat1201.first(remaining) : Compat1201.last(remaining);
                    }
                }
                CrowdData.save();
                ToolSounds.remove();
                ToolHud.notify(Texts.tr("history.undone"));
                return;
            }
        }
        if (hasActiveChain() && Objects.equals(dim, activeChainDimension)) {
            var points = SpawnPoints.waypoints(activeChainOwner, dim, activeChain);
            if (!points.isEmpty()) {
                CrowdData.Emitter tail = activeChainPrepend ? Compat1201.first(points) : Compat1201.last(points);
                deleteSinglePoint(tail);
                var remaining = SpawnPoints.waypoints(activeChainOwner, dim, activeChain);
                if (!remaining.isEmpty()) selectedPoint = activeChainPrepend ? Compat1201.first(remaining) : Compat1201.last(remaining);
                CrowdData.save();
                ToolSounds.remove();
                ToolHud.notify(Texts.tr("history.undone"));
                return;
            }
        }
        ToolHud.notify(Texts.tr("history.no_undo"));
    }

    static void open(Minecraft mc) {
        if (!ClientCrowdStore.planningReady() || !LayoutFilter.shows(LayoutFilter.Kind.POINT)) return;
        var point = target(mc);
        if (point != null) {
            selectedPoint = point;
            mc.setScreen(new InfoPointScreen(CrowdEdits.key(point), null));
        }
    }

    static CrowdData.Emitter hovered(Minecraft mc) {
        return target(mc);
    }

    private static CrowdData.Emitter target(Minecraft mc) {
        var eyes = mc.player.getEyePosition();
        var end = eyes.add(mc.player.getViewVector(1).scale(ToolAim.REACH));
        var hit = mc.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.WATER, mc.player));
        var unobstructed = hit.getLocation();
        String dimension = mc.level.dimension().location().toString();
        CrowdData.Emitter nearest = null;
        double distance = eyes.distanceToSqr(unobstructed);
        for (var row : CrowdData.EMITTERS) {
            if (!InfoPoints.isPoint(row) || !dimension.equals(row.dim)) continue;
            var a = row.a;
            if (eyes.distanceToSqr(a[0], a[1], a[2]) > (ToolAim.REACH + 2) * (ToolAim.REACH + 2)) continue;
            var box = new AABB(a[0] - .50, a[1] - .02, a[2] - .50, a[0] + .50, a[1] + 1.16, a[2] + .50);
            var intersection = box.clip(eyes, unobstructed);
            if (intersection.isEmpty()) continue;
            double squared = eyes.distanceToSqr(intersection.get());
            if (squared >= distance) continue;
            distance = squared;
            nearest = row;
        }
        return nearest == null ? pick(mc, ToolAim.layoutRay(mc.player, ToolAim.REACH)) : nearest;
    }

    static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS
                || !LayoutFilter.shows(LayoutFilter.Kind.POINT) || !ToolAim.holdingTool()
                || !RenderPolicy.allowToolRender()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        String dimension = mc.level.dimension().location().toString();
        var item = ToolAim.activeTool(mc);
        if (item != ToolItems.Kind.POINT && hasActiveChain()) clearChain();
        if (item != ToolItems.Kind.POINT && hasPendingRadius()) cancelPendingRadius();
        boolean deleting = item == ToolItems.Kind.POINT && deleting();
        var hovered = (item == ToolItems.Kind.POINT || item == ToolItems.Kind.COPY) ? target(mc) : null;
        var deletingChainOwner = deleting && hovered != null && InfoPoints.isWaypoint(hovered)
                ? SpawnPoints.chainOwner(hovered) : null;
        String deletingChain = deleting && hovered != null && InfoPoints.isWaypoint(hovered)
                ? InfoPoints.waypointChain(hovered) : null;
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = OverlayQuads.layer();
        var labels = new ArrayList<Label>();
        var consumer = buffers.getBuffer(layer);
        var matrix = pose.last().pose();
        record ChainKey(CrowdData.Emitter owner, String chain) {}
        Map<ChainKey, List<CrowdData.Emitter>> chains = new LinkedHashMap<>();

        for (var row : CrowdData.EMITTERS) {
            if (!InfoPoints.isPoint(row) || !dimension.equals(row.dim)) continue;
            var type = InfoPoints.type(row);
            if (type == InfoPoints.Type.WAYPOINT) {
                String chain = InfoPoints.waypointChain(row);
                if (chain != null) {
                    chains.computeIfAbsent(new ChainKey(SpawnPoints.chainOwner(row), chain), k -> new ArrayList<>()).add(row);
                }
            }
            var a = row.a;
            double distance = camera.distanceToSqr(a[0], a[1], a[2]);
            if (distance > 96 * 96) continue;
            boolean unreachable = !PointCoverage.reachable(row);
            boolean red = unreachable || deleting && (hovered == row
                    || deletingChain != null && type == InfoPoints.Type.WAYPOINT
                       && Objects.equals(deletingChain, InfoPoints.waypointChain(row))
                       && SpawnPoints.chainOwner(row) == deletingChainOwner);
            boolean selected = item == ToolItems.Kind.POINT && selectedPoint == row;
            double x = a[0] - camera.x, y = a[1] + .18 - camera.y, z = a[2] - camera.z;

            if (type == InfoPoints.Type.WAYPOINT) {
                if (selected) disc(consumer, matrix, x, y - .002, z, .29, 24, .56f, .96f, .92f, .92f);
                disc(consumer, matrix, x, y, z, .24, 24, .12f, .15f, .19f, .92f);
                disc(consumer, matrix, x, y + .003, z, .18, 24,
                        red ? 1f : selected ? .68f : hovered == row ? .72f : 1f,
                        red ? .35f : selected ? .98f : hovered == row ? .95f : 1f,
                        red ? .39f : selected ? .94f : 1f, 1f);
            } else {
                if (selected) ring(consumer, matrix, x, y - .002, z, .46, 32, .56f, .96f, .92f, .88f, .07);
                ring(consumer, matrix, x, y, z, .36, 32, .12f, .15f, .19f, .9f, .14);
                ring(consumer, matrix, x, y + .003, z, .36, 32, red ? 1f : selected ? .56f : hovered == row ? .63f : 1f,
                        red ? .35f : selected ? .96f : hovered == row ? .95f : 1f, red ? .39f : 1f, 1f, .075);
                if (type == InfoPoints.Type.SPAWN) {
                    drawArrow(consumer, matrix, x, y + .006, z, InfoPoints.yawRadians(row),
                            red ? 1f : .72f, red ? .35f : .49f, red ? .39f : .96f);
                }
                if ((hovered == row || selected) && item == ToolItems.Kind.POINT && type != InfoPoints.Type.SPAWN) {
                    ring(consumer, matrix, x, y, z, InfoPoints.radius(row), 64, 1f,
                            red ? .35f : .95f, red ? .39f : 1f, .38f, .08);
                }
            }
            if (distance > 36 * 36 && hovered != row && !selected) continue;
            String title = pointTitle(row, type);
            var text = Component.literal(unreachable ? Texts.tr("point.unreachable_label", title) : title)
                    .withStyle(ChatFormatting.BOLD);
            float half = mc.font.width(text) / 2f;
            float scale = (float)Compat1201.clamp(.032 + .00115 * (Math.sqrt(distance) - 4), .032, .061);
            pose.pushPose();
            pose.translate(x, a[1] + .80 - camera.y, z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(-scale, -scale, scale);
            var labelPose = new Matrix4f(pose.last().pose());
            pose.popPose();
            int accent = 0xff000000 | (red ? InfoPoints.UNREACHABLE_COLOR : type.color);
            labelQuad(consumer, labelPose, half + 5, -8, -6, accent);
            labelQuad(consumer, labelPose, half + 5, -6, 6, 0xf21a222b);
            labels.add(new Label(text, -half, unreachable ? accent : 0xfffafafd, labelPose));
        }

        double dashPhase = PlannerDashes.phase(1.2, -1.2);
        for (var entry : chains.entrySet()) {
            var points = entry.getValue();
            points.sort((a, b) -> {
                int cmp = Integer.compare(InfoPoints.waypointOrder(a), InfoPoints.waypointOrder(b));
                return cmp != 0 ? cmp : a.id.compareTo(b.id);
            });
            boolean closed = points.size() >= 3 && points.stream().anyMatch(InfoPoints::waypointClosed);
            boolean chainRed = deletingChain != null && deletingChain.equals(entry.getKey().chain())
                    && entry.getKey().owner() == deletingChainOwner;
            double offset = dashPhase;
            for (int i = 1; i < points.size(); i++) {
                double[] p1 = points.get(i - 1).a, p2 = points.get(i).a;
                offset = drawDashedLine(consumer, matrix, camera, p1, p2, offset,
                        1f, chainRed ? .35f : 1f, chainRed ? .39f : 1f, .92f);
            }
            if (closed) {
                offset = drawDashedLine(consumer, matrix, camera, Compat1201.last(points).a, Compat1201.first(points).a,
                        offset, 1f, chainRed ? .35f : 1f, chainRed ? .39f : 1f, .92f);
            }
            if (!closed && hasActiveChain() && dimension.equals(activeChainDimension)
                    && entry.getKey().chain().equals(activeChain)
                    && entry.getKey().owner() == activeChainOwner && !points.isEmpty()) {
                double[] anchor = (activeChainPrepend ? Compat1201.first(points) : Compat1201.last(points)).a;
                boolean canClose = points.size() >= 3 && hovered == (activeChainPrepend ? Compat1201.last(points) : Compat1201.first(points));
                if (canClose) {
                    drawDashedLine(consumer, matrix, camera, anchor, hovered.a, offset, .58f, .96f, .86f, .92f);
                } else {
                    Vec3 aim = ToolAim.layoutRay(mc.player, ToolAim.REACH);
                    if (aim != null) {
                        drawDashedLine(consumer, matrix, camera, anchor,
                                new double[]{aim.x, aim.y, aim.z}, offset, .82f, .95f, 1f, .65f);
                    }
                }
            }
        }

        if (hasPendingRadius() && dimension.equals(pendingDimension)) {
            double rad = computePendingRadius(mc);
            pendingRadius = rad;
            double px = pendingAnchor.x - camera.x, py = pendingAnchor.y + .18 - camera.y, pz = pendingAnchor.z - camera.z;
            int col = pendingType.color;
            float cr = ((col >> 16) & 255) / 255f;
            float cg = ((col >> 8) & 255) / 255f;
            float cb = (col & 255) / 255f;
            disc(consumer, matrix, px, py - .01, pz, rad, 64, cr, cg, cb, .14f);
            ring(consumer, matrix, px, py, pz, rad, 64, cr, cg, cb, .92f, .10);
            ring(consumer, matrix, px, py + .004, pz, .42, 32, 1f, 1f, 1f, .95f, .09);
            String previewText = Texts.tr("point." + pendingType.key()) + " · " + String.format(java.util.Locale.ROOT, "%.1fm", rad);
            var text = Component.literal(previewText).withStyle(ChatFormatting.BOLD);
            float half = mc.font.width(text) / 2f;
            double distSq = camera.distanceToSqr(pendingAnchor.x, pendingAnchor.y, pendingAnchor.z);
            float scale = (float) Compat1201.clamp(.032 + .00115 * (Math.sqrt(distSq) - 4), .032, .061);
            pose.pushPose();
            pose.translate(px, pendingAnchor.y + .85 - camera.y, pz);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(-scale, -scale, scale);
            var labelPose = new Matrix4f(pose.last().pose());
            pose.popPose();
            labelQuad(consumer, labelPose, half + 5, -8, -6, 0xff000000 | col);
            labelQuad(consumer, labelPose, half + 5, -6, 6, 0xf21a222b);
            labels.add(new Label(text, -half, 0xfffafafd, labelPose));
        }

        buffers.endBatch(layer);
        for (var label : labels) {
            ShaderOverlayPass.drawLabelText(mc.font, label.text(), label.x(), -4, label.color(), label.pose(), buffers);
        }
        if (!labels.isEmpty()) buffers.endBatch();
    }

    private static String pointTitle(CrowdData.Emitter row, InfoPoints.Type type) {
        if (type == InfoPoints.Type.WAYPOINT) return SpawnPoints.waypointLabel(row);
        String base = Texts.tr("point." + type.key());
        if (type == InfoPoints.Type.SPAWN) {
            var spawnMode = InfoPoints.spawnMode(row);
            if (spawnMode == InfoPoints.SpawnMode.ROUTE) {
                String chain = InfoPoints.waypointChain(row);
                if (chain != null) return base + " · " + Texts.tr("point.route_short", chain);
            } else if (spawnMode == InfoPoints.SpawnMode.IDLE) {
                return base + " · " + Texts.tr("point.spawn_mode_idle");
            }
        }
        return base;
    }

    private static double drawDashedLine(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                         double[] a, double[] b, double phase,
                                         float red, float green, float blue, float alpha) {
        double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance < 1e-4) return phase;
        var clip = PlannerDashes.clip(a[0], a[2], b[0], b[2],
                camera.x - 96, camera.z - 96, camera.x + 96, camera.z + 96);
        var nearby = PlannerDashes.clipHeight(clip, a[1], b[1], camera.y - 48, camera.y + 48);
        PlannerDashes.emit(nearby, distance, phase, 1.2, .68, (start, end) -> {
            double sx = a[0] + start * dx - camera.x, sy = a[1] + start * dy + .18 - camera.y, sz = a[2] + start * dz - camera.z;
            double ex = a[0] + end * dx - camera.x, ey = a[1] + end * dy + .18 - camera.y, ez = a[2] + end * dz - camera.z;
            double vx = ex - sx, vz = ez - sz;
            double len = Math.hypot(vx, vz);
            if (len < 1e-5) return;
            double px = -vz / len * .038, pz = vx / len * .038;
            consumer.vertex(matrix, (float)(sx - px), (float)sy, (float)(sz - pz)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(sx + px), (float)sy, (float)(sz + pz)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(ex + px), (float)ey, (float)(ez + pz)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(ex - px), (float)ey, (float)(ez - pz)).color(red, green, blue, alpha).endVertex();
        });
        return (phase + distance) % 1.2;
    }

    private static void drawArrow(VertexConsumer consumer, Matrix4f matrix, double x, double y, double z,
                                  double yaw, float r, float g, float b) {
        double fx = Math.sin(yaw), fz = Math.cos(yaw);
        double px = fz, pz = -fx;
        float h = (float)y;
        double tipX = x + fx * .78, tipZ = z + fz * .78;
        double shaftEndX = x + fx * .50, shaftEndZ = z + fz * .50;
        double startX = x + fx * .16, startZ = z + fz * .16;
        double sw = .045, hw = .16;
        consumer.vertex(matrix, (float)(startX - px * sw), h, (float)(startZ - pz * sw)).color(r, g, b, 1f).endVertex();
        consumer.vertex(matrix, (float)(startX + px * sw), h, (float)(startZ + pz * sw)).color(r, g, b, 1f).endVertex();
        consumer.vertex(matrix, (float)(shaftEndX + px * sw), h, (float)(shaftEndZ + pz * sw)).color(r, g, b, 1f).endVertex();
        consumer.vertex(matrix, (float)(shaftEndX - px * sw), h, (float)(shaftEndZ - pz * sw)).color(r, g, b, 1f).endVertex();

        consumer.vertex(matrix, (float)(shaftEndX - px * hw), h, (float)(shaftEndZ - pz * hw)).color(r, g, b, 1f).endVertex();
        consumer.vertex(matrix, (float)(shaftEndX + px * hw), h, (float)(shaftEndZ + pz * hw)).color(r, g, b, 1f).endVertex();
        consumer.vertex(matrix, (float)tipX, h, (float)tipZ).color(r, g, b, 1f).endVertex();
        consumer.vertex(matrix, (float)tipX, h, (float)tipZ).color(r, g, b, 1f).endVertex();
    }

    private static void disc(VertexConsumer consumer, Matrix4f matrix, double x, double y, double z,
                             double radius, int segments, float red, float green, float blue, float alpha) {
        double previousX = 1, previousZ = 0;
        float height = (float)y;
        for (int i = 1; i <= segments; i++) {
            double angle = (Math.PI * 2.0) * i / segments;
            double nextX = Math.cos(angle), nextZ = Math.sin(angle);
            consumer.vertex(matrix, (float)x, height, (float)z).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(x + nextX * radius), height, (float)(z + nextZ * radius)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(x + previousX * radius), height, (float)(z + previousZ * radius)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(x + previousX * radius), height, (float)(z + previousZ * radius)).color(red, green, blue, alpha).endVertex();
            previousX = nextX;
            previousZ = nextZ;
        }
    }

    private static void labelQuad(VertexConsumer consumer, Matrix4f pose, float half, float top, float bottom, int color) {
        consumer.vertex(pose, -half, top, .1f).color(color).endVertex();
        consumer.vertex(pose, -half, bottom, .1f).color(color).endVertex();
        consumer.vertex(pose, half, bottom, .1f).color(color).endVertex();
        consumer.vertex(pose, half, top, .1f).color(color).endVertex();
    }

    private static void ring(VertexConsumer consumer, Matrix4f matrix, double x, double y, double z, double radius,
                             int segments, float red, float green, float blue, float alpha, double thickness) {
        double previousX = 1, previousZ = 0;
        double inside = radius - thickness / 2, outside = radius + thickness / 2;
        float height = (float)y;
        for (int i = 1; i <= segments; i++) {
            double angle = (Math.PI * 2.0) * i / segments;
            double nextX = Math.cos(angle), nextZ = Math.sin(angle);
            consumer.vertex(matrix, (float)(x + previousX * inside), height, (float)(z + previousZ * inside)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(x + nextX * inside), height, (float)(z + nextZ * inside)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(x + nextX * outside), height, (float)(z + nextZ * outside)).color(red, green, blue, alpha).endVertex();
            consumer.vertex(matrix, (float)(x + previousX * outside), height, (float)(z + previousZ * outside)).color(red, green, blue, alpha).endVertex();
            previousX = nextX;
            previousZ = nextZ;
        }
    }
}
