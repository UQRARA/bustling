package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

final class WheelSet {
    static final ResourceLocation BRASS = tex("foundry_drive");
    static final ResourceLocation CERAMIC = tex("orbit_drive");
    static final ResourceLocation WOOD = tex("foundry_switchgear");
    static final ResourceLocation ORANGE = tex("orbit_switchgear");

    private WheelSet() {
    }

    private static ResourceLocation tex(String name) {
        return Compat1201.rl("bustling", "textures/gui/" + name + ".png");
    }

    static int leftClearance(int screenWidth) {
        return Compat1201.clamp((long)(26 + (screenWidth - 320) / 10), 26, 36)
                + Compat1201.clamp((long)(screenWidth - 444), 0, 10);
    }

    static int rightClearance(int screenWidth) {
        return Compat1201.clamp((long)(32 + (screenWidth - 320) * 2 / 7 + Math.max(0, screenWidth - 420) / 5), 32, 72);
    }

    static int axleX(int left) {
        return left + 1;
    }

    static int pitch(int left) {
        return Compat1201.clamp((long)(2 * Math.round((float)(axleX(left) - 1) * 19.0F / 25.0F)), 22, 38);
    }

    static int centreY(int left, int top, int index) {
        return top + 97 + (index - 1) * pitch(left);
    }

    static int diameter(int left, int index) {
        float base = index == 1 ? 25.0F : 18.0F;
        return 2 * Math.round(base * (float)pitch(left) / 38.0F);
    }

    static int hitWheel(double mx, double my, int left, int top, float[] angles) {
        if (mx < 0.0D || mx > (double)(left + 4)) {
            return -1;
        }
        int best = -1;
        double bestR2 = 1.000001D;
        for (int i = 0; i < 3; i++) {
            double dx = mx - (double)axleX(left);
            double dy = my - (double)centreY(left, top, i);
            if (mx >= (double)axleX(left) && mx <= (double)(left + 4) && Math.abs(dy) < 4.0D) {
                return i;
            }
            double rad = (double)diameter(left, i) * 0.5D + 2.0D;
            double normR2 = (dx * dx + dy * dy) / (rad * rad);
            if (normR2 > 1.0D) {
                continue;
            }
            double teeth = i == 1 ? 12.0D : 8.0D;
            double scale = i == 1 ? 50.0D : 36.0D;
            double rTex = Math.sqrt(dx * dx + dy * dy) * scale / (rad - 2.0D);
            double toothPhase = (Math.atan2(dy, dx) - (double)angles[i]) * teeth / (Math.PI * 2.0D);
            double radialOff = rTex - 3.8D * teeth;
            if (radialOff <= -5.6D
                    || (radialOff <= 3.35D && Math.abs(toothPhase - Math.rint(toothPhase)) < 0.214D - radialOff * 0.0115D)) {
                return i;
            }
            if (normR2 < bestR2) {
                best = i;
                bestR2 = normR2;
            }
        }
        if (best < 0 && mx >= (double)(left - 2) && mx <= (double)(left + 4)) {
            for (int i = 0; i < 3; i++) {
                if (Math.abs(my - (double)centreY(left, top, i)) <= 6.0D) {
                    return i;
                }
            }
        }
        return best;
    }

