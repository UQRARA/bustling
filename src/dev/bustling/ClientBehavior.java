package dev.bustling;

import net.neoforged.neoforge.network.PacketDistributor;

/** Never write a remote world's choices into the local client's properties. */
final class ClientBehavior {
    static BehaviorRules remote;
    static boolean locked() { return WorldSystem.serverComputeActive && (remote == null || !WorldSystem.mayManageRagdolls); }
    static boolean environment() { return remote == null ? WorldSystem.environmentEnabled : remote.environment; }

    static void receive(LayoutPayloads.BehaviorState state) {
        if (!WorldSystem.serverComputeActive) return;
        if (state.unset() && WorldSystem.mayManageRagdolls) {
            var local = new BehaviorRules();
            local.chance = CrowdSeat.chance();
            local.standingPercent = (int)Math.round(100*WorldSystem.effectiveStandingFraction());
            for (String id : CrowdSeat.configuredBlocks()) local.seats.put(id, CrowdSeat.height(id));
            local.environment = WorldSystem.environmentEnabled;
            for (var c : EnvironmentPopulation.Condition.values()) local.percentages.put(c, WorldSystem.environmentPercent(c));
            remote = local;
            PacketDistributor.sendToServer(new LayoutPayloads.BehaviorEdit(true, local.encode()));
        } else remote = BehaviorRules.parse(state.rules());
    }

    static void save() {
        if (locked()) return;
        if (remote == null) WorldSystem.save();
        else PacketDistributor.sendToServer(new LayoutPayloads.BehaviorEdit(false, remote.encode()));
    }

    static void toggleEnvironment() {
        if (locked()) return;
        if (remote == null) WorldSystem.environmentEnabled = !WorldSystem.environmentEnabled;
        else remote.environment = !remote.environment;
        save();
    }
}
