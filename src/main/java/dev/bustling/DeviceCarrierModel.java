package dev.bustling;

import java.util.function.Supplier;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Selects diffuser or sound device models (floor / ceiling / 4-way wall bracket) with 4-stage analog redstone brightness. */
final class DeviceCarrierModel extends BakedModelDelegate implements FabricBakedModel {
    DeviceCarrierModel(BakedModel carrier) {
        super(carrier);
    }

    @Override
    public boolean isVanillaAdapter() {
        return false;
    }

    @Override
    public boolean useAmbientOcclusion() {
        return false;
    }

    @Override
    public void emitBlockQuads(BlockAndTintGetter level, BlockState state, BlockPos pos,
                               Supplier<RandomSource> random, RenderContext context) {
        BakedModel chosen = ToolModels.deviceModelAt(level, pos);
        ((FabricBakedModel) (chosen == null ? originalModel : chosen)).emitBlockQuads(level, state, pos, random, context);
    }
}