    static void wheels(GuiGraphics gg, int left, int top, int activePage, int hovered, float[] angles, float dt) {
        ResourceLocation tex = UiStyle.orbit() ? CERAMIC : BRASS;
        int ax = axleX(left);
        int topY = centreY(left, top, 0);
        int botY = centreY(left, top, 2);
        int barCol = UiStyle.orbit() ? 0xFF22364C : 0xFF1C212A;
        gg.fill(left, topY - 14, left + 2, botY + 15, barCol);
        gg.fill(left + 2, topY - 14, left + 3, botY + 15, UiStyle.orbit() ? 0xFF9DAFD4 : 0xFF9E7638);

        float centerAng = (angles[1] - dt * (hovered < 0 ? 0.65F : 0.975F)) % 12.566371F;
        angles[1] = centerAng;
        angles[0] = angles[2] = 0.3926991F - 1.5F * centerAng;

        gg.enableScissor(0, 0, ax, gg.guiHeight());
        try {
            for (int i = 0; i < 3; i++) {
                int cy = centreY(left, top, i);
                int dia = diameter(left, i);
                int u = i == 1 ? 0 : 104;
                int src = i == 1 ? 100 : 72;
                PoseStack pose = gg.pose();
                pose.pushPose();
                try {
                    pose.translate((float)ax, (float)cy, 0.0F);
                    pose.mulPose(Axis.ZP.rotation(angles[i]));
                    if (hovered == i) {
                        gg.setColor(1.13F, 1.11F, 1.06F, 1.0F);
                    }
                    gg.blit(tex, -dia / 2, -dia / 2, dia, dia, (float)u, 0.0F, src, src, 256, 128);
                } finally {
                    if (hovered == i) {
                        gg.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                    }
                    pose.popPose();
                }
            }
        } finally {
            gg.disableScissor();
        }

        gg.enableScissor(0, 0, left + 3, gg.guiHeight());
        try {
            for (int i = 0; i < 3; i++) {
                int cy = centreY(left, top, i);
                gg.blit(tex, ax - 8, cy - 8, 16, 16, 182.0F, activePage == i ? 42.0F : 2.0F, 32, 32, 256, 128);
            }
        } finally {
            gg.disableScissor();
        }

        for (int i = 0; i < 3; i++) {
            int cy = centreY(left, top, i);
            if (activePage == i) {
                // Exact 2:1 aspect ratio (10x32 -> 5x16) so the brass/cyan pointer never squashes horizontally
                gg.blit(tex, left + 1, cy - 8, 5, 16, 214.0F, 42.0F, 10, 32, 256, 128);
            } else if (hovered == i) {
                gg.fill(left + 1, cy - 3, left + 4, cy + 3, UiStyle.orbit() ? 0xFF114666 : 0xFFF9C16F);
            }
        }
    }

    static float socketX(int span) {
        return Math.max(0.62F, Math.min(1.0F, (float)(span - 6) / 35.0F));
    }

    static float socketY(int span, int height) {
        return Math.min(
                Compat1201.clamp((float)(height - 3) / 108.0F, 0.35F, 1.0F),
                Compat1201.clamp((float)span / 50.0F, 0.84F, 1.0F)
        );
    }

    static float uniformScale(int span, int height) {
        return Math.min(socketX(span), socketY(span, height));
    }

    static int offset(int span) {
        return Math.round(13.0F * socketX(span));
    }

    static double armAngle(int span, float sx, float sy, float degrees) {
        double maxRad = Math.asin(Compat1201.clamp(
                (double)(((float)(span - offset(span)) - 14.0F * sx - 2.0F) / (108.0F * sy)),
                0.0D,
                Math.sqrt(0.5D)
        ));
        double midRad = Math.min(0.2617993877991494D, maxRad * 0.6D);
        return degrees <= 15.0F
                ? midRad * (double)degrees / 15.0D
                : midRad + (maxRad - midRad) * (double)(degrees - 15.0F) / 30.0D;
    }

    static boolean hitArm(double mx, double my, int edgeX, int pivotY, int screenW, int screenH, float degrees) {
        int span = screenW - edgeX;
        float s = uniformScale(span, screenH - pivotY);
        if (mx < (double)edgeX || mx >= (double)screenW) {
            return false;
        }
        double dx = mx - (double)(edgeX + offset(span));
        double dy = my - (double)pivotY;
        if (dx >= (double)(-14.0F * s - 2.0F) && dx <= (double)(14.0F * s + 2.0F)
                && dy >= (double)(-26.0F * s - 2.0F) && dy <= (double)(108.0F * s + 2.0F)) {
            return true;
        }
        double ang = armAngle(span, s, s, degrees);
        double cos = Math.cos(ang);
        double sin = Math.sin(ang);
        double rx = (dx * cos - dy * sin) / (double)s;
        double ry = (dx * sin + dy * cos) / (double)s;
        return ry >= -14.0D && ry <= 111.0D && Math.abs(rx) <= (double)(ry < 30.0D && ry > 14.0D ? 10 : 16);
    }

