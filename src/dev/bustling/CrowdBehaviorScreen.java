package dev.bustling;

import static dev.bustling.Texts.tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class CrowdBehaviorScreen extends UiScreen {
    private final Screen parent;
    CrowdBehaviorScreen(Screen parent) {
        super(tr("world.behavior"));
        this.parent = parent;
    }
    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int nominalWidth() { return 239; }
    @Override protected int nominalHeight() { return 91; }
    @Override protected int accentColor() { return 0x86b6d6; }
    @Override protected int titleIcon() { return UiIcons.WORLD_BEHAVIOR; }
    @Override protected void buildWidgets() {
        addRenderableWidget(new UiButton(px(11), py(31), panelW - 22, 19, tr("seat.title"), UiIcons.NAV_RIGHT,
                UiButton.Style.ROW, () -> minecraft.setScreen(new CrowdSeatScreen(this))));
        addRenderableWidget(new UiButton(px(11), py(55), panelW - 22, 19, tr("rain_gear.title"), UiIcons.NAV_RIGHT,
                UiButton.Style.ROW, () -> minecraft.setScreen(new RainGearScreen(this))));
    }
    @Override protected void drawContent(GuiGraphics gg, int x, int y, float tick) {}
}
