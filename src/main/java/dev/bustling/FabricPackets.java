package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

final class FabricPackets {
    private static final Registrar REGISTRATION = new Registrar();
    private static final List<Runnable> CLIENT_RECEIVERS = new ArrayList<>();
    private static final Map<ResourceLocation, BiConsumer<FriendlyByteBuf, Payload>> WRITERS = new HashMap<>();
    private static final Object FEATURE_LOCK = new Object();
    private static final Map<ServerGamePacketListenerImpl, FeatureState> PLAYER_FEATURES = new IdentityHashMap<>();
    private static final Map<ServerGamePacketListenerImpl, Boolean> PENDING_ANNOUNCE = new IdentityHashMap<>();

    private static final class FeatureState {
        int announcedMask;
        int knownFlags;

        FeatureState(int announcedMask, int knownFlags) {
            this.announcedMask = announcedMask;
            this.knownFlags = knownFlags;
        }
    }

    private FabricPackets() {}

    static final ResourceLocation FEATURES = Compat1201.rl("bustling", "capabilities_v1");
    private static final int POWER = 1, COMPUTE = 2;

    static boolean isFeatureChannel(ResourceLocation channel) {
        return FEATURES.equals(channel)
                || DiffuserPowerPayload.TYPE.id().equals(channel)
                || LayoutPayloads.ServerComputeState.TYPE.id().equals(channel)
                || LayoutPayloads.CrowdComputeSync.TYPE.id().equals(channel);
    }

    static boolean affectsFeatures(List<ResourceLocation> channels) {
        if (channels == null || channels.isEmpty()) return false;
        for (ResourceLocation channel : channels) {
            if (isFeatureChannel(channel)) return true;
        }
        return false;
    }

    /** Safe to call during ServerPlayNetworkAddon construction: never touches canSend/getAddon. */
    static void markChannelChange(ServerGamePacketListenerImpl handler, boolean forceFeatures) {
        if (handler == null) return;
        synchronized (FEATURE_LOCK) {
            Boolean existing = PENDING_ANNOUNCE.get(handler);
            PENDING_ANNOUNCE.put(handler, Boolean.TRUE.equals(existing) || forceFeatures);
        }
    }

    static void onPlayerJoin(ServerPlayer player) {
        if (player == null || player.connection == null) return;
        ServerGamePacketListenerImpl handler = player.connection;
        synchronized (FEATURE_LOCK) {
            PENDING_ANNOUNCE.remove(handler);
        }
        int flags = computeFlags(player);
        boolean sent = sendFeatures(player, flags);
        synchronized (FEATURE_LOCK) {
            PLAYER_FEATURES.put(handler, new FeatureState(sent ? flags : -1, flags));
        }
    }

    static void onPlayerDisconnect(ServerGamePacketListenerImpl handler) {
        if (handler == null) return;
        synchronized (FEATURE_LOCK) {
            PENDING_ANNOUNCE.remove(handler);
            PLAYER_FEATURES.remove(handler);
        }
    }

    static void onServerStopped() {
        synchronized (FEATURE_LOCK) {
            PENDING_ANNOUNCE.clear();
            PLAYER_FEATURES.clear();
        }
    }

    static void flushPending(MinecraftServer server) {
        if (server == null) return;
        List<Map.Entry<ServerGamePacketListenerImpl, Boolean>> batch;
        synchronized (FEATURE_LOCK) {
            if (PENDING_ANNOUNCE.isEmpty()) return;
            batch = new ArrayList<>(PENDING_ANNOUNCE.entrySet());
            PENDING_ANNOUNCE.clear();
        }
        for (var entry : batch) {
            ServerGamePacketListenerImpl handler = entry.getKey();
            boolean forceFeatures = Boolean.TRUE.equals(entry.getValue());
            FeatureState state;
            synchronized (FEATURE_LOCK) {
                state = PLAYER_FEATURES.get(handler);
            }
            if (state == null) continue;
            ServerPlayer player = handler.getPlayer();
            if (player == null || player.connection != handler || player.hasDisconnected()
                    || server.getPlayerList().getPlayer(player.getUUID()) != player) {
                onPlayerDisconnect(handler);
                continue;
            }
            int nextFlags = computeFlags(player);
            boolean canSendFeatures = ServerPlayNetworking.canSend(player, FEATURES);
            int prevAnnounced = state.announcedMask;
            int prevKnown = state.knownFlags;
            if (!canSendFeatures) {
                state.announcedMask = -1;
            } else if (forceFeatures || prevAnnounced != nextFlags) {
                if (sendFeatures(player, nextFlags)) {
                    state.announcedMask = nextFlags;
                }
            }
            state.knownFlags = nextFlags;
            if ((nextFlags & POWER) != 0 && (prevKnown & POWER) == 0) {
                BustlingNet.sendAllDevicePowers(player);
            }
            if ((nextFlags & COMPUTE) != (prevKnown & COMPUTE)) {
                ServerCrowdCompute.onPlayerLoggedIn(player);
            }
        }
    }

    private static int computeFlags(ServerPlayer player) {
        int flags = canSend(player, DiffuserPowerPayload.TYPE) ? POWER : 0;
        if (canSend(player, LayoutPayloads.ServerComputeState.TYPE)
                && canSend(player, LayoutPayloads.CrowdComputeSync.TYPE)) flags |= COMPUTE;
        return flags;
    }

    private static boolean sendFeatures(ServerPlayer player, int flags) {
        if (player == null || player.connection == null || !ServerPlayNetworking.canSend(player, FEATURES)) return false;
        FriendlyByteBuf out = PacketByteBufs.create();
        out.writeByte(flags);
        ServerPlayNetworking.send(player, FEATURES, out);
        return true;
    }

