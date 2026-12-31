package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

public final class UiKit2 {
    private static boolean drawingBustlingTooltip;

    private UiKit2() {}

    public static void tooltip(GuiGraphics graphics, String text, int x, int y) {
        if (text == null || text.isEmpty()) return;
        String clean = text.trim();
        if (clean.isEmpty()) return;
        Font font = Minecraft.getInstance().font;
        boolean prev = drawingBustlingTooltip;
        drawingBustlingTooltip = true;
        try {
            if (clean.indexOf('\n') >= 0 || font.width(clean) > 210) {
                List<FormattedCharSequence> lines = new ArrayList<>();
                for (String para : clean.split("\n")) {
                    if (para.isEmpty()) lines.add(FormattedCharSequence.EMPTY);
                    else lines.addAll(font.split(Component.literal(para), 210));
                }
                if (!lines.isEmpty()) graphics.renderTooltip(font, lines, x, y);
            } else {
                graphics.renderTooltip(font, Component.literal(clean), x, y);
            }
        } finally {
            drawingBustlingTooltip = prev;
        }
    }

    public static int tooltipColor(int vanillaColor) {
        if (!drawingBustlingTooltip) return vanillaColor;
        if (vanillaColor == 0x505000ff) return 0xFF000000 | UiTheme.bevel;
        if (vanillaColor == 0x5028007f) return 0xFF000000 | UiTheme.outline;
        int panel = UiTheme.panel;
        int luma = ((panel >> 16) & 0xFF) * 299 + ((panel >> 8) & 0xFF) * 587 + (panel & 0xFF) * 114;
        int base = luma >= 160000 ? 0x343C43 : panel;
        return 0xF0000000 | UiTheme.darken(base, 0.12D);
    }
}
