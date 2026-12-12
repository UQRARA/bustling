package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

final class RainGearScreen extends UiScreen {
    private static final int VALUE_W = 62;
    private static final int SUFFIX_W = 10;

    private record ScrollEntry(AbstractWidget widget, int baseY, int customAccent) {}

    private final Screen parent;
    private final UiScrollArea scrollArea = new UiScrollArea(16);
    private final List<ScrollEntry> scrollWidgets = new ArrayList<>();
    private RainGearItem selected;
    private UiRect chanceCard = UiRect.EMPTY;
    private UiRect ruleRect = UiRect.EMPTY;
    private UiRect listRect = UiRect.EMPTY;
    private UiRect paletteBaseRect = UiRect.EMPTY;

    RainGearScreen(Screen parent) {
        super(tr("rain_gear.title"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int nominalWidth() { return 252; }
    @Override protected int nominalHeight() {
        return Math.min(208, 92 + 22 * RainGearItem.values().length + (selected == null ? 0 : 66));
    }
    @Override protected int accentColor() { return 0x86b6d6; }
    @Override protected int titleIcon() { return UiIcons.WORLD_BEHAVIOR; }

    @Override
    protected void buildWidgets() {
        scrollWidgets.clear();
        paletteBaseRect = UiRect.EMPTY;

        UiRect area = bodyRect;
        chanceCard = area.topSlice(24);
        area = area.trimTop(24, 4);
        ruleRect = area.topSlice(2);
        listRect = area.trimTop(2, 4);

        UiRect chanceInner = chanceCard.inset(UiMetrics.GAP, 3);
        int valH = Math.min(17, Math.max(12, chanceInner.h()));
        int valY = chanceInner.y() + (chanceInner.h() - valH) / 2;
        addRenderableWidget(new UiValue(chanceInner.right() - SUFFIX_W - VALUE_W, valY, VALUE_W, valH, 0, 100, 5,
                () -> UmbrellaStyle.percent,
                v -> {
                    UmbrellaStyle.percent = (int) v;
                    WorldSystem.save();
                }, 0, true));

        // First compute total content height to know if scrollbar width must be reserved
        int contentH = computeListHeight();
        scrollArea.configure(listRect, contentH);
        UiRect content = scrollArea.contentRect();

        int y = content.y();
        for (var item : RainGearItem.values()) {
            UiButton rowBtn = new UiButton(content.x(), y, content.w(), UiMetrics.ROW_H, item.nameText(),
                    selected == item ? UiIcons.NAV_LEFT : UiIcons.NAV_RIGHT, UiButton.Style.ROW,
                    () -> {
                        selected = selected == item ? null : item;
                        rebuildWidgets();
                    }).accent(accent).setSelected(selected == item);
            addScrollWidget(rowBtn, y, -1);
            y += UiMetrics.ROW_H + 3;
            if (selected == item) {
                int colors = UmbrellaStyle.Color.values().length;
                int paletteRows = (colors + 1) / 2;
                int paletteH = paletteRows * 18 + Math.max(0, paletteRows - 1) * 3 + 8;
                paletteBaseRect = UiRect.of(content.x() + 4, y, Math.max(0, content.w() - 4), paletteH);
                UiRect palInner = paletteBaseRect.inset(5, 4);
                UiRect[] palCols = palInner.columns(2, 4);
                for (var color : UmbrellaStyle.Color.values()) {
                    int col = color.ordinal() % 2;
                    int row = color.ordinal() / 2;
                    int by = palInner.y() + row * 21;
                    UiButton btn = new UiButton(palCols[col].x(), by, palCols[col].w(), 18,
                            tr("umbrella." + color.key()), -1, UiButton.Style.BUTTON, false, true,
                            () -> {
                                if (!UmbrellaStyle.colors.remove(color)) UmbrellaStyle.colors.add(color);
                                WorldSystem.save();
                                rebuildWidgets();
                            }).accent(color.rgb).setSelected(UmbrellaStyle.colors.contains(color));
                    addScrollWidget(btn, by, color.rgb);
                }
                y += paletteH + 4;
            }
        }
        syncScrollPositions();
    }

    private int computeListHeight() {
        int h = 0;
        for (var item : RainGearItem.values()) {
            h += UiMetrics.ROW_H + 3;
            if (selected == item) {
                int paletteRows = (UmbrellaStyle.Color.values().length + 1) / 2;
                h += paletteRows * 18 + Math.max(0, paletteRows - 1) * 3 + 12;
            }
        }
        return Math.max(0, h - 3);
    }

    private void addScrollWidget(AbstractWidget widget, int baseY, int customAccent) {
        addRenderableWidget(widget);
        scrollWidgets.add(new ScrollEntry(widget, baseY, customAccent));
    }

    private void syncScrollPositions() {
        int off = scrollArea.scroll();
        for (var entry : scrollWidgets) {
            int wy = entry.baseY() - off;
            entry.widget().setY(wy);
            entry.widget().visible = wy >= listRect.y() && wy + entry.widget().getHeight() <= listRect.bottom();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollArea.mouseScrolled(mouseX, mouseY, scrollY)) {
            syncScrollPositions();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected void drawContent(GuiGraphics gg, int x, int y, float tick) {
        for (var entry : scrollWidgets) {
            if (entry.customAccent() >= 0 && entry.widget() instanceof UiButton b) b.accent(entry.customAccent());
        }
        UiKit.sectionCard(gg, chanceCard, accent);
        UiRect chanceInner = chanceCard.inset(UiMetrics.GAP, 3);
        UiKit.labeledRow(gg, font, chanceInner, VALUE_W + SUFFIX_W + 2, UiMetrics.GAP_TIGHT, -1,
                tr("umbrella.chance"), accent, UiTheme.text);
        UiKit.textRight(gg, "%", chanceInner.right(), chanceInner.y() + (chanceInner.h() - UiKit.FONT_H) / 2, UiTheme.muted);

        UiKit.rule(gg, ruleRect.x(), ruleRect.y(), ruleRect.w());

        if (!paletteBaseRect.isEmpty()) {
            UiRect shifted = paletteBaseRect.translate(0, -scrollArea.scroll());
            try (var clip = UiScissor.push(gg, scrollArea.contentRect())) {
                UiKit.sectionCard(gg, shifted, accent);
            }
        }
        scrollArea.drawChrome(gg, accent);
    }
}
