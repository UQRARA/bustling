package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class CachedShadowCaster {
   private static final int MAX_CASTERS = 2048;
   private static final double MAX_DISTANCE_SQUARED = 4096.0;
   private static final IdentityHashMap<CrowdData.Emitter, Boolean> CURRENT = new IdentityHashMap<>();
   private static final HashMap<UUID, CachedShadowCaster.ShadowSpace> SPACES = new HashMap<>();
   private static CachedShadowCaster.Frame published = new CachedShadowCaster.Frame();
   private static CachedShadowCaster.Frame writing = new CachedShadowCaster.Frame();
   private static ClientLevel world;
   private static boolean recording;
   private static boolean hookVisited;

   private CachedShadowCaster() {
   }

   public static void clear() {
      published.clear();
      writing.begin();
      CURRENT.clear();
      SPACES.clear();
      world = null;
      recording = false;
   }

   public static void beginFrame() {
      ClientLevel var0 = Minecraft.getInstance().level;
      if (WorldSystem.enabled && WorldSystem.shadows && var0 != null) {
         if (world != var0) {
            clear();
            world = var0;
         }

         recording = true;
         writing.clear();
      } else {
         clear();
      }
   }

   public static void capture(CrowdData.Emitter var0, CrowdSampler.Ghost var1, Entity var2) {
      if (recording && WorldSystem.enabled && WorldSystem.shadows && var0 != null && var1 != null && writing.size < 2048) {
         if (Double.isFinite(var1.x()) && Double.isFinite(var1.y()) && Double.isFinite(var1.z()) && Float.isFinite(var1.size()) && !(var1.size() <= 0.0F)) {
            CachedShadowCaster.Entry var3 = writing.next();
            var3.emitter = var0;
            var3.ghost = var1;
            var3.white = AppearanceModes.isWhite(var0);
            var3.entity = var3.white ? null : var2;
         }
      }
   }

   public static void endFrame() {
      if (recording) {
         recording = false;
         if (WorldSystem.enabled && WorldSystem.shadows && Minecraft.getInstance().level == world) {
            writing.finish();
            CachedShadowCaster.Frame var0 = published;
            published = writing;
            writing = var0;
         } else {
            clear();
         }
      }
   }

   public static void render(PoseStack var0, BufferSource var1, float var2, Frustum var3, double var4, double var6, double var8) {
      if (WorldSystem.enabled && WorldSystem.shadows) {
         hookVisited = true;
         ClientLevel var10 = Minecraft.getInstance().level;
         if (var10 != null && var10 == world && published.size != 0) {
            if (CrowdData.EMITTERS.isEmpty()) {
               clear();
            } else {
               CURRENT.clear();
               SPACES.clear();

               for (CrowdData.Emitter var11 : CrowdData.EMITTERS) {
                  if (var11 != null && var11.enabled) {
                     CURRENT.put(var11, true);
                  }
               }

               Vec3 var25 = new Vec3(var4, var6, var8);

               try {
                  for (int var26 = 0; var26 < published.size; var26++) {
                     CachedShadowCaster.Entry var13 = published.entries.get(var26);
                     CrowdData.Emitter var14 = var13.emitter;
                     if (CURRENT.containsKey(var14) && AppearanceModes.isWhite(var14) == var13.white) {
                        CachedShadowCaster.ShadowSpace var15 = var14.subLevel == null ? null : SPACES.computeIfAbsent(var14.subLevel, var3x -> {
                           SablePlots.Frame var4x = SablePlots.frame(var10, var14, true);
                           return var4x == null ? null : new CachedShadowCaster.ShadowSpace(var4x, var4x.toPlot(var25));
                        });
                        if (var15 != null || var14.subLevel == null) {
                           CrowdSampler.Ghost var16 = var13.ghost;
                           Vec3 var17 = var15 == null ? var25 : var15.camera;
                           if (!(var17.distanceToSqr(var16.x(), var16.y(), var16.z()) > 4096.0)) {
                              if (var3 != null && var15 == null) {
                                 double var18 = Math.max(0.18, 0.3 * var16.size() / 1.875);
                                 double var20 = Math.max(0.4, (double)var16.size());
                                 if (!var3.isVisible(
                                    new AABB(
                                       var16.x() - var18, var16.y() - 0.2, var16.z() - var18, var16.x() + var18, var16.y() + var20 + 0.2, var16.z() + var18
                                    )
                                 )) {
                                    continue;
                                 }
                              }

                              ShadowGeometry.render(var14, var16, var13.white, var13.entity, var0, var1, var2, var17, var15 == null ? null : var15.frame);
                           }
                        }
                     }
                  }
               } finally {
                  CURRENT.clear();
                  SPACES.clear();
               }
            }
         }
      }
   }

   public static boolean hookVisited() {
      return hookVisited;
   }

   static int entryCount() {
      return published.size;
   }

   private static final class Entry {
      CrowdData.Emitter emitter;
      CrowdSampler.Ghost ghost;
      Entity entity;
      boolean white;

      void clear() {
         this.emitter = null;
         this.ghost = null;
         this.entity = null;
      }
   }

   private static final class Frame {
      final ArrayList<CachedShadowCaster.Entry> entries = new ArrayList<>();
      int size;
      int previousSize;

      void begin() {
         this.previousSize = this.size;
         this.size = 0;
      }

      void finish() {
         for (int var1 = this.size; var1 < this.previousSize; var1++) {
            this.entries.get(var1).clear();
         }
      }

      void clear() {
         this.entries.clear();
         this.size = this.previousSize = 0;
      }

      CachedShadowCaster.Entry next() {
         if (this.size == this.entries.size()) {
            this.entries.add(new CachedShadowCaster.Entry());
         }

         return this.entries.get(this.size++);
      }
   }

   private record ShadowSpace(SablePlots.Frame frame, Vec3 camera) {
   }
}
