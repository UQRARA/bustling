package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class EditTool {
   private static CrowdData.Emitter selected = null;
   public static boolean selectMode = false;
   public static boolean groundMode = false;
   public static String pickTargetId;

   private EditTool() {
   }

   public static CrowdData.Emitter selected() {
      return selected;
   }

   public static void rebindAfterSync() {
      if (selected != null) {
         String var0 = selected.id;

         for (CrowdData.Emitter var2 : CrowdData.EMITTERS) {
            if (var2.id.equals(var0)) {
               selected = var2;
               return;
            }
         }

         selected = null;
      }
   }

   public static void clear() {
      selected = null;
   }

   public static void selectAt(Vec3 var0) {
      CrowdData.Emitter var1 = ToolAim.editShapeAt(var0);
      Minecraft var2 = Minecraft.getInstance();
      if (var1 != null) {
         selected = var1;
         ToolUi.flash();
         ToolConfig.density = var1.density;
         ToolConfig.width = var1.width;
         ToolConfig.speed = var1.speed;
         ToolConfig.spacing = var1.spacing;
         ToolConfig.ground = var1.ground;
         ToolConfig.avoid = var1.avoid;
         ClientCrowdStore.selectSettings(var1);
         ToolConfig.save();
      }
   }

   public static void pickAtCrosshair(Player var0, boolean var1) {
      if (!AppearanceModes.blockPick(var0, var1)) {
         ToolParticles.scan();
         Minecraft var2 = Minecraft.getInstance();
         if (var2.level != null && var0 != null) {
            Vec3 var3 = var0.getEyePosition();
            Vec3 var4 = var3.add(var0.getViewVector(1.0F).scale(70.0));
            Entity var5 = null;
            double var6 = Double.MAX_VALUE;

            for (Entity var9 : var2.level.getEntities(var0, var0.getBoundingBox().inflate(70.0))) {
               Optional var10 = var9.getBoundingBox().inflate(0.3).clip(var3, var4);
               if (var10.isPresent()) {
                  double var11 = var3.distanceToSqr((Vec3)var10.get());
                  if (var11 < var6) {
                     var6 = var11;
                     var5 = var9;
                  }
               }
            }

            CrowdData.Emitter var18 = selected();
            if (var5 != null && var18 != null) {
               String var19 = MobLibrary.idOf(var5.getType());
               MobLibrary.captureTemplate(var5);
               String var20 = "";

               try {
                  CompoundTag var21 = new CompoundTag();
                  var5.saveWithoutId(var21);
                  new CompoundTag();
                  CompoundTag var12 = MobMotion.capture(var5, var21);

                  for (String var16 : new String[]{
                     "Color",
                     "Size",
                     "Variant",
                     "Type",
                     "IsBaby",
                     "CollarColor",
                     "ChestedHorse",
                     "Chested",
                     "Snowman",
                     "Pumpkin",
                     "HandItems",
                     "ArmorItems",
                     "CustomName"
                  }) {
                     if (var21.contains(var16)) {
                        var12.put(var16, var21.get(var16).copy());
                     }
                  }

                  var20 = var12.toString();
               } catch (Exception var17) {
               }

               if (var1) {
                  removeMob(var18, var19);
               } else {
                  addMob(var18, var19, var20, MobLibrary.variantName(var5));
               }
            }
         }
      }
   }

   public static double mobShareOf(CrowdData.Emitter var0, String var1) {
      if (var0 != null && var0.mobs != null) {
         double var2 = 0.0;
         double var4 = 0.0;

         for (CrowdData.Emitter.MobWeight var7 : var0.mobs) {
            var2 += var7.weight;
            if (var7.id.equals(var1)) {
               var4 = var7.weight;
            }
         }

         return var2 <= 1.0E-6 ? 0.0 : var4 / var2;
      } else {
         return 0.0;
      }
   }

   public static void setMobShare(CrowdData.Emitter var0, String var1, double var2) {
      if (var0 != null && var0.mobs != null && !var0.mobs.isEmpty()) {
         var2 = Math.max(0.0, Math.min(1.0, var2));
         double var4 = 0.0;

         for (CrowdData.Emitter.MobWeight var7 : var0.mobs) {
            if (!var7.id.equals(var1)) {
               var4 += var7.weight;
            }
         }

         int var10 = var0.mobs.size();

         for (CrowdData.Emitter.MobWeight var8 : var0.mobs) {
            if (var8.id.equals(var1)) {
               var8.weight = var2;
            } else if (var4 <= 1.0E-6) {
               var8.weight = var10 > 1 ? (1.0 - var2) / (var10 - 1) : 0.0;
            } else {
               var8.weight = var8.weight / var4 * (1.0 - var2);
            }
         }

         CrowdData.save();
      }
   }

   public static void setMobWeightByKey(CrowdData.Emitter var0, String var1, double var2) {
      if (var0 != null && var0.mobs != null && !var0.mobs.isEmpty()) {
         var2 = Math.max(0.0, Math.min(1.0, var2));
         double var4 = 0.0;
         int var6 = var0.mobs.size();

         for (CrowdData.Emitter.MobWeight var8 : var0.mobs) {
            String var9 = var8.id + "|" + (var8.nbt == null ? "" : var8.nbt);
            if (!var9.equals(var1)) {
               var4 += var8.weight;
            }
         }

         for (CrowdData.Emitter.MobWeight var12 : var0.mobs) {
            String var13 = var12.id + "|" + (var12.nbt == null ? "" : var12.nbt);
            if (var13.equals(var1)) {
               var12.weight = var2;
            } else if (var4 <= 1.0E-6) {
               var12.weight = var6 > 1 ? (1.0 - var2) / (var6 - 1) : 0.0;
            } else {
               var12.weight = var12.weight / var4 * (1.0 - var2);
            }
         }

         CrowdData.save();
      }
   }

   public static void addMob(CrowdData.Emitter var0, String var1) {
      addMob(var0, var1, "", "");
   }

   public static void addMob(CrowdData.Emitter var0, String var1, String var2, String var3) {
      AppearanceModes.addMob(var0, var1, var2, var3);
   }

   public static void removeMob(CrowdData.Emitter var0, String var1) {
      if (var0 != null && var0.mobs != null) {
         var0.mobs.removeIf(var1x -> var1x.id.equals(var1));
         int var2 = var0.mobs.size();
         if (var2 > 0) {
            for (CrowdData.Emitter.MobWeight var4 : var0.mobs) {
               var4.weight = 1.0 / var2;
            }
         }

         CrowdTeams.removeObjectType(var0, var1);
         CrowdData.save();
      }
   }

   public static double shareOf(CrowdData.Emitter var0, String var1) {
      if (var0 == null) {
         return 0.0;
      } else {
         double var2 = 0.0;
         double var4 = 0.0;

         for (SkinLibrary.Skin var7 : SkinLibrary.all()) {
            double var8 = weightOf(var0, var7.name());
            var2 += var8;
            if (var7.name().equals(var1)) {
               var4 = var8;
            }
         }

         return var2 <= 1.0E-6 ? 0.0 : var4 / var2;
      }
   }

   public static void setShare(CrowdData.Emitter var0, String var1, double var2) {
      if (var0 != null) {
         var2 = Math.max(0.0, Math.min(1.0, var2));
         List<SkinLibrary.Skin> var4 = SkinLibrary.all();
         double var5 = 0.0;

         for (SkinLibrary.Skin var8 : var4) {
            if (!var8.name().equals(var1)) {
               var5 += weightOf(var0, var8.name());
            }
         }

         if (var4.size() <= 1) {
            setWeight(var0, var1, 1.0);
         } else {
            if (var5 <= 1.0E-6) {
               double var12 = (1.0 - var2) / (var4.size() - 1);

               for (SkinLibrary.Skin var10 : var4) {
                  setWeight(var0, var10.name(), var10.name().equals(var1) ? var2 : var12);
               }
            } else {
               for (SkinLibrary.Skin var14 : var4) {
                  double var15 = var14.name().equals(var1) ? var2 : weightOf(var0, var14.name()) / var5 * (1.0 - var2);
                  setWeight(var0, var14.name(), var15);
               }
            }

            CrowdData.save();
         }
      }
   }

   public static void applyToSelected() {
      if (selected != null) {
         applyTo(selected);
         CrowdData.save();
      } else {
         for (CrowdData.Emitter var1 : CrowdData.EMITTERS) {
            applyTo(var1);
         }

         CrowdData.save();
      }
   }

   private static void applyTo(CrowdData.Emitter var0) {
      var0.density = ToolConfig.density;
      var0.width = ToolConfig.width;
      var0.applyDensity();
      var0.speed = ToolConfig.speed;
      var0.spacing = ToolConfig.spacing;
      var0.ground = ToolConfig.ground;
      var0.groundMin = ToolConfig.groundMin;
      var0.groundMax = ToolConfig.groundMax;
      var0.avoid = ToolConfig.avoid;
      var0.pushEnabled = ToolConfig.pushEnabled;
      var0.pushRadius = ToolConfig.pushRadius;
      var0.slowLevel = ToolConfig.slowLevel;
   }

   public static String pickGroundBlock(Player var0) {
      ToolParticles.scan();
      Minecraft var1 = Minecraft.getInstance();
      if (var1.level != null && var0 != null) {
         if (var1.hitResult instanceof BlockHitResult var3) {
            BlockPos var4 = var3.getBlockPos();
            BlockState var5 = var1.level.getBlockState(var4);
            return var5.isAir() ? null : BuiltInRegistries.BLOCK.getKey(var5.getBlock()).toString();
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   public static void addGroundBlock(CrowdData.Emitter var0, String var1) {
      if (var0 != null && var1 != null) {
         if (var0.groundBlocks == null) {
            var0.groundBlocks = new ArrayList<>();
         }

         if (!var0.groundBlocks.contains(var1)) {
            var0.groundBlocks.add(var1);
         }

         CrowdData.save();
      }
   }

   public static void removeGroundBlock(CrowdData.Emitter var0, String var1) {
      if (var0 != null && var0.groundBlocks != null && var1 != null) {
         var0.groundBlocks.remove(var1);
         if (var0.groundBlocks.isEmpty()) {
            var0.groundBlocks = null;
         }

         CrowdData.save();
      }
   }

   public static void clearGroundBlocks(CrowdData.Emitter var0) {
      if (var0 != null) {
         var0.groundBlocks = null;
         CrowdData.save();
      }
   }

   public static double weightOf(CrowdData.Emitter var0, String var1) {
      if (var0 == null) {
         return 0.0;
      } else {
         if (var0.skins != null) {
            for (CrowdData.Emitter.SkinWeight var3 : var0.skins) {
               if (var3.id.equals(var1)) {
                  return var3.weight;
               }
            }
         }

         return !"steve".equals(var1) && !"alex".equals(var1) ? 0.0 : 1.0;
      }
   }

   public static void setWeight(CrowdData.Emitter var0, String var1, double var2) {
      if (var0 != null) {
         if (var0.skins == null) {
            var0.skins = new ArrayList<>();
         }

         if (var0.skins.isEmpty()) {
            var0.skins.add(new CrowdData.Emitter.SkinWeight("steve", 1.0));
            var0.skins.add(new CrowdData.Emitter.SkinWeight("alex", 1.0));
         }

         for (CrowdData.Emitter.SkinWeight var5 : var0.skins) {
            if (var5.id.equals(var1)) {
               var5.weight = var2;
               CrowdData.save();
               return;
            }
         }

         var0.skins.add(new CrowdData.Emitter.SkinWeight(var1, var2));
         CrowdData.save();
      }
   }

   public static void selectDiffuser(CrowdData.Emitter var0) {
      selected = var0;
   }
}
