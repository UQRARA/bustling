package dev.bustling;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Nested scissor stack that intersects child clip rects with the active parent clip rect,
 * preventing inner controls from accidentally cancelling outer panel/scroll clipping.
 */
public final class UiScissor {
    private static final Deque<UiRect> STACK = new ArrayDeque<>();

    private UiScissor() {}

    public interface Scope extends AutoCloseable {
        @Override void close();
    }

    /** Pushes a clip rectangle intersected with the current top of stack (if any). */
    public static Scope push(GuiGraphics gg, UiRect rect) {
        UiRect effective = STACK.isEmpty() ? rect : STACK.peek().intersect(rect);
        STACK.push(effective);
        gg.enableScissor(effective.x(), effective.y(), effective.right(), effective.bottom());
        return () -> {
            if (!STACK.isEmpty()) STACK.pop();
            gg.disableScissor();
        };
    }

    /** Convenience overload for raw bounds. */
    public static Scope push(GuiGraphics gg, int x, int y, int w, int h) {
        return push(gg, UiRect.of(x, y, w, h));
    }

    /** Returns the active clip rectangle, or {@code null} when no scissor is active. */
    public static UiRect current() {
        return STACK.peek();
    }
}
