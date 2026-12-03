package dev.bustling;

import java.util.function.Supplier;

public final class ToolHooks {
   public static Runnable openWandPanel;
   public static Runnable openEditPanel;
   public static Runnable paste;
   public static Runnable copy;
   public static Supplier<String> wandTip;
   public static Supplier<String> editTip;
   public static Supplier<String> copyTip;

   private ToolHooks() {
   }
}
