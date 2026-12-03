package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class PresetButton extends Button {
    private final PerformancePreset preset;

    PresetButton(int x, int y, int size, PerformancePreset preset, Runnable action) {
        super(x, y, size, size, Component.literal(Texts.tr("world.preset_" + preset.key())),
                button -> action.run(), DEFAULT_NARRATION);
        this.preset = preset;
        setTooltip(Tooltip.create(getMessage()));
    }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int r = (getWidth() - 1) / 2 - 1;
        int x = getX() + getWidth() / 2, y = getY() + getHeight() / 2;
        boolean selected = WorldSystem.performancePreset() == preset;
        UiRing.draw(g, x, y, r + 1, 2, 0xff25303b, 1);
        UiRing.draw(g, x, y, r, selected || isHoveredOrFocused() ? 2 : 1, 0xff000000 | preset.color, 1);
        if (selected) g.fill(x - 1, y - 1, x + 2, y + 2, 0xff000000 | preset.color);
    }
}
