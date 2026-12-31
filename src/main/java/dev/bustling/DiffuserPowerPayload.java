package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;

public record DiffuserPowerPayload(String deviceId, boolean powered, int power) implements ForgePackets.Payload {
    public DiffuserPowerPayload(String deviceId, boolean powered) {
        this(deviceId, powered, powered ? 15 : 0);
    }

    public static final ForgePackets.Type<DiffuserPowerPayload> TYPE = new ForgePackets.Type<>(
            DiffuserPowerPayload.class, Compat1201.rl("bustling", "diffuser_power"));

    public static final ForgePackets.Codec<FriendlyByteBuf, DiffuserPowerPayload> CODEC = ForgePackets.Codec.of(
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

    public static void register(ForgePackets.Registrar registrar) {
        registrar.playToClient(TYPE, CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyDevicePower(
                        payload.deviceId(), payload.powered(), payload.power())));
    }

    @Override
    public ForgePackets.Type<DiffuserPowerPayload> type() {
        return TYPE;
    }
}
