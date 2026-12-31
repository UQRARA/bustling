package dev.bustling;

import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.event.RenderGuiEvent.Post;

final class ModPerfHud {
   private static final int FPS_WINDOW = 240;
   private static final long[] FRAME_TIMES_NS = new long[240];
   private static final long[] SORT_SCRATCH = new long[240];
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
   private static ModPerfHud.ModeSnap lastStandardSnap;
   private static ModPerfHud.ModeSnap lastRagdollSnap;

   private ModPerfHud() {
   }

   static boolean isVisible() {
      return visible;
   }

   static void toggle() {
      visible = !visible;
      if (visible) {
         long var0 = System.nanoTime();
         lastFrameNs = var0;
         windowStartNs = var0;
         frameIdx = 0;
         frameFilled = 0;
         cpuTickAccumNs = 0L;
         renderAccumNs = 0L;
         tickSamples = 0;
         frameSamples = 0;
         sampleMetrics(var0);
      }
   }

   static void resetMetrics() {
      long var0 = System.nanoTime();
      lastFrameNs = var0;
      windowStartNs = var0;
      frameIdx = 0;
      frameFilled = 0;
      cpuTickAccumNs = 0L;
      renderAccumNs = 0L;
      tickSamples = 0;
      frameSamples = 0;
      cpuPercent = 0.0;
      cpuMsPerTick = 0.0;
      renderMsPerFrame = 0.0;
   }

   static void clearAll() {
      resetMetrics();
      lastStandardSnap = null;
      lastRagdollSnap = null;
   }

   static void addCpuTickNs(long var0) {
      if (visible && var0 > 0L) {
         cpuTickAccumNs += var0;
         tickSamples++;
      }
   }

   static void addRenderNs(long var0) {
      if (visible && var0 > 0L) {
         renderAccumNs += var0;
      }
   }

   static void onRenderGui(Post var0) {
      if (visible) {
         long var1 = System.nanoTime();
         frameSamples++;
         recordFrame(var1);
         Minecraft var3 = Minecraft.getInstance();
         if (var3.screen == null && !var3.options.hideGui) {
            GuiGraphics var4 = var0.getGuiGraphics();
            int var5 = Math.min(computeWidth(var3.font), Math.max(80, var4.guiWidth() - 12));
            int var6 = Math.max(6, var4.guiWidth() - var5 - 8);
            drawPanel(var4, var3.font, var6, 8, var5);
         }
      }
   }

   private static void recordFrame(long var0) {
      if (lastFrameNs != 0L) {
         long var2 = var0 - lastFrameNs;
         if (var2 > 100000L && var2 < 2000000000L) {
            FRAME_TIMES_NS[frameIdx] = var2;
            frameIdx = (frameIdx + 1) % 240;
            if (frameFilled < 240) {
               frameFilled++;
            }
         }
      }

      lastFrameNs = var0;
      if (windowStartNs == 0L) {
         windowStartNs = var0;
      }

      if (var0 - windowStartNs >= 350000000L) {
         sampleMetrics(var0);
      }
   }

