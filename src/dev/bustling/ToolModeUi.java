package dev.bustling;

import dev.bustling.ToolConfig.Mode;

final class ToolModeUi {
    private ToolModeUi() {}

    static String label(Mode mode) {
        return Texts.tr(switch (mode) {
            case AREA -> "common.area";
            case PATH -> "common.path";
            case DELETE -> "common.delete";
            case NODES -> "node.title";
        });
    }

    static String tip(Mode mode) {
        return Texts.tr(switch (mode) {
            case AREA -> "tool.area_tip";
            case PATH -> "tool.path_tip";
            case DELETE -> "tool.delete_tip";
            case NODES -> "node.tip";
        });
    }

    static int icon(Mode mode) {
        return switch (mode) {
            case AREA -> UiIcons.MODE_AREA;
            case PATH -> UiIcons.MODE_PATH;
            case DELETE -> UiIcons.MODE_DELETE;
            case NODES -> UiIcons.ACT_PICK;
        };
    }

    static int accent() {
        return switch (ToolConfig.mode) {
            case AREA -> UiTheme.area;
            case PATH -> UiTheme.path;
            case DELETE -> UiTheme.delete;
            case NODES -> NodeTool.COLOR;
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
        return Texts.tr(ToolConfig.mode == Mode.NODES ? "node.lock" : "tool.delete_lock");
    }

    static String currentLabel() {
        return Texts.tr("legacy.mode", label(ToolConfig.mode));
    }

    static Mode[] panelModes() {
        return new Mode[]{Mode.AREA, Mode.PATH, Mode.DELETE};
    }
}
