package dev.bustling;

import dev.bustling.ToolMotion.Movement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import dev.bustling.mixin.BakedRegistryAccessor;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

/** Models are baked as standalone assets; the vanilla item and block registries stay untouched. */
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
    private static final ResourceLocation POINT = model("point_tool");
    private static final List<ResourceLocation> MODELS = List.of(AREA, PATH, NODES, DELETE, OBJECT, COPY, COPIED, SETTINGS, DEVICE, POINT);
    private static final Map<ResourceLocation, List<PartDefinition>> PARTS = Map.of(
            AREA, staffParts("region_editor_area"),
            PATH, staffParts("region_editor_path"),
            NODES, staffParts("region_editor_nodes"),
            DELETE, staffParts("region_editor_delete"),
            POINT, List.of(part("point_tool_core", Movement.CRYSTAL_WHITE),
                    part("point_tool_glass", Movement.STILL), part("point_tool_shell", Movement.CRYSTAL_WHITE)),
            OBJECT, List.of(part("object_editor_lens", Movement.OBJECT_LENS)),
            SETTINGS, List.of(part("settings_gear_1", Movement.LEFT_GEAR),
                    part("settings_gear_2", Movement.CENTER_GEAR), part("settings_gear_3", Movement.RIGHT_GEAR),
                    part("settings_lamps", Movement.LAMPS), part("settings_spark", Movement.SPARK),
                    part("settings_spark", Movement.SPARK_TRAIL), part("settings_spark", Movement.SPARK_ACCENT),
                    part("settings_spark", Movement.SPARK_EXTRA)),
            COPIED, List.of(part("copy_runes", Movement.RUNES)));
    private static final Map<ResourceLocation, BakedModel> assemblies = new HashMap<>();

    private static volatile Map<ResourceLocation, Set<Long>> devicePositions = Map.of();

    private ToolModels() {}

    private static ResourceLocation model(String name) {
        return new ResourceLocation("bustling", "bb/" + name);
    }

    public static void register() {
        ModelLoadingPlugin.register(context -> {
            context.addModels(MODELS);
            context.addModels(PARTS.values().stream().flatMap(List::stream).map(PartDefinition::location).distinct().toList());
            var carrier = BlockModelShaper.stateToModelLocation(Blocks.SPAWNER.defaultBlockState());
            context.modifyModelAfterBake().register((model, bake) ->
                    model != null && carrier.equals(bake.id()) ? new DeviceCarrierModel(model) : model);
        });
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override public ResourceLocation getFabricId() { return new ResourceLocation("bustling", "tool_models"); }

            @Override public void onResourceManagerReload(ResourceManager manager) {
                assemblies.clear();
                ClientSkinPacks.clearModels();
            }
        });
    }

    private record PartDefinition(ResourceLocation location, Movement movement) {}

    private static PartDefinition part(String id, Movement movement) {
        return new PartDefinition(model("motion/" + id), movement);
    }

    private static List<PartDefinition> staffParts(String id) {
        return List.of(part(id + "_core", Movement.CRYSTAL_CORE),
                part(id + "_shell", Movement.CRYSTAL_SHELL));
    }

    private static ResourceLocation itemLocation(ToolItems.Kind kind) {
        return switch (kind) {
            case REGION -> switch (ToolConfig.mode) {
                case AREA -> AREA;
                case PATH -> PATH;
                case NODES -> NODES;
                case DELETE -> DELETE;
            };
            case OBJECT -> OBJECT;
            case COPY -> CopyTool.hasClipboard() ? COPIED : COPY;
            case SETTINGS -> SETTINGS;
            case DEVICE -> DEVICE;
            case POINT -> POINT;
        };
    }

    public static BakedModel itemModel(ItemStack stack) {
        ToolItems.Kind kind = ToolItems.kind(stack);
        if (kind == null) return null;
        ResourceLocation location = itemLocation(kind);
        if (!PARTS.containsKey(location)) return loadedModel(location);
        return assemblies.computeIfAbsent(location, ToolModels::assemble);
    }

    private static BakedModel assemble(ResourceLocation location) {
        BakedModel body = loadedModel(location);
        if (body == null) return null;
        List<BakedModel> passes = new ArrayList<>();
        passes.add(body);
        for (PartDefinition definition : PARTS.get(location)) {
            BakedModel model = loadedModel(definition.location());
            if (model == null) return null;
            passes.add(new ToolMotion.Part(model, definition.movement()));
        }
        return new ToolMotion.Assembly(body, passes);
    }

    private static BakedModel loadedModel(ResourceLocation location) {
        var manager = Minecraft.getInstance().getModelManager();
        BakedModel model = ((BakedRegistryAccessor)manager).bustling$getBakedRegistry().get(location);
        return model == manager.getMissingModel() ? null : model;
    }

    public static BakedModel deviceModel(BlockPos pos) {
        return rendersDevice(pos) ? loadedModel(DEVICE) : null;
    }

    static boolean rendersDevice(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        var level = mc.level;
        return level != null && (isDevice(level.dimension().location(), pos)
                || ClientDevicePlacements.contains(level, pos));
    }

    public static boolean isDevice(ResourceLocation dimension, BlockPos pos) {
        return devicePositions.getOrDefault(dimension, Collections.emptySet()).contains(pos.asLong());
    }

    static void refreshDevices() {
        Map<ResourceLocation,Set<Long>> next = new HashMap<>();
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (!DiffuserData.isDiffuser(e) || !DiffuserData.valid(e)) continue;
            ResourceLocation dimension = ResourceLocation.tryParse(e.dim);
            if (dimension == null) continue;
            long pos = BlockPos.asLong((int)Math.floor(e.a[0]), (int)e.a[1] - 1, (int)Math.floor(e.a[2]));
            next.computeIfAbsent(dimension, key -> new HashSet<>()).add(pos);
        }
        publish(next);
    }

    static void clearDevices() { publish(Map.of()); }

    private static void publish(Map<ResourceLocation, Set<Long>> next) {
        var previous = devicePositions;
        if (previous.equals(next)) return;
        devicePositions = next;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ResourceLocation dimension = mc.level.dimension().location();
        Set<Long> before = previous.getOrDefault(dimension, Set.of());
        Set<Long> after = next.getOrDefault(dimension, Set.of());
        List<Long> changed = new ArrayList<>();
        for (long pos : before) if (!after.contains(pos)) changed.add(pos);
        for (long pos : after) if (!before.contains(pos)) changed.add(pos);
        for (long key : changed) {
            BlockPos pos = BlockPos.of(key);
            if (mc.level.hasChunkAt(pos)) mc.levelRenderer.setSectionDirtyWithNeighbors(
                    pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        }
    }
}
