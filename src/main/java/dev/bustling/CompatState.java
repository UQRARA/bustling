package dev.bustling;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Common-side state. Dedicated servers never need to resolve any client types. */
final class CompatState {
    static final Set<String> disabled = ConcurrentHashMap.newKeySet();
    static volatile boolean localCombat;
    static boolean off(String id) { return disabled.contains(id); }
    static boolean arrow(String id) {
        return OpenWeapons.classifyId(id)!=OpenWeapons.Kind.FIREARM && CrowdLoadouts.isRangedWeaponItem(id);
    }
}
