package dev.bustling;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class BustlingNet {
    private static final Gson GSON = new Gson();
    private static boolean legacyLimitLogged;
    private static boolean transferLimitLogged;

    private BustlingNet() {}

    private static boolean canSend(ServerPlayer player) {
        return player.connection != null && player.connection.hasChannel(SyncPayload.TYPE);
    }

    private static boolean fragmented(ServerPlayer player) {
        return player.connection.hasChannel(LayoutPayloads.Sync.TYPE);
    }

    public static void sendTo(ServerPlayer player) {
        if (ServerCrowdCompute.isReplayServer(player.getServer())) return;
        sendLayouts(player);
        SkinPackNetwork.sendTo(player);
    }

    static void sendLayouts(ServerPlayer player) {
        if (ServerCrowdCompute.isReplayServer(player.getServer())) return;
        if (!canSend(player)) return;
        if (fragmented(player)) sendDelta(player, ServerCrowdStore.fullSnapshot());
        else sendLegacy(player, ServerCrowdStore.networkJson(0));
    }

    private static void sendLegacy(ServerPlayer player, String json) {
        if (json.length() <= LayoutTransfer.LEGACY_CHARACTERS) {
            PacketDistributor.sendToPlayer(player, new SyncPayload(json));
        } else if (!legacyLimitLogged) {
            legacyLimitLogged = true;
            System.getLogger("Bustling").log(System.Logger.Level.WARNING,
                    "This world's layouts exceed the legacy sync limit. Update the affected client.");
        }
    }

    private static List<LayoutTransfer.Part> fragments(CrowdEdits.Delta delta) {
        try {
            return LayoutTransfer.split(GSON.toJson(delta), LayoutTransfer.SYNC_BYTES);
        } catch (IllegalArgumentException tooLarge) {
            if (!transferLimitLogged) {
                transferLimitLogged = true;
                System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Layout synchronization exceeds the transfer limit.");
            }
            return List.of();
        }
    }

    private static void sendParts(ServerPlayer player, List<LayoutTransfer.Part> parts) {
        for (var part : parts) PacketDistributor.sendToPlayer(player, new LayoutPayloads.Sync(part));
    }

    private static void sendDelta(ServerPlayer player, CrowdEdits.Delta delta) {
        sendParts(player, fragments(delta));
    }

    static void acknowledge(ServerPlayer player, long sequence, boolean accepted) {
        if (!canSend(player)) return;
        if (fragmented(player)) {
            sendDelta(player, new CrowdEdits.Delta(ServerCrowdStore.revision(), false, List.of(), List.of(), sequence, accepted));
        } else sendLegacy(player, ServerCrowdStore.networkJson(sequence, accepted));
    }

    static void publish(CrowdEdits.Delta delta, ServerPlayer sender, long sequence) {
        if (sender != null && canSend(sender)) {
            if (fragmented(sender)) sendDelta(sender, new CrowdEdits.Delta(delta.revision(), false,
                    delta.upserts(), delta.removals(), sequence, true));
            else sendLegacy(sender, ServerCrowdStore.networkJson(sequence));
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        List<LayoutTransfer.Part> parts = null;
        String legacy = null;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player == sender || !canSend(player)) continue;
            if (fragmented(player)) {
                if (parts == null) parts = fragments(delta);
                sendParts(player, parts);
            } else {
                if (legacy == null) legacy = ServerCrowdStore.networkJson(0);
                sendLegacy(player, legacy);
            }
        }
    }

    public static void broadcast() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) for (ServerPlayer player : server.getPlayerList().getPlayers()) sendLayouts(player);
    }

    public static void broadcastDevicePower(MinecraftServer server, Map<String, Boolean> changes) {
        DiffuserPowerPayload[] packets = null;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!canSend(player)) continue;
            if (player.connection.hasChannel(DiffuserPowerPayload.TYPE)) {
                if (packets == null) {
                    packets = changes.entrySet().stream()
                            .map(change -> new DiffuserPowerPayload(change.getKey(), change.getValue()))
                            .toArray(DiffuserPowerPayload[]::new);
                }
                for (DiffuserPowerPayload packet : packets) PacketDistributor.sendToPlayer(player, packet);
            } else sendLayouts(player);
        }
    }
}
