package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;
import dev.bustling.ForgePackets.Codec;
import dev.bustling.ForgePackets.Type;
import dev.bustling.ForgePackets.Payload;
import net.minecraft.resources.ResourceLocation;
import dev.bustling.ForgePackets.Registrar;

public record DiffuserPowerPayload(String deviceId, boolean powered) implements Payload {
    public static final Type<DiffuserPowerPayload> TYPE = new Type<>(DiffuserPowerPayload.class, new ResourceLocation("bustling", "diffuser_power"));
    public static final Codec<FriendlyByteBuf, DiffuserPowerPayload> CODEC = Codec.of(
            (buffer, packet) -> { buffer.writeUtf(packet.deviceId()); buffer.writeBoolean(packet.powered()); },
            buffer -> new DiffuserPowerPayload(buffer.readUtf(), buffer.readBoolean()));

    public static void register(Registrar event) {
        event.playToClient(TYPE, CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyDevicePower(payload.deviceId(), payload.powered())));
    }

    @Override public Type<DiffuserPowerPayload> type() { return TYPE; }
}
