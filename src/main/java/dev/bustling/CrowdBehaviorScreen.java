package dev.bustling;

import static dev.bustling.Texts.tr;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class CrowdBehaviorScreen extends UiScreen {
    private final Screen parent;
    private UiRect cardRect = UiRect.EMPTY;

    CrowdBehaviorScreen(Screen parent) {
        super(tr("world.behavior"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int nominalWidth() { return 244; }
    @Override protected int nominalHeight() { return 96; }
    @Override protected int accentColor() { return 0x86b6d6; }
    @Override protected int titleIcon() { return UiIcons.WORLD_BEHAVIOR; }

    @Override
    protected void buildWidgets() {
        cardRect = bodyRect;
        UiRect inner = cardRect.inset(UiMetrics.GAP, UiMetrics.GAP_TIGHT);
        int rowH = Math.min(UiMetrics.ROW_H, Math.max(12, (inner.h() - UiMetrics.GAP_TIGHT) / 2));
        UiRect group = inner.center(inner.w(), rowH * 2 + UiMetrics.GAP_TIGHT);
        UiRect[] rows = group.rows(2, UiMetrics.GAP_TIGHT);
        var seatButton = addRenderableWidget(new UiButton(rows[0].x(), rows[0].y(), rows[0].w(), rows[0].h(),
                tr("seat.title"), UiIcons.NAV_RIGHT, UiButton.Style.ROW,
                () -> minecraft.setScreen(new CrowdSeatScreen(this))).accent(accent));
        seatButton.lock(ClientBehavior.locked(), tr("world.behavior_permission"));
        addRenderableWidget(new UiButton(rows[1].x(), rows[1].y(), rows[1].w(), rows[1].h(),
                tr("rain_gear.title"), UiIcons.NAV_RIGHT, UiButton.Style.ROW,
                () -> minecraft.setScreen(new RainGearScreen(this))).accent(accent));
    }

    @Override
    protected void drawContent(GuiGraphics gg, int x, int y, float tick) {
        UiKit.sectionCard(gg, cardRect, accent);
    }
}
