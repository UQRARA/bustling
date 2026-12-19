package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Unified vertical scroll state, scrollbar renderer, and overflow fade indicator.
 *
 * <p>Keeps geometry math pure and deterministic while visually matching Bustling's
 * dark-slate &amp; copper industrial aesthetic.</p>
 */
public final class UiScrollArea {
    private UiRect viewport = UiRect.EMPTY;
    private int contentHeight;
    private int scroll;
    private int step = 14;

    public UiScrollArea() {}

    public UiScrollArea(int step) {
        this.step = Math.max(1, step);
    }

    public void configure(UiRect viewport, int contentHeight) {
        this.viewport = viewport == null ? UiRect.EMPTY : viewport;
        this.contentHeight = Math.max(0, contentHeight);
        clamp();
    }

    public void setStep(int step) {
        this.step = Math.max(1, step);
    }

    public UiRect viewport() { return viewport; }
    public int contentHeight() { return contentHeight; }
    public int scroll() { return scroll; }

    public int maxScroll() {
        return Math.max(0, contentHeight - viewport.h());
    }

    public boolean scrollable() {
        return maxScroll() > 0;
    }

    public void clamp() {
        scroll = ForgeJdk.clamp(scroll, 0, maxScroll());
    }

    public void reset() {
        scroll = 0;
    }

    public void setScroll(int value) {
        scroll = ForgeJdk.clamp(value, 0, maxScroll());
    }

    /** Returns the content area width after reserving space for the scrollbar when needed. */
    public UiRect contentRect() {
        if (!scrollable()) return viewport;
        return viewport.trimRight(UiMetrics.SCROLLBAR_W, UiMetrics.SCROLLBAR_GAP);
    }

    /** Handles vertical mouse wheel input if the cursor is inside the viewport. */
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (!scrollable() || scrollY == 0 || !viewport.contains(mouseX, mouseY)) return false;
        int next = ForgeJdk.clamp(scroll - (int) Math.round(Math.signum(scrollY) * step), 0, maxScroll());
        if (next == scroll) return false;
        scroll = next;
        return true;
    }

    /** Draws subtle top/bottom overflow shadow cues and the right-edge scrollbar track &amp; thumb. */
    public void drawChrome(GuiGraphics gg, int accent) {
        if (!scrollable() || viewport.isEmpty()) return;
        // Subtle top/bottom fade bars to signal more content off-screen
        if (scroll > 0) {
            UiKit.fillA(gg, viewport.x(), viewport.y(), viewport.w() - UiMetrics.SCROLLBAR_W - 1, 2, UiTheme.shade, 140);
            UiKit.fillA(gg, viewport.x(), viewport.y() + 2, viewport.w() - UiMetrics.SCROLLBAR_W - 1, 1, UiTheme.shade, 65);
        }
        if (scroll < maxScroll()) {
            UiKit.fillA(gg, viewport.x(), viewport.bottom() - 2, viewport.w() - UiMetrics.SCROLLBAR_W - 1, 2, UiTheme.shade, 140);
            UiKit.fillA(gg, viewport.x(), viewport.bottom() - 3, viewport.w() - UiMetrics.SCROLLBAR_W - 1, 1, UiTheme.shade, 65);
        }
        // Track + beveled thumb
        int trackX = viewport.right() - UiMetrics.SCROLLBAR_W;
        int trackY = viewport.y() + 1;
        int trackH = Math.max(1, viewport.h() - 2);
        UiKit.fillA(gg, trackX, trackY, UiMetrics.SCROLLBAR_W, trackH, UiTheme.shade, 175);
        int thumbH = Math.min(trackH, Math.max(10, trackH * viewport.h() / Math.max(1, contentHeight)));
        int thumbY = trackY + (int) ((long) (trackH - thumbH) * scroll / Math.max(1, maxScroll()));
        UiKit.fillA(gg, trackX, thumbY, UiMetrics.SCROLLBAR_W, thumbH, accent, 210);
        UiKit.fillA(gg, trackX, thumbY, UiMetrics.SCROLLBAR_W, 1, UiTheme.bevel, 140);
    }
}
