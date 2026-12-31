package dev.bustling;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Client-to-server armed dispatch order issued by middle-clicking with the District Tool.
 * Pure common/server-safe class (zero client imports).
 */
public record DistrictDispatchPayload(
        byte mode,
        String dim,
        double x,
        double y,
        double z,
        float faceYaw,
        int targetEntityId
) implements CustomPacketPayload {
    public static final byte MODE_CLEAR = 0;
    public static final byte MODE_RALLY = 1;
    public static final byte MODE_ATTACK = 2;

    public static final Type<DistrictDispatchPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("bustling", "district_dispatch"));

    public static final StreamCodec<FriendlyByteBuf, DistrictDispatchPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeByte(p.mode());
                buf.writeUtf(p.dim() == null ? "" : p.dim(), 128);
                buf.writeDouble(p.x());
                buf.writeDouble(p.y());
                buf.writeDouble(p.z());
                buf.writeFloat(p.faceYaw());
                buf.writeVarInt(p.targetEntityId());
            },
            buf -> new DistrictDispatchPayload(
                    buf.readByte(),
                    buf.readUtf(128),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readFloat(),
                    buf.readVarInt()));

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToServer(TYPE, CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer sp) {
                        ServerCrowdCompute.handleDistrictDispatch(sp, payload);
                    }
                }));
    }

    @Override
    public Type<DistrictDispatchPayload> type() {
        return TYPE;
    }
}
