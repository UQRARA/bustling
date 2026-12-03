package dev.bustling;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;

public final class PathSettings {
   private static boolean loaded;
   private static double value = 1.0;

   private PathSettings() {
   }

   private static Path file() {
      return ToolConfig.file().resolveSibling("bustling-path-step.txt");
   }

   public static double get() {
      if (!loaded) {
         loaded = true;

         try {
            if (Files.isRegularFile(file())) {
               value = DiffuserData.clamp(Double.parseDouble(Files.readString(file()).trim()), 0.0, 2.0, 1.0);
            }
         } catch (NumberFormatException | IOException var0) {
         }
      }

      return value;
   }

   public static void set(double var0) {
      value = DiffuserData.clamp(var0, 0.0, 2.0, 1.0);
      loaded = true;

      try {
         Files.createDirectories(file().getParent());
         Files.writeString(file(), Double.toString(value));
      } catch (IOException var3) {
         System.getLogger("Bustling").log(Level.WARNING, "Could not save path step height", var3);
      }
   }
}
