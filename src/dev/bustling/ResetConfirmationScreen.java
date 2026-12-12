package dev.bustling;

import static dev.bustling.Texts.tr;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/** Unified confirmation modal built on UiScreen for consistent chrome, title safe-box, and viewport clamping. */
final class ResetConfirmationScreen extends UiScreen {
    private final UiScreen owner;
    private final Runnable confirmed;

    ResetConfirmationScreen(UiScreen owner, String action, Runnable confirmed) {
        super(tr("common.ask", action));
        this.owner = owner;
        this.confirmed = confirmed;
    }

    boolean isForWorldSettings() {
        return owner instanceof WorldScreen;
    }

    @Override protected int nominalWidth() { return 220; }
    @Override protected int nominalHeight() { return 60; }
    @Override protected int accentColor() { return owner.accentColor(); }
    @Override protected int titleIcon() { return UiIcons.ACT_RESET; }
    @Override protected Screen parentScreen() { return owner; }
    @Override protected boolean showHeaderBack() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean drawBackdrop() { return false; }

    @Override
    protected void buildWidgets() {
        int maxPairW = Math.min(bodyRect.w(), 78 * 2 + UiMetrics.GAP);
        UiRect row = bodyRect.center(maxPairW, UiMetrics.ROW_H);
        UiRect[] cols = row.columns(2, UiMetrics.GAP);
        addRenderableWidget(new UiButton(cols[0].x(), cols[0].y(), cols[0].w(), cols[0].h(),
                tr("common.confirm"), UiIcons.UI_CHECK, UiButton.Style.BUTTON, this::confirm).accent(accent));
        addRenderableWidget(new UiButton(cols[1].x(), cols[1].y(), cols[1].w(), cols[1].h(),
                tr("common.cancel"), UiIcons.UI_CROSS, UiButton.Style.BUTTON, this::onClose).accent(accent));
    }

    private void confirm() {
        minecraft.setScreen(owner);
        confirmed.run();
    }

    @Override
    protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }
}
