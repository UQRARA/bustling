package dev.bustling;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.FileUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

/** Optional layout presets for vanilla template placement and generated structure starts. */
public final class CrowdStructureLayouts {
    private static final System.Logger LOG = System.getLogger("Bustling");
    private static final String SUFFIX = ".bustling.json";
    private static final Map<StructureTemplate, ResourceLocation> IDS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ConcurrentLinkedQueue<Insertion> INSERTIONS = new ConcurrentLinkedQueue<>();
    private static volatile PackProfiles profiles = new PackProfiles(Map.of(), Map.of());

    private record PackProfiles(Map<ResourceLocation, StructureLayoutProfile> templates,
                                Map<ResourceLocation, StructureLayoutProfile> starts) {}
    private record Insertion(ServerLevel level, List<CrowdData.Emitter> layouts) {}

    private CrowdStructureLayouts() {}

    static void reload(AddReloadListenerEvent event) {
        event.addListener(new SimplePreparableReloadListener<PackProfiles>() {
            @Override protected PackProfiles prepare(ResourceManager manager, ProfilerFiller profiler) {
                return new PackProfiles(readPack(manager, "bustling/structures"),
                        readPack(manager, "bustling/structure_starts"));
            }

            @Override protected void apply(PackProfiles loaded, ResourceManager manager, ProfilerFiller profiler) {
                profiles = loaded;
            }
        });
    }

    private static Map<ResourceLocation, StructureLayoutProfile> readPack(ResourceManager manager, String directory) {
        var converter = FileToIdConverter.json(directory);
        var loaded = new HashMap<ResourceLocation, StructureLayoutProfile>();
        converter.listMatchingResources(manager).forEach((name, resource) -> {
            try (var input = resource.open()) {
                loaded.put(converter.fileToId(name), StructureLayoutProfile.read(input));
            } catch (IOException | RuntimeException malformed) {
                LOG.log(System.Logger.Level.WARNING, "Skipped invalid structure layout profile " + name, malformed);
            }
        });
        return Map.copyOf(loaded);
    }

    public static void identify(StructureTemplate template, ResourceLocation id) { IDS.put(template, id); }

    public static void export(ServerLevel level, String name, BlockPos origin, Vec3i size) {
        var id = ResourceLocation.tryParse(name);
        if (id == null || !ServerCrowdStore.writable()) return;
        Path file;
        try {
            file = file(level, id, SUFFIX);
            var profile = ServerCrowdStore.captureStructure(level, origin, size);
            if (profile.layouts().isEmpty() && Files.notExists(file)) return;
            String hash = fingerprint(file(level, id, ".nbt"));
            byte[] contents = new StructureLayoutProfile(profile.version(), profile.layouts(), hash).encode();
            Files.createDirectories(file.getParent());
            Path temporary = Files.createTempFile(file.getParent(), "bustling-structure-", ".tmp");
            try {
                Files.write(temporary, contents);
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unavailable) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException | RuntimeException error) {
            LOG.log(System.Logger.Level.WARNING, "Could not export crowd layouts for " + id, error);
        }
    }

    private static Path file(ServerLevel level, ResourceLocation id, String suffix) throws IOException {
        Path root = level.getServer().getWorldPath(LevelResource.GENERATED_DIR).toAbsolutePath().normalize();
        Path directory = root.resolve(id.getNamespace()).resolve("structures").normalize();
        Path path = FileUtil.createPathToResource(directory, id.getPath(), suffix).normalize();
        if (!directory.startsWith(root) || !path.startsWith(directory) || !FileUtil.isPathPortable(path)) {
            throw new IOException("Invalid structure layout path");
        }
        return path;
    }

    private static String fingerprint(Path file) throws IOException {
        try (var input = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
            input.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(input.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static void templatePlaced(StructureTemplate template, ServerLevelAccessor world, BlockPos origin,
                                      StructurePlaceSettings settings) {
        if (!(world instanceof ServerLevel) && !(world instanceof WorldGenRegion)) return;
        ResourceLocation id = IDS.get(template);
        if (id == null) return;
        var profile = profiles.templates.get(id);
        if (world instanceof ServerLevel level) {
            try {
                Path file = file(level, id, SUFFIX);
                if (Files.isRegularFile(file)) {
                    try (var input = Files.newInputStream(file)) { profile = StructureLayoutProfile.read(input); }
                    if (profile.templateSha256() != null && !profile.templateSha256().equals(fingerprint(file(level, id, ".nbt")))) {
                        LOG.log(System.Logger.Level.WARNING, "Skipped crowd layouts that do not match structure " + id);
                        return;
                    }
                }
            } catch (IOException | RuntimeException error) {
                LOG.log(System.Logger.Level.WARNING, "Could not load crowd layouts for " + id, error);
                return;
            }
        }
        schedule(profile, world, origin, settings, settings.getBoundingBox(), "template:" + id);
    }

    public static void startPlaced(StructureStart start, WorldGenLevel world, BoundingBox clip) {
        var starts = profiles.starts;
        if (starts.isEmpty() || !start.isValid()) return;
        var id = world.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(start.getStructure());
        var profile = id == null ? null : starts.get(id);
        if (profile == null) return;
        var box = start.getPieces().get(0).getBoundingBox();
        var origin = new BlockPos(box.minX(), box.minY(), box.minZ());
        schedule(profile, world, origin, new StructurePlaceSettings(), clip, "start:" + id + ":" + start.getChunkPos().toLong());
    }

    private static void schedule(StructureLayoutProfile profile, ServerLevelAccessor world, BlockPos origin,
                                 StructurePlaceSettings settings, BoundingBox clip, String key) {
        if (profile == null || profile.layouts().isEmpty()) return;
        var level = world.getLevel();
        String dimension = level.dimension().location().toString();
        ChunkPos current = world instanceof WorldGenRegion region ? region.getCenter() : null;
        var layouts = new ArrayList<CrowdData.Emitter>();
        for (int i = 0; i < profile.layouts().size(); i++) {
            BlockPos anchor = profile.placementAnchor(i, origin, settings);
            if (clip != null && !clip.isInside(anchor) || world.isOutsideBuildHeight(anchor)) continue;
            if (current != null && !current.equals(new ChunkPos(anchor))) continue;
            var row = profile.instantiate(i, dimension, key, origin, settings);
            if (!CrowdEdits.valid(row)) continue;
            if (DiffuserData.isDiffuser(row) && !world.getBlockState(anchor).is(Blocks.SPAWNER)) continue;
            layouts.add(row);
        }
        if (!layouts.isEmpty()) INSERTIONS.add(new Insertion(level, List.copyOf(layouts)));
    }

    static void tick(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        drain(event.getServer(), 16); }

    static void stopping(ServerStoppingEvent event) { drain(event.getServer(), Integer.MAX_VALUE); }

    static void stopped(ServerStoppedEvent event) {
        INSERTIONS.removeIf(insertion -> insertion.level.getServer() == event.getServer());
    }

    private static void drain(MinecraftServer server, int batches) {
        if (INSERTIONS.isEmpty()) return;
        while (batches-- > 0) {
            var insertion = INSERTIONS.poll();
            if (insertion == null) break;
            if (insertion.level.getServer() == server) ServerCrowdStore.insertStructureLayouts(insertion.level, insertion.layouts);
        }
    }
}
