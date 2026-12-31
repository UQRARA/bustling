package dev.bustling;

import net.minecraftforge.eventbus.api.IEventBus;

final class ClientOpenBootstrap {
   private ClientOpenBootstrap() {
   }

   static void init(IEventBus var0) {
      OpenAnimations.init(var0);
      OpenWeaponCombatClient.init(var0);
   }
}
