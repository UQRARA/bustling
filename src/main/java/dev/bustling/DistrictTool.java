package dev.bustling;
import net.minecraftforge.event.TickEvent;

import static dev.bustling.Texts.tr;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * Dedicated world-space District Tool (辖区工具).
 * Matches Region Editor's exact Area placement & Delete keybind logic, plus Middle-Click Armed Dispatch:
 *   - Alt + Scroll: toggle Create <-> Delete mode
 *   - Middle-Click (ground): Rally / gather nearby armed squads to marked point
 *   - Middle-Click (any living creature, regardless of faction): Order nearby armed squads to attack it
 *   - Shift + Middle-Click: Clear active armed dispatch orders
 *   - Create mode:
 *       * Left-Click: place polygon vertex (or close when clicking first vertex with >= 3 points)
 *       * Alt + Right-Click: undo last vertex while drawing
 *       * Right-Click (drawing): 1 pt cancels, 2 pts warns minimum 3, >= 3 pts closes & creates district
 *       * Right-Click (idle): open District Panel for aimed/current district
 *   - Delete mode:
 *       * Left-Click: delete targeted/current district
 *       * Right-Click: open District Panel for targeted/current district
 */
final class DistrictTool {
    enum Mode { CREATE, DELETE }

    static final int CREATE_COLOR = 0x34D399; // Emerald-Teal (distinct from Area sky-blue & Path gold)
    static final int DELETE_COLOR = 0xFB7185; // Rose-Red
    private static final double DISPATCH_REACH = 192.0;
    private static final double DISPATCH_UNIT_RADIUS = 96.0;
    private static final long RALLY_VISUAL_MS = 60_000L;
    private static final long ATTACK_VISUAL_MS = 60_000L;
    private static final int RING_SEGMENTS = 28;
    private static final double[] RING_COS = new double[RING_SEGMENTS + 1];
    private static final double[] RING_SIN = new double[RING_SEGMENTS + 1];

    static {
        for (int i = 0; i <= RING_SEGMENTS; i++) {
            double a = (Math.PI * 2.0 * i) / RING_SEGMENTS;
            RING_COS[i] = Math.cos(a);
            RING_SIN[i] = Math.sin(a);
        }
    }

    private static Mode mode = Mode.CREATE;
    private static final List<double[]> DRAFT_POINTS = new ArrayList<>();
    private static String draftDim = "";

    // Active Middle-Click Armed Dispatch visual marker state
    private static byte dispatchVisualMode; // 0 = none, 1 = rally, 2 = attack
    private static String dispatchDim = "";
    private static double dispatchX, dispatchY, dispatchZ;
    private static float dispatchFaceYaw;
    private static int dispatchTargetEntityId = -1;
    private static long dispatchVisualUntilMs;

    private DistrictTool() {}

    static Mode mode() { return mode; }

    static int accentColor() {
        return mode == Mode.DELETE ? DELETE_COLOR : CREATE_COLOR;
    }

    static List<double[]> draftPoints() { return DRAFT_POINTS; }

    static boolean isDeleting() { return mode == Mode.DELETE; }

    static void clear() {
        DRAFT_POINTS.clear();
        draftDim = "";
        clearDispatchVisual();
    }

    private static void clearDispatchVisual() {
        dispatchVisualMode = 0;
        dispatchDim = "";
        dispatchFaceYaw = 0f;
        dispatchTargetEntityId = -1;
        dispatchVisualUntilMs = 0L;
    }

    static void toggleMode() {
        mode = mode == Mode.CREATE ? Mode.DELETE : Mode.CREATE;
        DRAFT_POINTS.clear();
        ToolSounds.changeMode(mode == Mode.DELETE ? ToolConfig.Mode.DELETE : ToolConfig.Mode.AREA);
        ToolHud.flash();
        ToolHud.notify(tr(mode == Mode.CREATE ? "district_tool.mode_create" : "district_tool.mode_delete"));
    }

    /**
     * Middle-click armed dispatch (works in mid-air and out to 192 blocks via EditorMouseMixin):
     *   - Shift + Middle-Click (anywhere, even aiming at sky): cancel active rally/attack orders
     *   - Aim at any living entity (regardless of faction): order nearby squad units to attack it (middle-clicking the same marked target again cancels)
     *   - Aim at ground/block: rally/gather nearby squad units to the marked position (middle-clicking the active rally beacon again cancels)
     */
    static void middleClickDispatch(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        String dim = mc.level.dimension().location().toString();

        if (Screen.hasShiftDown()) {
            cancelActiveDispatch(mc, dim);
            return;
        }

        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1.0f).normalize();
        Vec3 farEnd = eye.add(look.scale(DISPATCH_REACH));

