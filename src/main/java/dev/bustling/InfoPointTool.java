package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

final class InfoPointTool {
    private record Label(Component text, float x, int color, Matrix4f pose) {}
    private static final float LABEL_BACKGROUND_DEPTH = -.6f;
    private static final InfoPoints.Type[] TYPES = InfoPoints.Type.values();
    private static int mode;

    private InfoPointTool() {}

    static boolean deleting() { return mode == TYPES.length; }
    static String modeKey() { return deleting() ? "common.delete" : "point." + TYPES[mode].key(); }
    static int color() {
        if (deleting()) return 0xe95c64;
        return switch (TYPES[mode]) {
            case INTEREST -> 0x82e8ad;
            case AVERSION -> 0xeeb165;
            case GUIDE -> 0x82beff;
        };
    }

    static void cycle(int direction) {
        mode = Math.floorMod(mode + direction, TYPES.length + 1);
        ToolHud.notify(Texts.tr(modeKey()));
        ToolSounds.step(direction > 0);
    }

    static void attack(Minecraft mc) {
        if (deleting()) {
            if (!ClientCrowdStore.planningReady() || !LayoutFilter.shows(LayoutFilter.Kind.POINT)) return;
            var row = target(mc);
            if (row == null || !CrowdData.EMITTERS.remove(row)) return;
            CrowdData.save();
            ToolSounds.remove();
            ToolHud.notify(Texts.tr("point.deleted"));
        } else place(mc);
    }

    private static void place(Minecraft mc) {
        if (!ClientCrowdStore.planningReady()) return;
        Vec3 location = ToolAim.layoutRay(mc.player, ToolAim.REACH);
        if (location == null) return;
        if (SablePlots.reserved(mc.level, location.x, location.z)) {
            ToolHud.notify(Texts.tr("notice.sable_devices_only"));
            return;
        }
        if (pick(mc, location) != null) {
            ToolHud.notify(Texts.tr("point.already_exists"));
            return;
        }
        var point = InfoPoints.create(mc.level.dimension().location().toString(), location);
        point.pointType = TYPES[mode].key();
        CrowdData.EMITTERS.add(point);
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

    static void open(Minecraft mc) {
        if (!ClientCrowdStore.planningReady() || !LayoutFilter.shows(LayoutFilter.Kind.POINT)) return;
        var point = target(mc);
        if (point != null) mc.setScreen(new InfoPointScreen(CrowdEdits.key(point), null));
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
        boolean deleting = item == ToolItems.Kind.POINT && deleting();
        var hovered = item == ToolItems.Kind.POINT ? target(mc) : null;
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = RenderType.debugQuads();
        var labels = new ArrayList<Label>();
        var consumer = buffers.getBuffer(layer);
        var matrix = pose.last().pose();
        for (var row : CrowdData.EMITTERS) {
            if (!InfoPoints.isPoint(row) || !dimension.equals(row.dim)) continue;
            var a = row.a;
            double distance = camera.distanceToSqr(a[0], a[1], a[2]);
            if (distance > 96 * 96) continue;
            boolean unreachable = !PointCoverage.reachable(row);
            boolean red = unreachable || hovered == row && deleting;
            double x = a[0] - camera.x, y = a[1] + .18 - camera.y, z = a[2] - camera.z;
            ring(consumer, matrix, x, y, z, .36, 32, .12f, .15f, .19f, .9f, .14);
            ring(consumer, matrix, x, y + .003, z, .36, 32, red ? 1f : hovered == row ? .63f : 1f,
                    red ? .35f : hovered == row ? .95f : 1f, red ? .39f : 1f, 1f, .075);
            if (hovered == row && item == ToolItems.Kind.POINT) {
                ring(consumer, matrix, x, y, z, InfoPoints.radius(row), 64, 1f,
                        red ? .35f : .95f, red ? .39f : 1f, .38f, .08);
            }
            if (distance > 36 * 36 && hovered != row) continue;
            var type = InfoPoints.type(row);
            String title = Texts.tr("point." + type.key());
            var text = Component.literal(unreachable ? Texts.tr("point.unreachable_label", title) : title)
                    .withStyle(ChatFormatting.BOLD);
            float half = mc.font.width(text) / 2f;
            float scale = (float)ForgeJdk.clamp(.032 + .00115 * (Math.sqrt(distance) - 4), .032, .061);
            pose.pushPose();
            pose.translate(x, a[1] + .80 - camera.y, z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            // Font offsets the main glyph along +Z after drawing its shadow.
            pose.scale(-scale, -scale, -scale);
            var labelPose = new Matrix4f(pose.last().pose());
            pose.popPose();
            int accent = 0xff000000 | (red ? InfoPoints.UNREACHABLE_COLOR : type.color);
            labelQuad(consumer, labelPose, half + 5, -8, -6, accent);
            labelQuad(consumer, labelPose, half + 5, -6, 8, 0xf21a222b);
            labels.add(new Label(text, -half, unreachable ? accent : 0xfffafafd, labelPose));
        }
        buffers.endBatch(layer);
        for (var label : labels) {
            mc.font.drawInBatch(label.text(), label.x(), -4, label.color(), true, label.pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        }
        if (!labels.isEmpty()) buffers.endBatch();
    }

    private static void labelQuad(VertexConsumer consumer, Matrix4f pose, float half, float top, float bottom, int color) {
        consumer.vertex(pose, -half, top, LABEL_BACKGROUND_DEPTH).color(color).endVertex();
        consumer.vertex(pose, -half, bottom, LABEL_BACKGROUND_DEPTH).color(color).endVertex();
        consumer.vertex(pose, half, bottom, LABEL_BACKGROUND_DEPTH).color(color).endVertex();
        consumer.vertex(pose, half, top, LABEL_BACKGROUND_DEPTH).color(color).endVertex();
    }

    private static void ring(VertexConsumer consumer, Matrix4f matrix, double x, double y, double z, double radius,
                             int segments, float red, float green, float blue, float alpha, double thickness) {
        double previousX = 1, previousZ = 0;
        double inside = radius - thickness / 2, outside = radius + thickness / 2;
        float height = (float)y;
        for (int i = 1; i <= segments; i++) {
            double angle = (Math.PI * 2) * i / segments;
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
