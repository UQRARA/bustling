package dev.bustling;

public final class ToolDefaults {
    private ToolDefaults() {}

    public static void resetTool() {
        if (ToolConfig.mode == ToolConfig.Mode.DELETE) return;
        ToolConfig.setDensity(10.0);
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
        CrowdData.Emitter row = EditTool.selected();
        if (row != null && !DiffuserData.isDiffuser(row) && !SoundDeviceData.isSoundDevice(row)) {
            DensityMath.set(row, 10.0);
            row.width = 3.0;
            row.size = 1.875;
            CrowdSpeed.reset(row);
            row.spacing = 0.9;
            row.ground = true;
            row.stepHeight = 1.0;
            row.slowLevel = 0;
            row.groundMin = 5.0;
            row.groundMax = 10.0;
            row.applyDensity();
            CrowdData.save();
        }
        ToolUi.flash();
    }
}