    static void announce(ServerPlayer player) {
        if (player == null || player.connection == null) return;
        sendFeatures(player, computeFlags(player));
    }

    interface Payload { Type<? extends Payload> type(); }
    record Type<T extends Payload>(Class<T> javaType, ResourceLocation id) {}

    record Codec<B extends FriendlyByteBuf, T>(BiConsumer<B, T> writer, Function<B, T> reader) {
        static <B extends FriendlyByteBuf, T> Codec<B, T> of(BiConsumer<B, T> writer, Function<B, T> reader) {
            return new Codec<>(writer, reader);
        }
    }

    record Context(Executor executor, net.minecraft.world.entity.player.Player player) {
        void enqueueWork(Runnable work) { executor.execute(work); }
    }

    static final class Registrar {
        <T extends Payload> void playToClient(Type<T> type, Codec<FriendlyByteBuf, T> codec, BiConsumer<T, Context> receiver) {
            registerWriter(type, codec);
            CLIENT_RECEIVERS.add(() -> Client.register(type, codec, receiver));
        }

        <T extends Payload> void playToServer(Type<T> type, Codec<FriendlyByteBuf, T> codec, BiConsumer<T, Context> receiver) {
            registerWriter(type, codec);
            ServerPlayNetworking.registerGlobalReceiver(type.id(), (server, player, handler, buffer, response) -> {
                T decoded = codec.reader().apply(buffer);
                receiver.accept(decoded, new Context(server, player));
            });
        }
    }

    private static <T extends Payload> void registerWriter(Type<T> type, Codec<FriendlyByteBuf, T> codec) {
        WRITERS.put(type.id(), (buffer, payload) -> codec.writer().accept(buffer, type.javaType().cast(payload)));
    }

    static Registrar registration() { return REGISTRATION; }

    static boolean canSend(ServerPlayer player, Type<?> type) {
        return player != null && player.connection != null && ServerPlayNetworking.canSend(player, type.id());
    }

    static boolean hasChannel(ServerPlayer player, Type<?> type) {
        return canSend(player, type);
    }

    static boolean hasClientChannel(Type<?> type) {
        return Client.canSend(type);
    }

    static boolean hasClientChannel() {
        return Client.canSend(LayoutPayloads.Edit.TYPE) || Client.canSend(EditPayload.TYPE);
    }

    static void sendToPlayer(ServerPlayer player, Payload packet, Payload... extra) {
        if (canSend(player, packet.type())) {
            ServerPlayNetworking.send(player, packet.type().id(), encode(packet));
        }
        if (extra != null) {
            for (Payload p : extra) {
                if (canSend(player, p.type())) {
                    ServerPlayNetworking.send(player, p.type().id(), encode(p));
                }
            }
        }
    }

    static void sendToServer(Payload packet, Payload... extra) {
        Client.send(packet);
        if (extra != null) {
            for (Payload p : extra) Client.send(p);
        }
    }

    private static FriendlyByteBuf encode(Payload packet) {
        var buffer = PacketByteBufs.create();
        WRITERS.get(packet.type().id()).accept(buffer, packet);
        return buffer;
    }

    static final class Client {
        private Client() {}

        private static net.minecraft.client.multiplayer.ClientPacketListener peer;
        private static int flags;
        private static boolean explicit;

        static void clearFeatures() { peer = null; flags = 0; explicit = false; }

        static void noteCompute(net.minecraft.client.multiplayer.ClientPacketListener connection) {
            if (connection == null || (connection == peer && explicit)) return;
            if (connection != peer) {
                peer = connection;
                flags = COMPUTE | POWER;
                explicit = false;
            } else {
                flags |= COMPUTE | POWER;
            }
        }

        static void notePower(net.minecraft.client.multiplayer.ClientPacketListener connection) {
            if (connection == null || (connection == peer && explicit)) return;
            if (connection != peer) {
                peer = connection;
                flags = POWER;
                explicit = false;
            } else {
                flags |= POWER;
            }
        }

        static boolean computeAvailable(net.minecraft.client.multiplayer.ClientPacketListener connection) {
            return connection != null && connection == peer && (flags & COMPUTE) != 0;
        }

        static boolean powerAvailable(net.minecraft.client.multiplayer.ClientPacketListener connection) {
            return connection != null && connection == peer && (flags & POWER) != 0;
        }

        static void install() {
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
                    FEATURES, (client, handler, buf, response) -> {
                        if (buf.readableBytes() != 1) return;
                        int mask = buf.readUnsignedByte();
                        client.execute(() -> {
                            if (client.getConnection() != handler) return;
                            peer = handler;
                            flags = mask & (POWER | COMPUTE);
                            explicit = true;
                        });
                    });
            CLIENT_RECEIVERS.forEach(Runnable::run);
            CLIENT_RECEIVERS.clear();
        }

        static boolean canSend(Type<?> type) {
            return net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(type.id());
        }

        static boolean send(Payload packet) {
            if (!canSend(packet.type())) return false;
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(packet.type().id(), encode(packet));
            return true;
        }

        private static <T extends Payload> void register(Type<T> type, Codec<FriendlyByteBuf, T> codec,
                                                         BiConsumer<T, Context> receiver) {
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
                    type.id(), (client, handler, buffer, response) -> {
                        T decoded = codec.reader().apply(buffer);
                        receiver.accept(decoded, new Context(client, null));
                    });
        }
    }
}
