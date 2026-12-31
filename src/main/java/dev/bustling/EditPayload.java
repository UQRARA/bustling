package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;

public record EditPayload(String json) implements FabricPackets.Payload {
   public static final FabricPackets.Type<EditPayload> TYPE = new FabricPackets.Type<>(EditPayload.class, Compat1201.rl("bustling", "edit"));
   public static final FabricPackets.Codec<FriendlyByteBuf, EditPayload> CODEC = FabricPackets.Codec.of(
      (var0, var1) -> var0.writeUtf(var1.json == null ? "" : var1.json, 1048576),
      var0 -> new EditPayload(var0.readUtf(1048576))
   );

   @Override
   public FabricPackets.Type<EditPayload> type() {
      return TYPE;
   }
}