        // 1. Raycast solid blocks first to establish line-of-sight occlusion distance (up to 192m)
        BlockHitResult blockHit = mc.level.clip(new ClipContext(eye, farEnd,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        double maxEntityDist = blockHit.getType() != HitResult.Type.MISS
                ? Math.min(DISPATCH_REACH, eye.distanceTo(blockHit.getLocation()) + 0.65)
                : DISPATCH_REACH;

        // 2. Raycast for ANY alive LivingEntity (regardless of faction) with adaptive long-range aim cone
        LivingEntity aimedEntity = findAimedLivingEntity(mc, eye, look, maxEntityDist);
        if (aimedEntity != null) {
            // Re-clicking the exact currently-marked attack target cleanly toggles/cancels the mark
            if (dispatchVisualMode == DistrictDispatchPayload.MODE_ATTACK
                    && dispatchTargetEntityId == aimedEntity.getId()
                    && System.currentTimeMillis() <= dispatchVisualUntilMs
                    && dim.equals(dispatchDim)) {
                cancelActiveDispatch(mc, dim);
                return;
            }
            double tx = aimedEntity.getX();
            double ty = aimedEntity.getY();
            double tz = aimedEntity.getZ();
            int localCount = WorldSystem.serverComputeActive
                    ? 0
                    : CrowdNavigation.dispatchAttackTarget(mc.level, aimedEntity.getId(), tx, ty, tz, DISPATCH_UNIT_RADIUS);
            boolean sentServer = sendServerDispatch(mc, DistrictDispatchPayload.MODE_ATTACK, dim,
                    tx, ty, tz, 0f, aimedEntity.getId());

            dispatchVisualMode = DistrictDispatchPayload.MODE_ATTACK;
            dispatchDim = dim;
            dispatchX = tx;
            dispatchY = ty;
            dispatchZ = tz;
            dispatchTargetEntityId = aimedEntity.getId();
            dispatchVisualUntilMs = System.currentTimeMillis() + ATTACK_VISUAL_MS;

            WandLaser.placed(new Vec3(tx, ty + aimedEntity.getBbHeight() * 0.55, tz), ToolConfig.Mode.DELETE);
            mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.85f, 0.78f, false);
            ToolHud.flash();
            String targetName = aimedEntity.getDisplayName().getString();
            if (sentServer) {
                ToolHud.notify(tr("district_tool.dispatch_attack_server", targetName));
            } else if (localCount > 0) {
                ToolHud.notify(tr("district_tool.dispatch_attack", localCount, targetName));
            } else {
                clearDispatchVisual();
                ToolSounds.remove();
                ToolHud.notify(tr("district_tool.dispatch_none"));
            }
            return;
        }

        // 3. Otherwise mark the aimed ground/block for armed Rally / Gather
        if (blockHit.getType() == HitResult.Type.MISS) {
            ToolSounds.remove();
            ToolHud.notify(tr("district_tool.dispatch_no_target"));
            return;
        }
        Vec3 hitLoc = blockHit.getLocation();
        double rx = hitLoc.x;
        double ry = hitLoc.y;
        double rz = hitLoc.z;
        // Re-clicking the active rally beacon cleanly cancels the rally
        if (dispatchVisualMode == DistrictDispatchPayload.MODE_RALLY
                && System.currentTimeMillis() <= dispatchVisualUntilMs
                && dim.equals(dispatchDim)
                && Math.hypot(rx - dispatchX, rz - dispatchZ) <= 2.4
                && Math.abs(ry - dispatchY) <= 3.0) {
            cancelActiveDispatch(mc, dim);
            return;
        }
        // Convert player's horizontal look vector to Bustling heading convention atan2(dx, dz)
        float faceYaw = (float) Math.atan2(look.x, look.z);

        int localCount = WorldSystem.serverComputeActive
                ? 0
                : CrowdNavigation.dispatchRally(mc.level, rx, ry, rz, faceYaw, DISPATCH_UNIT_RADIUS);
        boolean sentServer = sendServerDispatch(mc, DistrictDispatchPayload.MODE_RALLY, dim,
                rx, ry, rz, faceYaw, -1);

        dispatchVisualMode = DistrictDispatchPayload.MODE_RALLY;
        dispatchDim = dim;
        dispatchX = rx;
        dispatchY = ry;
        dispatchZ = rz;
        dispatchFaceYaw = faceYaw;
        dispatchTargetEntityId = -1;
        dispatchVisualUntilMs = System.currentTimeMillis() + RALLY_VISUAL_MS;

        WandLaser.placed(new Vec3(rx, ry + 0.15, rz), ToolConfig.Mode.AREA);
        mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.85f, 1.18f, false);
        ToolHud.flash();
        if (sentServer) {
            ToolHud.notify(tr("district_tool.dispatch_rally_server"));
        } else if (localCount > 0) {
            ToolHud.notify(tr("district_tool.dispatch_rally", localCount));
        } else {
            clearDispatchVisual();
            ToolSounds.remove();
            ToolHud.notify(tr("district_tool.dispatch_none"));
        }
    }

    private static void cancelActiveDispatch(Minecraft mc, String dim) {
        CrowdNavigation.clearDispatchOrders();
        clearDispatchVisual();
        if (mc.player != null) {
            sendServerDispatch(mc, DistrictDispatchPayload.MODE_CLEAR, dim,
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(), 0f, -1);
        }
        ToolSounds.remove();
        ToolHud.flash();
        ToolHud.notify(tr("district_tool.dispatch_cleared"));
    }

    private static LivingEntity findAimedLivingEntity(Minecraft mc, Vec3 eye, Vec3 look, double maxDist) {
        if (mc.level == null || mc.player == null) return null;
        Vec3 end = eye.add(look.scale(maxDist));
        LivingEntity best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity le) || e == mc.player || !le.isAlive() || le.isSpectator()) continue;
            Vec3 center = le.getBoundingBox().getCenter();
            Vec3 toCenter = center.subtract(eye);
            double along = toCenter.dot(look);
            if (along < 0.0 || along > maxDist) continue;
            // Adaptive inflation so far-away targets (80-192m) are effortless to pick from the air
            double pad = Compat1201.clamp(0.42 + along * 0.014, 0.42, 2.35);
            AABB box = le.getBoundingBox().inflate(pad);
            Optional<Vec3> clip = box.clip(eye, end);
            if (clip.isEmpty() && box.contains(eye)) clip = Optional.of(eye);
            if (clip.isEmpty()) continue;
            double perpSq = toCenter.lengthSqr() - along * along;
            double angDist = Math.sqrt(Math.max(0.0, perpSq)) / Math.max(2.0, along);
            // Strongly prefer entity closest to exact crosshair center, with distance as tie-breaker
            double score = angDist * 100.0 + along * 0.02;
            if (score < bestScore) {
                bestScore = score;
                best = le;
            }
        }
        return best;
    }

    private static boolean sendServerDispatch(Minecraft mc, byte mode, String dim,
                                              double x, double y, double z, float faceYaw, int targetEntityId) {
        if (!WorldSystem.serverComputeActive || mc.getConnection() == null
                || !ForgePackets.hasClientChannel(DistrictDispatchPayload.TYPE)) {
            return false;
        }
        ForgePackets.sendToServer(new DistrictDispatchPayload(mode, dim, x, y, z, faceYaw, targetEntityId));
        return true;
    }

    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            clear();
            return;
        }
        if (dispatchVisualMode != 0) {
            String curDim = mc.level.dimension().location().toString();
            if (!curDim.equals(dispatchDim) || System.currentTimeMillis() > dispatchVisualUntilMs) {
                clearDispatchVisual();
            } else if (dispatchVisualMode == DistrictDispatchPayload.MODE_ATTACK && dispatchTargetEntityId >= 0) {
                Entity target = mc.level.getEntity(dispatchTargetEntityId);
                if (!(target instanceof LivingEntity le) || !le.isAlive()) {
                    clearDispatchVisual();
                } else {
                    dispatchX = le.getX();
                    dispatchY = le.getY();
                    dispatchZ = le.getZ();
                }
            }
        }
        if (!ToolItems.isDistrict(mc.player.getMainHandItem())) {
            if (!DRAFT_POINTS.isEmpty()) DRAFT_POINTS.clear();
            return;
        }
        String dim = mc.level.dimension().location().toString();
        if (!dim.equals(draftDim)) {
            DRAFT_POINTS.clear();
            draftDim = dim;
        }
    }

    static boolean cancelDraft() {
        if (DRAFT_POINTS.isEmpty()) return false;
        DRAFT_POINTS.clear();
        ToolSounds.remove();
        ToolHud.flash();
        ToolHud.notify(tr("district_tool.draft_cleared"));
        return true;
    }

    static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || !ToolItems.isDistrict(mc.player.getMainHandItem())) return;
        if ((event.getKey() == GLFW.GLFW_KEY_BACKSPACE
                || (event.getKey() == GLFW.GLFW_KEY_Z && Screen.hasControlDown())) && !DRAFT_POINTS.isEmpty()) {
            Compat1201.removeLast(DRAFT_POINTS);
            ToolSounds.remove();
            ToolHud.flash();
            ToolHud.notify(tr("district_tool.point_undone", DRAFT_POINTS.size()));
        } else if ((event.getKey() == GLFW.GLFW_KEY_ENTER || event.getKey() == GLFW.GLFW_KEY_KP_ENTER)
                && DRAFT_POINTS.size() >= 3) {
            commitDraft(mc);
        } else if ((event.getKey() == GLFW.GLFW_KEY_BACKSPACE || event.getKey() == GLFW.GLFW_KEY_DELETE)
                && DRAFT_POINTS.isEmpty() && dispatchVisualMode != 0 && mc.level != null) {
            cancelActiveDispatch(mc, mc.level.dimension().location().toString());
        }
    }

    private static CrowdData.Emitter pickTargetDistrict(Minecraft mc, String dim, Vec3 hit) {
        if (mc.player == null) return null;
        CrowdData.Emitter target = hit != null
                ? JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, hit.x, hit.z)
                : null;
        if (target == null) {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 look = mc.player.getLookAngle();
            target = JurisdictionZones.rayHitDistrict(CrowdData.EMITTERS, dim,
                    eye.x, eye.y, eye.z, look.x, look.y, look.z, ToolAim.REACH * 2.0);
        }
        if (target == null) {
            target = JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, mc.player.getX(), mc.player.getZ());
        }
        return target;
    }

    static boolean deleteDistrict(CrowdData.Emitter target) {
        if (target == null || !ClientCrowdStore.planningReady()) return false;
        JurisdictionZones.cleanupRemovedDistrictSpawns(CrowdData.EMITTERS, target);
        boolean removed = CrowdData.EMITTERS.remove(target);
        if (!removed) return false;
        CrowdData.save();
        WorldSystem.invalidate();
        ToolSounds.deleted();
        ToolHud.flash();
        String name = JurisdictionZones.prompt(target);
        ToolHud.notify(tr("district_tool.deleted", name.isEmpty() ? target.id : name));
        return true;
    }

    private static void deleteTargetedDistrict(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        if (!ClientCrowdStore.planningReady()) {
            ToolHud.notify(tr("planner.syncing"));
            return;
        }
        String dim = mc.level.dimension().location().toString();
        Vec3 hit = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        CrowdData.Emitter target = pickTargetDistrict(mc, dim, hit);
        if (target != null) {
            deleteDistrict(target);
        } else {
            ToolHud.notify(tr("district_tool.none_here"));
        }
    }

    static void leftClick(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        if (!ClientCrowdStore.planningReady()) {
            ToolHud.notify(tr("planner.syncing"));
            return;
        }
        if (mode == Mode.DELETE) {
            deleteTargetedDistrict(mc);
            return;
        }

        String dim = mc.level.dimension().location().toString();
        Vec3 hit = ToolAim.placementRay(mc.player, ToolAim.REACH);
        if (hit == null) return;
        if (!dim.equals(draftDim)) {
            DRAFT_POINTS.clear();
            draftDim = dim;
        }
        double[] pt = new double[]{hit.x, hit.y, hit.z};

        // Clicking back near the first vertex with >= 3 points closes & commits (same as Region Editor Area)
        if (DRAFT_POINTS.size() >= 3) {
            double[] first = Compat1201.first(DRAFT_POINTS);
            if (Math.hypot(pt[0] - first[0], pt[2] - first[2]) <= 1.2) {
                commitDraft(mc);
                return;
            }
        }
        if (DRAFT_POINTS.size() >= 64) {
            ToolHud.notify(tr("district_tool.max_points"));
            return;
        }
        // Reject duplicate vertex against any existing draft point (matches PolygonTool.addPoint)
        for (double[] existing : DRAFT_POINTS) {
            if (Math.hypot(pt[0] - existing[0], pt[2] - existing[2]) < 0.1) {
                ToolHud.notify(tr("notice.vertex_duplicate"));
                return;
            }
        }
        // Reject placing vertices inside an existing district (no sub-districts / no overlap)
        if (JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, pt[0], pt[2]) != null) {
            ToolSounds.remove();
            ToolHud.notify(tr("district_tool.no_overlap"));
            return;
        }
        if (!DRAFT_POINTS.isEmpty()) {
            double[] last = Compat1201.last(DRAFT_POINTS);
            if (JurisdictionZones.segmentCrossesAny(CrowdData.EMITTERS, dim, last, pt, null)) {
                ToolSounds.remove();
                ToolHud.notify(tr("district_tool.no_overlap"));
                return;
            }
        }
        DRAFT_POINTS.add(pt);
        WandLaser.placed(hit, ToolConfig.Mode.AREA);
        ToolSounds.place(DRAFT_POINTS.size());
        ToolHud.flash();
        if (DRAFT_POINTS.size() < 3) {
            ToolHud.notify(tr("district_tool.point_added", DRAFT_POINTS.size()));
        } else {
            ToolHud.notify(tr("district_tool.ready_close", DRAFT_POINTS.size()));
        }
    }

    static void rightClick(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        String dim = mc.level.dimension().location().toString();

        // Exact Region Editor Area draft behavior (PolygonTool.closeOrOptions):
        //   Alt + Right-Click: undo last vertex
        //   Right-Click (1 pt): cancel draft
        //   Right-Click (2 pts): warn minimum 3 vertices (keeps draft!)
        //   Right-Click (>=3 pts): close & commit polygon
        if (mode == Mode.CREATE && !DRAFT_POINTS.isEmpty()) {
            if (Screen.hasAltDown()) {
                Compat1201.removeLast(DRAFT_POINTS);
                ToolSounds.remove();
                ToolHud.flash();
                ToolHud.notify(tr("district_tool.point_undone", DRAFT_POINTS.size()));
                return;
            }
            if (DRAFT_POINTS.size() == 1) {
                DRAFT_POINTS.clear();
                ToolSounds.remove();
                ToolHud.flash();
                ToolHud.notify(tr("district_tool.draft_cleared"));
                return;
            }
            if (DRAFT_POINTS.size() < 3) {
                ToolHud.notify(tr("notice.area_minimum"));
                return;
            }
            commitDraft(mc);
            return;
        }

        // Idle in CREATE or DELETE mode: open District Panel (matches Region Editor opening ToolPanel on right-click)
        Vec3 hit = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        CrowdData.Emitter target = pickTargetDistrict(mc, dim, hit);
        if (target != null) {
            ToolSounds.gear();
            mc.setScreen(new JurisdictionScreen(target.id, null));
        } else {
            ToolHud.notify(tr("district_tool.right_hint"));
        }
    }

    private static void commitDraft(Minecraft mc) {
        if (DRAFT_POINTS.size() < 3 || mc.level == null) return;
        if (!CrowdBounds.validPolygon(DRAFT_POINTS) || CrowdBounds.area(DRAFT_POINTS) < 1.0) {
            ToolHud.notify(tr("district_tool.invalid_polygon"));
            return;
        }
        String dim = mc.level.dimension().location().toString();
        if (JurisdictionZones.overlapsAny(CrowdData.EMITTERS, dim, DRAFT_POINTS, null)) {
            ToolSounds.remove();
            ToolHud.notify(tr("district_tool.no_overlap"));
            return;
        }
        CrowdData.Emitter created = JurisdictionZones.create(dim, DRAFT_POINTS);
        JurisdictionZones.takeoverOnCreate(CrowdData.EMITTERS, created);
        CrowdData.EMITTERS.add(created);
        DRAFT_POINTS.clear();
        CrowdData.save();
        WorldSystem.invalidate();
        ToolSounds.commit();
        ToolHud.flash();
        ToolHud.notify(tr("district_tool.created"));
        mc.setScreen(new JurisdictionScreen(created.id, null));
    }

    static String hudStatus(Minecraft mc) {
        if (mc.level == null || mc.player == null) return "";
        String modeName = tr(mode == Mode.DELETE ? "district_tool.mode_delete_short" : "district_tool.mode_create_short");
        if (!DRAFT_POINTS.isEmpty()) {
            return tr("hud.separator", modeName, tr("district_tool.hud_points", DRAFT_POINTS.size()));
        }
        if (dispatchVisualMode != 0 && System.currentTimeMillis() <= dispatchVisualUntilMs) {
            String key = dispatchVisualMode == DistrictDispatchPayload.MODE_ATTACK
                    ? "district_tool.hud_dispatch_attack" : "district_tool.hud_dispatch_rally";
            return tr("hud.separator", modeName, tr(key));
        }
        String dim = mc.level.dimension().location().toString();
        Vec3 hit = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        var target = pickTargetDistrict(mc, dim, hit);
        if (target != null) {
            String name = JurisdictionZones.prompt(target);
            String label = name.isEmpty() ? target.id : name;
            return tr("hud.separator", modeName, tr(mode == Mode.DELETE ? "district_tool.hud_delete_target" : "district_tool.hud_inside", label));
        }
        return tr("hud.separator", modeName, tr("district_tool.hud_idle"));
    }

    /** Renders live draft polygon vertices, attack target reticles, and the single clean InfoPoint-style ground rally point. */
    static void draw(RenderLevelStageEvent event) {
        if (!RenderPolicy.allowToolRender()) return;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        boolean holdingDistrict = ToolItems.isDistrict(mc.player.getMainHandItem())
                || ToolItems.isDistrict(mc.player.getOffhandItem());
        long nowMs = System.currentTimeMillis();
        boolean dispatchActive = dispatchVisualMode != 0
                && nowMs <= dispatchVisualUntilMs
                && mc.level.dimension().location().toString().equals(dispatchDim)
                && (holdingDistrict || (dispatchVisualUntilMs - nowMs > (dispatchVisualMode == DistrictDispatchPayload.MODE_RALLY ? RALLY_VISUAL_MS - 12_000L : ATTACK_VISUAL_MS - 10_000L)));

        // Ground Rally Point: clean ground point + arrow + pill badge (all in AFTER_TRANSLUCENT_BLOCKS with depthMask=false!)
        if (dispatchActive && dispatchVisualMode == DistrictDispatchPayload.MODE_RALLY) {
            drawRallyPointMarker(mc, event);
        }

        boolean drawDraft = ToolItems.isDistrict(mc.player.getMainHandItem()) && !DRAFT_POINTS.isEmpty();
        boolean drawAttack = dispatchActive && dispatchVisualMode == DistrictDispatchPayload.MODE_ATTACK;
        if (!drawDraft && !drawAttack) return;

        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = OverlayQuads.layer();
        VertexConsumer vc = buffers.getBuffer(layer);

        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f mat = pose.last().pose();
        try {
            if (drawDraft) {
                Vec3 hit = ToolAim.placementRay(mc.player, ToolAim.REACH);
                float r = ((CREATE_COLOR >> 16) & 0xFF) / 255f;
                float g = ((CREATE_COLOR >> 8) & 0xFF) / 255f;
                float b = ((CREATE_COLOR & 0xFF) / 255f);
                double minY = Math.max(mc.level.getMinBuildHeight(), camera.y - 24);
                double maxY = Math.min(mc.level.getMaxBuildHeight(), camera.y + 32);
                for (int i = 0; i < DRAFT_POINTS.size(); i++) {
                    double[] p = DRAFT_POINTS.get(i);
                    boolean first = i == 0;
                    float pr = first ? 0.98f : r;
                    float pg = first ? 0.85f : g;
                    float pb = first ? 0.30f : b;
                    SelectionRenderer.marker(vc, mat, new double[]{p[0], p[1] + 0.08, p[2]}, pr, pg, pb, 0.95f);
                    SelectionRenderer.thickSeg(vc, mat, camera,
                            new double[]{p[0], minY, p[2]}, new double[]{p[0], maxY, p[2]},
                            pr, pg, pb, 0.55f, 0.055);
                    if (i > 0) {
                        double[] prev = DRAFT_POINTS.get(i - 1);
                        SelectionRenderer.thickSeg(vc, mat, camera,
                                new double[]{prev[0], prev[1] + 0.10, prev[2]},
                                new double[]{p[0], p[1] + 0.10, p[2]},
                                r, g, b, 0.90f, 0.055);
                    }
                }
                if (hit != null) {
                    double[] last = Compat1201.last(DRAFT_POINTS);
                    double[] first = Compat1201.first(DRAFT_POINTS);
                    boolean snapClose = DRAFT_POINTS.size() >= 3
                            && Math.hypot(hit.x - first[0], hit.z - first[2]) <= 1.2;
                    double tx = snapClose ? first[0] : hit.x;
                    double ty = snapClose ? first[1] : hit.y;
                    double tz = snapClose ? first[2] : hit.z;
                    String dim = mc.level.dimension().location().toString();
                    double[] candPt = new double[]{tx, ty, tz};
                    boolean invalidCand = !snapClose && (
                            JurisdictionZones.findAtAnyEnabled(CrowdData.EMITTERS, dim, tx, tz) != null
                            || JurisdictionZones.segmentCrossesAny(CrowdData.EMITTERS, dim, last, candPt, null));
                    float er = invalidCand ? 0.98f : (snapClose ? 0.98f : r);
                    float eg = invalidCand ? 0.38f : (snapClose ? 0.85f : g);
                    float eb = invalidCand ? 0.45f : (snapClose ? 0.30f : b);
                    SelectionRenderer.thickSeg(vc, mat, camera,
                            new double[]{last[0], last[1] + 0.10, last[2]},
                            new double[]{tx, ty + 0.10, tz},
                            er, eg, eb, 0.82f, 0.048);
                    if (DRAFT_POINTS.size() >= 2 && !snapClose) {
                        SelectionRenderer.thickSeg(vc, mat, camera,
                                new double[]{tx, ty + 0.10, tz},
                                new double[]{first[0], first[1] + 0.10, first[2]},
                                r, g, b, 0.38f, 0.032);
                    }
                }
            }

            if (drawAttack) {
                Entity target = dispatchTargetEntityId >= 0 ? mc.level.getEntity(dispatchTargetEntityId) : null;
                double tx = target != null ? target.getX() : dispatchX;
                double ty = target != null ? target.getY() : dispatchY;
                double tz = target != null ? target.getZ() : dispatchZ;
                double tr = target != null ? Math.max(0.65, target.getBbWidth() * 0.78) : 0.75;
                double th = target != null ? target.getBbHeight() : 1.8;
                drawRing(vc, mat, camera, tx, ty + 0.08, tz, tr, 1.00f, 0.20f, 0.16f, 0.92f, 0.050);
                drawRing(vc, mat, camera, tx, ty + th + 0.35, tz, tr * 0.62, 1.00f, 0.78f, 0.24f, 0.85f, 0.036);
                SelectionRenderer.thickSeg(vc, mat, camera,
                        new double[]{tx, ty + th + 0.35, tz},
                        new double[]{tx, ty + th + 1.65, tz},
                        1.00f, 0.25f, 0.18f, 0.78f, 0.042);
            }
        } finally {
            pose.popPose();
            buffers.endBatch(layer);
        }
    }

    /** Renders the marked ground rally location as a single crisp InfoPoint-style ground point + facing arrow + pill tag. */
    private static void drawRallyPointMarker(Minecraft mc, RenderLevelStageEvent event) {
        var camera = event.getCamera().getPosition();
        double distSq = camera.distanceToSqr(dispatchX, dispatchY, dispatchZ);
        if (distSq > 200.0 * 200.0) return;

        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = OverlayQuads.layer();
        VertexConsumer vc = buffers.getBuffer(layer);
        Matrix4f mat = pose.last().pose();

        double x = dispatchX - camera.x;
        double y = dispatchY + 0.16 - camera.y;
        double z = dispatchZ - camera.z;
        double pulse = 0.5 + 0.5 * Math.sin(System.nanoTime() * 1e-9 * 3.2);

        // InfoPoint-style ground point: soft outer halo + dark-slate backing ring + crisp emerald ring + bright center dot + facing arrow
        pointRing(vc, mat, x, y - 0.002, z, 0.46 + pulse * 0.03, 32, 0.20f, 0.88f, 0.66f, 0.58f, 0.065);
        pointRing(vc, mat, x, y, z, 0.36, 32, 0.12f, 0.15f, 0.19f, 0.92f, 0.14);
        pointRing(vc, mat, x, y + 0.003, z, 0.36, 32, 0.32f, 0.96f, 0.74f, 1.0f, 0.075);
        pointDisc(vc, mat, x, y + 0.005, z, 0.16, 24, 0.92f, 1.00f, 0.96f, 1.0f);
        pointArrow(vc, mat, x, y + 0.007, z, dispatchFaceYaw, 0.20f, 0.83f, 0.60f);

        // Shader-safe floating pill badge ("聚集点" / "Rally Point") matching InfoPointTool
        Component label = Component.literal(tr("district_tool.rally_point_label")).withStyle(ChatFormatting.BOLD);
        float half = mc.font.width(label) * 0.5f;
        float scale = (float) Compat1201.clamp(0.032 + 0.00115 * (Math.sqrt(distSq) - 4.0), 0.032, 0.075);
        pose.pushPose();
        pose.translate(x, dispatchY + 0.82 - camera.y, z);
        pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(-scale, -scale, scale);
        Matrix4f labelPose = new Matrix4f(pose.last().pose());
        pose.popPose();

        int accent = 0xFF000000 | CREATE_COLOR;
        labelQuad(vc, labelPose, half + 5f, -8f, -6f, accent);
        labelQuad(vc, labelPose, half + 5f, -6f, 6f, 0xF21A222B);

        buffers.endBatch(layer);
        ShaderOverlayPass.drawLabelText(mc.font, label, -half, -4f, 0xFFFAFAFD, labelPose, buffers);
        buffers.endBatch();
    }

    private static void pointDisc(VertexConsumer vc, Matrix4f mat, double x, double y, double z,
                                  double radius, int segments, float r, float g, float b, float a) {
        double px = 1.0, pz = 0.0;
        float h = (float) y;
        for (int i = 1; i <= segments; i++) {
            double ang = (Math.PI * 2.0) * i / segments;
            double nx = Math.cos(ang), nz = Math.sin(ang);
            vc.vertex(mat, (float) x, h, (float) z).color(r, g, b, a).endVertex();
            vc.vertex(mat, (float) (x + nx * radius), h, (float) (z + nz * radius)).color(r, g, b, a).endVertex();
            vc.vertex(mat, (float) (x + px * radius), h, (float) (z + pz * radius)).color(r, g, b, a).endVertex();
            vc.vertex(mat, (float) (x + px * radius), h, (float) (z + pz * radius)).color(r, g, b, a).endVertex();
            px = nx; pz = nz;
        }
    }

    private static void pointRing(VertexConsumer vc, Matrix4f mat, double x, double y, double z,
                                  double radius, int segments, float r, float g, float b, float a, double thickness) {
        double px = 1.0, pz = 0.0;
        double inR = radius - thickness * 0.5;
        double outR = radius + thickness * 0.5;
        float h = (float) y;
        for (int i = 1; i <= segments; i++) {
            double ang = (Math.PI * 2.0) * i / segments;
            double nx = Math.cos(ang), nz = Math.sin(ang);
            vc.vertex(mat, (float) (x + px * inR), h, (float) (z + pz * inR)).color(r, g, b, a).endVertex();
            vc.vertex(mat, (float) (x + nx * inR), h, (float) (z + nz * inR)).color(r, g, b, a).endVertex();
            vc.vertex(mat, (float) (x + nx * outR), h, (float) (z + nz * outR)).color(r, g, b, a).endVertex();
            vc.vertex(mat, (float) (x + px * outR), h, (float) (z + pz * outR)).color(r, g, b, a).endVertex();
            px = nx; pz = nz;
        }
    }

    private static void pointArrow(VertexConsumer vc, Matrix4f mat, double x, double y, double z,
                                   double yaw, float r, float g, float b) {
        double fx = Math.sin(yaw), fz = Math.cos(yaw);
        double px = fz, pz = -fx;
        float h = (float) y;
        double tipX = x + fx * 0.78, tipZ = z + fz * 0.78;
        double shaftEndX = x + fx * 0.50, shaftEndZ = z + fz * 0.50;
        double startX = x + fx * 0.22, startZ = z + fz * 0.22;
        double sw = 0.045, hw = 0.16;
        vc.vertex(mat, (float) (startX - px * sw), h, (float) (startZ - pz * sw)).color(r, g, b, 1f).endVertex();
        vc.vertex(mat, (float) (startX + px * sw), h, (float) (startZ + pz * sw)).color(r, g, b, 1f).endVertex();
        vc.vertex(mat, (float) (shaftEndX + px * sw), h, (float) (shaftEndZ + pz * sw)).color(r, g, b, 1f).endVertex();
        vc.vertex(mat, (float) (shaftEndX - px * sw), h, (float) (shaftEndZ - pz * sw)).color(r, g, b, 1f).endVertex();

        vc.vertex(mat, (float) (shaftEndX - px * hw), h, (float) (shaftEndZ - pz * hw)).color(r, g, b, 1f).endVertex();
        vc.vertex(mat, (float) (shaftEndX + px * hw), h, (float) (shaftEndZ + pz * hw)).color(r, g, b, 1f).endVertex();
        vc.vertex(mat, (float) tipX, h, (float) tipZ).color(r, g, b, 1f).endVertex();
        vc.vertex(mat, (float) tipX, h, (float) tipZ).color(r, g, b, 1f).endVertex();
    }

    private static void labelQuad(VertexConsumer vc, Matrix4f pose, float half, float top, float bottom, int color) {
        vc.vertex(pose, -half, top, 0.1f).color(color).endVertex();
        vc.vertex(pose, -half, bottom, 0.1f).color(color).endVertex();
        vc.vertex(pose, half, bottom, 0.1f).color(color).endVertex();
        vc.vertex(pose, half, top, 0.1f).color(color).endVertex();
    }

    private static void drawRing(VertexConsumer vc, Matrix4f mat, Vec3 camera,
                                 double cx, double cy, double cz, double radius,
                                 float r, float g, float b, float alpha, double width) {
        double[] a = {cx + radius * RING_COS[0], cy, cz + radius * RING_SIN[0]};
        double[] next = new double[3];
        for (int i = 1; i <= RING_SEGMENTS; i++) {
            next[0] = cx + radius * RING_COS[i];
            next[1] = cy;
            next[2] = cz + radius * RING_SIN[i];
            SelectionRenderer.thickSeg(vc, mat, camera, a, next, r, g, b, alpha, width);
            a[0] = next[0]; a[1] = next[1]; a[2] = next[2];
        }
    }
}