   private static void sampleMetrics(long var0) {
      long var2 = Math.max(1000000L, var0 - windowStartNs);
      long var4 = cpuTickAccumNs + renderAccumNs;
      cpuPercent = Compat1201.clamp((double)var4 / var2 * 100.0, 0.0, 100.0);
      cpuMsPerTick = tickSamples > 0 ? cpuTickAccumNs / 1000000.0 / tickSamples : 0.0;
      renderMsPerFrame = frameSamples > 0 ? renderAccumNs / 1000000.0 / frameSamples : 0.0;
      windowStartNs = var0;
      cpuTickAccumNs = 0L;
      renderAccumNs = 0L;
      tickSamples = 0;
      frameSamples = 0;
      Minecraft var6 = Minecraft.getInstance();
      fpsCurrent = Math.max(0, var6.getFps());
      if (frameFilled > 0) {
         long var7 = 0L;

         for (int var9 = 0; var9 < frameFilled; var9++) {
            long var10 = FRAME_TIMES_NS[var9];
            SORT_SCRATCH[var9] = var10;
            var7 += var10;
         }

         if (var7 > 0L) {
            fpsAvg = (int)Math.round(frameFilled * 1.0E9 / var7);
         }

         Arrays.sort(SORT_SCRATCH, 0, frameFilled);
         int var20 = Math.max(1, (int)Math.ceil(frameFilled * 0.01));
         long var22 = 0L;

         for (int var12 = frameFilled - var20; var12 < frameFilled; var12++) {
            var22 += SORT_SCRATCH[var12];
         }

         if (var22 > 0L) {
            fpsLow = (int)Math.round(var20 * 1.0E9 / var22);
         }

         if (fpsCurrent == 0 && frameFilled > 0) {
            fpsCurrent = fpsAvg;
         }
      } else {
         fpsAvg = fpsCurrent;
         fpsLow = fpsCurrent;
      }

      Runtime var19 = Runtime.getRuntime();
      ramUsedMb = Math.max(0L, (var19.totalMemory() - var19.freeMemory()) / 1048576L);
      ramMaxMb = Math.max(1L, var19.maxMemory() / 1048576L);
      int var8 = CrowdRagdolls.activeCorpseCount();
      int var21 = CrowdRagdolls.activeShardCount();
      int var23 = CrowdPresence.visibleCount() + var8;
      int var11 = ClientSkinPacks.loadedSkinCount();
      int var24 = CachedShadowCaster.entryCount();
      long var13 = 1250000L + var11 * 22528L + var23 * 12288L + (var24 + var8) * 4096L + var21 * 2048L;
      modGpuMb = var13 / 1048576.0;
      int var15 = CrowdNavigation.activeCalculatedCount();
      int var16 = CrowdNavigation.totalSpawnedCount();
      boolean var17 = WorldSystem.ragdollCombat;
      if (WorldSystem.enabled && (var16 > 0 || tickSamples > 0 || frameFilled >= 8)) {
         ModPerfHud.ModeSnap var18 = new ModPerfHud.ModeSnap(var15, var16, cpuPercent, cpuMsPerTick, fpsAvg, fpsLow);
         if (var17) {
            lastRagdollSnap = var18;
         } else {
            lastStandardSnap = var18;
         }
      }
   }

   private static int computeWidth(Font var0) {
      int var1 = Math.max(168, var0.width(Texts.tr("perf.title") + "  " + Texts.tr("perf.mode_ragdoll")));
      String[] var2 = new String[]{
         Texts.tr("perf.displayed"), Texts.tr("perf.calculated"), Texts.tr("perf.cpu"), Texts.tr("perf.ram"), Texts.tr("perf.gpu"), Texts.tr("perf.fps")
      };
      int var3 = 0;

      for (String var4 : var2) {
         var3 = Math.max(var3, var0.width(var4));
      }

      return Math.max(var1 + 18, var3 + 114);
   }

