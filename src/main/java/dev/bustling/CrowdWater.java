package dev.bustling;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Water-column queries and water locomotion for crowd simulation on both client and server. */
final class CrowdWater {
    static final double SWIM_SPEED = 2.6;
    static final double RISE_SPEED = 2.4;
    private static final double CONTACT_HEIGHT = .35;
    private static final class Cache {
        final Map<Long, Double> surfaces = new HashMap<>();
        Level level;
        long tick = Long.MIN_VALUE;
    }
    private static final ThreadLocal<Cache> CACHE = ThreadLocal.withInitial(Cache::new);

    private CrowdWater() {}

    static void clear() {
        Cache c = CACHE.get();
        c.surfaces.clear();
        c.level = null;
        c.tick = Long.MIN_VALUE;
    }

    private static boolean fullWater(Level level, BlockPos pos) {
        var block = level.getBlockState(pos);
        return block.is(Blocks.WATER) && block.getFluidState().isSource();
    }

    static double surface(Level level, double x, double y, double z) {
        if (level == null) return Double.NaN;
        Cache c = CACHE.get();
        long tick = level.getGameTime();
        if (c.level != level || c.tick != tick) {
            c.surfaces.clear();
            c.level = level;
            c.tick = tick;
        }
        var pos = new BlockPos.MutableBlockPos(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (!level.hasChunkAt(pos)) return Double.NaN;
        if (!fullWater(level, pos)) {
            int below = Mth.floor(y - CONTACT_HEIGHT);
            if (below == pos.getY() || !fullWater(level, pos.setY(below))) return Double.NaN;
        }
        long key = pos.asLong();
        Double cached = c.surfaces.get(key);
        double top;
        if (cached != null) {
            top = cached;
        } else {
            int levelY = pos.getY();
            if (!fullWater(level, pos.setY(levelY - 1)) && !fullWater(level, pos.setY(levelY + 1))) {
                if (c.surfaces.size() < 4096) c.surfaces.put(key, Double.NaN);
                return Double.NaN;
            }
            int topY = levelY;
            while (topY < level.getMaxBuildHeight() - 1
                    && fullWater(level, pos.setY(topY + 1))) {
                topY++;
            }
            top = topY + level.getFluidState(pos.setY(topY)).getHeight(level, pos);
            for (int yy = levelY; yy <= topY && c.surfaces.size() < 4096; yy++) {
                c.surfaces.put(pos.setY(yy).asLong(), top);
            }
        }
        return y <= top + CONTACT_HEIGHT ? top : Double.NaN;
    }

    static double floatingFeet(Level level, double x, double z, double surface, double height) {
        double feet = surface - Math.min(1.4, height * .66);
        // Shallow water supports the actor at the bottom of the filled column.
        var pos = new BlockPos.MutableBlockPos(Mth.floor(x), Mth.floor(feet), Mth.floor(z));
        while (!fullWater(level, pos) && pos.getY() + 1 < surface) {
            feet = pos.getY() + 1;
            pos.setY(pos.getY() + 1);
        }
        return feet;
    }

    // The signed value preserves an idle water pose in the existing ghost render data.
    static float movement(double intensity) {
        return -1 - (float)ForgeJdk.clamp(intensity, 0, 1);
    }

    static boolean floating(float movement) {
        return movement <= -1 && movement >= -2;
    }

    static float swimBlend(float movement) {
        return ForgeJdk.clamp(-movement - 1, 0, 1);
    }
}
