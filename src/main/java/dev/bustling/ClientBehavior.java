package dev.bustling;


final class ClientBehavior {
   static BehaviorRules remote;

   static boolean locked() {
      return WorldSystem.serverComputeActive && (remote == null || !WorldSystem.mayManageRagdolls);
   }

   static boolean environment() {
      return remote == null ? WorldSystem.environmentEnabled : remote.environment;
   }

   static void receive(LayoutPayloads.BehaviorState var0) {
      if (WorldSystem.serverComputeActive) {
         if (var0.unset() && WorldSystem.mayManageRagdolls) {
            BehaviorRules var1 = new BehaviorRules();
            var1.chance = CrowdSeat.chance();
            var1.standingPercent = (int)Math.round(100.0 * WorldSystem.effectiveStandingFraction());

            for (String var2 : CrowdSeat.configuredBlocks()) {
               var1.seats.put(var2, CrowdSeat.height(var2));
            }

            var1.environment = WorldSystem.environmentEnabled;

            EnvironmentPopulation.Condition[] var5;
            for (EnvironmentPopulation.Condition var6 : var5 = EnvironmentPopulation.Condition.values()) {
               var1.percentages.put(var6, WorldSystem.environmentPercent(var6));
            }

            remote = var1;
            FabricPackets.sendToServer(new LayoutPayloads.BehaviorEdit(true, var1.encode()), new FabricPackets.Payload[0]);
         } else {
            remote = BehaviorRules.parse(var0.rules());
         }
      }
   }

   static void save() {
      if (!locked()) {
         if (remote == null) {
            WorldSystem.save();
         } else {
            FabricPackets.sendToServer(new LayoutPayloads.BehaviorEdit(false, remote.encode()), new FabricPackets.Payload[0]);
         }
      }
   }

   static void toggleEnvironment() {
      if (!locked()) {
         if (remote == null) {
            WorldSystem.environmentEnabled = !WorldSystem.environmentEnabled;
         } else {
            remote.environment = !remote.environment;
         }

         save();
      }
   }
}
