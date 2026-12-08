package dev.bustling;

import static dev.bustling.Texts.tr;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.EnumSet;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

final class CopyFilterScreen extends UiScreen {
    private static final int OPTIONS_TOP = 42;
    private int optionStride, columnWidth;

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
        optionStride = ForgeJdk.clamp((panelH - OPTIONS_TOP - 28) / 9, 10, 17);
        columnWidth = (panelW - 24) / 2;
        int right = 15 + columnWidth;
        addOptions(CrowdSettings.Scope.SHARED, 9, 1);
        addOption(CrowdSettings.Field.WIDTH, right, 1);
        addOptions(CrowdSettings.Scope.DEVICE, right, 3);
        int buttonWidth = (panelW - 26) / 3;
        bulkButton(9, buttonWidth, "copy.all", () -> update(CrowdSettings.copyOptions()));
        bulkButton(13 + buttonWidth, buttonWidth, "copy.none", () -> update(EnumSet.noneOf(CrowdSettings.Field.class)));
        bulkButton(17 + 2 * buttonWidth, buttonWidth, "copy.invert", () -> update(WorldSystem.disabledCopyFields()));
    }

    private void addOptions(CrowdSettings.Scope scope, int x, int row) {
        for (var field : CrowdSettings.copyOptions()) {
            if (field.scope() == scope) addOption(field, x, row++);
        }
    }

    private void addOption(CrowdSettings.Field field, int x, int row) {
        addRenderableWidget(new Option(px(x), py(OPTIONS_TOP + row * optionStride), columnWidth, optionStride, field));
    }

    private void bulkButton(int x, int width, String text, UiButton.Press action) {
        addRenderableWidget(new UiButton(px(x), py(panelH - 23), width, 16, tr(text), -1,
                UiButton.Style.BUTTON, false, false, action).accent(accent));
    }

    private static void update(EnumSet<CrowdSettings.Field> fields) {
        if (WorldSystem.copyFields.equals(fields)) return;
        WorldSystem.copyFields.clear();
        WorldSystem.copyFields.addAll(fields);
        WorldSystem.save();
    }

    @Override protected void drawContent(GuiGraphics g, int mx, int my, float frame) {
        UiKit.text(g, UiKit.ellipsis(font, tr("copy.hint"), panelW - 18), px(9), py(28), UiTheme.muted);
        section(g, "copy.shared", 9, 0);
        section(g, "common.path", 15 + columnWidth, 0);
        section(g, "common.device", 15 + columnWidth, 2);
        UiKit.rule(g, px(9), py(panelH - 27), panelW - 18);
    }

    private void section(GuiGraphics g, String key, int x, int row) {
        UiKit.text(g, UiKit.ellipsis(font, tr(key), columnWidth), px(x), py(OPTIONS_TOP + row * optionStride + 1),
                UiTheme.muted);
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
            if (highlighted) g.fill(x, getY(), x + getWidth(), getY() + getHeight(), 0x80394250);
            g.fill(x, y, x + 9, y + 9, highlighted ? 0xffe3b681 : 0xff6f7580);
            g.fill(x + 1, y + 1, x + 8, y + 8, checked ? 0xff634d3c : 0xff29303b);
            if (checked) {
                int mark = 0xfff3d6ab;
                g.fill(x + 2, y + 4, x + 3, y + 6, mark);
                g.fill(x + 3, y + 5, x + 4, y + 7, mark);
                g.fill(x + 4, y + 4, x + 5, y + 6, mark);
                g.fill(x + 5, y + 3, x + 6, y + 5, mark);
                g.fill(x + 6, y + 2, x + 7, y + 4, mark);
            }
            UiKit.text(g, UiKit.ellipsis(font, getMessage().getString(), getWidth() - 13), x + 13, y,
                    checked ? UiTheme.text : UiTheme.muted);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, Component.literal(tr(
                    WorldSystem.copyFields.contains(field) ? "copy.checked" : "copy.unchecked", getMessage().getString())));
            output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
        }
    }
}
