package dev.bustling;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.lwjgl.opengl.GL45C;

public final class VerifyBeta5NeoTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static boolean near(double a, double b, double eps) {
        return Math.abs(a - b) <= eps;
    }

    public static void main(String[] args) throws Exception {
        // Beta3 invariants
        check("anim_layer".equals(NativeAnimLayer.COMPAT_ID), "bad compat id");
        check(NativeAnimLayer.MAX_DIST_SQ == 784.0, "bad max dist sq");
        check(NativeAnimLayer.MAX_PER_FRAME == 48, "bad max per frame");
        check(!NativeAnimLayer.isNativePlayer(null), "null native player");
        check(!YsmClientModels.isCrowdPlayer(null), "null crowd player");

        boolean hasAnimLayer = false;
        for (ModSupportTab.ModEntry entry : ModSupportTab.COMPAT_MODS) {
            check(!"resource_pack_anim".equals(entry.modId()) && !"anim_packs".equals(entry.key()), "old entry present");
            if ("anim_layer".equals(entry.modId()) && "anim_layer".equals(entry.key())) hasAnimLayer = true;
        }
        check(hasAnimLayer, "anim_layer missing");
        check(ClientSkinPacks.nativeSkinTexture(null) != null, "null fallback");
        ClientSkinPacks.clearNativeSkins();

        Field failed = NativeAnimLayer.class.getDeclaredField("failed");
        failed.setAccessible(true);
        NativeAnimLayer.onRenderFailure(new RuntimeException("synthetic"));
        check(failed.getBoolean(null), "circuit breaker did not trip");
        NativeAnimLayer.resetFailure();
        check(!failed.getBoolean(null), "circuit breaker did not reset");

        Class<?> bindingsCls = Class.forName("dev.bustling.YsmClientModels$Bindings");
        Method load = bindingsCls.getDeclaredMethod("load");
        load.setAccessible(true);
        Object bindings = load.invoke(null);
        Method suppressAccessor = bindingsCls.getDeclaredMethod("suppress");
        suppressAccessor.setAccessible(true);
        Method suppressMethod = (Method) suppressAccessor.invoke(bindings);
        check(suppressMethod != null && "oOoo00O0o0oO0o0oO00OO0O0".equals(suppressMethod.getName()), "YSM suppress mismatch");

        // Beta4 body-local projection & post-shader overlay checks
        double stroll = 0.0675;
        double expected = stroll * 1.85;
        double[] s = NativeAnimLayer.computeBodyLocalVelocity(0.0, -0.04, stroll, 0.0F, true, false, false);
        double[] e = NativeAnimLayer.computeBodyLocalVelocity(stroll, 0.02, 0.0, (float) (Math.PI * 0.5), true, false, false);
        double[] n = NativeAnimLayer.computeBodyLocalVelocity(0.0, 0.0, -stroll, (float) Math.PI, true, false, false);
        double[] w = NativeAnimLayer.computeBodyLocalVelocity(-stroll, 0.0, 0.0, (float) (-Math.PI * 0.5), true, false, false);
        check(near(s[0], 0, 1e-6) && near(s[1], 0, 1e-6) && near(s[2], expected, 1e-6), "south failed");
        check(near(e[0], 0, 1e-6) && near(e[1], 0, 1e-6) && near(e[2], expected, 1e-6), "east failed");
        check(near(n[0], 0, 1e-6) && near(n[1], 0, 1e-6) && near(n[2], expected, 1e-6), "north failed");
        check(near(w[0], 0, 1e-6) && near(w[1], 0, 1e-6) && near(w[2], expected, 1e-6), "west failed");
        RenderPolicy.beginFrame();
        check(!RenderPolicy.isShaderPackActive(), "shader pack active without iris");
        BustlingMixinPlugin plugin = new BustlingMixinPlugin();
        check(plugin.shouldApplyMixin("net.minecraft.client.renderer.LevelRenderer", "dev.bustling.mixin.PostShaderOverlayMixin"),
                "plugin rejected PostShaderOverlayMixin");

        // Beta5 VoxyCrowdDepth format normalization & glBlitNamedFramebuffer checks
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_COMPONENT, 24, 0) == GL45C.GL_DEPTH_COMPONENT24, "unsized 24");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_COMPONENT, 32, 0) == GL45C.GL_DEPTH_COMPONENT32F, "unsized 32");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_STENCIL, 24, 8) == GL45C.GL_DEPTH24_STENCIL8, "unsized ds");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH24_STENCIL8, 24, 8) == GL45C.GL_DEPTH24_STENCIL8, "sized ds");
        ClassLoader cl = VerifyBeta5NeoTest.class.getClassLoader();
        try (InputStream in = cl.getResourceAsStream("dev/bustling/VoxyCrowdDepth.class")) {
            String ascii = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            check(!ascii.contains("glCopyImageSubData"), "VoxyCrowdDepth still calls glCopyImageSubData");
            check(ascii.contains("glBlitNamedFramebuffer"), "VoxyCrowdDepth missing glBlitNamedFramebuffer");
        }
        System.out.println("VerifyBeta5NeoTest PASS (all beta3 + beta4 + beta5 Voxy depth checks passed)");
    }
}
