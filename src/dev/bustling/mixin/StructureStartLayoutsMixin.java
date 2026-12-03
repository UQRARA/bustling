package dev.bustling.mixin;

import dev.bustling.CrowdStructureLayouts;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(StructureStart.class)
abstract class StructureStartLayoutsMixin {
    @Inject(method = "placeInChunk", at = @At("RETURN"), require = 1)
    private void bustling$placePreset(WorldGenLevel level, StructureManager manager, ChunkGenerator generator, RandomSource random,
                                      BoundingBox clip, ChunkPos chunk, CallbackInfo callback) {
        CrowdStructureLayouts.startPlaced((StructureStart)(Object)this, level, clip);
    }
}
