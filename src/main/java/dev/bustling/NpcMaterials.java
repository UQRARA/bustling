package dev.bustling;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderStateShard.TextureStateShard;
import net.minecraft.client.renderer.RenderType.CompositeState;
import net.minecraft.resources.ResourceLocation;

public abstract class NpcMaterials extends RenderType {
   private static final Map<ResourceLocation, RenderType> LIT = new HashMap<>();
   private static final Map<ResourceLocation, RenderType> EMISSIVE = new HashMap<>();

   private NpcMaterials(String var1, VertexFormat var2, Mode var3, int var4, boolean var5, boolean var6, Runnable var7, Runnable var8) {
      super(var1, var2, var3, var4, var5, var6, var7, var8);
   }

   public static RenderType overlay(ResourceLocation var0, boolean var1) {
      if (RenderPolicy.npcMaterialPass() && var0 != null) {
         return var1 ? EMISSIVE.computeIfAbsent(var0, var0x -> createOverlay(var0x, true)) : LIT.computeIfAbsent(var0, var0x -> createOverlay(var0x, false));
      } else {
         return var1 ? RenderType.entityTranslucentEmissive(var0) : RenderType.entityTranslucent(var0);
      }
   }

   private static RenderType createOverlay(ResourceLocation var0, boolean var1) {
      return RenderType.create(
         "bustling_npc_overlay",
         DefaultVertexFormat.NEW_ENTITY,
         Mode.QUADS,
         1536,
         false,
         true,
         CompositeState.builder()
            .setShaderState(var1 ? RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER : RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
            .setTextureState(new TextureStateShard(var0, false, false))
            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
            .setCullState(NO_CULL)
            .setLightmapState(var1 ? NO_LIGHTMAP : LIGHTMAP)
            .setOverlayState(OVERLAY)
            .setDepthTestState(LEQUAL_DEPTH_TEST)
            .setLayeringState(POLYGON_OFFSET_LAYERING)
            .setWriteMaskState(COLOR_WRITE)
            .createCompositeState(false)
      );
   }
}
