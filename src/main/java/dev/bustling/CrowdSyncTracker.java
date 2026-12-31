package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class CrowdSyncTracker {
   private final Map<Integer, LayoutPayloads.SyncActor> sent = new HashMap<>();
   private int total = -1;
   private long day;
   private long lastFull;
   private List<LayoutPayloads.SyncDeath> deaths = List.of();

   boolean hasActor(int var1) {
      return this.sent.containsKey(var1);
   }

   LayoutPayloads.CrowdComputeSync update(
      String var1,
      String var2,
      int var3,
      long var4,
      long var6,
      double var8,
      double var10,
      double var12,
      List<LayoutPayloads.SyncActor> var14,
      List<LayoutPayloads.SyncDeath> var15
   ) {
      boolean var16 = var3 != this.total || var4 != this.day || var6 - this.lastFull >= 20L || this.sent.size() != var14.size() || !this.deaths.equals(var15);
      if (!var16) {
         for (LayoutPayloads.SyncActor var17 : var14) {
            if (!this.sent.containsKey(var17.index())) {
               var16 = true;
               break;
            }
         }
      }

      if (var16) {
         this.total = var3;
         this.day = var4;
         this.lastFull = var6;
         this.deaths = List.copyOf(var15);
         this.sent.clear();

         for (LayoutPayloads.SyncActor var29 : var14) {
            this.sent.put(var29.index(), var29);
         }

         return new LayoutPayloads.CrowdComputeSync(var1, var2, var3, var4, true, var14, var15);
      } else {
         ArrayList var28 = null;

         for (LayoutPayloads.SyncActor var30 : var14) {
            LayoutPayloads.SyncActor var20 = this.sent.get(var30.index());
            boolean var21 = var30.panic() != var20.panic()
               || var30.hurt() != var20.hurt()
               || var30.aggro() != var20.aggro()
               || var30.aggroTarget() != var20.aggroTarget()
               || var30.speed() == 0.0F != (var20.speed() == 0.0F)
               || (var30.speed() < 0.0F || var20.speed() < 0.0F) && var30.speed() != var20.speed();
            if (!var21) {
               double var22 = var30.x() - var8;
               double var24 = var30.y() - var10;
               double var26 = var30.z() - var12;
               if (var22 * var22 + var24 * var24 + var26 * var26 > 1296.0 && (var6 + var30.index() & 1L) != 0L
                  || Math.abs(var30.x() - var20.x()) < 0.00390625
                     && Math.abs(var30.y() - var20.y()) < 0.00390625
                     && Math.abs(var30.z() - var20.z()) < 0.00390625
                     && Math.abs(var30.yaw() - var20.yaw()) < 0.012
                     && Math.abs(var30.speed() - var20.speed()) < 0.015625) {
                  continue;
               }
            }

            if (var28 == null) {
               var28 = new ArrayList();
            }

            var28.add(var30);
            this.sent.put(var30.index(), var30);
         }

         return var28 == null ? null : new LayoutPayloads.CrowdComputeSync(var1, var2, var3, var4, false, var28, List.of());
      }
   }
}
