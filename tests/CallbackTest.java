package dev.bustling;

import net.fabricmc.fabric.api.event.Event;
import java.util.concurrent.atomic.AtomicInteger;

public final class CallbackTest {
    public interface Listener { void shoot(Shot shot); }
    public static final class Shot {
        public static final Event<Listener> EVENT = new Event<>() {
            @Override public void register(Listener listener) { invoker = listener; }
        };
    }
    public static final class Incompatible {
        public static final Event<Listener> EVENT = Shot.EVENT;
    }
    public static void main(String[] ignored) {
        var count = new AtomicInteger();
        if (!FabricWeaponEvents.listen(Shot.class, e -> count.incrementAndGet())) throw new AssertionError("valid event rejected");
        if (FabricWeaponEvents.listen(Incompatible.class, e -> count.addAndGet(2))) throw new AssertionError("foreign type accepted");
        Shot.EVENT.invoker().shoot(new Shot());
        if (count.get() != 1) throw new AssertionError(count);
        System.out.println("PASS typed callback invoked once and incompatible payload ignored");
    }
}
