package dev.bustling;

import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.event.RenderGuiEvent;

/**
 * Floating performance HUD toggled via right-click on the WorldScreen lever.
 * Renders only on the gameplay HUD (outside WorldScreen), reports live metrics,
 * real JVM runtime RAM, and retains the last snapshot of the opposite crowd mode
 * whenever switching between Standard and Ragdoll modes.
 */
final class ModPerfHud {
    private static final int FPS_WINDOW = 240;
    private static final long[] FRAME_TIMES_NS = new long[FPS_WINDOW];
    private static final long[] SORT_SCRATCH = new long[FPS_WINDOW];

    private record ModeSnap(int calcActive, int calcTotal, double cpuPct, double cpuMs, int fpsAvg, int fpsLow) {}

    private static boolean visible;
    private static long lastFrameNs;
    private static int frameIdx;
    private static int frameFilled;

    private static long windowStartNs;
    private static long cpuTickAccumNs;
    private static long renderAccumNs;
    private static int tickSamples;
    private static int frameSamples;

    private static double cpuPercent;
    private static double cpuMsPerTick;
    private static double renderMsPerFrame;
    private static int fpsCurrent;
    private static int fpsAvg;
    private static int fpsLow;
    private static long ramUsedMb;
    private static long ramMaxMb;
    private static double modGpuMb;

    private static ModeSnap lastStandardSnap;
    private static ModeSnap lastRagdollSnap;

    private ModPerfHud() {}

    static boolean isVisible() { return visible; }

    static void toggle() {
        visible = !visible;
        if (visible) {
            long now = System.nanoTime();
            lastFrameNs = now;
            windowStartNs = now;
            frameIdx = 0;
            frameFilled = 0;
            cpuTickAccumNs = 0;
            renderAccumNs = 0;
            tickSamples = 0;
            frameSamples = 0;
            sampleMetrics(now);
        }
    }

    static void resetMetrics() {
        long now = System.nanoTime();
        lastFrameNs = now;
        windowStartNs = now;
        frameIdx = 0;
        frameFilled = 0;
        cpuTickAccumNs = 0;
        renderAccumNs = 0;
        tickSamples = 0;
        frameSamples = 0;
        cpuPercent = 0;
        cpuMsPerTick = 0;
        renderMsPerFrame = 0;
    }

    static void clearAll() {
        resetMetrics();
        lastStandardSnap = null;
        lastRagdollSnap = null;
    }

    static void addCpuTickNs(long ns) {
        if (!visible || ns <= 0) return;
        cpuTickAccumNs += ns;
        tickSamples++;
    }

    static void addRenderNs(long ns) {
        if (!visible || ns <= 0) return;
        renderAccumNs += ns;
    }

