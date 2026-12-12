package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.EnumMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class WorldEnvironmentScreen extends UiScreen {
    private static final int VALUE_W = 54;
    private static final int SUFFIX_W = 10;

    private final Screen parent;
    private final EnumMap<EnvironmentPopulation.Condition, UiRect> rowRects = new EnumMap<>(EnvironmentPopulation.Condition.class);
    private UiRect timeCard = UiRect.EMPTY;
    private UiRect weatherCard = UiRect.EMPTY;
    private UiRect dividerRect = UiRect.EMPTY;

    WorldEnvironmentScreen(Screen parent) {
        super(tr("world.environment"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected String resetTip() { return tr("environment.reset"); }
    @Override protected void resetDefaults() {
        if (ClientBehavior.locked()) return;
        if (ClientBehavior.remote == null) WorldSystem.resetEnvironmentPercentages();
        else { ClientBehavior.remote.percentages.clear(); ClientBehavior.save(); }
    }
    @Override protected int nominalWidth() { return 230; }
    @Override protected int nominalHeight() { return 184; }
    @Override protected int titleIcon() { return UiIcons.WORLD_ENVIRONMENT; }
    @Override protected int accentColor() { return 0x86b6d6; }

    @Override
    protected void buildWidgets() {
        rowRects.clear();
        UiRect area = bodyRect;
        int divGap = area.h() >= 136 ? 4 : 2;
        int divH = 2;
        int usableH = Math.max(0, area.h() - divH - 2 * divGap);
        int timeH = usableH * 4 / 7;
        int weatherH = Math.max(0, usableH - timeH);

        timeCard = area.topSlice(timeH);
        UiRect afterTime = area.trimTop(timeH, divGap);
        dividerRect = afterTime.topSlice(divH);
        weatherCard = afterTime.trimTop(divH, divGap).topSlice(weatherH);

        UiRect[] timeRows = timeCard.inset(UiMetrics.GAP, 4).rows(4, 2);
        UiRect[] weatherRows = weatherCard.inset(UiMetrics.GAP, 4).rows(3, 2);

        for (var option : EnvironmentPopulation.Condition.values()) {
            int idx = option.ordinal();
            UiRect row = idx < 4 ? timeRows[idx] : weatherRows[idx - 4];
            rowRects.put(option, row);
            int valH = Math.min(16, Math.max(11, row.h()));
            int valY = row.y() + (row.h() - valH) / 2;
            int valX = row.right() - SUFFIX_W - VALUE_W;
            addRenderableWidget(new UiValue(valX, valY, VALUE_W, valH, 0, 100, 5,
                    () -> ClientBehavior.remote == null ? WorldSystem.environmentPercent(option) : ClientBehavior.remote.percent(option),
                    value -> {
                        if (ClientBehavior.locked()) return;
                        if (ClientBehavior.remote == null) WorldSystem.setEnvironmentPercent(option, (int) value);
                        else { ClientBehavior.remote.percentages.put(option, (int)value); ClientBehavior.save(); }
                    }, 0, true));
        }
    }

    @Override
    protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float tick) {
        UiKit.sectionCard(gg, timeCard, accent);
        UiKit.rule(gg, dividerRect.x(), dividerRect.y(), dividerRect.w());
        UiKit.sectionCard(gg, weatherCard, accent);

        int controlSpan = VALUE_W + SUFFIX_W + 2;
        for (var entry : rowRects.entrySet()) {
            UiRect row = entry.getValue();
            UiKit.labeledRow(gg, font, row, controlSpan, UiMetrics.GAP_TIGHT, -1,
                    tr("environment." + entry.getKey().key()), accent, UiTheme.text);
            UiKit.textRight(gg, "%", row.right(), row.y() + (row.h() - UiKit.FONT_H) / 2, UiTheme.muted);
        }
    }
}
