package dev.bustling;

import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

final class ForgePackets {
    private static final String VERSION = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(new ResourceLocation("bustling", "layouts"))
            .networkProtocolVersion(() -> VERSION)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(VERSION))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(VERSION))
            .simpleChannel();
    private static final Registrar REGISTRATION = new Registrar();

    private ForgePackets() {}

    interface Payload { Type<? extends Payload> type(); }

    record Type<T extends Payload>(Class<T> javaType, ResourceLocation id) {}

    record Codec<B extends FriendlyByteBuf, T>(BiConsumer<B, T> writer, Function<B, T> reader) {
        static <B extends FriendlyByteBuf, T> Codec<B, T> of(BiConsumer<B, T> writer, Function<B, T> reader) {
            return new Codec<>(writer, reader);
        }
    }

    record Context(NetworkEvent.Context forge) {
        void enqueueWork(Runnable work) { forge.enqueueWork(work); }
        net.minecraft.world.entity.player.Player player() { return forge.getSender(); }
    }

    static final class Registrar {
        private int next;

        <T extends Payload> void playToClient(Type<T> type, Codec<FriendlyByteBuf, T> codec, BiConsumer<T, Context> consumer) {
            register(type, codec, consumer, NetworkDirection.PLAY_TO_CLIENT);
        }

        <T extends Payload> void playToServer(Type<T> type, Codec<FriendlyByteBuf, T> codec, BiConsumer<T, Context> consumer) {
            register(type, codec, consumer, NetworkDirection.PLAY_TO_SERVER);
        }

        private <T extends Payload> void register(Type<T> type, Codec<FriendlyByteBuf, T> codec,
                                                  BiConsumer<T, Context> consumer, NetworkDirection direction) {
            CHANNEL.messageBuilder(type.javaType(), next++, direction)
                    .encoder((message, buffer) -> codec.writer().accept(buffer, message))
                    .decoder(codec.reader())
                    .consumerNetworkThread((message, context) -> {
                        var forge = context.get();
                        consumer.accept(message, new Context(forge));
                        forge.setPacketHandled(true);
                    })
                    .add();
        }
    }

    static Registrar registration() { return REGISTRATION; }
    static boolean remote(Connection connection) { return connection != null && CHANNEL.isRemotePresent(connection); }
    static boolean hasChannel(ServerPlayer player, Type<?> type) { return player != null && player.connection != null && remote(player.connection.connection); }
    static boolean hasClientChannel(Type<?> type) { return ClientChannel.present(); }
    static boolean hasClientChannel() { return ClientChannel.present(); }
    static void sendToPlayer(ServerPlayer player, Payload packet, Payload... extra) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
        if (extra != null) for (Payload p : extra) CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), p);
    }
    static void sendToServer(Payload packet, Payload... extra) {
        CHANNEL.sendToServer(packet);
        if (extra != null) for (Payload p : extra) CHANNEL.sendToServer(p);
    }

    static final class ClientChannel {
        static boolean present() {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            return mc != null && mc.getConnection() != null && remote(mc.getConnection().getConnection());
        }
    }
}
