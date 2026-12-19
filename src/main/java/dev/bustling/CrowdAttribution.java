package dev.bustling;

import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** Resolve the group on the simulation thread. No synthetic attacker entity is needed. */
final class CrowdAttribution {
    private CrowdAttribution() {}

    static Component group(CrowdData.Emitter row, int index) {
        if (row == null || index < 0) return null;
        for (var range : CrowdRoster.teams(row)) {
            if (index < range.first() || index >= range.end()) continue;
            var team = range.team();
            if (team.mode() == CrowdTeams.Mode.WANDER) return null;
            if (team.id() != null && !team.id().isBlank()) return Component.literal(team.id());
            int number = team.byObject() ? CrowdTeams.numberOf(CrowdTeams.of(row),team)
                    : Math.max(1, CrowdTeams.of(row).indexOf(team) + 1);
            return Component.translatableWithFallback("bustling.team.default_id", "Group %s", number);
        }
        return null;
    }

    static DamageSource named(DamageSource source, Component group) {
        if (group == null) return source;
        return new DamageSource(source.typeHolder(), source.getSourcePosition()) {
            @Override public Component getLocalizedDeathMessage(LivingEntity victim) {
                return Component.translatable("death.attack.mob", victim.getDisplayName(), group);
            }
        };
    }
}
