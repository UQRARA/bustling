package dev.bustling;

import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

final class ServerStructures {
   private final CreateObstacles create = new CreateObstacles();
   private final SableObstacles sable = new SableObstacles();
   boolean active;

   void begin(ServerLevel var1, long var2, double var4, List<ServerPlayer> var6) {
      this.sable.begin(var1);
      boolean var7 = true;

      for (ServerPlayer var8 : var6) {
         if (var7) {
            this.create.begin(var1, var8.position(), var2, var4, false);
         } else {
            this.create.scan(var1, var8.position(), var2, var4, false);
         }

         var7 = false;
      }

      if (var7) {
         this.create.clear();
      }

      this.active = this.sable.enabled() || this.create.hasNearbyStructures();
   }

   double escape(double var1, double var3, double var5, double var7, double var9) {
      AABB var11 = new AABB(var1 - var7, var3, var5 - var7, var1 + var7, var3 + var9, var5 + var7);
      AABB var12 = this.create.threat(var11);
      if (var12 != null) {
         return CreateObstacles.escapeHeading(var11, var12);
      } else {
         SableObstacles.Approach var13 = this.sable.approaching(var11);
         return var13 == null ? Double.NaN : var13.heading();
      }
   }

   boolean blocks(
      ServerLevel var1, CrowdData.Emitter var2, double var3, double var5, double var7, double var9, double var11, double var13, double var15, double var17
   ) {
      AABB var19 = new AABB(var3 - var9, var5 + 0.01, var7 - var9, var3 + var9, var5 + var11, var7 + var9);
      if (var2.subLevel == null && this.create.blocks(var19, var13, var15, var17)) {
         return true;
      } else if (!this.sable.enabled()) {
         return false;
      } else {
         SablePlots.Frame var20 = var2.subLevel == null ? null : SablePlots.frame(var1, var2, false);
         return var2.subLevel != null && var20 == null ? false : this.sable.blocks(var2.subLevel, var20, var19, var13, var15, var17);
      }
   }
}
