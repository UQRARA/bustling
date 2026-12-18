package dev.bustling;

import static dev.bustling.Texts.tr;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * Dedicated world-space District Tool (辖区工具).
 * Matches Region Editor's exact Area placement & Delete keybind logic:
 *   - Alt + Scroll: toggle Create <-> Delete mode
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

    private static Mode mode = Mode.CREATE;
    private static final List<double[]> DRAFT_POINTS = new ArrayList<>();
    private static String draftDim = "";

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
    }

    static void toggleMode() {
        mode = mode == Mode.CREATE ? Mode.DELETE : Mode.CREATE;
        DRAFT_POINTS.clear();
        ToolSounds.changeMode(mode == Mode.DELETE ? ToolConfig.Mode.DELETE : ToolConfig.Mode.AREA);
        ToolHud.flash();
        ToolHud.notify(tr(mode == Mode.CREATE ? "district_tool.mode_create" : "district_tool.mode_delete"));
    }

    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            clear();
            return;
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

    static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || !ToolItems.isDistrict(mc.player.getMainHandItem())) return;
        if (event.getKey() == GLFW.GLFW_KEY_ESCAPE && !DRAFT_POINTS.isEmpty()) {
            DRAFT_POINTS.clear();
            ToolSounds.remove();
            ToolHud.flash();
            ToolHud.notify(tr("district_tool.draft_cleared"));
        } else if ((event.getKey() == GLFW.GLFW_KEY_BACKSPACE
                || (event.getKey() == GLFW.GLFW_KEY_Z && Screen.hasControlDown())) && !DRAFT_POINTS.isEmpty()) {
            DRAFT_POINTS.removeLast();
            ToolSounds.remove();
            ToolHud.flash();
            ToolHud.notify(tr("district_tool.point_undone", DRAFT_POINTS.size()));
        } else if ((event.getKey() == GLFW.GLFW_KEY_ENTER || event.getKey() == GLFW.GLFW_KEY_KP_ENTER)
                && DRAFT_POINTS.size() >= 3) {
            commitDraft(mc);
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
            double[] first = DRAFT_POINTS.getFirst();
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
            double[] last = DRAFT_POINTS.getLast();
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
                DRAFT_POINTS.removeLast();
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

    /** Renders live draft polygon vertices, vertical beacons, and preview edges while placing a district. */
    static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !RenderPolicy.allowToolRender()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !ToolItems.isDistrict(mc.player.getMainHandItem())) return;
        if (DRAFT_POINTS.isEmpty()) return;

        Vec3 hit = ToolAim.placementRay(mc.player, ToolAim.REACH);
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = RenderType.debugQuads();
        VertexConsumer vc = buffers.getBuffer(layer);

        float r = ((CREATE_COLOR >> 16) & 0xFF) / 255f;
        float g = ((CREATE_COLOR >> 8) & 0xFF) / 255f;
        float b = (CREATE_COLOR & 0xFF) / 255f;
        double minY = Math.max(mc.level.getMinBuildHeight(), camera.y - 24);
        double maxY = Math.min(mc.level.getMaxBuildHeight(), camera.y + 32);

        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f mat = pose.last().pose();
        try {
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
                double[] last = DRAFT_POINTS.getLast();
                double[] first = DRAFT_POINTS.getFirst();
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
        } finally {
            pose.popPose();
            buffers.endBatch(layer);
        }
    }
}
