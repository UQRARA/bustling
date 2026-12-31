package dev.bustling;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import dev.bustling.mixin.BakedRegistryAccessor;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.BlockAndTintGetter;

public final class ToolModels {
    private static final ResourceLocation AREA = model("region_editor_area");
    private static final ResourceLocation PATH = model("region_editor_path");
    private static final ResourceLocation NODES = model("region_editor_nodes");
    private static final ResourceLocation DELETE = model("region_editor_delete");
    private static final ResourceLocation OBJECT = model("object_editor");
    private static final ResourceLocation COPY = model("copy_tool");
    private static final ResourceLocation COPIED = model("copy_tool_loaded");
    private static final ResourceLocation SETTINGS = model("client_settings");
    private static final ResourceLocation DEVICE = model("diffusion_device");
    private static final ResourceLocation DEVICE_LOW = model("diffusion_device_low");
    private static final ResourceLocation DEVICE_MID = model("diffusion_device_mid");
    private static final ResourceLocation DEVICE_POWERED = model("diffusion_device_powered");
    private static final ResourceLocation SOUND_DEVICE = model("sound_device");
    private static final ResourceLocation SOUND_DEVICE_LOW = model("sound_device_low");
    private static final ResourceLocation SOUND_DEVICE_MID = model("sound_device_mid");
    private static final ResourceLocation SOUND_DEVICE_POWERED = model("sound_device_powered");
    private static final ResourceLocation SOUND_DEVICE_HANGING = model("sound_device_hanging");
    private static final ResourceLocation SOUND_DEVICE_HANGING_LOW = model("sound_device_hanging_low");
    private static final ResourceLocation SOUND_DEVICE_HANGING_MID = model("sound_device_hanging_mid");
    private static final ResourceLocation SOUND_DEVICE_HANGING_POWERED = model("sound_device_hanging_powered");
    private static final ResourceLocation[] SOUND_WALL_NORTH = wallModels("north");
    private static final ResourceLocation[] SOUND_WALL_SOUTH = wallModels("south");
    private static final ResourceLocation[] SOUND_WALL_WEST = wallModels("west");
    private static final ResourceLocation[] SOUND_WALL_EAST = wallModels("east");
    private static final ResourceLocation POINT = model("point_tool");
    private static final List<ResourceLocation> MODELS = buildModelList();

    private static ResourceLocation[] wallModels(String dir) {
        return new ResourceLocation[]{
                model("sound_device_wall_" + dir),
                model("sound_device_wall_" + dir + "_low"),
                model("sound_device_wall_" + dir + "_mid"),
                model("sound_device_wall_" + dir + "_powered")
        };
    }

    private static List<ResourceLocation> buildModelList() {
        List<ResourceLocation> list = new ArrayList<>(List.of(
                AREA, PATH, NODES, DELETE, OBJECT, COPY, COPIED, SETTINGS,
                DEVICE, DEVICE_LOW, DEVICE_MID, DEVICE_POWERED,
                SOUND_DEVICE, SOUND_DEVICE_LOW, SOUND_DEVICE_MID, SOUND_DEVICE_POWERED,
                SOUND_DEVICE_HANGING, SOUND_DEVICE_HANGING_LOW, SOUND_DEVICE_HANGING_MID, SOUND_DEVICE_HANGING_POWERED,
                POINT));
        Collections.addAll(list, SOUND_WALL_NORTH);
        Collections.addAll(list, SOUND_WALL_SOUTH);
        Collections.addAll(list, SOUND_WALL_WEST);
        Collections.addAll(list, SOUND_WALL_EAST);
        return List.copyOf(list);
    }
    private static final Map<ResourceLocation, List<PartDefinition>> PARTS = Map.of(
            AREA, staffParts("region_editor_area"),
            PATH, staffParts("region_editor_path"),
            NODES, staffParts("region_editor_nodes"),
            DELETE, staffParts("region_editor_delete"),
            POINT, List.of(
                    part("point_tool_core", ToolMotion.Movement.CRYSTAL_WHITE),
                    part("point_tool_glass", ToolMotion.Movement.STILL),
                    part("point_tool_shell", ToolMotion.Movement.CRYSTAL_WHITE)),
            OBJECT, List.of(part("object_editor_lens", ToolMotion.Movement.OBJECT_LENS)),
            SETTINGS, List.of(
                    part("settings_gear_1", ToolMotion.Movement.LEFT_GEAR),
                    part("settings_gear_2", ToolMotion.Movement.CENTER_GEAR),
                    part("settings_gear_3", ToolMotion.Movement.RIGHT_GEAR),
                    part("settings_lamps", ToolMotion.Movement.LAMPS),
                    part("settings_spark", ToolMotion.Movement.SPARK),
                    part("settings_spark", ToolMotion.Movement.SPARK_TRAIL),
                    part("settings_spark", ToolMotion.Movement.SPARK_ACCENT),
                    part("settings_spark", ToolMotion.Movement.SPARK_EXTRA)),
            COPIED, List.of(part("copy_runes", ToolMotion.Movement.RUNES)));
    private static final Map<ResourceLocation, BakedModel> assemblies = new HashMap<>();
    private static volatile Map<ResourceLocation, Set<Long>> devicePositions = Map.of();
    private static volatile Map<ResourceLocation, Set<Long>> soundPositions = Map.of();
    private static volatile Map<ResourceLocation, Map<Long, String>> soundMounts = Map.of();
    private static volatile Map<ResourceLocation, Map<Long, Integer>> deviceSignalTiers = Map.of();
    private static volatile Map<ResourceLocation, Set<Long>> redstoneControlledPositions = Map.of();