    static void onRenderGui(RenderGuiEvent.Post event) {
        if (!visible) return;
        long now = System.nanoTime();
        // Several render passes can contribute time to the same displayed frame.
        frameSamples++;
        recordFrame(now);
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && !mc.options.hideGui) {
            GuiGraphics gg = event.getGuiGraphics();
            int boxW = Math.min(computeWidth(mc.font), Math.max(80, gg.guiWidth() - 2 * UiMetrics.OUTER_MARGIN));
            int x = Math.max(UiMetrics.OUTER_MARGIN, gg.guiWidth() - boxW - 8);
            drawPanel(gg, mc.font, x, 8, boxW);
        }
    }

    private static void recordFrame(long now) {
        if (lastFrameNs != 0) {
            long dt = now - lastFrameNs;
            if (dt > 100_000L && dt < 2_000_000_000L) {
                FRAME_TIMES_NS[frameIdx] = dt;
                frameIdx = (frameIdx + 1) % FPS_WINDOW;
                if (frameFilled < FPS_WINDOW) frameFilled++;
            }
        }
        lastFrameNs = now;
        if (windowStartNs == 0) windowStartNs = now;
        if (now - windowStartNs >= 350_000_000L) {
            sampleMetrics(now);
        }
    }

    private static void sampleMetrics(long now) {
        long elapsedNs = Math.max(1_000_000L, now - windowStartNs);
        long totalBustlingNs = cpuTickAccumNs + renderAccumNs;
        cpuPercent = ForgeJdk.clamp((totalBustlingNs / (double) elapsedNs) * 100.0, 0.0, 100.0);
        cpuMsPerTick = tickSamples > 0 ? (cpuTickAccumNs / 1_000_000.0) / tickSamples : 0.0;
        renderMsPerFrame = frameSamples > 0 ? (renderAccumNs / 1_000_000.0) / frameSamples : 0.0;

        windowStartNs = now;
        cpuTickAccumNs = 0;
        renderAccumNs = 0;
        tickSamples = 0;
        frameSamples = 0;

        Minecraft mc = Minecraft.getInstance();
        fpsCurrent = Math.max(0, mc.getFps());
        if (frameFilled > 0) {
            long sumNs = 0;
            for (int i = 0; i < frameFilled; i++) {
                long v = FRAME_TIMES_NS[i];
                SORT_SCRATCH[i] = v;
                sumNs += v;
            }
            if (sumNs > 0) {
                fpsAvg = (int) Math.round((frameFilled * 1_000_000_000.0) / sumNs);
            }
            Arrays.sort(SORT_SCRATCH, 0, frameFilled);
            int lowCount = Math.max(1, (int) Math.ceil(frameFilled * 0.01));
            long lowSum = 0;
            for (int i = frameFilled - lowCount; i < frameFilled; i++) {
                lowSum += SORT_SCRATCH[i];
            }
            if (lowSum > 0) {
                fpsLow = (int) Math.round((lowCount * 1_000_000_000.0) / lowSum);
            }
            if (fpsCurrent == 0 && frameFilled > 0) fpsCurrent = fpsAvg;
        } else {
            fpsAvg = fpsCurrent;
            fpsLow = fpsCurrent;
        }

        Runtime rt = Runtime.getRuntime();
        ramUsedMb = Math.max(0L, (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L));
        ramMaxMb = Math.max(1L, rt.maxMemory() / (1024L * 1024L));

        int corpses = CrowdRagdolls.activeCorpseCount();
        int shards = CrowdRagdolls.activeShardCount();
        int displayed = CrowdPresence.visibleCount() + corpses;
        int skins = ClientSkinPacks.loadedSkinCount();
        int shadows = CachedShadowCaster.entryCount();
        long vramBytes = 1_250_000L
                + (long) skins * 22_528L
                + (long) displayed * 12_288L
                + (long) (shadows + corpses) * 4_096L
                + (long) shards * 2_048L;
        modGpuMb = vramBytes / (1024.0 * 1024.0);

        int calcActive = CrowdNavigation.activeCalculatedCount();
        int calcTotal = CrowdNavigation.totalSpawnedCount();
        boolean ragdoll = WorldSystem.ragdollCombat;
        if (WorldSystem.enabled && (calcTotal > 0 || tickSamples > 0 || frameFilled >= 8)) {
            ModeSnap snap = new ModeSnap(calcActive, calcTotal, cpuPercent, cpuMsPerTick, fpsAvg, fpsLow);
            if (ragdoll) lastRagdollSnap = snap;
            else lastStandardSnap = snap;
        }
    }

    private static int computeWidth(Font font) {
        int maxW = Math.max(168, font.width(Texts.tr("perf.title") + "  " + Texts.tr("perf.mode_ragdoll")));
        String[] labels = {
                Texts.tr("perf.displayed"), Texts.tr("perf.calculated"),
                Texts.tr("perf.cpu"), Texts.tr("perf.ram"),
                Texts.tr("perf.gpu"), Texts.tr("perf.fps")
        };
        int labelW = 0;
        for (String l : labels) labelW = Math.max(labelW, font.width(l));
        return Math.max(maxW + 18, labelW + 114);
    }

    private static void drawPanel(GuiGraphics gg, Font font, int x, int y, int w) {
        boolean ragdoll = WorldSystem.ragdollCombat;
        ModeSnap otherSnap = ragdoll ? lastStandardSnap : lastRagdollSnap;
        int rowH = 12;
        int pad = 6;
        int rows = 6 + (otherSnap != null ? 3 : 0);
        int h = pad * 2 + 15 + rows * rowH + (otherSnap != null ? 4 : 0);

        int accent = ragdoll ? 0xffe79a90 : 0xff86b6d6;
        gg.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xff10141b);
        gg.fill(x, y, x + w, y + h, 0xec182028);
        gg.fill(x, y, x + w, y + 2, accent);
        gg.fill(x, y + 15, x + w, y + 16, 0xff2a3342);
        UiKit.fillA(gg, x + 2, y + h - 2, 3, 1, UiTheme.copper, 100);
        UiKit.fillA(gg, x + w - 5, y + h - 2, 3, 1, UiTheme.copper, 100);

        String title = Texts.tr("perf.title");
        String modeStr = Texts.tr(ragdoll ? "perf.mode_ragdoll" : "perf.mode_standard");
        gg.drawString(font, title, x + pad, y + 5, 0xfff2eee6, false);
        int modeW = font.width(modeStr);
        gg.drawString(font, modeStr, x + w - pad - modeW, y + 5, accent, false);

        int displayed = CrowdPresence.visibleCount() + CrowdRagdolls.activeCorpseCount();
        int calcActive = CrowdNavigation.activeCalculatedCount();
        int calcTotal = CrowdNavigation.totalSpawnedCount();

        int rx = x + w - pad;
        int ry = y + 19;

        drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.displayed"),
                String.valueOf(displayed), 0xffc8d3e3, 0xff86cfd6);
        ry += rowH;

        String calcText = calcTotal > calcActive ? calcActive + " / " + calcTotal : String.valueOf(calcActive);
        drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.calculated"),
                calcText, 0xffc8d3e3, 0xff75f3a2);
        ry += rowH;

        drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.cpu"),
                String.format(Locale.ROOT, "%.1f%% (%.2fms)", cpuPercent, cpuMsPerTick),
                0xffc8d3e3, cpuPercent > 30.0 ? 0xffff716b : (cpuPercent > 12.0 ? 0xffe7cf87 : 0xfff2eee6));
        ry += rowH;

        long ramPct = ramMaxMb > 0 ? (ramUsedMb * 100L) / ramMaxMb : 0L;
        drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.ram"),
                ramUsedMb + "/" + ramMaxMb + "M (" + ramPct + "%)",
                0xffc8d3e3, ramPct > 85 ? 0xffff716b : 0xff9ec5ff);
        ry += rowH;

        drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.gpu"),
                String.format(Locale.ROOT, "~%.1f MB (%.2fms)", modGpuMb, renderMsPerFrame),
                0xffc8d3e3, 0xffd2b3ff);
        ry += rowH;

        int fpsColor = fpsLow >= 55 ? 0xff75f3a2 : (fpsLow >= 30 ? 0xffe7cf87 : 0xffff716b);
        drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.fps"),
                fpsCurrent + " / " + fpsAvg + " / " + fpsLow,
                0xffc8d3e3, fpsColor);

        if (otherSnap != null) {
            ry += rowH + 1;
            gg.fill(x + pad, ry, x + w - pad, ry + 1, 0xff2a3342);
            ry += 3;
            int otherAccent = ragdoll ? 0xff86b6d6 : 0xffe79a90;
            String snapLabel = Texts.tr(ragdoll ? "perf.snap_standard" : "perf.snap_ragdoll");
            gg.drawString(font, snapLabel, x + pad, ry, otherAccent, false);
            ry += rowH;

            String snapCalc = otherSnap.calcTotal() > otherSnap.calcActive()
                    ? otherSnap.calcActive() + "/" + otherSnap.calcTotal()
                    : String.valueOf(otherSnap.calcActive());
            drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.calculated"),
                    snapCalc + String.format(Locale.ROOT, " · %.1f%%", otherSnap.cpuPct()),
                    0xff9aa6b8, 0xffd7e0ec);
            ry += rowH;

            drawRow(gg, font, x + pad, rx, ry, Texts.tr("perf.fps"),
                    otherSnap.fpsAvg() + " / Low " + otherSnap.fpsLow(),
                    0xff9aa6b8, 0xffd7e0ec);
        }
    }

    private static void drawRow(GuiGraphics gg, Font font, int lx, int rx, int y, String label, String value, int lColor, int vColor) {
        gg.drawString(font, label, lx, y, lColor, false);
        int vw = font.width(value);
        gg.drawString(font, value, rx - vw, y, vColor, false);
    }
}
