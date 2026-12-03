package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SimpleAnimatedParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

public final class ToolParticles {
   private static final int SCAN_COLOR = 7724031;
   private static final int ORBIT_COLOR = 8454029;
   private static final int COUNT = 9;
   private static final long COOLDOWN_NANOS = 125000000L;
   private static final int ORBIT_TICKS = 12;
   private static long lastShot;
   private static ClientLevel ringLevel;
   private static int ringTicks;

   private ToolParticles() {
   }

   public static void scan() {
      if (WorldSystem.enabled) {
         Minecraft var0 = Minecraft.getInstance();
         LocalPlayer var1 = var0.player;
         if (var0.level != null && var1 != null && ToolItems.isObject(var1.getMainHandItem())) {
            long var2 = System.nanoTime();
            if (lastShot == 0L || var2 - lastShot >= 125000000L) {
               lastShot = var2;
               ToolSounds.pick();
               Vec3 var4 = var1.getEyePosition();
               Vec3 var5 = var1.getLookAngle();
               double var6 = Math.toRadians(var1.getYRot());
               double var8 = -Math.cos(var6);
               double var10 = -Math.sin(var6);
               double var12 = -var10 * var5.y;
               double var14 = var10 * var5.x - var8 * var5.z;
               double var16 = var8 * var5.y;
               double var18 = var1.getMainArm() == HumanoidArm.LEFT ? -0.31 : 0.31;
               double var20 = var4.x + var5.x * 0.6 + var8 * var18 - var12 * 0.2;
               double var22 = var4.y + var5.y * 0.6 - var14 * 0.2;
               double var24 = var4.z + var5.z * 0.6 + var10 * var18 - var16 * 0.2;

               for (int var26 = 0; var26 < 9; var26++) {
                  double var27 = var26 * (Math.PI * 2.0 / 9.0);
                  double var29 = Math.cos(var27) * 0.075;
                  double var31 = Math.sin(var27) * 0.075;
                  double var33 = 0.32 + var26 * 0.045;
                  double var35 = 0.095 * var26;
                  double var37 = var5.x * var33 + var8 * var29 + var12 * var31;
                  double var39 = var5.y * var33 + var14 * var31;
                  double var41 = var5.z * var33 + var10 * var29 + var16 * var31;
                  emitDot(
                     var0,
                     7724031,
                     var20 + var5.x * var35 + var8 * var29,
                     var22 + var5.y * var35 + var14 * var31,
                     var24 + var5.z * var35 + var10 * var29,
                     var37,
                     var39,
                     var41
                  );
               }
            }
         }
      }
   }

   public static void startWorldRing() {
      if (WorldSystem.enabled) {
         Minecraft var0 = Minecraft.getInstance();
         LocalPlayer var1 = var0.player;
         if (var0.level != null && var1 != null && ToolItems.isSettings(var1.getMainHandItem())) {
            ringLevel = var0.level;
            ringTicks = 12;
            emitWorldRing(var0, var1.getEyePosition(), 0.0, 14);
         }
      }
   }

   public static void tick(ClientTickEvent var0) {
        if (var0.phase != net.minecraftforge.event.TickEvent.Phase.END) return;

      if (ringTicks > 0) {
         Minecraft var1 = Minecraft.getInstance();
         LocalPlayer var2 = var1.player;
         if (WorldSystem.enabled && var1.level == ringLevel && var2 != null && ToolItems.isSettings(var2.getMainHandItem())) {
            int var3 = 12 - --ringTicks;
            if ((var3 & 1) == 0) {
               emitWorldRing(var1, var2.getEyePosition(), var3 * 0.32, 7);
            }

            if (ringTicks == 0) {
               ringLevel = null;
            }
         } else {
            clear();
         }
      }
   }

   private static void emitWorldRing(Minecraft var0, Vec3 var1, double var2, int var4) {
      for (int var5 = 0; var5 < var4; var5++) {
         double var6 = var2 + var5 * ((Math.PI * 2) / var4);
         double var8 = Math.cos(var6);
         double var10 = Math.sin(var6);
         emitDot(var0, 8454029, var1.x + 0.94 * var8, var1.y - 0.46 + 0.1 * Math.sin(var6 * 2.0), var1.z + 0.94 * var10, -0.06 * var10, 0.014, 0.06 * var8);
      }
   }

   private static void emitDot(Minecraft var0, int var1, double var2, double var4, double var6, double var8, double var10, double var12) {
      Particle var15;
      if ((var15 = var0.particleEngine.createParticle(ParticleTypes.END_ROD, var2, var4, var6, var8, var10, var12)) instanceof SimpleAnimatedParticle) {
         SimpleAnimatedParticle var14 = (SimpleAnimatedParticle)var15;
         var14.setColor(var1);
         var14.setFadeColor(var1);
         var14.setLifetime(10);
         var14.scale(0.57F);
      }
   }

   public static void clear() {
      ringLevel = null;
      ringTicks = 0;
      lastShot = 0L;
   }
}
