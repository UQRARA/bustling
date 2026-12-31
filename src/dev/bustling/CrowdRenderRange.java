package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class CrowdRenderRange {
    private static Vec3 camera;

    private CrowdRenderRange() {}

    static double distance(CrowdData.Emitter emitter) {
        return WorldSystem.visibleRadius;
    }

    static boolean distant(double x, double y, double z) {
        int detail = WorldSystem.detailRange;
        if (detail <= 0 || camera == null) return false;
        return CrowdRenderSpace.camera(camera).distanceToSqr(x, y, z) > (double) (detail * detail);
    }

    static void draw(RenderLevelStageEvent event) {
        if (!WorldSystem.enabled
                || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || !RenderPolicy.allowRender()) {
            return;
        }
        long startNs = System.nanoTime();
        boolean voxyDepthMerged = VoxyCrowdDepth.beginCrowdOcclusion();
        float prevFogStart = RenderSystem.getShaderFogStart();
        float prevFogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart((float) WorldSystem.visibleRadius);
        RenderSystem.setShaderFogEnd((float) (WorldSystem.visibleRadius + 12));
        try {
            camera = event.getCamera().getPosition();
            try {
                CrowdRenderer.onRenderLevel(event);
            } finally {
                camera = null;
                UmbrellaMesh.flush();
            }
        } finally {
            if (voxyDepthMerged) {
                VoxyCrowdDepth.endCrowdOcclusion();
            }
            RenderSystem.setShaderFogStart(prevFogStart);
            RenderSystem.setShaderFogEnd(prevFogEnd);
            ModPerfHud.addRenderNs(System.nanoTime() - startNs);
        }
    }

    static int light(BlockAndTintGetter level, BlockPos pos) {
        if (level instanceof ClientLevel clientLevel
                && !CrowdNavigation.terrainLoaded(clientLevel, pos.getX(), pos.getZ())) {
            int sky = clientLevel.dimensionType().hasSkyLight() ? 15 : 0;
            return LightTexture.pack(0, sky);
        }
        return LevelRenderer.getLightColor(level, pos);
    }
}
