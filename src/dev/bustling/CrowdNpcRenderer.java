package dev.bustling;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/**
 * Empty delegate renderer: visual rendering of bound CrowdNpcEntity instances is handled
 * seamlessly by Bustling's SkinPack/Equipment/Shadow/Voxy crowd renderer, while the entity
 * itself provides server hitboxes, AI, mob combat, knockback, and vanilla F3+B overlays.
 */
public final class CrowdNpcRenderer extends EntityRenderer<CrowdNpcEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath("bustling", "textures/entity/white.png");

    public CrowdNpcRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public boolean shouldRender(CrowdNpcEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(CrowdNpcEntity entity) {
        return WHITE;
    }
}
