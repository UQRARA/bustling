package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;
import dev.bustling.FabricPackets.Codec;
import dev.bustling.FabricPackets.Type;
import dev.bustling.FabricPackets.Payload;
import net.minecraft.resources.ResourceLocation;
import dev.bustling.FabricPackets.Registrar;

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
