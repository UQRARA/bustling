package dev.bustling;

import java.lang.reflect.*;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.Event;

/** Optional ports can publish an Event whose callback consumes one specific event object. */
final class FabricWeaponEvents {
    private FabricWeaponEvents() {}

    @SuppressWarnings({"unchecked","rawtypes"})
    static boolean listen(Class<?> payload, Consumer<Object> receiver) {
        for (Field f : payload.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || !Event.class.isAssignableFrom(f.getType())) continue;
            if (!(f.getGenericType() instanceof ParameterizedType generic)
                    || !(generic.getActualTypeArguments()[0] instanceof Class<?> callback)
                    || !callback.isInterface()) continue;
            Method entry = null;
            for (Method m : callback.getMethods()) {
                if (!Modifier.isAbstract(m.getModifiers())) continue;
                if (entry != null || m.getReturnType() != void.class || m.getParameterCount() != 1
                        || m.getParameterTypes()[0] != payload) { entry = null; break; }
                entry = m;
            }
            if (entry == null) continue;
            Method method = entry;
            try {
                if (!(f.get(null) instanceof Event event)) continue;
                Object listener = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback}, (p,m,a) -> {
                    if (m.equals(method)) { receiver.accept(a[0]); return null; }
                    if (m.isDefault()) return InvocationHandler.invokeDefault(p,m,a);
                    return switch (m.getName()) {
                        case "equals" -> p == a[0];
                        case "hashCode" -> System.identityHashCode(p);
                        case "toString" -> "Bustling " + payload.getSimpleName();
                        default -> null;
                    };
                });
                event.register(listener);
                return true;
            } catch (IllegalAccessException | RuntimeException | LinkageError ex) {
                Bustling.LOGGER.debug("Could not bind {}", f, ex);
            }
        }
        return false;
    }
}
