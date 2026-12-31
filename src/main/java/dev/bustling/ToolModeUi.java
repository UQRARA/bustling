package dev.bustling;

final class ToolModeUi {
   private ToolModeUi() {
   }

   static String label(ToolConfig.Mode var0) {
      return Texts.tr(switch (var0) {
         case AREA -> "common.area";
         case PATH -> "common.path";
         case DELETE -> "common.delete";
         case NODES -> "node.title";
      });
   }

   static String tip(ToolConfig.Mode var0) {
      return Texts.tr(switch (var0) {
         case AREA -> "tool.area_tip";
         case PATH -> "tool.path_tip";
         case DELETE -> "tool.delete_tip";
         case NODES -> "node.tip";
      });
   }

   static int icon(ToolConfig.Mode var0) {
      return switch (var0) {
         case AREA -> 0;
         case PATH -> 1;
         case DELETE -> 2;
         case NODES -> 16;
      };
   }

   static int accent() {
      return switch (ToolConfig.mode) {
         case AREA -> UiTheme.area;
         case PATH -> UiTheme.path;
         case DELETE -> UiTheme.delete;
         case NODES -> 12429805;
      };
   }

   static String backdrop() {
      return switch (ToolConfig.mode) {
         case AREA -> "area";
         case PATH, NODES -> "path";
         case DELETE -> "delete";
      };
   }

   static String lockReason() {
      return Texts.tr(ToolConfig.mode == ToolConfig.Mode.NODES ? "node.lock" : "tool.delete_lock");
   }

   static String currentLabel() {
      return Texts.tr("legacy.mode", label(ToolConfig.mode));
   }

   static ToolConfig.Mode[] panelModes() {
      return new ToolConfig.Mode[]{ToolConfig.Mode.AREA, ToolConfig.Mode.PATH, ToolConfig.Mode.DELETE};
   }
}
