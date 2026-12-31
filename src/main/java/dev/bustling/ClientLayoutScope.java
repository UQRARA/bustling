package dev.bustling;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

final class ClientLayoutScope {
   private ClientLayoutScope() {
   }

   static Path file(Path var0, Path var1, String var2) {
      String var3;
      if (var1 != null) {
         var3 = "singleplayer:" + var1.toAbsolutePath().normalize();
      } else {
         if (var2 == null || var2.isBlank()) {
            return null;
         }

         var3 = "multiplayer:" + var2.strip().toLowerCase(Locale.ROOT);
      }

      try {
         String var4 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(var3.getBytes(StandardCharsets.UTF_8)));
         return var0.resolve("worlds").resolve(var4).resolve("data.json");
      } catch (NoSuchAlgorithmException var5) {
         throw new AssertionError(var5);
      }
   }
}
