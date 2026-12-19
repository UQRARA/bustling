package dev.bustling;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

final class CommonInit {
    private CommonInit() {}

    static void init() {
        var packets = FabricPackets.registration();
        packets.playToClient(SyncPayload.TYPE, SyncPayload.CODEC,
                (packet, context) -> context.enqueueWork(() -> ClientCrowdStore.applyJson(packet.json())));
        packets.playToServer(EditPayload.TYPE, EditPayload.CODEC,
                (packet, context) -> context.enqueueWork(() -> ServerCrowdStore.handleClientEdit(packet.json(), context.player())));
        SkinPackNetwork.init();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            Bustling.setServer(server);
            ServerCrowdCompute.onServerStarting(server);
            YsmModelImports.prepare(server);
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ServerCrowdStore.load();
            Bustling.LOGGER.info("[Bustling] Server data at {}", ServerCrowdStore.file());
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            BustlingNet.sendTo(handler.player);
            ServerCrowdCompute.onPlayerLoggedIn(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                ServerCrowdCompute.onPlayerLoggedOut(handler.player));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            CrowdStructureLayouts.stopping(server);
            ServerCrowdStore.save();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ServerCrowdCompute.onServerStopped();
            CrowdStructureLayouts.stopped(server);
            Bustling.setServer(null);
        });
    }
}
