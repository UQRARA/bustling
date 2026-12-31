package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;

public record EditPayload(String json) implements ForgePackets.Payload {
   public static final ForgePackets.Type<EditPayload> TYPE = new ForgePackets.Type<>(EditPayload.class, Compat1201.rl("bustling", "edit"));
   public static final ForgePackets.Codec<FriendlyByteBuf, EditPayload> CODEC = ForgePackets.Codec.of(
      (var0, var1) -> var0.writeUtf(var1.json == null ? "" : var1.json, 1048576),
      var0 -> new EditPayload(var0.readUtf(1048576))
   );

   @Override
   public ForgePackets.Type<EditPayload> type() {
      return TYPE;
   }
}
