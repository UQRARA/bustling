package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;
import dev.bustling.ForgePackets.Codec;
import dev.bustling.ForgePackets.Payload;
import dev.bustling.ForgePackets.Type;
import net.minecraft.resources.ResourceLocation;

public record EditPayload(String json) implements Payload {
   public static final Type<EditPayload> TYPE = new Type<>(EditPayload.class, new ResourceLocation("bustling", "edit"));
   public static final Codec<FriendlyByteBuf, EditPayload> CODEC = Codec.of(
      (var0, var1) -> var0.writeUtf(var1.json == null ? "" : var1.json, 1048576), var0 -> new EditPayload(var0.readUtf(1048576))
   );

   public Type<? extends Payload> type() {
      return TYPE;
   }
}
