package dev.bustling;

import static dev.bustling.Texts.tr;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.EnumSet;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.network.chat.Component;

final class CopyFilterScreen extends UiScreen {
    private UiRect hintRect = UiRect.EMPTY;
    private UiRect leftCard = UiRect.EMPTY;
    private UiRect rightCard = UiRect.EMPTY;
    private UiRect footerRule = UiRect.EMPTY;
    private UiRect sharedHeader = UiRect.EMPTY;
    private UiRect pathHeader = UiRect.EMPTY;
    private UiRect deviceHeader = UiRect.EMPTY;

    CopyFilterScreen() { super(tr("copy.title")); }

    @Override protected int accentColor() { return 0xe3b681; }
    @Override protected int titleIcon() { return UiIcons.UI_CHECK; }
    @Override protected String backgroundMode() { return "copy"; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }

    @Override protected void drawModeBackground(GuiGraphics g) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            super.drawModeBackground(g);
        } finally {
            RenderSystem.disableBlend();
        }
    }

    @Override protected void buildWidgets() {
        UiRect area = bodyRect;
        hintRect = area.topSlice(13);
        area = area.trimTop(13, 4);

        UiRect footerBar = area.bottomSlice(UiMetrics.ROW_H_COMPACT);
        area = area.trimBottom(UiMetrics.ROW_H_COMPACT, 4);
        footerRule = area.bottomSlice(2);
        area = area.trimBottom(2, 4);

        UiRect[] cols = area.columns(2, UiMetrics.GAP);
        leftCard = cols[0];
        rightCard = cols[1];

        UiRect leftInner = leftCard.inset(5, 4);
        UiRect rightInner = rightCard.inset(5, 4);
        int sharedCount = countScope(CrowdSettings.Scope.SHARED);
        int deviceCount = countScope(CrowdSettings.Scope.DEVICE);
        int maxRows = Math.max(sharedCount + 1, deviceCount + 3);
        int stride = ForgeJdk.clamp(leftInner.h() / Math.max(1, maxRows), 10, 16);

        sharedHeader = UiRect.of(leftInner.x(), leftInner.y(), leftInner.w(), stride);
        addOptions(CrowdSettings.Scope.SHARED, leftInner, 1, stride);

        pathHeader = UiRect.of(rightInner.x(), rightInner.y(), rightInner.w(), stride);
        addOption(CrowdSettings.Field.WIDTH, rightInner, 1, stride);
        deviceHeader = UiRect.of(rightInner.x(), rightInner.y() + 2 * stride, rightInner.w(), stride);
        addOptions(CrowdSettings.Scope.DEVICE, rightInner, 3, stride);

        UiRect[] btnCols = footerBar.columns(3, UiMetrics.GAP_TIGHT);
        bulkButton(btnCols[0], "copy.all", () -> update(CrowdSettings.copyOptions()));
        bulkButton(btnCols[1], "copy.none", () -> update(EnumSet.noneOf(CrowdSettings.Field.class)));
        bulkButton(btnCols[2], "copy.invert", () -> update(WorldSystem.disabledCopyFields()));
    }

    private static int countScope(CrowdSettings.Scope scope) {
        int n = 0;
        for (var field : CrowdSettings.copyOptions()) if (field.scope() == scope) n++;
        return n;
    }

    private void addOptions(CrowdSettings.Scope scope, UiRect col, int row, int stride) {
        for (var field : CrowdSettings.copyOptions()) {
            if (field.scope() == scope) addOption(field, col, row++, stride);
        }
    }

    private void addOption(CrowdSettings.Field field, UiRect col, int row, int stride) {
        int y = col.y() + row * stride;
        if (y + stride > col.bottom() + 2) return;
        addRenderableWidget(new Option(col.x(), y, col.w(), stride, field));
    }

    private void bulkButton(UiRect rect, String text, UiButton.Press action) {
        addRenderableWidget(new UiButton(rect.x(), rect.y(), rect.w(), rect.h(), tr(text), -1,
                UiButton.Style.BUTTON, false, false, action).accent(accent));
    }

    private static void update(EnumSet<CrowdSettings.Field> fields) {
        if (WorldSystem.copyFields.equals(fields)) return;
        WorldSystem.copyFields.clear();
        WorldSystem.copyFields.addAll(fields);
        WorldSystem.save();
    }

    @Override protected void drawContent(GuiGraphics g, int mx, int my, float frame) {
        int total = CrowdSettings.copyOptions().size();
        int badgeW = UiKit.badge(g, font, hintRect.right(), hintRect.y() + 1,
                WorldSystem.copyFields.size() + "/" + total, accent);
        UiKit.text(g, UiKit.ellipsis(font, tr("copy.hint"), Math.max(0, hintRect.w() - badgeW - UiMetrics.GAP)),
                hintRect.x(), hintRect.y() + 2, UiTheme.muted);

        UiKit.sectionCard(g, leftCard, -1);
        UiKit.sectionCard(g, rightCard, -1);
        section(g, "copy.shared", sharedHeader);
        section(g, "common.path", pathHeader);
        section(g, "common.device", deviceHeader);
        UiKit.rule(g, footerRule.x(), footerRule.y(), footerRule.w());
    }

    private void section(GuiGraphics g, String key, UiRect rect) {
        if (rect.isEmpty()) return;
        UiKit.text(g, UiKit.ellipsis(font, tr(key), rect.w()), rect.x(), rect.y() + Math.max(0, (rect.h() - UiKit.FONT_H) / 2),
                accent);
    }

    private final class Option extends AbstractWidget {
        private final CrowdSettings.Field field;

        Option(int x, int y, int width, int height, CrowdSettings.Field field) {
            super(x, y, width, height, Component.literal(tr("copy.field." + field.name().toLowerCase(Locale.ROOT))));
            this.field = field;
        }

        private void toggle() {
            if (!WorldSystem.copyFields.remove(field)) WorldSystem.copyFields.add(field);
            WorldSystem.save();
        }

        @Override public void onClick(double x, double y) { toggle(); }

        @Override public boolean keyPressed(int key, int scan, int modifiers) {
            if (!active || !visible || !CommonInputs.selected(key)) return false;
            playDownSound(Minecraft.getInstance().getSoundManager());
            toggle();
            return true;
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float frame) {
            int x = getX(), y = getY() + (getHeight() - 9) / 2;
            boolean checked = WorldSystem.copyFields.contains(field);
            boolean highlighted = isHoveredOrFocused();
            if (highlighted) g.fill(x, getY(), x + getWidth(), getY() + getHeight(), UiStyle.orbit() ? 0x60348593 : 0x80394250);
            g.fill(x + 1, y, x + 10, y + 9, highlighted ? 0xffe3b681 : 0xff6f7580);
            g.fill(x + 2, y + 1, x + 9, y + 8, UiStyle.orbit() ? (checked ? 0xff205c79 : 0xff000000 | UiTheme.card) : (checked ? 0xff634d3c : 0xff29303b));
            if (checked) {
                int mark = 0xfff3d6ab;
                g.fill(x + 3, y + 4, x + 4, y + 6, mark);
                g.fill(x + 4, y + 5, x + 5, y + 7, mark);
                g.fill(x + 5, y + 4, x + 6, y + 6, mark);
                g.fill(x + 6, y + 3, x + 7, y + 5, mark);
                g.fill(x + 7, y + 2, x + 8, y + 4, mark);
            }
            UiKit.text(g, UiKit.ellipsis(font, getMessage().getString(), Math.max(0, getWidth() - 14)), x + 14, y,
                    checked ? UiTheme.text : UiTheme.muted);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, Component.literal(tr(
                    WorldSystem.copyFields.contains(field) ? "copy.checked" : "copy.unchecked", getMessage().getString())));
            output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
        }
    }
}
