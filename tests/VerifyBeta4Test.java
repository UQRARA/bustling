package dev.bustling;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Regression & unit tests for 0.3.0-beta.4: PostShaderOverlayPass + NativeAnimLayer body-local motion sync. */
public final class VerifyBeta4Test {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        System.out.println("  [PASS] " + msg);
    }

    private static boolean near(double a, double b, double eps) {
        return Math.abs(a - b) <= eps;
    }

    public static void main(String[] args) throws Exception {
        String loader = args.length > 0 ? args[0] : "forge";
        System.out.println("=== Beta4 Post-Shader Overlay & Motion Sync Test (" + loader + ") ===");

        // 1. Body-local velocity projection across all 4 cardinal facings (stroll 1.35 b/s = 0.0675 b/tick)
        double stroll = 0.0675;
        double expectedBoost = stroll * 1.85; // 0.124875 -> Punchy Moves walkStrength=1.0, walkWeight=1.0
        double[] south = NativeAnimLayer.computeBodyLocalVelocity(0.0, -0.04, stroll, 0.0F, true, false, false);
        check(near(south[0], 0.0, 1e-6) && near(south[1], 0.0, 1e-6) && near(south[2], expectedBoost, 1e-6),
                "South (yaw=0): forward=+Z boosted into walk range, strafe=0, grounded dy=0");

        double[] east = NativeAnimLayer.computeBodyLocalVelocity(stroll, 0.02, 0.0, (float) (Math.PI * 0.5), true, false, false);
        check(near(east[0], 0.0, 1e-6) && near(east[1], 0.0, 1e-6) && near(east[2], expectedBoost, 1e-6),
                "East (yaw=+PI/2): forward=+Z boosted into walk range, strafe=0");

        double[] north = NativeAnimLayer.computeBodyLocalVelocity(0.0, 0.0, -stroll, (float) Math.PI, true, false, false);
        check(near(north[0], 0.0, 1e-6) && near(north[1], 0.0, 1e-6) && near(north[2], expectedBoost, 1e-6),
                "North (yaw=PI): forward=+Z boosted into walk range, strafe=0");

        double[] west = NativeAnimLayer.computeBodyLocalVelocity(-stroll, 0.0, 0.0, (float) (-Math.PI * 0.5), true, false, false);
        check(near(west[0], 0.0, 1e-6) && near(west[1], 0.0, 1e-6) && near(west[2], expectedBoost, 1e-6),
                "West (yaw=-PI/2): forward=+Z boosted into walk range, strafe=0");

        // 2. Slow stroll (1.0 b/s = 0.05 b/tick) still clears Punchy Moves idle threshold (> 0.09)
        double[] slow = NativeAnimLayer.computeBodyLocalVelocity(0.0, 0.0, 0.05, 0.0F, true, false, false);
        check(slow[2] > 0.09 && slow[2] <= 0.16, "Slow stroll 1.0 b/s boosted to " + slow[2] + " (>0.09)");

        // 3. Running speed (>= 0.16 b/tick) passes through up to 0.32 cap
        double[] run = NativeAnimLayer.computeBodyLocalVelocity(0.0, 0.0, 0.24, 0.0F, true, false, false);
        check(near(run[2], 0.24, 1e-6), "Run speed 0.24 b/tick preserved without distortion");
        double[] sprintCap = NativeAnimLayer.computeBodyLocalVelocity(0.0, 0.0, 0.60, 0.0F, true, false, false);
        check(near(sprintCap[2], 0.32, 1e-6), "Extreme speed capped cleanly at 0.32 b/tick");

        // 4. Backpedal preserves negative localZ
        double[] back = NativeAnimLayer.computeBodyLocalVelocity(0.0, 0.0, -0.07, 0.0F, true, false, false);
        check(back[2] < -0.10 && near(back[0], 0.0, 1e-6), "Backward retreat projects to negative localZ");

        // 5. Stationary & sitting zeroing
        double[] still = NativeAnimLayer.computeBodyLocalVelocity(0.0005, 0.0, 0.0005, 0.0F, true, false, false);
        check(still[0] == 0.0 && still[1] == 0.0 && still[2] == 0.0, "Sub-threshold motion snaps to zero");
        double[] seated = NativeAnimLayer.computeBodyLocalVelocity(0.1, 0.2, 0.1, 0.0F, false, false, true);
        check(seated[0] == 0.0 && seated[1] == 0.0 && seated[2] == 0.0, "Sitting zeroes all velocity components");

        // 6. Airborne / floating vertical velocity preserved and clamped to [-0.5, 0.5]
        double[] swimUp = NativeAnimLayer.computeBodyLocalVelocity(0.0, 0.18, 0.06, 0.0F, false, true, false);
        check(near(swimUp[1], 0.18, 1e-6) && swimUp[2] > 0.09, "Floating preserves vertical velocity");
        double[] fallClamp = NativeAnimLayer.computeBodyLocalVelocity(0.0, -1.2, 0.0, 0.0F, false, false, false);
        check(near(fallClamp[1], -0.5, 1e-6), "Airborne vertical velocity clamped to -0.5");

        // 7. RenderPolicy shaderpack detection safe headlessly without Iris
        RenderPolicy.beginFrame();
        check(!RenderPolicy.isShaderPackActive(), "RenderPolicy.isShaderPackActive() safely returns false without Iris");

        // 8. BustlingMixinPlugin enables PostShaderOverlayMixin
        BustlingMixinPlugin plugin = new BustlingMixinPlugin();
        check(plugin.shouldApplyMixin("net.minecraft.client.renderer.LevelRenderer", "dev.bustling.mixin.PostShaderOverlayMixin"),
                "BustlingMixinPlugin enables PostShaderOverlayMixin");

        // 9. Verify mixin config & bytecode hooks in classpath JAR
        ClassLoader cl = VerifyBeta4Test.class.getClassLoader();
        String mixinJson = "fabric".equals(loader) ? "/bustling.mixins.json" : "/bustling.iris.mixins.json";
        try (InputStream in = VerifyBeta4Test.class.getResourceAsStream(mixinJson)) {
            check(in != null, "Mixin config " + mixinJson + " present");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            check(text.contains("\"PostShaderOverlayMixin\""), mixinJson + " registers PostShaderOverlayMixin");
        }
        try (InputStream in = cl.getResourceAsStream("dev/bustling/mixin/PostShaderOverlayMixin.class")) {
            check(in != null, "PostShaderOverlayMixin.class present in JAR");
        }
        try (InputStream in = cl.getResourceAsStream("dev/bustling/ShaderOverlayPass.class")) {
            check(in != null, "ShaderOverlayPass.class present in JAR");
        }
        try (InputStream in = cl.getResourceAsStream("dev/bustling/CrowdRenderer.class")) {
            String ascii = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            check(ascii.contains("prepareFrame"), "CrowdRenderer calls NativeAnimLayer.prepareFrame");
        }
        try (InputStream in = cl.getResourceAsStream("dev/bustling/YsmClientModels.class")) {
            String ascii = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            check(ascii.contains("syncMotionAfterMobMotion"), "YsmClientModels calls NativeAnimLayer.syncMotionAfterMobMotion");
        }

        System.out.println("VERIFY_BETA4_ALL_PASSED (" + loader + ")");
    }
}
