package dev.bustling;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

/** Depth-tested preview fills should never mask the water, glass or actors behind them. */
final class OverlayQuads extends RenderType {
    private static final RenderType LAYER = new OverlayQuads();

    static RenderType layer() { return LAYER; }

    private OverlayQuads() {
        super("bustling_overlay", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS,
                1536, false, true, OverlayQuads::beginOverlay, OverlayQuads::endOverlay);
    }

    private static void beginOverlay() {
        RenderType.debugQuads().setupRenderState();
        COLOR_WRITE.setupRenderState();
    }

    private static void endOverlay() {
        COLOR_WRITE.clearRenderState();
        RenderType.debugQuads().clearRenderState();
    }
}
