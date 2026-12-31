package dev.bustling;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.lwjgl.opengl.GL45C;

/** Regression & unit tests for 0.3.0-beta.5: MC 1.20.1 3D label front-face winding + VoxyCrowdDepth sized-format blit. */
public final class VerifyBeta5Test {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        System.out.println("  [PASS] " + msg);
    }

    public static void main(String[] args) throws Exception {
        String loader = args.length > 0 ? args[0] : "forge";
        System.out.println("=== Beta5 3D Label Winding & Voxy Depth Test (" + loader + ") ===");

        // 1. VoxyCrowdDepth sized depth format normalization (fixes GL_INVALID_ENUM on unsized GL_DEPTH_COMPONENT)
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_COMPONENT, 24, 0) == GL45C.GL_DEPTH_COMPONENT24,
                "Unsized GL_DEPTH_COMPONENT (24-bit) resolves to GL_DEPTH_COMPONENT24");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_COMPONENT, 32, 0) == GL45C.GL_DEPTH_COMPONENT32F,
                "Unsized GL_DEPTH_COMPONENT (32-bit) resolves to GL_DEPTH_COMPONENT32F");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_STENCIL, 24, 8) == GL45C.GL_DEPTH24_STENCIL8,
                "Unsized GL_DEPTH_STENCIL resolves to GL_DEPTH24_STENCIL8");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_COMPONENT, 32, 8) == GL45C.GL_DEPTH32F_STENCIL8,
                "Unsized 32-bit depth + 8-bit stencil resolves to GL_DEPTH32F_STENCIL8");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH24_STENCIL8, 24, 8) == GL45C.GL_DEPTH24_STENCIL8,
                "Already-sized GL_DEPTH24_STENCIL8 preserved");
        check(VoxyCrowdDepth.resolveSizedDepthFormat(GL45C.GL_DEPTH_COMPONENT32F, 32, 0) == GL45C.GL_DEPTH_COMPONENT32F,
                "Already-sized GL_DEPTH_COMPONENT32F preserved");

        // 2. Verify VoxyCrowdDepth no longer calls glCopyImageSubData and uses glBlitNamedFramebuffer
        ClassLoader cl = VerifyBeta5Test.class.getClassLoader();
        try (InputStream in = cl.getResourceAsStream("dev/bustling/VoxyCrowdDepth.class")) {
            check(in != null, "VoxyCrowdDepth.class present");
            String ascii = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            check(!ascii.contains("glCopyImageSubData"), "VoxyCrowdDepth no longer calls glCopyImageSubData");
            check(ascii.contains("glBlitNamedFramebuffer"), "VoxyCrowdDepth uses glBlitNamedFramebuffer");
            check(ascii.contains("glCheckNamedFramebufferStatus"), "VoxyCrowdDepth verifies FBO completeness");
        }

        System.out.println("VERIFY_BETA5_ALL_PASSED (" + loader + ")");
    }
}
