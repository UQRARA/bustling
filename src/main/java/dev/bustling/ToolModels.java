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
import net.minecraftforge.client.event.ModelEvent;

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

    public static void register(ModelEvent.RegisterAdditional event) {
        LampDrive.register(event);
        event.register(UmbrellaMesh.CANOPY);
        event.register(UmbrellaMesh.HANDLE);
        MODELS.forEach(event::register);
        PARTS.values().stream()
                .flatMap(Collection::stream)
                .map(PartDefinition::location)
                .distinct()
                .forEach(event::register);
    }

    static void bakingCompleted(ModelEvent.BakingCompleted event) {
        LampDrive.reset();
        assemblies.clear();
        ClientSkinPacks.clearModels();
    }

    private static BakedModel[] resolveTiers(Map<ResourceLocation, BakedModel> models, ResourceLocation[] locs) {
        return new BakedModel[]{
                models.get(locs[0]), models.get(locs[1]), models.get(locs[2]), models.get(locs[3])
        };
    }

    static void wrapDeviceCarrier(ModelEvent.ModifyBakingResult event) {
        ModelResourceLocation spawnerLoc = BlockModelShaper.stateToModelLocation(Blocks.SPAWNER.defaultBlockState());
        Map<ResourceLocation, BakedModel> models = event.getModels();
        BakedModel diffuserOff = models.get(DEVICE);
        BakedModel diffuserLow = models.get(DEVICE_LOW);
        BakedModel diffuserMid = models.get(DEVICE_MID);
        BakedModel diffuserHigh = models.get(DEVICE_POWERED);
        BakedModel soundOff = models.get(SOUND_DEVICE);
        BakedModel soundLow = models.get(SOUND_DEVICE_LOW);
        BakedModel soundMid = models.get(SOUND_DEVICE_MID);
        BakedModel soundHigh = models.get(SOUND_DEVICE_POWERED);
        BakedModel soundHangOff = models.get(SOUND_DEVICE_HANGING);
        BakedModel soundHangLow = models.get(SOUND_DEVICE_HANGING_LOW);
        BakedModel soundHangMid = models.get(SOUND_DEVICE_HANGING_MID);
        BakedModel soundHangHigh = models.get(SOUND_DEVICE_HANGING_POWERED);
        if (diffuserOff != null || soundOff != null) {
            BakedModel fallbackSound = soundOff != null ? soundOff : diffuserOff;
            models.computeIfPresent(spawnerLoc,
                    (loc, existing) -> new DeviceCarrierModel(
                            existing,
                            new BakedModel[]{diffuserOff, diffuserLow, diffuserMid, diffuserHigh},
                            new BakedModel[]{fallbackSound, soundLow, soundMid, soundHigh},
                            new BakedModel[]{soundHangOff, soundHangLow, soundHangMid, soundHangHigh},
                            resolveTiers(models, SOUND_WALL_NORTH),
                            resolveTiers(models, SOUND_WALL_SOUTH),
                            resolveTiers(models, SOUND_WALL_WEST),
                            resolveTiers(models, SOUND_WALL_EAST)));
        }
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

    private static BakedModel loadedModel(ResourceLocation loc) {
        ModelManager manager = Minecraft.getInstance().getModelManager();
        BakedModel model = manager.getModel(loc);
        return model == manager.getMissingModel() ? null : model;
    }

    public static BakedModel deviceModelAt(BlockAndTintGetter level, BlockPos pos) {
        var state = Blocks.SPAWNER.defaultBlockState();
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        return chooseDevice(model, level, pos, net.minecraftforge.client.model.data.ModelData.EMPTY);
    }

    public static BakedModel chooseDevice(BakedModel model, BlockAndTintGetter level, BlockPos pos,
                                          net.minecraftforge.client.model.data.ModelData data) {
        if (!(model instanceof DeviceCarrierModel carrier)) return null;
        var safe = data == null ? net.minecraftforge.client.model.data.ModelData.EMPTY : data;
        BakedModel selected = carrier.modelFor(safe);
        if (selected != null) return selected;
        return carrier.modelFor(carrier.getModelData(level, pos, Blocks.SPAWNER.defaultBlockState(), safe));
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
