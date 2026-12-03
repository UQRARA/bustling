package dev.bustling;

import static dev.bustling.Texts.tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class WorldEnvironmentScreen extends UiScreen {
    private final Screen parent;
    private int pitch;

    WorldEnvironmentScreen(Screen parent) {
        super(tr("world.environment"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected String resetTip() { return tr("environment.reset"); }
    @Override protected void resetDefaults() { WorldSystem.resetEnvironmentPercentages(); }
    @Override protected int nominalWidth() { return 213; }
    @Override protected int nominalHeight() { return 167; }
    @Override protected int titleIcon() { return UiIcons.WORLD_ENVIRONMENT; }
    @Override protected int accentColor() { return 0x86b6d6; }

    private int rowY(EnvironmentPopulation.Condition option) {
        return 26 + option.ordinal() * pitch + (option.ordinal() >= 4 ? 4 : 0);
    }

    @Override protected void buildWidgets() {
        pitch = ForgeJdk.clamp((panelH - 34) / 7, 12, 19);
        for (var option : EnvironmentPopulation.Condition.values()) {
            addRenderableWidget(new UiValue(px(panelW - 78), py(rowY(option)), 56, pitch - 2, 0, 100, 5,
                    () -> WorldSystem.environmentPercent(option),
                    value -> WorldSystem.setEnvironmentPercent(option, (int)value), 0, true));
        }
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float tick) {
        UiKit.rule(gg, px(9), py(rowY(EnvironmentPopulation.Condition.CLEAR) - 5), panelW - 18);
        for (var option : EnvironmentPopulation.Condition.values()) {
            int y = py(rowY(option) + (pitch - 10) / 2);
            UiKit.text(gg, tr("environment." + option.key()), px(12), y, UiTheme.text);
            UiKit.text(gg, "%", px(panelW - 18), y, UiTheme.muted);
        }
    }
}
