package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.ForgeRenderTypes;
import net.minecraftforge.client.event.ModelEvent.RegisterAdditional;

final class LampDrive {
   private static final ResourceLocation[] IDS = new ResourceLocation[]{
      id("district_tool"),
      id("motion/district_tool_core"),
      id("motion/district_tool_shell"),
      id("district_tool_delete"),
      id("motion/district_tool_delete_core"),
      id("motion/district_tool_delete_shell"),
      id("motion/district_tool_gear"),
      id("motion/object_editor_gear")
   };
   private static final BakedModel[] cache = new BakedModel[3];
   private static final ToolMotion.Part[] rotor = new ToolMotion.Part[4];
   private static ToolMotion.Part wheel;
   private static ToolMotion.Part focusRing;

   private static ResourceLocation id(String var0) {
      return ToolModels.model(var0);
   }

   static void register(RegisterAdditional var0) {
      for (ResourceLocation var4 : IDS) {
         var0.register(var4);
      }
   }

   static void reset() {
      Arrays.fill(cache, null);
      Arrays.fill(rotor, null);
      focusRing = null;
      wheel = null;
   }

   static BakedModel camera() {
      if (cache[2] != null) {
         return cache[2];
      } else {
         ModelManager var0 = Minecraft.getInstance().getModelManager();
         BakedModel var1 = var0.getModel(id("object_editor"));
         BakedModel var2 = var0.getModel(id("motion/object_editor_lens"));
         BakedModel var3 = var0.getModel(IDS[7]);
         if (var1 == var0.getMissingModel()) {
            return null;
         } else if (var2 != var0.getMissingModel() && var3 != var0.getMissingModel()) {
            focusRing = new ToolMotion.Part(var3, ToolMotion.Movement.STILL);
            ToolMotion.Part var4 = new ToolMotion.Part(var2, ToolMotion.Movement.OBJECT_LENS);
            return cache[2] = new ToolMotion.Assembly(var1, List.of(var1, focusRing, var4));
         } else {
            return var1;
         }
      }
   }

   static BakedModel get() {
      int var0 = DistrictTool.isDeleting() ? 1 : 0;
      if (cache[var0] != null) {
         return cache[var0];
      } else {
         ModelManager var1 = Minecraft.getInstance().getModelManager();
         BakedModel var2 = var1.getModel(IDS[var0 * 3]);
         BakedModel var3 = var1.getModel(IDS[var0 * 3 + 1]);
         BakedModel var4 = var1.getModel(IDS[var0 * 3 + 2]);
         BakedModel var5 = var1.getModel(IDS[6]);
         BakedModel var6 = var1.getMissingModel();
         if (var2 == var6) {
            return null;
         } else if (var3 != var6 && var4 != var6 && var5 != var6) {
            ToolMotion.Part var7 = rotor[var0 * 2] = new ToolMotion.Part(var3, ToolMotion.Movement.CRYSTAL_CORE);
            ToolMotion.Part var8 = rotor[var0 * 2 + 1] = new ToolMotion.Part(var4, ToolMotion.Movement.CRYSTAL_SHELL);
            if (wheel == null) {
               wheel = new ToolMotion.Part(var5, ToolMotion.Movement.STILL);
            }

            return cache[var0] = new ToolMotion.Assembly(var2, List.of(var2, var7, wheel, var8));
         } else {
            return var2;
         }
      }
   }

   static boolean crystal(ToolMotion.Part var0) {
      return var0 == rotor[0] || var0 == rotor[1] || var0 == rotor[2] || var0 == rotor[3];
   }

   static List<RenderType> luminousLayers() {
      return List.of(ForgeRenderTypes.ITEM_UNLIT_TRANSLUCENT.get());
   }

   static boolean motion(ToolMotion.Part var0, PoseStack var1, double var2) {
      if (var0 == focusRing) {
         var1.translate(0.5, 0.4375, 0.0);
         var1.mulPose(Axis.ZP.rotationDegrees((float)(var2 * 46.0 % 360.0)));
         var1.translate(-0.5, -0.4375, 0.0);
         return true;
      } else {
         boolean var4 = var0 == wheel;
         if (!var4 && !crystal(var0)) {
            return false;
         } else {
            var1.translate(0.5, 0.0, 0.5);
            var1.mulPose(Axis.YP.rotationDegrees((float)(var2 * (var4 ? -32 : 42) % 360.0)));
            var1.translate(-0.5, 0.0, -0.5);
            return true;
         }
      }
   }
}
