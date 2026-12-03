package dev.bustling;

import java.util.function.Consumer;

public final class WorldHooks {
   public static Runnable openPanel;
   public static Consumer<String> openDiffuser;

   private WorldHooks() {
   }
}
