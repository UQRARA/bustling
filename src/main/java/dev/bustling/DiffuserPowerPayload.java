package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;

public record DiffuserPowerPayload(String deviceId, boolean powered, int power) implements FabricPackets.Payload {
    public DiffuserPowerPayload(String deviceId, boolean powered) {
        this(deviceId, powered, powered ? 15 : 0);
    }

    public static final FabricPackets.Type<DiffuserPowerPayload> TYPE = new FabricPackets.Type<>(
            DiffuserPowerPayload.class, Compat1201.rl("bustling", "diffuser_power"));

    public static final FabricPackets.Codec<FriendlyByteBuf, DiffuserPowerPayload> CODEC = FabricPackets.Codec.of(
            (buffer, packet) -> {
                buffer.writeUtf(packet.deviceId());
                buffer.writeBoolean(packet.powered());
                buffer.writeVarInt(Compat1201.clamp(packet.power(), 0, 15));
            },
            buffer -> {
                String id = buffer.readUtf();
                boolean powered = buffer.readBoolean();
                int power = buffer.isReadable() ? Compat1201.clamp(buffer.readVarInt(), 0, 15) : (powered ? 15 : 0);
                return new DiffuserPowerPayload(id, powered, power);
            });

    public static void register(FabricPackets.Registrar registrar) {
        registrar.playToClient(TYPE, CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyDevicePower(
                        payload.deviceId(), payload.powered(), payload.power())));
    }

    @Override
    public FabricPackets.Type<DiffuserPowerPayload> type() {
        return TYPE;
    }
}
