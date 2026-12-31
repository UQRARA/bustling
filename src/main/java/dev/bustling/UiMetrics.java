package dev.bustling;

public final class UiMetrics {
   public static final int OUTER_MARGIN = 6;
   public static final int PAD = 8;
   public static final int PAD_COMPACT = 6;
   public static final int GAP = 6;
   public static final int GAP_TIGHT = 4;
   public static final int BANNER_INSET = 3;
   public static final int BANNER_H = 18;
   public static final int HEADER_H = 22;
   public static final int HEADER_BTN_W = 14;
   public static final int HEADER_BTN_H = 14;
   public static final int HEADER_BTN_GAP = 4;
   public static final int ROW_H = 18;
   public static final int ROW_H_COMPACT = 16;
   public static final int TAB_H = 16;
   public static final int CONTROL_INSET = 3;
   public static final int SCROLLBAR_W = 3;
   public static final int SCROLLBAR_GAP = 3;
   public static final int OVERLAY_MARGIN = 4;

   static int styleWidth(int var0) {
      return var0 >= 56 ? 16 : 0;
   }

   private UiMetrics() {
   }
}
