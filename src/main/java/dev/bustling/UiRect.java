package dev.bustling;

/**
 * Immutable integer layout rectangle with deterministic slicing, alignment,
 * safe-area intersection, and popover clamping.
 *
 * <p>Kept free of Minecraft client types so layout geometry can be verified offline.</p>
 */
public record UiRect(int x, int y, int w, int h) {
    public static final UiRect EMPTY = new UiRect(0, 0, 0, 0);

    public UiRect {
        w = Math.max(0, w);
        h = Math.max(0, h);
    }

    public static UiRect of(int x, int y, int w, int h) {
        return new UiRect(x, y, w, h);
    }

    public static UiRect fromBounds(int x0, int y0, int x1, int y1) {
        return new UiRect(x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0));
    }

    public int right() { return x + w; }
    public int bottom() { return y + h; }
    public int centerX() { return x + w / 2; }
    public int centerY() { return y + h / 2; }
    public boolean isEmpty() { return w <= 0 || h <= 0; }

    public boolean contains(double mx, double my) {
        return !isEmpty() && mx >= x && mx < right() && my >= y && my < bottom();
    }

    public UiRect inset(int all) {
        return inset(all, all, all, all);
    }

    public UiRect inset(int horizontal, int vertical) {
        return inset(horizontal, vertical, horizontal, vertical);
    }

    public UiRect inset(int left, int top, int right, int bottom) {
        int nx = x + left;
        int ny = y + top;
        int nw = Math.max(0, w - left - right);
        int nh = Math.max(0, h - top - bottom);
        return new UiRect(nx, ny, nw, nh);
    }

    public UiRect translate(int dx, int dy) {
        return new UiRect(x + dx, y + dy, w, h);
    }

    /** Returns the top band of height {@code height} (clamped to this rect). */
    public UiRect topSlice(int height) {
        return new UiRect(x, y, w, Math.min(h, Math.max(0, height)));
    }

    /** Returns the remainder below a top band of height {@code height} plus {@code gap}. */
    public UiRect trimTop(int height, int gap) {
        int cut = Math.min(h, Math.max(0, height) + Math.max(0, gap));
        return new UiRect(x, y + cut, w, h - cut);
    }

    /** Returns the bottom band of height {@code height} (clamped to this rect). */
    public UiRect bottomSlice(int height) {
        int take = Math.min(h, Math.max(0, height));
        return new UiRect(x, y + h - take, w, take);
    }

    /** Returns the remainder above a bottom band of height {@code height} plus {@code gap}. */
    public UiRect trimBottom(int height, int gap) {
        int cut = Math.min(h, Math.max(0, height) + Math.max(0, gap));
        return new UiRect(x, y, w, h - cut);
    }

    /** Returns the left band of width {@code width} (clamped to this rect). */
    public UiRect leftSlice(int width) {
        return new UiRect(x, y, Math.min(w, Math.max(0, width)), h);
    }

    /** Returns the remainder to the right of a left band of width {@code width} plus {@code gap}. */
    public UiRect trimLeft(int width, int gap) {
        int cut = Math.min(w, Math.max(0, width) + Math.max(0, gap));
        return new UiRect(x + cut, y, w - cut, h);
    }

    /** Returns the right band of width {@code width} (clamped to this rect). */
    public UiRect rightSlice(int width) {
        int take = Math.min(w, Math.max(0, width));
        return new UiRect(x + w - take, y, take, h);
    }

    /** Returns the remainder to the left of a right band of width {@code width} plus {@code gap}. */
    public UiRect trimRight(int width, int gap) {
        int cut = Math.min(w, Math.max(0, width) + Math.max(0, gap));
        return new UiRect(x, y, w - cut, h);
    }

    /** Splits horizontally into {@code count} evenly distributed columns with {@code gap} between them. */
    public UiRect[] columns(int count, int gap) {
        if (count <= 0) return new UiRect[0];
        int safeGap = Math.max(0, gap);
        int usable = Math.max(0, w - safeGap * (count - 1));
        int base = usable / count;
        int rem = usable % count;
        UiRect[] result = new UiRect[count];
        int cx = x;
        for (int i = 0; i < count; i++) {
            int cw = base + (i < rem ? 1 : 0);
            result[i] = new UiRect(cx, y, cw, h);
            cx += cw + safeGap;
        }
        return result;
    }

    /** Splits vertically into {@code count} evenly distributed rows with {@code gap} between them. */
    public UiRect[] rows(int count, int gap) {
        if (count <= 0) return new UiRect[0];
        int safeGap = Math.max(0, gap);
        int usable = Math.max(0, h - safeGap * (count - 1));
        int base = usable / count;
        int rem = usable % count;
        UiRect[] result = new UiRect[count];
        int cy = y;
        for (int i = 0; i < count; i++) {
            int ch = base + (i < rem ? 1 : 0);
            result[i] = new UiRect(x, cy, w, ch);
            cy += ch + safeGap;
        }
        return result;
    }

    /** Centers a child rectangle of size {@code (childW, childH)} inside this rect (clamped to this rect). */
    public UiRect center(int childW, int childH) {
        int cw = Math.min(w, Math.max(0, childW));
        int ch = Math.min(h, Math.max(0, childH));
        return new UiRect(x + (w - cw) / 2, y + (h - ch) / 2, cw, ch);
    }

    /** Exact geometric intersection used for nested scissor safe-areas. */
    public UiRect intersect(UiRect other) {
        if (other == null || isEmpty() || other.isEmpty()) return EMPTY;
        int nx0 = Math.max(x, other.x);
        int ny0 = Math.max(y, other.y);
        int nx1 = Math.min(right(), other.right());
        int ny1 = Math.min(bottom(), other.bottom());
        return fromBounds(nx0, ny0, nx1, ny1);
    }

    /** Clamps this rectangle's position (and size if oversized) to stay completely inside {@code bounds}. */
    public UiRect clampInside(UiRect bounds) {
        if (bounds == null || bounds.isEmpty()) return EMPTY;
        int cw = Math.min(w, bounds.w);
        int ch = Math.min(h, bounds.h);
        int cx = ForgeJdk.clamp(x, bounds.x, bounds.right() - cw);
        int cy = ForgeJdk.clamp(y, bounds.y, bounds.bottom() - ch);
        return new UiRect(cx, cy, cw, ch);
    }

    /**
     * Fits a panel of nominal size inside a viewport while respecting asymmetric outer safe margins
     * (for screens with external chrome such as WorldScreen's side gears and lever).
     */
    public static UiRect fitCentered(int nominalW, int nominalH, int viewW, int viewH,
                                     int marginLeft, int marginTop, int marginRight, int marginBottom) {
        int maxW = Math.max(0, viewW - marginLeft - marginRight);
        int maxH = Math.max(0, viewH - marginTop - marginBottom);
        int pw = Math.min(Math.max(0, nominalW), maxW);
        int ph = Math.min(Math.max(0, nominalH), maxH);
        int lx = marginLeft + (maxW - pw) / 2;
        int ty = marginTop + (maxH - ph) / 2;
        return new UiRect(lx, ty, pw, ph);
    }

    /**
     * Places a floating popover/dropdown near an anchor, preferring below (or right for cursor popups),
     * automatically flipping when out of space and clamping strictly inside {@code safeViewport}.
     */
    public static UiRect placeDropdown(UiRect anchor, int popW, int popH, int gap, UiRect safeViewport) {
        int cw = Math.min(Math.max(0, popW), safeViewport.w);
        int ch = Math.min(Math.max(0, popH), safeViewport.h);
        int belowY = anchor.bottom() + gap;
        int aboveY = anchor.y() - gap - ch;
        int y = (belowY + ch <= safeViewport.bottom()) ? belowY
                : (aboveY >= safeViewport.y() ? aboveY : ForgeJdk.clamp(belowY, safeViewport.y(), safeViewport.bottom() - ch));
        int x = ForgeJdk.clamp(anchor.x(), safeViewport.x(), safeViewport.right() - cw);
        return new UiRect(x, y, cw, ch);
    }

    /**
     * Places a cursor-anchored floating box (e.g. model preview tooltip or context menu)
     * with automatic horizontal/vertical flip inside {@code safeViewport}.
     */
    public static UiRect placeNearCursor(int cursorX, int cursorY, int popW, int popH, int gap, UiRect safeViewport) {
        int cw = Math.min(Math.max(0, popW), safeViewport.w);
        int ch = Math.min(Math.max(0, popH), safeViewport.h);
        int x = (cursorX + gap + cw <= safeViewport.right()) ? cursorX + gap : cursorX - gap - cw;
        int y = (cursorY + gap + ch <= safeViewport.bottom()) ? cursorY + gap : cursorY - gap - ch;
        x = ForgeJdk.clamp(x, safeViewport.x(), safeViewport.right() - cw);
        y = ForgeJdk.clamp(y, safeViewport.y(), safeViewport.bottom() - ch);
        return new UiRect(x, y, cw, ch);
    }
}
