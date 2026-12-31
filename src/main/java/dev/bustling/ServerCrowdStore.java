package dev.bustling;
import net.minecraftforge.event.TickEvent;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Server-owned metadata. Device changes follow the placed block's lifecycle. */
public final class ServerCrowdStore {
    private static final double MAX_DEVICE_REACH_SQUARED = 70 * 70;
    private static final Gson GSON = new Gson();
    private static volatile CrowdData.Root data = new CrowdData.Root();
    private static volatile List<CrowdData.Emitter> emittersSnapshot = List.of();
    private static boolean writable = true;
    private static long revision;
    private static long journalBytes, journalChangedAt, lastCheckpointAttempt;
    private static boolean checkpointRequired;
    private static final Map<String, CrowdData.Emitter> DEVICES = new LinkedHashMap<>();
    private static final Map<String, Integer> PENDING_POWER = new LinkedHashMap<>();
    private static final Map<ServerPlayer, Long> LAST_REFRESH = new WeakHashMap<>();
    private static long powerReconcileTick;

    private record ClientEdit(long sequence, List<CrowdEdits.Change> changes, List<String> removedDiffusers,
                              boolean refresh) {}

    private ServerCrowdStore() {}

    private static Path legacyFile() {
        return FMLPaths.CONFIGDIR.get().resolve("bustling/server").resolve(CrowdData.worldKey()).resolve("data.json");
    }

    public static Path file() {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? legacyFile() : server.getWorldPath(LevelResource.ROOT).resolve("data/bustling.json");
    }

    public static String toJson() {
        return GSON.toJson(data);
    }

    static String networkJson(long acknowledged) {
        return networkJson(acknowledged, true);
    }

    static String networkJson(long acknowledged, boolean accepted) {
        return GSON.toJson(new CrowdEdits.Snapshot(data.emitters, CrowdEdits.PROTOCOL, acknowledged, accepted));
    }

    static long revision() { return revision; }

    static CrowdEdits.Delta fullSnapshot() {
        return new CrowdEdits.Delta(revision, true, data.emitters, List.of(), 0, true);
    }

    static boolean writable() { return writable; }

    static List<CrowdData.Emitter> emitters() { return emittersSnapshot; }

    private static void refreshEmittersSnapshot() {
        emittersSnapshot = data == null || data.emitters == null || data.emitters.isEmpty()
                ? List.of() : List.copyOf(data.emitters);
    }

    static Map<String, Integer> devicePowers() {
        var out = new LinkedHashMap<String, Integer>();
        for (CrowdData.Emitter device : DEVICES.values()) {
            if (Boolean.TRUE.equals(device.redstoneControlled)) {
                out.put(device.id, Compat1201.clamp(device.redstonePower, 0, 15));
            }
        }
        return out;
    }

    static StructureLayoutProfile captureStructure(ServerLevel level, BlockPos origin, Vec3i size) throws IOException {
        return StructureLayoutProfile.capture(data.emitters, level.dimension().location().toString(), origin, size);
    }

