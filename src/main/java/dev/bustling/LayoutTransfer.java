package dev.bustling;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class LayoutTransfer {
   static final int PART_BYTES = 24576;
   static final int SYNC_BYTES = 33554432;
   static final int EDIT_BYTES = 4194304;
   static final int LEGACY_CHARACTERS = 1048576;
   static final long TIMEOUT = 10000000000L;

   private LayoutTransfer() {
   }

   static List<LayoutTransfer.Part> split(String var0, int var1) {
      byte[] var2 = var0.getBytes(StandardCharsets.UTF_8);
      if (var2.length != 0 && var2.length <= var1) {
         int var3 = (var2.length + 24576 - 1) / 24576;
         ArrayList var4 = new ArrayList(var3);

         for (int var5 = 0; var5 < var2.length; var5 += 24576) {
            var4.add(new LayoutTransfer.Part(var4.size(), var3, Arrays.copyOfRange(var2, var5, Math.min(var2.length, var5 + 24576))));
         }

         return var4;
      } else {
         throw new IllegalArgumentException("Layout data exceeds the transfer limit");
      }
   }

   static final class Assembly {
      private ByteArrayOutputStream bytes;
      private int next;
      private int total;
      private long expiresAt;

      String append(LayoutTransfer.Part var1, long var2, int var4) {
         if (var1.index() == 0) {
            this.clear();
            if (var1.total() < 1 || var1.total() > (var4 + 24576 - 1) / 24576) {
               return null;
            }

            this.total = var1.total();
            this.bytes = new ByteArrayOutputStream();
         }

         if (this.bytes != null
            && var1.index() == this.next
            && var1.total() == this.total
            && (this.next <= 0 || var2 - this.expiresAt < 0L)
            && var1.bytes().length != 0
            && var1.bytes().length <= 24576
            && (var1.index() >= this.total - 1 || var1.bytes().length == 24576)
            && this.bytes.size() + var1.bytes().length <= var4) {
            this.bytes.writeBytes(var1.bytes());
            this.expiresAt = var2 + 10000000000L;
            if (++this.next != this.total) {
               return null;
            } else {
               String var5 = this.bytes.toString(StandardCharsets.UTF_8);
               this.clear();
               return var5;
            }
         } else {
            this.clear();
            return null;
         }
      }

      boolean expired(long var1) {
         return this.bytes == null || var1 - this.expiresAt >= 0L;
      }

      void clear() {
         this.bytes = null;
         this.next = this.total = 0;
         this.expiresAt = 0L;
      }
   }

   record Part(int index, int total, byte[] bytes) {
   }
}
