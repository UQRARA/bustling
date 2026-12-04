package dev.bustling;

public final class ToolDefaults {
   private ToolDefaults() {
   }

   public static void resetTool() {
      if (ToolConfig.mode != ToolConfig.Mode.DELETE) {
         ToolConfig.density = 10;
         ToolConfig.width = 3.0;
         ToolConfig.size = 1.875;
         ToolConfig.resetSpeed();
         ToolConfig.spacing = 0.9;
         ToolConfig.ground = true;
         PathSettings.set(1.0);
         ToolConfig.slowLevel = 0;
         ToolConfig.groundMin = 5.0;
         ToolConfig.groundMax = 10.0;
         ToolConfig.laneCount = 3;
         ToolConfig.save();
         CrowdData.Emitter var0 = EditTool.selected();
         if (var0 != null && !DiffuserData.isDiffuser(var0)) {
            var0.density = 10;
            var0.width = 3.0;
            var0.size = 1.875;
            CrowdSpeed.reset(var0);
            var0.spacing = 0.9;
            var0.ground = true;
            var0.stepHeight = 1.0;
            var0.slowLevel = 0;
            var0.groundMin = 5.0;
            var0.groundMax = 10.0;
            var0.applyDensity();
            CrowdData.save();
         }

         ToolUi.flash();
      }
   }
}
