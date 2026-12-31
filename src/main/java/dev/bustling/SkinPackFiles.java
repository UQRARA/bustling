package dev.bustling;

import com.google.gson.Gson;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.minecraftforge.fml.loading.FMLPaths;

final class SkinPackFiles {
   static final int SIZE = 64;
   static final int PIXELS = 4096;
   static final int PIXEL_BYTES = 16384;
   static final int MAX_PACKS = 64;
   static final int MAX_SKINS = 2048;
   static final int MAX_PACK_SKINS = 512;
   static final int MAX_COMPRESSED_SKIN = 32768;
   static final int MAX_NAME = 64;
   static final int MAX_DESCRIPTION = 240;
   static final int MAX_WEIGHT = 10000;
   static final String ROW_PREFIX = "bustling:skin_pack/";
   static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,47}");
   private static final List<String> EXAMPLE_IDS = List.of("medieval_townsfolk", "modern_city_residents", "medieval_army", "medieval_children");
   private static final String EXAMPLE_ROOT = "/assets/bustling/skin_packs/";
   private static final Pattern PNG_FILE = Pattern.compile("[a-z0-9][a-z0-9_.-]{0,59}\\.png");
   private static final byte[] PNG_HEADER = new byte[]{-119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82};
   private static final Gson GSON = new Gson();

   private SkinPackFiles() {
   }

   static Path root() {
      return FMLPaths.CONFIGDIR.get().resolve("bustling/skin-packs");
   }

   static boolean isPackRow(String var0) {
      return var0 != null && var0.startsWith("bustling:skin_pack/");
   }

   static String packId(String var0) {
      return var0.substring("bustling:skin_pack/".length());
   }

   static List<SkinPackFiles.Pack> load() {
      Path var0 = root();
      ArrayList var1 = new ArrayList();
      int var2 = 0;

      try {
         Files.createDirectories(var0);

         try (Stream<Path> var3 = Files.list(var0)) {
            for (Path var5 : var3.filter(var0x -> Files.isDirectory(var0x, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
               if (var1.size() == 64 || var2 == 2048) {
                  break;
               }

               if (Files.exists(var5.resolve("pack.json"), LinkOption.NOFOLLOW_LINKS)) {
                  try {
                     SkinPackFiles.Pack var6 = read(var5, 2048 - var2);
                     var1.add(var6);
                     var2 += var6.skins().size();
                  } catch (RuntimeException | IOException var8) {
                     Bustling.LOGGER.warn("Skipped skin pack {}: {}", var5.getFileName(), var8.getMessage());
                  }
               }
            }
         }
      } catch (RuntimeException | IOException var10) {
         Bustling.LOGGER.warn("Could not read Bustling skin packs: {}", var10.getMessage());
      }

      return List.copyOf(var1);
   }

   static List<SkinPackFiles.Pack> loadExamples(Set<String> var0) {
      ArrayList var1 = new ArrayList(EXAMPLE_IDS.size());

      for (String var3 : EXAMPLE_IDS) {
         if (!var0.contains(var3)) {
            try {
               var1.add(read(var3, 512, var1x -> SkinPackFiles.class.getResourceAsStream("/assets/bustling/skin_packs/" + var3 + "/" + var1x)));
            } catch (RuntimeException | IOException var5) {
               Bustling.LOGGER.warn("Could not load the bundled {} skin pack", var3, var5);
            }
         }
      }

      return List.copyOf(var1);
   }

   static SkinPackFiles.Pack read(Path var0, int var1) throws IOException {
      return read(
         var0.getFileName().toString(),
         var1,
         var1x -> {
            Path var2 = var0.resolve(var1x);
            require(
               Files.isDirectory(var2.getParent(), LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(var2, LinkOption.NOFOLLOW_LINKS), "Missing file " + var1x
            );
            return Files.newInputStream(var2, LinkOption.NOFOLLOW_LINKS);
         }
      );
   }

   private static SkinPackFiles.Pack read(String var0, int var1, SkinPackFiles.PackReader var2) throws IOException {
      require(ID.matcher(var0).matches(), "Invalid folder ID");
      SkinPackFiles.Index var3 = (SkinPackFiles.Index)GSON.fromJson(
         new String(readBytes(var2, "pack.json", 524288), StandardCharsets.UTF_8), SkinPackFiles.Index.class
      );
      require(var3 != null && validName(var3.name()) && (var3.description()==null||validDescription(var3.description())), "Invalid pack name or description");
      int var4 = Math.min(512, var1);
      List var5;
      if (var3.steve() == null && var3.alex() == null) {
         var5 = readFlatSkins(var3.skins(), var4, var2);
      } else {
         require(var3.skins() == null, "Use either skins or the steve/alex layer groups");
         var5 = readLayeredSkins(var3, var4, var2);
      }

      require(!var5.isEmpty(),"No valid skins");
      return new SkinPackFiles.Pack(var0, var3.name(), var3.description()==null?"":var3.description(), List.copyOf(var5));
   }

   private static List<SkinPackFiles.Skin> readFlatSkins(List<SkinPackFiles.Entry> var0, int var1, SkinPackFiles.PackReader var2) throws IOException {
      require(var0 != null && !var0.isEmpty() && var0.size() <= var1, "Skin count exceeds the pack or catalog limit");
      ArrayList var3 = new ArrayList(var0.size());
      HashSet var4 = new HashSet();

      for (SkinPackFiles.Entry var6 : var0) {
         require(var6 != null && validTexture(var6.texture()) && var4.add(var6.texture()), "Invalid or duplicate texture filename");
         boolean var7 = "slim".equals(var6.model());
         require(var7 || "wide".equals(var6.model()), "Model must be wide or slim");
         try{var3.add(new SkinPackFiles.Skin(var7, weight(var6.weight()), readTexture(var2, "textures/" + var6.texture())));}catch(IOException|IllegalArgumentException bad){Bustling.LOGGER.warn("Skipping bad skin {}: {}",var6.texture(),bad.getMessage());}
      }

      return var3;
   }

   private static List<SkinPackFiles.Skin> readLayeredSkins(SkinPackFiles.Index var0, int var1, SkinPackFiles.PackReader var2) throws IOException {
      long var3 = variantCount(var0.steve()) + variantCount(var0.alex());
      require(var3 > 0L && var3 <= var1, "A/B variant count exceeds the pack or catalog limit");
      ArrayList<Skin> var5 = new ArrayList<>((int)var3);
      addVariants(var5, var0.steve(), false, var2);
      addVariants(var5, var0.alex(), true, var2);
      int var6 = var5.stream().mapToInt(SkinPackFiles.Skin::weight).max().orElseThrow();
      return (List<SkinPackFiles.Skin>)(var6 <= 10000
         ? var5
         : var5.stream()
            .map(var1x -> new SkinPackFiles.Skin(var1x.slim(), Math.max(1, (int)((var1x.weight() * 10000L + var6 / 2L) / var6)), var1x.pixels()))
            .toList());
   }

   private static long variantCount(SkinPackFiles.Layers var0) throws IOException {
      if (var0 == null) {
         return 0L;
      } else {
         require(
            var0.a() != null && !var0.a().isEmpty() && var0.b() != null && !var0.b().isEmpty(),
            "Each model group requires at least one A layer and one B layer"
         );
         return (long)var0.a().size() * var0.b().size();
      }
   }

   private static void addVariants(List<SkinPackFiles.Skin> var0, SkinPackFiles.Layers var1, boolean var2, SkinPackFiles.PackReader var3) throws IOException {
      if (var1 != null) {
         var var4 = readLayers(var1.a(), "a/", var3);
         var var5 = readLayers(var1.b(), "b/", var3);

         for (SkinPackFiles.LayerPixels var7 : var4) {
            for (SkinPackFiles.LayerPixels var9 : var5) {
               int[] var10 = new int[4096];

               for (int var11 = 0; var11 < var10.length; var11++) {
                  var10[var11] = composite(var7.pixels()[var11], var9.pixels()[var11]);
               }

               var0.add(new SkinPackFiles.Skin(var2, var7.weight() * var9.weight(), var10));
            }
         }
      }
   }

   private static List<SkinPackFiles.LayerPixels> readLayers(List<SkinPackFiles.Layer> var0, String var1, SkinPackFiles.PackReader var2) throws IOException {
      ArrayList var3 = new ArrayList(var0.size());
      HashSet var4 = new HashSet();

      for (SkinPackFiles.Layer var6 : var0) {
         require(var6 != null && validTexture(var6.texture()) && var4.add(var6.texture()), "Invalid or duplicate texture filename in " + var1);
         try{var3.add(new SkinPackFiles.LayerPixels(weight(var6.weight()), readTexture(var2, var1 + var6.texture())));}catch(IOException|IllegalArgumentException bad){Bustling.LOGGER.warn("Skipping bad skin {}: {}",var6.texture(),bad.getMessage());}
      }

      return var3;
   }

   static byte[] compressPixels(int[] var0) {
      byte[] var1 = new byte[16384];
      ByteBuffer.wrap(var1).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(var0);
      Deflater var2 = new Deflater(-1);

      byte[] var9;
      try {
         var2.setInput(var1);
         var2.finish();
         ByteArrayOutputStream var3 = new ByteArrayOutputStream(2048);
         byte[] var4 = new byte[2048];

         while (!var2.finished()) {
            int var5 = var2.deflate(var4);
            if (var5 <= 0) {
               break;
            }

            var3.write(var4, 0, var5);
         }

         var9 = var3.toByteArray();
      } finally {
         var2.end();
      }

      return var9;
   }

   static int[] decompressPixels(byte[] var0) throws IOException {
      require(var0 != null && var0.length > 0 && var0.length <= 32768, "Invalid compressed skin payload");
      Inflater var1 = new Inflater();

      int[] var13;
      try {
         var1.setInput(var0);
         byte[] var2 = new byte[16384];
         int var3 = 0;

         while (!var1.finished()) {
            if (var3 == var2.length) {
               byte[] var4 = new byte[1];
               int var5 = var1.inflate(var4);
               if (var5 > 0) {
                  throw new IOException("Skin payload exceeded 64x64");
               }

               if (var1.needsInput() || var1.needsDictionary()) {
                  break;
               }
            } else {
               int var11 = var1.inflate(var2, var3, var2.length - var3);
               if (var11 == 0 && (var1.needsInput() || var1.needsDictionary())) {
                  break;
               }

               var3 += var11;
            }
         }

         require(var1.finished() && var3 == 16384, "Incomplete skin payload");
         int[] var12 = new int[4096];
         ByteBuffer.wrap(var2).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(var12);
         var13 = var12;
      } catch (DataFormatException var9) {
         throw new IOException("Corrupt compressed skin payload", var9);
      } finally {
         var1.end();
      }

      return var13;
   }

   private static boolean validTexture(String var0) {
      return var0 != null && PNG_FILE.matcher(var0).matches();
   }

   private static int weight(Integer var0) throws IOException {
      int var1 = var0 == null ? 1 : var0;
      require(var1 > 0 && var1 <= 10000, "Weight must be from 1 to 10000");
      return var1;
   }

   private static int[] readTexture(SkinPackFiles.PackReader var0, String var1) throws IOException {
      return decodeSkin(readBytes(var0, var1, 262144), var1);
   }

   private static int composite(int var0, int var1) {
      int var2 = var1 >>> 24;
      int var3 = var0 >>> 24;
      if (var2 == 0) {
         return var0;
      } else if (var2 != 255 && var3 != 0) {
         int var4 = var2 * 255;
         int var5 = var3 * (255 - var2);
         int var6 = var4 + var5;
         int var7 = (var6 + 127) / 255 << 24;

         for (int var8 = 0; var8 <= 16; var8 += 8) {
            int var9 = (var1 >>> var8 & 0xFF) * var4 + (var0 >>> var8 & 0xFF) * var5;
            var7 |= (var9 + var6 / 2) / var6 << var8;
         }

         return var7;
      } else {
         return var1;
      }
   }

   static boolean validName(String var0) {
      return var0 != null && !var0.isBlank() && var0.length() <= 64 && var0.chars().noneMatch(Character::isISOControl);
   }

   static boolean validDescription(String var0) {
      return var0 != null && var0.length() <= 240 && var0.chars().noneMatch(Character::isISOControl);
   }

   private static byte[] readBytes(SkinPackFiles.PackReader var0, String var1, int var2) throws IOException {
      byte[] var5;
      try (InputStream var3 = var0.open(var1)) {
         require(var3 != null, "Missing file " + var1);
         byte[] var4 = var3.readNBytes(var2 + 1);
         require(var4.length <= var2, "File too large: " + var1);
         var5 = var4;
      }

      return var5;
   }

   private static int[] decodeSkin(byte[] var0, String var1) throws IOException {
      require(
         var0.length >= 33
            && Arrays.equals(PNG_HEADER, 0, PNG_HEADER.length, var0, 0, PNG_HEADER.length)
            && ByteBuffer.wrap(var0).getInt(16) == 64
            && (ByteBuffer.wrap(var0).getInt(20)==64||ByteBuffer.wrap(var0).getInt(20)==32),
         "Expected a 64x64 or legacy 64x32 PNG: " + var1
      );

      BufferedImage var2;
      try (MemoryCacheImageInputStream var3 = new MemoryCacheImageInputStream(new ByteArrayInputStream(var0))) {
         ImageReader var4 = ImageIO.getImageReadersByFormatName("PNG").next();

         try {
            var4.setInput(var3, true, true);
            var2 = var4.read(0);
         } finally {
            var4.dispose();
         }
      }

      int[] var12=var2.getRGB(0,0,64,var2.getHeight(),new int[4096],0,64);
      if(var2.getHeight()==32) {
         mirrorLimb(var12,0,16);
         mirrorLimb(var12,40,32);
      }

      for (int var13 = 0; var13 < var12.length; var13++) {
         int var5 = var12[var13];
         var12[var13] = var5 & -16711936 | (var5 & 0xFF) << 16 | var5 >>> 16 & 0xFF;
      }

      return var12;
   }

   private static void mirrorLimb(int[] pixels,int src,int dest) {
      for(int y=0;y<16;y++)for(int x=0;x<16;x++){
         if(y<4&&(x<4||x>=12))continue;
         int face=x/4;
         int opposite=y<4?face:switch(face){case 0->2;case 2->0;default->face;};
         pixels[(48+y)*64+dest+x]=pixels[(16+y)*64+src+opposite*4+3-x%4];
      }
   }
   private static void require(boolean var0, String var1) throws IOException {
      if (!var0) {
         throw new IOException(var1);
      }
   }

   private record Entry(String texture, String model, Integer weight) {
   }

   private record Index(String name, String description, List<SkinPackFiles.Entry> skins, SkinPackFiles.Layers steve, SkinPackFiles.Layers alex) {
   }

   private record Layer(String texture, Integer weight) {
   }

   private record LayerPixels(int weight, int[] pixels) {
   }

   private record Layers(List<SkinPackFiles.Layer> a, List<SkinPackFiles.Layer> b) {
   }

   record Pack(String id, String name, String description, List<SkinPackFiles.Skin> skins) {
   }

   @FunctionalInterface
   private interface PackReader {
      InputStream open(String var1) throws IOException;
   }

   record Skin(boolean slim, int weight, int[] pixels) {
   }
}
