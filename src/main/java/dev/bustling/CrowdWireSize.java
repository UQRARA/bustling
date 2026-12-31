package dev.bustling;

import io.netty.buffer.ByteBufUtil;

final class CrowdWireSize {
   private static final int SYNC_CHANNEL = utfBytes(LayoutPayloads.CrowdComputeSync.TYPE.id().toString());
   private static final int HIT_CHANNEL = utfBytes(LayoutPayloads.CrowdHitBroadcast.TYPE.id().toString());
   private static final int FX_CHANNEL = utfBytes(LayoutPayloads.CrowdGunFxBroadcast.TYPE.id().toString());

   private CrowdWireSize() {
   }

   static int varIntSize(int var0) {
      int var1 = var0;

      for (int var2 = 1; var2 < 5; var2++) {
         if ((var1 & -128) == 0) {
            return var2;
         }

         var1 >>>= 7;
      }

      return 5;
   }

   private static int varLongSize(long var0) {
      long var2 = var0;

      for (int var4 = 1; var4 < 10; var4++) {
         if ((var2 & -128L) == 0L) {
            return var4;
         }

         var2 >>>= 7;
      }

      return 10;
   }

   private static int utfBytes(String var0) {
      int var1 = ByteBufUtil.utf8Bytes(var0);
      return varIntSize(var1) + var1;
   }

   static int behaviorWireBytes(LayoutPayloads.BehaviorState var0) {
      return utfBytes(var0.type().id().toString()) + 1 + utfBytes(var0.rules());
   }

   static int syncPacketWireBytes(LayoutPayloads.CrowdComputeSync var0) {
      int var1 = SYNC_CHANNEL
         + utfBytes(var0.dim())
         + utfBytes(var0.emitterId())
         + varIntSize(var0.totalCount())
         + varLongSize(var0.worldDay())
         + varIntSize(var0.actors().size())
         + varIntSize(var0.deaths().size());
      var1 += 1 + CrowdSyncCodec.actorSectionBytes(var0.actors());

      for (LayoutPayloads.SyncDeath var2 : var0.deaths()) {
         var1 += varIntSize(var2.index()) + 24;
      }

      return var1;
   }

   static int hitBroadcastWireBytes(LayoutPayloads.CrowdHitBroadcast var0) {
      return HIT_CHANNEL
         + utfBytes(var0.dim())
         + utfBytes(var0.emitterId())
         + varIntSize(var0.actorIndex())
         + varIntSize(var0.attackerEntityId())
         + varIntSize(var0.partOrdinal())
         + 12
         + 2
         + 36;
   }

   static int gunFxBroadcastWireBytes(LayoutPayloads.CrowdGunFxBroadcast var0) {
      return FX_CHANNEL + utfBytes(var0.dim()) + utfBytes(var0.emitterId()) + varIntSize(var0.actorIndex()) + 24 + 1 + 8 + 1;
   }
}
