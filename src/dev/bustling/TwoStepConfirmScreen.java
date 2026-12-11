package dev.bustling;

import static dev.bustling.Texts.tr;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Two-step confirmation modal for Client Ragdoll Combat and Server Compute toggles. */
final class TwoStepConfirmScreen extends Screen {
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

    private static final int PANEL_WIDTH = 262;
    private static final int PANEL_HEIGHT = 128;
    private final UiScreen owner;
    private final Mode mode;
    private final Runnable confirmed;
    private int step = 1;
    private int left, top, panelWidth, accent;

    TwoStepConfirmScreen(UiScreen owner, Mode mode, Runnable confirmed) {
        super(Component.literal(tr(mode.titleKey)));
        this.owner = owner;
        this.mode = mode;
        this.confirmed = confirmed;
    }

    TwoStepConfirmScreen(UiScreen owner, boolean enabling, Runnable confirmed) {
        this(owner, Mode.RAGDOLL, confirmed);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(PANEL_WIDTH, width - 12);
        left = (width - panelWidth) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        accent = step == 2 ? (mode == Mode.SERVER_COMPUTE ? 0xe06058 : 0xe08a58) : owner.accentColor();

        UiButton close = new UiButton(left + panelWidth - 20, top + 5, 14, 14, "", UiIcons.ACT_CLOSE,
                UiButton.Style.BUTTON, true, false, this::onClose);
        addRenderableWidget(close.accent(accent).tip(tr("common.cancel")));

        int y = top + PANEL_HEIGHT - 25;
        int gap = 6;
        if (step == 1) {
            int bw = Math.min(98, (panelWidth - 24 - gap) / 2);
            int cx = left + panelWidth / 2;
            addRenderableWidget(new UiButton(cx - gap / 2 - bw, y, bw, 18,
                    tr("world.ragdoll_next"), UiIcons.UI_CHECK, UiButton.Style.BUTTON, () -> {
                        step = 2;
                        ToolSounds.step(true);
                        rebuildWidgets();
                    }).accent(accent));
            addRenderableWidget(new UiButton(cx + gap / 2, y, bw, 18,
                    tr("common.cancel"), UiIcons.UI_CROSS, UiButton.Style.BUTTON, this::onClose).accent(accent));
        } else {
            int bw = Math.min(70, (panelWidth - 24 - 2 * gap) / 3);
            int startX = left + (panelWidth - (bw * 3 + gap * 2)) / 2;
            addRenderableWidget(new UiButton(startX, y, bw, 18,
                    tr("common.confirm"), UiIcons.UI_CHECK, UiButton.Style.BUTTON, this::finish).accent(accent));
            addRenderableWidget(new UiButton(startX + bw + gap, y, bw, 18,
                    tr("common.back"), UiIcons.NAV_LEFT, UiButton.Style.BUTTON, () -> {
                        step = 1;
                        ToolSounds.step(false);
                        rebuildWidgets();
                    }).accent(accent));
            addRenderableWidget(new UiButton(startX + (bw + gap) * 2, y, bw, 18,
                    tr("common.cancel"), UiIcons.UI_CROSS, UiButton.Style.BUTTON, this::onClose).accent(accent));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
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
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        UiKit.panel(graphics, left, top, panelWidth, PANEL_HEIGHT);
        UiKit.banner(graphics, left + 3, top + 3, panelWidth - 6, accent);
        UiKit.icon(graphics, mode == Mode.SERVER_COMPUTE ? UiIcons.WORLD_CPU : UiIcons.WORLD_BEHAVIOR, left + 8, top + 6, accent);

        String titleKey = step == 1 ? "world.ragdoll_step1_title" : "world.ragdoll_step2_title";
        String title = UiKit.ellipsis(font, tr(titleKey), panelWidth - 48);
        UiKit.textCenter(graphics, title, left + panelWidth / 2, top + 8, UiTheme.text);

        int pipW = 24;
        int pipGap = 6;
        int pipX = left + (panelWidth - (pipW * 2 + pipGap)) / 2;
        int pipY = top + 25;
        graphics.fill(pipX, pipY, pipX + pipW, pipY + 2, 0xff000000 | accent);
        graphics.fill(pipX + pipW + pipGap, pipY, pipX + pipW * 2 + pipGap, pipY + 2,
                step >= 2 ? (0xff000000 | accent) : 0x5574869e);

        String bodyKey = step == 1 ? mode.step1Key : mode.step2Key;
        int textY = top + 33;
        for (FormattedCharSequence line : font.split(Component.literal(tr(bodyKey)), panelWidth - 24)) {
            graphics.drawString(font, line, left + 12, textY, UiTheme.muted, false);
            textY += 10;
        }
        textY += 2;
        for (FormattedCharSequence line : font.split(Component.literal(tr(mode.warnKey)), panelWidth - 24)) {
            graphics.drawString(font, line, left + 12, textY, mode.warnColor, false);
            textY += 10;
        }
        UiKit.rule(graphics, left + 10, top + PANEL_HEIGHT - 30, panelWidth - 20);
        for (Renderable widget : renderables) widget.render(graphics, mouseX, mouseY, partialTick);
    }
}
