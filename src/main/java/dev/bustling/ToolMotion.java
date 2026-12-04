package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;

public final class ToolMotion {
    private static final double REST_SPEED = 48;
    private static final double OPEN_SPEED = 168;
    private static final double SPEED_RESPONSE = 8;
    private static final double TURN = Math.PI * 2;
    private static final double SPARK_LIFETIME = .27;
    private static long lastFrame;
    private static double elapsed;
    private static double gearAngle;
    private static double gearSpeed = REST_SPEED;
    private static PerformancePreset previousPreset;
    private static double presetStartedAt;

    private ToolMotion() {}

    static void advance() {


        long now = System.nanoTime();
        double delta = lastFrame == 0 ? 0 : Java17.clamp((now - lastFrame) / 1_000_000_000.0, 0, 0.1);
        lastFrame = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        boolean open = mc.screen instanceof WorldScreen
                || mc.screen instanceof ResetConfirmationScreen confirmation && confirmation.isForWorldSettings();
        var preset = WorldSystem.performancePreset();
        double target = gearTarget(open, preset);
        double keep = Math.exp(-SPEED_RESPONSE * delta);
        gearAngle += target * delta + (gearSpeed - target) * (1 - keep) / SPEED_RESPONSE;
        gearSpeed = target + (gearSpeed - target) * keep;
        elapsed += delta;
        if (preset != previousPreset) {
            previousPreset = preset;
            presetStartedAt = elapsed;
        }
    }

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

        public BakedModel source() {
            return originalModel;
        }

        public boolean visible() {
            int index = movement.sparkIndex();
            if (index < 0) return true;
            var preset = WorldSystem.performancePreset();
            if (preset == null || index >= preset.ordinal() + 2) return false;
            double age = sparkAge(preset, index);
            return age >= 0 && age < SPARK_LIFETIME;
        }

        public void applyMotion(PoseStack pose) {
            switch (movement) {
                case CRYSTAL_CORE, CRYSTAL_SHELL, CRYSTAL_WHITE -> {
                    double height = Math.sin(elapsed * TURN / 2.7) * (0.42 / 16);
                    pose.translate(0.5, height, 0.5);
                    pose.mulPose(Axis.YP.rotationDegrees((float) (elapsed * 42 % 360)));
                    pose.translate(-0.5, 0, -0.5);
                }
                case LEFT_GEAR, CENTER_GEAR, RIGHT_GEAR -> {
                    double centerZ = switch (movement) {
                        case LEFT_GEAR -> 4.73;
                        case RIGHT_GEAR -> 11.27;
                        default -> 8;
                    };
                    double angle = movement == Movement.CENTER_GEAR ? -gearAngle * 0.62 + 22.5 : gearAngle;
                    pose.translate(14.55 / 16, 1.35 / 16, centerZ / 16);
                    pose.mulPose(Axis.YP.rotationDegrees((float) (angle % 360)));
                    pose.translate(-14.55 / 16, -1.35 / 16, -centerZ / 16);
                }
                case SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA -> moveSpark(pose, movement.sparkIndex());
                case STILL, OBJECT_LENS, LAMPS, RUNES -> {}
            }
        }

        public boolean pulses() {
            return switch (movement) {
                case CRYSTAL_CORE, CRYSTAL_SHELL, CRYSTAL_WHITE, OBJECT_LENS, LAMPS, SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA, RUNES -> true;
                default -> false;
            };
        }

