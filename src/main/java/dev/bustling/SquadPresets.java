package dev.bustling;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraftforge.fml.loading.FMLPaths;

final class SquadPresets {
   static final int MAX_PRESETS = 64;
   static final int MAX_NAME_LEN = 32;
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   static volatile Path customFile;
   private static List<SquadPresets.Preset> cache;

   private SquadPresets() {
   }

   static Path file() {
      Path var0 = customFile;
      return var0 != null ? var0 : FMLPaths.CONFIGDIR.get().resolve("bustling-squad-presets.json");
   }

   static synchronized void reload() {
      cache = null;
      loadIfNeeded();
   }

   private static void loadIfNeeded() {
      if (cache == null) {
         cache = new ArrayList<>();
         Path var0 = file();
         if (Files.isRegularFile(var0)) {
            try {
               String var1 = Files.readString(var0, StandardCharsets.UTF_8);
               SquadPresets.Store var2 = (SquadPresets.Store)GSON.fromJson(var1, SquadPresets.Store.class);
               if (var2 != null && var2.presets != null) {
                  for (SquadPresets.Preset var4 : var2.presets) {
                     SquadPresets.Preset var5 = sanitize(var4);
                     if (var5 != null && cache.size() < 64) {
                        cache.add(var5);
                     }
                  }
               }
            } catch (RuntimeException | IOException var6) {
               System.getLogger("Bustling").log(Level.WARNING, "Could not load armed squad presets: " + var6.getMessage());
            }
         }
      }
   }

