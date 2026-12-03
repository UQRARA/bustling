package dev.bustling;

public final class HoverInfo {
   private static String hoveredName;
   private static boolean hoveredSelected;

   private HoverInfo() {
   }

   public static void set(String var0, boolean var1) {
      hoveredName = var0;
      hoveredSelected = var1;
   }

   public static String hoveredName() {
      return hoveredName;
   }

   public static boolean hoveredSelected() {
      return hoveredSelected;
   }
}