   private static void drawPanel(GuiGraphics var0, Font var1, int var2, int var3, int var4) {
      boolean var5 = WorldSystem.ragdollCombat;
      ModPerfHud.ModeSnap var6 = var5 ? lastStandardSnap : lastRagdollSnap;
      byte var7 = 12;
      byte var8 = 6;
      int var9 = 6 + (var6 != null ? 3 : 0);
      int var10 = var8 * 2 + 15 + var9 * var7 + (var6 != null ? 4 : 0);
      int var11 = var5 ? -1598832 : -7948586;
      HudSkin.meter(var0, var2, var3, var4, var10, var11);
      String var12 = Texts.tr("perf.title");
      String var13 = Texts.tr(var5 ? "perf.mode_ragdoll" : "perf.mode_standard");
      HudSkin.label(var0, var1, var12, var2 + var8, var3 + 5, -856346, false, 1);
      int var14 = var1.width(var13);
      HudSkin.label(var0, var1, var13, var2 + var4 - var8 - var14, var3 + 5, var11, false, 2);
      int var15 = CrowdPresence.visibleCount() + CrowdRagdolls.activeCorpseCount();
      int var16 = CrowdNavigation.activeCalculatedCount();
      int var17 = CrowdNavigation.totalSpawnedCount();
      int var18 = var2 + var4 - var8;
      int var19 = var3 + 19;
      drawRow(var0, var1, var2 + var8, var18, var19, Texts.tr("perf.displayed"), String.valueOf(var15), -3615773, -7942186);
      var19 += var7;
      String var20 = var17 > var16 ? var16 + " / " + var17 : String.valueOf(var16);
      drawRow(var0, var1, var2 + var8, var18, var19, Texts.tr("perf.calculated"), var20, -3615773, -9047134);
      var19 += var7;
      drawRow(
         var0,
         var1,
         var2 + var8,
         var18,
         var19,
         Texts.tr("perf.cpu"),
         String.format(Locale.ROOT, "%.1f%% (%.2fms)", cpuPercent, cpuMsPerTick),
         -3615773,
         cpuPercent > 30.0 ? -36501 : (cpuPercent > 12.0 ? -1585273 : -856346)
      );
      var19 += var7;
      long var21 = ramMaxMb > 0L ? ramUsedMb * 100L / ramMaxMb : 0L;
      drawRow(
         var0,
         var1,
         var2 + var8,
         var18,
         var19,
         Texts.tr("perf.ram"),
         ramUsedMb + "/" + ramMaxMb + "M (" + var21 + "%)",
         -3615773,
         var21 > 85L ? -36501 : -6371841
      );
      var19 += var7;
      drawRow(
         var0,
         var1,
         var2 + var8,
         var18,
         var19,
         Texts.tr("perf.gpu"),
         String.format(Locale.ROOT, "~%.1f MB (%.2fms)", modGpuMb, renderMsPerFrame),
         -3615773,
         -2968577
      );
      var19 += var7;
      int var23 = fpsLow >= 55 ? -9047134 : (fpsLow >= 30 ? -1585273 : -36501);
      drawRow(var0, var1, var2 + var8, var18, var19, Texts.tr("perf.fps"), fpsCurrent + " / " + fpsAvg + " / " + fpsLow, -3615773, var23);
      if (var6 != null) {
         var19 += var7 + 1;
         HudSkin.divide(var0, var2 + var8, var19, var2 + var4 - var8, var19 + 1, -14011582);
         var19 += 3;
         int var24 = var5 ? -7948586 : -1598832;
         String var25 = Texts.tr(var5 ? "perf.snap_standard" : "perf.snap_ragdoll");
         HudSkin.label(var0, var1, var25, var2 + var8, var19, var24, false, 4);
         var19 += var7;
         String var26 = var6.calcTotal() > var6.calcActive() ? var6.calcActive() + "/" + var6.calcTotal() : String.valueOf(var6.calcActive());
         drawRow(
            var0,
            var1,
            var2 + var8,
            var18,
            var19,
            Texts.tr("perf.calculated"),
            var26 + String.format(Locale.ROOT, " · %.1f%%", var6.cpuPct()),
            -6641992,
            -2629396
         );
         var19 += var7;
         drawRow(var0, var1, var2 + var8, var18, var19, Texts.tr("perf.fps"), var6.fpsAvg() + " / Low " + var6.fpsLow(), -6641992, -2629396);
      }
   }

   private static void drawRow(GuiGraphics var0, Font var1, int var2, int var3, int var4, String var5, String var6, int var7, int var8) {
      HudSkin.label(var0, var1, var5, var2, var4, var7, false, 3);
      int var9 = var1.width(var6);
      HudSkin.label(var0, var1, var6, var3 - var9, var4, var8, false, 4);
   }

   private record ModeSnap(int calcActive, int calcTotal, double cpuPct, double cpuMs, int fpsAvg, int fpsLow) {
   }
}
