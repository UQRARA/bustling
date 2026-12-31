package dev.bustling;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.S2CPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

public final class CommonInit {
    private CommonInit() {}

    public static void init() {
        SkinPackNetwork.init();
        registerPayloads(FabricPackets.registration());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Bustling.setServer(server);
            ServerCrowdStore.load();
            Bustling.LOGGER.info("[Bustling] 服务端数据: {}", ServerCrowdStore.file());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ServerCrowdStore.save();
            CrowdStructureLayouts.stopping(server);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            CrowdStructureLayouts.stopped(server);
            OpenWeaponCombat.onServerStopped();
            FabricPackets.onServerStopped();
            Bustling.setServer(null);
        });
        ServerTickEvents.END_SERVER_TICK.register(FabricPackets::flushPending);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (player != null) {
                FabricPackets.onPlayerJoin(player);
                BustlingNet.sendTo(player);
                ServerCrowdCompute.onPlayerLoggedIn(player);
            }
        });
        // Never query ServerPlayNetworking.canSend/send inside REGISTER/UNREGISTER:
        // Fabric API fires REGISTER from ServerPlayNetworkAddon.<init> before handler.addon is assigned.
        S2CPlayChannelEvents.REGISTER.register((handler, sender, server, channels) -> {
            if (FabricPackets.affectsFeatures(channels)) {
                FabricPackets.markChannelChange(handler, channels.contains(FabricPackets.FEATURES));
            }
        });
        S2CPlayChannelEvents.UNREGISTER.register((handler, sender, server, channels) -> {
            if (FabricPackets.affectsFeatures(channels)) {
                FabricPackets.markChannelChange(handler, false);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            FabricPackets.onPlayerDisconnect(handler);
            ServerPlayer player = handler.getPlayer();
            if (player != null) {
                ServerCrowdCompute.onPlayerLoggedOut(player);
            }
        });
    }

    private static void registerPayloads(FabricPackets.Registrar reg) {
        reg.playToClient(SyncPayload.TYPE, SyncPayload.CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> ClientCrowdStore.applyJson(pkt.json())));
        reg.playToServer(EditPayload.TYPE, EditPayload.CODEC,
                (pkt, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer sp) ServerCrowdStore.handleClientEdit(pkt.json(), sp);
                }));
    }
}
