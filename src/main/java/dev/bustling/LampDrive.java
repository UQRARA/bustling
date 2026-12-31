package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Arrays;
import java.util.List;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;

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

    private static ResourceLocation id(String name) {
        return ToolModels.model(name);
    }

    static void register(ModelLoadingPlugin.Context ctx) {
        ctx.addModels(Arrays.asList(IDS));
    }

    static void reset() {
        Arrays.fill(cache, null);
        Arrays.fill(rotor, null);
        focusRing = null;
        wheel = null;
    }

    static BakedModel camera() {
        if (cache[2] != null) return cache[2];
        BakedModel body = ToolModels.loadedModel(id("object_editor"));
        BakedModel lens = ToolModels.loadedModel(id("motion/object_editor_lens"));
        BakedModel gear = ToolModels.loadedModel(IDS[7]);
        if (body == null) return null;
        if (lens != null && gear != null) {
            focusRing = new ToolMotion.Part(gear, ToolMotion.Movement.STILL);
            ToolMotion.Part lensPart = new ToolMotion.Part(lens, ToolMotion.Movement.OBJECT_LENS);
            return cache[2] = new ToolMotion.Assembly(body, List.of(body, focusRing, lensPart));
        }
        return body;
    }

    static BakedModel get() {
        int idx = DistrictTool.isDeleting() ? 1 : 0;
        if (cache[idx] != null) return cache[idx];
        BakedModel body = ToolModels.loadedModel(IDS[idx * 3]);
        BakedModel core = ToolModels.loadedModel(IDS[idx * 3 + 1]);
        BakedModel shell = ToolModels.loadedModel(IDS[idx * 3 + 2]);
        BakedModel gear = ToolModels.loadedModel(IDS[6]);
        if (body == null) return null;
        if (core != null && shell != null && gear != null) {
            ToolMotion.Part cPart = rotor[idx * 2] = new ToolMotion.Part(core, ToolMotion.Movement.CRYSTAL_CORE);
            ToolMotion.Part sPart = rotor[idx * 2 + 1] = new ToolMotion.Part(shell, ToolMotion.Movement.CRYSTAL_SHELL);
            if (wheel == null) wheel = new ToolMotion.Part(gear, ToolMotion.Movement.STILL);
            return cache[idx] = new ToolMotion.Assembly(body, List.of(body, cPart, wheel, sPart));
        }
        return body;
    }

    static boolean crystal(ToolMotion.Part part) {
        return part == rotor[0] || part == rotor[1] || part == rotor[2] || part == rotor[3];
    }

    static List<RenderType> luminousLayers() {
        return List.of(RenderType.translucent());
    }

    static boolean apply(ToolMotion.Part part, PoseStack pose) {
        return motion(part, pose, ToolMotion.seconds());
    }

    static boolean motion(ToolMotion.Part part, PoseStack pose, double secs) {
        if (part == focusRing) {
            pose.translate(0.5, 0.4375, 0.0);
            pose.mulPose(Axis.ZP.rotationDegrees((float) (secs * 46.0 % 360.0)));
            pose.translate(-0.5, -0.4375, 0.0);
            return true;
        }
        boolean isWheel = part == wheel;
        if (!isWheel && !crystal(part)) return false;
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees((float) (secs * (isWheel ? -32 : 42) % 360.0)));
        pose.translate(-0.5, 0.0, -0.5);
        return true;
    }
}
