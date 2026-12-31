package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;

public record SyncPayload(String json) implements ForgePackets.Payload {
   public static final ForgePackets.Type<SyncPayload> TYPE = new ForgePackets.Type<>(SyncPayload.class, Compat1201.rl("bustling", "sync"));
   public static final ForgePackets.Codec<FriendlyByteBuf, SyncPayload> CODEC = ForgePackets.Codec.of(
      (var0, var1) -> var0.writeUtf(var1.json == null ? "" : var1.json, 1048576),
      var0 -> new SyncPayload(var0.readUtf(1048576))
   );

   @Override
   public ForgePackets.Type<SyncPayload> type() {
      return TYPE;
   }
}
