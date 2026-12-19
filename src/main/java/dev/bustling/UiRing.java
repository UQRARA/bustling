package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;

final class UiRing {
    private UiRing() {}

    static void draw(GuiGraphics g, int centerX, int centerY, int radius, int stroke, int color, double progress) {
        if (progress <= 0) return;
        int outer = radius * radius, inner = (radius - stroke) * (radius - stroke);
        for (int y = -radius; y <= radius; y++) {
            int start = radius + 1;
            for (int x = -radius; x <= radius + 1; x++) {
                int distance = x * x + y * y;
                boolean draw = distance <= outer && distance > inner && (progress >= 1 || angle(x, y) <= progress);
                if (draw) {
                    if (start > radius) start = x;
                } else if (start <= radius) {
                    g.fill(centerX + start, centerY + y, centerX + x, centerY + y + 1, color);
                    start = radius + 1;
                }
            }
        }
    }

    private static double angle(int x, int y) {
        double turn = Math.atan2(x, -y) / (Math.PI * 2.0);
        return turn < 0 ? turn + 1 : turn;
    }
}
