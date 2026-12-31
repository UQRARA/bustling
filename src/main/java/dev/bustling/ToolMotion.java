package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;

public final class ToolMotion {
    private static final double REST_SPEED = 48.0;
    private static final double OPEN_SPEED = 168.0;
    private static final double SPEED_RESPONSE = 8.0;
    private static final double TURN = Math.PI * 2.0;
    private static final double SPARK_LIFETIME = 0.27;
    private static long lastFrame;
    private static double elapsed;
    private static double gearAngle;
    private static double gearSpeed = REST_SPEED;
    private static PerformancePreset previousPreset;
    private static double presetStartedAt;

    private ToolMotion() {}

    static void advance() {
        long now = System.nanoTime();
        double delta = lastFrame == 0L ? 0.0 : Compat1201.clamp((now - lastFrame) / 1_000_000_000.0, 0.0, 0.1);
        lastFrame = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        boolean open = mc.screen instanceof WorldScreen
                || (mc.screen instanceof ResetConfirmationScreen confirmation && confirmation.isForWorldSettings());
        var preset = WorldSystem.performancePreset();
        double target = gearTarget(open, preset);
        double keep = Math.exp(-SPEED_RESPONSE * delta);
        gearAngle += target * delta + (gearSpeed - target) * (1.0 - keep) / SPEED_RESPONSE;
        gearSpeed = target + (gearSpeed - target) * keep;
        elapsed += delta;
        if (preset != previousPreset) {
            previousPreset = preset;
            presetStartedAt = elapsed;
        }
    }

    static double seconds() { return elapsed; }

    private static double gearTarget(boolean open, PerformancePreset preset) {
        if (preset == null) return open ? OPEN_SPEED : REST_SPEED;
        return open ? preset.openGearSpeed : preset.closedGearSpeed;
    }

    public enum Movement {
        CRYSTAL_CORE, CRYSTAL_SHELL, CRYSTAL_WHITE, STILL, LEFT_GEAR, CENTER_GEAR, RIGHT_GEAR, OBJECT_LENS, LAMPS,
        SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA, RUNES;

        int sparkIndex() {
            return switch (this) {
                case SPARK -> 0;
                case SPARK_TRAIL -> 1;
                case SPARK_ACCENT -> 2;
                case SPARK_EXTRA -> 3;
                default -> -1;
            };
        }
    }

    public static final class Assembly extends BakedModelDelegate {
        private final List<BakedModel> passes;

        Assembly(BakedModel body, List<BakedModel> passes) {
            super(body);
            this.passes = List.copyOf(passes);
        }

        public List<BakedModel> passes() { return passes; }
    }

    public static final class Part extends BakedModelDelegate {
        private final Movement movement;

        Part(BakedModel source, Movement movement) {
            super(source);
            this.movement = movement;
        }

        public BakedModel source() { return originalModel; }

        public boolean visible() {
            int index = movement.sparkIndex();
            if (index < 0) return true;
            var preset = WorldSystem.performancePreset();
            if (preset == null || index >= preset.ordinal() + 2) return false;
            double age = sparkAge(preset, index);
            return age >= 0.0 && age < SPARK_LIFETIME;
        }

        public void applyMotion(PoseStack pose) {
            if (LampDrive.apply(this, pose)) return;
            switch (movement) {
                case CRYSTAL_CORE, CRYSTAL_SHELL, CRYSTAL_WHITE -> {
                    double height = Math.sin(elapsed * TURN / 2.7) * (0.42 / 16.0);
                    pose.translate(0.5, height, 0.5);
                    pose.mulPose(Axis.YP.rotationDegrees((float) (elapsed * 42.0 % 360.0)));
                    pose.translate(-0.5, 0.0, -0.5);
                }
                case LEFT_GEAR, CENTER_GEAR, RIGHT_GEAR -> {
                    double centerZ = switch (movement) {
                        case LEFT_GEAR -> 4.73;
                        case RIGHT_GEAR -> 11.27;
                        default -> 8.0;
                    };
                    double angle = movement == Movement.CENTER_GEAR ? -gearAngle * 0.5 + 22.5 : gearAngle;
                    pose.translate(14.55 / 16.0, 1.35 / 16.0, centerZ / 16.0);
                    pose.mulPose(Axis.YP.rotationDegrees((float) (angle % 360.0)));
                    pose.translate(-14.55 / 16.0, -1.35 / 16.0, -centerZ / 16.0);
                }
                case SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA -> moveSpark(pose, movement.sparkIndex());
                case STILL, OBJECT_LENS, LAMPS, RUNES -> {}
            }
        }

        public boolean pulses() {
            return switch (movement) {
                case CRYSTAL_CORE, CRYSTAL_SHELL, CRYSTAL_WHITE, OBJECT_LENS, LAMPS,
                     SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA, RUNES -> true;
                default -> false;
            };
        }

        public VertexConsumer litVertices(VertexConsumer vertices) {
            return new WaveLight(vertices, movement);
        }
    }

    private static float wave(double period, double spatialOffset, float minimum) {
        return minimum + (1.0f - minimum) * (float) (0.5 + 0.5 * Math.cos(TURN * (elapsed / period - spatialOffset)));
    }