    static void insertStructureLayouts(ServerLevel level, List<CrowdData.Emitter> layouts) {
        if (!writable || layouts.isEmpty()) return;
        var keys = new HashSet<CrowdEdits.Key>();
        for (var row : data.emitters) keys.add(CrowdEdits.key(row));
        var additions = new ArrayList<CrowdData.Emitter>();
        for (var row : layouts) {
            if (!SablePlots.validSpace(level, row, null) || !keys.add(CrowdEdits.key(row))) continue;
            if (SoundDeviceData.isAnyDevice(row)) {
                BlockPos pos = StructureLayoutProfile.anchor(row);
                boolean loaded = level.hasChunkAt(pos);
                if (loaded && !level.getBlockState(pos).is(Blocks.SPAWNER)) continue;
                if (Boolean.TRUE.equals(row.redstoneControlled)) {
                    int p = loaded ? level.getBestNeighborSignal(pos) : 0;
                    row.redstonePower = p;
                    row.enabled = p > 0;
                }
            }
            additions.add(row);
        }
        if (additions.isEmpty()) return;
        var next = new CrowdData.Root();
        next.emitters = new ArrayList<>(data.emitters);
        next.emitters.addAll(additions);
        var delta = new CrowdEdits.Delta(revision + 1, false, additions, List.of(), 0, true);
        try {
            persistEdit(next, delta);
        } catch (IOException | RuntimeException error) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Could not save placed structure layouts", error);
            return;
        }
        install(next);
        revision++;
        for (var row : additions) {
            if (!SoundDeviceData.isAnyDevice(row)) continue;
            BlockPos pos = StructureLayoutProfile.anchor(row);
            if (level.hasChunkAt(pos)) DeviceBlocks.prepareSpawner(level, pos);
        }
        BustlingNet.publish(delta, null, 0);
    }

    private static CrowdData.Root decodeSave(String input) {
        CrowdData.Root next = GSON.fromJson(input, CrowdData.Root.class);
        if (next == null || next.emitters == null) throw new IllegalArgumentException("Missing crowd layouts");
        var keys = new HashSet<CrowdEdits.Key>();
        for (CrowdData.Emitter emitter : next.emitters) {
            if (emitter == null) throw new IllegalArgumentException("Null crowd layout");
            emitter.normalizeType();
            if (emitter.dim == null || emitter.dim.isBlank()) emitter.dim = "minecraft:overworld";
            if (!CrowdEdits.valid(emitter)) throw new IllegalArgumentException("Invalid crowd layout " + emitter.id);
            while (!keys.add(CrowdEdits.key(emitter))) {
                if (SoundDeviceData.isAnyDevice(emitter)) throw new IllegalArgumentException("Duplicate device " + emitter.id);
                emitter.id = emitter.type + "-" + UUID.randomUUID();
            }
            if (DiffuserData.isDiffuser(emitter)) {
                DiffuserData.refresh(emitter);
                if (Boolean.TRUE.equals(emitter.redstoneControlled)) {
                    emitter.enabled = false;
                    emitter.redstonePower = 0;
                }
            } else if (SoundDeviceData.isSoundDevice(emitter)) {
                SoundDeviceData.refresh(emitter);
                if (Boolean.TRUE.equals(emitter.redstoneControlled)) {
                    emitter.enabled = false;
                    emitter.redstonePower = 0;
                }
            }
        }
        return next;
    }

    private static void install(CrowdData.Root next) {
        Map<String, Integer> prevPowers = new HashMap<>();
        for (CrowdData.Emitter old : DEVICES.values()) {
            prevPowers.put(old.id, old.redstonePower);
        }
        data = next;
        refreshEmittersSnapshot();
        DEVICES.clear();
        for (CrowdData.Emitter emitter : data.emitters) {
            if (SoundDeviceData.isAnyDevice(emitter)) {
                if (emitter.redstonePower == 0 && prevPowers.containsKey(emitter.id)
                        && Boolean.TRUE.equals(emitter.redstoneControlled)) {
                    int prev = prevPowers.get(emitter.id);
                    if (emitter.enabled && prev > 0) emitter.redstonePower = prev;
                }
                DEVICES.put(emitter.id, emitter);
            }
        }
        PENDING_POWER.keySet().retainAll(DEVICES.keySet());
    }

    public static void applyJson(String input) {
        try {
            install(decodeSave(input));
            revision++;
        } catch (RuntimeException error) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Rejected malformed crowd metadata", error);
        }
    }

    public static void applyClientJson(String input) {
        handleClientEdit(input, null);
    }

    public static void handleClientEdit(String input, ServerPlayer sender) {
        if (sender == null) return;
        long sequence = 0;
        CrowdEdits.Delta delta = null;
        try {
            ClientEdit packet = GSON.fromJson(input, ClientEdit.class);
            if (packet == null) return;
            sequence = packet.sequence();
            if (packet.refresh() && sequence == 0) {
                long now = System.nanoTime();
                Long last = LAST_REFRESH.get(sender);
                if (last == null || now - last >= 2_000_000_000L) {
                    LAST_REFRESH.put(sender, now);
                    BustlingNet.sendLayouts(sender);
                }
                return;
            }
            if (writable && packet.removedDiffusers() != null && packet.removedDiffusers().size() == 1) {
                removeDeviceBlock(sender, Compat1201.first(packet.removedDiffusers()));
                return;
            }
            if (writable && sequence > 0 && packet.changes() != null && !packet.changes().isEmpty()
                    && packet.changes().size() <= CrowdEdits.MAX_TRANSACTION) delta = applyChanges(sender, packet.changes());
        } catch (RuntimeException | IOException error) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Rejected malformed crowd edit", error);
        }
        if (delta == null) BustlingNet.acknowledge(sender, sequence, false);
        else BustlingNet.publish(delta, sender, sequence);
    }

    private static CrowdEdits.Delta applyChanges(ServerPlayer sender, List<CrowdEdits.Change> changes) throws IOException {
        if (sender.isSpectator() || !sender.getAbilities().mayBuild) return null;
        var current = new LinkedHashMap<CrowdEdits.Key, CrowdData.Emitter>();
        for (CrowdData.Emitter emitter : data.emitters) current.put(CrowdEdits.key(emitter), emitter);
        var seen = new HashSet<CrowdEdits.Key>();
        var deviceChanges = new ArrayList<CrowdData.Emitter>();
        for (CrowdEdits.Change change : changes) {
            if (change == null || !CrowdEdits.validKey(change.key()) || !seen.add(change.key())) return null;
            CrowdData.Emitter previous = current.get(change.key());
            if (!Objects.equals(change.before(), CrowdEdits.value(previous))) return null;
            CrowdData.Emitter next = change.after() == null ? null : GSON.fromJson(change.after(), CrowdData.Emitter.class);
            if (next != null) {
                next.normalizeType();
                if (!CrowdEdits.valid(next) || !change.key().equals(CrowdEdits.key(next))
                        || next.subLevel != null && !SoundDeviceData.isAnyDevice(next)
                        || !SablePlots.validSpace(sender.serverLevel(), next, next.subLevel)) return null;
            }
            if (previous == null && next == null) return null;
            if (!canEdit(sender, previous == null ? next : previous) || next != null && !canEdit(sender, next)) return null;
            if (DiffuserData.isDiffuser(previous) || DiffuserData.isDiffuser(next)) {
                if (!DiffuserData.isDiffuser(previous) || !DiffuserData.isDiffuser(next)) return null;
                var device = GSON.fromJson(GSON.toJsonTree(previous), CrowdData.Emitter.class);
                device.redstonePower = previous.redstonePower;
                CrowdSettings.applyDeviceSettings(device, next);
                if (next.redstoneControlled != null) device.redstoneControlled = next.redstoneControlled;
                device.redstoneTiered = null;
                deviceChanges.add(device);
                current.put(change.key(), device);
            } else if (SoundDeviceData.isSoundDevice(previous) || SoundDeviceData.isSoundDevice(next)) {
                if (!SoundDeviceData.isSoundDevice(previous) || !SoundDeviceData.isSoundDevice(next)) return null;
                var device = GSON.fromJson(GSON.toJsonTree(previous), CrowdData.Emitter.class);
                device.redstonePower = previous.redstonePower;
                SoundDeviceData.applySettings(device, next);
                deviceChanges.add(device);
                current.put(change.key(), device);
            } else if (next == null) {
                current.remove(change.key());
            } else {
                if (JurisdictionZones.isJurisdiction(next) && next.polygon != null
                        && JurisdictionZones.overlapsAny(new ArrayList<>(current.values()), next.dim, next.polygon, next.id)) {
                    return null;
                }
                current.put(change.key(), next);
            }
        }
        var changedPowerLevels = new LinkedHashMap<String, Integer>();
        for (CrowdData.Emitter device : deviceChanges) {
            CrowdData.Emitter previous = DEVICES.get(device.id);
            boolean nowRed = Boolean.TRUE.equals(device.redstoneControlled);
            boolean prevRed = previous != null && Boolean.TRUE.equals(previous.redstoneControlled);
            if (nowRed != prevRed) {
                int power = nowRed ? readDevicePowerLevel(device, sender) : 0;
                device.redstonePower = power;
                device.enabled = !nowRed || power > 0;
                changedPowerLevels.put(device.id, power);
            }
        }
        CrowdData.Root next = new CrowdData.Root();
        next.emitters = new ArrayList<>(current.values());
        var upserts = new ArrayList<CrowdData.Emitter>();
        var removals = new ArrayList<CrowdEdits.Key>();
        for (var change : changes) {
            if (change.after() == null) removals.add(change.key());
            else upserts.add(current.get(change.key()));
        }
        var delta = new CrowdEdits.Delta(revision + 1, false, upserts, removals, 0, true);
        persistEdit(next, delta);
        install(next);
        PENDING_POWER.putAll(changedPowerLevels);
        revision++;
        return delta;
    }

    private static boolean canEdit(ServerPlayer sender, CrowdData.Emitter emitter) {
        ServerLevel level = sender.serverLevel();
        if (!level.dimension().location().toString().equals(emitter.dim)) return false;
        if (SoundDeviceData.isAnyDevice(emitter)) {
            BlockPos pos = BlockPos.containing(emitter.a[0], emitter.a[1] - .5, emitter.a[2]);
            return deviceReach(sender, emitter)
                    && level.hasChunkAt(pos) && level.mayInteract(sender, pos) && level.getBlockState(pos).is(Blocks.SPAWNER);
        }
        if (JurisdictionZones.isJurisdiction(emitter)) {
            return level.mayInteract(sender, sender.blockPosition());
        }
        List<double[]> points = emitter.isLine() && !emitter.path.isEmpty() ? emitter.path
                : emitter.polygon != null && !emitter.polygon.isEmpty() ? emitter.polygon : List.of(emitter.a, emitter.b);
        return points.stream().allMatch(point -> level.mayInteract(sender, BlockPos.containing(point[0], point[1], point[2])));
    }

    private static int readDevicePowerLevel(CrowdData.Emitter device, ServerPlayer sender) {
        if (sender == null || sender.getServer() == null) return 0;
        ResourceLocation dimension = ResourceLocation.tryParse(device.dim);
        if (dimension == null) return 0;
        ServerLevel level = sender.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        BlockPos pos = BlockPos.containing(device.a[0], device.a[1] - .5, device.a[2]);
        if (level == null || !level.hasChunkAt(pos) || !level.getBlockState(pos).is(Blocks.SPAWNER)) return 0;
        DeviceBlocks.prepareSpawner(level, pos);
        return Compat1201.clamp(level.getBestNeighborSignal(pos), 0, 15);
    }

    public static CrowdData.Emitter deviceAt(ServerLevel level, BlockPos pos) {
        CrowdData.Emitter d = DEVICES.get(DeviceBlocks.key(level, pos));
        if (d != null && SablePlots.validSpace(level, d, d.subLevel)) return d;
        CrowdData.Emitter s = DEVICES.get(DeviceBlocks.soundKey(level, pos));
        if (s != null && SablePlots.validSpace(level, s, s.subLevel)) return s;
        return null;
    }

    public static void refreshDevicePower(ServerLevel level, BlockPos pos) {
        CrowdData.Emitter device = deviceAt(level, pos);
        if (device == null || !Boolean.TRUE.equals(device.redstoneControlled)) return;
        int power = Compat1201.clamp(level.getBestNeighborSignal(pos), 0, 15);
        boolean powered = power > 0;
        if (device.enabled == powered && device.redstonePower == power) return;
        device.enabled = powered;
        device.redstonePower = power;
        PENDING_POWER.put(device.id, power);
    }

    static void flushDevicePower(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // 1Hz lightweight reconciliation so redstone-controlled Diffusers & Sound Devices whose levers/torches
        // were already ON before server startup or chunk load sync automatically without needing a manual toggle!
        var server = event.getServer();
        if (server != null && !DEVICES.isEmpty() && (++powerReconcileTick % 20L == 0L)) {
            for (CrowdData.Emitter device : DEVICES.values()) {
                if (device == null || !Boolean.TRUE.equals(device.redstoneControlled) || device.a == null || device.a.length < 3) continue;
                ResourceLocation dimLoc = ResourceLocation.tryParse(device.dim);
                if (dimLoc == null) continue;
                ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimLoc));
                if (level == null) continue;
                BlockPos pos = BlockPos.containing(device.a[0], device.a[1] - 0.5, device.a[2]);
                if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(Blocks.SPAWNER)) continue;
                int power = Compat1201.clamp(level.getBestNeighborSignal(pos), 0, 15);
                boolean powered = power > 0;
                if (device.enabled != powered || device.redstonePower != power) {
                    device.enabled = powered;
                    device.redstonePower = power;
                    PENDING_POWER.put(device.id, power);
                }
            }
        }
        if (PENDING_POWER.isEmpty()) return;
        BustlingNet.broadcastDevicePowerLevels(server, PENDING_POWER);
        PENDING_POWER.clear();
    }

    private static void removeDeviceBlock(ServerPlayer sender, String id) {
        if (id == null || sender.isSpectator() || !sender.getAbilities().mayBuild
                || !ToolItems.isRegion(sender.getMainHandItem())) return;
        ServerLevel level = sender.serverLevel();
        String dimension = level.dimension().location().toString();
        for (CrowdData.Emitter e : data.emitters) {
            if (!id.equals(e.id) || !SoundDeviceData.isAnyDevice(e) || !dimension.equals(e.dim)) continue;
            if (DiffuserData.isDiffuser(e) && !DiffuserData.valid(e)) continue;
            if (SoundDeviceData.isSoundDevice(e) && !SoundDeviceData.valid(e)) continue;
            double centerY = e.a[1] - .5;
            if (!deviceReach(sender, e)) return;
            BlockPos pos = BlockPos.containing(e.a[0], centerY, e.a[2]);
            if (!level.hasChunkAt(pos) || !level.mayInteract(sender, pos)) return;
            BlockState state = level.getBlockState(pos);
            if (!state.is(Blocks.SPAWNER)) return;
            if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, sender))) return;
            if (level.getBlockState(pos).is(Blocks.SPAWNER)
                    && level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) {
                removeDiffuser(id);
            }
            return;
        }
    }

    private static boolean deviceReach(ServerPlayer sender, CrowdData.Emitter device) {
        if (!SablePlots.validSpace(sender.serverLevel(), device, device.subLevel)) return false;
        var local = new Vec3(device.a[0], device.a[1] - .5, device.a[2]);
        var pos = SablePlots.project(sender.serverLevel(), local);
        return sender.distanceToSqr(pos.x, pos.y, pos.z) <= MAX_DEVICE_REACH_SQUARED;
    }

    public static void placeDiffuser(String dimension, int x, int y, int z) {
        placeDiffuser(dimension, x, y, z, null);
    }

    static void placeDiffuser(String dimension, int x, int y, int z, UUID subLevel) {
        if (!writable) return;
        String soundId = SoundDeviceData.key(dimension, x, y, z);
        if (DEVICES.containsKey(soundId)) removeDiffuser(soundId);
        String id = DiffuserData.key(dimension, x, y, z);
        var previous = DEVICES.get(id);
        if (previous != null) {
            if (Objects.equals(previous.subLevel, subLevel)) return;
            data.emitters.remove(previous);
            PENDING_POWER.remove(id);
        }
        CrowdData.Emitter device = DiffuserData.create(dimension, x, y, z);
        device.subLevel = subLevel;
        DEVICES.put(id, device);
        data.emitters.add(device);
        refreshEmittersSnapshot();
        saveDeviceChange(List.of(device), List.of());
    }

    static void placeSoundDevice(String dimension, int x, int y, int z, UUID subLevel) {
        placeSoundDevice(dimension, x, y, z, subLevel, SoundDeviceData.MOUNT_FLOOR);
    }

    static void placeSoundDevice(String dimension, int x, int y, int z, UUID subLevel, String mount) {
        if (!writable) return;
        String diffId = DiffuserData.key(dimension, x, y, z);
        if (DEVICES.containsKey(diffId)) removeDiffuser(diffId);
        String id = SoundDeviceData.key(dimension, x, y, z);
        var previous = DEVICES.get(id);
        if (previous != null) {
            if (Objects.equals(previous.subLevel, subLevel)) return;
            data.emitters.remove(previous);
            PENDING_POWER.remove(id);
        }
        CrowdData.Emitter device = SoundDeviceData.create(dimension, x, y, z, mount);
        device.subLevel = subLevel;
        DEVICES.put(id, device);
        data.emitters.add(device);
        refreshEmittersSnapshot();
        saveDeviceChange(List.of(device), List.of());
    }

    public static void removeDiffuser(String id) {
        if (!writable) return;
        var removed = DEVICES.remove(id);
        if (removed == null) return;
        PENDING_POWER.remove(id);
        if (data.emitters.remove(removed)) {
            refreshEmittersSnapshot();
            saveDeviceChange(List.of(), List.of(CrowdEdits.key(removed)));
        }
    }

    static void removeDeviceAt(ServerLevel level, BlockPos pos) {
        removeDiffuser(DeviceBlocks.key(level, pos));
        removeDiffuser(DeviceBlocks.soundKey(level, pos));
    }

    public static boolean hasDevice(ServerLevel level, BlockPos pos) {
        return deviceAt(level, pos) != null;
    }

    public static void load() {
        writable = false;
        revision = 0;
        journalBytes = journalChangedAt = lastCheckpointAttempt = 0;
        checkpointRequired = false;
        LayoutPayloads.resetServer();
        LAST_REFRESH.clear();
        install(new CrowdData.Root());
        PENDING_POWER.clear();
        Path path = file();
        try {
            if (!Files.notExists(path)) {
                var checkpoint = decodeSave(Files.readString(path, StandardCharsets.UTF_8));
                install(replayJournal(checkpoint, journal(path)));
            } else {
                if (Files.exists(journal(path))) throw new IOException("Missing base layout checkpoint");
                Path legacy = legacySource(path);
                if (legacy != null) install(decodeSave(Files.readString(legacy, StandardCharsets.UTF_8)));
                persist(data);
                if (legacy != null) {
                    try {
                        Files.writeString(migrationMarker(legacy), path.toString(), StandardCharsets.UTF_8,
                                StandardOpenOption.CREATE_NEW);
                    } catch (IOException error) {
                        System.getLogger("Bustling").log(System.Logger.Level.WARNING,
                                "Could not mark migrated crowd metadata " + legacy, error);
                    }
                }
            }
            writable = true;
        } catch (IOException | RuntimeException error) {
            System.getLogger("Bustling").log(System.Logger.Level.ERROR,
                    "Could not load crowd metadata. Writes are disabled to protect " + path, error);
        }
    }

    private static Path migrationMarker(Path source) {
        return source.resolveSibling(source.getFileName() + ".migrated");
    }

    private static Path legacySource(Path target) {
        Path config = FMLPaths.CONFIGDIR.get();
        for (Path candidate : List.of(legacyFile(), config.resolve("bustling.json"), config.resolve("crowdflow.json"))) {
            if (!candidate.equals(target) && Files.isRegularFile(candidate) && Files.notExists(migrationMarker(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    static Path journal(Path checkpoint) {
        return checkpoint.resolveSibling(checkpoint.getFileName() + ".journal");
    }

    private static CrowdData.Root replayJournal(CrowdData.Root checkpoint, Path path) throws IOException {
        var rows = new LinkedHashMap<CrowdEdits.Key, CrowdData.Emitter>();
        for (var emitter : checkpoint.emitters) rows.put(CrowdEdits.key(emitter), emitter);
        journalBytes = LayoutJournal.replay(path, json -> {
            var delta = GSON.fromJson(json, CrowdEdits.Delta.class);
            if (delta == null || delta.full() || delta.removals() == null || delta.upserts() == null) {
                throw new IllegalArgumentException("Invalid layout journal record");
            }
            for (var key : delta.removals()) {
                if (!CrowdEdits.validKey(key)) throw new IllegalArgumentException("Invalid layout journal key");
                rows.remove(key);
            }
            for (var emitter : delta.upserts()) {
                if (!CrowdEdits.valid(emitter)) throw new IllegalArgumentException("Invalid layout journal row");
                if (DiffuserData.isDiffuser(emitter)) {
                    DiffuserData.refresh(emitter);
                    if (Boolean.TRUE.equals(emitter.redstoneControlled)) {
                        emitter.enabled = false;
                        emitter.redstonePower = 0;
                    }
                } else if (SoundDeviceData.isSoundDevice(emitter)) {
                    SoundDeviceData.refresh(emitter);
                    if (Boolean.TRUE.equals(emitter.redstoneControlled)) {
                        emitter.enabled = false;
                        emitter.redstonePower = 0;
                    }
                }
                rows.put(CrowdEdits.key(emitter), emitter);
            }
        });
        checkpoint.emitters = new ArrayList<>(rows.values());
        return checkpoint;
    }

    private static void persistEdit(CrowdData.Root next, CrowdEdits.Delta delta) throws IOException {
        if (checkpointRequired || Files.notExists(file())) {
            compact(next);
            return;
        }
        try {
            journalBytes = LayoutJournal.append(journal(file()), GSON.toJson(delta));
            journalChangedAt = System.nanoTime();
        } catch (IOException error) {
            if (error.getSuppressed().length > 0) checkpointRequired = true;
            throw error;
        }
    }

    private static void persist(CrowdData.Root snapshot) throws IOException {
        Path path = file();
        Files.createDirectories(path.getParent());
        Path temp = path.resolveSibling("data.json.tmp");
        Files.writeString(temp, GSON.toJson(snapshot), StandardCharsets.UTF_8);
        try (var file = FileChannel.open(temp, StandardOpenOption.WRITE)) { file.force(true); }
        try {
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void compact(CrowdData.Root snapshot) throws IOException {
        persist(snapshot);
        try {
            Files.deleteIfExists(journal(file()));
            journalBytes = 0;
        } catch (IOException error) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Could not release the layout journal", error);
        }
        checkpointRequired = false;
    }

    private static void saveDeviceChange(List<CrowdData.Emitter> upserts, List<CrowdEdits.Key> removals) {
        var delta = new CrowdEdits.Delta(++revision, false, upserts, removals, 0, true);
        try {
            persistEdit(data, delta);
        } catch (IOException error) {
            checkpointRequired = true;
            System.getLogger("Bustling").log(System.Logger.Level.ERROR, "Could not save device metadata", error);
        }
        BustlingNet.publish(delta, null, 0);
    }

    static void checkpointIdle(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!writable || !checkpointRequired && journalBytes < 4L * 1024 * 1024) return;
        long now = System.nanoTime();
        if (lastCheckpointAttempt != 0 && now - lastCheckpointAttempt < LayoutTransfer.TIMEOUT
                || journalBytes < 16L * 1024 * 1024 && now - journalChangedAt < 2_000_000_000L) return;
        lastCheckpointAttempt = now;
        save();
    }

    public static void save() {
        if (!writable) return;
        try {
            compact(data);
        } catch (IOException error) {
            System.getLogger("Bustling").log(System.Logger.Level.ERROR, "Could not save crowd metadata", error);
        }
    }
}
