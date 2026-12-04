package dev.bustling;

import java.util.function.Supplier;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Select the device model from the layout at the block's actual position. */
final class DeviceCarrierModel extends BakedModelDelegate implements FabricBakedModel {
    DeviceCarrierModel(BakedModel carrier) { super(carrier); }

    @Override public boolean isVanillaAdapter() { return false; }

    @Override public void emitBlockQuads(BlockAndTintGetter level, BlockState state, BlockPos pos,
                                         Supplier<RandomSource> random, RenderContext context) {
        BakedModel device = ToolModels.deviceModel(pos);
        ((FabricBakedModel)(device == null ? originalModel : device)).emitBlockQuads(level, state, pos, random, context);
    }
}