        public VertexConsumer litVertices(VertexConsumer vertices) {
            return new WaveLight(vertices, movement);
        }
    }

    private static float wave(double period, double spatialOffset, float minimum) {
        return minimum + (1 - minimum) * (float) (.5 + .5 * Math.cos(TURN * (elapsed / period - spatialOffset)));
    }

    private static void moveSpark(PoseStack pose, int index) {
        var preset = WorldSystem.performancePreset();
        double age = sparkAge(preset, index) / SPARK_LIFETIME;
        double cycle = Math.floor((elapsed - presetStartedAt) / preset.blinkInterval);
        double angle = (cycle + index) * 2.399963;
        boolean fromLamp = (index & 1) == 0;
        double x = (fromLamp ? 12.82 - preset.ordinal() * 1.27 : 14.55)
                + Math.cos(angle) * ((fromLamp ? .25 : 1.3) + 2.55 * age);
        double y = (fromLamp ? 4.45 : 2.08) + age * (3.8 - 1.55 * age);
        double z = (fromLamp ? 12.99 : 8) + Math.sin(angle) * ((fromLamp ? .3 : 1.5) + 3.15 * age);
        pose.translate(x / 16, y / 16, z / 16);
        float scale = (float)((index == 0 ? 1 : .82) * (1 - age * .75));
        pose.scale(scale, scale, scale);
    }

    private static double signalPhase(PerformancePreset preset) {
        return Math.max(0, elapsed - presetStartedAt) % preset.blinkInterval;
    }

    private static double sparkAge(PerformancePreset preset, int index) {
        return signalPhase(preset) - .038 * index;
    }

    private static float lampBrightness(float x) {
        var preset = WorldSystem.performancePreset();
        if (preset == null) return wave(1.84, x * 2.3, .23f);
        // The held tablet presents the lamps from high to low model X.
        var lamp = x > 12.2 / 16 ? PerformancePreset.PERFORMANCE
                : x < 10.9 / 16 ? PerformancePreset.QUALITY : PerformancePreset.BALANCED;
        if (lamp != preset) return .24f;
        return signalPhase(preset) < .078 ? .48f : 1;
    }

    private static final class WaveLight implements VertexConsumer {
        private final Movement movement;
        private final float flash;
        private final VertexConsumer delegate;

        private WaveLight(VertexConsumer delegate, Movement movement) {
            this.delegate = delegate;
            this.movement = movement;
            flash = movement == Movement.RUNES ? PasteEffects.whiteFlash() : 0;
        }

        @Override
        public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green,
                                float blue, int[] light, int overlay, boolean readExistingColor) {
            int[] data = quad.getVertices();
            int stride = data.length / 4;
            float x = 0, y = 0, z = 0;
            for (int i = 0; i < data.length; i += stride) {
                x += Float.intBitsToFloat(data[i]) * 0.25f;
                y += Float.intBitsToFloat(data[i + 1]) * 0.25f;
                z += Float.intBitsToFloat(data[i + 2]) * 0.25f;
            }
            float intensity = switch (movement) {
                case RUNES -> wave(1.65, x * 1.35 + z * .36, .42f);
                case CRYSTAL_CORE -> wave(1.56, x * 1.5 + y * 2.2 + z * .8, .63f);
                case CRYSTAL_SHELL -> wave(1.56, x * 1.5 + y * 2.2 + z * .8, .76f);
                case CRYSTAL_WHITE -> wave(1.56, x * 1.5 + y * 2.2 + z * .8, .75f);
                case OBJECT_LENS -> wave(2.4, z * .52, .86f);
                case LAMPS -> lampBrightness(x);
                case SPARK, SPARK_TRAIL, SPARK_ACCENT, SPARK_EXTRA -> {
                    var preset = WorldSystem.performancePreset();
                    yield (float)(1 - .65 * Java17.clamp(sparkAge(preset, movement.sparkIndex()) / SPARK_LIFETIME, 0, 1));
                }
                default -> 1;
            };
            if (movement == Movement.RUNES) {
                red *= flash + (1 - flash) * intensity * (150 / 255f);
                green *= flash + (1 - flash) * intensity * (92 / 255f);
                blue *= flash + (1 - flash) * intensity * (240 / 255f);
            } else if (movement == Movement.CRYSTAL_WHITE) {
                int tint = InfoPointTool.color();
                red *= intensity * ((tint >> 16) & 255) / 255f;
                green *= intensity * ((tint >> 8) & 255) / 255f;
                blue *= intensity * (tint & 255) / 255f;
            } else {
                red *= intensity;
                green *= intensity;
                blue *= intensity;
            }
            boolean scanner = movement == Movement.OBJECT_LENS;
            delegate.putBulkData(pose, quad, brightness, red, green, blue, light, overlay, readExistingColor && !scanner);
        }

        @Override public VertexConsumer vertex(double x, double y, double z) { delegate.vertex(x, y, z); return this; }
        @Override public VertexConsumer color(int r, int g, int b, int a) { delegate.color(r, g, b, a); return this; }
        @Override public VertexConsumer uv(float u, float v) { delegate.uv(u, v); return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { delegate.overlayCoords(u, v); return this; }
        @Override public VertexConsumer uv2(int u, int v) { delegate.uv2(u, v); return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { delegate.normal(x, y, z); return this; }
        @Override public void endVertex() { delegate.endVertex(); }
        @Override public void defaultColor(int r, int g, int b, int a) { delegate.defaultColor(r, g, b, a); }
        @Override public void unsetDefaultColor() { delegate.unsetDefaultColor(); }
    }
}
