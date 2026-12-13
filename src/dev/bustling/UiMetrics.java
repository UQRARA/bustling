package dev.bustling;

/**
 * Unified spatial, alignment, and safe-area tokens shared across all Bustling UI screens.
 *
 * <p>Preserves the dark-slate &amp; copper industrial aesthetic while eliminating inconsistent
 * per-screen magic padding values.</p>
 */
public final class UiMetrics {
    /** Outer safe margin kept between any panel and the Minecraft viewport edges. */
    public static final int OUTER_MARGIN = 6;
    /** Standard panel interior padding for refactored screens. */
    public static final int PAD = 8;
    /** Compact panel interior padding for tight/dense screens. */
    public static final int PAD_COMPACT = 6;
    /** Standard spacing between sibling groups, columns, or controls. */
    public static final int GAP = 6;
    /** Tight spacing between closely coupled controls (e.g. grid cells or split buttons). */
    public static final int GAP_TIGHT = 4;

    /** Header banner inset from the panel outer border. */
    public static final int BANNER_INSET = 3;
    /** Header banner height (excluding the 1px copper rule below it). */
    public static final int BANNER_H = 18;
    /** Total reserved header height from panel top to content start (inset + banner + rule). */
    public static final int HEADER_H = BANNER_INSET + BANNER_H + 1;
    /** Header tool button dimensions and spacing. */
    public static final int HEADER_BTN_W = 14;
    public static final int HEADER_BTN_H = 14;
    public static final int HEADER_BTN_GAP = 4;

    /** Standard control heights. */
    public static final int ROW_H = 18;
    public static final int ROW_H_COMPACT = 16;
    public static final int TAB_H = 16;

    /** Interior safe inset inside buttons, tabs, and rows. */
    public static final int CONTROL_INSET = 3;
    /** Standard scrollbar track width and gap from content. */
    public static final int SCROLLBAR_W = 3;
    public static final int SCROLLBAR_GAP = 3;

    /** Minimum screen-edge margin for floating popovers, context menus, and previews. */
    public static final int OVERLAY_MARGIN = 4;

    /** Keep space for the existing header tools and title at high GUI scales. */
    static int styleWidth(int room, int label) {
        int full = Math.max(30, label + 19);
        return room >= 2 * full + 72 ? full : room >= 74 ? 16 : 0;
    }

    private UiMetrics() {}
}
