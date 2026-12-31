package dev.bustling.mixin;

import dev.bustling.ServerCrowdCompute;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(NaturalSpawner.class)
abstract class NaturalSpawnBlockMixin {
    @Inject(method = "isValidSpawnPostitionForType", at = @At("HEAD"), cancellable = true)
    private static void bustling$blockJurisdictionMonsters(
            ServerLevel level, MobCategory category, StructureManager structures, ChunkGenerator generator,
            MobSpawnSettings.SpawnerData spawnerData, BlockPos.MutableBlockPos pos, double distSq,
            CallbackInfoReturnable<Boolean> cir) {
        if (category == MobCategory.MONSTER && ServerCrowdCompute.blocksNaturalMonsterSpawn(level, pos)) {
            cir.setReturnValue(false);
        }
    }
}
