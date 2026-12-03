package dev.bustling;

import java.lang.reflect.Field;

public final class ToolUi {
   private static Field timerField;
   private static Field stackField;
   private static boolean failed = false;

   private ToolUi() {
   }

   public static void flash() {
      ToolHud.flash();
   }
}
