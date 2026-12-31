package dev.bustling;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.gui.GuiGraphics;

public final class UiScissor {
   private static final Deque<UiRect> STACK = new ArrayDeque<>();

   private UiScissor() {
   }

   public static UiScissor.Scope push(GuiGraphics var0, UiRect var1) {
      UiRect var2 = STACK.isEmpty() ? var1 : STACK.peek().intersect(var1);
      STACK.push(var2);
      var0.enableScissor(var2.x(), var2.y(), var2.right(), var2.bottom());
      return () -> {
         if (!STACK.isEmpty()) {
            STACK.pop();
         }

         var0.disableScissor();
      };
   }

   public static UiScissor.Scope push(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      return push(var0, UiRect.of(var1, var2, var3, var4));
   }

   public static UiRect current() {
      return STACK.peek();
   }

   public interface Scope extends AutoCloseable {
      @Override
      void close();
   }
}
