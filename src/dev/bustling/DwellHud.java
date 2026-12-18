package dev.bustling;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

final class DwellHud {
    private static final int SIZE = 7;
    private static final int SAMPLE_GRID = 4;
    private static final int SAMPLES = SAMPLE_GRID * SAMPLE_GRID;
    private static final double[][] CIRCLE = circle();

    private DwellHud() {}

    static void render(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.options.hideGui) return;
        var g = event.getGuiGraphics();
        JurisdictionClient.renderBanner(g);
        JurisdictionClient.renderInfoBox(g);
        double progress = CrowdNavigation.dwellProgress(mc);
        if (progress < 0) return;
        int left = (g.guiWidth() - SIZE) / 2, top = 8;
        int fill = WorldSystem.playerRadius < 0 ? 0xF8FAFC : 0xFF5D62;
        for (int i = 0; i < CIRCLE.length; i++) {
            var angles = CIRCLE[i];
            if (angles.length == 0) continue;
            int x = left + i % SIZE, y = top + i / SIZE;
            int filled = 0;
            for (double angle : angles) if (angle < progress) filled++;
            if (filled < angles.length) {
                int background = (96 * angles.length / SAMPLES << 24) | 0x353C46;
                g.fill(x, y, x + 1, y + 1, background);
            }
            if (filled != 0) g.fill(x, y, x + 1, y + 1, (255 * filled / SAMPLES << 24) | fill);
        }
    }

    private static double[][] circle() {
        var pixels = new double[SIZE * SIZE][];
        double radius = SIZE / 2.0;
        for (int i = 0; i < pixels.length; i++) {
            double[] angles = new double[SAMPLES];
            int covered = 0;
            for (int sample = 0; sample < SAMPLES; sample++) {
                double x = i % SIZE - radius + (sample % SAMPLE_GRID + .5) / SAMPLE_GRID;
                double y = i / SIZE - radius + (sample / SAMPLE_GRID + .5) / SAMPLE_GRID;
                if (x * x + y * y > radius * radius) continue;
                double turn = Math.atan2(x, -y) / Math.TAU;
                angles[covered++] = turn < 0 ? turn + 1 : turn;
            }
            pixels[i] = Arrays.copyOf(angles, covered);
        }
        return pixels;
    }
}
