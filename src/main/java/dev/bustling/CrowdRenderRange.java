package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;

final class CrowdRenderRange {
    private CrowdRenderRange() {}

    private static net.minecraft.world.phys.Vec3 camera;
    static boolean distant(double x, double y, double z) {
        int range = WorldSystem.detailRange;
        return range > 0 && camera != null && CrowdRenderSpace.camera(camera).distanceToSqr(x, y, z) > range * range;
    }

    static void draw(WorldRenderContext event) {
        if (!WorldSystem.enabled) return;
        long start = System.nanoTime();
        VoxyCrowdDepth.merge();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(WorldSystem.visibleRadius);
        RenderSystem.setShaderFogEnd(WorldSystem.visibleRadius + 12);
        try {
            camera = event.camera().getPosition();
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
