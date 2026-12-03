package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

public final class AppearanceModes {
   private static final List<CrowdData.Emitter.MobWeight> DEFAULTS = List.of(
      new CrowdData.Emitter.MobWeight("bustling:steve", 0.5, "", "Steve"), new CrowdData.Emitter.MobWeight("bustling:alex", 0.5, "", "Alex")
   );

   private AppearanceModes() {
   }

   public static boolean isWhite(CrowdData.Emitter var0) {
      return var0 == null || !"entity".equalsIgnoreCase(var0.appearance) && !"skin".equalsIgnoreCase(var0.appearance);
   }

   public static boolean entityAppearance(String var0, String var1) {
      return "entity".equalsIgnoreCase(var1) || "skin".equalsIgnoreCase(var1);
   }

   public static boolean isDefault(CrowdData.Emitter.MobWeight var0) {
      return var0 != null && ("bustling:steve".equals(var0.id) || "bustling:alex".equals(var0.id));
   }

   public static void reset(CrowdData.Emitter var0) {
      if (var0 != null) {
         var0.appearance = "white";
         if (var0.mobs != null) {
            var0.mobs.clear();
         }

         if (var0.skins != null) {
            var0.skins.clear();
         }

         var0.groundBlocks = null;
         var0.groundMode = 0;
         EditTool.selectMode = false;
         EditTool.groundMode = false;
         EditTool.pickTargetId = null;
         MobMotion.dropGroup(var0.id);
         CrowdData.save();
      }
   }

   public static void set(CrowdData.Emitter var0, String var1) {
      if (var0 != null) {
         String var2 = "white".equalsIgnoreCase(var1) ? "white" : "entity";
         if (!var2.equals(var0.appearance)) {
            var0.appearance = var2;
            if (isWhite(var0)) {
               EditTool.selectMode = false;
               EditTool.pickTargetId = null;
            }

            MobMotion.dropGroup(var0.id);
            CrowdData.save();
         }
      }
   }

   public static List<CrowdData.Emitter.MobWeight> rows(CrowdData.Emitter var0) {
      if (var0 == null) {
         return List.of();
      } else {
         ArrayList var1 = new ArrayList();
         if (var0.mobs != null) {
            for (CrowdData.Emitter.MobWeight var2 : var0.mobs) {
               if (var2 != null && !isDefault(var2)) {
                  var1.add(var2);
               }
            }
         }

         return (List<CrowdData.Emitter.MobWeight>)(var1.isEmpty() && !isWhite(var0) ? DEFAULTS : var1);
      }
   }

   public static Entity preview(CrowdData.Emitter.MobWeight var0) {
      return var0 != null && !isDefault(var0) && Minecraft.getInstance().level != null
         ? MobMotion.instance("ui-preview", (var0.id + "|" + var0.nbt).hashCode(), var0.id, var0.nbt)
         : null;
   }

   public static CrowdData.Emitter.MobWeight pickMob(CrowdData.Emitter var0, int var1) {
      if (!isWhite(var0) && var0.mobs != null && !var0.mobs.isEmpty()) {
         double var2 = 0.0;

         for (CrowdData.Emitter.MobWeight var4 : var0.mobs) {
            if (var4 != null && !isDefault(var4) && var4.weight > 0.0) {
               var2 += var4.weight;
            }
         }

         if (var2 <= 0.0) {
            return null;
         } else {
            long var11 = var0.id.hashCode() * 31L + var1 - 7046029254386353131L;
            var11 = (var11 ^ var11 >>> 30) * -4658895280553007687L;
            var11 = (var11 ^ var11 >>> 27) * -7723592293110705685L;
            double var6 = ((var11 ^ var11 >>> 31) >>> 11) * 1.110223E-16F * var2;
            CrowdData.Emitter.MobWeight var8 = null;

            for (CrowdData.Emitter.MobWeight var9 : var0.mobs) {
               if (var9 != null && !isDefault(var9) && var9.weight > 0.0) {
                  var8 = var9;
                  var6 -= var9.weight;
                  if (var6 <= 0.0) {
                     return var9;
                  }
               }
            }

            return var8;
         }
      } else {
         return null;
      }
   }

   public static boolean blockPick(Player var0, boolean var1) {
      if (!isWhite(EditTool.selected())) {
         return false;
      } else {
         EditTool.selectMode = false;
         EditTool.pickTargetId = null;
         ToolHud.notify("白模模式：实体编辑已锁定");
         return true;
      }
   }

   public static void addMob(CrowdData.Emitter var0, String var1, String var2, String var3) {
      if (var0 != null && var1 != null && !isWhite(var0)) {
         if (!var1.equals("bustling:steve") && !var1.equals("bustling:alex")) {
            if (var0.mobs == null) {
               var0.mobs = new ArrayList<>();
            } else {
               var0.mobs.removeIf(AppearanceModes::isDefault);
            }

            String var4 = var2 == null ? "" : var2;

            for (CrowdData.Emitter.MobWeight var5 : var0.mobs) {
               if (var5.id.equals(var1) && var4.equals(var5.nbt == null ? "" : var5.nbt)) {
                  return;
               }
            }

            var0.mobs.add(new CrowdData.Emitter.MobWeight(var1, 1.0, var4, var3 == null ? "" : var3));
            double var9 = 1.0 / var0.mobs.size();

            for (CrowdData.Emitter.MobWeight var7 : var0.mobs) {
               var7.weight = var9;
            }

            MobMotion.dropGroup(var0.id);
            CrowdData.save();
         }
      }
   }
}
