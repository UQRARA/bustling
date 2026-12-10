package dev.bustling;

import static dev.bustling.Texts.tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class UmbrellaScreen extends UiScreen {
    private final Screen parent;
    private boolean palette;
    UmbrellaScreen(Screen parent) { super(tr("umbrella.title")); this.parent = parent; }
    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int nominalWidth() { return 239; }
    @Override protected int nominalHeight() { return palette ? 157 : 100; }
    @Override protected int accentColor() { return 0x86b6d6; }
    @Override protected void buildWidgets() {
        addRenderableWidget(new UiValue(px(panelW - 81), py(31), 69, 17, 0, 100, 5,
                () -> UmbrellaStyle.percent, v -> { UmbrellaStyle.percent = (int)v; WorldSystem.save(); }, 0, true));
        addRenderableWidget(new UiButton(px(11), py(60), panelW - 22, 18, tr("umbrella.standard"),
                palette ? UiIcons.NAV_LEFT : UiIcons.NAV_RIGHT, UiButton.Style.ROW,
                () -> { palette = !palette; rebuildWidgets(); }).accent(accent).setSelected(palette));
        if (!palette) return;
        int width = (panelW - 25) / 2;
        for (var color : UmbrellaStyle.Color.values()) {
            var button = new UiButton(px(11 + color.ordinal() % 2 * (width + 3)), py(82 + color.ordinal() / 2 * 20),
                    width, 18, tr("umbrella." + color.key()), -1, UiButton.Style.BUTTON, false, true,
                    () -> {
                        if (!UmbrellaStyle.colors.remove(color)) UmbrellaStyle.colors.add(color);
                        WorldSystem.save();
                        rebuildWidgets();
                    });
            addRenderableWidget(button.accent(color.rgb).setSelected(UmbrellaStyle.colors.contains(color)));
        }
    }
    @Override protected void drawContent(GuiGraphics gg, int x, int y, float tick) {
        UiKit.text(gg, tr("umbrella.chance"), px(11), py(36), UiTheme.text);
    }
}
