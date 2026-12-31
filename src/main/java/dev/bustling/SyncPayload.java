package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;

public record SyncPayload(String json) implements FabricPackets.Payload {
   public static final FabricPackets.Type<SyncPayload> TYPE = new FabricPackets.Type<>(SyncPayload.class, Compat1201.rl("bustling", "sync"));
   public static final FabricPackets.Codec<FriendlyByteBuf, SyncPayload> CODEC = FabricPackets.Codec.of(
      (var0, var1) -> var0.writeUtf(var1.json == null ? "" : var1.json, 1048576),
      var0 -> new SyncPayload(var0.readUtf(1048576))
   );

   @Override
   public FabricPackets.Type<SyncPayload> type() {
      return TYPE;
   }
}