    private ToolModels() {}

    static ResourceLocation model(String name) {
        return Compat1201.rl("bustling", "bb/" + name);
    }

    private static final ResourceLocation[] DIFFUSER_TIERS = {DEVICE, DEVICE_LOW, DEVICE_MID, DEVICE_POWERED};
    private static final ResourceLocation[] SOUND_FLOOR_TIERS = {SOUND_DEVICE, SOUND_DEVICE_LOW, SOUND_DEVICE_MID, SOUND_DEVICE_POWERED};
    private static final ResourceLocation[] SOUND_CEILING_TIERS = {SOUND_DEVICE_HANGING, SOUND_DEVICE_HANGING_LOW, SOUND_DEVICE_HANGING_MID, SOUND_DEVICE_HANGING_POWERED};

    public static void register() {
        ModelLoadingPlugin.register(context -> {
            LampDrive.register(context);
            context.addModels(UmbrellaMesh.CANOPY, UmbrellaMesh.HANDLE);
            context.addModels(MODELS);
            context.addModels(PARTS.values().stream()
                    .flatMap(Collection::stream)
                    .map(PartDefinition::location)
                    .distinct()
                    .toList());
            var carrier = BlockModelShaper.stateToModelLocation(Blocks.SPAWNER.defaultBlockState());
            context.modifyModelAfterBake().register((model, bake) -> {
                if (model == null) return null;
                if (carrier.equals(bake.id())) return new DeviceCarrierModel(model);
                if (UmbrellaMesh.CANOPY.equals(bake.id()) || UmbrellaMesh.HANDLE.equals(bake.id())) {
                    return UmbrellaObj.bake(model, bake.id(), bake.textureGetter());
                }
                return model;
            });
        });
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override public ResourceLocation getFabricId() { return Compat1201.rl("bustling", "tool_models"); }
            @Override public void onResourceManagerReload(ResourceManager manager) {
                LampDrive.reset();
                assemblies.clear();
                ClientSkinPacks.clearModels();
            }
        });
    }

    private static BakedModel pickTier(ResourceLocation[] tiers, ResourceLocation[] fallback, int tier) {
        int clamped = Compat1201.clamp(tier, 0, 3);
        BakedModel m = loadedModel(tiers[clamped]);
        if (m != null) return m;
        if (clamped > 0) {
            m = loadedModel(tiers[3]);
            if (m != null) return m;
        }
        m = loadedModel(tiers[0]);
        if (m != null) return m;
        if (fallback != null) {
            m = loadedModel(fallback[clamped]);
            if (m != null) return m;
            if (clamped > 0) {
                m = loadedModel(fallback[3]);
                if (m != null) return m;
            }
            return loadedModel(fallback[0]);
        }
        return null;
    }

    public static BakedModel deviceModelAt(BlockAndTintGetter level, BlockPos pos) {
        if (rendersSoundDevice(pos)) {
            String mount = clientSoundMount(level, pos);
            int tier = Compat1201.clamp(deviceSignalTier(level, pos), 0, 3);
            ResourceLocation[] group = switch (mount == null ? SoundDeviceData.MOUNT_FLOOR : mount) {
                case SoundDeviceData.MOUNT_CEILING -> SOUND_CEILING_TIERS;
                case SoundDeviceData.MOUNT_NORTH -> SOUND_WALL_NORTH;
                case SoundDeviceData.MOUNT_SOUTH -> SOUND_WALL_SOUTH;
                case SoundDeviceData.MOUNT_WEST -> SOUND_WALL_WEST;
                case SoundDeviceData.MOUNT_EAST -> SOUND_WALL_EAST;
                default -> SOUND_FLOOR_TIERS;
            };
            return pickTier(group, SOUND_FLOOR_TIERS, tier);
        }
        if (rendersDevice(pos)) {
            int tier = Compat1201.clamp(deviceSignalTier(level, pos), 0, 3);
            return pickTier(DIFFUSER_TIERS, null, tier);
        }
        return null;
    }

    private static PartDefinition part(String name, ToolMotion.Movement movement) {
        return new PartDefinition(model("motion/" + name), movement);
    }

    private static List<PartDefinition> staffParts(String name) {
        return List.of(
                part(name + "_core", ToolMotion.Movement.CRYSTAL_CORE),
                part(name + "_shell", ToolMotion.Movement.CRYSTAL_SHELL));
    }

    private static ResourceLocation itemLocation(ToolItems.Kind kind) {
        if (kind == null) return null;
        return switch (kind) {
            case REGION -> switch (ToolConfig.mode) {
                case AREA -> AREA;
                case PATH -> PATH;
                case NODES -> NODES;
                case DELETE -> DELETE;
            };
            case OBJECT -> OBJECT;
            case COPY -> CopyTool.hasClipboard() ? COPIED : COPY;
            case SETTINGS, DISTRICT -> SETTINGS;
            case DEVICE -> DEVICE_POWERED;
            case SOUND_DEVICE -> SOUND_DEVICE_POWERED;
            case POINT -> POINT;
        };
    }

    public static BakedModel itemModel(ItemStack stack) {
        ToolItems.Kind kind = ToolItems.kind(stack);
        if (kind == ToolItems.Kind.DISTRICT) return LampDrive.get();
        if (kind == ToolItems.Kind.OBJECT) return LampDrive.camera();
        if (kind == null) return null;
        ResourceLocation loc = itemLocation(kind);
        if (!PARTS.containsKey(loc)) {
            BakedModel direct = loadedModel(loc);
            if (direct == null && kind == ToolItems.Kind.SOUND_DEVICE) {
                return loadedModel(DEVICE);
            }
            return direct;
        }
        return assemblies.computeIfAbsent(loc, ToolModels::assemble);
    }

    private static BakedModel assemble(ResourceLocation loc) {
        BakedModel base = loadedModel(loc);
        if (base == null) return null;
        List<BakedModel> list = new ArrayList<>();
        list.add(base);
        for (PartDefinition def : PARTS.get(loc)) {
            BakedModel partModel = loadedModel(def.location());
            if (partModel == null) return null;
            list.add(new ToolMotion.Part(partModel, def.movement()));
        }
        return new ToolMotion.Assembly(base, list);
    }

    static BakedModel loadedModel(ResourceLocation loc) {
        ModelManager manager = Minecraft.getInstance().getModelManager();
        BakedModel model = ((BakedRegistryAccessor) manager).bustling$getBakedRegistry().get(loc);
        return model == null || model == manager.getMissingModel() ? null : model;
    }

    static boolean rendersDevice(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        return level != null && (isDevice(level.dimension().location(), pos) || ClientDevicePlacements.contains(level, pos));
    }

    static boolean rendersSoundDevice(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        return level != null && (isSoundDevice(level.dimension().location(), pos) || ClientDevicePlacements.containsSound(level, pos));
    }

    public static boolean isDevice(ResourceLocation dim, BlockPos pos) {
        return devicePositions.getOrDefault(dim, Collections.emptySet()).contains(pos.asLong());
    }

    public static boolean isSoundDevice(ResourceLocation dim, BlockPos pos) {
        return soundPositions.getOrDefault(dim, Collections.emptySet()).contains(pos.asLong());
    }

    /** Resolves client-side mount orientation for a Sound Device (returns null if pos is NOT a Sound Device). */
    static String clientSoundMount(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel cl = mc.level;
        if (cl == null || pos == null) return null;
        ResourceLocation dim = cl.dimension().location();
        long packed = pos.asLong();
        boolean known = soundPositions.getOrDefault(dim, Collections.emptySet()).contains(packed);
        boolean pending = ClientDevicePlacements.containsSound(cl, pos);
        if (!known && !pending) return null;
        Map<Long, String> mMap = soundMounts.get(dim);
        String stored = mMap != null ? mMap.get(packed) : null;
        if (stored == null) stored = ClientDevicePlacements.mountAt(cl, pos);
        return level == null ? stored : SoundDeviceShapes.resolveMount(level, pos, stored);
    }

    static int analogTier(int power) {
        int p = Compat1201.clamp(power, 0, 15);
        if (p <= 0) return 0;
        if (p <= 5) return 1;
        if (p <= 10) return 2;
        return 3;
    }

    static int deviceSignalTier(BlockAndTintGetter level, BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel cl = mc.level;
        if (cl != null) {
            ResourceLocation dim = cl.dimension().location();
            long packed = pos.asLong();
            boolean controlled = redstoneControlledPositions.getOrDefault(dim, Collections.emptySet()).contains(packed);
            Map<Long, Integer> tiers = deviceSignalTiers.get(dim);
            Integer stored = tiers != null ? tiers.get(packed) : null;
            if (!controlled) {
                // Default-ON (full bright tier 3) when redstone control is disabled, unless explicitly disabled
                return stored != null ? stored : 3;
            }
            int tier = stored != null ? stored : 0;
            if (level instanceof Level world) {
                try {
                    int live = world.getBestNeighborSignal(pos);
                    if (live > 0 || tier == 0) {
                        tier = analogTier(live);
                    }
                } catch (Throwable ignored) {
                }
            }
            return tier;
        }
        return 3;
    }

    static boolean isDevicePowered(BlockAndTintGetter level, BlockPos pos) {
        return deviceSignalTier(level, pos) > 0;
    }

    static void refreshDevices() {
        Map<ResourceLocation, Set<Long>> nextDevices = new HashMap<>();
        Map<ResourceLocation, Set<Long>> nextSounds = new HashMap<>();
        Map<ResourceLocation, Map<Long, String>> nextMounts = new HashMap<>();
        Map<ResourceLocation, Map<Long, Integer>> nextTiers = new HashMap<>();
        Map<ResourceLocation, Set<Long>> nextControlled = new HashMap<>();
        for (CrowdData.Emitter emitter : CrowdData.EMITTERS) {
            boolean isDiff = DiffuserData.isDiffuser(emitter) && DiffuserData.valid(emitter);
            boolean isSnd = !isDiff && SoundDeviceData.isSoundDevice(emitter) && SoundDeviceData.valid(emitter);
            if (!isDiff && !isSnd) continue;
            ResourceLocation dim = ResourceLocation.tryParse(emitter.dim);
            if (dim == null) continue;
            long key = BlockPos.asLong((int) Math.floor(emitter.a[0]), (int) emitter.a[1] - 1, (int) Math.floor(emitter.a[2]));
            if (isDiff) {
                nextDevices.computeIfAbsent(dim, k -> new HashSet<>()).add(key);
            } else {
                nextSounds.computeIfAbsent(dim, k -> new HashSet<>()).add(key);
                String mount = SoundDeviceData.sanitizeMount(emitter.soundMount);
                if (mount != null) {
                    nextMounts.computeIfAbsent(dim, k -> new HashMap<>()).put(key, mount);
                }
            }
            boolean controlled = Boolean.TRUE.equals(emitter.redstoneControlled);
            int tier;
            if (controlled) {
                nextControlled.computeIfAbsent(dim, k -> new HashSet<>()).add(key);
                tier = analogTier(emitter.redstonePower);
            } else {
                // When redstone control is NOT enabled, lamps default to FULL BRIGHT ON (when device is enabled)
                tier = emitter.enabled ? 3 : 0;
            }
            nextTiers.computeIfAbsent(dim, k -> new HashMap<>()).put(key, tier);
        }
        publish(nextDevices, nextSounds, nextMounts, nextTiers, nextControlled);
    }

    static void clearDevices() {
        publish(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    private static void publish(Map<ResourceLocation, Set<Long>> nextDevices,
                                Map<ResourceLocation, Set<Long>> nextSounds,
                                Map<ResourceLocation, Map<Long, String>> nextMounts,
                                Map<ResourceLocation, Map<Long, Integer>> nextTiers,
                                Map<ResourceLocation, Set<Long>> nextControlled) {
        Map<ResourceLocation, Set<Long>> oldDevices = devicePositions;
        Map<ResourceLocation, Set<Long>> oldSounds = soundPositions;
        Map<ResourceLocation, Map<Long, String>> oldMounts = soundMounts;
        Map<ResourceLocation, Map<Long, Integer>> oldTiers = deviceSignalTiers;
        Map<ResourceLocation, Set<Long>> oldControlled = redstoneControlledPositions;
        boolean devChanged = !oldDevices.equals(nextDevices);
        boolean sndChanged = !oldSounds.equals(nextSounds);
        boolean mntChanged = !oldMounts.equals(nextMounts);
        boolean tierChanged = !oldTiers.equals(nextTiers);
        boolean ctrlChanged = !oldControlled.equals(nextControlled);
        if (!devChanged && !sndChanged && !mntChanged && !tierChanged && !ctrlChanged) return;
        devicePositions = nextDevices;
        soundPositions = nextSounds;
        soundMounts = nextMounts;
        deviceSignalTiers = nextTiers;
        redstoneControlledPositions = nextControlled;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ResourceLocation dim = mc.level.dimension().location();
        Set<Long> dirty = new HashSet<>();
        collectDiff(oldDevices.getOrDefault(dim, Set.of()), nextDevices.getOrDefault(dim, Set.of()), dirty);
        collectDiff(oldSounds.getOrDefault(dim, Set.of()), nextSounds.getOrDefault(dim, Set.of()), dirty);
        collectDiff(oldControlled.getOrDefault(dim, Set.of()), nextControlled.getOrDefault(dim, Set.of()), dirty);
        collectMapDiff(oldTiers.getOrDefault(dim, Map.of()), nextTiers.getOrDefault(dim, Map.of()), dirty);
        collectStrMapDiff(oldMounts.getOrDefault(dim, Map.of()), nextMounts.getOrDefault(dim, Map.of()), dirty);
        for (long packed : dirty) {
            BlockPos pos = BlockPos.of(packed);
            if (mc.level.hasChunkAt(pos)) {
                mc.levelRenderer.setSectionDirtyWithNeighbors(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
            }
        }
    }

    private static void collectStrMapDiff(Map<Long, String> before, Map<Long, String> after, Set<Long> out) {
        for (var e : before.entrySet()) {
            if (!e.getValue().equals(after.get(e.getKey()))) out.add(e.getKey());
        }
        for (var e : after.entrySet()) {
            if (!e.getValue().equals(before.get(e.getKey()))) out.add(e.getKey());
        }
    }

    private static void collectDiff(Set<Long> before, Set<Long> after, Set<Long> out) {
        for (long v : before) if (!after.contains(v)) out.add(v);
        for (long v : after) if (!before.contains(v)) out.add(v);
    }

    private static void collectMapDiff(Map<Long, Integer> before, Map<Long, Integer> after, Set<Long> out) {
        for (var e : before.entrySet()) {
            if (!e.getValue().equals(after.get(e.getKey()))) out.add(e.getKey());
        }
        for (var e : after.entrySet()) {
            if (!e.getValue().equals(before.get(e.getKey()))) out.add(e.getKey());
        }
    }

    private record PartDefinition(ResourceLocation location, ToolMotion.Movement movement) {}
}