   private static void save() {
      loadIfNeeded();
      SquadPresets.Store var0 = new SquadPresets.Store();
      var0.presets = new ArrayList<>(cache);
      Path var1 = file();

      try {
         if (var1.getParent() != null) {
            Files.createDirectories(var1.getParent());
         }

         Path var2 = var1.resolveSibling(var1.getFileName() + ".tmp");
         Files.writeString(var2, GSON.toJson(var0), StandardCharsets.UTF_8);

         try {
            Files.move(var2, var1, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var4) {
            Files.move(var2, var1, StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var5) {
         System.getLogger("Bustling").log(Level.WARNING, "Could not save armed squad presets: " + var5.getMessage());
      }
   }

   static String cleanName(String var0) {
      if (var0 == null) {
         return "";
      } else {
         StringBuilder var1 = new StringBuilder();

         for (int var2 = 0; var2 < var0.length(); var2++) {
            char var3 = var0.charAt(var2);
            if (!Character.isISOControl(var3)) {
               var1.append(var3);
            }
         }

         String var4 = var1.toString().strip();
         if (var4.length() > 32) {
            var4 = var4.substring(0, 32).strip();
         }

         return var4;
      }
   }

   private static SquadPresets.Preset sanitize(SquadPresets.Preset var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.id != null && !var0.id.isBlank() ? var0.id.trim() : UUID.randomUUID().toString();
         String var2 = cleanName(var0.name);
         if (var2.isEmpty()) {
            var2 = "Squad";
         }

         CrowdTeams.Mode var3 = var0.mode == null ? CrowdTeams.Mode.COLUMN : var0.mode;
         int var4 = Compat1201.clamp(var0.copies <= 0 ? 1L : var0.copies, 1, 32);
         int var5 = Compat1201.clamp(var0.size <= 0 ? 6L : var0.size, 1, 16);
         Double var6 = var0.spacing != null && Double.isFinite(var0.spacing) ? Math.round(Compat1201.clamp(var0.spacing, 0.2, 3.0) * 100.0) / 100.0 : null;
         ArrayList var7 = new ArrayList();
         if (var0.mobs != null) {
            for (SquadPresets.MobSpec var9 : var0.mobs) {
               if (var9 != null && var9.id != null && !var9.id.isBlank() && var9.id.length() <= 240) {
                  double var10 = Double.isFinite(var9.weight) && var9.weight > 0.0 ? var9.weight : 1.0;
                  String var12 = var9.nbt == null ? "" : var9.nbt;
                  String var13 = var9.name == null ? "" : var9.name;
                  Double var14 = var9.share != null && Double.isFinite(var9.share) && var9.share >= 0.0 && var9.share <= 1.0 ? var9.share : null;
                  CrowdLoadouts.Profile var15 = var9.equipment != null && CrowdLoadouts.valid(var9.equipment) ? var9.equipment : null;
                  var7.add(new SquadPresets.MobSpec(var9.id, var10, var12, var13, var14, var9.role, var15));
               }
            }
         }

         if (var7.isEmpty()) {
            var7.add(new SquadPresets.MobSpec("bustling:steve", 1.0, "", "Guard", 1.0));
         }

         CrowdLoadouts.Profile var16 = var0.equipment != null && CrowdLoadouts.valid(var0.equipment) ? var0.equipment : null;
         CrowdTeams.Mount var17 = var0.mount != null && var0.mount.valid() ? var0.mount : null;
         return new SquadPresets.Preset(var1, var2, var3, var4, var5, var6, List.copyOf(var7), var16, var17);
      }
   }

   static synchronized List<SquadPresets.Preset> list() {
      loadIfNeeded();
      return List.copyOf(cache);
   }

   static synchronized SquadPresets.Preset findById(String var0) {
      if (var0 == null) {
         return null;
      } else {
         loadIfNeeded();

         for (SquadPresets.Preset var2 : cache) {
            if (var0.equals(var2.id)) {
               return var2;
            }
         }

         return null;
      }
   }

   static synchronized SquadPresets.Preset capture(String var0, CrowdData.Emitter var1, CrowdTeams.Team var2) {
      if (var1 != null && var2 != null) {
         loadIfNeeded();
         String var3 = cleanName(var0);
         if (var3.isEmpty()) {
            if (var2.byObject() && var2.id() != null && !var2.id().isBlank()) {
               var3 = cleanName(var2.id());
            }

            if (var3.isEmpty()) {
               var3 = "Squad #" + (cache.size() + 1);
            }
         }

         ArrayList var4 = new ArrayList();
         if (var2.byObject()) {
            HashMap var5 = new HashMap();

            for (CrowdData.Emitter.MobWeight var7 : CrowdRoster.mobRows(var1)) {
               if (var7 != null) {
                  var5.put(CrowdTeams.ObjectKey.of(var7), var7);
               }
            }

            if (var1.mobs != null) {
               for (CrowdData.Emitter.MobWeight var17 : var1.mobs) {
                  if (var17 != null) {
                     var5.putIfAbsent(CrowdTeams.ObjectKey.of(var17), var17);
                  }
               }
            }

            List var15 = var2.objects();

            for (int var18 = 0; var18 < var15.size(); var18++) {
               CrowdTeams.ObjectKey var8 = (CrowdTeams.ObjectKey)var15.get(var18);
               CrowdData.Emitter.MobWeight var9 = (CrowdData.Emitter.MobWeight)var5.get(var8);
               Double var10 = var2.shares() != null && var18 < var2.shares().size() ? var2.shares().get(var18) : null;
               CrowdTeams.CombatRole var11 = var2.role(var18);
               CrowdLoadouts.Profile var12 = var2.effectiveUnitEquipment(var18);
               if (var9 != null) {
                  var4.add(
                     new SquadPresets.MobSpec(
                        var9.id,
                        var9.weight > 0.0 ? var9.weight : 1.0,
                        var9.nbt == null ? "" : var9.nbt,
                        var9.name == null ? "" : var9.name,
                        var10,
                        var11,
                        var12
                     )
                  );
               } else {
                  var4.add(new SquadPresets.MobSpec(var8.id(), 1.0, "", "", var10, var11, var12));
               }
            }
         }

         if (var4.isEmpty()) {
            var4.add(new SquadPresets.MobSpec("bustling:steve", 1.0, "", "Guard", 1.0));
         }

         int var13 = var2.byObject() ? var2.copiesCount() : 1;
         int var16 = var2.byObject() ? var2.sizePerCopy() : Compat1201.clamp((long)var2.members(), 1, 16);
         CrowdTeams.Mode var19 = var2.mode() == null ? CrowdTeams.Mode.COLUMN : var2.mode();
         int var20 = -1;
         String var21 = null;

         for (int var22 = 0; var22 < cache.size(); var22++) {
            if (cache.get(var22).name.equalsIgnoreCase(var3)) {
               var20 = var22;
               var21 = cache.get(var22).id;
               break;
            }
         }

         if (var20 < 0 && cache.size() >= 64) {
            return null;
         } else {
            SquadPresets.Preset var23 = sanitize(
               new SquadPresets.Preset(
                  var21 != null ? var21 : UUID.randomUUID().toString(), var3, var19, var13, var16, var2.spacing(), var4, var2.equipment(), var2.mount()
               )
            );
            if (var23 == null) {
               return null;
            } else {
               if (var20 >= 0) {
                  cache.set(var20, var23);
               } else {
                  cache.add(var23);
               }

               save();
               return var23;
            }
         }
      } else {
         return null;
      }
   }

   static synchronized SquadPresets.Preset saveEdited(SquadPresets.Preset var0) {
      if (var0 == null) {
         return null;
      } else {
         loadIfNeeded();
         SquadPresets.Preset var1 = sanitize(var0);
         if (var1 == null) {
            return null;
         } else {
            for (int var2 = 0; var2 < cache.size(); var2++) {
               if (var1.id.equals(cache.get(var2).id)) {
                  cache.set(var2, var1);
                  save();
                  return var1;
               }
            }

            if (cache.size() >= 64) {
               return null;
            } else {
               cache.add(var1);
               save();
               return var1;
            }
         }
      }
   }

   static synchronized SquadPresets.Preset createBlank(String var0) {
      loadIfNeeded();
      if (cache.size() >= 64) {
         return null;
      } else {
         String var1 = cleanName(var0);
         if (var1.isEmpty()) {
            var1 = "预设 " + (cache.size() + 1);
         }

         SquadPresets.Preset var2 = sanitize(
            new SquadPresets.Preset(
               UUID.randomUUID().toString(),
               var1,
               CrowdTeams.Mode.COLUMN,
               1,
               4,
               null,
               List.of(new SquadPresets.MobSpec("bustling:steve", 1.0, "", "Steve", 1.0, CrowdTeams.CombatRole.MELEE, null)),
               null,
               null
            )
         );
         if (var2 == null) {
            return null;
         } else {
            cache.add(var2);
            save();
            return var2;
         }
      }
   }

   static synchronized boolean delete(String var0) {
      if (var0 == null) {
         return false;
      } else {
         loadIfNeeded();
         boolean var1 = cache.removeIf(var1x -> var0.equals(var1x.id));
         if (var1) {
            save();
         }

         return var1;
      }
   }

   private static boolean collidesDefaultLabel(String var0, Set<Integer> var1, int var2) {
      String var3 = var0.replace(" ", "");
      if (!var3.equals("组" + var2) && !var3.equalsIgnoreCase("group" + var2)) {
         for (int var5 : var1) {
            if (var3.equals("组" + var5) || var3.equalsIgnoreCase("group" + var5)) {
               return true;
            }
         }

         return false;
      } else {
         return true;
      }
   }

   static boolean applyTo(SquadPresets.Preset var0, CrowdData.Emitter var1) {
      if (var0 == null || var1 == null) {
         return false;
      } else if (!DiffuserData.isDiffuser(var1) && !InfoPoints.isPoint(var1) && !NodeGeometry.inverted(var1) && !NodeGeometry.openBoundary(var1)) {
         ArrayList var2 = new ArrayList<>(CrowdTeams.of(var1));
         if (var2.size() >= 16) {
            return false;
         } else {
            boolean var3 = JurisdictionZones.isJurisdiction(var1);
            ArrayList var4 = var1.mobs == null ? new ArrayList() : new ArrayList<>(var1.mobs);
            ArrayList var5 = new ArrayList(var0.mobs.size());
            ArrayList var6 = new ArrayList(var0.mobs.size());
            ArrayList var7 = new ArrayList(var0.mobs.size());
            ArrayList var8 = new ArrayList(var0.mobs.size());
            boolean var9 = true;
            boolean var10 = false;
            boolean var11 = false;

            for (SquadPresets.MobSpec var13 : var0.mobs) {
               CrowdData.Emitter.MobWeight var14 = new CrowdData.Emitter.MobWeight(
                  var13.id, var13.weight > 0.0 ? var13.weight : 1.0, var13.nbt == null ? "" : var13.nbt, var13.name == null ? "" : var13.name
               );
               var14.entryId = UUID.randomUUID().toString();
               var4.add(var14);
               var5.add(CrowdTeams.ObjectKey.of(var14));
               if (var13.share != null && Double.isFinite(var13.share) && var13.share >= 0.0 && var13.share <= 1.0) {
                  var6.add(var13.share);
               } else {
                  var9 = false;
               }

               if (var13.role != null) {
                  var10 = true;
               }

               var7.add(var13.role);
               CrowdLoadouts.Profile var15 = var13.equipment != null ? var13.equipment : var0.equipment;
               if (var15 != null) {
                  var11 = true;
               }

               var8.add(var15);
            }

            if (var5.isEmpty()) {
               return false;
            } else {
               HashSet var24 = new HashSet();
               HashSet var25 = new HashSet();

               for (CrowdTeams.Team var28 : (List<CrowdTeams.Team>)var2) {
                  if (var28.byObject()) {
                     var24.add(CrowdTeams.numberOf(var2, var28));
                     if (var28.id() != null) {
                        var25.add(var28.id().toLowerCase(Locale.ROOT));
                     }
                  }
               }

               int var27 = 1;

               while (var24.contains(var27)) {
                  var27++;
               }

               String var29 = cleanName(var0.name);
               String var16 = null;
               if (!var29.isEmpty() && !collidesDefaultLabel(var29, var24, var27)) {
                  if (!var25.contains(var29.toLowerCase(Locale.ROOT))) {
                     var16 = var29;
                  } else {
                     for (int var17 = 2; var17 <= 99; var17++) {
                        String var18 = " " + var17;
                        String var19 = var29.length() + var18.length() > 32 ? var29.substring(0, 32 - var18.length()).strip() : var29;
                        String var20 = var19 + var18;
                        if (!var25.contains(var20.toLowerCase(Locale.ROOT)) && !collidesDefaultLabel(var20, var24, var27)) {
                           var16 = var20;
                           break;
                        }
                     }
                  }
               }

               CrowdTeams.Mode var30 = var0.mode == null ? CrowdTeams.Mode.COLUMN : var0.mode;
               if (var3 && var30 == CrowdTeams.Mode.WANDER) {
                  var30 = CrowdTeams.Mode.COLUMN;
               }

               int var31 = Compat1201.clamp(var0.copies <= 0 ? 1L : var0.copies, 1, 32);
               int var32 = Compat1201.clamp(var0.size <= 0 ? 6L : var0.size, 1, 16);
               List var33 = var9 && var6.size() == var5.size() ? List.copyOf(var6) : null;
               List var21 = var10 ? Collections.unmodifiableList(var7) : null;
               List var22 = var11 ? Collections.unmodifiableList(var8) : null;
               CrowdTeams.Team var23 = new CrowdTeams.Team(
                  var30, 0, List.copyOf(var5), var27, var16, var31, var32, var33, var11 ? null : var0.equipment, var0.mount, var0.spacing, var21, var22
               );
               var2.add(var23);
               if (!CrowdTeams.valid(var2)) {
                  return false;
               } else {
                  var1.mobs = var4;
                  if (CrowdRoster.isWhiteAppearance(var1)) {
                     var1.appearance = "entity";
                  }

                  var1.teams = List.copyOf(var2);
                  return true;
               }
            }
         }
      } else {
         return false;
      }
   }

   record MobSpec(String id, double weight, String nbt, String name, Double share, CrowdTeams.CombatRole role, CrowdLoadouts.Profile equipment) {
      MobSpec(String var1, double var2, String var4, String var5, Double var6, CrowdTeams.CombatRole var7) {
         this(var1, var2, var4, var5, var6, var7, null);
      }

      MobSpec(String var1, double var2, String var4, String var5, Double var6) {
         this(var1, var2, var4, var5, var6, null, null);
      }
   }

   record Preset(
      String id,
      String name,
      CrowdTeams.Mode mode,
      int copies,
      int size,
      Double spacing,
      List<SquadPresets.MobSpec> mobs,
      CrowdLoadouts.Profile equipment,
      CrowdTeams.Mount mount
   ) {
      int totalMembers() {
         return Math.max(1, this.copies) * Math.max(1, this.size);
      }

      boolean armed() {
         if (JurisdictionZones.hasEquipment(this.equipment)) {
            return true;
         } else {
            if (this.mobs != null) {
               for (SquadPresets.MobSpec var2 : this.mobs) {
                  if (var2 != null && JurisdictionZones.hasEquipment(var2.equipment)) {
                     return true;
                  }
               }
            }

            return false;
         }
      }
   }

   private static final class Store {
      int version = 1;
      List<SquadPresets.Preset> presets = new ArrayList<>();
   }
}
