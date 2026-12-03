package dev.bustling;

import static dev.bustling.Texts.tr;
import java.util.EnumMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class LayoutFilterScreen extends UiScreen {
    private final Screen parent;
    private final EnumMap<LayoutFilter.Kind, UiButton> buttons = new EnumMap<>(LayoutFilter.Kind.class);

    LayoutFilterScreen(Screen parent) {
        super(tr("filter.title"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int accentColor() { return 0x86b6d6; }
    @Override protected int titleIcon() { return UiIcons.LAYERS; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected void resetDefaults() {
        LayoutFilter.reset();
        WorldSystem.save();
    }

    @Override protected void buildWidgets() {
        int first = panelH >= 172 ? 55 : 32;
        int pitch = ForgeJdk.clamp((panelH - first - 19) / 4, 18, 24);
        for (var kind : LayoutFilter.Kind.values()) {
            var button = new UiButton(px(11), py(first + kind.ordinal() * pitch), panelW - 22, 17, tr(kind.label),
                    kind.icon, UiButton.Style.ROW, false, true, () -> LayoutFilter.toggle(kind));
            buttons.put(kind, addRenderableWidget(button));
        }
    }

    @Override protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float frame) {
        buttons.forEach((kind, button) -> button.setSelected(LayoutFilter.shows(kind)));
        if (panelH >= 172) UiKit.text(graphics, tr("filter.detail"), px(11), py(35), UiTheme.muted);
    }
}
