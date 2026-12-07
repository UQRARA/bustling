package dev.bustling;

import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class LayoutPayloads {
    private static final int MAX_ASSEMBLIES = 8;
    private static final WeakHashMap<ServerPlayer, LayoutTransfer.Assembly> EDITS = new WeakHashMap<>();

    private LayoutPayloads() {}

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyPart(payload.part())));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) receiveEdit(player, payload.part());
        }));
        registrar.playToServer(DoorToggle.TYPE, DoorToggle.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) CrowdDoors.applyServer(player, payload.pos(), payload.open());
        }));
    }

    static void resetServer() { EDITS.clear(); }

    private static void receiveEdit(ServerPlayer player, LayoutTransfer.Part part) {
        long now = System.nanoTime();
        EDITS.values().removeIf(assembly -> assembly.expired(now));
        if (part.index() == 0) {
            if (!EDITS.containsKey(player) && EDITS.size() >= MAX_ASSEMBLIES) return;
            EDITS.put(player, new LayoutTransfer.Assembly());
        }
        var assembly = EDITS.get(player);
        if (assembly == null) return;
        String json = assembly.append(part, now, LayoutTransfer.EDIT_BYTES);
        if (assembly.expired(now)) EDITS.remove(player);
        if (json != null) ServerCrowdStore.handleClientEdit(json, player);
    }

    private static void encode(FriendlyByteBuf buf, LayoutTransfer.Part part) {
        buf.writeVarInt(part.index());
        buf.writeVarInt(part.total());
        buf.writeByteArray(part.bytes());
    }

    private static LayoutTransfer.Part decode(FriendlyByteBuf buf) {
        return new LayoutTransfer.Part(buf.readVarInt(), buf.readVarInt(), buf.readByteArray(LayoutTransfer.PART_BYTES));
    }

    record Sync(LayoutTransfer.Part part) implements CustomPacketPayload {
        static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "layout_sync"));
        static final StreamCodec<FriendlyByteBuf, Sync> CODEC = StreamCodec.of(
                (buf, value) -> encode(buf, value.part), buf -> new Sync(decode(buf)));
        @Override public Type<Sync> type() { return TYPE; }
    }

    record Edit(LayoutTransfer.Part part) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "layout_edit"));
        static final StreamCodec<FriendlyByteBuf, Edit> CODEC = StreamCodec.of(
                (buf, value) -> encode(buf, value.part), buf -> new Edit(decode(buf)));
        @Override public Type<Edit> type() { return TYPE; }
    }

    record DoorToggle(BlockPos pos, boolean open) implements CustomPacketPayload {
        static final Type<DoorToggle> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "door_toggle"));
        static final StreamCodec<FriendlyByteBuf, DoorToggle> CODEC = StreamCodec.of(
                (buf, value) -> { buf.writeBlockPos(value.pos); buf.writeBoolean(value.open); },
                buf -> new DoorToggle(buf.readBlockPos(), buf.readBoolean()));
        @Override public Type<DoorToggle> type() { return TYPE; }
    }
}
