package dev.bustling;

import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;

/**
 * Selects diffuser or sound device models (floor / ceiling / 4-way wall bracket) with 4-stage analog redstone brightness.
 */
final class DeviceCarrierModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<Integer> DEVICE_KIND = new ModelProperty<>();
    private static final int GROUP_DIFFUSER = 0;       // 0..3
    private static final int GROUP_SOUND_FLOOR = 4;    // 4..7
    private static final int GROUP_SOUND_CEILING = 8;  // 8..11
    private static final int GROUP_SOUND_NORTH = 12;   // 12..15
    private static final int GROUP_SOUND_SOUTH = 16;   // 16..19
    private static final int GROUP_SOUND_WEST = 20;    // 20..23
    private static final int GROUP_SOUND_EAST = 24;    // 24..27

    private final BakedModel[] diffuserTiers;
    private final BakedModel[] soundFloorTiers;
    private final BakedModel[] soundCeilingTiers;
    private final BakedModel[] soundWallNorthTiers;
    private final BakedModel[] soundWallSouthTiers;
    private final BakedModel[] soundWallWestTiers;
    private final BakedModel[] soundWallEastTiers;

    DeviceCarrierModel(BakedModel spawner, BakedModel diffuser) {
        this(spawner, single(diffuser), empty(), empty(), empty(), empty(), empty(), empty());
    }

    DeviceCarrierModel(BakedModel spawner, BakedModel diffuser, BakedModel soundDevice) {
        this(spawner, single(diffuser), single(soundDevice), empty(), empty(), empty(), empty(), empty());
    }

    DeviceCarrierModel(BakedModel spawner, BakedModel diffuser, BakedModel soundDevice,
                       BakedModel soundDeviceHanging) {
        this(spawner, single(diffuser), single(soundDevice), single(soundDeviceHanging),
                empty(), empty(), empty(), empty());
    }

    DeviceCarrierModel(BakedModel spawner, BakedModel diffuser, BakedModel diffuserPowered,
                       BakedModel soundDevice, BakedModel soundDevicePowered,
                       BakedModel soundDeviceHanging, BakedModel soundDeviceHangingPowered) {
        this(spawner,
                new BakedModel[]{diffuser, diffuserPowered, diffuserPowered, diffuserPowered},
                new BakedModel[]{soundDevice, soundDevicePowered, soundDevicePowered, soundDevicePowered},
                new BakedModel[]{soundDeviceHanging, soundDeviceHangingPowered, soundDeviceHangingPowered, soundDeviceHangingPowered},
                empty(), empty(), empty(), empty());
    }

    DeviceCarrierModel(BakedModel spawner, BakedModel[] diffuserTiers,
                       BakedModel[] soundFloorTiers, BakedModel[] soundCeilingTiers) {
        this(spawner, diffuserTiers, soundFloorTiers, soundCeilingTiers, empty(), empty(), empty(), empty());
    }

    DeviceCarrierModel(BakedModel spawner, BakedModel[] diffuserTiers,
                       BakedModel[] soundFloorTiers, BakedModel[] soundCeilingTiers,
                       BakedModel[] soundWallNorthTiers, BakedModel[] soundWallSouthTiers,
                       BakedModel[] soundWallWestTiers, BakedModel[] soundWallEastTiers) {
        super(spawner);
        this.diffuserTiers = normalize(diffuserTiers);
        this.soundFloorTiers = normalize(soundFloorTiers);
        this.soundCeilingTiers = normalize(soundCeilingTiers);
        this.soundWallNorthTiers = normalize(soundWallNorthTiers);
        this.soundWallSouthTiers = normalize(soundWallSouthTiers);
        this.soundWallWestTiers = normalize(soundWallWestTiers);
        this.soundWallEastTiers = normalize(soundWallEastTiers);
    }

    private static BakedModel[] empty() { return new BakedModel[4]; }
    private static BakedModel[] single(BakedModel m) { return new BakedModel[]{m, null, null, null}; }

    private static BakedModel[] normalize(BakedModel[] src) {
        BakedModel[] out = new BakedModel[4];
        if (src != null) {
            for (int i = 0; i < Math.min(4, src.length); i++) out[i] = src[i];
        }
        return out;
    }

    private static BakedModel pickTier(BakedModel[] tiers, BakedModel[] fallback, int tier) {
        int clamped = Compat1201.clamp(tier, 0, 3);
        if (tiers[clamped] != null) return tiers[clamped];
        if (clamped > 0 && tiers[3] != null) return tiers[3];
        if (tiers[0] != null) return tiers[0];
        if (fallback != null) {
            if (fallback[clamped] != null) return fallback[clamped];
            if (clamped > 0 && fallback[3] != null) return fallback[3];
            return fallback[0];
        }
        return null;
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        ModelData safe = data == null ? ModelData.EMPTY : data;
        ModelData original = originalModel.getModelData(level, pos, state, safe);
        if (original == null) original = ModelData.EMPTY;
        if (ToolModels.rendersSoundDevice(pos) && soundFloorTiers[0] != null) {
            String mount = ToolModels.clientSoundMount(level, pos);
            int group = switch (mount == null ? SoundDeviceData.MOUNT_FLOOR : mount) {
                case SoundDeviceData.MOUNT_CEILING -> GROUP_SOUND_CEILING;
                case SoundDeviceData.MOUNT_NORTH -> GROUP_SOUND_NORTH;
                case SoundDeviceData.MOUNT_SOUTH -> GROUP_SOUND_SOUTH;
                case SoundDeviceData.MOUNT_WEST -> GROUP_SOUND_WEST;
                case SoundDeviceData.MOUNT_EAST -> GROUP_SOUND_EAST;
                default -> GROUP_SOUND_FLOOR;
            };
            int tier = Compat1201.clamp(ToolModels.deviceSignalTier(level, pos), 0, 3);
            return original.derive().with(DEVICE_KIND, group + tier).build();
        }
        if (ToolModels.rendersDevice(pos) && diffuserTiers[0] != null) {
            int tier = Compat1201.clamp(ToolModels.deviceSignalTier(level, pos), 0, 3);
            return original.derive().with(DEVICE_KIND, GROUP_DIFFUSER + tier).build();
        }
        return original;
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random,
                                    ModelData data, RenderType layer) {
        ModelData safe = data == null ? ModelData.EMPTY : data;
        BakedModel selected = modelFor(safe);
        if (selected != null) return selected.getQuads(state, side, random, ModelData.EMPTY, null);
        return originalModel.getQuads(state, side, random, safe, layer);
    }

    @Override
    public net.minecraft.client.renderer.texture.TextureAtlasSprite getParticleIcon(ModelData data) {
        ModelData safe = data == null ? ModelData.EMPTY : data;
        BakedModel selected = modelFor(safe);
        return selected != null ? selected.getParticleIcon() : originalModel.getParticleIcon(safe);
    }

    BakedModel modelFor(ModelData data) {
        if (data == null) return null;
        Integer kind = data.get(DEVICE_KIND);
        if (kind != null && kind >= 0 && kind < 28) {
            int tier = kind & 3;
            int group = kind & ~3;
            return switch (group) {
                case GROUP_DIFFUSER -> pickTier(diffuserTiers, null, tier);
                case GROUP_SOUND_CEILING -> pickTier(soundCeilingTiers, soundFloorTiers, tier);
                case GROUP_SOUND_NORTH -> pickTier(soundWallNorthTiers, soundFloorTiers, tier);
                case GROUP_SOUND_SOUTH -> pickTier(soundWallSouthTiers, soundFloorTiers, tier);
                case GROUP_SOUND_WEST -> pickTier(soundWallWestTiers, soundFloorTiers, tier);
                case GROUP_SOUND_EAST -> pickTier(soundWallEastTiers, soundFloorTiers, tier);
                default -> pickTier(soundFloorTiers, null, tier);
            };
        }
        return null;
    }

    @Override
    public boolean useAmbientOcclusion(BlockState state, RenderType layer) {
        return super.useAmbientOcclusion(state, layer);
    }

    @Override
    public boolean useAmbientOcclusion() {
        return false;
    }
}
