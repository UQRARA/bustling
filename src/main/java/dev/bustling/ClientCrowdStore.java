package dev.bustling;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.Objects;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.storage.LevelResource;

/** Local metadata cache. Device deletion waits for the server's authoritative snapshot. */
public final class ClientCrowdStore {
    private static final Gson GSON = new Gson();
    private static final Map<String, JsonElement> DIFFUSER_SYNC = new LinkedHashMap<>();
    private static final Map<String, Integer> LIVE_POWER = new LinkedHashMap<>();
    private static final ArrayDeque<PendingEdit> PENDING_EDITS = new ArrayDeque<>();
    private static final LinkedHashMap<CrowdEdits.Key, CrowdData.Emitter> SERVER_ROWS = new LinkedHashMap<>();
    private static final LayoutTransfer.Assembly SYNC = new LayoutTransfer.Assembly();
    private static final int MAX_PENDING = 32;
    private static final long REFRESH_RETRY_BASE = 2_000_000_000L;
    private static long serverRevision = -1;
    private static long refreshSentAt;
    private static boolean refreshNeeded;
    private static long nextRefreshRetryAt;
    private static int refreshFailures;
    private static String syncNotice = "";
    private record PendingEdit(CrowdEdits.Request request, long sentAt) {}
    private static Map<CrowdEdits.Key, JsonObject> known = Map.of();
    private static boolean synchronizedEdits;
    private static Path worldFile;
    private static boolean localWritable = true;
    private static long editSequence;
    private static final long REMOVAL_TIMEOUT = 2_000_000_000L;
    private static PendingRemoval pendingRemoval;
    private record PendingRemoval(String id, ClientLevel level, long sentAt) {}

    private ClientCrowdStore() {}

