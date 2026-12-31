package dev.bustling;

import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class UiValue extends AbstractWidget {
    private final double min;
    private final double max;
    private final double step;
    private final DoubleSupplier getter;
    private final DoubleConsumer setter;
    private final int decimals;
    private final boolean compact;
    private boolean fractional;
    private String tooltip;
    private String disabledTip;
    private Colors colors;
    private boolean editing;
    private boolean replaceOnType;
    private String buffer = "";
    private long displayedBits = Long.MIN_VALUE;
    private String displayed;

    public UiValue(int x, int y, int width, int height, double min, double max, double step,
                   DoubleSupplier getter, DoubleConsumer setter, int decimals) {
        this(x, y, width, height, min, max, step, getter, setter, decimals, false);
    }

    public UiValue(int x, int y, int width, int height, double min, double max, double step,
                   DoubleSupplier getter, DoubleConsumer setter, int decimals, boolean compact) {
        super(x, y, width, height, Component.empty());
        this.min = min;
        this.max = max;
        this.step = step;
        this.getter = getter;
        this.setter = setter;
        this.decimals = decimals;
        this.compact = compact;
    }

    public UiValue fractional() {
        this.fractional = true;
        this.displayed = null;
        return this;
    }

    boolean editing() {
        return this.editing;
    }

    public UiValue tip(String tip) {
        this.tooltip = tip;
        return this;
    }

    public String tip() {
        return !this.active && this.disabledTip != null ? this.disabledTip : this.tooltip;
    }

    UiValue colors(Colors colors) {
        this.colors = colors;
        return this;
    }

    public UiValue lock(boolean locked, String reason) {
        this.disabledTip = locked ? reason : null;
        this.active = !locked;
        if (locked) {
            this.cancelEdit();
            super.setFocused(false);
        }
        return this;
    }

    @Override
    protected void renderWidget(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        if (!this.active) {
            this.cancelEdit();
        }
        boolean hover = this.active && this.isHovered();
        boolean leftHot = hover && mouseX < this.getX() + this.hotZone();
        boolean rightHot = hover && mouseX >= this.getX() + this.width - this.hotZone();
        int textColor = this.colors == null ? UiTheme.text : this.colors.text();
        int mutedColor = this.colors == null ? UiTheme.muted : this.colors.muted();
        int dimColor = this.colors == null ? UiTheme.dim : this.colors.dim();
        int highlightColor = this.colors == null ? UiTheme.hover : this.colors.highlight();
        PanelSkin.number(gg, this.getX(), this.getY(), this.width, this.height,
                this.colors == null ? UiTheme.field : this.colors.field(), this, this.hotZone(), this.editing);
        if (this.colors != null) {
            gg.renderOutline(this.getX(), this.getY(), this.width, this.height, UiTheme.alpha(mutedColor, 105));
        }
        if (this.editing) {
            UiKit.fillA(gg, this.getX() + this.hotZone(), this.getY() + 2,
                    this.width - 2 * this.hotZone(), this.height - 4, highlightColor, this.replaceOnType ? 115 : 55);
        }
        if (leftHot) {
            UiKit.fillA(gg, this.getX() + 1, this.getY() + 1, this.hotZone() - 1, this.height - 2, highlightColor, 70);
        }
        if (rightHot) {
            UiKit.fillA(gg, this.getX() + this.width - this.hotZone(), this.getY() + 1,
                    this.hotZone() - 1, this.height - 2, highlightColor, 70);
        }
        int chevY = this.getY() + (this.height - 6) / 2;
        if (this.active) {
            int chevColor = hover ? textColor : mutedColor;
            UiKit.chevron(gg, 0, this.getX() + (this.hotZone() - 6) / 2, chevY, chevColor);
            UiKit.chevron(gg, 1, this.getX() + this.width - this.hotZone() + (this.hotZone() - 6) / 2, chevY, chevColor);
        } else {
            UiKit.fillA(gg, this.getX() + 1, this.getY() + 1, this.width - 2, this.height - 2,
                    this.colors == null ? UiTheme.shade : this.colors.field(), 100);
            UiKit.lock(gg, this.getX() + (this.compact ? 3 : 4), this.getY() + (this.height - 6) / 2, dimColor);
        }
        Font font = Minecraft.getInstance().font;
        String label = this.editing && !this.replaceOnType ? this.buffer + "_" : this.text();
        int centerX = this.getX() + this.width / 2;
        int drawX = centerX - font.width(label) / 2;
        int clipLeft = this.getX() + this.hotZone();
        int clipRight = this.getX() + this.width - this.hotZone();
        gg.enableScissor(clipLeft, this.getY(), clipRight, this.getY() + this.height);
        try {
            int xPos = this.editing && !this.replaceOnType && font.width(label) > clipRight - clipLeft
                    ? clipRight - font.width(label)
                    : Math.max(drawX, clipLeft);
            gg.drawString(font, label, xPos, this.getY() + (this.height - 8) / 2, this.active ? textColor : dimColor, false);
        } finally {
            gg.disableScissor();
        }
    }

    private int hotZone() {
        return this.compact ? 10 : 12;
    }

    private String text() {
        double value = this.getter.getAsDouble();
        long bits = Double.doubleToLongBits(value);
        if (this.displayed == null || bits != this.displayedBits) {
            this.displayedBits = bits;
            if (this.fractional) {
                this.displayed = DensityMath.format(value);
            } else {
                this.displayed = this.decimals <= 0
                        ? Long.toString(Math.round(value))
                        : String.format(Locale.ROOT, "%." + this.decimals + "f", value);
            }
        }
        return this.displayed;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.active && this.visible && this.isMouseOver(mouseX, mouseY)) {
            if (button != 0) return false;
            if (mouseX < this.getX() + this.hotZone()) {
                this.nudge(-1.0, Screen.hasShiftDown() ? 10 : 1);
                return true;
            }
            if (mouseX >= this.getX() + this.width - this.hotZone()) {
                this.nudge(1.0, Screen.hasShiftDown() ? 10 : 1);
                return true;
            }
            this.beginEdit();
            return true;
        }
        return false;
    }

    private void beginEdit() {
        if (this.active && this.visible && !this.editing) {
            this.editing = true;
            this.replaceOnType = true;
            this.buffer = this.text();
        }
    }

    private void nudge(double dir, int mult) {
        if (!this.active || !this.visible) return;
        this.cancelEdit();
        double current = this.getter.getAsDouble();
        double next;
        if (this.fractional) {
            next = DensityMath.step(current, dir, mult, this.min, this.max);
        } else {
            double scale = Math.pow(10.0, this.decimals);
            next = this.clamp(Math.round((current + dir * this.step * mult) * scale) / scale);
        }
        if (Double.compare(current, next) != 0) {
            this.setter.accept(next);
        }
    }

    private double clamp(double value) {
        return Math.max(this.min, Math.min(this.max, value));
    }

    private void commit() {
        boolean modified = !this.replaceOnType;
        this.cancelEdit();
        if (!this.active || !this.visible || !modified) return;
        double next;
        if (this.fractional) {
            next = DensityMath.parse(this.buffer, this.min, this.max);
            if (!Double.isFinite(next)) return;
        } else {
            double parsed;
            try {
                parsed = Double.parseDouble(this.buffer);
            } catch (NumberFormatException ignored) {
                return;
            }
            if (!Double.isFinite(parsed)) return;
            double scale = Math.pow(10.0, this.decimals);
            next = this.clamp(Math.round(this.clamp(parsed) * scale) / scale);
        }
        if (Double.compare(next, this.getter.getAsDouble()) != 0) {
            this.setter.accept(next);
        }
    }

    void cancelEdit() {
        this.editing = false;
        this.replaceOnType = false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.active || !this.visible) {
            this.editing = false;
            return false;
        }
        if (keyCode == 86 && Screen.hasControlDown()) {
            this.beginEdit();
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard().trim().replace(',', '.').replace('／', '/');
            String next = (this.replaceOnType ? "" : this.buffer) + clip;
            if (next.length() <= 12) {
                boolean valid = this.fractional
                        ? next.matches("[0-9]+(?:[./][0-9]+)?")
                        : next.matches(this.min < 0.0 ? "-?[0-9]+(?:\\.[0-9]+)?" : "[0-9]+(?:\\.[0-9]+)?")
                            && (this.decimals > 0 || !next.contains("."));
                if (valid) {
                    this.buffer = next;
                    this.replaceOnType = false;
                }
            }
            return true;
        }
        if (!this.editing) {
            if (keyCode == 257 || keyCode == 335 || keyCode == 32) {
                this.beginEdit();
                return true;
            }
            return false;
        }
        if (keyCode == 257 || keyCode == 335) {
            this.commit();
            return true;
        }
        if (keyCode == 256) {
            this.cancelEdit();
            return true;
        }
        if (keyCode == 65 && Screen.hasControlDown()) {
            this.replaceOnType = true;
            return true;
        }
        if (keyCode == 259) {
            if (this.replaceOnType) {
                this.buffer = "";
                this.replaceOnType = false;
            } else if (!this.buffer.isEmpty()) {
                this.buffer = this.buffer.substring(0, this.buffer.length() - 1);
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        if (!this.active || !this.visible) {
            this.editing = false;
            return false;
        }
        boolean allowSlash = this.fractional && (ch == '/' || ch == '／');
        boolean allowDot = (this.decimals > 0 || this.fractional) && (ch == '.' || ch == ',');
        if (!this.editing) {
            if (!this.isFocused()
                    || ((ch < '0' || ch > '9') && (ch != '-' || !(this.min < 0.0)) && !allowDot && !allowSlash)) {
                return false;
            }
            this.beginEdit();
        }
        if (ch == '-' && this.min < 0.0) {
            if (this.replaceOnType) {
                this.buffer = "-";
            } else if (!this.buffer.startsWith("-") && this.buffer.length() < 12) {
                this.buffer = "-" + this.buffer;
            }
            this.replaceOnType = false;
            return true;
        }
        if (allowSlash) {
            if (this.replaceOnType) {
                this.buffer = "1/";
                this.replaceOnType = false;
                return true;
            }
            if (this.buffer.length() < 12 && !this.buffer.contains("/") && !this.buffer.contains(".")) {
                this.buffer = (this.buffer.isEmpty() ? "1" : this.buffer) + "/";
            }
            return true;
        }
        if ((ch < '0' || ch > '9') && ch != '.' && ch != ',') {
            return false;
        }
        if (this.replaceOnType) {
            this.buffer = "";
            this.replaceOnType = false;
        }
        if (this.buffer.length() < 12) {
            if (ch == '.' || ch == ',') {
                if ((this.decimals > 0 || this.fractional) && !this.buffer.contains(".") && !this.buffer.contains("/")) {
                    this.buffer = this.buffer + ".";
                }
            } else {
                this.buffer = this.buffer + ch;
            }
        }
        return true;
    }

    @Override
    public void setFocused(boolean focused) {
        if (this.active && this.visible) {
            if (!focused && this.editing) {
                this.commit();
            }
            super.setFocused(focused);
        } else {
            this.editing = false;
            super.setFocused(false);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.active && this.visible && this.isMouseOver(mouseX, mouseY)) {
            double dir = Math.signum(scrollY);
            if (dir == 0.0) return false;
            this.nudge(dir, Screen.hasShiftDown() ? 10 : 1);
            return true;
        }
        return false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, Component.literal(this.text()));
    }

    static record Colors(int field, int text, int muted, int dim, int highlight) {}
}
