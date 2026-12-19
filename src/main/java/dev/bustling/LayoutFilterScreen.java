package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.EnumMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class LayoutFilterScreen extends UiScreen {
    private final Screen parent;
    private final EnumMap<LayoutFilter.Kind, UiButton> buttons = new EnumMap<>(LayoutFilter.Kind.class);
    private UiRect hintRect = UiRect.EMPTY;
    private UiRect cardRect = UiRect.EMPTY;

    LayoutFilterScreen(Screen parent) {
        super(tr("filter.title"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int accentColor() { return 0x86b6d6; }
    @Override protected int titleIcon() { return UiIcons.LAYERS; }
    @Override protected boolean hasSettingsShortcut() { return false; }

    @Override
    protected void resetDefaults() {
        LayoutFilter.reset();
        WorldSystem.save();
    }

    @Override
    protected void buildWidgets() {
        buttons.clear();
        UiRect area = bodyRect;
        if (area.h() >= 116) {
            hintRect = area.topSlice(13);
            area = area.trimTop(13, UiMetrics.GAP_TIGHT);
        } else {
            hintRect = UiRect.EMPTY;
        }
        cardRect = area;

        var kinds = LayoutFilter.Kind.values();
        UiRect inner = cardRect.inset(UiMetrics.GAP, UiMetrics.GAP);
        int gap = inner.h() >= 96 ? UiMetrics.GAP : UiMetrics.GAP_TIGHT;
        int rowH = ForgeJdk.clamp((inner.h() - gap * (kinds.length - 1)) / kinds.length, 13, 20);
        int span = rowH * kinds.length + gap * (kinds.length - 1);
        UiRect[] rows = inner.center(inner.w(), span).rows(kinds.length, gap);

        for (var kind : kinds) {
            UiRect r = rows[kind.ordinal()];
            var button = new UiButton(r.x(), r.y(), r.w(), r.h(), tr(kind.label),
                    kind.icon, UiButton.Style.ROW, false, true, () -> LayoutFilter.toggle(kind)).accent(accent);
            buttons.put(kind, addRenderableWidget(button));
        }
    }

    @Override
    protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float frame) {
        int shownCount = 0;
        for (var entry : buttons.entrySet()) {
            boolean shown = LayoutFilter.shows(entry.getKey());
            entry.getValue().setSelected(shown);
            if (shown) shownCount++;
        }
        if (!hintRect.isEmpty()) {
            int badgeW = UiKit.badge(graphics, font, hintRect.right(), hintRect.y() + 1,
                    shownCount + "/" + LayoutFilter.Kind.values().length, accent);
            int maxTextW = Math.max(0, hintRect.w() - badgeW - UiMetrics.GAP);
            UiKit.text(graphics, UiKit.ellipsis(font, tr("filter.detail"), maxTextW),
                    hintRect.x(), hintRect.y() + 2, UiTheme.muted);
        }
        UiKit.sectionCard(graphics, cardRect, accent);
    }
}
