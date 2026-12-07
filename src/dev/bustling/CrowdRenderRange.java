package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class CrowdRenderRange {
    private CrowdRenderRange() {}

    static double distance(CrowdData.Emitter ignored) {
        return WorldSystem.visibleRadius;
    }

    static void draw(RenderLevelStageEvent event) {
        if (!WorldSystem.enabled || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        VoxyCrowdDepth.merge();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(WorldSystem.visibleRadius);
        RenderSystem.setShaderFogEnd(WorldSystem.visibleRadius + 12);
        try {
            CrowdRenderer.onRenderLevel(event);
        } finally {
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
        }
    }

    static int light(BlockAndTintGetter level, BlockPos pos) {
        if (level instanceof ClientLevel client && !CrowdNavigation.terrainLoaded(client, pos.getX(), pos.getZ())) {
            return LightTexture.pack(0, client.dimensionType().hasSkyLight() ? 15 : 0);
        }
        return LevelRenderer.getLightColor(level, pos);
    }
}
