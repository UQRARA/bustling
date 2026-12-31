package dev.bustling;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL45C;
import org.lwjgl.system.MemoryStack;

/**
 * Captures Voxy's distant opaque LOD depth so distant Bustling crowds are cleanly occluded behind Voxy terrain,
 * then restores every non-crowd pixel of the active framebuffer's depth attachment right after crowd rendering.
 *
 * <p>All intermediate depth copies use guaranteed-sized {@code GL_DEPTH_COMPONENT32F} textures with dedicated
 * depth-only FBOs copied via {@code glBlitNamedFramebuffer(GL_DEPTH_BUFFER_BIT)}, avoiding {@code GL_INVALID_ENUM}
 * and {@code GL_INVALID_OPERATION} when Minecraft/Iris exposes unsized {@code GL_DEPTH_COMPONENT} depth textures.
 */
public final class VoxyCrowdDepth {
    private static final String FULLSCREEN_VERT = """
            #version 330 core
            out vec2 uv;
            void main() {
                uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    private static final String MERGE_FRAG = """
            #version 330 core
            uniform sampler2D opaqueDepth;
            uniform mat4 toSceneClip;
            in vec2 uv;
            void main() {
                float depth = texture(opaqueDepth, uv).r;
                // The LOD mask uses the depth endpoints for vanilla terrain and sky pixels.
                if (depth <= 0.0 || depth >= 1.0) discard;
                vec4 clip = toSceneClip * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
                if (clip.w <= 0.0 || abs(clip.z) >= clip.w) discard;
                gl_FragDepth = (clip.z / clip.w * 0.5 + 0.5) * gl_DepthRange.diff + gl_DepthRange.near;
            }
            """;

    private static final String RESTORE_FRAG = """
            #version 330 core
            uniform sampler2D backupDepth;
            uniform sampler2D mergedDepth;
            uniform sampler2D afterDepth;
            in vec2 uv;
            void main() {
                float dBackup = texture(backupDepth, uv).r;
                float dMerged = texture(mergedDepth, uv).r;
                float dAfter  = texture(afterDepth, uv).r;
                // Restore every pixel where Voxy wrote depth (dMerged < dBackup) and no crowd drew in front of it.
                if (dMerged < dBackup && dAfter >= dMerged) {
                    gl_FragDepth = dBackup;
                } else {
                    discard;
                }
            }
            """;

    private record Matrices(Field lod, Field projection, Field view) {}

    private static final ClassValue<Matrices> MATRICES = new ClassValue<>() {
        @Override
        protected Matrices computeValue(Class<?> type) {
            try {
                return new Matrices(
                        type.getField("MVP"),
                        type.getField("vanillaProjection"),
                        type.getField("modelView"));
            } catch (NoSuchFieldException ignored) {
                return null;
            }
        }
    };

    private static final Matrix4f toSceneClip = new Matrix4f();
    private static final Matrix4f inverseLod = new Matrix4f();

    private static int texture;
    private static int captureFbo;
    private static int srcDepthFbo;
    private static int width;
    private static int height;

    private static int backupDepthTex;
    private static int backupDepthFbo;
    private static int mergedDepthTex;
    private static int mergedDepthFbo;
    private static int afterDepthTex;
    private static int afterDepthFbo;
    private static int sceneTargetFbo;
    private static int scratchW;
    private static int scratchH;

    private static int program;
    private static int restoreProgram;
    private static int vertexArray;
    private static int transformUniform;
    private static int drawBuffers;

    private static boolean captured;
    private static boolean shaderFailed;
    private static boolean restoreShaderFailed;

    private static boolean occlusionActive;
    private static int activeSceneDepthTex;
    private static int activeSceneAttachment;
    private static int activeDepthW;
    private static int activeDepthH;

    private static boolean irisChecked;
    private static Object irisInstance;
    private static Method irisShaderInUseMethod;

    private VoxyCrowdDepth() {}

    static int resolveSizedDepthFormat(int reportedFormat, int depthBits, int stencilBits) {
        return switch (reportedFormat) {
            case GL45C.GL_DEPTH_COMPONENT16,
                 GL45C.GL_DEPTH_COMPONENT24,
                 GL45C.GL_DEPTH_COMPONENT32,
                 GL45C.GL_DEPTH_COMPONENT32F,
                 GL45C.GL_DEPTH24_STENCIL8,
                 GL45C.GL_DEPTH32F_STENCIL8 -> reportedFormat;
            default -> {
                if (stencilBits > 0 || reportedFormat == GL45C.GL_DEPTH_STENCIL) {
                    yield depthBits >= 32 ? GL45C.GL_DEPTH32F_STENCIL8 : GL45C.GL_DEPTH24_STENCIL8;
                }
                yield depthBits >= 32 ? GL45C.GL_DEPTH_COMPONENT32F : GL45C.GL_DEPTH_COMPONENT24;
            }
        };
    }

    public static void beginFrame() {
        captured = false;
        occlusionActive = false;
        activeSceneDepthTex = 0;
        activeSceneAttachment = 0;
        if (!WorldSystem.enabled || Minecraft.getInstance().level == null) {
            releaseTextures();
        }
    }

    private static void releaseTextures() {
        if (captureFbo != 0) {
            GL45C.glDeleteFramebuffers(captureFbo);
            captureFbo = 0;
        }
        if (srcDepthFbo != 0) {
            GL45C.glDeleteFramebuffers(srcDepthFbo);
            srcDepthFbo = 0;
        }
        if (texture != 0) {
            GL45C.glDeleteTextures(texture);
            texture = 0;
            width = 0;
            height = 0;
        }
        releaseScratchTextures();
    }

    private static void releaseScratchTextures() {
        if (backupDepthFbo != 0) {
            GL45C.glDeleteFramebuffers(backupDepthFbo);
            backupDepthFbo = 0;
        }
        if (mergedDepthFbo != 0) {
            GL45C.glDeleteFramebuffers(mergedDepthFbo);
            mergedDepthFbo = 0;
        }
        if (afterDepthFbo != 0) {
            GL45C.glDeleteFramebuffers(afterDepthFbo);
            afterDepthFbo = 0;
        }
        if (sceneTargetFbo != 0) {
            GL45C.glDeleteFramebuffers(sceneTargetFbo);
            sceneTargetFbo = 0;
        }
        if (backupDepthTex != 0) {
            GL45C.glDeleteTextures(backupDepthTex);
            backupDepthTex = 0;
        }
        if (mergedDepthTex != 0) {
            GL45C.glDeleteTextures(mergedDepthTex);
            mergedDepthTex = 0;
        }
        if (afterDepthTex != 0) {
            GL45C.glDeleteTextures(afterDepthTex);
            afterDepthTex = 0;
        }
        scratchW = 0;
        scratchH = 0;
    }

    private static boolean isIrisShaderPackInUse() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisInstance = api.getMethod("getInstance").invoke(null);
                irisShaderInUseMethod = api.getMethod("isShaderPackInUse");
            } catch (Throwable ignored) {
                irisInstance = null;
                irisShaderInUseMethod = null;
            }
        }
        if (irisInstance != null && irisShaderInUseMethod != null) {
            try {
                return Boolean.TRUE.equals(irisShaderInUseMethod.invoke(irisInstance));
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    public static void capture(Object viewport, int depthTexture) {
        if (!WorldSystem.enabled
                || WorldSystem.isCompatDisabled("voxy")
                || CrowdData.EMITTERS.isEmpty()
                || viewport == null
                || depthTexture <= 0
                || shaderFailed) {
            return;
        }
        Matrices m = MATRICES.get(viewport.getClass());
        if (m == null) return;
        try {
            Matrix4fc lod = (Matrix4fc) m.lod.get(viewport);
            Matrix4fc proj = (Matrix4fc) m.projection.get(viewport);
            Matrix4fc view = (Matrix4fc) m.view.get(viewport);
            if (lod == null || proj == null || view == null) return;
            lod.invert(inverseLod);
            toSceneClip.set(proj).mul(view).mul(inverseLod);
            if (!toSceneClip.isFinite()) return;
        } catch (IllegalAccessException | ClassCastException ignored) {
            return;
        }
        int tw = GL45C.glGetTextureLevelParameteri(depthTexture, 0, GL45C.GL_TEXTURE_WIDTH);
        int th = GL45C.glGetTextureLevelParameteri(depthTexture, 0, GL45C.GL_TEXTURE_HEIGHT);
        int tfmt = GL45C.glGetTextureLevelParameteri(depthTexture, 0, GL45C.GL_TEXTURE_INTERNAL_FORMAT);
        int dbits = GL45C.glGetTextureLevelParameteri(depthTexture, 0, GL45C.GL_TEXTURE_DEPTH_SIZE);
        int sbits = GL45C.glGetTextureLevelParameteri(depthTexture, 0, GL45C.GL_TEXTURE_STENCIL_SIZE);
        int samples = GL45C.glGetTextureLevelParameteri(depthTexture, 0, GL45C.GL_TEXTURE_SAMPLES);
        if (tw <= 0 || th <= 0 || dbits <= 0 || samples != 0) {
            return;
        }
        if (!ensureCaptureTarget(tw, th)) {
            return;
        }
        if (srcDepthFbo == 0) {
            srcDepthFbo = createDepthOnlyFbo();
        }
        int srcAttach = attachExternalDepth(srcDepthFbo, depthTexture, sbits, tfmt);
        if (srcAttach == 0) {
            return;
        }
        try {
            blitDepth(srcDepthFbo, captureFbo, tw, th);
            captured = true;
        } finally {
            GL45C.glNamedFramebufferTexture(srcDepthFbo, srcAttach, 0, 0);
        }
    }

    /** Legacy entry point kept for binary compatibility; prefers safe backup+restore flow via beginCrowdOcclusion/endCrowdOcclusion. */
    static void merge() {
        beginCrowdOcclusion();
    }

    /**
     * Merges captured Voxy LOD depth into the active framebuffer depth attachment for crowd occlusion testing,
     * saving a backup copy so {@link #endCrowdOcclusion()} can restore every non-crowd pixel afterwards.
     */
    static boolean beginCrowdOcclusion() {
        occlusionActive = false;
        activeSceneDepthTex = 0;
        activeSceneAttachment = 0;
        if (!captured || texture == 0) return false;
        captured = false;

        int fbo = GL45C.glGetInteger(GL45C.GL_DRAW_FRAMEBUFFER_BINDING);
        if (fbo == 0) return false;
        int objType = GL45C.glGetFramebufferAttachmentParameteri(
                GL45C.GL_DRAW_FRAMEBUFFER, GL45C.GL_DEPTH_ATTACHMENT, GL45C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
        if (objType == GL45C.GL_NONE) return false;

        boolean shaderPackActive = isIrisShaderPackInUse();
        if (!loadMergeProgram()) return false;

        int sceneDepthTex = 0;
        int sceneAttach = 0;
        int dw = 0;
        int dh = 0;
        boolean canBackupRestore = false;

        if (objType == GL45C.GL_TEXTURE && loadRestoreProgram()) {
            sceneDepthTex = GL45C.glGetFramebufferAttachmentParameteri(
                    GL45C.GL_DRAW_FRAMEBUFFER, GL45C.GL_DEPTH_ATTACHMENT, GL45C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
            if (sceneDepthTex > 0) {
                dw = GL45C.glGetTextureLevelParameteri(sceneDepthTex, 0, GL45C.GL_TEXTURE_WIDTH);
                dh = GL45C.glGetTextureLevelParameteri(sceneDepthTex, 0, GL45C.GL_TEXTURE_HEIGHT);
                int dfmt = GL45C.glGetTextureLevelParameteri(sceneDepthTex, 0, GL45C.GL_TEXTURE_INTERNAL_FORMAT);
                int dbits = GL45C.glGetTextureLevelParameteri(sceneDepthTex, 0, GL45C.GL_TEXTURE_DEPTH_SIZE);
                int sbits = GL45C.glGetTextureLevelParameteri(sceneDepthTex, 0, GL45C.GL_TEXTURE_STENCIL_SIZE);
                int samples = GL45C.glGetTextureLevelParameteri(sceneDepthTex, 0, GL45C.GL_TEXTURE_SAMPLES);
                if (dw > 0 && dh > 0 && dbits > 0 && samples == 0 && ensureScratchTargets(dw, dh)) {
                    if (sceneTargetFbo == 0) {
                        sceneTargetFbo = createDepthOnlyFbo();
                    }
                    sceneAttach = attachExternalDepth(sceneTargetFbo, sceneDepthTex, sbits, dfmt);
                    canBackupRestore = (sceneAttach != 0);
                }
            }
        }

        // Under Iris/Oculus shaderpacks, NEVER touch depthtex0 unless backup+restore FBOs are 100% complete.
        if (!canBackupRestore) {
            if (shaderPackActive) {
                return false;
            }
            runMergePassOnBoundFbo(0, 0);
            return false;
        }

        try {
            blitDepth(sceneTargetFbo, backupDepthFbo, dw, dh);
            runMergePassOnFbo(sceneTargetFbo, dw, dh);
            blitDepth(sceneTargetFbo, mergedDepthFbo, dw, dh);
            activeSceneDepthTex = sceneDepthTex;
            activeSceneAttachment = sceneAttach;
            activeDepthW = dw;
            activeDepthH = dh;
            occlusionActive = true;
            return true;
        } finally {
            GL45C.glNamedFramebufferTexture(sceneTargetFbo, sceneAttach, 0, 0);
        }
    }

    /**
     * Restores every pixel of the scene depth attachment where Voxy depth was temporarily merged
     * and no Bustling crowd drew closer than it, keeping Iris GBuffer / depthtex0 100% clean.
     */
    static void endCrowdOcclusion() {
        if (!occlusionActive) return;
        occlusionActive = false;
        int sceneDepthTex = activeSceneDepthTex;
        int sceneAttach = activeSceneAttachment;
        int dw = activeDepthW;
        int dh = activeDepthH;
        activeSceneDepthTex = 0;
        activeSceneAttachment = 0;
        if (sceneDepthTex <= 0 || sceneAttach == 0 || dw <= 0 || dh <= 0
                || restoreProgram == 0 || sceneTargetFbo == 0
                || backupDepthTex == 0 || mergedDepthTex == 0 || afterDepthTex == 0
                || afterDepthFbo == 0) {
            return;
        }
        GL45C.glNamedFramebufferTexture(sceneTargetFbo, sceneAttach, sceneDepthTex, 0);
        try {
            if (GL45C.glCheckNamedFramebufferStatus(sceneTargetFbo, GL45C.GL_FRAMEBUFFER) != GL45C.GL_FRAMEBUFFER_COMPLETE) {
                return;
            }
            blitDepth(sceneTargetFbo, afterDepthFbo, dw, dh);
            runRestorePassOnFbo(sceneTargetFbo, dw, dh);
        } finally {
            GL45C.glNamedFramebufferTexture(sceneTargetFbo, sceneAttach, 0, 0);
        }
    }

    private static boolean ensureCaptureTarget(int tw, int th) {
        if (texture != 0 && captureFbo != 0 && width == tw && height == th) {
            return true;
        }
        if (captureFbo != 0) {
            GL45C.glDeleteFramebuffers(captureFbo);
            captureFbo = 0;
        }
        if (texture != 0) {
            GL45C.glDeleteTextures(texture);
            texture = 0;
        }
        width = 0;
        height = 0;
        int tex = createDepthCopyTexture(tw, th);
        if (tex == 0) {
            return false;
        }
        int fbo = createDepthTargetFbo(tex);
        if (fbo == 0) {
            GL45C.glDeleteTextures(tex);
            return false;
        }
        texture = tex;
        captureFbo = fbo;
        width = tw;
        height = th;
        return true;
    }

    private static boolean ensureScratchTargets(int dw, int dh) {
        if (backupDepthTex != 0 && mergedDepthTex != 0 && afterDepthTex != 0
                && backupDepthFbo != 0 && mergedDepthFbo != 0 && afterDepthFbo != 0
                && scratchW == dw && scratchH == dh) {
            return true;
        }
        releaseScratchTextures();
        int bTex = createDepthCopyTexture(dw, dh);
        int mTex = bTex != 0 ? createDepthCopyTexture(dw, dh) : 0;
        int aTex = mTex != 0 ? createDepthCopyTexture(dw, dh) : 0;
        int bFbo = aTex != 0 ? createDepthTargetFbo(bTex) : 0;
        int mFbo = bFbo != 0 ? createDepthTargetFbo(mTex) : 0;
        int aFbo = mFbo != 0 ? createDepthTargetFbo(aTex) : 0;
        if (aFbo == 0) {
            if (bFbo != 0) GL45C.glDeleteFramebuffers(bFbo);
            if (mFbo != 0) GL45C.glDeleteFramebuffers(mFbo);
            if (bTex != 0) GL45C.glDeleteTextures(bTex);
            if (mTex != 0) GL45C.glDeleteTextures(mTex);
            if (aTex != 0) GL45C.glDeleteTextures(aTex);
            return false;
        }
        backupDepthTex = bTex;
        mergedDepthTex = mTex;
        afterDepthTex = aTex;
        backupDepthFbo = bFbo;
        mergedDepthFbo = mFbo;
        afterDepthFbo = aFbo;
        scratchW = dw;
        scratchH = dh;
        return true;
    }

    private static int createDepthCopyTexture(int tw, int th) {
        int tex = GL45C.glCreateTextures(GL45C.GL_TEXTURE_2D);
        GL45C.glTextureStorage2D(tex, 1, GL45C.GL_DEPTH_COMPONENT32F, tw, th);
        if (GL45C.glGetTextureLevelParameteri(tex, 0, GL45C.GL_TEXTURE_WIDTH) != tw
                || GL45C.glGetTextureLevelParameteri(tex, 0, GL45C.GL_TEXTURE_HEIGHT) != th) {
            GL45C.glDeleteTextures(tex);
            return 0;
        }
        GL45C.glTextureParameteri(tex, GL45C.GL_TEXTURE_MIN_FILTER, GL45C.GL_NEAREST);
        GL45C.glTextureParameteri(tex, GL45C.GL_TEXTURE_MAG_FILTER, GL45C.GL_NEAREST);
        GL45C.glTextureParameteri(tex, GL45C.GL_TEXTURE_WRAP_S, GL45C.GL_CLAMP_TO_EDGE);
        GL45C.glTextureParameteri(tex, GL45C.GL_TEXTURE_WRAP_T, GL45C.GL_CLAMP_TO_EDGE);
        GL45C.glTextureParameteri(tex, GL45C.GL_TEXTURE_COMPARE_MODE, GL45C.GL_NONE);
        return tex;
    }

    private static int createDepthOnlyFbo() {
        int fbo = GL45C.glCreateFramebuffers();
        GL45C.glNamedFramebufferDrawBuffer(fbo, GL45C.GL_NONE);
        GL45C.glNamedFramebufferReadBuffer(fbo, GL45C.GL_NONE);
        return fbo;
    }

    private static int createDepthTargetFbo(int depthTex) {
        int fbo = createDepthOnlyFbo();
        GL45C.glNamedFramebufferTexture(fbo, GL45C.GL_DEPTH_ATTACHMENT, depthTex, 0);
        if (GL45C.glCheckNamedFramebufferStatus(fbo, GL45C.GL_FRAMEBUFFER) != GL45C.GL_FRAMEBUFFER_COMPLETE) {
            GL45C.glDeleteFramebuffers(fbo);
            return 0;
        }
        return fbo;
    }

    private static int attachExternalDepth(int fbo, int depthTex, int stencilBits, int reportedFormat) {
        boolean hasStencil = stencilBits > 0
                || reportedFormat == GL45C.GL_DEPTH24_STENCIL8
                || reportedFormat == GL45C.GL_DEPTH32F_STENCIL8
                || reportedFormat == GL45C.GL_DEPTH_STENCIL;
        int primary = hasStencil ? GL45C.GL_DEPTH_STENCIL_ATTACHMENT : GL45C.GL_DEPTH_ATTACHMENT;
        GL45C.glNamedFramebufferTexture(fbo, primary, depthTex, 0);
        if (GL45C.glCheckNamedFramebufferStatus(fbo, GL45C.GL_FRAMEBUFFER) == GL45C.GL_FRAMEBUFFER_COMPLETE) {
            return primary;
        }
        GL45C.glNamedFramebufferTexture(fbo, primary, 0, 0);
        if (primary != GL45C.GL_DEPTH_ATTACHMENT) {
            GL45C.glNamedFramebufferTexture(fbo, GL45C.GL_DEPTH_ATTACHMENT, depthTex, 0);
            if (GL45C.glCheckNamedFramebufferStatus(fbo, GL45C.GL_FRAMEBUFFER) == GL45C.GL_FRAMEBUFFER_COMPLETE) {
                return GL45C.GL_DEPTH_ATTACHMENT;
            }
            GL45C.glNamedFramebufferTexture(fbo, GL45C.GL_DEPTH_ATTACHMENT, 0, 0);
        }
        return 0;
    }

    private static void blitDepth(int srcFbo, int dstFbo, int w, int h) {
        boolean prevScissor = GL45C.glIsEnabled(GL45C.GL_SCISSOR_TEST);
        if (prevScissor) {
            GL45C.glDisable(GL45C.GL_SCISSOR_TEST);
        }
        try {
            GL45C.glBlitNamedFramebuffer(
                    srcFbo, dstFbo,
                    0, 0, w, h,
                    0, 0, w, h,
                    GL45C.GL_DEPTH_BUFFER_BIT,
                    GL45C.GL_NEAREST);
        } finally {
            if (prevScissor) {
                GL45C.glEnable(GL45C.GL_SCISSOR_TEST);
            }
        }
    }

    private static void runMergePassOnFbo(int targetFbo, int targetW, int targetH) {
        int prevDrawFbo = GL45C.glGetInteger(GL45C.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevProg = GL45C.glGetInteger(GL45C.GL_CURRENT_PROGRAM);
        int prevVao = GL45C.glGetInteger(GL45C.GL_VERTEX_ARRAY_BINDING);
        int prevActiveTex = GL45C.glGetInteger(GL45C.GL_ACTIVE_TEXTURE);
        int prevSampler0 = GL45C.glGetIntegeri(GL45C.GL_SAMPLER_BINDING, 0);
        int prevDepthFunc = GL45C.glGetInteger(GL45C.GL_DEPTH_FUNC);
        boolean prevDepthTest = GL45C.glIsEnabled(GL45C.GL_DEPTH_TEST);
        boolean prevStencilTest = GL45C.glIsEnabled(GL45C.GL_STENCIL_TEST);
        boolean prevCull = GL45C.glIsEnabled(GL45C.GL_CULL_FACE);
        boolean prevScissor = GL45C.glIsEnabled(GL45C.GL_SCISSOR_TEST);
        boolean prevDepthMask = GL45C.glGetBoolean(GL45C.GL_DEPTH_WRITEMASK);
        int prevStencilMaskF = GL45C.glGetInteger(GL45C.GL_STENCIL_WRITEMASK);
        int prevStencilMaskB = GL45C.glGetInteger(GL45C.GL_STENCIL_BACK_WRITEMASK);
        GL45C.glActiveTexture(GL45C.GL_TEXTURE0);
        int prevTex0 = GL45C.glGetInteger(GL45C.GL_TEXTURE_BINDING_2D);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer prevVp = stack.mallocInt(4);
            GL45C.glGetIntegerv(GL45C.GL_VIEWPORT, prevVp);
            try {
                GL45C.glBindFramebuffer(GL45C.GL_DRAW_FRAMEBUFFER, targetFbo);
                GL45C.glViewport(0, 0, targetW, targetH);
                GL45C.glDisable(GL45C.GL_SCISSOR_TEST);
                GL45C.glEnable(GL45C.GL_DEPTH_TEST);
                GL45C.glDisable(GL45C.GL_STENCIL_TEST);
                GL45C.glStencilMask(0);
                GL45C.glDisable(GL45C.GL_CULL_FACE);
                GL45C.glDepthFunc(GL45C.GL_LEQUAL);
                GL45C.glDepthMask(true);
                GL45C.glUseProgram(program);
                GL45C.glUniformMatrix4fv(transformUniform, false, toSceneClip.get(stack.mallocFloat(16)));
                GL45C.glBindSampler(0, 0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, texture);
                GL45C.glBindVertexArray(vertexArray);
                GL45C.glDrawArrays(GL45C.GL_TRIANGLES, 0, 3);
            } finally {
                GL45C.glBindVertexArray(prevVao);
                GL45C.glUseProgram(prevProg);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, prevTex0);
                GL45C.glBindSampler(0, prevSampler0);
                GL45C.glActiveTexture(prevActiveTex);
                GL45C.glBindFramebuffer(GL45C.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
                GL45C.glViewport(prevVp.get(0), prevVp.get(1), prevVp.get(2), prevVp.get(3));
                GL45C.glDepthFunc(prevDepthFunc);
                GL45C.glDepthMask(prevDepthMask);
                GL45C.glStencilMaskSeparate(GL45C.GL_FRONT, prevStencilMaskF);
                GL45C.glStencilMaskSeparate(GL45C.GL_BACK, prevStencilMaskB);
                if (!prevDepthTest) GL45C.glDisable(GL45C.GL_DEPTH_TEST);
                if (prevStencilTest) GL45C.glEnable(GL45C.GL_STENCIL_TEST);
                if (prevCull) GL45C.glEnable(GL45C.GL_CULL_FACE);
                if (prevScissor) GL45C.glEnable(GL45C.GL_SCISSOR_TEST);
            }
        }
    }

    private static void runMergePassOnBoundFbo(int targetW, int targetH) {
        int prevProg = GL45C.glGetInteger(GL45C.GL_CURRENT_PROGRAM);
        int prevVao = GL45C.glGetInteger(GL45C.GL_VERTEX_ARRAY_BINDING);
        int prevActiveTex = GL45C.glGetInteger(GL45C.GL_ACTIVE_TEXTURE);
        int prevSampler0 = GL45C.glGetIntegeri(GL45C.GL_SAMPLER_BINDING, 0);
        int prevDepthFunc = GL45C.glGetInteger(GL45C.GL_DEPTH_FUNC);
        boolean prevDepthTest = GL45C.glIsEnabled(GL45C.GL_DEPTH_TEST);
        boolean prevStencilTest = GL45C.glIsEnabled(GL45C.GL_STENCIL_TEST);
        boolean prevCull = GL45C.glIsEnabled(GL45C.GL_CULL_FACE);
        boolean prevScissor = GL45C.glIsEnabled(GL45C.GL_SCISSOR_TEST);
        boolean prevDepthMask = GL45C.glGetBoolean(GL45C.GL_DEPTH_WRITEMASK);
        int prevStencilMaskF = GL45C.glGetInteger(GL45C.GL_STENCIL_WRITEMASK);
        int prevStencilMaskB = GL45C.glGetInteger(GL45C.GL_STENCIL_BACK_WRITEMASK);
        GL45C.glActiveTexture(GL45C.GL_TEXTURE0);
        int prevTex0 = GL45C.glGetInteger(GL45C.GL_TEXTURE_BINDING_2D);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer prevVp = stack.mallocInt(4);
            GL45C.glGetIntegerv(GL45C.GL_VIEWPORT, prevVp);
            IntBuffer maskedIndices = stack.mallocInt(drawBuffers);
            ByteBuffer savedMasks = stack.malloc(4 * drawBuffers);
            int maskedCount = saveAndDisableColorMasks(maskedIndices, savedMasks);
            try {
                if (targetW > 0 && targetH > 0) {
                    GL45C.glViewport(0, 0, targetW, targetH);
                }
                GL45C.glDisable(GL45C.GL_SCISSOR_TEST);
                GL45C.glEnable(GL45C.GL_DEPTH_TEST);
                GL45C.glDisable(GL45C.GL_STENCIL_TEST);
                GL45C.glStencilMask(0);
                GL45C.glDisable(GL45C.GL_CULL_FACE);
                GL45C.glDepthFunc(GL45C.GL_LEQUAL);
                GL45C.glDepthMask(true);
                GL45C.glUseProgram(program);
                GL45C.glUniformMatrix4fv(transformUniform, false, toSceneClip.get(stack.mallocFloat(16)));
                GL45C.glBindSampler(0, 0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, texture);
                GL45C.glBindVertexArray(vertexArray);
                GL45C.glDrawArrays(GL45C.GL_TRIANGLES, 0, 3);
            } finally {
                GL45C.glBindVertexArray(prevVao);
                GL45C.glUseProgram(prevProg);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, prevTex0);
                GL45C.glBindSampler(0, prevSampler0);
                GL45C.glActiveTexture(prevActiveTex);
                if (targetW > 0 && targetH > 0) {
                    GL45C.glViewport(prevVp.get(0), prevVp.get(1), prevVp.get(2), prevVp.get(3));
                }
                GL45C.glDepthFunc(prevDepthFunc);
                GL45C.glDepthMask(prevDepthMask);
                GL45C.glStencilMaskSeparate(GL45C.GL_FRONT, prevStencilMaskF);
                GL45C.glStencilMaskSeparate(GL45C.GL_BACK, prevStencilMaskB);
                if (!prevDepthTest) GL45C.glDisable(GL45C.GL_DEPTH_TEST);
                if (prevStencilTest) GL45C.glEnable(GL45C.GL_STENCIL_TEST);
                if (prevCull) GL45C.glEnable(GL45C.GL_CULL_FACE);
                if (prevScissor) GL45C.glEnable(GL45C.GL_SCISSOR_TEST);
                restoreColorMasks(maskedIndices, savedMasks, maskedCount);
            }
        }
    }

    private static void runRestorePassOnFbo(int targetFbo, int targetW, int targetH) {
        int prevDrawFbo = GL45C.glGetInteger(GL45C.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevProg = GL45C.glGetInteger(GL45C.GL_CURRENT_PROGRAM);
        int prevVao = GL45C.glGetInteger(GL45C.GL_VERTEX_ARRAY_BINDING);
        int prevActiveTex = GL45C.glGetInteger(GL45C.GL_ACTIVE_TEXTURE);
        int prevSampler0 = GL45C.glGetIntegeri(GL45C.GL_SAMPLER_BINDING, 0);
        int prevSampler1 = GL45C.glGetIntegeri(GL45C.GL_SAMPLER_BINDING, 1);
        int prevSampler2 = GL45C.glGetIntegeri(GL45C.GL_SAMPLER_BINDING, 2);
        int prevDepthFunc = GL45C.glGetInteger(GL45C.GL_DEPTH_FUNC);
        boolean prevDepthTest = GL45C.glIsEnabled(GL45C.GL_DEPTH_TEST);
        boolean prevStencilTest = GL45C.glIsEnabled(GL45C.GL_STENCIL_TEST);
        boolean prevCull = GL45C.glIsEnabled(GL45C.GL_CULL_FACE);
        boolean prevScissor = GL45C.glIsEnabled(GL45C.GL_SCISSOR_TEST);
        boolean prevDepthMask = GL45C.glGetBoolean(GL45C.GL_DEPTH_WRITEMASK);
        int prevStencilMaskF = GL45C.glGetInteger(GL45C.GL_STENCIL_WRITEMASK);
        int prevStencilMaskB = GL45C.glGetInteger(GL45C.GL_STENCIL_BACK_WRITEMASK);

        GL45C.glActiveTexture(GL45C.GL_TEXTURE0);
        int prevTex0 = GL45C.glGetInteger(GL45C.GL_TEXTURE_BINDING_2D);
        GL45C.glActiveTexture(GL45C.GL_TEXTURE1);
        int prevTex1 = GL45C.glGetInteger(GL45C.GL_TEXTURE_BINDING_2D);
        GL45C.glActiveTexture(GL45C.GL_TEXTURE2);
        int prevTex2 = GL45C.glGetInteger(GL45C.GL_TEXTURE_BINDING_2D);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer prevVp = stack.mallocInt(4);
            GL45C.glGetIntegerv(GL45C.GL_VIEWPORT, prevVp);
            try {
                GL45C.glBindFramebuffer(GL45C.GL_DRAW_FRAMEBUFFER, targetFbo);
                GL45C.glViewport(0, 0, targetW, targetH);
                GL45C.glDisable(GL45C.GL_SCISSOR_TEST);
                GL45C.glEnable(GL45C.GL_DEPTH_TEST);
                GL45C.glDisable(GL45C.GL_STENCIL_TEST);
                GL45C.glStencilMask(0);
                GL45C.glDisable(GL45C.GL_CULL_FACE);
                GL45C.glDepthFunc(GL45C.GL_ALWAYS);
                GL45C.glDepthMask(true);
                GL45C.glUseProgram(restoreProgram);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE0);
                GL45C.glBindSampler(0, 0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, backupDepthTex);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE1);
                GL45C.glBindSampler(1, 0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, mergedDepthTex);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE2);
                GL45C.glBindSampler(2, 0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, afterDepthTex);
                GL45C.glBindVertexArray(vertexArray);
                GL45C.glDrawArrays(GL45C.GL_TRIANGLES, 0, 3);
            } finally {
                GL45C.glBindVertexArray(prevVao);
                GL45C.glUseProgram(prevProg);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE0);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, prevTex0);
                GL45C.glBindSampler(0, prevSampler0);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE1);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, prevTex1);
                GL45C.glBindSampler(1, prevSampler1);
                GL45C.glActiveTexture(GL45C.GL_TEXTURE2);
                GL45C.glBindTexture(GL45C.GL_TEXTURE_2D, prevTex2);
                GL45C.glBindSampler(2, prevSampler2);
                GL45C.glActiveTexture(prevActiveTex);
                GL45C.glBindFramebuffer(GL45C.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
                GL45C.glViewport(prevVp.get(0), prevVp.get(1), prevVp.get(2), prevVp.get(3));
                GL45C.glDepthFunc(prevDepthFunc);
                GL45C.glDepthMask(prevDepthMask);
                GL45C.glStencilMaskSeparate(GL45C.GL_FRONT, prevStencilMaskF);
                GL45C.glStencilMaskSeparate(GL45C.GL_BACK, prevStencilMaskB);
                if (!prevDepthTest) GL45C.glDisable(GL45C.GL_DEPTH_TEST);
                if (prevStencilTest) GL45C.glEnable(GL45C.GL_STENCIL_TEST);
                if (prevCull) GL45C.glEnable(GL45C.GL_CULL_FACE);
                if (prevScissor) GL45C.glEnable(GL45C.GL_SCISSOR_TEST);
            }
        }
    }

    private static int saveAndDisableColorMasks(IntBuffer maskedIndices, ByteBuffer savedMasks) {
        int count = 0;
        for (int i = 0; i < drawBuffers; i++) {
            if (GL45C.glGetInteger(GL45C.GL_DRAW_BUFFER0 + i) == GL45C.GL_NONE) continue;
            maskedIndices.put(count, i);
            GL45C.glGetBooleani_v(GL45C.GL_COLOR_WRITEMASK, i, savedMasks.position(count * 4));
            GL45C.glColorMaski(i, false, false, false, false);
            count++;
        }
        savedMasks.position(0);
        return count;
    }

    private static void restoreColorMasks(IntBuffer maskedIndices, ByteBuffer savedMasks, int count) {
        for (int i = 0; i < count; i++) {
            int off = i * 4;
            GL45C.glColorMaski(
                    maskedIndices.get(i),
                    savedMasks.get(off) != 0,
                    savedMasks.get(off + 1) != 0,
                    savedMasks.get(off + 2) != 0,
                    savedMasks.get(off + 3) != 0);
        }
    }

    private static boolean loadMergeProgram() {
        if (program != 0) return true;
        if (shaderFailed) return false;
        int vert = 0;
        int frag = 0;
        int prog = 0;
        try {
            vert = compile(GL45C.GL_VERTEX_SHADER, FULLSCREEN_VERT);
            frag = compile(GL45C.GL_FRAGMENT_SHADER, MERGE_FRAG);
            prog = GL45C.glCreateProgram();
            GL45C.glAttachShader(prog, vert);
            GL45C.glAttachShader(prog, frag);
            GL45C.glLinkProgram(prog);
            if (GL45C.glGetProgrami(prog, GL45C.GL_LINK_STATUS) == 0) {
                throw new IllegalStateException(GL45C.glGetProgramInfoLog(prog));
            }
            int prev = GL45C.glGetInteger(GL45C.GL_CURRENT_PROGRAM);
            GL45C.glUseProgram(prog);
            GL45C.glUniform1i(GL45C.glGetUniformLocation(prog, "opaqueDepth"), 0);
            transformUniform = GL45C.glGetUniformLocation(prog, "toSceneClip");
            GL45C.glUseProgram(prev);
            if (vertexArray == 0) vertexArray = GL45C.glGenVertexArrays();
            drawBuffers = Math.max(1, GL45C.glGetInteger(GL45C.GL_MAX_DRAW_BUFFERS));
            program = prog;
            return true;
        } catch (IllegalStateException ex) {
            if (prog != 0) GL45C.glDeleteProgram(prog);
            shaderFailed = true;
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Voxy depth shader could not be initialized", ex);
            return false;
        } finally {
            if (vert != 0) GL45C.glDeleteShader(vert);
            if (frag != 0) GL45C.glDeleteShader(frag);
        }
    }

    private static boolean loadRestoreProgram() {
        if (restoreProgram != 0) return true;
        if (restoreShaderFailed) return false;
        int vert = 0;
        int frag = 0;
        int prog = 0;
        try {
            vert = compile(GL45C.GL_VERTEX_SHADER, FULLSCREEN_VERT);
            frag = compile(GL45C.GL_FRAGMENT_SHADER, RESTORE_FRAG);
            prog = GL45C.glCreateProgram();
            GL45C.glAttachShader(prog, vert);
            GL45C.glAttachShader(prog, frag);
            GL45C.glLinkProgram(prog);
            if (GL45C.glGetProgrami(prog, GL45C.GL_LINK_STATUS) == 0) {
                throw new IllegalStateException(GL45C.glGetProgramInfoLog(prog));
            }
            int prev = GL45C.glGetInteger(GL45C.GL_CURRENT_PROGRAM);
            GL45C.glUseProgram(prog);
            GL45C.glUniform1i(GL45C.glGetUniformLocation(prog, "backupDepth"), 0);
            GL45C.glUniform1i(GL45C.glGetUniformLocation(prog, "mergedDepth"), 1);
            GL45C.glUniform1i(GL45C.glGetUniformLocation(prog, "afterDepth"), 2);
            GL45C.glUseProgram(prev);
            if (vertexArray == 0) vertexArray = GL45C.glGenVertexArrays();
            if (drawBuffers == 0) drawBuffers = Math.max(1, GL45C.glGetInteger(GL45C.GL_MAX_DRAW_BUFFERS));
            restoreProgram = prog;
            return true;
        } catch (IllegalStateException ex) {
            if (prog != 0) GL45C.glDeleteProgram(prog);
            restoreShaderFailed = true;
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Voxy depth restore shader could not be initialized", ex);
            return false;
        } finally {
            if (vert != 0) GL45C.glDeleteShader(vert);
            if (frag != 0) GL45C.glDeleteShader(frag);
        }
    }

    private static int compile(int type, String src) {
        int shader = GL45C.glCreateShader(type);
        GL45C.glShaderSource(shader, src);
        GL45C.glCompileShader(shader);
        if (GL45C.glGetShaderi(shader, GL45C.GL_COMPILE_STATUS) == 0) {
            String log = GL45C.glGetShaderInfoLog(shader);
            GL45C.glDeleteShader(shader);
            throw new IllegalStateException(log);
        }
        return shader;
    }
}
