package dev.bustling;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class CrowdTeams {
   static final int MAX_GROUPS = 16;
   static final int MAX_MEMBERS = 16;
   static final int MAX_COPIES = 32;
   static final int DEFAULT_TEAM_SIZE = 6;
   static final int WEDGE_SIZE = 5;
   static final int MAX_ID_LENGTH = 32;
   static final double MIN_SPACING = 0.2;
   static final double MAX_SPACING = 3.0;
   private static final int MAX_OBJECTS = 512;
   static final CrowdTeams.ObjectKey STEVE = new CrowdTeams.ObjectKey("bustling:steve", "");
   static final CrowdTeams.ObjectKey ALEX = new CrowdTeams.ObjectKey("bustling:alex", "");
   private static final CrowdTeams.Pattern[][] PATTERNS = patterns();

   private CrowdTeams() {
   }

   static List<CrowdTeams.Team> of(CrowdData.Emitter var0) {
      return var0.teams == null ? List.of() : var0.teams;
   }

   static boolean valid(CrowdData.Emitter var0) {
      return valid(of(var0));
   }

   static boolean valid(List<CrowdTeams.Team> var0) {
      if (var0.size() > 16) {
         return false;
      } else {
         HashSet var1 = new HashSet();
         HashSet var2 = new HashSet();
         HashSet var3 = new HashSet();

         for (CrowdTeams.Team var5 : var0) {
            if (var5 != null && var5.mode != null && CrowdLoadouts.valid(var5.equipment) && (var5.mount == null || var5.mount.valid())) {
               if (!var5.byObject()) {
                  if (var5.members >= 1
                     && var5.members <= 16
                     && var5.number == 0
                     && var5.id == null
                     && var5.copies == null
                     && var5.size == null
                     && var5.shares == null
                     && var5.equipment == null
                     && var5.mount == null
                     && var5.spacing == null
                     && var5.roles == null
                     && var5.unitEquipment == null) {
                     continue;
                  }

                  return false;
               }

               if (var5.number >= 0 && var5.number <= 9999 && (var5.number <= 0 || var2.add(var5.number))) {
                  if (var5.id == null
                     || !var5.id.isBlank()
                        && var5.id.equals(var5.id.strip())
                        && var5.id.length() <= 32
                        && !var5.id.chars().anyMatch(Character::isISOControl)
                        && var3.add(var5.id.toLowerCase(Locale.ROOT))) {
                     if (var5.members == 0 && !var5.objects.isEmpty() && var5.objects.size() <= 512) {
                        if (var5.copiesCount() >= 1
                           && var5.copiesCount() <= 32
                           && (var5.size == null || var5.size >= 1 && var5.size <= 16)
                           && (var5.spacing == null || Double.isFinite(var5.spacing) && !(var5.spacing < 0.2) && !(var5.spacing > 3.0))
                           && (
                              var5.shares == null
                                 || var5.shares.size() == var5.objects.size()
                                    && !var5.shares.stream().anyMatch(var0x -> var0x == null || !Double.isFinite(var0x) || var0x < 0.0 || var0x > 1.0)
                           )
                           && (var5.roles == null || var5.roles.size() == var5.objects.size())
                           && (
                              var5.unitEquipment == null
                                 || var5.unitEquipment.size() == var5.objects.size()
                                    && !var5.unitEquipment.stream().anyMatch(var0x -> !CrowdLoadouts.valid(var0x))
                           )) {
                           for (CrowdTeams.ObjectKey var7 : var5.objects) {
                              if (var7 == null || !var7.valid() || !var1.add(var7) || var1.size() > 512) {
                                 return false;
                              }
                           }
                           continue;
                        }

                        return false;
                     }

                     return false;
                  }

                  return false;
               }

               return false;
            }

            return false;
         }

         for (CrowdTeams.Team var9 : var0) {
            if (var9.byObject() && var9.id != null) {
               for (CrowdTeams.Team var11 : var0) {
                  if (var11.byObject() && var11 != var9 && var11.id == null && defaultLabel(var9.id, numberOf(var0, var11))) {
                     return false;
                  }
               }
            }
         }

         return true;
      }
   }

   static int numberOf(List<CrowdTeams.Team> var0, CrowdTeams.Team var1) {
      if (var1.number > 0) {
         return var1.number;
      } else {
         int var2 = 0;

         for (CrowdTeams.Team var4 : var0) {
            if (var4.byObject() && var4.number == 0) {
               while (hasNumber(var0, ++var2)) {
               }

               if (var4 == var1 || var4.equals(var1)) {
                  return var2;
               }
            }
         }

         return 1;
      }
   }

   private static boolean hasNumber(List<CrowdTeams.Team> var0, int var1) {
      for (CrowdTeams.Team var3 : var0) {
         if (var3.number == var1) {
            return true;
         }
      }

      return false;
   }

   private static boolean defaultLabel(String var0, int var1) {
      String var2 = var0.replace(" ", "");
      return var2.equals("组" + var1) || var2.equalsIgnoreCase("group" + var1);
   }

   static List<CrowdTeams.Team> detach(List<CrowdTeams.Team> var0, Set<CrowdTeams.ObjectKey> var1) {
      ArrayList var2 = new ArrayList(var0.size());

      for (CrowdTeams.Team var4 : var0) {
         if (var4.byObject() && !var4.objects.stream().noneMatch(var1::contains)) {
            List var5 = var4.objects.stream().filter(var1x -> !var1.contains(var1x)).toList();
            if (!var5.isEmpty()) {
               var2.add(var4.withObjects(var5));
            }
         } else {
            var2.add(var4);
         }
      }

      return List.copyOf(var2);
   }

   static List<CrowdTeams.Team> create(List<CrowdTeams.Team> var0, Set<CrowdTeams.ObjectKey> var1) {
      return create(var0, var1, null);
   }

   static List<CrowdTeams.Team> create(List<CrowdTeams.Team> var0, Set<CrowdTeams.ObjectKey> var1, CrowdTeams.Mount var2) {
      if (!var1.isEmpty() && var1.size() <= 512 && !var1.stream().anyMatch(var0x -> !var0x.valid()) && (var2 == null || var2.valid())) {
         ArrayList var3 = new ArrayList<>(detach(var0, var1));
         if (var3.size() >= 16) {
            return var0;
         } else {
            int var4 = 1;

            while (usesNumber(var3, var4)) {
               var4++;
            }

            var3.add(new CrowdTeams.Team(CrowdTeams.Mode.WANDER, 0, List.copyOf(var1), var4, null, null, null, null, null, var2));
            return valid(var3) ? List.copyOf(var3) : var0;
         }
      } else {
         return var0;
      }
   }

   static List<CrowdTeams.Team> addObjects(List<CrowdTeams.Team> var0, CrowdTeams.Team var1, Set<CrowdTeams.ObjectKey> var2) {
      if (var1 != null && var1.byObject() && !var2.isEmpty() && !var2.stream().anyMatch(var0x -> var0x == null || !var0x.valid())) {
         List var3 = detach(var0, var2);
         int var4 = -1;

         for (int var5 = 0; var5 < var3.size(); var5++) {
            CrowdTeams.Team var6 = (CrowdTeams.Team)var3.get(var5);
            if (var6.byObject() && (var1.number > 0 ? var6.number == var1.number : var6.objects.equals(var1.objects))) {
               var4 = var5;
               break;
            }
         }

         if (var4 < 0) {
            for (int var13 = 0; var13 < var3.size(); var13++) {
               CrowdTeams.Team var15 = (CrowdTeams.Team)var3.get(var13);
               if (var15.byObject() && var15.objects.stream().anyMatch(var1.objects::contains)) {
                  var4 = var13;
                  break;
               }
            }
         }

         if (var4 < 0) {
            return var0;
         } else {
            CrowdTeams.Team var14 = (CrowdTeams.Team)var3.get(var4);
            ArrayList var16 = new ArrayList<>(var14.objects);
            ArrayList var7 = new ArrayList();

            for (CrowdTeams.ObjectKey var9 : var2) {
               if (!var16.contains(var9)) {
                  var16.add(var9);
                  var7.add(var9);
               }
            }

            if (!var7.isEmpty() && var16.size() <= 512) {
               ArrayList var17 = null;
               if (var14.shares != null) {
                  var17 = new ArrayList<>(var14.shares);
                  double var18 = 1.0 / var16.size();

                  for (int var11 = 0; var11 < var7.size(); var11++) {
                     var17.add(var18);
                  }
               }

               List var19 = null;
               if (var14.roles != null) {
                  ArrayList var20 = new ArrayList<>(var14.roles);

                  for (int var10 = 0; var10 < var7.size(); var10++) {
                     var20.add(null);
                  }

                  var19 = Collections.unmodifiableList(var20);
               }

               List var21 = null;
               if (var14.unitEquipment != null) {
                  ArrayList var22 = new ArrayList<>(var14.unitEquipment);

                  for (int var23 = 0; var23 < var7.size(); var23++) {
                     var22.add(null);
                  }

                  var21 = Collections.unmodifiableList(var22);
               }

               CrowdTeams.Team var24 = new CrowdTeams.Team(
                  var14.mode,
                  0,
                  List.copyOf(var16),
                  var14.number,
                  var14.id,
                  var14.copies,
                  var14.size,
                  var17 == null ? null : List.copyOf(var17),
                  var14.equipment,
                  var14.mount,
                  var14.spacing,
                  var19,
                  var21
               );
               ArrayList var12 = new ArrayList(var3);
               var12.set(var4, var24);
               return valid(var12) ? List.copyOf(var12) : var0;
            } else {
               return var0;
            }
         }
      } else {
         return var0;
      }
   }

   private static boolean usesNumber(List<CrowdTeams.Team> var0, int var1) {
      for (CrowdTeams.Team var3 : var0) {
         if (var3.byObject() && (numberOf(var0, var3) == var1 || var3.id != null && defaultLabel(var3.id, var1))) {
            return true;
         }
      }

      return false;
   }

   static void removeObjectType(CrowdData.Emitter var0, String var1) {
      List<CrowdTeams.Team> var2 = of(var0);
      if (!var2.isEmpty()) {
         HashSet var3 = new HashSet();

         for (CrowdTeams.Team var5 : var2) {
            if (var5.byObject()) {
               for (CrowdTeams.ObjectKey var7 : var5.objects) {
                  if (var7.id.equals(var1)) {
                     var3.add(var7);
                  }
               }
            }
         }

         if (!var3.isEmpty()) {
            List var8 = detach(var2, var3);
            var0.teams = var8.isEmpty() ? null : var8;
         }
      }
   }

   static CrowdTeams.Pattern pattern(CrowdTeams.Mode var0, int var1) {
      return PATTERNS[var0.ordinal()][var1];
   }

   static List<CrowdTeams.Slot> slots(CrowdTeams.Mode var0, int var1) {
      return pattern(var0, var1).slots;
   }

   static List<CrowdTeams.Slot> leaderSlots(CrowdTeams.Pattern var0) {
      if (var0.slots.isEmpty()) {
         return List.of();
      } else {
         CrowdTeams.Slot var1 = Compat1201.first(var0.slots);
         return var0.slots.stream().map(var1x -> new CrowdTeams.Slot(var1x.across - var1.across, var1x.ahead - var1.ahead)).toList();
      }
   }

   static CrowdTeams.Pattern fittedPattern(CrowdTeams.Mode var0, int var1, double var2) {
      CrowdTeams.Pattern var4 = pattern(var0, var1);
      if (var4.extent.across <= var2) {
         return var4;
      } else {
         int var5 = (int)Math.floor(var2 * 2.0) + 1;
         if (var5 < 2) {
            return pattern(CrowdTeams.Mode.COLUMN, var1);
         } else {
            ArrayList var6 = new ArrayList();
            if (var0 == CrowdTeams.Mode.WEDGE) {
               for (int var7 = 1; var1 > 0; var7++) {
                  int var8 = Math.min(var1, Math.min(var7, var5));
                  var6.add(var8);
                  var1 -= var8;
               }
            } else {
               if (var0 != CrowdTeams.Mode.DIAMOND) {
                  return pattern(CrowdTeams.Mode.COLUMN, var1);
               }

               ArrayList var10 = new ArrayList();

               for (int var12 = 1; var12 < var5 && var1 >= 2 * var12 + 1; var12++) {
                  var10.add(var12);
                  var1 -= 2 * var12;
               }

               var6.addAll(var10);
               int var13 = (var1 + var5 - 1) / var5;

               for (int var9 = 0; var9 < var13; var9++) {
                  var6.add(var1 / var13 + (var9 < var1 % var13 ? 1 : 0));
               }

               for (int var14 = var10.size() - 1; var14 >= 0; var14--) {
                  var6.add((Integer)var10.get(var14));
               }
            }

            List var11 = fromRows(var6);
            return new CrowdTeams.Pattern(var11, extent(var11), reversible(var11));
         }
      }
   }

   private static CrowdTeams.Pattern[][] patterns() {
      CrowdTeams.Mode[] var0 = CrowdTeams.Mode.values();
      CrowdTeams.Pattern[][] var1 = new CrowdTeams.Pattern[var0.length][17];

      for (CrowdTeams.Mode var5 : var0) {
         for (int var6 = 1; var6 <= 16; var6++) {
            List var7 = makeSlots(var5, var6);
            var1[var5.ordinal()][var6] = new CrowdTeams.Pattern(var7, extent(var7), reversible(var7));
         }
      }

      return var1;
   }

   private static List<CrowdTeams.Slot> makeSlots(CrowdTeams.Mode var0, int var1) {
      if (var0 == CrowdTeams.Mode.WEDGE && var1 == 5) {
         return List.of(
            new CrowdTeams.Slot(0.0, 1.0),
            new CrowdTeams.Slot(-0.5, 0.0),
            new CrowdTeams.Slot(0.5, 0.0),
            new CrowdTeams.Slot(-1.0, -1.0),
            new CrowdTeams.Slot(1.0, -1.0)
         );
      } else {
         ArrayList var2 = new ArrayList();
         int var3 = var1;
         switch (var0) {
            case WANDER:
               return List.of();
            case COLUMN:
            case DOUBLE_COLUMN:
               int var9 = var0 == CrowdTeams.Mode.COLUMN ? 1 : 2;

               while (var3 > 0) {
                  int var12 = Math.min(var9, var3);
                  var2.add(var12);
                  var3 -= var12;
               }
               break;
            case WEDGE:
               for (int var8 = 1; var3 > 0; var8++) {
                  int var11 = Math.min(var8, var3);
                  if (var3 - var11 < var11) {
                     var11 = var3;
                  }

                  var2.add(var11);
                  var3 -= var11;
               }
               break;
            case DIAMOND:
               if (var1 == 6) {
                  var2.addAll(List.of(1, 2, 2, 1));
               } else if (var1 == 8) {
                  var2.addAll(List.of(1, 2, 2, 2, 1));
               } else {
                  int var4 = (int)Math.sqrt(var1);

                  for (int var5 = 1; var5 < var4; var5++) {
                     var2.add(var5);
                  }

                  int var10 = var1 - var4 * var4;
                  int var6 = Math.min(var10, 2 - (var10 & 1));
                  var2.add(var4 + var6);

                  for (int var7 = var4 - 1; var7 > 0; var7--) {
                     var2.add(var7);
                  }

                  for (int var13 = 1; var13 <= (var10 - var6) / 2; var13++) {
                     var2.set(var4 - 1 - var13, (Integer)var2.get(var4 - 1 - var13) + 1);
                     var2.set(var4 - 1 + var13, (Integer)var2.get(var4 - 1 + var13) + 1);
                  }
               }
         }

         return fromRows(var2);
      }
   }

   private static List<CrowdTeams.Slot> fromRows(List<Integer> var0) {
      ArrayList var1 = new ArrayList();

      for (int var2 = 0; var2 < var0.size(); var2++) {
         int var3 = (Integer)var0.get(var2);

         for (int var4 = 0; var4 < var3; var4++) {
            var1.add(new CrowdTeams.Slot(var4 - (var3 - 1) * 0.5, (var0.size() - 1) * 0.5 - var2));
         }
      }

      return List.copyOf(var1);
   }

   static boolean reversible(List<CrowdTeams.Slot> var0) {
      return var0.stream()
         .allMatch(var1 -> var0.stream().anyMatch(var1x -> Math.abs(var1.across + var1x.across) < 1.0E-8 && Math.abs(var1.ahead + var1x.ahead) < 1.0E-8));
   }

   static List<double[]> spreadArea(CrowdData.Emitter var0, int var1, double var2) {
      if (var1 == 0) {
         return List.of();
      } else {
         int var4 = Compat1201.clamp((long)(var1 * 8), 24, 2048);
         ArrayList var5 = new ArrayList(var4);

         for (int var6 = 0; var6 < var4; var6++) {
            double[] var7 = PathBranches.spawn(var0, var6, var2);
            if (var7 != null) {
               var5.add(var7);
            }
         }

         ArrayList var16 = new ArrayList(var1);
         double[] var17 = new double[var5.size()];
         Arrays.fill(var17, Double.POSITIVE_INFINITY);

         while (var16.size() < var1 && var16.size() < var5.size()) {
            int var8 = 0;

            for (int var9 = 1; var9 < var5.size(); var9++) {
               if (var17[var9] > var17[var8]) {
                  var8 = var9;
               }
            }

            double[] var18 = (double[])var5.get(var8);
            var16.add(var18);
            var17[var8] = -1.0;

            for (int var10 = 0; var10 < var5.size(); var10++) {
               double[] var11 = (double[])var5.get(var10);
               double var12 = var11[0] - var18[0];
               double var14 = var11[2] - var18[2];
               var17[var10] = Math.min(var17[var10], var12 * var12 + var14 * var14);
            }
         }

         while (var16.size() < var1) {
            var16.add(var0.a);
         }

         return var16;
      }
   }

   static double spreadProgress(double var0, int var2, int var3, int var4, long var5) {
      double var7 = (var2 + 0.32 + 0.36 * unit(var5)) / Math.max(1, var3);
      var7 += var4 * 0.3819660112501051;
      return (var7 - Math.floor(var7)) * var0;
   }

   static double cadence(long var0) {
      return 0.94 + 0.12 * unit(var0);
   }

   static double gaitOffset(long var0) {
      return (Math.PI * 2) * unit(var0 ^ -7046029254386353131L);
   }

   private static double unit(long var0) {
      var0 = (var0 ^ var0 >>> 30) * -4658895280553007687L;
      var0 = (var0 ^ var0 >>> 27) * -7723592293110705685L;
      return ((var0 ^ var0 >>> 31) >>> 11) * 1.110223E-16F;
   }

   static double gap(double var0, double var2) {
      double var4 = 2.0 * var2;
      return Math.max(var4 + 0.12, Compat1201.clamp(var0, 0.72, 1.3)) + var4;
   }

   static double gapFor(double var0, Double var2, double var3) {
      if (var2 == null) {
         return gap(var0, var3);
      } else {
         double var5 = 2.0 * var3;
         return Math.max(var5 + 0.12, Compat1201.clamp(var2, 0.2, 3.0) + var5);
      }
   }

   static CrowdTeams.Extent extent(List<CrowdTeams.Slot> var0) {
      double var1 = 0.0;
      double var3 = 0.0;
      double var5 = 0.0;

      for (CrowdTeams.Slot var8 : var0) {
         var1 = Math.max(var1, Math.abs(var8.across));
         var3 = Math.max(var3, Math.abs(var8.ahead));
         var5 = Math.max(var5, Math.hypot(var8.across, var8.ahead));
      }

      return new CrowdTeams.Extent(var1, var3, var5);
   }

   static int fit(CrowdTeams.Mode var0, int var1, double var2, double var4) {
      for (int var6 = Math.min(16, var1); var6 > 1; var6--) {
         CrowdTeams.Extent var7 = pattern(var0, var6).extent;
         if (var7.across <= var2 && var7.ahead <= var4) {
            return var6;
         }
      }

      return 1;
   }

   static enum CombatRole {
      MELEE,
      RANGED,
      FLEE;

      CrowdTeams.CombatRole next() {
         return switch (this) {
            case MELEE -> RANGED;
            case RANGED -> FLEE;
            case FLEE -> MELEE;
         };
      }
   }

   record Extent(double across, double ahead, double rotation) {
   }

   static enum Mode {
      WANDER,
      COLUMN,
      DOUBLE_COLUMN,
      WEDGE,
      DIAMOND;
   }

   record Mount(String id, String nbt, String name, Double offset, Boolean saddle, String armor, Integer armorColor, Boolean chest) {
      Mount(String var1) {
         this(var1, null, null, null, null, null, null, null);
      }

      Mount(String var1, String var2, String var3) {
         this(var1, var2, var3, null, null, null, null, null);
      }

      Mount(String var1, String var2, String var3, Double var4) {
         this(var1, var2, var3, var4, null, null, null, null);
      }

      boolean valid() {
         return this.id != null
            && !this.id.isBlank()
            && this.id.length() <= 160
            && CrowdLoadouts.validItemId(this.id)
            && (this.nbt == null || this.nbt.length() <= 32768)
            && (this.name == null || this.name.length() <= 160)
            && (this.offset == null || Double.isFinite(this.offset) && Math.abs(this.offset) <= 4.0)
            && (this.armor == null || CrowdLoadouts.validItemId(this.armor))
            && (this.armorColor == null || this.armorColor >= 0 && this.armorColor <= 16777215);
      }

      CrowdTeams.Mount withOffset(Double var1) {
         Double var2 = var1 != null && !(Math.abs(var1) < 1.0E-4) ? Math.round(var1 * 100.0) / 100.0 : null;
         return new CrowdTeams.Mount(this.id, this.nbt, this.name, var2, this.saddle, this.armor, this.armorColor, this.chest);
      }

      CrowdTeams.Mount withSaddle(Boolean var1) {
         return new CrowdTeams.Mount(this.id, this.nbt, this.name, this.offset, var1, this.armor, this.armorColor, this.chest);
      }

      CrowdTeams.Mount withArmor(String var1, Integer var2) {
         return new CrowdTeams.Mount(this.id, this.nbt, this.name, this.offset, this.saddle, var1, var1 == null ? null : var2, this.chest);
      }

      CrowdTeams.Mount withChest(Boolean var1) {
         Boolean var2 = Boolean.TRUE.equals(var1) ? Boolean.TRUE : null;
         return new CrowdTeams.Mount(this.id, this.nbt, this.name, this.offset, this.saddle, this.armor, this.armorColor, var2);
      }

      CrowdTeams.Mount withGearFrom(CrowdTeams.Mount var1) {
         return var1 == null
            ? this
            : new CrowdTeams.Mount(
               this.id, this.nbt, this.name, this.offset != null ? this.offset : var1.offset, var1.saddle, var1.armor, var1.armorColor, var1.chest
            );
      }

      boolean hasCustomGear() {
         return this.saddle != null || this.armor != null || Boolean.TRUE.equals(this.chest);
      }
   }

   record ObjectKey(String id, String variant, String entryId) {
      ObjectKey(String var1, String var2) {
         this(var1, var2, null);
      }

      static CrowdTeams.ObjectKey of(CrowdData.Emitter.MobWeight var0) {
         if (var0.nbt != null && !var0.nbt.isEmpty()) {
            try {
               byte[] var1 = MessageDigest.getInstance("SHA-256").digest(var0.nbt.getBytes(StandardCharsets.UTF_8));
               return new CrowdTeams.ObjectKey(var0.id, HexFormat.of().formatHex(var1), var0.entryId);
            } catch (NoSuchAlgorithmException var2) {
               throw new IllegalStateException(var2);
            }
         } else {
            return new CrowdTeams.ObjectKey(var0.id, "", var0.entryId);
         }
      }

      boolean valid() {
         return this.id != null
            && !this.id.isBlank()
            && this.id.length() <= 240
            && this.variant != null
            && ObjectEntries.validId(this.entryId)
            && (this.variant.isEmpty() || this.variant.length() == 64 && this.variant.chars().allMatch(var0 -> Character.digit(var0, 16) >= 0));
      }
   }

   record Pattern(List<CrowdTeams.Slot> slots, CrowdTeams.Extent extent, boolean reversible) {
   }

   record Slot(double across, double ahead) {
   }

   record Team(
      CrowdTeams.Mode mode,
      int members,
      List<CrowdTeams.ObjectKey> objects,
      int number,
      String id,
      Integer copies,
      Integer size,
      List<Double> shares,
      CrowdLoadouts.Profile equipment,
      CrowdTeams.Mount mount,
      Double spacing,
      List<CrowdTeams.CombatRole> roles,
      List<CrowdLoadouts.Profile> unitEquipment
   ) {
      Team(
         CrowdTeams.Mode var1,
         int var2,
         List<CrowdTeams.ObjectKey> var3,
         int var4,
         String var5,
         Integer var6,
         Integer var7,
         List<Double> var8,
         CrowdLoadouts.Profile var9,
         CrowdTeams.Mount var10,
         Double var11,
         List<CrowdTeams.CombatRole> var12
      ) {
         this(var1, var2, var3, var4, var5, var6, var7, var8, var9, var10, var11, var12, null);
      }

      Team(
         CrowdTeams.Mode var1,
         int var2,
         List<CrowdTeams.ObjectKey> var3,
         int var4,
         String var5,
         Integer var6,
         Integer var7,
         List<Double> var8,
         CrowdLoadouts.Profile var9,
         CrowdTeams.Mount var10,
         Double var11
      ) {
         this(var1, var2, var3, var4, var5, var6, var7, var8, var9, var10, var11, null, null);
      }

      Team(
         CrowdTeams.Mode var1,
         int var2,
         List<CrowdTeams.ObjectKey> var3,
         int var4,
         String var5,
         Integer var6,
         Integer var7,
         List<Double> var8,
         CrowdLoadouts.Profile var9,
         CrowdTeams.Mount var10
      ) {
         this(var1, var2, var3, var4, var5, var6, var7, var8, var9, var10, null, null, null);
      }

      Team(
         CrowdTeams.Mode var1,
         int var2,
         List<CrowdTeams.ObjectKey> var3,
         int var4,
         String var5,
         Integer var6,
         Integer var7,
         List<Double> var8,
         CrowdLoadouts.Profile var9
      ) {
         this(var1, var2, var3, var4, var5, var6, var7, var8, var9, null, null, null, null);
      }

      Team(CrowdTeams.Mode var1, int var2, List<CrowdTeams.ObjectKey> var3, int var4, String var5, Integer var6, Integer var7, List<Double> var8) {
         this(var1, var2, var3, var4, var5, var6, var7, var8, null, null, null, null, null);
      }

      Team(CrowdTeams.Mode var1, int var2) {
         this(var1, var2, null, 0, null, null, null, null, null, null, null, null, null);
      }

      Team(CrowdTeams.Mode var1, List<CrowdTeams.ObjectKey> var2) {
         this(var1, 0, List.copyOf(var2), 0, null, null, null, null, null, null, null, null, null);
      }

      boolean byObject() {
         return this.objects != null;
      }

      int copiesCount() {
         return this.copies == null ? 1 : this.copies;
      }

      int sizePerCopy() {
         return this.size == null ? (this.mode == CrowdTeams.Mode.WEDGE ? 5 : 6) : this.size;
      }

      double effectiveSpacing(double var1) {
         return this.spacing == null ? var1 : Compat1201.clamp(this.spacing, 0.2, 3.0);
      }

      double share(int var1, double var2) {
         return this.shares == null ? var2 : this.shares.get(var1);
      }

      CrowdTeams.CombatRole role(int var1) {
         return this.roles != null && var1 >= 0 && var1 < this.roles.size() ? this.roles.get(var1) : null;
      }

      CrowdTeams.CombatRole effectiveRole(int var1, boolean var2) {
         CrowdTeams.CombatRole var3 = this.role(var1);
         return var3 != null ? var3 : (var2 ? CrowdTeams.CombatRole.RANGED : CrowdTeams.CombatRole.MELEE);
      }

      CrowdLoadouts.Profile unitEquipmentAt(int var1) {
         return this.unitEquipment != null && var1 >= 0 && var1 < this.unitEquipment.size() ? this.unitEquipment.get(var1) : null;
      }

      CrowdLoadouts.Profile effectiveUnitEquipment(int var1) {
         CrowdLoadouts.Profile var2 = this.unitEquipmentAt(var1);
         return var2 != null ? var2 : this.equipment;
      }

      boolean hasAnyEquipment() {
         if (CrowdLoadouts.hasAnyItem(this.equipment)) {
            return true;
         } else {
            if (this.unitEquipment != null) {
               for (CrowdLoadouts.Profile var2 : this.unitEquipment) {
                  if (CrowdLoadouts.hasAnyItem(var2)) {
                     return true;
                  }
               }
            }

            return false;
         }
      }

      CrowdTeams.Team withMode(CrowdTeams.Mode var1) {
         return new CrowdTeams.Team(
            var1,
            this.members,
            this.objects,
            this.number,
            this.id,
            this.copies,
            this.size,
            this.shares,
            this.equipment,
            this.mount,
            this.spacing,
            this.roles,
            this.unitEquipment
         );
      }

      CrowdTeams.Team withId(String var1) {
         return new CrowdTeams.Team(
            this.mode,
            this.members,
            this.objects,
            this.number,
            var1,
            this.copies,
            this.size,
            this.shares,
            this.equipment,
            this.mount,
            this.spacing,
            this.roles,
            this.unitEquipment
         );
      }

      CrowdTeams.Team withObjects(List<CrowdTeams.ObjectKey> var1) {
         List var2 = null;
         if (this.roles != null) {
            ArrayList var9 = new ArrayList(var1.size());
            boolean var3 = false;

            for (CrowdTeams.ObjectKey var5 : var1) {
               int var6 = this.objects.indexOf(var5);
               CrowdTeams.CombatRole var7 = var6 >= 0 && var6 < this.roles.size() ? this.roles.get(var6) : null;
               if (var7 != null) {
                  var3 = true;
               }

               var9.add(var7);
            }

            if (!var3) {
               var2 = null;
            } else {
               var2 = Collections.unmodifiableList(var9);
            }
         }

         List var10 = null;
         if (this.unitEquipment != null) {
            ArrayList var11 = new ArrayList(var1.size());
            boolean var12 = false;

            for (CrowdTeams.ObjectKey var14 : var1) {
               int var15 = this.objects.indexOf(var14);
               CrowdLoadouts.Profile var8 = var15 >= 0 && var15 < this.unitEquipment.size() ? this.unitEquipment.get(var15) : null;
               if (var8 != null) {
                  var12 = true;
               }

               var11.add(var8);
            }

            if (!var12) {
               var10 = null;
            } else {
               var10 = Collections.unmodifiableList(var11);
            }
         }

         return new CrowdTeams.Team(
            this.mode,
            this.members,
            List.copyOf(var1),
            this.number,
            this.id,
            this.copies,
            this.size,
            this.shares == null ? null : var1.stream().map(var1x -> this.shares.get(this.objects.indexOf(var1x))).toList(),
            this.equipment,
            this.mount,
            this.spacing,
            var2,
            var10
         );
      }

      CrowdTeams.Team withPopulation(int var1, Integer var2) {
         return new CrowdTeams.Team(
            this.mode,
            this.members,
            this.objects,
            this.number,
            this.id,
            var1,
            var2,
            this.shares,
            this.equipment,
            this.mount,
            this.spacing,
            this.roles,
            this.unitEquipment
         );
      }

      CrowdTeams.Team withShares(List<Double> var1) {
         return new CrowdTeams.Team(
            this.mode,
            this.members,
            this.objects,
            this.number,
            this.id,
            this.copies,
            this.size,
            List.copyOf(var1),
            this.equipment,
            this.mount,
            this.spacing,
            this.roles,
            this.unitEquipment
         );
      }

      CrowdTeams.Team withEquipment(CrowdLoadouts.Profile var1) {
         return new CrowdTeams.Team(
            this.mode,
            this.members,
            this.objects,
            this.number,
            this.id,
            this.copies,
            this.size,
            this.shares,
            var1,
            this.mount,
            this.spacing,
            this.roles,
            this.unitEquipment
         );
      }

      CrowdTeams.Team withMount(CrowdTeams.Mount var1) {
         return new CrowdTeams.Team(
            this.mode,
            this.members,
            this.objects,
            this.number,
            this.id,
            this.copies,
            this.size,
            this.shares,
            this.equipment,
            var1,
            this.spacing,
            this.roles,
            this.unitEquipment
         );
      }

      CrowdTeams.Team withSpacing(Double var1) {
         Double var2 = var1 == null ? null : Math.round(Compat1201.clamp(var1, 0.2, 3.0) * 100.0) / 100.0;
         return new CrowdTeams.Team(
            this.mode,
            this.members,
            this.objects,
            this.number,
            this.id,
            this.copies,
            this.size,
            this.shares,
            this.equipment,
            this.mount,
            var2,
            this.roles,
            this.unitEquipment
         );
      }

      CrowdTeams.Team withRoles(List<CrowdTeams.CombatRole> var1) {
         if (var1 != null && this.byObject() && var1.size() == this.objects.size()) {
            boolean var2 = false;

            for (CrowdTeams.CombatRole var4 : var1) {
               if (var4 != null) {
                  var2 = true;
                  break;
               }
            }

            List var5 = var2 ? Collections.unmodifiableList(new ArrayList(var1)) : null;
            return new CrowdTeams.Team(
               this.mode,
               this.members,
               this.objects,
               this.number,
               this.id,
               this.copies,
               this.size,
               this.shares,
               this.equipment,
               this.mount,
               this.spacing,
               var5,
               this.unitEquipment
            );
         } else {
            return new CrowdTeams.Team(
               this.mode,
               this.members,
               this.objects,
               this.number,
               this.id,
               this.copies,
               this.size,
               this.shares,
               this.equipment,
               this.mount,
               this.spacing,
               null,
               this.unitEquipment
            );
         }
      }

      CrowdTeams.Team withRole(int var1, CrowdTeams.CombatRole var2) {
         if (this.byObject() && var1 >= 0 && var1 < this.objects.size()) {
            ArrayList var3 = new ArrayList(this.objects.size());

            for (int var4 = 0; var4 < this.objects.size(); var4++) {
               var3.add(var4 == var1 ? var2 : this.role(var4));
            }

            return this.withRoles(var3);
         } else {
            return this;
         }
      }

      CrowdTeams.Team withUnitEquipments(List<CrowdLoadouts.Profile> var1) {
         if (var1 != null && this.byObject() && var1.size() == this.objects.size()) {
            boolean var2 = false;

            for (CrowdLoadouts.Profile var4 : var1) {
               if (var4 != null) {
                  var2 = true;
                  break;
               }
            }

            List var5 = var2 ? Collections.unmodifiableList(new ArrayList(var1)) : null;
            return new CrowdTeams.Team(
               this.mode,
               this.members,
               this.objects,
               this.number,
               this.id,
               this.copies,
               this.size,
               this.shares,
               this.equipment,
               this.mount,
               this.spacing,
               this.roles,
               var5
            );
         } else {
            return new CrowdTeams.Team(
               this.mode,
               this.members,
               this.objects,
               this.number,
               this.id,
               this.copies,
               this.size,
               this.shares,
               this.equipment,
               this.mount,
               this.spacing,
               this.roles,
               null
            );
         }
      }

      CrowdTeams.Team withUnitEquipment(int var1, CrowdLoadouts.Profile var2) {
         if (this.byObject() && var1 >= 0 && var1 < this.objects.size()) {
            ArrayList var3 = new ArrayList(this.objects.size());

            for (int var4 = 0; var4 < this.objects.size(); var4++) {
               CrowdLoadouts.Profile var5 = this.unitEquipmentAt(var4);
               if (var5 == null && this.unitEquipment == null && this.equipment != null) {
                  var5 = this.equipment;
               }

               var3.add(var4 == var1 ? var2 : var5);
            }

            boolean var7 = false;

            for (CrowdLoadouts.Profile var6 : (List<CrowdLoadouts.Profile>)var3) {
               if (var6 != null) {
                  var7 = true;
                  break;
               }
            }

            List var9 = var7 ? Collections.unmodifiableList(var3) : null;
            return new CrowdTeams.Team(
               this.mode,
               this.members,
               this.objects,
               this.number,
               this.id,
               this.copies,
               this.size,
               this.shares,
               null,
               this.mount,
               this.spacing,
               this.roles,
               var9
            );
         } else {
            return this;
         }
      }

      CrowdTeams.Team movement() {
         return this.byObject()
            ? new CrowdTeams.Team(this.mode, 0, this.objects, 0, null, this.copies, this.size, null, null, null, this.spacing, null, null)
            : this;
      }
   }
}
