package dev.bustling.mixin;

import dev.bustling.SpawnReason;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.DifficultyInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
abstract class MobSpawnReasonMixin implements SpawnReason {
    @Unique private MobSpawnType bustling$reason;

    @Inject(method="finalizeSpawn", at=@At("HEAD"), require=1)
    private void bustling$record(ServerLevelAccessor world, DifficultyInstance difficulty, MobSpawnType reason,
                                  SpawnGroupData group, CompoundTag tag, CallbackInfoReturnable<SpawnGroupData> cir) {
        bustling$reason = reason;
    }

    @Override public MobSpawnType bustling$takeSpawnReason() {
        MobSpawnType value = bustling$reason;
        bustling$reason = null;
        return value;
    }
}
