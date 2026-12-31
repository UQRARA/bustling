package dev.bustling;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.stream.Stream;
import net.minecraftforge.event.server.ServerAboutToStartEvent;

final class YsmModelImports {
   private static final String GENERATED = "bustling_skin_packs";
   private static final String MARKER = ".bustling-managed";

   private YsmModelImports() {
   }

   static void prepare(ServerAboutToStartEvent var0) {
      if (YsmSupport.available()) {
         try {
            int var1 = stageModels(SkinPackFiles.root(), YsmSupport.customFolder());
            if (var1 > 0) {
               Bustling.LOGGER.info("Prepared {} Bustling model pack(s) for YSM", var1);
            }
         } catch (RuntimeException | IOException var2) {
            Bustling.LOGGER.warn("Could not prepare Bustling's YSM model directory", var2);
         }
      }
   }

   static int stageModels(Path var0, Path var1) throws IOException {
      Path var2 = var1.resolve("bustling_skin_packs");
      boolean var3 = Files.exists(var2, LinkOption.NOFOLLOW_LINKS);
      if (!var3 || Files.isDirectory(var2, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(var2.resolve(".bustling-managed"), LinkOption.NOFOLLOW_LINKS)) {
         Files.createDirectories(var0);
         Path var4 = Files.createTempDirectory(var0.getParent(), "ysm-import-");
         Path var5 = var4.resolve("next");
         Path var6 = var4.resolve("prior");

         int var12;
         try {
            Files.createDirectory(var5);
            int var7 = 0;
            Path var8 = var0.resolve("ysm");
            if (Files.isDirectory(var8, LinkOption.NOFOLLOW_LINKS)) {
               var7 += copyPacks(var8, var5, false);
            }

            var7 += copyPacks(var0, var5, true);
            if (var7 > 0) {
               Files.writeString(var5.resolve(".bustling-managed"), "bustling_skin_packs");
               Files.writeString(var5.resolve("ysm-pack.json"), "{\"name\":\"Bustling\"}");
            }

            Files.createDirectories(var1);
            if (var3) {
               Files.move(var2, var6);
            }

            try {
               if (var7 > 0) {
                  Files.move(var5, var2);
               }
            } catch (IOException var17) {
               if (var3) {
                  try {
                     Files.move(var6, var2);
                  } catch (IOException var16) {
                     var17.addSuppressed(var16);
                     Bustling.LOGGER.warn("Previous YSM model directory is at {}", var6);
                  }
               }

               throw var17;
            }

            deleteTree(var6);
            var12 = var7;
         } finally {
            if (!Files.exists(var6, LinkOption.NOFOLLOW_LINKS)) {
               deleteTree(var4);
            }
         }

         return var12;
      } else {
         throw new IOException("YSM directory is already in use: " + var2);
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   private static int copyPacks(Path var0, Path var1, boolean var2) throws IOException {
      int var3 = 0;
      try (Stream<Path> var6 = Files.list(var0)) {
         for (Path var7 : var6.sorted().toList()) {
            String var9 = var7.getFileName().toString();
            String var10 = var9.toLowerCase(Locale.ROOT);
            Path var11 = var1.resolve(var9);
            if (!Files.exists(var11, LinkOption.NOFOLLOW_LINKS)) {
               if (!Files.isRegularFile(var7, LinkOption.NOFOLLOW_LINKS)
                  || !var10.endsWith(".ysm") && (var2 || !var10.endsWith(".zip") && !var10.endsWith(".7z"))) {
                  if (var2
                     || !Files.isDirectory(var7, LinkOption.NOFOLLOW_LINKS)
                     || !Files.isRegularFile(var7.resolve("ysm.json"), LinkOption.NOFOLLOW_LINKS)) {
                     continue;
                  }

                  copyModelDirectory(var7, var11);
               } else {
                  Files.copy(var7, var11, LinkOption.NOFOLLOW_LINKS);
               }

               var3++;
            }
         }
         return var3;
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   private static void copyModelDirectory(Path var0, Path var1) throws IOException {
      try (Stream<Path> var4 = Files.walk(var0)) {
         for (Path var5 : var4.toList()) {
            Path var7 = var1.resolve(var0.relativize(var5));
            if (Files.isDirectory(var5, LinkOption.NOFOLLOW_LINKS)) {
               Files.createDirectories(var7);
            } else if (Files.isRegularFile(var5, LinkOption.NOFOLLOW_LINKS)) {
               Files.copy(var5, var7, LinkOption.NOFOLLOW_LINKS);
            }
         }
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   private static void deleteTree(Path var0) throws IOException {
      if (Files.exists(var0, LinkOption.NOFOLLOW_LINKS)) {
         try (Stream<Path> var3 = Files.walk(var0)) {
            for (Path var4 : var3.sorted(Comparator.reverseOrder()).toList()) {
               Files.delete(var4);
            }
         }
      }
   }
}
