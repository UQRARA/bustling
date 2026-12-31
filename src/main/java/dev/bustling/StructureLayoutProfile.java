package dev.bustling;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

record StructureLayoutProfile(int version, List<CrowdData.Emitter> layouts, String templateSha256) {
   private static final int VERSION = 1;
   private static final int MAX_LAYOUTS = 512;
   private static final String LOCAL_DIMENSION = "minecraft:overworld";
   private static final Gson GSON = new Gson();

   static StructureLayoutProfile read(InputStream var0) throws IOException {
      byte[] var1 = var0.readNBytes(4194305);
      if (var1.length > 4194304) {
         throw new IOException("Layout profile exceeds the file size limit");
      } else {
         StructureLayoutProfile var2 = (StructureLayoutProfile)GSON.fromJson(new String(var1, StandardCharsets.UTF_8), StructureLayoutProfile.class);
         if (var2 != null
            && var2.version == 1
            && var2.layouts != null
            && var2.layouts.size() <= 512
            && (var2.templateSha256 == null || var2.templateSha256.matches("[a-f0-9]{64}"))) {
            ArrayList var3 = new ArrayList();

            for (CrowdData.Emitter var4 : var2.layouts) {
               if (var4 == null || var4.subLevel != null) {
                  throw new IOException("Invalid layout profile entry");
               }

               try {
                  identify(var4, "minecraft:overworld", Integer.toString(var3.size()));
                  if (!CrowdEdits.valid(var4)) {
                     throw new IllegalArgumentException("Invalid layout geometry");
                  }
               } catch (RuntimeException var7) {
                  throw new IOException("Invalid layout profile entry " + (var3.size() + 1), var7);
               }

               var3.add(var4);
            }

            return new StructureLayoutProfile(1, List.copyOf(var3), var2.templateSha256);
         } else {
            throw new IOException("Invalid layout profile version or entry count");
         }
      }
   }

   static StructureLayoutProfile capture(List<CrowdData.Emitter> var0, String var1, BlockPos var2, Vec3i var3) throws IOException {
      ArrayList var4 = new ArrayList();
      Vec3 var5 = Vec3.atLowerCornerOf(var2);

      for (CrowdData.Emitter var6 : var0) {
         if (var6.subLevel == null && var1.equals(var6.dim) && within(var6, var2, var3)) {
            if (var4.size() >= 512) {
               throw new IOException("Too many layouts in the structure selection");
            }

            CrowdData.Emitter var8 = transform(var6, var1x -> var1x.subtract(var5));
            identify(var8, "minecraft:overworld", Integer.toString(var4.size()));
            if (CrowdEdits.valid(var8)) {
               var4.add(var8);
            }
         }
      }

      PathBranches.normalize(var4);
      return new StructureLayoutProfile(1, List.copyOf(var4), null);
   }

   byte[] encode() throws IOException {
      byte[] var1 = GSON.toJson(this).getBytes(StandardCharsets.UTF_8);
      if (var1.length > 4194304) {
         throw new IOException("Layout profile exceeds the file size limit");
      } else {
         return var1;
      }
   }

   CrowdData.Emitter instantiate(int var1, String var2, String var3, BlockPos var4, StructurePlaceSettings var5) {
      CrowdData.Emitter var6 = transform(this.layouts.get(var1), var2x -> locate(var2x, var4, var5));
      String var7 = var2 + "|" + var3 + "|" + var4.asLong() + "|" + var5.getMirror() + "|" + var5.getRotation() + "|" + var5.getRotationPivot().asLong();
      identify(var6, var2, placedKey(var7 + "|" + var1));
      if (var6.branchAt != null) {
         var6.branchAt = placedKey(var7 + "|junction|" + var6.branchAt);
      }

      if (var6.branchEndAt != null) {
         var6.branchEndAt = placedKey(var7 + "|junction|" + var6.branchEndAt);
      }

      if (var6.pathJunctions != null) {
         var6.pathJunctions.replaceAll((var1x, var2x) -> placedKey(var7 + "|junction|" + var2x));
      }

      return var6;
   }

   private static String placedKey(String var0) {
      return UUID.nameUUIDFromBytes(var0.getBytes(StandardCharsets.UTF_8)).toString();
   }

