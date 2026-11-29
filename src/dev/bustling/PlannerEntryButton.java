package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class PlannerEntryButton extends AbstractWidget {
    private static final ResourceLocation ICON = ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/map_planner.png");
    private final Runnable action;

    PlannerEntryButton(int x, int y, int size, Runnable action) {
        super(x, y, size, size, Component.literal(Texts.tr("planner.title")));
        this.action = action;
        setTooltip(Tooltip.create(getMessage()));
    }

    @Override public void onClick(double x, double y) { action.run(); }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (!active || !visible || !net.minecraft.client.gui.navigation.CommonInputs.selected(key)) return false;
        playDownSound(net.minecraft.client.Minecraft.getInstance().getSoundManager());
        action.run();
        return true;
    }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x = getX(), y = getY(), size = getWidth();
        boolean highlight = isHoveredOrFocused();
        g.fill(x, y, x + size, y + size, highlight ? 0xff8daeba : 0xff252932);
        g.fill(x + 1, y + 1, x + size - 1, y + size - 1, highlight ? 0xff404d59 : 0xff303943);
        int icon = size - 6;
        g.blit(ICON, x + 3, y + 3, icon, icon, 0, 0, 24, 24, 24, 24);
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
}
