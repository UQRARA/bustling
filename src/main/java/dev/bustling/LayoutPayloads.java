package dev.bustling;

import dev.bustling.ForgePackets.Codec;
import dev.bustling.ForgePackets.Payload;
import dev.bustling.ForgePackets.Registrar;
import dev.bustling.ForgePackets.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class LayoutPayloads {
    private static final int MAX_ASSEMBLIES = 8;
    private static final WeakHashMap<ServerPlayer, LayoutTransfer.Assembly> EDITS = new WeakHashMap<>();

    private LayoutPayloads() {}

    static void register(Registrar registrar) {
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyPart(payload.part())));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) receiveEdit(player, payload.part());
        }));
        registrar.playToServer(DoorToggle.TYPE, DoorToggle.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) CrowdDoors.applyServer(player, payload.pos(), payload.open());
        }));
        registrar.playToClient(ServerComputeState.TYPE, ServerComputeState.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientSync.onComputeState(payload.enabled())));
        registrar.playToClient(CrowdComputeSync.TYPE, CrowdComputeSync.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientSync.onComputeSync(payload)));
        registrar.playToServer(CrowdHitRequest.TYPE, CrowdHitRequest.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) ServerCrowdCompute.handleClientHit(player, payload);
        }));
        registrar.playToClient(CrowdHitBroadcast.TYPE, CrowdHitBroadcast.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientSync.onHitBroadcast(payload)));
        registrar.playToServer(RagdollCombatMode.TYPE, RagdollCombatMode.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ServerCrowdCompute.handleClientRagdollToggle(player, payload.enabled());
            }
        }));
        registrar.playToServer(CrowdStrikeRequest.TYPE, CrowdStrikeRequest.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ServerCrowdCompute.handleWalkerStrike(player, payload);
            }
        }));
        registrar.playToServer(CrowdGunFxRequest.TYPE, CrowdGunFxRequest.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ServerCrowdCompute.handleWalkerGunFx(player, payload);
            }
        }));
        registrar.playToClient(CrowdGunFxBroadcast.TYPE, CrowdGunFxBroadcast.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientSync.onGunFxBroadcast(payload)));
    }

    static void sendRagdollCombatMode(boolean enabled) {
        ClientSync.sendRagdollCombatMode(enabled);
    }

    static boolean canSendHit() {
        return ClientSync.canSendChannel();
    }

    static void sendClientHit(String dim, String emitterId, int actorIndex, int partOrdinal,
                              float damage, float kbFactor, boolean allowDismember, boolean explosive, byte bloodKind,
                              Vec3 srcPos, Vec3 dir) {
        ForgePackets.sendToServer(new CrowdHitRequest(
                dim == null ? "minecraft:overworld" : dim,
                emitterId == null ? "" : emitterId,
                actorIndex, partOrdinal, damage, kbFactor, allowDismember, explosive, bloodKind,
                (float) srcPos.x, (float) srcPos.y, (float) srcPos.z,
                (float) dir.x, (float) dir.y, (float) dir.z));
    }

    static boolean canSendStrike() {
        return ClientSync.canSendChannel();
    }

    static void sendWalkerStrike(String dim, String emitterId, int actorIndex, int targetEntityId,
                                 float damage, float kbX, float kbY, float kbZ,
                                 boolean isGun, double muzzleX, double muzzleY, double muzzleZ) {
        ForgePackets.sendToServer(new CrowdStrikeRequest(
                dim == null ? "minecraft:overworld" : dim,
                emitterId == null ? "" : emitterId,
                actorIndex, targetEntityId, damage, kbX, kbY, kbZ, isGun,
                (float) muzzleX, (float) muzzleY, (float) muzzleZ));
    }

    static boolean canSendGunFx() {
        return ClientSync.canSendChannel();
    }

    static void sendWalkerGunFx(String dim, String emitterId, int actorIndex,
                                Vec3 muzzle, Vec3 end, BlockHitResult blockHit) {
        boolean hasBlock = blockHit != null;
        BlockPos bp = hasBlock ? blockHit.getBlockPos() : BlockPos.ZERO;
        byte dirOrd = hasBlock ? (byte) blockHit.getDirection().ordinal() : 0;
        ForgePackets.sendToServer(new CrowdGunFxRequest(
                dim == null ? "minecraft:overworld" : dim,
                emitterId == null ? "" : emitterId,
                actorIndex,
                (float) muzzle.x, (float) muzzle.y, (float) muzzle.z,
                (float) end.x, (float) end.y, (float) end.z,
                hasBlock, bp, dirOrd));
    }

    private static final class ClientSync {
        static boolean canSendChannel() {
            var mc = net.minecraft.client.Minecraft.getInstance();
            var conn = mc != null ? mc.getConnection() : null;
            return conn != null && ForgePackets.remote(conn.getConnection());
        }

        static void sendRagdollCombatMode(boolean enabled) {
            try {
                if (canSendChannel()) {
                    ForgePackets.sendToServer(new RagdollCombatMode(enabled));
                }
            } catch (Throwable ignored) {}
        }

        static void onComputeState(boolean enabled) {
            WorldSystem.serverComputeActive = enabled;
            if (!enabled) {
                CrowdNavigation.clearServerSnapshots();
            }
            WorldSystem.invalidate();
            if (!ClientCrowdStore.isReplaySession(net.minecraft.client.Minecraft.getInstance())) {
                ToolHud.notify(Texts.tr(enabled ? "server_compute.enabled" : "server_compute.disabled"));
            }
        }

        static void onComputeSync(CrowdComputeSync payload) {
            if (!WorldSystem.serverComputeActive) return;
            var actors = new ArrayList<CrowdNavigation.SyncedActor>(payload.actors().size());
            for (SyncActor a : payload.actors()) {
                actors.add(new CrowdNavigation.SyncedActor(a.index(), a.x(), a.y(), a.z(),
                        a.yaw(), a.speed(), a.hurt(), a.aggro(), a.aggroTarget()));
            }
            var deaths = new ArrayList<CrowdNavigation.SyncedDeathSite>(payload.deaths().size());
            for (SyncDeath d : payload.deaths()) {
                deaths.add(new CrowdNavigation.SyncedDeathSite(d.index(), d.x(), d.y(), d.z()));
            }
            CrowdNavigation.applyServerSnapshot(payload.dim(), payload.emitterId(), payload.totalCount(),
                    payload.worldDay(), actors, deaths);
            CrowdRagdolls.applyServerDeaths(payload.dim(), payload.emitterId(), payload.worldDay(), deaths);
        }

        static void onHitBroadcast(CrowdHitBroadcast payload) {
            CrowdRagdolls.applySyncedHit(payload);
        }

        static void onGunFxBroadcast(CrowdGunFxBroadcast payload) {
            CrowdRagdolls.applySyncedGunFx(payload);
        }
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

    record SyncActor(int index, double x, double y, double z, float yaw, float speed, boolean hurt, boolean aggro, int aggroTarget) {}
    record SyncDeath(int index, double x, double y, double z) {}

    record ServerComputeState(boolean enabled) implements Payload {
        static final Type<ServerComputeState> TYPE = new Type<>(ServerComputeState.class, new ResourceLocation("bustling", "server_compute_state"));
        static final Codec<FriendlyByteBuf, ServerComputeState> CODEC = Codec.of(
                (buf, val) -> buf.writeBoolean(val.enabled),
                buf -> new ServerComputeState(buf.readBoolean()));
        @Override public Type<ServerComputeState> type() { return TYPE; }
    }

    record CrowdComputeSync(String dim, String emitterId, int totalCount, long worldDay,
                            List<SyncActor> actors, List<SyncDeath> deaths) implements Payload {
        static final Type<CrowdComputeSync> TYPE = new Type<>(CrowdComputeSync.class, new ResourceLocation("bustling", "crowd_compute_sync"));
        static final Codec<FriendlyByteBuf, CrowdComputeSync> CODEC = Codec.of(
                (buf, v) -> {
                    buf.writeUtf(v.dim, 128);
                    buf.writeUtf(v.emitterId, 160);
                    buf.writeVarInt(v.totalCount);
                    buf.writeVarLong(v.worldDay);
                    buf.writeVarInt(v.actors.size());
                    for (SyncActor a : v.actors) {
                        buf.writeVarInt(a.index);
                        buf.writeDouble(a.x);
                        buf.writeDouble(a.y);
                        buf.writeDouble(a.z);
                        buf.writeFloat(a.yaw);
                        buf.writeFloat(a.speed);
                        int flags = (a.hurt ? 1 : 0) | (a.aggro ? 2 : 0);
                        buf.writeByte(flags);
                        buf.writeVarInt(a.aggroTarget);
                    }
                    buf.writeVarInt(v.deaths.size());
                    for (SyncDeath d : v.deaths) {
                        buf.writeVarInt(d.index);
                        buf.writeDouble(d.x);
                        buf.writeDouble(d.y);
                        buf.writeDouble(d.z);
                    }
                },
                buf -> {
                    String dim = buf.readUtf(128);
                    String id = buf.readUtf(160);
                    int total = buf.readVarInt();
                    long day = buf.readVarLong();
                    int ac = Math.min(20000, buf.readVarInt());
                    List<SyncActor> actors = new ArrayList<>(ac);
                    for (int i = 0; i < ac; i++) {
                        int idx = buf.readVarInt();
                        double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
                        float yaw = buf.readFloat(), speed = buf.readFloat();
                        int flags = buf.readByte();
                        int target = buf.readVarInt();
                        actors.add(new SyncActor(idx, x, y, z, yaw, speed, (flags & 1) != 0, (flags & 2) != 0, target));
                    }
                    int dc = Math.min(20000, buf.readVarInt());
                    List<SyncDeath> deaths = new ArrayList<>(dc);
                    for (int i = 0; i < dc; i++) {
                        deaths.add(new SyncDeath(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble()));
                    }
                    return new CrowdComputeSync(dim, id, total, day, actors, deaths);
                });
        @Override public Type<CrowdComputeSync> type() { return TYPE; }
    }

    record CrowdHitRequest(String dim, String emitterId, int actorIndex, int partOrdinal,
                           float damage, float kbFactor, boolean allowDismember, boolean explosive, byte bloodKind,
                           float srcX, float srcY, float srcZ, float dirX, float dirY, float dirZ) implements Payload {
        static final Type<CrowdHitRequest> TYPE = new Type<>(CrowdHitRequest.class, new ResourceLocation("bustling", "crowd_hit_req"));
        static final Codec<FriendlyByteBuf, CrowdHitRequest> CODEC = Codec.of(
                (buf, v) -> {
                    buf.writeUtf(v.dim, 128);
                    buf.writeUtf(v.emitterId, 160);
                    buf.writeVarInt(v.actorIndex);
                    buf.writeVarInt(v.partOrdinal);
                    buf.writeFloat(v.damage);
                    buf.writeFloat(v.kbFactor);
                    int flags = (v.allowDismember ? 1 : 0) | (v.explosive ? 2 : 0);
                    buf.writeByte(flags);
                    buf.writeByte((int) v.bloodKind);
                    buf.writeFloat(v.srcX); buf.writeFloat(v.srcY); buf.writeFloat(v.srcZ);
                    buf.writeFloat(v.dirX); buf.writeFloat(v.dirY); buf.writeFloat(v.dirZ);
                },
                buf -> {
                    String dim = buf.readUtf(128);
                    String id = buf.readUtf(160);
                    int idx = buf.readVarInt();
                    int part = buf.readVarInt();
                    float dmg = buf.readFloat();
                    float kb = buf.readFloat();
                    int flags = buf.readByte();
                    byte bk = buf.readByte();
                    return new CrowdHitRequest(dim, id, idx, part, dmg, kb, (flags & 1) != 0, (flags & 2) != 0, bk,
                            buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
                });
        @Override public Type<CrowdHitRequest> type() { return TYPE; }
    }

    record CrowdHitBroadcast(String dim, String emitterId, int actorIndex, int attackerEntityId,
                             int partOrdinal, float damage, float kbFactor, float newHp, boolean fatal,
                             boolean groupAggro, boolean allowDismember, boolean explosive, byte bloodKind,
                             float hitX, float hitY, float hitZ,
                             float srcX, float srcY, float srcZ,
                             float dirX, float dirY, float dirZ) implements Payload {
        static final Type<CrowdHitBroadcast> TYPE = new Type<>(CrowdHitBroadcast.class, new ResourceLocation("bustling", "crowd_hit_bcast"));
        static final Codec<FriendlyByteBuf, CrowdHitBroadcast> CODEC = Codec.of(
                (buf, v) -> {
                    buf.writeUtf(v.dim, 128);
                    buf.writeUtf(v.emitterId, 160);
                    buf.writeVarInt(v.actorIndex);
                    buf.writeVarInt(v.attackerEntityId);
                    buf.writeVarInt(v.partOrdinal);
                    buf.writeFloat(v.damage);
                    buf.writeFloat(v.kbFactor);
                    buf.writeFloat(v.newHp);
                    int flags = (v.fatal ? 1 : 0) | (v.groupAggro ? 2 : 0) | (v.allowDismember ? 4 : 0) | (v.explosive ? 8 : 0);
                    buf.writeByte(flags);
                    buf.writeByte((int) v.bloodKind);
                    buf.writeFloat(v.hitX); buf.writeFloat(v.hitY); buf.writeFloat(v.hitZ);
                    buf.writeFloat(v.srcX); buf.writeFloat(v.srcY); buf.writeFloat(v.srcZ);
                    buf.writeFloat(v.dirX); buf.writeFloat(v.dirY); buf.writeFloat(v.dirZ);
                },
                buf -> {
                    String dim = buf.readUtf(128);
                    String id = buf.readUtf(160);
                    int idx = buf.readVarInt();
                    int attacker = buf.readVarInt();
                    int part = buf.readVarInt();
                    float dmg = buf.readFloat();
                    float kb = buf.readFloat();
                    float hp = buf.readFloat();
                    int flags = buf.readByte();
                    byte bk = buf.readByte();
                    return new CrowdHitBroadcast(dim, id, idx, attacker, part, dmg, kb, hp,
                            (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, (flags & 8) != 0, bk,
                            buf.readFloat(), buf.readFloat(), buf.readFloat(),
                            buf.readFloat(), buf.readFloat(), buf.readFloat(),
                            buf.readFloat(), buf.readFloat(), buf.readFloat());
                });
        @Override public Type<CrowdHitBroadcast> type() { return TYPE; }
    }

    record RagdollCombatMode(boolean enabled) implements Payload {
        static final Type<RagdollCombatMode> TYPE = new Type<>(RagdollCombatMode.class, new ResourceLocation("bustling", "ragdoll_mode"));
        static final Codec<FriendlyByteBuf, RagdollCombatMode> CODEC = Codec.of(
                (buf, v) -> buf.writeBoolean(v.enabled),
                buf -> new RagdollCombatMode(buf.readBoolean()));
        @Override public Type<RagdollCombatMode> type() { return TYPE; }
    }

    record CrowdStrikeRequest(String dim, String emitterId, int actorIndex, int targetEntityId,
                              float damage, float kbX, float kbY, float kbZ, boolean isGun,
                              float muzzleX, float muzzleY, float muzzleZ) implements Payload {
        static final Type<CrowdStrikeRequest> TYPE = new Type<>(CrowdStrikeRequest.class, new ResourceLocation("bustling", "crowd_strike_req"));
        static final Codec<FriendlyByteBuf, CrowdStrikeRequest> CODEC = Codec.of(
                (buf, v) -> {
                    buf.writeUtf(v.dim, 128);
                    buf.writeUtf(v.emitterId, 160);
                    buf.writeVarInt(v.actorIndex);
                    buf.writeVarInt(v.targetEntityId);
                    buf.writeFloat(v.damage);
                    buf.writeFloat(v.kbX); buf.writeFloat(v.kbY); buf.writeFloat(v.kbZ);
                    buf.writeBoolean(v.isGun);
                    buf.writeFloat(v.muzzleX); buf.writeFloat(v.muzzleY); buf.writeFloat(v.muzzleZ);
                },
                buf -> new CrowdStrikeRequest(
                        buf.readUtf(128), buf.readUtf(160), buf.readVarInt(), buf.readVarInt(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readBoolean(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat()));
        @Override public Type<CrowdStrikeRequest> type() { return TYPE; }
    }

    record CrowdGunFxRequest(String dim, String emitterId, int actorIndex,
                             float muzzleX, float muzzleY, float muzzleZ,
                             float endX, float endY, float endZ,
                             boolean hasBlockHit, BlockPos blockPos, byte hitFaceOrdinal) implements Payload {
        static final Type<CrowdGunFxRequest> TYPE = new Type<>(CrowdGunFxRequest.class, new ResourceLocation("bustling", "crowd_gunfx_req"));
        static final Codec<FriendlyByteBuf, CrowdGunFxRequest> CODEC = Codec.of(
                (buf, v) -> {
                    buf.writeUtf(v.dim, 128);
                    buf.writeUtf(v.emitterId, 160);
                    buf.writeVarInt(v.actorIndex);
                    buf.writeFloat(v.muzzleX); buf.writeFloat(v.muzzleY); buf.writeFloat(v.muzzleZ);
                    buf.writeFloat(v.endX); buf.writeFloat(v.endY); buf.writeFloat(v.endZ);
                    buf.writeBoolean(v.hasBlockHit);
                    buf.writeBlockPos(v.blockPos);
                    buf.writeByte((int) v.hitFaceOrdinal);
                },
                buf -> new CrowdGunFxRequest(
                        buf.readUtf(128), buf.readUtf(160), buf.readVarInt(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readBoolean(), buf.readBlockPos(), buf.readByte()));
        @Override public Type<CrowdGunFxRequest> type() { return TYPE; }
    }

    record CrowdGunFxBroadcast(String dim, String emitterId, int actorIndex,
                               float muzzleX, float muzzleY, float muzzleZ,
                               float endX, float endY, float endZ,
                               boolean hasBlockHit, BlockPos blockPos, byte hitFaceOrdinal) implements Payload {
        static final Type<CrowdGunFxBroadcast> TYPE = new Type<>(CrowdGunFxBroadcast.class, new ResourceLocation("bustling", "crowd_gunfx_bcast"));
        static final Codec<FriendlyByteBuf, CrowdGunFxBroadcast> CODEC = Codec.of(
                (buf, v) -> {
                    buf.writeUtf(v.dim, 128);
                    buf.writeUtf(v.emitterId, 160);
                    buf.writeVarInt(v.actorIndex);
                    buf.writeFloat(v.muzzleX); buf.writeFloat(v.muzzleY); buf.writeFloat(v.muzzleZ);
                    buf.writeFloat(v.endX); buf.writeFloat(v.endY); buf.writeFloat(v.endZ);
                    buf.writeBoolean(v.hasBlockHit);
                    buf.writeBlockPos(v.blockPos);
                    buf.writeByte((int) v.hitFaceOrdinal);
                },
                buf -> new CrowdGunFxBroadcast(
                        buf.readUtf(128), buf.readUtf(160), buf.readVarInt(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readBoolean(), buf.readBlockPos(), buf.readByte()));
        @Override public Type<CrowdGunFxBroadcast> type() { return TYPE; }
    }

    public record Sync(LayoutTransfer.Part part) implements Payload {
        static final Type<Sync> TYPE = new Type<>(Sync.class, new ResourceLocation("bustling", "layout_sync"));
        static final Codec<FriendlyByteBuf, Sync> CODEC = Codec.of(
                (buf, value) -> encode(buf, value.part), buf -> new Sync(decode(buf)));
        @Override public Type<Sync> type() { return TYPE; }
        public int remainingBatches() { return Math.max(0, part.total() - 1 - part.index()); }
    }

    record Edit(LayoutTransfer.Part part) implements Payload {
        static final Type<Edit> TYPE = new Type<>(Edit.class, new ResourceLocation("bustling", "layout_edit"));
        static final Codec<FriendlyByteBuf, Edit> CODEC = Codec.of(
                (buf, value) -> encode(buf, value.part), buf -> new Edit(decode(buf)));
        @Override public Type<Edit> type() { return TYPE; }
    }

    record DoorToggle(BlockPos pos, boolean open) implements Payload {
        static final Type<DoorToggle> TYPE = new Type<>(DoorToggle.class, new ResourceLocation("bustling", "door_toggle"));
        static final Codec<FriendlyByteBuf, DoorToggle> CODEC = Codec.of(
                (buf, value) -> { buf.writeBlockPos(value.pos); buf.writeBoolean(value.open); },
                buf -> new DoorToggle(buf.readBlockPos(), buf.readBoolean()));
        @Override public Type<DoorToggle> type() { return TYPE; }
    }
}
