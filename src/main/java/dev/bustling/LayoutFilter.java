package dev.bustling;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.stream.Collectors;

/** Client-local visibility and selection in editing tools. */
final class LayoutFilter {
    enum Kind {
        PATH("common.path", UiIcons.NODE), AREA("common.area", UiIcons.MODE_AREA),
        POINT("common.point", UiIcons.POINT), DEVICE("common.device", UiIcons.DIFFUSER);
        final String label;
        final int icon;
        Kind(String label, int icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    private static final EnumSet<Kind> HIDDEN = EnumSet.noneOf(Kind.class);

    private LayoutFilter() {}
    static boolean shows(Kind kind) { return !HIDDEN.contains(kind); }
    static boolean shows(CrowdData.Emitter row) {
        if (row == null) return false;
        return shows(InfoPoints.isPoint(row) ? Kind.POINT : DiffuserData.isDiffuser(row) ? Kind.DEVICE
                : row.isLine() ? Kind.PATH : Kind.AREA);
    }
    static void toggle(Kind kind) {
        if (!HIDDEN.remove(kind)) HIDDEN.add(kind);
        WorldSystem.save();
    }
    static void reset() { HIDDEN.clear(); }
    static void load(String disabled) {
        var names = Arrays.asList(disabled.split(","));
        HIDDEN.clear();
        Arrays.stream(Kind.values()).filter(kind -> names.contains(kind.name())).forEach(HIDDEN::add);
    }
    static String hidden() { return HIDDEN.stream().map(Enum::name).collect(Collectors.joining(",")); }
}
