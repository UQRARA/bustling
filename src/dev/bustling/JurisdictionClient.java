package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Client-only rendering and HUD for Districts (辖区):
 * - Enter / Leave notification banner at screen top.
 * - Creator-togglable Right-Middle District Info Box HUD (current zone + live wanted bar).
 * - Civillis-style heightless animated diagonal-stripe translucent gradient boundary walls.
 */
final class JurisdictionClient {
    private static final ResourceLocation FORCEFIELD_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/forcefield.png");

    private static String currentDimension = "";
    private static String currentJurisdictionId;
    private static String currentLeaveText = "";
    private static int currentDistrictColor = JurisdictionZones.DEFAULT_COLOR;
    private static String bannerText = "";
    private static int bannerColor = JurisdictionZones.DEFAULT_COLOR;
    private static long bannerStartMs;
    private static long bannerUntilMs;
    private static float wallPhaseAlpha = 0f;
    private static long lastWallFrameNs = 0L;

    private JurisdictionClient() {}

    static void clear() {
        currentDimension = "";
        currentJurisdictionId = null;
        currentLeaveText = "";
        currentDistrictColor = JurisdictionZones.DEFAULT_COLOR;
        bannerText = "";
        bannerStartMs = 0L;
        bannerUntilMs = 0L;
        wallPhaseAlpha = 0f;
        lastWallFrameNs = 0L;
    }

