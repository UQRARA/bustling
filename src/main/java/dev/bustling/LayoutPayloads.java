package dev.bustling;

import java.util.WeakHashMap;
import net.minecraft.network.FriendlyByteBuf;
import dev.bustling.ForgePackets.Codec;
import dev.bustling.ForgePackets.Type;
import dev.bustling.ForgePackets.Payload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import dev.bustling.ForgePackets.Registrar;

final class LayoutPayloads {
    private static final int MAX_ASSEMBLIES = 8;
    private static final WeakHashMap<ServerPlayer, LayoutTransfer.Assembly> EDITS = new WeakHashMap<>();

    private LayoutPayloads() {}

    static void register(Registrar event) {
        var registrar = event;
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyPart(payload.part())));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) receiveEdit(player, payload.part());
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

    record Sync(LayoutTransfer.Part part) implements Payload {
        static final Type<Sync> TYPE = new Type<>(Sync.class, new ResourceLocation("bustling", "layout_sync"));
        static final Codec<FriendlyByteBuf, Sync> CODEC = Codec.of(
                (buf, value) -> encode(buf, value.part), buf -> new Sync(decode(buf)));
        @Override public Type<Sync> type() { return TYPE; }
    }

    record Edit(LayoutTransfer.Part part) implements Payload {
        static final Type<Edit> TYPE = new Type<>(Edit.class, new ResourceLocation("bustling", "layout_edit"));
        static final Codec<FriendlyByteBuf, Edit> CODEC = Codec.of(
                (buf, value) -> encode(buf, value.part), buf -> new Edit(decode(buf)));
        @Override public Type<Edit> type() { return TYPE; }
    }
}
