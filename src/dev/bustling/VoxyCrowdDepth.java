package dev.bustling;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.*;
import static org.lwjgl.opengl.GL14C.GL_TEXTURE_DEPTH_SIZE;
import static org.lwjgl.opengl.GL20C.*;
import static org.lwjgl.opengl.GL30C.*;
import static org.lwjgl.opengl.GL33C.*;
import static org.lwjgl.opengl.GL43C.*;
import static org.lwjgl.opengl.GL45C.*;

import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

/** Transfers Voxy's opaque LOD depth into the scene depth used by the crowd pass. */
public final class VoxyCrowdDepth {
    private record Matrices(Field lod, Field projection, Field view) {}

    private static final ClassValue<Matrices> MATRICES = new ClassValue<>() {
        @Override protected Matrices computeValue(Class<?> type) {
            try {
                return new Matrices(type.getField("MVP"), type.getField("vanillaProjection"), type.getField("modelView"));
            } catch (NoSuchFieldException unavailable) {
                return null;
            }
        }
    };
    private static final Matrix4f toSceneClip = new Matrix4f(), inverseLod = new Matrix4f();
    private static int texture, width, height, format;
    private static int program, vertexArray, transformUniform, drawBuffers;
    private static boolean captured, shaderFailed;

    private VoxyCrowdDepth() {}

    public static void beginFrame() {
        captured = false;
        if (texture != 0 && (!WorldSystem.enabled || Minecraft.getInstance().level == null)) {
            glDeleteTextures(texture);
            texture = 0;
        }
    }

