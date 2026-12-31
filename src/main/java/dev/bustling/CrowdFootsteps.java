package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

final class CrowdFootsteps {
   private static final int MAX_SOUNDS_PER_TICK = 3;
   private static ClientLevel lastWorld;
   private static long lastTick = Long.MIN_VALUE;
   private static int played;

   private CrowdFootsteps() {
   }

   static void clear() {
      lastWorld = null;
      lastTick = Long.MIN_VALUE;
      played = 0;
   }

   static void play(ClientLevel var0, double var1, double var3, double var5) {
      LocalPlayer var7 = Minecraft.getInstance().player;
      Vec3 var8 = SablePlots.project(var0, new Vec3(var1, var3, var5));
      if (var7 != null && !(var7.distanceToSqr(var8) > 256.0)) {
         long var9 = var0.getGameTime();
         if (lastWorld != var0 || lastTick != var9) {
            lastWorld = var0;
            lastTick = var9;
            played = 0;
         }

         if (played < 3) {
            BlockPos var11 = BlockPos.containing(var1, var3 - 0.04, var5);
            BlockState var12 = var0.getBlockState(var11);
            if (!var12.isAir()) {
               SoundType var13 = var12.getSoundType(var0, var11, null);
               var0.playLocalSound(
                  var8.x, var8.y, var8.z, var13.getStepSound(), SoundSource.NEUTRAL, Math.min(0.25F, 0.16F * var13.getVolume()), var13.getPitch(), false
               );
               played++;
            }
         }
      }
   }
}
