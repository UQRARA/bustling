package dev.bustling;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

public final class BustlingMixinPlugin implements IMixinConfigPlugin {
    private static final Set<String> BUILTIN = Set.of(
            "ClientDevicePlacementMixin", "ClientExplosionMixin", "CrowdCameraRangeMixin",
            "CrowdUmbrellaPoseMixin", "DeviceLifecycleMixin", "DeviceModelMixin",
            "DeviceParticleMixin", "DevicePlacementMixin", "DeviceRedstoneMixin",
            "DeviceShapeMixin", "DeviceSpawnerMixin", "DeviceViewBlockMixin",
            "DynamicLightEntityRendererMixin", "DynamicLightLevelRendererMixin", "DynamicTextureUploadMixin",
            "EditorKeyboardMixin", "EditorMouseMixin", "ExplosionAccessor",
            "HorsePoseAccessor", "NodeAttackMixin", "NodeMouseMixin",
            "PlayerShapeAccessor", "PostShaderOverlayMixin", "RenderTypeAccessor", "ShadowFlagAccessor",
            "StructureBlockLayoutsMixin", "StructureStartLayoutsMixin", "StructureTemplateIdMixin",
            "StructureTemplatePlacementMixin", "ToolItemModelMixin", "ToolStackMixin",
            "VehicleAccessor", "WalkStateAccessor");

    public boolean shouldApplyMixin(String target, String mixin) {
        String name = mixin.substring(mixin.lastIndexOf('.') + 1);
        if (BUILTIN.contains(name)) return true;
        String expected = switch (name) {
            case "IrisHeldLightMixin" -> "net.irisshaders.iris.uniforms.IdMapUniforms$HeldItemSupplier";
            case "IrisShadowRendererMixin" -> "net.irisshaders.iris.shadows.ShadowRenderer";
            case "CustomNpcOverlayMixin" -> "noppes.npcs.client.layer.LayerGlow";
            case "VoxyOpaqueDepthMixin" -> "me.cortex.voxy.client.core.AbstractRenderPipeline";
            default -> null;
        };
        if (expected == null || !expected.equals(target)) return false;
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(target, true);
            if (node == null) return false;
            if (name.equals("IrisHeldLightMixin")) {
                return node.methods.stream().anyMatch(m -> m.name.equals("update") && m.desc.equals("()V"))
                        && field(node, "hand", "Lnet/minecraft/")
                        && field(node, "itemIdMap", "Lit/unimi/dsi/fastutil/objects/Object2IntFunction;")
                        && field(node, "applyOldHandLight", "Z") && field(node, "intID", "I")
                        && field(node, "lightValue", "I") && field(node, "lightColor", "Lorg/joml/Vector3f;");
            }
            return true;
        } catch (Exception | LinkageError absent) {
            return false;
        }
    }

    private static boolean field(ClassNode node, String name, String descriptor) {
        return node.fields.stream().anyMatch(f -> name.equals(f.name) && f.desc.startsWith(descriptor));
    }
    public void onLoad(String mixinPackage) {}
    public String getRefMapperConfig() { return null; }
    public void acceptTargets(Set<String> mine, Set<String> others) {}
    public List<String> getMixins() { return null; }
    public void preApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
    public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
}
