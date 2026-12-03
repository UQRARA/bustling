package dev.bustling;

import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

public final class DebugGive {
   private static final boolean ENABLED = System.getProperty("bustling.givewand") != null;
   private static boolean done = false;

   private DebugGive() {
   }

   private static void lanetest(Minecraft var0) {
      try {
         CrowdData.Emitter var1 = new CrowdData.Emitter("lanetest", "line");
         var1.path = new ArrayList<>();
         double var2 = var0.player.getX();
         double var4 = var0.player.getY();
         double var6 = var0.player.getZ();

         for (int var8 = 0; var8 <= 20; var8++) {
            var1.path.add(new double[]{var2 + var8, var4, var6});
         }

         var1.width = 3.0;
         var1.speed = 1.0;
         var1.ground = true;
         var1.bornAt = System.currentTimeMillis();
         CrowdData.EMITTERS.add(var1);
         var1.applyDensity();
         CrowdData.save();
      } catch (Throwable var9) {
         Bustling.LOGGER.error("[Bustling][lanetest] 异常 {}", var9.toString());
      }
   }

   public static void onTick(ClientTickEvent var0) {
        if (var0.phase != net.minecraftforge.event.TickEvent.Phase.END) return;

      if (ENABLED && !done) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.player != null && var1.level != null) {
            done = true;
            var1.player.getInventory().setItem(0, ToolItems.Kind.REGION.stack());
            var1.player.getInventory().setItem(1, ToolItems.Kind.OBJECT.stack());
            var1.player.getInventory().selected = 0;
            if (System.getProperty("bustling.openscreen") != null) {
               var1.setScreen(new ToolScreen());
            }

            if (System.getProperty("bustling.editscreen") != null) {
               EditTool.selectAt(var1.player.position());
               var1.setScreen(new EditScreen());
            }

            Bustling.LOGGER.info("[Bustling][debug] gave unified wand to hotbar slot 0");
            if (System.getProperty("bustling.lanetest") != null) {
               lanetest(var1);
            }

            ToolUi.flash();
         }
      }
   }
}
