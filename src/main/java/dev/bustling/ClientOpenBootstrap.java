package dev.bustling;

final class ClientOpenBootstrap {
    private ClientOpenBootstrap() {}

    static void init() {
        OpenAnimations.init();
        OpenWeaponCombatClient.init();
    }
}
