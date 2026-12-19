package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

public class UiButton extends AbstractWidget {
    public enum Style { BUTTON, TAB, ROW, THEME }
    public interface Press { void run(); }

    private final Style style;
    private final int initialIcon;
    private final boolean iconOnly;
    private final boolean showLed;
    private final Press onPress;
    private boolean selected;
    private int accent;
    private String tooltip;
    private String disabledTip;
    private int mutableIcon;

    public UiButton(int x, int y, int w, int h, String label, int icon, Style style, Press onPress) {
        this(x, y, w, h, label, icon, style, false, false, onPress);
    }

    public UiButton(int x, int y, int w, int h, String label, int icon, Style style,
                    boolean iconOnly, boolean showLed, Press onPress) {
        super(x, y, w, h, Component.literal(label == null ? "" : label));
        this.style = style;
        this.initialIcon = icon;
        this.mutableIcon = icon;
        this.iconOnly = iconOnly;
        this.showLed = showLed;
        this.onPress = onPress;
        this.accent = UiTheme.area;
    }

    public UiButton accent(int accent) {
        this.accent = accent;
        return this;
    }

    public UiButton tip(String tip) {
        this.tooltip = tip;
        return this;
    }

    public String tip() {
        return !this.active && this.disabledTip != null ? this.disabledTip : this.tooltip;
    }

    public UiButton lock(boolean locked, String reason) {
        this.active = !locked;
        this.disabledTip = locked ? reason : null;
        return this;
    }

    public boolean isSelected() {
        return this.selected;
    }

    public UiButton setSelected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public void setLabel(String label) {
        this.setMessage(Component.literal(label == null ? "" : label));
    }

    public void setIcon(int icon) {
        this.mutableIcon = icon;
    }

    private int currentIcon() {
        return this.mutableIcon >= 0 ? this.mutableIcon : this.initialIcon;
    }

    @Override
    protected void renderWidget(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        String label = this.getMessage().getString();
        int icon = currentIcon();
        int x = this.getX(), y = this.getY();
        switch (this.style) {
            case THEME -> UiStyle.toggleIcon(gg, x, y, width, height, isHoveredOrFocused());
            case TAB -> UiKit.tab(gg, x, y, this.width, this.height, this.selected,
                    this.isHoveredOrFocused(), this.accent, icon, label, !this.active);
            case ROW -> renderRow(gg, x, y, label, icon);
            case BUTTON -> {
                UiKit.BtnState state = !this.active ? UiKit.BtnState.DISABLED
                        : this.selected ? UiKit.BtnState.ACTIVE
                        : this.isHoveredOrFocused() ? UiKit.BtnState.HOVER : UiKit.BtnState.NORMAL;
                int rightReserve = this.showLed && this.active ? 10 : 0;
                UiKit.button(gg, x, y, this.width, this.height, state, this.accent, icon, label, this.iconOnly, rightReserve);
                if (this.showLed && this.active) {
                    UiKit.led(gg, x + this.width - 10, y + (this.height - 6) / 2, this.selected, this.accent);
                }
            }
        }
        if (!this.active) {
            UiKit.fillA(gg, x + 1, y + 1, this.width - 2, this.height - 2, UiTheme.shade, UiStyle.orbit() ? 38 : 85);
            if (this.style == Style.TAB) {
                UiKit.lock(gg, x + this.width - 10, y + (this.height - 6) / 2, UiTheme.dim);
            }
        }
    }

    private void renderRow(GuiGraphics gg, int x, int y, String label, int icon) {
        UiKit.fillA(gg, x, y, this.width, this.height, UiTheme.card, UiStyle.orbit() ? 220 : 58);
        UiKit.fillA(gg, x, y, this.width, 1, UiTheme.bevel, 55);
        UiKit.fillA(gg, x, y + this.height - 1, this.width, 1, UiTheme.shade, 125);
        if (this.active && this.isHoveredOrFocused()) {
            UiKit.fillA(gg, x, y, this.width, this.height, UiTheme.hover, 64);
        }
        if (this.active && this.selected) {
            UiKit.fillA(gg, x, y, 2, this.height, this.accent, 215);
            UiKit.fillA(gg, x + 2, y, Math.max(0, this.width - 2), this.height, this.accent, 20);
        }
        try (var clip = UiScissor.push(gg, x + 1, y, Math.max(0, this.width - 2), this.height)) {
            int iconColor = !this.active ? UiTheme.dim : (this.selected ? this.accent : UiTheme.muted);
            if (!this.active) {
                UiKit.lock(gg, x + 5, y + (this.height - 6) / 2, UiTheme.dim);
            } else if (icon >= 0) {
                UiKit.icon(gg, icon, x + 4, y + (this.height - 12) / 2, iconColor);
            }
            if (!label.isEmpty()) {
                int textStart = !this.active || icon >= 0 ? 19 : 5;
                int rightMargin = this.showLed ? 13 : 4;
                int maxW = Math.max(0, this.width - textStart - rightMargin);
                String drawn = UiKit.ellipsis(Minecraft.getInstance().font, label, maxW);
                if (!drawn.isEmpty()) {
                    UiKit.text(gg, drawn, x + textStart, y + (this.height - UiKit.FONT_H) / 2,
                            !this.active ? UiTheme.dim : (this.selected ? UiTheme.text : UiTheme.muted));
                }
            }
            if (this.showLed) {
                UiKit.led(gg, x + this.width - 10, y + (this.height - 6) / 2, this.selected, this.accent);
            }
        }
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        if (this.active && this.visible && this.onPress != null) {
            this.onPress.run();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.active || !this.visible || !this.isFocused()) return false;
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE) {
            this.onClick(this.getX(), this.getY());
            return true;
        }
        return false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        Component title = style == Style.THEME ? UiStyle.narration() : this.getMessage();
        if (title.getString().isEmpty() && this.tooltip != null) {
            title = Component.literal(this.tooltip);
        }
        output.add(NarratedElementType.TITLE, title);
    }
}