    public static void removeDevice(String id) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || id == null || !DIFFUSER_SYNC.containsKey(id) || !canSend(mc)) return;
        long now = System.nanoTime();
        if (pendingRemoval != null && pendingRemoval.level() == level
                && now - pendingRemoval.sentAt() < REMOVAL_TIMEOUT) return;

        JsonArray removals = new JsonArray();
        removals.add(id);
        JsonObject packet = new JsonObject();
        packet.add("removedDiffusers", removals);
        pendingRemoval = new PendingRemoval(id, level, now);
        try {
            sendEdit(GSON.toJson(packet));
        } catch (RuntimeException unavailable) {
            pendingRemoval = null;
        }
    }

    public static void applyJson(String json) {
        try {
            var snapshot = GSON.fromJson(json, CrowdEdits.Snapshot.class);
            if (snapshot == null) return;
            var decoded = rows(snapshot.emitters());
            if (decoded == null) return;
            SERVER_ROWS.clear();
            SERVER_ROWS.putAll(decoded);
            synchronizedEdits = snapshot.editProtocol() == CrowdEdits.PROTOCOL;
            refreshSentAt = 0;
            refreshNeeded = false;
            nextRefreshRetryAt = 0;
            refreshFailures = 0;
            if (!synchronizedEdits) PENDING_EDITS.clear();
            reconcile(snapshot.editAck(), snapshot.editAccepted(), null);
        } catch (RuntimeException malformed) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Could not read crowd synchronization", malformed);
        }
    }

    static void applyPart(LayoutTransfer.Part part) {
        String json = SYNC.append(part, System.nanoTime(), LayoutTransfer.SYNC_BYTES);
        if (json == null) return;
        try {
            var delta = GSON.fromJson(json, CrowdEdits.Delta.class);
            if (delta == null || delta.revision() < 0 || delta.removals() == null) return;
            if ((refreshSentAt != 0 || refreshNeeded) && !delta.full()) return;
            var upserts = rows(delta.upserts());
            if (upserts == null) return;
            Set<CrowdEdits.Key> removals = new LinkedHashSet<>();
            for (var key : delta.removals()) {
                if (!CrowdEdits.validKey(key) || !removals.add(key) || upserts.containsKey(key)) return;
            }
            boolean inReplay = ServerCrowdCompute.isReplayServer(Minecraft.getInstance().getSingleplayerServer());
            if (delta.full()) {
                if (!removals.isEmpty() || !inReplay && delta.revision() < serverRevision) return;
                SERVER_ROWS.clear();
            } else {
                boolean changed = !upserts.isEmpty() || !removals.isEmpty();
                if (serverRevision < 0 || delta.revision() != serverRevision + (changed ? 1 : 0)) {
                    recover("notice.layout_resync");
                    return;
                }
                for (var key : removals) {
                    SERVER_ROWS.remove(key);
                    LIVE_POWER.remove(key.id());
                }
            }
            SERVER_ROWS.putAll(upserts);
            serverRevision = delta.revision();
            synchronizedEdits = true;
            refreshSentAt = 0;
            refreshNeeded = false;
            nextRefreshRetryAt = 0;
            refreshFailures = 0;
            removals.addAll(upserts.keySet());
            reconcile(delta.editAck(), delta.editAccepted(), delta.full() ? null : removals);
        } catch (RuntimeException malformed) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Could not read layout update", malformed);
            recover("notice.layout_resync");
        }
    }

    private static Map<CrowdEdits.Key, CrowdData.Emitter> rows(List<CrowdData.Emitter> rows) {
        if (rows == null) return null;
        var decoded = new LinkedHashMap<CrowdEdits.Key, CrowdData.Emitter>();
        for (var emitter : rows) {
            if (emitter == null) return null;
            emitter.normalizeType();
            if (emitter.dim == null || emitter.dim.isBlank()) emitter.dim = "minecraft:overworld";
            if (!CrowdEdits.valid(emitter) || decoded.putIfAbsent(CrowdEdits.key(emitter), emitter) != null) return null;
        }
        return decoded;
    }

    private static void reconcile(long ack, boolean accepted, Set<CrowdEdits.Key> affected) {
        if (affected != null) {
            for (var pending : PENDING_EDITS) for (var change : pending.request().changes()) affected.add(change.key());
        }
        boolean mine = false;
        while (!PENDING_EDITS.isEmpty() && Compat1201.first(PENDING_EDITS).request().sequence() <= ack) {
            if (Compat1201.removeFirst(PENDING_EDITS).request().sequence() == ack) mine = true;
        }
        if (mine && !accepted) {
            syncNotice = "notice.layout_rejected";
            ToolHud.notify(Texts.tr(syncNotice));
        } else if (mine && PENDING_EDITS.isEmpty() && syncNotice.isEmpty()) {
            syncNotice = "planner.saved";
        }

        var effective = new LinkedHashMap<>(SERVER_ROWS);
        for (var pending : PENDING_EDITS) {
            var changes = pending.request().changes();
            if (!changes.stream().allMatch(change -> Objects.equals(change.before(), CrowdEdits.value(effective.get(change.key()))))) continue;
            for (var change : changes) {
                if (change.after() == null) {
                    effective.remove(change.key());
                } else {
                    var previous = effective.get(change.key());
                    var next = GSON.fromJson(change.after(), CrowdData.Emitter.class);
                    if (SoundDeviceData.isAnyDevice(previous)) {
                        boolean turningOnRed = Boolean.TRUE.equals(next.redstoneControlled) && !Boolean.TRUE.equals(previous.redstoneControlled);
                        boolean turningOffRed = !Boolean.TRUE.equals(next.redstoneControlled) && Boolean.TRUE.equals(previous.redstoneControlled);
                        if (turningOnRed) {
                            next.enabled = false;
                            next.redstonePower = 0;
                        } else if (turningOffRed) {
                            next.enabled = true;
                            next.redstonePower = 0;
                        } else {
                            next.enabled = previous.enabled;
                            next.redstonePower = previous.redstonePower;
                        }
                    }
                    effective.put(change.key(), next);
                }
            }
        }

        var existing = new LinkedHashMap<CrowdEdits.Key, CrowdData.Emitter>();
        for (var emitter : CrowdData.EMITTERS) existing.put(CrowdEdits.key(emitter), emitter);
        var display = new ArrayList<CrowdData.Emitter>(effective.size());
        var versions = new LinkedHashMap<CrowdEdits.Key, JsonObject>(known);
        if (affected == null) {
            versions.clear();
            DIFFUSER_SYNC.clear();
        } else {
            for (var key : affected) {
                versions.remove(key);
                if (SoundDeviceData.isDeviceId(key.id())) DIFFUSER_SYNC.remove(key.id());
            }
        }
        for (var entry : effective.entrySet()) {
            var key = entry.getKey();
            var before = existing.get(key);
            if (before != null && affected != null && !affected.contains(key)) {
                display.add(before);
                continue;
            }
            var serialized = GSON.toJsonTree(entry.getValue());
            var row = before != null && GSON.toJsonTree(before).equals(serialized)
                    ? before : GSON.fromJson(serialized, CrowdData.Emitter.class);
            if (SoundDeviceData.isAnyDevice(row)) {
                Integer savedPower = LIVE_POWER.get(row.id);
                if (savedPower != null) {
                    row.redstonePower = savedPower;
                } else if (before != null) {
                    row.redstonePower = before.redstonePower;
                } else if (Boolean.TRUE.equals(row.redstoneControlled) && row.enabled) {
                    row.redstonePower = 15;
                }
            }
            display.add(row);
            versions.put(key, CrowdEdits.value(row));
            var confirmed = SERVER_ROWS.get(key);
            if (SoundDeviceData.isAnyDevice(confirmed)) DIFFUSER_SYNC.put(row.id, GSON.toJsonTree(confirmed));
        }
        if (!CrowdData.EMITTERS.equals(display)) {
            CrowdData.EMITTERS.clear();
            CrowdData.EMITTERS.addAll(display);
            if (CrowdData.reloadListener != null) CrowdData.reloadListener.run();
            WorldSystem.invalidate();
        }
        known = versions;
        LayoutHistory.sync(known);
        ToolModels.refreshDevices();
        if (pendingRemoval != null) {
            var attempt = pendingRemoval;
            boolean current = attempt.level() == Minecraft.getInstance().level
                    && System.nanoTime() - attempt.sentAt() < REMOVAL_TIMEOUT;
            if (!current || !DIFFUSER_SYNC.containsKey(attempt.id())) {
                pendingRemoval = null;
                if (current) ToolSounds.deleted();
            }
        }
    }

    private static void recover(String key) {
        if (ServerCrowdCompute.isReplayServer(Minecraft.getInstance().getSingleplayerServer())) return;
        PENDING_EDITS.clear();
        reconcile(0, true, null);
        syncNotice = key;
        ToolHud.notify(Texts.tr(key));
        if (!fragmented()) return;
        synchronizedEdits = false;
        refreshNeeded = true;
        long now = System.nanoTime();
        if (refreshSentAt != 0 && now - refreshSentAt < LayoutTransfer.TIMEOUT) return;
        refreshSentAt = 0;
        trySendRefresh(now);
    }

    private static void trySendRefresh(long now) {
        if (!refreshNeeded || refreshSentAt != 0 || !fragmented()) return;
        if (nextRefreshRetryAt != 0 && now - nextRefreshRetryAt < 0) return;
        try {
            sendEdit("{\"refresh\":true}");
            refreshSentAt = now;
            nextRefreshRetryAt = 0;
            refreshFailures = 0;
        } catch (RuntimeException unavailable) {
            refreshSentAt = 0;
            refreshFailures = Math.min(refreshFailures + 1, 4);
            long backoff = Math.min(LayoutTransfer.TIMEOUT, REFRESH_RETRY_BASE << (refreshFailures - 1));
            nextRefreshRetryAt = now + backoff;
        }
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.player != null && mc.screen == null) {
            PlannerTerrain.captureNearby(mc);
        }
        long now = System.nanoTime();
        if (!PENDING_EDITS.isEmpty() && now - Compat1201.first(PENDING_EDITS).sentAt() >= LayoutTransfer.TIMEOUT) {
            recover("notice.layout_timeout");
        } else if (refreshSentAt != 0 && now - refreshSentAt >= LayoutTransfer.TIMEOUT && fragmented()) {
            refreshSentAt = 0;
            refreshNeeded = true;
            if (!"notice.layout_timeout".equals(syncNotice)) {
                syncNotice = "notice.layout_timeout";
                ToolHud.notify(Texts.tr(syncNotice));
            }
            trySendRefresh(now);
        } else if (refreshNeeded && refreshSentAt == 0 && fragmented()) {
            trySendRefresh(now);
        }
    }

    static String syncStatus() {
        if (!PENDING_EDITS.isEmpty()) return Texts.tr("notice.layout_sending");
        return syncNotice.isEmpty() || syncNotice.equals("planner.saved") ? "" : Texts.tr(syncNotice);
    }

    static void applyDevicePower(String id, boolean powered) {
        applyDevicePower(id, powered, powered ? 15 : 0);
    }

    static void applyDevicePower(String id, boolean powered, int power) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) FabricPackets.Client.notePower(connection);
        if (id == null) return;
        int clamped = Compat1201.clamp(power, 0, 15);
        boolean active = powered && clamped > 0;
        LIVE_POWER.put(id, clamped);
        JsonElement snapshot = DIFFUSER_SYNC.get(id);
        for (var authoritative : SERVER_ROWS.values()) {
            if (id.equals(authoritative.id) && SoundDeviceData.isAnyDevice(authoritative)) {
                if (Boolean.TRUE.equals(authoritative.redstoneControlled)) {
                    authoritative.enabled = active;
                }
                authoritative.redstonePower = clamped;
                break;
            }
        }
        for (CrowdData.Emitter emitter : CrowdData.EMITTERS) {
            if (!id.equals(emitter.id) || !SoundDeviceData.isAnyDevice(emitter)) continue;
            int prevPower = emitter.redstonePower;
            boolean tierEdge = ToolModels.analogTier(prevPower) != ToolModels.analogTier(clamped);
            if (!Boolean.TRUE.equals(emitter.redstoneControlled)) {
                emitter.redstonePower = clamped;
                if (tierEdge) ToolModels.refreshDevices();
                return;
            }
            if (snapshot != null && snapshot.isJsonObject()) {
                snapshot.getAsJsonObject().addProperty("enabled", active);
            }
            boolean changed = emitter.enabled != active || prevPower != clamped;
            emitter.enabled = active;
            emitter.redstonePower = clamped;
            if (tierEdge) ToolModels.refreshDevices();
            if (changed) {
                if (DiffuserData.isDiffuser(emitter)) {
                    WorldSystem.invalidate();
                } else if (SoundDeviceData.isSoundDevice(emitter)) {
                    SoundDevicePlayer.onRedstonePowerChanged(emitter, prevPower, clamped);
                }
            }
            return;
        }
    }

    static boolean supportsDevicePower() {
        var connection = Minecraft.getInstance().getConnection();
        return FabricPackets.Client.powerAvailable(connection) && canSend(Minecraft.getInstance());
    }

    public static void resetSession() {
        worldFile = null;
        localWritable = true;
        pendingRemoval = null;
        DIFFUSER_SYNC.clear();
        LIVE_POWER.clear();
        PENDING_EDITS.clear();
        SERVER_ROWS.clear();
        SYNC.clear();
        serverRevision = -1;
        refreshSentAt = 0;
        refreshNeeded = false;
        nextRefreshRetryAt = 0;
        refreshFailures = 0;
        syncNotice = "";
        known = Map.of();
        synchronizedEdits = false;
        editSequence = 0;
        CrowdData.EMITTERS.clear();
        LayoutHistory.reset();
        SelectionTool.areaPoints().clear();
        SelectionTool.activePath = null;
        EditTool.clear();
        ToolModels.clearDevices();
        ClientDevicePlacements.clear();
        SoundDevicePlayer.clear();
        WorldSystem.invalidate();
        WorldSystem.resetEnvironment();
        WorldClient.clear();
    }

    private static boolean canSend(Minecraft mc) {
        var connection = mc.getConnection();
        return connection != null && FabricPackets.hasClientChannel();
    }

    private static boolean fragmented() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && FabricPackets.hasClientChannel(LayoutPayloads.Edit.TYPE);
    }

    private static void sendEdit(String json) {
        if (fragmented()) {
            for (var part : LayoutTransfer.split(json, LayoutTransfer.EDIT_BYTES)) {
                if (!FabricPackets.Client.send(new LayoutPayloads.Edit(part))) {
                    throw new IllegalStateException("Layout edit channel closed");
                }
            }
        } else {
            if (json.length() > LayoutTransfer.LEGACY_CHARACTERS) throw new IllegalArgumentException("Layout edit exceeds legacy limit");
            if (!FabricPackets.Client.send(new EditPayload(json))) {
                throw new IllegalStateException("Legacy layout channel unavailable");
            }
        }
    }

    private static void sendChanges(Map<CrowdEdits.Key, JsonObject> current) {
        var changes = new ArrayList<CrowdEdits.Change>();
        current.forEach((key, after) -> {
            JsonObject before = known.get(key);
            if (SoundDeviceData.isDeviceId(key.id()) && before == null) return;
            if (!after.equals(before)) changes.add(new CrowdEdits.Change(key, before, after));
        });
        known.forEach((key, before) -> {
            if (!SoundDeviceData.isDeviceId(key.id()) && !current.containsKey(key)) {
                changes.add(new CrowdEdits.Change(key, before, null));
            }
        });
        if (changes.isEmpty()) return;
        int limit = fragmented() ? CrowdEdits.MAX_TRANSACTION : CrowdEdits.MAX_CHANGES;
        if (changes.size() > limit || PENDING_EDITS.size() >= MAX_PENDING) {
            recover("notice.layout_limit");
            return;
        }
        var request = new CrowdEdits.Request(++editSequence, changes);
        sendEdit(GSON.toJson(request));
        PENDING_EDITS.addLast(new PendingEdit(request, System.nanoTime()));
        syncNotice = "";
        known = new LinkedHashMap<>(current);
    }

    public static void selectSettings(CrowdData.Emitter e) {
        ToolConfig.pushEnabled = e.pushEnabled;
        ToolConfig.pushRadius = e.pushRadius;
        ToolConfig.slowLevel = e.slowLevel;
        ToolConfig.size = e.size;
        ToolConfig.groundMin = e.groundMin;
        ToolConfig.groundMax = e.groundMax;
    }

    private static Path clientFolder() { return LoaderBridge.configDir().resolve("bustling/client"); }

    private static Path legacyFile() { return clientFolder().resolve("data.json"); }

    public static Path file() { return worldFile == null ? legacyFile() : worldFile; }

    static Path spawnStateFile() {
        if (worldFile == null) return null;
        Path parent = worldFile.getParent();
        String name = worldFile.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return (parent == null ? clientFolder() : parent).resolve(base + "-spawns.json");
    }

    static boolean planningReady() {
        return synchronizedEdits || !canSend(Minecraft.getInstance()) && worldFile != null && localWritable;
    }

    static boolean canImportLegacy() {
        return worldFile != null && localWritable && !canSend(Minecraft.getInstance()) && Files.isRegularFile(legacyFile());
    }

    static int importLegacy(String dimension) throws IOException {
        if (!canImportLegacy()) return 0;
        var existing = CrowdEdits.values(CrowdData.EMITTERS);
        var incoming = read(legacyFile()).values().stream().filter(row -> dimension.equals(row.dim)
                && !SoundDeviceData.isAnyDevice(row) && !existing.containsKey(CrowdEdits.key(row))).toList();
        if (incoming.isEmpty()) return 0;
        CrowdData.EMITTERS.addAll(incoming);
        try {
            write(worldFile, CrowdData.toJson());
        } catch (IOException error) {
            CrowdData.EMITTERS.removeAll(incoming);
            throw error;
        }
        WorldSystem.invalidate();
        LayoutHistory.record();
        return incoming.size();
    }

    static void openWorld(Minecraft mc) {
        var integrated = mc.getSingleplayerServer();
        var remote = mc.getCurrentServer();
        var connection = mc.getConnection();
        String address = remote != null ? remote.ip : connection == null ? null
                : String.valueOf(connection.getConnection().getRemoteAddress());
        worldFile = ClientLayoutScope.file(clientFolder(),
                integrated == null ? null : integrated.getWorldPath(LevelResource.ROOT), address);
        if (worldFile == null || canSend(mc) || !Files.isRegularFile(worldFile)) return;
        try {
            CrowdData.EMITTERS.addAll(read(worldFile).values());
            LayoutHistory.sync();
            WorldSystem.invalidate();
            if (CrowdData.reloadListener != null) CrowdData.reloadListener.run();
        } catch (IOException | RuntimeException error) {
            localWritable = false;
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Could not load world-specific crowd metadata", error);
        }
    }

    private static Map<CrowdEdits.Key, CrowdData.Emitter> read(Path path) throws IOException {
        var saved = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), CrowdData.Root.class);
        if (saved == null || saved.emitters == null) throw new IOException("Missing saved layouts");
        var loaded = new LinkedHashMap<CrowdEdits.Key, CrowdData.Emitter>();
        for (var emitter : saved.emitters) {
            if (emitter == null) continue;
            emitter.normalizeType();
            if (emitter.dim == null || emitter.dim.isBlank()) emitter.dim = "minecraft:overworld";
            if (CrowdEdits.valid(emitter)) loaded.putIfAbsent(CrowdEdits.key(emitter), emitter);
        }
        return loaded;
    }

    public static void save() {
        CrowdPresence.markInteractiveEdit();
        PathBranches.normalize(CrowdData.EMITTERS);
        var current = LayoutHistory.record();
        WorldSystem.invalidate();
        if (canSend(Minecraft.getInstance())) {
            if (!synchronizedEdits) return;
            try {
                sendChanges(current);
            } catch (RuntimeException unavailable) {
                recover("notice.layout_limit");
            }
            return;
        }
        try {
            if (worldFile != null && localWritable) {
                write(worldFile, CrowdData.toJson());
                syncNotice = "";
            }
        } catch (IOException error) {
            syncNotice = "notice.layout_disk_error";
            ToolHud.notify(Texts.tr(syncNotice));
            System.getLogger("Bustling").log(System.Logger.Level.ERROR, "Could not save local crowd metadata", error);
        }
    }

    private static void write(Path path, String json) throws IOException {
        Files.createDirectories(path.getParent());
        Path temp = path.resolveSibling("data.json.tmp");
        Files.writeString(temp, json, StandardCharsets.UTF_8);
        try {
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unavailable) {
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
