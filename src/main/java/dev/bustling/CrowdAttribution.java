package dev.bustling;

import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

final class CrowdAttribution {
   private CrowdAttribution() {
   }

   static Component group(CrowdData.Emitter var0, int var1) {
      if (var0 != null && var1 >= 0) {
         for (CrowdRoster.TeamRange var2 : CrowdRoster.teams(var0)) {
            if (var1 >= var2.first() && var1 < var2.end()) {
               CrowdTeams.Team var4 = var2.team();
               if (var4.mode() == CrowdTeams.Mode.WANDER) {
                  return null;
               }

               if (var4.id() != null && !var4.id().isBlank()) {
                  return Component.literal(var4.id());
               }

               int var5 = var4.byObject() ? CrowdTeams.numberOf(CrowdTeams.of(var0), var4) : Math.max(1, CrowdTeams.of(var0).indexOf(var4) + 1);
               return Component.translatableWithFallback("bustling.team.default_id", "Group %s", new Object[]{var5});
            }
         }

         return null;
      } else {
         return null;
      }
   }

   static DamageSource named(DamageSource var0, final Component var1) {
      return var1 == null ? var0 : new DamageSource(var0.typeHolder(), var0.getSourcePosition()) {
         public Component getLocalizedDeathMessage(LivingEntity var1x) {
            return Component.translatable("death.attack.mob", new Object[]{var1x.getDisplayName(), var1});
         }
      };
   }
}
