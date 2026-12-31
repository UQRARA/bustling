package dev.bustling;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class ObjectEntries {
   static volatile Consumer<String> clientDropGroup = var0 -> {};
   static volatile BiConsumer<CrowdData.Emitter, CrowdData.Emitter.MobWeight> squadPickHook;
   private static final int LIMIT = 512;

   private ObjectEntries() {
   }

   static String key(CrowdData.Emitter.MobWeight var0) {
      return var0.entryId == null ? var0.id + "|" + (var0.nbt == null ? "" : var0.nbt) : "entry:" + var0.entryId;
   }

   static boolean validId(String var0) {
      if (var0 == null) {
         return true;
      } else if (var0.length() != 36) {
         return false;
      } else {
         try {
            return UUID.fromString(var0).toString().equals(var0);
         } catch (IllegalArgumentException var2) {
            return false;
         }
      }
   }

   static boolean valid(List<CrowdData.Emitter.MobWeight> var0) {
      if (var0 == null) {
         return true;
      } else if (var0.size() > 512) {
         return false;
      } else {
         HashSet var1 = new HashSet();

         for (CrowdData.Emitter.MobWeight var3 : var0) {
            if (var3 == null || var3.id == null || !Double.isFinite(var3.weight) || !validId(var3.entryId) || var3.entryId != null && !var1.add(var3.entryId)) {
               return false;
            }
         }

         return true;
      }
   }

   static CrowdData.Emitter.MobWeight copy(CrowdData.Emitter.MobWeight var0) {
      CrowdData.Emitter.MobWeight var1 = new CrowdData.Emitter.MobWeight(var0.id, var0.weight, var0.nbt, var0.name);
      var1.entryId = var0.entryId;
      return var1;
   }

   static boolean append(CrowdData.Emitter var0, String var1, String var2, String var3) {
      if (var0 != null && var1 != null && !CrowdRoster.isWhiteAppearance(var0) && !var1.equals("bustling:steve") && !var1.equals("bustling:alex")) {
         if (var0.mobs == null) {
            var0.mobs = new ArrayList<>();
         }

         if (squadPickHook == null) {
            var0.mobs.removeIf(var0x -> var0x == null || var0x.id.equals("bustling:steve") || var0x.id.equals("bustling:alex"));
         }

         if (var0.mobs.size() >= 512) {
            return false;
         } else {
            CrowdData.Emitter.MobWeight var4 = new CrowdData.Emitter.MobWeight(var1, 1.0, var2 == null ? "" : var2, var3 == null ? "" : var3);
            var4.entryId = UUID.randomUUID().toString();
            var0.mobs.add(var4);
            BiConsumer var5 = squadPickHook;
            if (var5 != null) {
               var5.accept(var0, var4);
            }

            return true;
         }
      } else {
         return false;
      }
   }

   static void addMob(CrowdData.Emitter var0, String var1, String var2, String var3) {
      if (append(var0, var1, var2, var3)) {
         finishAdding(var0, 1);
      }
   }

   static void finishAdding(CrowdData.Emitter var0, int var1) {
      int var2 = var0.mobs.size() - var1;
      double var3 = 0.0;

      for (int var5 = 0; var5 < var2; var5++) {
         var3 += var0.mobs.get(var5).weight;
      }

      double var9 = 1.0 / var0.mobs.size();

      for (int var7 = 0; var7 < var0.mobs.size(); var7++) {
         CrowdData.Emitter.MobWeight var8 = var0.mobs.get(var7);
         var8.weight = var7 < var2 && var3 > 1.0E-6 ? var8.weight / var3 * (1.0 - var1 * var9) : var9;
      }

      save(var0);
   }

   static void removeMob(CrowdData.Emitter var0, String var1) {
      if (var0 != null && var0.mobs != null) {
         for (int var2 = var0.mobs.size() - 1; var2 >= 0; var2--) {
            CrowdData.Emitter.MobWeight var3 = var0.mobs.get(var2);
            if (var3 != null && var3.id.equals(var1)) {
               var0.mobs.remove(var2);
               List var4 = CrowdTeams.detach(CrowdTeams.of(var0), Set.of(CrowdTeams.ObjectKey.of(var3)));
               var0.teams = var4.isEmpty() ? null : var4;
               balance(var0.mobs, null, 0.0);
               save(var0);
               break;
            }
         }
      }
   }

   static void setMobWeightByKey(CrowdData.Emitter var0, String var1, double var2) {
      if (var0 != null && var0.mobs != null && Double.isFinite(var2)) {
         for (CrowdData.Emitter.MobWeight var5 : var0.mobs) {
            if (var5 != null && key(var5).equals(var1)) {
               balance(var0.mobs, var5, Compat1201.clamp(var2, 0.0, 1.0));
               CrowdData.save();
               return;
            }
         }
      }
   }

   private static void balance(List<CrowdData.Emitter.MobWeight> var0, CrowdData.Emitter.MobWeight var1, double var2) {
      double var4 = 0.0;
      int var6 = 0;

      for (CrowdData.Emitter.MobWeight var8 : var0) {
         if (var8 != null && var8 != var1) {
            var4 += var8.weight;
            var6++;
         }
      }

      for (CrowdData.Emitter.MobWeight var10 : var0) {
         if (var10 != null) {
            if (var10 == var1) {
               var10.weight = var6 == 0 ? 1.0 : var2;
            } else {
               var10.weight = (1.0 - var2) * (var4 > 1.0E-6 ? var10.weight / var4 : 1.0 / var6);
            }
         }
      }
   }

   private static void save(CrowdData.Emitter var0) {
      clientDropGroup.accept(var0.id);
      CrowdData.save();
   }
}