   BlockPos placementAnchor(int var1, BlockPos var2, StructurePlaceSettings var3) {
      CrowdData.Emitter var4 = this.layouts.get(var1);
      double[] var5 = firstPoint(var4);
      return anchor(var4, locate(new Vec3(var5[0], var5[1], var5[2]), var2, var3));
   }

   private static Vec3 locate(Vec3 var0, BlockPos var1, StructurePlaceSettings var2) {
      return StructureTemplate.transform(var0, var2.getMirror(), var2.getRotation(), var2.getRotationPivot()).add(var1.getX(), var1.getY(), var1.getZ());
   }

   static BlockPos anchor(CrowdData.Emitter var0) {
      double[] var1 = firstPoint(var0);
      return anchor(var0, new Vec3(var1[0], var1[1], var1[2]));
   }

   private static double[] firstPoint(CrowdData.Emitter var0) {
      return var0.isLine() && var0.path != null && !var0.path.isEmpty()
         ? Compat1201.first(var0.path)
         : (var0.polygon != null && !var0.polygon.isEmpty() ? Compat1201.first(var0.polygon) : var0.a);
   }

   private static BlockPos anchor(CrowdData.Emitter var0, Vec3 var1) {
      return BlockPos.containing(var1.x, var1.y - (DiffuserData.isDiffuser(var0) ? 0.5 : 0.001), var1.z);
   }

   private static boolean within(CrowdData.Emitter var0, BlockPos var1, Vec3i var2) {
      if (DiffuserData.isDiffuser(var0)) {
         BlockPos var6 = anchor(var0);
         return inVolume(var6.getX(), var6.getY(), var6.getZ(), var1, var2, false);
      } else {
         List var3 = var0.isLine() ? var0.path : var0.polygon;
         if (var3 == null || var3.isEmpty()) {
            var3 = List.of(var0.a, var0.b);
         }

         for (double[] var4 : (List<double[]>)var3) {
            if (!inVolume(var4[0], var4[1], var4[2], var1, var2, true)) {
               return false;
            }
         }

         return true;
      }
   }

   private static boolean inVolume(double var0, double var2, double var4, BlockPos var6, Vec3i var7, boolean var8) {
      return var0 >= var6.getX()
         && var0 < (long)var6.getX() + var7.getX()
         && var2 >= var6.getY()
         && (var8 ? var2 <= (long)var6.getY() + var7.getY() : var2 < (long)var6.getY() + var7.getY())
         && var4 >= var6.getZ()
         && var4 < (long)var6.getZ() + var7.getZ();
   }

   private static CrowdData.Emitter transform(CrowdData.Emitter var0, UnaryOperator<Vec3> var1) {
      CrowdData.Emitter var2 = (CrowdData.Emitter)GSON.fromJson(GSON.toJsonTree(var0), CrowdData.Emitter.class);
      var2.a = transform(var2.a, var1);
      var2.b = transform(var2.b, var1);
      if (var2.path != null) {
         var2.path = var2.path.stream().map(var1x -> transform(var1x, var1)).collect(Collectors.toCollection(ArrayList::new));
      }

      if (var2.polygon != null) {
         var2.polygon = var2.polygon.stream().map(var1x -> transform(var1x, var1)).toList();
      }

      return var2;
   }

   private static double[] transform(double[] var0, UnaryOperator<Vec3> var1) {
      Vec3 var2 = var1.apply(new Vec3(var0[0], var0[1], var0[2]));
      return new double[]{var2.x, var2.y, var2.z};
   }

   private static void identify(CrowdData.Emitter var0, String var1, String var2) {
      var0.normalizeType();
      var0.dim = var1;
      var0.bornAt = 0L;
      if (DiffuserData.isDiffuser(var0)) {
         BlockPos var3 = anchor(var0);
         var0.id = DiffuserData.key(var1, var3.getX(), var3.getY(), var3.getZ());
         DiffuserData.refresh(var0);
      } else if (InfoPoints.isPoint(var0)) {
         var0.id = "point-" + var2;
         var0.count = 0;
         var0.b = (double[])var0.a.clone();
      } else {
         var0.id = "structure-" + var2;
         if (var0.polygon != null && !var0.polygon.isEmpty()) {
            LayoutSurface.bounds(var0);
         }

         if (var0.isLine() && var0.path != null && var0.path.size() >= 2) {
            var0.a = (double[])Compat1201.first(var0.path).clone();
            var0.b = (double[])Compat1201.last(var0.path).clone();
         }
      }
   }
}
