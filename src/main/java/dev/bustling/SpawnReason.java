package dev.bustling;

import net.minecraft.world.entity.MobSpawnType;

// Not persisted. Loaded entities, commands, spawn eggs and dimension changes stay unaffected.
public interface SpawnReason {
    MobSpawnType bustling$takeSpawnReason();
}
