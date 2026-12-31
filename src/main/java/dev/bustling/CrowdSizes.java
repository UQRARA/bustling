package dev.bustling;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

final class CrowdSizes {
   private CrowdSizes() {
   }

   static CrowdSizes.Tier parse(String var0) {
      if ("large".equalsIgnoreCase(var0)) {
         return CrowdSizes.Tier.LARGE;
      } else {
         return "small".equalsIgnoreCase(var0) ? CrowdSizes.Tier.SMALL : CrowdSizes.Tier.MEDIUM;
      }
   }

   static boolean valid(Map<String, String> var0) {
      if (var0 == null) {
         return true;
      } else if (var0.size() > 512) {
         return false;
      } else {
         for (Entry var1 : var0.entrySet()) {
            String var3 = (String)var1.getKey();
            String var4 = (String)var1.getValue();
            if (var3 == null || var3.isBlank() || var3.length() > 300) {
               return false;
            }

            if (!"small".equals(var4) && !"large".equals(var4) && !"medium".equals(var4)) {
               return false;
            }
         }

         return true;
      }
   }

   static CrowdSizes.Tier get(CrowdData.Emitter var0, CrowdData.Emitter.MobWeight var1) {
      if (var0 != null && var1 != null && var0.objectSizes != null) {
         String var2 = ObjectEntries.key(var1);
         String var3 = var0.objectSizes.get(var2);
         if (var3 == null && var1.entryId != null) {
            var3 = var0.objectSizes.get(var1.id + "|" + (var1.nbt == null ? "" : var1.nbt));
         }

         return parse(var3);
      } else {
         return CrowdSizes.Tier.MEDIUM;
      }
   }

   static void set(CrowdData.Emitter var0, CrowdData.Emitter.MobWeight var1, CrowdSizes.Tier var2) {
      if (var0 != null && var1 != null) {
         String var3 = ObjectEntries.key(var1);
         if (var2 != null && var2 != CrowdSizes.Tier.MEDIUM) {
            if (var0.objectSizes == null) {
               var0.objectSizes = new HashMap<>();
            }

            var0.objectSizes.put(var3, var2.id);
         } else {
            if (var0.objectSizes != null) {
               var0.objectSizes.remove(var3);
               if (var0.objectSizes.isEmpty()) {
                  var0.objectSizes = null;
               }
            }
         }
      }
   }

   static void prune(CrowdData.Emitter var0) {
      if (var0 != null && var0.objectSizes != null) {
         HashSet var1 = new HashSet();
         if (var0.mobs != null) {
            for (CrowdData.Emitter.MobWeight var2 : var0.mobs) {
               if (var2 != null) {
                  var1.add(ObjectEntries.key(var2));
               }
            }
         }

         var1.add("bustling:steve|");
         var1.add("bustling:alex|");
         var0.objectSizes.keySet().retainAll(var1);
         if (var0.objectSizes.isEmpty()) {
            var0.objectSizes = null;
         }
      }
   }

   static CrowdData.Emitter.MobWeight pickedModel(CrowdData.Emitter var0, int var1) {
      if (var0 != null && !AppearanceModes.isWhite(var0)) {
         CrowdData.Emitter.MobWeight var2 = CrowdRoster.pick(var0, var1);
         if (var2 != null) {
            return var2;
         } else {
            List var3 = AppearanceModes.rows(var0);
            if (var3.isEmpty()) {
               return null;
            } else {
               return var3.size() == 2
                     && AppearanceModes.isDefault((CrowdData.Emitter.MobWeight)var3.get(0))
                     && AppearanceModes.isDefault((CrowdData.Emitter.MobWeight)var3.get(1))
                  ? (CrowdData.Emitter.MobWeight)var3.get((var1 & 1) == 0 ? 0 : 1)
                  : (CrowdData.Emitter.MobWeight)Compat1201.first(var3);
            }
         }
      } else {
         return null;
      }
   }

   static CrowdSizes.Tier tierFor(CrowdData.Emitter var0, int var1) {
      return var0 != null && var0.objectSizes != null && !AppearanceModes.isWhite(var0) ? get(var0, pickedModel(var0, var1)) : CrowdSizes.Tier.MEDIUM;
   }

   static boolean isSmall(CrowdData.Emitter var0, int var1) {
      return tierFor(var0, var1) == CrowdSizes.Tier.SMALL;
   }

   static boolean isLarge(CrowdData.Emitter var0, int var1) {
      return tierFor(var0, var1) == CrowdSizes.Tier.LARGE;
   }

   static double paceMultiplier(CrowdData.Emitter var0, int var1) {
      return tierFor(var0, var1) == CrowdSizes.Tier.LARGE ? 0.72 : 1.0;
   }

   static double gaitMultiplier(CrowdData.Emitter var0, int var1) {
      return switch (tierFor(var0, var1)) {
         case MEDIUM -> 1.0;
         case LARGE -> 0.68;
         case SMALL -> 1.24;
      };
   }

   static float scaleFactor(CrowdData.Emitter var0, int var1) {
      return tierFor(var0, var1).scaleFactor();
   }

   public static float renderedSize(CrowdSampler.Ghost var0, CrowdData.Emitter var1) {
      if (var0 == null) {
         return 1.875F;
      } else {
         CrowdSizes.Tier var2 = tierFor(var1, var0.idx());
         return var2 == CrowdSizes.Tier.MEDIUM ? var0.size() : var0.size() * var2.scaleFactor();
      }
   }

   static enum Tier {
      MEDIUM("medium", 1.875F, "edit.size.medium", 51, 10532030),
      LARGE("large", 2.5F, "edit.size.large", 52, 15908212),
      SMALL("small", 1.5F, "edit.size.small", 50, 8250312);

      final String id;
      final float renderedHeight;
      final String key;
      final int icon;
      final int tint;

      private Tier(String var3, float var4, String var5, int var6, int var7) {
         this.id = var3;
         this.renderedHeight = var4;
         this.key = var5;
         this.icon = var6;
         this.tint = var7;
      }

      CrowdSizes.Tier next() {
         CrowdSizes.Tier[] var1 = values();
         return var1[(this.ordinal() + 1) % var1.length];
      }

      float scaleFactor() {
         return this.renderedHeight / 1.875F;
      }
   }
}
