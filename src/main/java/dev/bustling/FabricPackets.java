package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

final class FabricPackets {
    private static final Registrar REGISTRATION = new Registrar();
    private static final List<Runnable> CLIENT_RECEIVERS = new ArrayList<>();

    private FabricPackets() {}

    interface Payload { Type<? extends Payload> type(); }
    record Type<T extends Payload>(Class<T> javaType, ResourceLocation id) {}

    record Codec<B extends FriendlyByteBuf, T>(BiConsumer<B, T> writer, Function<B, T> reader) {
        static <B extends FriendlyByteBuf, T> Codec<B, T> of(BiConsumer<B, T> writer, Function<B, T> reader) {
            return new Codec<>(writer, reader);
        }
    }

    record Context(Executor executor, ServerPlayer player) {
        void enqueueWork(Runnable work) { executor.execute(work); }
    }

    static final class Registrar {
        <T extends Payload> void playToClient(Type<T> type, Codec<FriendlyByteBuf, T> codec, BiConsumer<T, Context> receiver) {
            registerWriter(type, codec);
            CLIENT_RECEIVERS.add(() -> Client.register(type, codec, receiver));
        }

        <T extends Payload> void playToServer(Type<T> type, Codec<FriendlyByteBuf, T> codec, BiConsumer<T, Context> receiver) {
            registerWriter(type, codec);
            ServerPlayNetworking.registerGlobalReceiver(type.id(), (server, player, handler, buffer, response) ->
                    receiver.accept(codec.reader().apply(buffer), new Context(server, player)));
        }
    }

    private static final java.util.Map<ResourceLocation, BiConsumer<FriendlyByteBuf, Payload>> WRITERS = new java.util.HashMap<>();

    private static <T extends Payload> void registerWriter(Type<T> type, Codec<FriendlyByteBuf, T> codec) {
        WRITERS.put(type.id(), (buffer, payload) -> codec.writer().accept(buffer, type.javaType().cast(payload)));
    }

    static Registrar registration() { return REGISTRATION; }
    static boolean canSend(ServerPlayer player, Type<?> type) {
        return player.connection != null && ServerPlayNetworking.canSend(player, type.id());
    }

    static void sendToPlayer(ServerPlayer player, Payload packet) {
        if (canSend(player, packet.type())) ServerPlayNetworking.send(player, packet.type().id(), encode(packet));
    }

    private static FriendlyByteBuf encode(Payload packet) {
        var buffer = PacketByteBufs.create();
        WRITERS.get(packet.type().id()).accept(buffer, packet);
        return buffer;
    }

    static final class Client {
        private Client() {}

        static void install() {
            CLIENT_RECEIVERS.forEach(Runnable::run);
            CLIENT_RECEIVERS.clear();
        }

        static boolean canSend(Type<?> type) { return ClientPlayNetworking.canSend(type.id()); }

        static void send(Payload packet) {
            if (canSend(packet.type())) ClientPlayNetworking.send(packet.type().id(), encode(packet));
        }

        private static <T extends Payload> void register(Type<T> type, Codec<FriendlyByteBuf, T> codec,
                                                        BiConsumer<T, Context> receiver) {
            ClientPlayNetworking.registerGlobalReceiver(type.id(), (client, handler, buffer, response) ->
                    receiver.accept(codec.reader().apply(buffer), new Context(client, null)));
        }
    }
}
