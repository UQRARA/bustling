package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;

final class CrowdSyncCodec {
   private static final int HURT = 1;
   private static final int AGGRO = 2;
   private static final int TARGET = 4;
   private static final int WIDE = 8;
   private static final int NEXT = 16;
   private static final int RAW_SPEED = 32;
   private static final int LEVEL_Y = 64;
   private static final int PANIC = 128;
   private static final int SCALE = 256;
   private static final double YAW_STEP = 0.02454369260617026;

   private static CrowdSyncCodec.Anchor anchor(List<LayoutPayloads.SyncActor> var0) {
      LayoutPayloads.SyncActor var1 = (LayoutPayloads.SyncActor)Compat1201.first(var0);
      return new CrowdSyncCodec.Anchor((int)Math.floor(var1.x()), (int)Math.floor(var1.y()), (int)Math.floor(var1.z()));
   }

   private static long offset(double var0, int var2) {
      return Math.round((var0 - var2) * 256.0);
   }

   private static boolean fits(double var0, int var2) {
      long var3 = offset(var0, var2);
      return Double.isFinite(var0) && var3 >= -32768L && var3 <= 32767L;
   }

   private static int flags(LayoutPayloads.SyncActor var0, int var1, CrowdSyncCodec.Anchor var2) {
      int var3 = (var0.hurt() ? 1 : 0) | (var0.aggro() ? 2 : 0);
      if (var0.panic()) {
         var3 |= 128;
      }

      if (var0.aggroTarget() >= 0) {
         var3 |= 4;
      }

      if (var0.index() == var1 + 1) {
         var3 |= 16;
      }

      if (!fits(var0.x(), var2.x) || !fits(var0.y(), var2.y) || !fits(var0.z(), var2.z)) {
         var3 |= 8;
      } else if (offset(var0.y(), var2.y) == 0L) {
         var3 |= 64;
      }

      if (!(var0.speed() >= 0.0F) || !(var0.speed() <= 7.96875F)) {
         var3 |= 32;
      }

      return var3;
   }

   static int actorSectionBytes(List<LayoutPayloads.SyncActor> var0) {
      if (var0.isEmpty()) {
         return 0;
      } else {
         CrowdSyncCodec.Anchor var1 = anchor(var0);
         int var2 = 12;
         int var3 = -1;

         for (LayoutPayloads.SyncActor var4 : var0) {
            int var6 = flags(var4, var3, var1);
            var2 += 2 + ((var6 & 8) != 0 ? 24 : 6) + ((var6 & 32) != 0 ? 4 : 1);
            if ((var6 & 64) != 0) {
               var2 -= 2;
            }

            if ((var6 & 16) == 0) {
               var2 += CrowdWireSize.varIntSize(var4.index());
            }

            if ((var6 & 4) != 0) {
               var2 += CrowdWireSize.varIntSize(var4.aggroTarget());
            }

            var3 = var4.index();
         }

         return var2;
      }
   }

   static void write(FriendlyByteBuf var0, LayoutPayloads.CrowdComputeSync var1) {
      var0.writeUtf(var1.dim(), 128);
      var0.writeUtf(var1.emitterId(), 160);
      var0.writeVarInt(var1.totalCount());
      var0.writeVarLong(var1.worldDay());
      var0.writeBoolean(var1.full());
      var0.writeVarInt(var1.actors().size());
      if (!var1.actors().isEmpty()) {
         CrowdSyncCodec.Anchor var2 = anchor(var1.actors());
         var0.writeInt(var2.x);
         var0.writeInt(var2.y);
         var0.writeInt(var2.z);
         int var3 = -1;

         for (LayoutPayloads.SyncActor var4 : var1.actors()) {
            int var6 = flags(var4, var3, var2);
            var0.writeByte(var6);
            if ((var6 & 16) == 0) {
               var0.writeVarInt(var4.index());
            }

            if ((var6 & 8) != 0) {
               var0.writeDouble(var4.x());
               var0.writeDouble(var4.y());
               var0.writeDouble(var4.z());
            } else {
               var0.writeShort((int)offset(var4.x(), var2.x));
               if ((var6 & 64) == 0) {
                  var0.writeShort((int)offset(var4.y(), var2.y));
               }

               var0.writeShort((int)offset(var4.z(), var2.z));
            }

            var0.writeByte((int)Math.round(var4.yaw() / 0.02454369260617026));
            if ((var6 & 32) != 0) {
               var0.writeFloat(var4.speed());
            } else {
               var0.writeByte(Math.round(var4.speed() * 32.0F));
            }

            if ((var6 & 4) != 0) {
               var0.writeVarInt(var4.aggroTarget());
            }

            var3 = var4.index();
         }
      }

      var0.writeVarInt(var1.deaths().size());

      for (LayoutPayloads.SyncDeath var7 : var1.deaths()) {
         var0.writeVarInt(var7.index());
         var0.writeDouble(var7.x());
         var0.writeDouble(var7.y());
         var0.writeDouble(var7.z());
      }
   }

   private static int count(FriendlyByteBuf var0) {
      int var1 = var0.readVarInt();
      if (var1 >= 0 && var1 <= 20000) {
         return var1;
      } else {
         throw new IllegalArgumentException("Invalid crowd roster size " + var1);
      }
   }

   static LayoutPayloads.CrowdComputeSync read(FriendlyByteBuf var0) {
      String var1 = var0.readUtf(128);
      String var2 = var0.readUtf(160);
      int var3 = var0.readVarInt();
      long var4 = var0.readVarLong();
      boolean var6 = var0.readBoolean();
      int var7 = count(var0);
      ArrayList var8 = new ArrayList(var7);
      if (var7 > 0) {
         CrowdSyncCodec.Anchor var9 = new CrowdSyncCodec.Anchor(var0.readInt(), var0.readInt(), var0.readInt());
         int var10 = -1;

         for (int var11 = 0; var11 < var7; var11++) {
            short var12 = var0.readUnsignedByte();
            int var13 = (var12 & 16) != 0 ? var10 + 1 : var0.readVarInt();
            boolean var14 = (var12 & 8) != 0;
            double var15 = var14 ? var0.readDouble() : var9.x + var0.readShort() / 256.0;
            double var17 = var14 ? var0.readDouble() : var9.y + ((var12 & 64) == 0 ? var0.readShort() / 256.0 : 0.0);
            double var19 = var14 ? var0.readDouble() : var9.z + var0.readShort() / 256.0;
            float var21 = (float)(var0.readByte() * 0.02454369260617026);
            float var22 = (var12 & 32) != 0 ? var0.readFloat() : var0.readUnsignedByte() / 32.0F;
            int var23 = (var12 & 4) != 0 ? var0.readVarInt() : -1;
            var8.add(new LayoutPayloads.SyncActor(var13, var15, var17, var19, var21, var22, (var12 & 1) != 0, (var12 & 2) != 0, var23, (var12 & 128) != 0));
            var10 = var13;
         }
      }

      int var24 = count(var0);
      ArrayList var25 = new ArrayList(var24);

      for (int var26 = 0; var26 < var24; var26++) {
         var25.add(new LayoutPayloads.SyncDeath(var0.readVarInt(), var0.readDouble(), var0.readDouble(), var0.readDouble()));
      }

      return new LayoutPayloads.CrowdComputeSync(var1, var2, var3, var4, var6, var8, var25);
   }

   private record Anchor(int x, int y, int z) {
   }
}
