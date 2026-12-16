package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class LayoutPayloads {
    private static final int MAX_ASSEMBLIES = 8;
    private static final WeakHashMap<ServerPlayer, LayoutTransfer.Assembly> EDITS = new WeakHashMap<>();
    private static final boolean DEBUG_SYNC = Boolean.getBoolean("bustling.debugSync");

    private LayoutPayloads() {}

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientCrowdStore.applyPart(payload.part())));
        registrar.playToServer(BehaviorEdit.TYPE, BehaviorEdit.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) ServerCrowdCompute.editBehavior(player, payload);
                }));
        registrar.playToClient(BehaviorState.TYPE, BehaviorState.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientBehavior.receive(payload)));
        registrar.playToServer(PlayerInfluence.TYPE, PlayerInfluence.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player)
                        ServerCrowdCompute.setInfluence(player, payload.radius());
                }));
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
            if (context.player() instanceof ServerPlayer player) {
                if (DEBUG_SYNC) {
                    System.out.println("[Bustling-Debug] Server recv CrowdHitRequest player=" + player.getScoreboardName()
                            + " id=" + payload.emitterId() + " idx=" + payload.actorIndex() + " dmg=" + payload.damage());
                }
                ServerCrowdCompute.handleClientHit(player, payload);
            }
        }));
        registrar.playToClient(CrowdHitBroadcast.TYPE, CrowdHitBroadcast.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientSync.onHitBroadcast(payload)));
        registrar.playToClient(RagdollState.TYPE, RagdollState.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientSync.onRagdollState(payload)));
        registrar.playToServer(RagdollCombatMode.TYPE, RagdollCombatMode.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                ServerCrowdCompute.handleClientRagdollToggle(player, payload.enabled());
            }
        }));
        registrar.playToServer(CrowdStrikeRequest.TYPE, CrowdStrikeRequest.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (DEBUG_SYNC) {
                    System.out.println("[Bustling-Debug] Server recv CrowdStrikeRequest player=" + player.getScoreboardName()
                            + " id=" + payload.emitterId() + " idx=" + payload.actorIndex()
                            + " target=" + payload.targetEntityId() + " dmg=" + payload.damage() + " gun=" + payload.isGun());
                }
                ServerCrowdCompute.handleWalkerStrike(player, payload);
            }
        }));
        registrar.playToServer(CrowdGunFxRequest.TYPE, CrowdGunFxRequest.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (DEBUG_SYNC) {
                    System.out.println("[Bustling-Debug] Server recv CrowdGunFxRequest player=" + player.getScoreboardName()
                            + " id=" + payload.emitterId() + " idx=" + payload.actorIndex());
                }
                ServerCrowdCompute.handleWalkerGunFx(player, payload);
            }
        }));
        registrar.playToClient(CrowdGunFxBroadcast.TYPE, CrowdGunFxBroadcast.CODEC, (payload, context) ->
                context.enqueueWork(() -> ClientSync.onGunFxBroadcast(payload)));
    }

    static void sendRagdollCombatMode(boolean enabled) {
        try {
            Minecraft mc = Minecraft.getInstance();
            var conn = mc != null ? mc.getConnection() : null;
            if (WorldSystem.serverComputeActive && conn != null && conn.hasChannel(RagdollState.TYPE) && conn.hasChannel(RagdollCombatMode.TYPE)) {
                PacketDistributor.sendToServer(new RagdollCombatMode(enabled));
            }
        } catch (Throwable ignored) {}
    }

    static boolean canSendHit(Minecraft mc) {
        var conn = mc.getConnection();
        return WorldSystem.serverComputeActive && conn != null && conn.hasChannel(CrowdHitRequest.TYPE);
    }

    static void sendClientHit(String dim, String emitterId, int actorIndex, int partOrdinal,
                              float damage, float kbFactor, boolean allowDismember, boolean explosive, byte bloodKind,
                              Vec3 srcPos, Vec3 dir) {
        PacketDistributor.sendToServer(new CrowdHitRequest(
                dim == null ? "minecraft:overworld" : dim,
                emitterId == null ? "" : emitterId,
                actorIndex, partOrdinal, damage, kbFactor, allowDismember, explosive, bloodKind,
                (float) srcPos.x, (float) srcPos.y, (float) srcPos.z,
                (float) dir.x, (float) dir.y, (float) dir.z));
    }

    static boolean canSendStrike(Minecraft mc) {
        var conn = mc != null ? mc.getConnection() : null;
        return WorldSystem.serverComputeActive && conn != null && conn.hasChannel(CrowdStrikeRequest.TYPE);
    }

    static void sendWalkerStrike(String dim, String emitterId, int actorIndex, int targetEntityId,
                                 float damage, float kbX, float kbY, float kbZ,
                                 boolean isGun, double muzzleX, double muzzleY, double muzzleZ) {
        PacketDistributor.sendToServer(new CrowdStrikeRequest(
                dim == null ? "minecraft:overworld" : dim,
                emitterId == null ? "" : emitterId,
                actorIndex, targetEntityId, damage, kbX, kbY, kbZ, isGun,
                (float) muzzleX, (float) muzzleY, (float) muzzleZ));
    }

    static boolean canSendGunFx(Minecraft mc) {
        var conn = mc != null ? mc.getConnection() : null;
        return WorldSystem.serverComputeActive && conn != null && conn.hasChannel(CrowdGunFxRequest.TYPE);
    }

    static void sendWalkerGunFx(String dim, String emitterId, int actorIndex,
                                Vec3 muzzle, Vec3 end, BlockHitResult blockHit) {
        boolean hasBlock = blockHit != null;
        BlockPos bp = hasBlock ? blockHit.getBlockPos() : BlockPos.ZERO;
        byte dirOrd = hasBlock ? (byte) blockHit.getDirection().ordinal() : 0;
        PacketDistributor.sendToServer(new CrowdGunFxRequest(
                dim == null ? "minecraft:overworld" : dim,
                emitterId == null ? "" : emitterId,
                actorIndex,
                (float) muzzle.x, (float) muzzle.y, (float) muzzle.z,
                (float) end.x, (float) end.y, (float) end.z,
                hasBlock, bp, dirOrd));
    }

    private static final class ClientSync {
        private static final java.util.Map<String, Integer> LAST_COUNT = new java.util.HashMap<>();
        private static final java.util.Map<String, Long> LAST_LOG_MS = new java.util.HashMap<>();

        static void onRagdollState(RagdollState state) {
            WorldSystem.applyRagdollState(state.enabled(), state.mayManage());
            if (DEBUG_SYNC) System.out.println("[Bustling-Debug] Client recv RagdollState enabled=" + WorldSystem.ragdollCombat);
        }

        static void onComputeState(boolean enabled) {
            WorldClient.refreshWorldMode();
            if (WorldSystem.localWorld) return;
            var mc = net.minecraft.client.Minecraft.getInstance();
            var conn = mc.getConnection();
            boolean inReplay = ServerCrowdCompute.isReplayServer(mc.getSingleplayerServer());
            enabled = enabled && (inReplay || conn != null && conn.hasChannel(CrowdComputeSync.TYPE));
            WorldSystem.serverComputeActive = enabled;
            ClientBehavior.remote = null;
            if (!enabled) {
                WorldSystem.applyRagdollState(false, false);
                CrowdNavigation.clearServerSnapshots();
            }
            WorldSystem.invalidate();
            if (!inReplay) ToolHud.notify(Texts.tr(enabled ? "server_compute.enabled" : "server_compute.disabled"));
            if (DEBUG_SYNC) {
                System.out.println("[Bustling-Debug] Client recv ServerComputeState enabled=" + enabled);
            }
        }

        static void onComputeSync(CrowdComputeSync payload) {
            if (!WorldSystem.serverComputeActive) return;
            var actors = new ArrayList<CrowdNavigation.SyncedActor>(payload.actors().size());
            for (SyncActor a : payload.actors()) {
                actors.add(new CrowdNavigation.SyncedActor(a.index(), a.x(), a.y(), a.z(),
                        a.yaw(), a.speed(), a.hurt(), a.aggro(), a.aggroTarget(), a.panic()));
            }
            var deaths = new ArrayList<CrowdNavigation.SyncedDeathSite>(payload.deaths().size());
            for (SyncDeath d : payload.deaths()) {
                deaths.add(new CrowdNavigation.SyncedDeathSite(d.index(), d.x(), d.y(), d.z()));
            }
            CrowdNavigation.applyServerSnapshot(payload.dim(), payload.emitterId(), payload.totalCount(),
                    payload.worldDay(), payload.full(), actors, deaths);
            if (payload.full() && WorldSystem.ragdollCombat) CrowdRagdolls.applyServerDeaths(payload.dim(), payload.emitterId(), payload.worldDay(), deaths);
            if (DEBUG_SYNC) {
                long now = System.currentTimeMillis();
                Integer prev = LAST_COUNT.get(payload.emitterId());
                long prevT = LAST_LOG_MS.getOrDefault(payload.emitterId(), 0L);
                if (prev == null || prev != payload.totalCount() || payload.totalCount() == 0 || now - prevT >= 2500L) {
                    LAST_COUNT.put(payload.emitterId(), payload.totalCount());
                    LAST_LOG_MS.put(payload.emitterId(), now);
                    int moving = 0;
                    for (CrowdNavigation.SyncedActor a : actors) if (a.speed() > 0.05f) moving++;
                    String sample = actors.isEmpty() ? "none" : String.format(java.util.Locale.ROOT,
                            "idx=%d pos=(%.2f,%.2f,%.2f) yaw=%.1f spd=%.2f aggro=%s tgt=%d",
                            actors.get(0).index(), actors.get(0).x(), actors.get(0).y(), actors.get(0).z(),
                            actors.get(0).yaw(), actors.get(0).speed(), actors.get(0).aggro(), actors.get(0).aggroTarget());
                    System.out.println("[Bustling-Debug] Client recv CrowdComputeSync id=" + payload.emitterId()
                            + " total=" + payload.totalCount() + " actors=" + actors.size() + " moving=" + moving
                            + " deaths=" + deaths.size() + " planned=" + WorldSystem.totalPlanned()
                            + " sample=[" + sample + "]");
                    Bustling.LOGGER.info("[Bustling-Debug] Client recv CrowdComputeSync id={} total={} actors={} moving={} deaths={} planned={} sample=[{}]",
                            payload.emitterId(), payload.totalCount(), actors.size(), moving, deaths.size(),
                            WorldSystem.totalPlanned(), sample);
                }
            }
        }

        static void onHitBroadcast(CrowdHitBroadcast payload) {
            if (DEBUG_SYNC) {
                System.out.println("[Bustling-Debug] Client recv CrowdHitBroadcast id=" + payload.emitterId()
                        + " idx=" + payload.actorIndex() + " attacker=" + payload.attackerEntityId()
                        + " hp=" + payload.newHp() + " fatal=" + payload.fatal());
            }
            if (WorldSystem.serverComputeActive && WorldSystem.ragdollCombat) CrowdRagdolls.applySyncedHit(payload);
        }

        static void onGunFxBroadcast(CrowdGunFxBroadcast payload) {
            if (DEBUG_SYNC) {
                System.out.println("[Bustling-Debug] Client recv CrowdGunFxBroadcast id=" + payload.emitterId()
                        + " idx=" + payload.actorIndex());
            }
            if (WorldSystem.serverComputeActive && WorldSystem.ragdollCombat) CrowdRagdolls.applySyncedGunFx(payload);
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

    record SyncActor(int index, double x, double y, double z, float yaw, float speed, boolean hurt, boolean aggro, int aggroTarget, boolean panic) {
        SyncActor(int index, double x, double y, double z, float yaw, float speed, boolean hurt, boolean aggro, int aggroTarget) {
            this(index,x,y,z,yaw,speed,hurt,aggro,aggroTarget,false);
        }
    }
    record SyncDeath(int index, double x, double y, double z) {}

    record ServerComputeState(boolean enabled) implements CustomPacketPayload {
        static final Type<ServerComputeState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "server_compute_state"));
        static final StreamCodec<FriendlyByteBuf, ServerComputeState> CODEC = StreamCodec.of(
                (buf, val) -> buf.writeBoolean(val.enabled),
                buf -> new ServerComputeState(buf.readBoolean()));
        @Override public Type<ServerComputeState> type() { return TYPE; }
    }

    record CrowdComputeSync(String dim, String emitterId, int totalCount, long worldDay, boolean full,
                            List<SyncActor> actors, List<SyncDeath> deaths) implements CustomPacketPayload {
        static final Type<CrowdComputeSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "crowd_compute_sync_v2"));
        static final StreamCodec<FriendlyByteBuf, CrowdComputeSync> CODEC = StreamCodec.of(CrowdSyncCodec::write, CrowdSyncCodec::read);
        @Override public Type<CrowdComputeSync> type() { return TYPE; }
    }

    record CrowdHitRequest(String dim, String emitterId, int actorIndex, int partOrdinal,
                           float damage, float kbFactor, boolean allowDismember, boolean explosive, byte bloodKind,
                           float srcX, float srcY, float srcZ, float dirX, float dirY, float dirZ) implements CustomPacketPayload {
        static final Type<CrowdHitRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "crowd_hit_req"));
        static final StreamCodec<FriendlyByteBuf, CrowdHitRequest> CODEC = StreamCodec.of(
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
                             float dirX, float dirY, float dirZ) implements CustomPacketPayload {
        static final Type<CrowdHitBroadcast> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "crowd_hit_bcast"));
        static final StreamCodec<FriendlyByteBuf, CrowdHitBroadcast> CODEC = StreamCodec.of(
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

    record RagdollState(boolean enabled, boolean mayManage) implements CustomPacketPayload {
        static final Type<RagdollState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "ragdoll_state"));
        static final StreamCodec<FriendlyByteBuf, RagdollState> CODEC = StreamCodec.of(
                (buf, state) -> { buf.writeBoolean(state.enabled()); buf.writeBoolean(state.mayManage()); },
                buf -> new RagdollState(buf.readBoolean(), buf.readBoolean()));
        @Override public Type<RagdollState> type() { return TYPE; }
    }

    record BehaviorEdit(boolean initial, String rules) implements CustomPacketPayload {
        static final Type<BehaviorEdit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "behavior_edit"));
        static final StreamCodec<FriendlyByteBuf, BehaviorEdit> CODEC = StreamCodec.of(
                (b,s) -> b.writeBoolean(s.initial).writeUtf(s.rules,12000), b -> new BehaviorEdit(b.readBoolean(), b.readUtf(12000)));
        @Override public Type<BehaviorEdit> type() { return TYPE; }
    }
    record BehaviorState(boolean unset, String rules) implements CustomPacketPayload {
        static final Type<BehaviorState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "behavior_state"));
        static final StreamCodec<FriendlyByteBuf, BehaviorState> CODEC = StreamCodec.of(
                (b,s) -> b.writeBoolean(s.unset).writeUtf(s.rules,12000), b -> new BehaviorState(b.readBoolean(), b.readUtf(12000)));
        @Override public Type<BehaviorState> type() { return TYPE; }
    }

    record PlayerInfluence(int radius) implements CustomPacketPayload {
        static final Type<PlayerInfluence> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "player_influence"));
        static final StreamCodec<FriendlyByteBuf, PlayerInfluence> CODEC = StreamCodec.of(
                (buf, v) -> buf.writeByte(v.radius), buf -> new PlayerInfluence(buf.readByte()));
        @Override public Type<PlayerInfluence> type() { return TYPE; }
    }

    private static int sentRadius = Integer.MIN_VALUE;
    private static long nextRefresh;
    private static int sentPlayer;
    static void updateInfluence(Minecraft mc, long tick) {
        var conn = mc.getConnection();
        if (!WorldSystem.serverComputeActive || conn == null || mc.player == null || !conn.hasChannel(PlayerInfluence.TYPE)) {
            sentRadius = Integer.MIN_VALUE;
            return;
        }
        int radius = WorldSystem.enabled && WorldSystem.activeEnabled && WorldSystem.avoidPlayers
                ? Math.clamp(WorldSystem.playerRadius, -30, 30) : 0;
        if (radius == sentRadius && sentPlayer == mc.player.getId() && tick < nextRefresh && nextRefresh - tick <= 100) return;
        PacketDistributor.sendToServer(new PlayerInfluence(radius));
        sentRadius = radius;
        sentPlayer = mc.player.getId();
        nextRefresh = tick + 100;
    }

    record RagdollCombatMode(boolean enabled) implements CustomPacketPayload {
        static final Type<RagdollCombatMode> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "ragdoll_mode"));
        static final StreamCodec<FriendlyByteBuf, RagdollCombatMode> CODEC = StreamCodec.of(
                (buf, v) -> buf.writeBoolean(v.enabled),
                buf -> new RagdollCombatMode(buf.readBoolean()));
        @Override public Type<RagdollCombatMode> type() { return TYPE; }
    }

    record CrowdStrikeRequest(String dim, String emitterId, int actorIndex, int targetEntityId,
                              float damage, float kbX, float kbY, float kbZ, boolean isGun,
                              float muzzleX, float muzzleY, float muzzleZ) implements CustomPacketPayload {
        static final Type<CrowdStrikeRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "crowd_strike_req"));
        static final StreamCodec<FriendlyByteBuf, CrowdStrikeRequest> CODEC = StreamCodec.of(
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
                             boolean hasBlockHit, BlockPos blockPos, byte hitFaceOrdinal) implements CustomPacketPayload {
        static final Type<CrowdGunFxRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "crowd_gunfx_req"));
        static final StreamCodec<FriendlyByteBuf, CrowdGunFxRequest> CODEC = StreamCodec.of(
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
                               boolean hasBlockHit, BlockPos blockPos, byte hitFaceOrdinal) implements CustomPacketPayload {
        static final Type<CrowdGunFxBroadcast> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "crowd_gunfx_bcast"));
        static final StreamCodec<FriendlyByteBuf, CrowdGunFxBroadcast> CODEC = StreamCodec.of(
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

    public record Sync(LayoutTransfer.Part part) implements CustomPacketPayload {
        static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("bustling", "layout_sync"));
        static final StreamCodec<FriendlyByteBuf, Sync> CODEC = StreamCodec.of(
                (buf, value) -> encode(buf, value.part), buf -> new Sync(decode(buf)));
        @Override public Type<Sync> type() { return TYPE; }
        public int remainingBatches() { return Math.max(0, part.total() - 1 - part.index()); }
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
