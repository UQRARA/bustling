package dev.bustling;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

public final class BustlingMixinPlugin implements IMixinConfigPlugin {
    private static final Set<String> BUILTIN = Set.of(
            "BakedRegistryAccessor", "BlockOverlayMixin", "ClientDevicePlacementMixin",
            "ClientExplosionMixin", "CrowdCameraRangeMixin", "CrowdNameMixin",
            "CrowdUmbrellaPoseMixin", "DeviceExperienceMixin", "DeviceLifecycleMixin",
            "DeviceParticleMixin", "DevicePlacementMixin", "DeviceRedstoneMixin",
            "DeviceShapeMixin", "DeviceSpawnerMixin", "DeviceViewBlockMixin",
            "DynamicLightEntityRendererMixin", "DynamicLightLevelRendererMixin", "DynamicTextureUploadMixin",
            "EditorKeyboardMixin", "EditorMouseMixin", "ExplosionAccessor",
            "FreshSpawnMixin", "HorsePoseAccessor", "MobSpawnReasonMixin",
            "NaturalSpawnBlockMixin", "NodeAttackMixin", "NodeMouseMixin",
            "PlayerShapeAccessor", "PostShaderOverlayMixin", "ProjectileImpactMixin", "RenderTypeAccessor",
            "ServerExplosionMixin", "ShadowFlagAccessor", "SpawnerSpawnMixin",
            "StructureBlockLayoutsMixin", "StructureMobMixin", "StructureStartLayoutsMixin",
            "StructureTemplateIdMixin", "StructureTemplatePlacementMixin", "ToolItemModelMixin",
            "ToolStackMixin", "TooltipColorsMixin", "VehicleAccessor",
            "WalkStateAccessor");

    public boolean shouldApplyMixin(String target, String mixin) {
        String name = mixin.substring(mixin.lastIndexOf('.') + 1);
        if (BUILTIN.contains(name)) return true;
        String expected = switch (name) {
            case "IrisHeldLightMixin" -> "net.irisshaders.iris.uniforms.IdMapUniforms$HeldItemSupplier";
            case "IrisShadowRendererMixin" -> "net.irisshaders.iris.shadows.ShadowRenderer";
            case "CustomNpcOverlayMixin" -> "noppes.npcs.client.layer.LayerGlow";
            case "VoxyOpaqueDepthMixin" -> "me.cortex.voxy.client.core.AbstractRenderPipeline";
            case "SodiumDeviceContextMixin" -> "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderContext";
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
            if (name.equals("SodiumDeviceContextMixin")) {
                return node.methods.stream().anyMatch(m -> m.name.equals("update") &&
                        (m.desc.equals("(Lnet/minecraft/class_2338;Lnet/minecraft/class_2338;Lnet/minecraft/class_2680;Lnet/minecraft/class_1087;J)V")
                        || m.desc.equals("(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/client/resources/model/BakedModel;J)V")))
                        && (field(node, "model", "Lnet/minecraft/class_1087;")
                        || field(node, "model", "Lnet/minecraft/client/resources/model/BakedModel;"));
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