    static void arm(GuiGraphics gg, int edgeX, int pivotY, int screenW, int screenH, float degrees, boolean hovered) {
        int span = screenW - edgeX;
        // Strict uniform scaling (s, s) prevents ANY vertical/horizontal squashing of the brass knob & wooden lever!
        float s = uniformScale(span, screenH - pivotY);
        int state = (WorldSystem.enabled ? 1 : 0) + (ModPerfHud.isVisible() ? 2 : 0);
        ResourceLocation tex = UiStyle.orbit() ? ORANGE : WOOD;
        PoseStack pose = gg.pose();
        pose.pushPose();
        try {
            pose.translate((float)(edgeX + offset(span)), (float)pivotY, 0.0F);
            pose.pushPose();
            try {
                pose.scale(s, s, 1.0F);
                gg.blit(tex, -12, -26, 24, 134, 0.0F, 0.0F, 48, 268, 144, 304);
                gg.blit(tex, -9, -23, 18, 9, 36.0F * (float)state, 274.0F, 36, 18, 144, 304);
            } finally {
                pose.popPose();
            }
            pose.mulPose(Axis.ZP.rotation((float)(-armAngle(span, s, s, degrees))));
            pose.scale(s, s, 1.0F);
            if (hovered) {
                gg.setColor(1.13F, 1.1F, 1.06F, 1.0F);
            }
            gg.blit(tex, -14, -14, 28, 122, 56.0F, 0.0F, 56, 244, 144, 304);
        } finally {
            if (hovered) {
                gg.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            }
            pose.popPose();
        }
    }

    static float draw(GuiGraphics gg, int mx, int my, int left, int top, int panelW, int screenW, int screenH,
                      int activePage, ModSupportTab support, float[] angles, float leverDeg, float targetDeg,
                      long lastMs, long nowMs) {
        float dt = lastMs == 0L ? 0.0F : Compat1201.clamp((float)(nowMs - lastMs) * 0.001F, 0.0F, 0.1F);
        int hoveredWheel = hitWheel((double)mx, (double)my, left, top, angles);
        wheels(gg, left, top, activePage, hoveredWheel, angles, dt);
        leverDeg += (targetDeg - leverDeg) * (float)(-Math.expm1((double)(-dt * 18.0F)));
        if (Math.abs(targetDeg - leverDeg) < 0.05F) {
            leverDeg = targetDeg;
        }
        int edgeX = left + panelW - 1;
        int pivotY = top + 56;
        boolean hoveredArm = hitArm((double)mx, (double)my, edgeX, pivotY, screenW, screenH, leverDeg);
        arm(gg, edgeX, pivotY, screenW, screenH, leverDeg, hoveredArm);
        if (activePage == 2) {
            support.drawOverlay(gg, mx, my);
        }
        if (hoveredWheel >= 0 || hoveredArm) {
            gg.flush();
            String tipKey;
            if (hoveredWheel == 0) {
                tipKey = "world.tab_core";
            } else if (hoveredWheel == 1) {
                tipKey = "world.tab_visuals";
            } else if (hoveredWheel == 2) {
                tipKey = activePage == 2 ? "world.gear_back" : "world.support_bookmark_tip";
            } else {
                tipKey = WorldSystem.enabled ? "world.lever_on_tip" : "world.lever_off_tip";
            }
            UiKit.tooltip(gg, Texts.tr(tipKey), mx, my);
        }
        return leverDeg;
    }
}
