package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Two-step confirmation modal for Client Ragdoll Combat and Server Compute toggles. */
final class TwoStepConfirmScreen extends UiScreen {
    enum Mode {
        LOCAL_RAGDOLL("world.ragdoll", "world.ragdoll_step1_on", "world.ragdoll_perf_warn", "world.ragdoll_local_confirm", 0xffe8a962),
        RAGDOLL("world.ragdoll", "world.ragdoll_step1_on", "world.ragdoll_perf_warn", "world.ragdoll_step2_on", 0xffe8a962),
        SERVER_COMPUTE("world.server_compute", "world.server_compute_step1", "world.server_compute_perf_warn", "world.server_compute_step2", 0xffff7a6b);

        final String titleKey, step1Key, warnKey, step2Key;
        final int warnColor;

        Mode(String titleKey, String step1Key, String warnKey, String step2Key, int warnColor) {
            this.titleKey = titleKey;
            this.step1Key = step1Key;
            this.warnKey = warnKey;
            this.step2Key = step2Key;
            this.warnColor = warnColor;
        }
    }

    private final UiScreen owner;
    private final Mode mode;
    private final Runnable confirmed;
    private final UiScrollArea textScroll = new UiScrollArea(12);
    private int step = 1;
    private UiRect pipRect = UiRect.EMPTY;
    private UiRect messageCard = UiRect.EMPTY;
    private UiRect ruleRect = UiRect.EMPTY;

    TwoStepConfirmScreen(UiScreen owner, Mode mode, Runnable confirmed) {
        super(tr(mode.titleKey));
        this.owner = owner;
        this.mode = mode;
        this.confirmed = confirmed;
    }

    TwoStepConfirmScreen(UiScreen owner, boolean enabling, Runnable confirmed) {
        this(owner, Mode.RAGDOLL, confirmed);
    }

    @Override protected int nominalWidth() { return 272; }
    @Override protected int nominalHeight() { return 138; }
    @Override protected int accentColor() {
        return step == 2 ? (mode == Mode.SERVER_COMPUTE ? 0xe06058 : 0xe08a58) : owner.accentColor();
    }
    @Override protected int titleIcon() {
        return mode == Mode.SERVER_COMPUTE ? UiIcons.WORLD_CPU : UiIcons.WORLD_BEHAVIOR;
    }
    @Override protected String titleText() {
        return tr(step == 1 ? "world.ragdoll_step1_title" : "world.ragdoll_step2_title");
    }
    @Override protected Screen parentScreen() { return owner; }
    @Override protected boolean showHeaderBack() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean drawBackdrop() { return false; }
    @Override protected String headerCloseTip() { return tr("common.cancel"); }
    @Override protected void onHeaderClose() { onClose(); }

    @Override
    protected void buildWidgets() {
        UiRect area = bodyRect;
        pipRect = area.topSlice(4);
        area = area.trimTop(4, 4);

        UiRect footerRow = area.bottomSlice(UiMetrics.ROW_H);
        area = area.trimBottom(UiMetrics.ROW_H, 5);
        ruleRect = area.bottomSlice(2);
        messageCard = area.trimBottom(2, 4);
        textScroll.reset();

        if (step == 1) {
            int maxW = Math.min(footerRow.w(), 98 * 2 + UiMetrics.GAP);
            UiRect[] cols = footerRow.center(maxW, UiMetrics.ROW_H).columns(2, UiMetrics.GAP);
            addRenderableWidget(new UiButton(cols[0].x(), cols[0].y(), cols[0].w(), cols[0].h(),
                    tr("world.ragdoll_next"), UiIcons.UI_CHECK, UiButton.Style.BUTTON, () -> {
                        step = 2;
                        ToolSounds.step(true);
                        rebuildWidgets();
                    }).accent(accent));
            addRenderableWidget(new UiButton(cols[1].x(), cols[1].y(), cols[1].w(), cols[1].h(),
                    tr("common.cancel"), UiIcons.UI_CROSS, UiButton.Style.BUTTON, this::onClose).accent(accent));
        } else {
            int maxW = Math.min(footerRow.w(), 74 * 3 + 2 * UiMetrics.GAP);
            UiRect[] cols = footerRow.center(maxW, UiMetrics.ROW_H).columns(3, UiMetrics.GAP);
            addRenderableWidget(new UiButton(cols[0].x(), cols[0].y(), cols[0].w(), cols[0].h(),
                    tr("common.confirm"), UiIcons.UI_CHECK, UiButton.Style.BUTTON, this::finish).accent(accent));
            addRenderableWidget(new UiButton(cols[1].x(), cols[1].y(), cols[1].w(), cols[1].h(),
                    tr("common.back"), UiIcons.NAV_LEFT, UiButton.Style.BUTTON, () -> {
                        step = 1;
                        ToolSounds.step(false);
                        rebuildWidgets();
                    }).accent(accent));
            addRenderableWidget(new UiButton(cols[2].x(), cols[2].y(), cols[2].w(), cols[2].h(),
                    tr("common.cancel"), UiIcons.UI_CROSS, UiButton.Style.BUTTON, this::onClose).accent(accent));
        }
    }

    @Override
    public void onClose() {
        ToolSounds.step(false);
        minecraft.setScreen(owner);
    }

    private void finish() {
        ToolSounds.commit();
        minecraft.setScreen(owner);
        confirmed.run();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (textScroll.mouseScrolled(mouseX, mouseY, scrollY)) return true;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Step progress pips centered in pipRect
        int pipW = 26, pipGap = 6;
        int pipX = pipRect.centerX() - (pipW * 2 + pipGap) / 2;
        int pipY = pipRect.y() + 1;
        graphics.fill(pipX, pipY, pipX + pipW, pipY + 2, 0xff000000 | accent);
        graphics.fill(pipX + pipW + pipGap, pipY, pipX + pipW * 2 + pipGap, pipY + 2,
                step >= 2 ? (0xff000000 | accent) : 0x5574869e);

        // Recessed slate card with safe scrollable text area
        UiKit.sectionCard(graphics, messageCard, accent);
        UiRect inner = messageCard.inset(7, 5, 5, 5);
        String bodyKey = step == 1 ? mode.step1Key : mode.step2Key;
        int wrapW = Math.max(24, inner.w() - UiMetrics.SCROLLBAR_W - UiMetrics.SCROLLBAR_GAP);
        List<FormattedCharSequence> bodyLines = font.split(Component.literal(tr(bodyKey)), wrapW);
        List<FormattedCharSequence> warnLines = font.split(Component.literal(tr(mode.warnKey)), wrapW);
        int contentH = bodyLines.size() * 10 + 4 + warnLines.size() * 10;
        textScroll.configure(inner, contentH);

        try (var clip = UiScissor.push(graphics, textScroll.contentRect())) {
            int textY = inner.y() - textScroll.scroll();
            for (FormattedCharSequence line : bodyLines) {
                graphics.drawString(font, line, inner.x(), textY, UiTheme.muted, false);
                textY += 10;
            }
            textY += 4;
            for (FormattedCharSequence line : warnLines) {
                graphics.drawString(font, line, inner.x(), textY, mode.warnColor, false);
                textY += 10;
            }
        }
        textScroll.drawChrome(graphics, accent);
        UiKit.rule(graphics, ruleRect.x(), ruleRect.y(), ruleRect.w());
    }
}