    public static void capture(Object viewport, int sourceDepth) {
        if (!WorldSystem.enabled || WorldSystem.isCompatDisabled("voxy") || CrowdData.EMITTERS.isEmpty() || viewport == null || sourceDepth <= 0 || shaderFailed) return;
        var fields = MATRICES.get(viewport.getClass());
        if (fields == null) return;
        try {
            var lod = (Matrix4fc)fields.lod.get(viewport);
            var projection = (Matrix4fc)fields.projection.get(viewport);
            var view = (Matrix4fc)fields.view.get(viewport);
            lod.invert(inverseLod);
            toSceneClip.set(projection).mul(view).mul(inverseLod);
            if (!toSceneClip.isFinite()) return;
        } catch (IllegalAccessException | ClassCastException unavailable) {
            return;
        }
        int sourceWidth = glGetTextureLevelParameteri(sourceDepth, 0, GL_TEXTURE_WIDTH);
        int sourceHeight = glGetTextureLevelParameteri(sourceDepth, 0, GL_TEXTURE_HEIGHT);
        int sourceFormat = glGetTextureLevelParameteri(sourceDepth, 0, GL_TEXTURE_INTERNAL_FORMAT);
        if (sourceWidth <= 0 || sourceHeight <= 0 || glGetTextureLevelParameteri(sourceDepth, 0, GL_TEXTURE_DEPTH_SIZE) == 0) return;
        if (texture == 0 || width != sourceWidth || height != sourceHeight || format != sourceFormat) {
            if (texture != 0) glDeleteTextures(texture);
            texture = glCreateTextures(GL_TEXTURE_2D);
            width = sourceWidth;
            height = sourceHeight;
            format = sourceFormat;
            glTextureStorage2D(texture, 1, format, width, height);
            glTextureParameteri(texture, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTextureParameteri(texture, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        }
        glCopyImageSubData(sourceDepth, GL_TEXTURE_2D, 0, 0, 0, 0,
                texture, GL_TEXTURE_2D, 0, 0, 0, 0, width, height, 1);
        captured = true;
    }

    static void merge() {
        if (!captured) return;
        captured = false;
        if (glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) == 0
                || glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT,
                    GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) == GL_NONE || !loadProgram()) return;

        int previousProgram = glGetInteger(GL_CURRENT_PROGRAM), previousArray = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int previousUnit = glGetInteger(GL_ACTIVE_TEXTURE), previousSampler = glGetIntegeri(GL_SAMPLER_BINDING, 0);
        int previousDepthFunc = glGetInteger(GL_DEPTH_FUNC);
        boolean depth = glIsEnabled(GL_DEPTH_TEST), stencil = glIsEnabled(GL_STENCIL_TEST), cull = glIsEnabled(GL_CULL_FACE);
        boolean writeDepth = glGetBoolean(GL_DEPTH_WRITEMASK);
        glActiveTexture(GL_TEXTURE0);
        int previousTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
        try (var stack = MemoryStack.stackPush()) {
            var buffers = stack.mallocInt(drawBuffers);
            var color = stack.malloc(4 * drawBuffers);
            int activeBuffers = 0;
            for (int i = 0; i < drawBuffers; i++) {
                if (glGetInteger(GL_DRAW_BUFFER0 + i) == GL_NONE) continue;
                buffers.put(activeBuffers, i);
                glGetBooleani_v(GL_COLOR_WRITEMASK, i, color.position(activeBuffers * 4));
                glColorMaski(i, false, false, false, false);
                activeBuffers++;
            }
            try {
                glEnable(GL_DEPTH_TEST);
                glDisable(GL_STENCIL_TEST);
                glDisable(GL_CULL_FACE);
                glDepthFunc(GL_LEQUAL);
                glDepthMask(true);
                glUseProgram(program);
                glUniformMatrix4fv(transformUniform, false, toSceneClip.get(stack.mallocFloat(16)));
                glBindSampler(0, 0);
                glBindTexture(GL_TEXTURE_2D, texture);
                glBindVertexArray(vertexArray);
                glDrawArrays(GL_TRIANGLES, 0, 3);
            } finally {
                glBindVertexArray(previousArray);
                glUseProgram(previousProgram);
                glBindTexture(GL_TEXTURE_2D, previousTexture);
                glBindSampler(0, previousSampler);
                glActiveTexture(previousUnit);
                glDepthFunc(previousDepthFunc);
                glDepthMask(writeDepth);
                if (!depth) glDisable(GL_DEPTH_TEST);
                if (stencil) glEnable(GL_STENCIL_TEST);
                if (cull) glEnable(GL_CULL_FACE);
                for (int i = 0; i < activeBuffers; i++) {
                    int offset = i * 4;
                    glColorMaski(buffers.get(i), color.get(offset) != 0, color.get(offset + 1) != 0,
                            color.get(offset + 2) != 0, color.get(offset + 3) != 0);
                }
            }
        }
    }

    private static boolean loadProgram() {
        if (program != 0) return true;
        if (shaderFailed) return false;
        int vertex = 0, fragment = 0, linked = 0;
        try {
            vertex = compile(GL_VERTEX_SHADER, """
                    #version 330 core
                    out vec2 uv;
                    void main() {
                        uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                        gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
                    }
                    """);
            fragment = compile(GL_FRAGMENT_SHADER, """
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
                    """);
            linked = glCreateProgram();
            glAttachShader(linked, vertex);
            glAttachShader(linked, fragment);
            glLinkProgram(linked);
            if (glGetProgrami(linked, GL_LINK_STATUS) == GL_FALSE) throw new IllegalStateException(glGetProgramInfoLog(linked));
            transformUniform = glGetUniformLocation(linked, "toSceneClip");
            vertexArray = glGenVertexArrays();
            drawBuffers = glGetInteger(GL_MAX_DRAW_BUFFERS);
            program = linked;
            return true;
        } catch (IllegalStateException error) {
            if (linked != 0) glDeleteProgram(linked);
            shaderFailed = true;
            System.getLogger("Bustling").log(System.Logger.Level.WARNING, "Voxy depth shader could not be initialized", error);
            return false;
        } finally {
            if (vertex != 0) glDeleteShader(vertex);
            if (fragment != 0) glDeleteShader(fragment);
        }
    }

    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
            String log = glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            throw new IllegalStateException(log);
        }
        return shader;
    }
}
