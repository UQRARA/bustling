package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

public final class UiKit2 {
    private static boolean drawingBustlingTooltip;

    private UiKit2() {}

    public static void tooltip(GuiGraphics graphics, String text, int x, int y) {
        if (text == null || text.isEmpty()) return;
        boolean previous = drawingBustlingTooltip;
        drawingBustlingTooltip = true;
        try {
            graphics.renderTooltip(Minecraft.getInstance().font, Component.literal(text), x, y);
        } finally {
            drawingBustlingTooltip = previous;
        }
    }

    public static int tooltipColor(int vanillaColor) {
        if (!drawingBustlingTooltip) return vanillaColor;
        if (vanillaColor == 0x505000ff) return 0xff000000 | UiTheme.bevel;
        if (vanillaColor == 0x5028007f) return 0xff000000 | UiTheme.outline;
        int panel = UiTheme.panel;
        int brightness = (panel >> 16 & 255) * 299 + (panel >> 8 & 255) * 587 + (panel & 255) * 114;
        return 0xf0000000 | UiTheme.darken(brightness >= 160000 ? 0x343c43 : panel, .12);
    }
}
