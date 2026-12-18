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

    /** Renders the creator-togglable District Info Box at screen right-middle (aggro bar + current sub-area). */
    static void renderInfoBox(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        String dim = mc.level.dimension().location().toString();
        CrowdData.Emitter district = JurisdictionZones.findAt(CrowdData.EMITTERS, dim, mc.player.getX(), mc.player.getZ());
        if (district == null || !JurisdictionZones.showInfoHud(district)) return;

        var font = mc.font;
        String title = JurisdictionZones.prompt(district);
        if (title.isEmpty()) title = Texts.tr("jurisdiction.panel_title");
        String zone = currentSubZoneName(CrowdData.EMITTERS, district,
                mc.player.getX(), mc.player.getY(), mc.player.getZ());

        String scope = "jurisdiction:" + dim + ":" + district.id;
        var status = WantedTracker.CLIENT.scopeStatus(scope, CrowdNavigation.currentSimulationTick());
        double progress = Math.clamp(status.progress(), 0.0, 1.0);
        String stateText;
        int stateColor;
        int barColor;
        if (progress <= 0.001) {
            stateText = Texts.tr("jurisdiction.hud_aggro_calm");
            stateColor = 0xff6ee7b7;
            barColor = 0xff34d399;
        } else if (status.draining()) {
            stateText = Texts.tr("jurisdiction.hud_aggro_decay");
            stateColor = 0xfffcd34d;
            barColor = 0xfff59e0b;
        } else {
            stateText = Texts.tr("jurisdiction.hud_aggro_alert");
            stateColor = 0xfffda4af;
            barColor = 0xffef4444;
        }

        int w = 138;
        int h = 50;
        int x = g.guiWidth() - w - 8;
        int y = (g.guiHeight() - h) / 2;
        int accent = JurisdictionZones.color(district) & 0x00FFFFFF;

        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0x9926374a);
        g.fill(x, y, x + w, y + h, 0xc80f1823);
        g.fill(x, y, x + 2, y + h, 0xff000000 | accent);
        g.fill(x + 2, y + 15, x + w - 4, y + 16, 0x44000000 | accent);

        g.drawString(font, UiKit.ellipsis(font, title, w - 12), x + 7, y + 4, 0xfff8fafc, false);

        String zoneLine = Texts.tr("jurisdiction.hud_current_zone", zone);
        g.drawString(font, UiKit.ellipsis(font, zoneLine, w - 12), x + 7, y + 20, 0xffcbd5e1, false);

        String aggroLbl = Texts.tr("jurisdiction.hud_aggro_label");
        g.drawString(font, aggroLbl, x + 7, y + 32, 0xff94a3b8, false);
        int sw = font.width(stateText);
        g.drawString(font, stateText, x + w - 6 - sw, y + 32, stateColor, false);

        int barX = x + 7;
        int barY = y + 42;
        int barW = w - 13;
        int barH = 4;
        g.fill(barX, barY, barX + barW, barY + barH, 0xff1e293b);
        int fillW = (int) Math.round(barW * progress);
        if (fillW > 0) {
            g.fill(barX, barY, barX + fillW, barY + barH, barColor);
        }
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
        boolean deleteHighlight = holdingDistrict && (DistrictTool.isDeleting() || Screen.hasAltDown());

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
