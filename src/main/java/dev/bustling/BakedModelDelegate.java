package dev.bustling;

import java.util.List;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

abstract class BakedModelDelegate implements BakedModel {
    protected final BakedModel originalModel;

    BakedModelDelegate(BakedModel originalModel) { this.originalModel = originalModel; }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction face, RandomSource random) {
        return originalModel.getQuads(state, face, random);
    }

    @Override public boolean useAmbientOcclusion() { return originalModel.useAmbientOcclusion(); }
    @Override public boolean isGui3d() { return originalModel.isGui3d(); }
    @Override public boolean usesBlockLight() { return originalModel.usesBlockLight(); }
    @Override public boolean isCustomRenderer() { return originalModel.isCustomRenderer(); }
    @Override public TextureAtlasSprite getParticleIcon() { return originalModel.getParticleIcon(); }
    @Override public ItemTransforms getTransforms() { return originalModel.getTransforms(); }
    @Override public ItemOverrides getOverrides() { return originalModel.getOverrides(); }
}
