package dev.bustling;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

// Bake the two bundled OBJ meshes at model reload. The source uses positive v/vt indices,
// two vanilla block sprites, triangles and quads. All faces are unculled, only cloth is tinted.
final class UmbrellaObj extends BakedModelDelegate {
    private final List<BakedQuad> faces;

    private UmbrellaObj(BakedModel base, List<BakedQuad> faces) {
        super(base);
        this.faces = List.copyOf(faces);
    }

    static BakedModel bake(BakedModel base, ResourceLocation id,
                            Function<Material, TextureAtlasSprite> sprites) {
        String path = "/assets/bustling/models/" + id.getPath() + ".obj";
        List<Vector3f> points = new ArrayList<>();
        List<float[]> uv = new ArrayList<>();
        List<BakedQuad> faces = new ArrayList<>();
        try (var input = UmbrellaObj.class.getResourceAsStream(path)) {
            if (input == null) throw new java.io.IOException(path);
            var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            boolean cloth = false;
            TextureAtlasSprite sprite = null;
            for (String line; (line = reader.readLine()) != null;) {
                String[] words = line.strip().split("\\s+");
                switch (words[0]) {
                    case "v" -> points.add(new Vector3f(Float.parseFloat(words[1]),
                            Float.parseFloat(words[2]), Float.parseFloat(words[3])));
                    case "vt" -> uv.add(new float[]{Float.parseFloat(words[1]), Float.parseFloat(words[2])});
                    case "usemtl" -> {
                        cloth = "cloth".equals(words[1]);
                        sprite = sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS,
                                Compat1201.mcRl(cloth ? "block/white_wool" : "block/stripped_spruce_log")));
                    }
                    case "f" -> {
                        if (sprite == null || words.length < 4 || words.length > 5)
                            throw new java.io.IOException(line);
                        int[] packed = new int[32];
                        Vector3f[] pos = new Vector3f[4];
                        for (int n = 0; n < 4; n++) {
                            String[] pair = words[Math.min(1 + n, words.length - 1)].split("/");
                            Vector3f p = pos[n] = points.get(Integer.parseInt(pair[0]) - 1);
                            float[] tex = uv.get(Integer.parseInt(pair[1]) - 1);
                            int k = 8 * n;
                            packed[k] = Float.floatToRawIntBits(p.x);
                            packed[k + 1] = Float.floatToRawIntBits(p.y);
                            packed[k + 2] = Float.floatToRawIntBits(p.z);
                            packed[k + 3] = -1;
                            packed[k + 4] = Float.floatToRawIntBits(sprite.getU(16 * tex[0]));
                            packed[k + 5] = Float.floatToRawIntBits(sprite.getV(16 * (1 - tex[1])));
                        }
                        Vector3f normal = new Vector3f(pos[1]).sub(pos[0]).cross(new Vector3f(pos[2]).sub(pos[0]));
                        if (normal.lengthSquared() < 1e-14f) continue;
                        normal.normalize();
                        int bits = (Math.round(normal.x * 127) & 255) |
                                ((Math.round(normal.y * 127) & 255) << 8) |
                                ((Math.round(normal.z * 127) & 255) << 16);
                        for (int k = 7; k < packed.length; k += 8) packed[k] = bits;
                        faces.add(new BakedQuad(packed, cloth ? 0 : -1,
                                Direction.getNearest(normal.x, normal.y, normal.z), sprite, true));
                    }
                }
            }
            if (faces.isEmpty()) throw new java.io.IOException("Empty umbrella mesh");
            return new UmbrellaObj(base, faces);
        } catch (java.io.IOException | RuntimeException failure) {
            Bustling.LOGGER.warn("Cannot bake {}", path, failure);
            return base;
        }
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
        return side == null ? faces : List.of();
    }
}
