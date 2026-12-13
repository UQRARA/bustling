package dev.bustling;

/**
 * Offline geometric & safe-area regression checks for UiRect, UiMetrics, and UiScrollArea.
 * Runs without a Minecraft runtime to guard layout invariants across viewports.
 */
public final class UiLayoutRegression {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        testStyleSelector();
        testViewportFit();
        testAsymmetricOuterMargins();
        testSlicingAndColumns();
        testNestedIntersection();
        testPopoverClamping();
        testScrollAreaMath();
        System.out.println("UiLayoutRegression passed.");
    }

    private static void testStyleSelector() {
        for (int label : new int[]{18, 25, 80}) {
            int full = label + 19;
            int enough = 2 * full + 72;
            check(UiMetrics.styleWidth(enough, label) == full, "missing full style labels");
            check(UiMetrics.styleWidth(enough - 1, label) == 16, "compact style selector");
            check(UiMetrics.styleWidth(74, label) == 16, "icon width");
            check(UiMetrics.styleWidth(73, label) == 0, "avoid header overlap");
        }
    }

    private static void testViewportFit() {
        // Normal viewport: nominal 336x216 fits cleanly with 6px margin
        UiRect normal = UiRect.fitCentered(336, 216, 640, 360, 6, 6, 6, 6);
        check(normal.w() == 336 && normal.h() == 216, "normal size mismatch: " + normal);
        check(normal.x() == 152 && normal.y() == 72, "normal center mismatch: " + normal);

        // Tiny viewport: clamped to view - 12 on both axes
        UiRect tiny = UiRect.fitCentered(336, 216, 320, 200, 6, 6, 6, 6);
        check(tiny.w() == 308 && tiny.h() == 188, "tiny clamp mismatch: " + tiny);
        check(tiny.x() == 6 && tiny.y() == 6, "tiny origin mismatch: " + tiny);
        check(tiny.right() <= 314 && tiny.bottom() <= 194, "tiny exceeded outer safe area");

        // Modal previously unclamped height (e.g. TwoStepConfirmScreen 272x138 on 240x120)
        UiRect modal = UiRect.fitCentered(272, 138, 240, 120, 6, 6, 6, 6);
        check(modal.w() == 228 && modal.h() == 108, "modal clamp mismatch: " + modal);
    }

    private static void testAsymmetricOuterMargins() {
        // WorldScreen-style outer chrome: 20px left (gears) + 22px right (lever)
        UiRect panel = UiRect.fitCentered(336, 216, 360, 240, 20, 6, 22, 6);
        check(panel.x() >= 20, "left gear margin violated: " + panel);
        check(panel.right() <= 360 - 22, "right lever margin violated: " + panel);
        check(panel.w() == 318, "asymmetric width mismatch: " + panel);
    }

    private static void testSlicingAndColumns() {
        UiRect body = UiRect.of(10, 30, 320, 180);
        UiRect header = body.topSlice(16);
        UiRect rest = body.trimTop(16, 6);
        check(header.bottom() + 6 == rest.y(), "top slice gap mismatch");
        check(rest.bottom() == body.bottom(), "top trim bottom mismatch");

        UiRect footer = rest.bottomSlice(18);
        UiRect middle = rest.trimBottom(18, 6);
        check(middle.bottom() + 6 == footer.y(), "bottom slice gap mismatch");
        check(footer.bottom() == body.bottom(), "footer bottom mismatch");

        UiRect[] cols = middle.columns(3, 6);
        check(cols.length == 3, "col count");
        check(cols[0].x() == middle.x(), "col 0 start");
        check(cols[2].right() == middle.right(), "col 2 end exact fill");
        check(cols[0].right() + 6 == cols[1].x() && cols[1].right() + 6 == cols[2].x(), "col gaps exact");

        UiRect[] rows = middle.rows(5, 4);
        check(rows.length == 5, "row count");
        check(rows[0].y() == middle.y() && rows[4].bottom() == middle.bottom(), "row span exact");
        for (int i = 0; i < 4; i++) {
            check(rows[i].bottom() + 4 == rows[i + 1].y(), "row overlap or gap drift at " + i);
        }
    }

    private static void testNestedIntersection() {
        UiRect outer = UiRect.of(10, 10, 100, 100);
        UiRect inner = UiRect.of(80, 80, 60, 60);
        UiRect inter = outer.intersect(inner);
        check(inter.equals(UiRect.of(80, 80, 30, 30)), "intersection mismatch: " + inter);

        UiRect disjoint = outer.intersect(UiRect.of(200, 200, 20, 20));
        check(disjoint.isEmpty(), "disjoint should be empty: " + disjoint);
    }

    private static void testPopoverClamping() {
        UiRect safe = UiRect.of(4, 4, 312, 232);
        // Anchor near bottom-right should flip above and clamp horizontally
        UiRect anchor = UiRect.of(240, 210, 70, 16);
        UiRect drop = UiRect.placeDropdown(anchor, 120, 80, 2, safe);
        check(drop.bottom() <= anchor.y(), "dropdown should flip above anchor: " + drop);
        check(drop.x() >= safe.x() && drop.right() <= safe.right(), "dropdown horizontal clamp: " + drop);
        check(drop.y() >= safe.y() && drop.bottom() <= safe.bottom(), "dropdown vertical clamp: " + drop);

        UiRect tip = UiRect.placeNearCursor(310, 230, 104, 111, 10, safe);
        check(tip.x() >= safe.x() && tip.right() <= safe.right(), "cursor popup horizontal clamp: " + tip);
        check(tip.y() >= safe.y() && tip.bottom() <= safe.bottom(), "cursor popup vertical clamp: " + tip);
    }

    private static void testScrollAreaMath() {
        UiScrollArea area = new UiScrollArea(10);
        UiRect vp = UiRect.of(10, 20, 100, 50);
        area.configure(vp, 120);
        check(area.scrollable(), "should be scrollable");
        check(area.maxScroll() == 70, "maxScroll mismatch: " + area.maxScroll());
        check(area.contentRect().w() == 100 - UiMetrics.SCROLLBAR_W - UiMetrics.SCROLLBAR_GAP, "content width reserve");
        check(area.mouseScrolled(20, 30, -1), "scroll down inside viewport");
        check(area.scroll() == 10, "scroll offset after wheel: " + area.scroll());
        check(!area.mouseScrolled(0, 0, -1), "scroll outside viewport must be ignored");
        area.setScroll(999);
        check(area.scroll() == 70, "scroll upper clamp");
        area.configure(vp, 30);
        check(!area.scrollable() && area.scroll() == 0, "shrinking content resets scroll");
    }
}
