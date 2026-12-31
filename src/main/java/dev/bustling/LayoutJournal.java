package dev.bustling;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.function.Consumer;
import java.util.zip.CRC32;

final class LayoutJournal {
   private static final int HEADER_BYTES = 8;

   private LayoutJournal() {
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   static long append(Path var0, String var1) throws IOException {
      byte[] var2 = var1.getBytes(StandardCharsets.UTF_8);
      if (var2.length != 0 && var2.length <= 33554432) {
         ByteBuffer var3 = ByteBuffer.allocate(8).putInt(var2.length).putInt(checksum(var2)).flip();
         try (FileChannel var6 = FileChannel.open(var0, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            long var7 = var6.size();
            var6.position(var7);

            try {
               write(var6, var3);
               write(var6, ByteBuffer.wrap(var2));
               var6.force(false);
               return var6.position();
            } catch (IOException var20) {
               try {
                  var6.truncate(var7);
                  var6.force(false);
               } catch (IOException var19) {
                  var20.addSuppressed(var19);
               }

               throw var20;
            }
         }
      } else {
         throw new IOException("Layout change exceeds the journal limit");
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   static long replay(Path var0, Consumer<String> var1) throws IOException {
      if (Files.notExists(var0)) {
         return 0L;
      } else {
         long var2 = 0L;
         long var4;
         try (FileChannel var8 = FileChannel.open(var0, StandardOpenOption.READ)) {
            var4 = var8.size();

            for (ByteBuffer var9 = ByteBuffer.allocate(8); var4 - var2 >= 8L; var2 = var8.position()) {
               read(var8, var9.clear());
               var9.flip();
               int var10 = var9.getInt();
               int var11 = var9.getInt();
               if (var10 <= 0 || var10 > 33554432) {
                  throw new IOException("Invalid layout journal length");
               }

               if (var10 > var4 - var8.position()) {
                  break;
               }

               byte[] var12 = new byte[var10];
               read(var8, ByteBuffer.wrap(var12));
               if (var11 != checksum(var12)) {
                  throw new IOException("Invalid layout journal checksum");
               }

               var1.accept(new String(var12, StandardCharsets.UTF_8));
            }
         }

         if (var2 < var4) {
            try (FileChannel var35 = FileChannel.open(var0, StandardOpenOption.WRITE)) {
               var35.truncate(var2);
               var35.force(false);
            }
         }

         return var2;
      }
   }

   private static int checksum(byte[] var0) {
      CRC32 var1 = new CRC32();
      var1.update(var0);
      return (int)var1.getValue();
   }

   private static void read(FileChannel var0, ByteBuffer var1) throws IOException {
      while (var1.hasRemaining()) {
         if (var0.read(var1) < 0) {
            throw new EOFException();
         }
      }
   }

   private static void write(FileChannel var0, ByteBuffer var1) throws IOException {
      while (var1.hasRemaining()) {
         var0.write(var1);
      }
   }
}
