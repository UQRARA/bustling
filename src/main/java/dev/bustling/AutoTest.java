package dev.bustling;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

public final class AutoTest {
   private static boolean spawned = false;
   private static boolean shot = false;
   private static int ticks = 0;

   private AutoTest() {
   }

   public static boolean enabled() {
      return System.getProperty("bustling.autotest") != null;
   }

   public static void onTick(ClientTickEvent var0) {
        if (var0.phase != net.minecraftforge.event.TickEvent.Phase.END) return;

      if (enabled()) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != null && var1.player != null) {
            ticks++;
            if (var1.screen instanceof PauseScreen) {
               var1.setScreen(null);
            }

            if (!spawned && ticks >= 200) {
               spawned = true;
               Camera var2 = var1.gameRenderer.getMainCamera();
               Vec3 var3 = var2.getPosition();
               double var4 = var3.x;
               double var6 = var3.y;
               double var8 = var3.z;
               CrowdData.Emitter var10 = new CrowdData.Emitter("autotest", "region");
               var10.a = new double[]{var4 - 10.0, var6, var8 - 10.0};
               var10.b = new double[]{var4 + 10.0, var6, var8 + 10.0};
               var10.count = 60;
               var10.alpha = 0.82;
               var10.size = 1.875;
               var10.maxDist = 64.0;
               CrowdData.EMITTERS.add(var10);
               CrowdData.save();
               Bustling.LOGGER.info("[Bustling][autotest] emitter at {} {} {} | cam {} {} {}", new Object[]{var4, var6, var8, var3.x, var3.y, var3.z});
            }

            if (spawned) {
               var1.player.setXRot(6.0F);
            }

            if (spawned && !shot && ticks >= 260) {
               shot = true;

               try {
                  Screenshot.grab(var1.gameDirectory, "bustling-autotest.png", var1.getMainRenderTarget(), var0x -> {});
                  Bustling.LOGGER.info("[Bustling][autotest] screenshot saved");
               } catch (Throwable var11) {
                  Bustling.LOGGER.error("[Bustling][autotest] screenshot failed: {}", var11.toString());
               }
            }
         }
      }
   }
}