    private static void showBanner(String msg, int rgb) {
        if (msg == null || msg.isEmpty()) return;
        bannerText = msg;
        bannerColor = rgb;
        bannerStartMs = System.currentTimeMillis();
        bannerUntilMs = bannerStartMs + 3800L;
    }

    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            currentJurisdictionId = null;
            currentLeaveText = "";
            return;
        }
        String dim = mc.level.dimension().location().toString();
        if (!dim.equals(currentDimension)) {
            currentDimension = dim;
            currentJurisdictionId = null;
            currentLeaveText = "";
        }
        CrowdData.Emitter hit = JurisdictionZones.findAt(CrowdData.EMITTERS, dim, mc.player.getX(), mc.player.getZ());
        String nextId = hit == null ? null : hit.id;
        if (!Objects.equals(nextId, currentJurisdictionId)) {
            if (nextId != null) {
                String enterMsg = JurisdictionZones.prompt(hit);
                if (!enterMsg.isEmpty()) {
                    showBanner(enterMsg, JurisdictionZones.color(hit));
                } else if (currentJurisdictionId != null && !currentLeaveText.isEmpty()) {
                    showBanner(currentLeaveText, currentDistrictColor);
                }
            } else if (currentJurisdictionId != null && !currentLeaveText.isEmpty()) {
                showBanner(currentLeaveText, currentDistrictColor);
            }
        }
        currentJurisdictionId = nextId;
        if (hit != null) {
            currentLeaveText = JurisdictionZones.leavePrompt(hit);
            currentDistrictColor = JurisdictionZones.color(hit);
        } else {
            currentLeaveText = "";
        }
    }

    /** Determines the player's current sub-area inside a district (Path / Area / Diffuser / Public Zone). */
    static String currentSubZoneName(List<CrowdData.Emitter> rows, CrowdData.Emitter district,
                                     double x, double y, double z) {
        if (rows == null || district == null) return "";
        List<CrowdData.Emitter> governed = JurisdictionZones.governedLayouts(rows, district);
        for (CrowdData.Emitter layout : governed) {
            if (!layout.enabled || !layout.isLine()) continue;
            double halfW = Math.max(0.5, layout.width) * 0.5 + 0.5;
            var edge = LayoutSegments.nearest(layout, x, z, y - 3.5, y + 3.5);
            if (edge != null && edge.distanceSquared() <= halfW * halfW) {
                return Texts.tr("jurisdiction.hud_zone_path");
            }
        }
        for (CrowdData.Emitter layout : governed) {
            if (!layout.enabled || layout.isLine() || DiffuserData.isDiffuser(layout)) continue;
            if (CrowdBounds.inside(layout, x, z, 0)) {
                return Texts.tr("jurisdiction.hud_zone_area");
            }
        }
        for (CrowdData.Emitter layout : governed) {
            if (!layout.enabled || !DiffuserData.isDiffuser(layout) || layout.a == null) continue;
            double r = layout.diffuserRadius;
            double dx = x - layout.a[0], dz = z - layout.a[2];
            if (dx * dx + dz * dz <= r * r) {
                return Texts.tr("jurisdiction.hud_zone_diffuser");
            }
        }
        return Texts.tr("jurisdiction.hud_zone_public");
    }

    private static int countAliveInRange(CrowdData.Emitter row, int start, int end) {
        if (row == null || end <= start) return 0;
        if (!WorldSystem.ragdollCombat) return end - start;
        int alive = 0;
        for (int i = start; i < end; i++) {
            if (!CrowdRagdolls.isRagdolled(row, i)) alive++;
        }
        return alive;
    }

    /** Returns {aliveArmed, totalArmed} across all district armed spawn points and armed layout squads. */
    static int[] armedForceCounts(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !JurisdictionZones.isJurisdiction(district)) return new int[]{0, 0};
        int alive = 0, total = 0;
        for (CrowdData.Emitter pt : JurisdictionZones.armedSpawnPoints(rows, district)) {
            if (!pt.enabled) continue;
            int req = CrowdRoster.requested(pt);
            if (req <= 0) continue;
            int alloc = WorldSystem.enabled ? Math.min(req, WorldSystem.count(pt)) : req;
            total += req;
            alive += countAliveInRange(pt, 0, alloc);
        }
        for (CrowdData.Emitter layout : JurisdictionZones.governedLayouts(rows, district)) {
            if (!layout.enabled || DiffuserData.isDiffuser(layout)) continue;
            int alloc = WorldSystem.enabled ? WorldSystem.count(layout) : CrowdRoster.requested(layout);
            for (CrowdRoster.TeamRange range : CrowdRoster.teams(layout)) {
                var team = range.team();
                if (team == null) continue;
                boolean hasCombatRole = false;
                if (team.byObject() && team.roles() != null) {
                    for (var role : team.roles()) {
                        if (role == CrowdTeams.CombatRole.RANGED || role == CrowdTeams.CombatRole.MELEE) {
                            hasCombatRole = true;
                            break;
                        }
                    }
                }
                boolean isArmed = team.mode() != CrowdTeams.Mode.WANDER || JurisdictionZones.hasEquipment(team.equipment()) || hasCombatRole;
                if (!isArmed) continue;
                int cap = Math.max(0, range.end() - range.first());
                total += cap;
                int activeEnd = Math.min(alloc, range.end());
                if (activeEnd > range.first()) {
                    alive += countAliveInRange(layout, range.first(), activeEnd);
                }
            }
        }
        return new int[]{alive, total};
    }

    /** Returns {aliveTotal, totalCap} across all enabled governed layouts, free spawn points, and armed spawn points. */
    static int[] totalPopulationCounts(List<CrowdData.Emitter> rows, CrowdData.Emitter district) {
        if (rows == null || !JurisdictionZones.isJurisdiction(district)) return new int[]{0, 0};
        int alive = 0, total = 0;
        for (CrowdData.Emitter layout : JurisdictionZones.governedLayouts(rows, district)) {
            if (!layout.enabled) continue;
            int req = CrowdRoster.requested(layout);
            if (req <= 0) continue;
            int alloc = WorldSystem.enabled ? Math.min(req, WorldSystem.count(layout)) : req;
            total += req;
            alive += countAliveInRange(layout, 0, alloc);
        }
        for (CrowdData.Emitter pt : JurisdictionZones.freeSpawnPoints(rows, district)) {
            if (!pt.enabled) continue;
            int req = CrowdRoster.requested(pt);
            if (req <= 0) continue;
            int alloc = WorldSystem.enabled ? Math.min(req, WorldSystem.count(pt)) : req;
            total += req;
            alive += countAliveInRange(pt, 0, alloc);
        }
        for (CrowdData.Emitter pt : JurisdictionZones.armedSpawnPoints(rows, district)) {
            if (!pt.enabled) continue;
            int req = CrowdRoster.requested(pt);
            if (req <= 0) continue;
            int alloc = WorldSystem.enabled ? Math.min(req, WorldSystem.count(pt)) : req;
            total += req;
            alive += countAliveInRange(pt, 0, alloc);
        }
        return new int[]{alive, total};
    }

    /**
     * Renders the compact creator-togglable District Info Box at screen right-middle:
     *   - District name
     *   - Red bar (conditional): shown ONLY when aggro > 0
     *   - Cyan-blue bar: live / total district population
     *   - Purple bar: live / total armed force headcount
     */
    static void renderInfoBox(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        String dim = mc.level.dimension().location().toString();
        CrowdData.Emitter district = JurisdictionZones.findAt(CrowdData.EMITTERS, dim, mc.player.getX(), mc.player.getZ());
        if (district == null || !JurisdictionZones.showInfoHud(district)) return;

        var font = mc.font;
        String title = JurisdictionZones.prompt(district);
        if (title.isEmpty()) title = Texts.tr("jurisdiction.hud_default_name");

        String scope = "jurisdiction:" + dim + ":" + district.id;
        var status = WantedTracker.CLIENT.scopeStatus(scope, CrowdNavigation.currentSimulationTick());
        double aggroProg = Math.clamp(status.progress(), 0.0, 1.0);
        boolean showAggro = aggroProg > 0.001;
        String aggroLbl = Texts.tr("jurisdiction.hud_aggro_short");
        String aggroVal = (int) Math.round(aggroProg * 100.0) + "%";

        int[] pop = totalPopulationCounts(CrowdData.EMITTERS, district);
        int popAlive = pop[0], popTotal = pop[1];
        double popProg = popTotal > 0 ? Math.clamp(popAlive / (double) popTotal, 0.0, 1.0) : 0.0;
        String popLbl = Texts.tr("jurisdiction.hud_pop_short");
        String popVal = popTotal > 0 ? (popAlive + "/" + popTotal) : "0";

        int[] armed = armedForceCounts(CrowdData.EMITTERS, district);
        int armedAlive = armed[0], armedTotal = armed[1];
        double armedProg = armedTotal > 0 ? Math.clamp(armedAlive / (double) armedTotal, 0.0, 1.0) : 0.0;
        String armedLbl = Texts.tr("jurisdiction.hud_armed_short");
        String armedVal = armedTotal > 0 ? (armedAlive + "/" + armedTotal) : "0";

        int lblW = Math.max(font.width(popLbl), font.width(armedLbl));
        int valW = Math.max(font.width(popVal), font.width(armedVal));
        if (showAggro) {
            lblW = Math.max(lblW, font.width(aggroLbl));
            valW = Math.max(valW, font.width(aggroVal));
        }
        int barW = 62;
        int w = Math.max(126, Math.min(176, 7 + lblW + 5 + barW + 5 + valW + 6));
        int h = showAggro ? 51 : 40;
        int x = g.guiWidth() - w - 8;
        int y = (g.guiHeight() - h) / 2;
        int accent = JurisdictionZones.color(district) & 0x00FFFFFF;

        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0x9926374a);
        g.fill(x, y, x + w, y + h, 0xc80f1823);
        g.fill(x, y, x + 2, y + h, 0xff000000 | accent);
        g.fill(x + 2, y + 14, x + w - 4, y + 15, 0x44000000 | accent);

        g.drawString(font, UiKit.ellipsis(font, title, w - 12), x + 7, y + 4, 0xfff8fafc, false);

        int barX = x + 7 + lblW + 5;
        int actualBarW = Math.max(32, w - (barX - x) - valW - 10);
        int rowY = y + 18;

        // Conditional Row: Red Aggro Bar (红条，仅存在仇恨时显示)
        if (showAggro) {
            g.drawString(font, aggroLbl, x + 7, rowY, 0xfffca5a5, false);
            int redBarY = rowY + 2;
            g.fill(barX, redBarY, barX + actualBarW, redBarY + 5, 0xff2b1419);
            int redFill = (int) Math.round(actualBarW * aggroProg);
            if (redFill > 0) {
                int redMain = status.draining() ? 0xfff43f5e : 0xffef4444;
                g.fill(barX, redBarY, barX + redFill, redBarY + 5, redMain);
                g.fill(barX, redBarY, barX + redFill, redBarY + 1, 0xfffca5a5);
            }
            g.drawString(font, aggroVal, x + w - 6 - font.width(aggroVal), rowY, 0xfffda4af, false);
            rowY += 11;
        }

        // Total Population Bar (青蓝条)
        g.drawString(font, popLbl, x + 7, rowY, 0xff7dd3fc, false);
        int popBarY = rowY + 2;
        g.fill(barX, popBarY, barX + actualBarW, popBarY + 5, 0xff102636);
        int popFill = (int) Math.round(actualBarW * popProg);
        if (popFill > 0) {
            g.fill(barX, popBarY, barX + popFill, popBarY + 5, 0xff38bdf8);
            g.fill(barX, popBarY, barX + popFill, popBarY + 1, 0xffbae6fd);
        }
        g.drawString(font, popVal, x + w - 6 - font.width(popVal), rowY, popTotal > 0 ? 0xffbae6fd : 0xff94a3b8, false);
        rowY += 11;

        // Purple Armed Headcount Bar (紫条)
        g.drawString(font, armedLbl, x + 7, rowY, 0xffd8b4fe, false);
        int purBarY = rowY + 2;
        g.fill(barX, purBarY, barX + actualBarW, purBarY + 5, 0xff231530);
        int purFill = (int) Math.round(actualBarW * armedProg);
        if (purFill > 0) {
            g.fill(barX, purBarY, barX + purFill, purBarY + 5, 0xffa855f7);
            g.fill(barX, purBarY, barX + purFill, purBarY + 1, 0xffd8b4fe);
        }
        g.drawString(font, armedVal, x + w - 6 - font.width(armedVal), rowY, armedTotal > 0 ? 0xffe9d5ff : 0xff94a3b8, false);
    }

    static void renderBanner(GuiGraphics g) {
        if (bannerText == null || bannerText.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now >= bannerUntilMs) {
            bannerText = "";
            return;
        }
        float alpha;
        long elapsed = now - bannerStartMs;
        long remaining = bannerUntilMs - now;
        if (elapsed < 260L) alpha = elapsed / 260f;
        else if (remaining < 750L) alpha = remaining / 750f;
        else alpha = 1f;
        alpha = Math.clamp(alpha, 0f, 1f);
        if (alpha <= 0.02f) return;

        Minecraft mc = Minecraft.getInstance();
        var font = mc.font;
        int tw = font.width(bannerText);
        int padX = 12, h = 18;
        int w = tw + padX * 2;
        int x = (g.guiWidth() - w) / 2;
        int y = 22;
        int bgA = (int) (145 * alpha);
        int barA = (int) (220 * alpha);
        int txtA = (int) (255 * alpha);
        int accent = bannerColor & 0x00FFFFFF;
        g.fill(x, y, x + w, y + h, (bgA << 24) | 0x0E1520);
        g.fill(x, y, x + 2, y + h, (barA << 24) | accent);
        g.fill(x + w - 2, y, x + w, y + h, (barA << 24) | accent);
        g.fill(x, y + h - 1, x + w, y + h, ((int) (120 * alpha) << 24) | accent);
        g.drawString(font, bannerText, x + padX, y + 5, (txtA << 24) | 0xF8FAFC, true);
    }

    /**
     * Renders Civillis-style district boundary walls using vanilla {@code textures/misc/forcefield.png}:
     * - Diagonal animated scrolling energy stripes aligned to world coordinates
     * - Gentle breathing pulse (1.5 rad/s) & smooth fade-in (0.45s) / fade-out (0.9s)
     * - Heightless world-bottom-to-top wall with camera-height-centered soft vertical alpha taper
     */
    static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !RenderPolicy.allowToolRender()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        boolean holdingDistrict = ToolItems.isDistrict(mc.player.getMainHandItem())
                || ToolItems.isDistrict(mc.player.getOffhandItem());
        boolean holdingAnyTool = holdingDistrict || ToolAim.holdingTool();

        long nowNs = System.nanoTime();
        float dtSec = lastWallFrameNs == 0L ? 0.016f : Math.clamp((nowNs - lastWallFrameNs) / 1_000_000_000f, 0.001f, 0.1f);
        lastWallFrameNs = nowNs;

        float targetAlpha = holdingDistrict ? 1.0f : (holdingAnyTool ? 0.72f : 0.0f);
        if (wallPhaseAlpha < targetAlpha) {
            wallPhaseAlpha = Math.min(targetAlpha, wallPhaseAlpha + dtSec / 0.45f);
        } else if (wallPhaseAlpha > targetAlpha) {
            wallPhaseAlpha = Math.max(targetAlpha, wallPhaseAlpha - dtSec / 0.90f);
        }
        if (wallPhaseAlpha <= 0.008f) return;

        String dim = mc.level.dimension().location().toString();
        List<CrowdData.Emitter> districts = new ArrayList<>();
        for (CrowdData.Emitter row : CrowdData.EMITTERS) {
            if (JurisdictionZones.isJurisdiction(row) && row.subLevel == null && LayoutFilter.shows(row)
                    && dim.equals(row.dim) && row.polygon != null && row.polygon.size() >= 3) {
                districts.add(row);
            }
        }
        if (districts.isEmpty()) return;

        var hit = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        CrowdData.Emitter hovered = hit != null ? JurisdictionZones.findAtAnyEnabled(districts, dim, hit.x, hit.z) : null;
        if (hovered == null) {
            var eye = mc.player.getEyePosition();
            var look = mc.player.getLookAngle();
            hovered = JurisdictionZones.rayHitDistrict(districts, dim, eye.x, eye.y, eye.z, look.x, look.y, look.z, ToolAim.REACH * 2.0);
        }
        if (hovered == null) hovered = JurisdictionZones.findAtAnyEnabled(districts, dim, mc.player.getX(), mc.player.getZ());
        boolean deleteHighlight = holdingDistrict && DistrictTool.isDeleting();

        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        double minY = mc.level.getMinBuildHeight();
        double maxY = mc.level.getMaxBuildHeight();
        double cy = Math.clamp(camera.y, minY + 6, maxY - 6);
        double[] ys = {
                minY,
                Math.clamp(cy - 32, minY, maxY),
                Math.clamp(cy - 10, minY, maxY),
                Math.clamp(cy + 14, minY, maxY),
                Math.clamp(cy + 38, minY, maxY),
                maxY
        };
        float[] bandProfile = {0.06f, 0.34f, 0.72f, 0.68f, 0.28f, 0.04f};

        double timeSec = nowNs / 1_000_000_000.0;
        float breathe = 1.0f + (float) Math.sin(timeSec * 1.5) * 0.14f;
        float scrollOffset = (float) ((timeSec * 0.42) % 1.0);
        float baseAlpha = 0.56f * wallPhaseAlpha * breathe;

        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f mat = pose.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, FORCEFIELD_TEXTURE);

        try {
            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            boolean hasQuads = false;

            for (CrowdData.Emitter row : districts) {
                List<double[]> poly = row.polygon;
                boolean active = row == hovered;
                int rgb = (active && deleteHighlight) ? DistrictTool.DELETE_COLOR : JurisdictionZones.color(row);
                float r = ((rgb >> 16) & 0xFF) / 255f;
                float g = ((rgb >> 8) & 0xFF) / 255f;
                float b = (rgb & 0xFF) / 255f;
                float boost = (active && holdingDistrict ? 1.28f : 1.0f) * (row.enabled ? 1.0f : 0.42f);

                int n = poly.size();
                double edgeDistAccum = 0.0;
                for (int i = 0; i < n; i++) {
                    double[] p0 = poly.get(i);
                    double[] p1 = poly.get((i + 1) % n);
                    float x0 = (float) p0[0], z0 = (float) p0[2];
                    float x1 = (float) p1[0], z1 = (float) p1[2];
                    double segLen = Math.hypot(x1 - x0, z1 - z0);
                    if (segLen < 0.02) continue;

                    float u0 = (float) (edgeDistAccum * 0.5) - scrollOffset;
                    float u1 = (float) ((edgeDistAccum + segLen) * 0.5) - scrollOffset;
                    edgeDistAccum += segLen;

                    for (int k = 0; k < ys.length - 1; k++) {
                        float y0 = (float) ys[k], y1 = (float) ys[k + 1];
                        if (y1 - y0 < 0.05f) continue;
                        float v0 = (float) (y0 * 0.5) + scrollOffset;
                        float v1 = (float) (y1 * 0.5) + scrollOffset;
                        float a0 = Math.clamp(baseAlpha * bandProfile[k] * boost, 0f, 0.85f);
                        float a1 = Math.clamp(baseAlpha * bandProfile[k + 1] * boost, 0f, 0.85f);
                        buf.addVertex(mat, x0, y0, z0).setUv(u0, v0).setColor(r, g, b, a0);
                        buf.addVertex(mat, x1, y0, z1).setUv(u1, v0).setColor(r, g, b, a0);
                        buf.addVertex(mat, x1, y1, z1).setUv(u1, v1).setColor(r, g, b, a1);
                        buf.addVertex(mat, x0, y1, z0).setUv(u0, v1).setColor(r, g, b, a1);
                        hasQuads = true;
                    }
                }
            }
            if (hasQuads) {
                BufferUploader.drawWithShader(buf.buildOrThrow());
            }
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            pose.popPose();
        }

        var buffers = mc.renderBuffers().bufferSource();
        var layer = RenderType.debugQuads();
        VertexConsumer vc = buffers.getBuffer(layer);
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f lineMat = pose.last().pose();
        try {
            for (CrowdData.Emitter row : districts) {
                boolean active = row == hovered;
                int rgb = (active && deleteHighlight) ? DistrictTool.DELETE_COLOR : JurisdictionZones.color(row);
                float r = ((rgb >> 16) & 0xFF) / 255f;
                float g = ((rgb >> 8) & 0xFF) / 255f;
                float b = (rgb & 0xFF) / 255f;
                float alpha = Math.clamp(0.45f * wallPhaseAlpha * (row.enabled ? 1.0f : 0.45f), 0f, 0.78f);
                for (double[] p : row.polygon) {
                    SelectionRenderer.thickSeg(vc, lineMat, camera,
                            new double[]{p[0], minY, p[2]}, new double[]{p[0], maxY, p[2]},
                            r, g, b, alpha, 0.045);
                }
            }
        } finally {
            pose.popPose();
            buffers.endBatch(layer);
        }
    }
}
