package dev.bustling;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

final class WantedTracker {
   static final long HOLD_TICKS = 600L;
   static final long DECAY_TICKS = 600L;
   static final long TOTAL_TICKS = 1200L;
   static final long MOB_TIMEOUT_TICKS = 320L;
   static final double SIGHT_RANGE_SQ = 4096.0;
   static final WantedTracker SERVER = new WantedTracker();
   static final WantedTracker CLIENT = new WantedTracker();
   private volatile WantedTracker.ScopeResolver scopeResolver = (var0, var1, var3) -> defaultScope(var0);
   private final Map<String, Map<Integer, WantedTracker.Entry>> scopes = new HashMap<>();

   void setScopeResolver(WantedTracker.ScopeResolver var1) {
      this.scopeResolver = var1 == null ? (var0, var1x, var3) -> defaultScope(var0) : var1;
   }

   String scopeFor(CrowdData.Emitter var1, double var2, double var4) {
      if (var1 == null) {
         return null;
      } else {
         WantedTracker.ScopeResolver var6 = this.scopeResolver;
         return var6 != null ? var6.resolve(var1, var2, var4) : defaultScope(var1);
      }
   }

   private WantedTracker() {
   }

   static String defaultScope(CrowdData.Emitter var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.dim != null && !var0.dim.isBlank() ? var0.dim : "minecraft:overworld";
         return "layout:" + var1 + ":" + var0.id;
      }
   }

   static String scopeOf(CrowdData.Emitter var0, double var1, double var3) {
      return PathBranches.inServerScope() ? SERVER.scopeFor(var0, var1, var3) : CLIENT.scopeFor(var0, var1, var3);
   }

   synchronized boolean isWanted(String var1, int var2, long var3) {
      if (var1 != null && var2 >= 0 && !this.scopes.isEmpty()) {
         Map var5 = this.scopes.get(var1);
         if (var5 == null) {
            return false;
         } else {
            WantedTracker.Entry var6 = (WantedTracker.Entry)var5.get(var2);
            if (var6 == null) {
               return false;
            } else {
               long var7 = var6.isPlayer ? 1200L : 320L;
               return var3 - var6.lastSeenTick < var7;
            }
         }
      } else {
         return false;
      }
   }

   synchronized void markSeen(String var1, int var2, long var3) {
      if (var1 != null && var2 >= 0 && !this.scopes.isEmpty()) {
         Map var5 = this.scopes.get(var1);
         if (var5 != null) {
            WantedTracker.Entry var6 = (WantedTracker.Entry)var5.get(var2);
            if (var6 != null && var3 > var6.lastSeenTick) {
               var6.lastSeenTick = var3;
            }
         }
      }
   }

   synchronized void clear() {
      this.scopes.clear();
   }

   synchronized void reportOffense(String var1, int var2, boolean var3, float var4, long var5) {
      if (var1 != null && var2 >= 0) {
         float var7 = Float.isFinite(var4) && var4 > 0.0F ? var4 : 1.0F;
         Map var8 = this.scopes.computeIfAbsent(var1, var0 -> new HashMap<>());
         WantedTracker.Entry var9 = (WantedTracker.Entry)var8.get(var2);
         if (var9 == null) {
            var8.put(var2, new WantedTracker.Entry(var5, var3, var7));
         } else {
            long var10 = !var9.isPlayer && !var3 ? 320L : 1200L;
            if (var5 - var9.lastSeenTick >= var10) {
               var9.totalDamage = var7;
            } else {
               var9.totalDamage = Math.min(1000000.0F, var9.totalDamage + var7);
            }

            var9.lastSeenTick = var5;
            var9.lastAttackTick = var5;
            var9.isPlayer = var9.isPlayer || var3;
         }
      }
   }

   synchronized void markSeenAllScopes(int var1, long var2) {
      if (var1 >= 0 && !this.scopes.isEmpty()) {
         for (Map<Integer, WantedTracker.Entry> var5 : this.scopes.values()) {
            WantedTracker.Entry var6 = (WantedTracker.Entry)var5.get(var1);
            if (var6 != null && var2 > var6.lastSeenTick) {
               var6.lastSeenTick = var2;
            }
         }
      }
   }

   synchronized void clearTarget(int var1) {
      if (var1 >= 0 && !this.scopes.isEmpty()) {
         Iterator var2 = this.scopes.entrySet().iterator();

         while (var2.hasNext()) {
            Map var3 = (Map)((Map.Entry)var2.next()).getValue();
            var3.remove(var1);
            if (var3.isEmpty()) {
               var2.remove();
            }
         }
      }
   }

   synchronized void prune(long var1) {
      if (!this.scopes.isEmpty()) {
         Iterator var3 = this.scopes.entrySet().iterator();

         while (var3.hasNext()) {
            Map<Integer, WantedTracker.Entry> var4 = (Map<Integer, WantedTracker.Entry>)((Map.Entry<?, ?>)var3.next()).getValue();
            var4.entrySet().removeIf(var2 -> {
               long var3x = ((WantedTracker.Entry)var2.getValue()).isPlayer ? 1200L : 320L;
               return var1 - ((WantedTracker.Entry)var2.getValue()).lastSeenTick >= var3x;
            });
            if (var4.isEmpty()) {
               var3.remove();
            }
         }
      }
   }

   synchronized boolean hasAnyWanted(String var1, long var2) {
      if (var1 != null && !this.scopes.isEmpty()) {
         Map<Integer, WantedTracker.Entry> var4 = this.scopes.get(var1);
         if (var4 != null && !var4.isEmpty()) {
            for (WantedTracker.Entry var6 : var4.values()) {
               long var7 = var6.isPlayer ? 1200L : 320L;
               if (var2 - var6.lastSeenTick < var7) {
                  return true;
               }
            }

            return false;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   synchronized Set<Integer> activeWantedPlayers(long var1) {
      if (this.scopes.isEmpty()) {
         return Set.of();
      } else {
         HashSet<Integer> var3 = null;

         for (Map<Integer, WantedTracker.Entry> var5 : this.scopes.values()) {
            for (Map.Entry var7 : var5.entrySet()) {
               WantedTracker.Entry var8 = (WantedTracker.Entry)var7.getValue();
               if (var8.isPlayer && var1 - var8.lastSeenTick < 1200L) {
                  if (var3 == null) {
                     var3 = new HashSet();
                  }

                  var3.add((Integer)var7.getKey());
               }
            }
         }

         return var3 == null ? Set.of() : var3;
      }
   }

   synchronized int pickTarget(String var1, Level var2, double var3, double var5, double var7, int var9, long var10, Predicate<LivingEntity> var12) {
      if (var1 != null && var2 != null && !this.scopes.isEmpty()) {
         Map var13 = this.scopes.get(var1);
         if (var13 != null && !var13.isEmpty()) {
            int var14 = -1;
            float var15 = -1.0F;
            double var16 = Double.POSITIVE_INFINITY;
            Iterator var18 = var13.entrySet().iterator();

            while (var18.hasNext()) {
               Map.Entry var19 = (Map.Entry)var18.next();
               int var20 = (Integer)var19.getKey();
               WantedTracker.Entry var21 = (WantedTracker.Entry)var19.getValue();
               long var22 = var21.isPlayer ? 1200L : 320L;
               if (var10 - var21.lastSeenTick >= var22) {
                  var18.remove();
               } else if (var2.getEntity(var20) instanceof LivingEntity var25 && var25.isAlive() && !var25.isSpectator()) {
                  if (var12 == null || var12.test(var25)) {
                     float var26 = var21.totalDamage;
                     double var27 = var25.distanceToSqr(var3, var5, var7);
                     double var29 = var20 == var9 ? var27 * 0.78 : var27;
                     if (var14 < 0 || var26 > var15 + 0.5F || Math.abs(var26 - var15) <= 0.5F && var29 < var16) {
                        var14 = var20;
                        var15 = var26;
                        var16 = var29;
                     }
                  }
               } else {
                  var18.remove();
               }
            }

            if (var13.isEmpty()) {
               this.scopes.remove(var1);
            }

            return var14;
         } else {
            return -1;
         }
      } else {
         return -1;
      }
   }

   synchronized WantedTracker.ScopeStatus scopeStatus(String var1, long var2) {
      if (var1 != null && !this.scopes.isEmpty()) {
         Map<Integer, WantedTracker.Entry> var4 = this.scopes.get(var1);
         if (var4 != null && !var4.isEmpty()) {
            double var5 = 0.0;
            boolean var7 = false;
            boolean var8 = false;
            boolean var9 = false;
            int var10 = -1;
            float var11 = 0.0F;

            for (Map.Entry<Integer, WantedTracker.Entry> var13 : var4.entrySet()) {
               WantedTracker.Entry var14 = (WantedTracker.Entry)var13.getValue();
               long var15 = var14.isPlayer ? 1200L : 320L;
               long var17 = Math.max(0L, var2 - var14.lastSeenTick);
               if (var17 < var15) {
                  double var19 = var14.isPlayer
                     ? (var17 <= 600L ? 1.0 : Compat1201.clamp(1.0 - (var17 - 600L) / 600.0, 0.0, 1.0))
                     : Compat1201.clamp(1.0 - var17 / 320.0, 0.0, 1.0);
                  if (var17 <= 40L) {
                     var7 = true;
                  } else if (var14.isPlayer && var17 <= 600L) {
                     var8 = true;
                  } else {
                     var9 = true;
                  }

                  if (var19 > var5) {
                     var5 = var19;
                  }

                  if (var14.totalDamage > var11) {
                     var11 = var14.totalDamage;
                     var10 = (Integer)var13.getKey();
                  }
               }
            }

            return new WantedTracker.ScopeStatus(var5, var7, var9 && !var7 && !var8, var10, var11);
         } else {
            return new WantedTracker.ScopeStatus(0.0, false, false, -1, 0.0F);
         }
      } else {
         return new WantedTracker.ScopeStatus(0.0, false, false, -1, 0.0F);
      }
   }

   private static final class Entry {
      long lastSeenTick;
      long lastAttackTick;
      boolean isPlayer;
      float totalDamage;

      Entry(long var1, boolean var3, float var4) {
         this.lastSeenTick = var1;
         this.lastAttackTick = var1;
         this.isPlayer = var3;
         this.totalDamage = Math.max(0.1F, var4);
      }
   }

   @FunctionalInterface
   interface ScopeResolver {
      String resolve(CrowdData.Emitter var1, double var2, double var4);
   }

   record ScopeStatus(double progress, boolean activelySeen, boolean draining, int topAttackerId, float topDamage) {
   }
}
