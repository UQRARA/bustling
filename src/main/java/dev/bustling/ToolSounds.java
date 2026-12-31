package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance.Attenuation;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

public final class ToolSounds {
   private static final SoundSource SOURCE = SoundSource.PLAYERS;

   private ToolSounds() {
   }

   private static void play(ToolSounds.Cue var0, SoundEvent var1, float var2, float var3) {
      long var4 = System.nanoTime();
      if (var0.lastPlayed == Long.MIN_VALUE || var4 - var0.lastPlayed >= var0.interval) {
         Minecraft var6 = Minecraft.getInstance();
         if (var6 != null
            && var6.options != null
            && !(var6.options.getSoundSourceVolume(SOURCE) <= 0.0F)
            && !(var6.options.getSoundSourceVolume(SoundSource.MASTER) <= 0.0F)) {
            SoundManager var7 = var6.getSoundManager();
            if (var7 != null) {
               var0.lastPlayed = var4;
               var7.play(
                  new SimpleSoundInstance(
                     var1.getLocation(), SOURCE, var2, var3, SoundInstance.createUnseededRandom(), false, 0, Attenuation.NONE, 0.0, 0.0, 0.0, true
                  )
               );
            }
         }
      }
   }

   public static void step(boolean var0) {
      play(ToolSounds.Cue.STEP, (SoundEvent)SoundEvents.NOTE_BLOCK_HAT.value(), 0.16F, var0 ? 1.28F : 1.06F);
   }

   public static void copied() {
      play(ToolSounds.Cue.COPY, SoundEvents.BOOK_PAGE_TURN, 0.48F, 1.16F);
   }

   public static void pasted() {
      play(ToolSounds.Cue.PASTE, SoundEvents.BOOK_PUT, 0.82F, 0.86F);
   }

   public static void changeMode(ToolConfig.Mode var0) {
      if (ToolConfig.mode != var0) {
         ToolConfig.mode = var0;

         float var1 = switch (var0) {
            case AREA -> 1.12F;
            case PATH -> 1.42F;
            case DELETE -> 0.8F;
            case NODES -> 1.27F;
         };
         play(ToolSounds.Cue.MODE, (SoundEvent)SoundEvents.NOTE_BLOCK_BIT.value(), 0.37F, var1);
      }
   }

   public static void pointMode(boolean var0, int var1) {
      float var10000;
      if (var0) {
         var10000 = 0.8F;
      } else {
         switch (Math.floorMod(var1, 5)) {
            case 0:
               var10000 = 1.06F;
               break;
            case 1:
               var10000 = 0.94F;
               break;
            case 2:
               var10000 = 1.22F;
               break;
            case 3:
               var10000 = 1.35F;
               break;
            default:
               var10000 = 1.48F;
         }
      }

      float var2 = var10000;
      play(ToolSounds.Cue.MODE, (SoundEvent)SoundEvents.NOTE_BLOCK_BIT.value(), 0.37F, var2);
   }

   public static void invertedMode(boolean var0) {
      play(ToolSounds.Cue.MODE, (SoundEvent)SoundEvents.NOTE_BLOCK_BIT.value(), 0.37F, var0 ? 0.92F : 1.18F);
   }

   public static void gear() {
      play(ToolSounds.Cue.PANEL, SoundEvents.LEVER_CLICK, 0.23F, 1.12F);
   }

   public static void pick() {
      play(ToolSounds.Cue.SCAN, (SoundEvent)SoundEvents.NOTE_BLOCK_BIT.value(), 0.24F, 1.43F);
   }

   public static void place(int var0) {
      float var1 = ToolConfig.mode == ToolConfig.Mode.PATH ? 1.09F : 0.97F;
      float var2 = var1 + 0.035F * Compat1201.clamp((long)(var0 - 1), 0, 6);
      play(ToolSounds.Cue.PLACE, (SoundEvent)SoundEvents.NOTE_BLOCK_XYLOPHONE.value(), 0.28F, var2);
   }

   public static void commit() {
      play(ToolSounds.Cue.COMMIT, (SoundEvent)SoundEvents.NOTE_BLOCK_BELL.value(), 0.31F, 1.27F);
   }

   public static void remove() {
      play(ToolSounds.Cue.REMOVE, (SoundEvent)SoundEvents.NOTE_BLOCK_SNARE.value(), 0.19F, 0.89F);
   }

   public static void deleted() {
      play(ToolSounds.Cue.DELETE, SoundEvents.GLASS_BREAK, 0.28F, 0.98F);
   }

   private static enum Cue {
      STEP(85L),
      MODE(55L),
      COPY(250L),
      PASTE(160L),
      PANEL(250L),
      SCAN(280L),
      PLACE(150L),
      COMMIT(190L),
      REMOVE(105L),
      DELETE(260L);

      final long interval;
      long lastPlayed = Long.MIN_VALUE;

      private Cue(long var3) {
         this.interval = var3 * 1000000L;
      }
   }
}
