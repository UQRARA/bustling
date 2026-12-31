package dev.bustling;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

public final class BustlingMixinPlugin implements IMixinConfigPlugin {
   public void onLoad(String var1) {
   }

   public String getRefMapperConfig() {
      return null;
   }

   public boolean shouldApplyMixin(String var1, String var2) {
      if (var2.endsWith("DynamicTextureUploadMixin")
         || var2.endsWith("NodeMouseMixin")
         || var2.endsWith("NodeAttackMixin")
         || var2.endsWith("EditorMouseMixin")
         || var2.endsWith("EditorKeyboardMixin")
         || var2.endsWith("CrowdUmbrellaPoseMixin")
         || var2.endsWith("CrowdCameraRangeMixin")
         || var2.endsWith("ClientExplosionMixin")
         || var2.endsWith("DynamicLightLevelRendererMixin")
         || var2.endsWith("DynamicLightEntityRendererMixin")
         || var2.endsWith("PostShaderOverlayMixin")) {
         return true;
      } else if (var1.startsWith("net.minecraft.world.level.") && var2.contains(".Structure")) {
         return true;
      } else if (var2.endsWith("DevicePlacementMixin")
         || var2.endsWith("DeviceLifecycleMixin")
         || var2.endsWith("DeviceSpawnerMixin")
         || var2.endsWith("DeviceRedstoneMixin")
         || var2.endsWith("DeviceShapeMixin")
         || var2.endsWith("DeviceViewBlockMixin")
         || var2.endsWith("ToolItemModelMixin")
         || var2.endsWith("DeviceModelMixin")
         || var2.endsWith("ClientDevicePlacementMixin")) {
         return true;
      } else if (!var1.equals("net.irisshaders.iris.shadows.ShadowRenderer")
         && !var1.equals("net.irisshaders.iris.uniforms.IdMapUniforms$HeldItemSupplier")
         && !var1.equals("me.cortex.voxy.client.core.AbstractRenderPipeline")
         && !var1.equals("noppes.npcs.client.layer.LayerGlow")) {
         return false;
      } else {
         try {
            return MixinService.getService().getBytecodeProvider().getClassNode(var1, true) != null;
         } catch (LinkageError | Exception var4) {
            return false;
         }
      }
   }

   public void acceptTargets(Set<String> var1, Set<String> var2) {
   }

   public List<String> getMixins() {
      return null;
   }

   public void preApply(String var1, ClassNode var2, String var3, IMixinInfo var4) {
   }

   public void postApply(String var1, ClassNode var2, String var3, IMixinInfo var4) {
   }
}
