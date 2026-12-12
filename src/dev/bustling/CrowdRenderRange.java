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

    private static net.minecraft.world.phys.Vec3 camera;
    static boolean distant(double x, double y, double z) {
        int range = WorldSystem.detailRange;
        return range > 0 && camera != null && CrowdRenderSpace.camera(camera).distanceToSqr(x,y,z) > range*range;
    }

    static void draw(RenderLevelStageEvent event) {
        if (!WorldSystem.enabled || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        long start = System.nanoTime();
        VoxyCrowdDepth.merge();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(WorldSystem.visibleRadius);
        RenderSystem.setShaderFogEnd(WorldSystem.visibleRadius + 12);
        try {
            camera = event.getCamera().getPosition();
            try { CrowdRenderer.onRenderLevel(event); }
            finally { camera = null; UmbrellaMesh.flush(); }
        } finally {
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            ModPerfHud.addRenderNs(System.nanoTime() - start);
        }
    }

    static int light(BlockAndTintGetter level, BlockPos pos) {
        if (level instanceof ClientLevel client && !CrowdNavigation.terrainLoaded(client, pos.getX(), pos.getZ())) {
            return LightTexture.pack(0, client.dimensionType().hasSkyLight() ? 15 : 0);
        }
        return LevelRenderer.getLightColor(level, pos);
    }
}
