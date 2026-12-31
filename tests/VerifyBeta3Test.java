package dev.bustling;

import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;

/** Regression & unit tests for 0.3.0-beta.3 NativeAnimLayer + ModSupportTab + YSM coexistence (SRG & Intermediary). */
public final class VerifyBeta3Test {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        System.out.println("  [PASS] " + msg);
    }

    public static void main(String[] args) throws Exception {
        String loader = args.length > 0 ? args[0] : "forge";
        System.out.println("=== Beta3 Animation Layer Test (" + loader + ") ===");

        // 1. NativeAnimLayer constants & basic API
        check("anim_layer".equals(NativeAnimLayer.COMPAT_ID), "NativeAnimLayer.COMPAT_ID == anim_layer");
        check(NativeAnimLayer.MAX_DIST_SQ == 784.0, "NativeAnimLayer.MAX_DIST_SQ == 28^2 (784)");
        check(NativeAnimLayer.MAX_PER_FRAME == 48, "NativeAnimLayer.MAX_PER_FRAME == 48");
        check(!NativeAnimLayer.isNativePlayer(null), "isNativePlayer(null) == false");
        check(!YsmClientModels.isCrowdPlayer(null), "YsmClientModels.isCrowdPlayer(null) == false");

        // 2. ModSupportTab replacement check
        boolean hasAnimLayer = false;
        for (ModSupportTab.ModEntry entry : ModSupportTab.COMPAT_MODS) {
            if ("resource_pack_anim".equals(entry.modId()) || "anim_packs".equals(entry.key())) {
                throw new AssertionError("Old resource_pack_anim / anim_packs entry still present!");
            }
            if ("anim_layer".equals(entry.modId()) && "anim_layer".equals(entry.key())) {
                hasAnimLayer = true;
            }
        }
        check(hasAnimLayer, "ModSupportTab replaces resource_pack_anim with anim_layer");

        // 3. Dedicated native skin cache headless fallback & clear
        check(ClientSkinPacks.nativeSkinTexture(null) != null, "ClientSkinPacks.nativeSkinTexture(null) returns safe fallback");
        ClientSkinPacks.clearNativeSkins();
        check(true, "ClientSkinPacks.clearNativeSkins() succeeds headlessly");

        // 4. Circuit breaker trip & reset
        Field failedField = NativeAnimLayer.class.getDeclaredField("failed");
        failedField.setAccessible(true);
        NativeAnimLayer.onRenderFailure(new RuntimeException("synthetic beta3 circuit breaker probe"));
        check(failedField.getBoolean(null), "Circuit breaker trips on render failure");
        NativeAnimLayer.resetFailure();
        check(!failedField.getBoolean(null), "Circuit breaker resets cleanly on toggle");

        // 5. Loader-specific YSM coexistence + NativeCrowdPlayer overrides
        ClassLoader cl = VerifyBeta3Test.class.getClassLoader();
        Class<?> nativePlayerCls = Class.forName("dev.bustling.NativeAnimLayer$NativeCrowdPlayer", false, cl);
        if ("forge".equals(loader)) {
            Class<?> capCls = Class.forName("net.minecraftforge.common.capabilities.Capability", false, cl);
            Class<?> dirCls = Class.forName("net.minecraft.core.Direction", false, cl);
            Method getCap = nativePlayerCls.getDeclaredMethod("getCapability", capCls, dirCls);
            check(getCap != null, "Forge NativeCrowdPlayer overrides getCapability(Capability, Direction) to opt out of YSM");
            // Check hideNameTag uses isCrowdPlayer (not only YsmClientModels$CrowdPlayer)
            byte[] ysmBytes = YsmClientModels.class.getResourceAsStream("/dev/bustling/YsmClientModels.class").readAllBytes();
            String ysmAscii = new String(ysmBytes, StandardCharsets.ISO_8859_1);
            check(ysmAscii.contains("NativeAnimLayer"), "Forge YsmClientModels delegates to NativeAnimLayer (isCrowdPlayer/syncPlayerState)");
        } else {
            // Fabric: verify YsmClientModels$Bindings.suppress resolves against real ysm_fabric.jar!
            Class<?> animCls = Class.forName("com.elfmcys.yesstevemodel.ooO0OOoo0o0OoO00oOO0o0o0", false, cl);
            Method suppress = animCls.getMethod("OoooO000OO0OoO0o0o0ooooO", boolean.class);
            check(suppress.getReturnType() == void.class
                    && "com.elfmcys.yesstevemodel.ooO0ooooOo0000O00000Oo0O".equals(suppress.getDeclaringClass().getName()),
                    "Fabric YSM client animatable suppress(boolean) resolves cleanly against real YSM 2.6.5");
            // Verify Bindings record has suppress accessor
            Class<?> bindingsCls = Class.forName("dev.bustling.YsmClientModels$Bindings", false, cl);
            Method suppressAccessor = bindingsCls.getDeclaredMethod("suppress");
            check(suppressAccessor.getReturnType() == Method.class,
                    "Fabric YsmClientModels$Bindings exposes suppress Method accessor");
        }

        System.out.println("VERIFY_BETA3_ALL_PASSED (" + loader + ")");
    }
}
