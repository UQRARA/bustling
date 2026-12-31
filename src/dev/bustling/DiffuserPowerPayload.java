package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record DiffuserPowerPayload(String deviceId, boolean powered, int power) implements CustomPacketPayload {
    public DiffuserPowerPayload(String deviceId, boolean powered) {
        this(deviceId, powered, powered ? 15 : 0);
    }

    public static final Type<DiffuserPowerPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("bustling", "diffuser_power"));

    public static final StreamCodec<FriendlyByteBuf, DiffuserPowerPayload> CODEC = StreamCodec.of(
            (buffer, packet) -> {
                buffer.writeUtf(packet.deviceId());
                buffer.writeBoolean(packet.powered());
                buffer.writeVarInt(Math.clamp(packet.power(), 0, 15));
            },
            buffer -> {
                String id = buffer.readUtf();
                boolean powered = buffer.readBoolean();
                int power = buffer.isReadable() ? Math.clamp(buffer.readVarInt(), 0, 15) : (powered ? 15 : 0);
                return new DiffuserPowerPayload(id, powered, power);
            });

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE, CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyDevicePower(
                        payload.deviceId(), payload.powered(), payload.power())));
    }

    @Override
    public Type<DiffuserPowerPayload> type() {
        return TYPE;
    }
}
