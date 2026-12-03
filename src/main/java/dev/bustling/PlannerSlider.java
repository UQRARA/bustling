package dev.bustling;

import java.util.function.DoubleConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class PlannerSlider extends AbstractSliderButton {
    private final DoubleConsumer change;
    private String tooltip;

    PlannerSlider(int x, int y, int width, DoubleConsumer change) {
        super(x, y, width, 14, Component.empty(), 0);
        this.change = change;
    }

    void sync(double current, String label, boolean enabled) {
        value = ForgeJdk.clamp(current, 0, 1);
        if (!getMessage().getString().equals(label)) setMessage(Component.literal(label));
        active = enabled;
    }

    void details(String hint) {
        String text = getMessage().getString() + "\n" + hint;
        if (!text.equals(tooltip)) {
            tooltip = text;
            setTooltip(Tooltip.create(Component.literal(text)));
        }
    }

    @Override protected void updateMessage() {}
    @Override protected void applyValue() { change.accept(value); }

    @Override public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float frame) {
        int x = getX(), y = getY(), w = getWidth();
        boolean focus = isHoveredOrFocused();
        int accent = active ? 0xff9dbfd1 : 0xff48515b;
        int knob = x + 4 + (int)Math.round((w - 8) * value);
        g.fill(x, y, x + w, y + getHeight(), focus ? 0xff748994 : 0xff202832);
        g.fill(x + 1, y + 1, x + w - 1, y + getHeight() - 1, 0xff303b46);
        g.fill(x + 4, y + 6, x + w - 4, y + 8, 0xff171d25);
        g.fill(x + 4, y + 6, knob, y + 8, accent);
        g.fill(knob - 2, y + 3, knob + 2, y + 11, accent);
    }
}
