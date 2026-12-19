package dev.bustling;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;

/** Client-local seating preferences and the anchor for a chair's sitting animation. */
final class CrowdSeat {
    private static final int MAX_BLOCKS = 64;
    static final float SITTING = -3;
    static final float SLEEPING = -4;
    enum Height {
        HALF(.5), FULL(1);
        final double blocks;
        Height(double blocks) { this.blocks = blocks; }
    }
    record Spot(BlockPos block, Height height, double x, double y, double z, double facing) {}

    private static Map<String, Height> blocks = new LinkedHashMap<>();
    private static int chance = 20;

    private CrowdSeat() {}
    static boolean enabled() { return !blocks.isEmpty() && chance > 0; }
    static int chance() { return chance; }

    static String blockIds(Height height) {
        return String.join(",", blocks.keySet().stream().filter(id -> blocks.get(id) == height).toList());
    }

    static void load(String legacy, String full, String half, int percent) {
        var heights = new LinkedHashMap<String, Height>();
        if (full == null && half == null) read(heights, legacy, null);
        else {
            if (full != null) read(heights, full, Height.FULL);
            if (half != null) read(heights, half, Height.HALF);
        }
        blocks = heights;
        setChance(percent);
    }

    static void read(Map<String, Height> heights, String list, Height fixed) {
        for (String raw : list.split("[,\\s]+")) {
            if (raw.isEmpty() || raw.length() > 160) continue;
            var id = ResourceLocation.tryParse(raw);
            if (id == null || id.toString().length() > 160) continue;
            if (heights.size() >= MAX_BLOCKS && !heights.containsKey(id.toString())) continue;
            Height selected = fixed;
            if (selected == null) {
                var block = BuiltInRegistries.BLOCK.get(id);
                // Old configurations can also name blocks from a mod that is currently missing.
                selected = id.getPath().endsWith("_stairs") || id.getPath().endsWith("_slab")
                        ? Height.HALF : defaultHeight(block);
            }
            heights.put(id.toString(), selected);
        }
    }

    static Height defaultHeight(Block block) {
        return block instanceof SlabBlock || block instanceof StairBlock ? Height.HALF : Height.FULL;
    }

    static List<String> configuredBlocks() { return List.copyOf(blocks.keySet()); }
    static Height height(String id) { return blocks.get(id); }
    static void setChance(int percent) { chance = ForgeJdk.clamp(percent, 0, 100); }

    static boolean add(Block block) {
        String id = BuiltInRegistries.BLOCK.getKey(block).toString();
        if (blocks.size() >= MAX_BLOCKS || blocks.containsKey(id)) return false;
        blocks.put(id, defaultHeight(block));
        return true;
    }

    static void remove(String id) { blocks.remove(id); }

    static void toggleHeight(String id) {
        blocks.computeIfPresent(id, (key, height) -> height == Height.HALF ? Height.FULL : Height.HALF);
    }

    static Spot spot(Level level, BlockPos position) {
        return enabled() ? spot(level, position, blocks) : null;
    }

    static Spot spot(Level level, BlockPos position, Map<String, Height> blocks) {
        if (!level.hasChunkAt(position)) return null;
        var state = level.getBlockState(position);
        var height = blocks.get(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        if (height == null) return null;
        double x = position.getX() + .5, y = position.getY() + height.blocks, z = position.getZ() + .5;
        double yaw = Double.NaN;
        if (height == Height.HALF && state.getBlock() instanceof StairBlock && state.getValue(StairBlock.HALF) == Half.BOTTOM) {
            var front = state.getValue(StairBlock.FACING).getOpposite();
            x += front.getStepX() * .36;
            z += front.getStepZ() * .36;
            yaw = Math.atan2(front.getStepX(), front.getStepZ());
        }
        return new Spot(position, height, x, y, z, yaw);
    }
}