    private static void moveSpark(PoseStack pose, int index) {
        var preset = WorldSystem.performancePreset();
        double age = sparkAge(preset, index) / SPARK_LIFETIME;
        double cycle = Math.floor((elapsed - presetStartedAt) / preset.blinkInterval);
        double angle = (cycle + index) * 2.399963;
        boolean fromLamp = (index & 1) == 0;
        double x = (fromLamp ? 12.82 - preset.ordinal() * 1.27 : 14.55)
                + Math.cos(angle) * ((fromLamp ? 0.25 : 1.3) + 2.55 * age);
        double y = (fromLamp ? 4.45 : 2.08) + age * (3.8 - 1.55 * age);
        double z = (fromLamp ? 12.99 : 8.0) + Math.sin(angle) * ((fromLamp ? 0.3 : 1.5) + 3.15 * age);
        pose.translate(x / 16.0, y / 16.0, z / 16.0);
        float scale = (float) (1.28 - 0.88 * age);
        pose.scale(scale, scale, scale);
    }

    private static double signalPhase(PerformancePreset preset) {
        return Math.max(0, elapsed - presetStartedAt) % preset.blinkInterval;
    }

    private static double sparkAge(PerformancePreset preset, int index) {
        return signalPhase(preset) - 0.038 * index;
    }

    private static float lampBrightness(float x) {
        var preset = WorldSystem.performancePreset();
        if (preset == null) return wave(1.84, x * 2.3, 0.53f);
        var lamp = x > .7625 ? PerformancePreset.PERFORMANCE
                : x < .68125 ? PerformancePreset.QUALITY : PerformancePreset.BALANCED;
        return preset != lamp ? .53f : signalPhase(preset) < .078 ? .7f : 1f;
    }

    private static final class WaveLight implements VertexConsumer {
        private final VertexConsumer delegate;
        private final Movement movement;
        private float lastX, lastY, lastZ;

        WaveLight(VertexConsumer delegate, Movement movement) {
            this.delegate = delegate;
            this.movement = movement;
        }

        private float red, green, blue;
        private void sample(float x, float y, float z) {
            float intensity = switch (movement) {
                case CRYSTAL_CORE -> wave(1.56, x * 1.5 + y * 2.2 + z * .8, .895f);
                case CRYSTAL_SHELL -> wave(1.56, x * 1.5 + y * 2.2 + z * .8, .89f);
                case CRYSTAL_WHITE -> wave(1.56, x * 1.5 + y * 2.2 + z * .8, .92f);
                case OBJECT_LENS -> wave(2.4, z * .52, .92f);
                case LAMPS -> lampBrightness(x);
                case RUNES -> wave(1.65, x * 1.35 + z * .36, .725f);
                case SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA -> {
                    var preset = WorldSystem.performancePreset();
                    yield preset == null ? 1f : (float)(1 - .65 * Math.max(0, Math.min(1,
                            sparkAge(preset, movement.sparkIndex()) / .27)));
                }
                default -> 1f;
            };
            red = green = blue = intensity;
            if (movement == Movement.RUNES) {
                float flash = PasteEffects.whiteFlash();
                float base = (1f - flash) * intensity;
                red = flash + base * .072f;
                green = flash + base * .605f;
                blue = flash + base * .653f;
            } else if (movement == Movement.CRYSTAL_WHITE) {
                int tint = InfoPointTool.color();
                red *= (tint >> 16 & 255) / 255f;
                green *= (tint >> 8 & 255) / 255f;
                blue *= (tint & 255) / 255f;
            }
        }

        // Sample model coordinates before the hand transform. Otherwise camera movement changes lamp selection.
        @Override public void putBulkData(PoseStack.Pose pose, net.minecraft.client.renderer.block.model.BakedQuad quad,
                float[] brightness, float r, float g, float b, int[] lights, int overlay, boolean tinted) {
            int[] vertices = quad.getVertices();
            float x = 0, y = 0, z = 0;
            for (int i = 0, stride = vertices.length / 4; i < 4; i++) {
                x += Float.intBitsToFloat(vertices[i * stride]) * .25f;
                y += Float.intBitsToFloat(vertices[i * stride + 1]) * .25f;
                z += Float.intBitsToFloat(vertices[i * stride + 2]) * .25f;
            }
            sample(x, y, z);
            delegate.putBulkData(pose, quad, brightness, r * red, g * green, b * blue, lights, overlay,
                    tinted && movement != Movement.OBJECT_LENS);
        }

        @Override public VertexConsumer vertex(double x, double y, double z) {
            lastX = (float) x; lastY = (float) y; lastZ = (float) z;
            delegate.vertex(x, y, z);
            return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            sample(lastX, lastY, lastZ);
            delegate.color((int) (r * red), (int) (g * green), (int) (b * blue), a);
            return this;
        }
        @Override public VertexConsumer uv(float u, float v) { delegate.uv(u, v); return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { delegate.overlayCoords(u, v); return this; }
        @Override public VertexConsumer uv2(int u, int v) { delegate.uv2(u, v); return this; }
        @Override public VertexConsumer normal(float nx, float ny, float nz) { delegate.normal(nx, ny, nz); return this; }
        @Override public void endVertex() { delegate.endVertex(); }
        @Override public void defaultColor(int r, int g, int b, int a) { delegate.defaultColor(r, g, b, a); }
        @Override public void unsetDefaultColor() { delegate.unsetDefaultColor(); }
        @Override public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v,
                                     int overlay, int light, float nx, float ny, float nz) {
            lastX = x; lastY = y; lastZ = z;
            sample(lastX, lastY, lastZ);
            delegate.vertex(x, y, z, r * red, g * green, b * blue, a, u, v, overlay, light, nx, ny, nz);
        }
    }
}
