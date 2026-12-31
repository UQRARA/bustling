package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Multi-line safe tooltip renderer for Bustling UI panels (properly splits '\n' into lines instead of rendering tofu boxes).
 */
public final class UiKit2 {
    private static boolean registered;
    private static boolean drawingBustlingTooltip;

    private UiKit2() {
    }

    public static void tooltip(GuiGraphics graphics, String text, int x, int y) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String clean = text.replace("\r", "");
        ensureColors();
        boolean prev = drawingBustlingTooltip;
        drawingBustlingTooltip = true;
        try {
            Font font = Minecraft.getInstance().font;
            if (clean.indexOf('\n') >= 0) {
                String[] rawLines = clean.split("\n", -1);
                List<Component> lines = new ArrayList<>(rawLines.length);
                for (int i = 0; i < rawLines.length; i++) {
                    String line = rawLines[i];
                    if (line.isEmpty() && i == rawLines.length - 1) continue;
                    lines.add(i == 0
                            ? Component.literal(line)
                            : Component.literal(line).withStyle(ChatFormatting.GRAY));
                }
                if (!lines.isEmpty()) {
                    graphics.renderComponentTooltip(font, lines, x, y);
                }
            } else {
                graphics.renderTooltip(font, Component.literal(clean), x, y);
            }
        } finally {
            drawingBustlingTooltip = prev;
        }
    }

    private static void ensureColors() {
        if (registered) {
            return;
        }
        registered = true;
        try {
            NeoForge.EVENT_BUS.addListener(RenderTooltipEvent.Color.class, UiKit2::onTooltipColor);
        } catch (RuntimeException | LinkageError ignored) {
        }
    }

    private static void onTooltipColor(RenderTooltipEvent.Color event) {
        if (!drawingBustlingTooltip) {
            return;
        }
        int panel = UiTheme.panel;
        int luma = ((panel >> 16) & 0xFF) * 299 + ((panel >> 8) & 0xFF) * 587 + (panel & 0xFF) * 114;
        int base = luma >= 160000 ? 0x343C43 : panel;
        int bgStart = 0xF0000000 | UiTheme.darken(base, 0.16D);
        int bgEnd = 0xF0000000 | UiTheme.darken(base, 0.02D);
        event.setBackgroundStart(bgStart);
        event.setBackgroundEnd(bgEnd);
        event.setBorderStart(0xFF000000 | UiTheme.bevel);
        event.setBorderEnd(0xFF000000 | UiTheme.outline);
    }
}
