package dev.bustling;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.resources.ResourceLocation;

final class Desk {
    static final ResourceLocation DARK_MARK = PanelSkin.tex("foundry_markers");
    static final ResourceLocation DAY_MARK = PanelSkin.tex("orbit_markers");

    Desk() {
    }

    static String tr(String key) {
        return Texts.tr("desk." + key);
    }

    static String cut(String text, int maxW) {
        return UiKit.ellipsis(PanelSkin.font(), text, Math.max(0, maxW));
    }

    static int fw(String text) {
        return PanelSkin.font().width(text);
    }

    static int ink() {
        return UiTheme.text;
    }

    static int soft() {
        return UiTheme.dim;
    }

    static int sea() {
        return UiTheme.area;
    }

    static int brass() {
        return UiTheme.copper;
    }

    static int error() {
        return UiTheme.delete;
    }

    static int green() {
        return UiTheme.walk;
    }

    static int rim() {
        return PanelSkin.day ? 0xB0A691 : 0x4D5869;
    }

    static int bed() {
        return PanelSkin.day ? 0xEFE9DB : 0x343D4A;
    }

    static int well() {
        return PanelSkin.day ? 0xFAF7F0 : 0x202630;
    }

    static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= (double)x && my >= (double)y && mx < (double)(x + w) && my < (double)(y + h);
    }

    static void set(AbstractWidget w, int x, int y, int width, int height, boolean visible) {
        if (w == null) {
            return;
        }
        if (!visible && w.isFocused()) {
            w.setFocused(false);
        }
        w.visible = visible;
        if (visible && (w.getX() != x || w.getY() != y || w.getWidth() != width || w.getHeight() != height)) {
            ClientCompat1201.setRect(w, Math.max(1, width), Math.max(1, height), x, y);
        }
    }

    static UiButton add(UiScreen screen, String label, int icon, UiButton.Style style, UiButton.Press press) {
        UiButton btn = new UiButton(0, 0, 16, 16, label, icon, style, press);
        screen.attach(btn);
        return btn;
    }

    static UiButton action(UiScreen screen, int icon, String tipKey, UiButton.Press press) {
        return add(screen, "", icon, UiButton.Style.BUTTON, press).tip(tr(tipKey));
    }

    static void fieldAt(EditBox box, int x, int y, int w, int h, boolean visible) {
        box.setBordered(false);
        box.setTextColor(ink());
        box.setTextColorUneditable(soft());
        set(box, x + 5, y + (h - 8) / 2, w - 10, 10, visible);
    }

    static void input(GuiGraphics gg, EditBox box, int h) {
        if (!box.visible) {
            return;
        }
        int x = box.getX() - 5;
        int y = box.getY() - (h - 8) / 2;
        int w = box.getWidth() + 10;
        PanelSkin.fill(gg, x, y, w, h, PanelSkin.day ? 0xFAF7F0 : 0x1C212A);
        PanelSkin.edge(gg, x, y, w, h, box.isFocused() ? (PanelSkin.day ? sea() : brass()) : rim());
        if (box.isFocused()) {
            PanelSkin.fill(gg, x + 3, y + h - 1, w - 6, 1, PanelSkin.day ? sea() : brass());
        }
        box.setTextColor(ink());
        box.setTextColorUneditable(soft());
    }

    static void card(GuiGraphics gg, int x, int y, int w, int h) {
        if (w < 3 || h < 3) {
            return;
        }
        PanelSkin.fill(gg, x + 1, y, w - 2, h, bed());
        PanelSkin.fill(gg, x, y + 1, w, h - 2, bed());
        PanelSkin.edge(gg, x, y, w, h, PanelSkin.day ? 0xB5AB96 : 0x161A21);
        PanelSkin.fill(gg, x + 2, y + 1, w - 4, 1, PanelSkin.day ? 0xFAF6EC : 0x495466);
    }

    static void lineTitle(GuiGraphics gg, int x, int y, int w, int icon, String title, int accent) {
        int off = icon < 0 ? 0 : 15;
        if (off > 0) {
            PanelSkin.glyph(gg, icon, x, y - 2, 12, 0);
        }
        title = cut(title, w - off);
        PanelSkin.lettering(gg, title, x + off, y, accent, true);
        int rx = x + off + fw(title) + 6;
        if (rx < x + w - 6) {
            PanelSkin.fill(gg, rx, y + 4, x + w - rx, 1, rim());
            PanelSkin.fill(gg, x + w - 4, y + 4, 4, 1, accent);
        }
    }

    static void keyVal(GuiGraphics gg, int icon, String label, AbstractWidget w, int x) {
        if (!w.visible) {
            return;
        }
        int y = w.getY() + (w.getHeight() - 8) / 2;
        if (w.getX() - x >= fw(label) + 18 && icon >= 0) {
            PanelSkin.glyph(gg, icon, x, y - 2, 12, 0);
            x += 15;
        }
        PanelSkin.text(gg, cut(label, w.getX() - x - 2), x, y, ink());
    }

    static void strip(GuiGraphics gg, int x, int y, int w, int h, int accent, boolean hovered, boolean selected) {
        if (w <= 2 || h <= 1) {
            return;
        }
        int bg = selected
                ? UiTheme.mix(bed(), accent, PanelSkin.day ? 0.15D : 0.18D)
                : (hovered ? UiTheme.mix(bed(), accent, 0.1D) : bed());
        PanelSkin.fill(gg, x, y, w, h, bg);
        if (hovered || selected) {
            PanelSkin.edge(gg, x, y, w, h, accent);
        } else {
            PanelSkin.fill(gg, x, y + h - 1, w, 1, PanelSkin.day ? 0xD1C9B6 : 0x3E4857);
        }
        PanelSkin.fill(gg, x, y + 2, selected ? 3 : 2, h - 4, accent);
    }

    static void mini(GuiGraphics gg, int x, int y, int size, int icon, boolean hovered) {
        PanelSkin.frame(gg, x, y, size, size, hovered ? 5 : 4);
        int g = Math.min(12, size - 2);
        PanelSkin.glyph(gg, icon, x + (size - g) / 2, y + (size - g) / 2, g, 0);
    }

    static void scroll(GuiGraphics gg, int x, int y, int viewH, int totalH, int offset) {
        if (viewH < 8 || totalH <= viewH) {
            return;
        }
        int thumbH = Compat1201.clamp((long)(viewH * viewH / totalH), 8, viewH);
        PanelSkin.fill(gg, x, y, 2, viewH, PanelSkin.day ? 0xC7BEA9 : 0x3E4857);
        int thumbY = y + Compat1201.clamp((long)offset, 0, totalH - viewH) * (viewH - thumbH) / (totalH - viewH);
        PanelSkin.fill(gg, x, thumbY, 2, thumbH, PanelSkin.day ? sea() : brass());
    }

    static void mark(GuiGraphics gg, int cx, int cy, int col) {
        PanelSkin.fill(gg, cx - 2, cy - 1, 5, 3, col);
        PanelSkin.fill(gg, cx - 1, cy - 2, 3, 5, col);
        PanelSkin.fill(gg, cx - 1, cy - 1, 2, 1, UiTheme.mix(col, 0xFFFFFF, 0.5D));
    }

    static void diagram(GuiGraphics gg, int x, int y, int w, int h, CrowdTeams.Mode mode, int count, double spacing, boolean rich) {
        diagram(gg, x, y, w, h, mode, count, spacing, rich, true);
    }

    static void diagram(GuiGraphics gg, int x, int y, int w, int h, CrowdTeams.Mode mode, int count, double spacing, boolean rich, boolean arrow) {
        if (w < 8 || h < 8) {
            return;
        }
        if (rich) {
            FieldPreview.field(gg, x, y, w, h);
        } else {
            PanelSkin.fill(gg, x, y, w, h, well());
        }
        count = Compat1201.clamp((long)count, 1, 16);
        List<CrowdTeams.Slot> slots = CrowdTeams.slots(mode == null ? CrowdTeams.Mode.COLUMN : mode, count);
        int cx = x + w / 2;
        int cy = y + h / 2;
        double maxAcross = 0.0D;
        double maxAhead = 0.0D;
        for (CrowdTeams.Slot s : slots) {
            maxAcross = Math.max(maxAcross, Math.abs(s.across()));
            maxAhead = Math.max(maxAhead, Math.abs(s.ahead()));
        }
        double pad = rich ? 13.0D : 8.0D;
        double scale = Math.min(
                Math.min(((double)w - pad) / Math.max(1.0D, maxAcross * 2.0D), ((double)h - pad) / Math.max(1.0D, maxAhead * 2.0D)),
                rich ? Compat1201.clamp(13.0D * spacing, 6.0D, 24.0D) : 6.0D
        );
        int dot = Compat1201.clamp((long)(int)Math.floor(scale * 0.64D), 1, rich ? 8 : 3);
        for (int i = 0; i < count; i++) {
            int px;
            int py;
            if (slots.isEmpty()) {
                double r = Math.sqrt(((double)i + 0.35D) / (double)count);
                px = cx + (int)Math.round(Math.cos((double)i * 2.4D) * r * (double)(w - 6) * 0.43D);
                py = cy + (int)Math.round(Math.sin((double)i * 2.4D) * r * (double)(h - 6) * 0.43D);
            } else {
                if (i >= slots.size()) {
                    break;
                }
                px = cx + (int)Math.round(slots.get(i).across() * scale);
                py = cy - (int)Math.round(slots.get(i).ahead() * scale);
            }
            if (rich && dot >= 6 && px - x >= 5 && py - y >= 5 && x + w - px >= 5 && y + h - py >= 5) {
                FieldPreview.pawn(gg, px, py, Math.min(dot + 1, 8), i == 0, arrow);
            } else if (dot >= 5) {
                PanelSkin.edge(gg, px - dot / 2 - 1, py - dot / 2 - 1, dot + 2, dot + 2, well());
                mark(gg, px, py, i == 0 ? brass() : sea());
            } else {
                PanelSkin.fill(gg, px - dot / 2, py - dot / 2, dot, dot, i == 0 ? brass() : sea());
            }
        }
    }

    static void outlineSlot(GuiGraphics gg, CrowdLoadouts.Slot slot, int x, int y, int size) {
        ResourceLocation mark = PanelSkin.day ? DAY_MARK : DARK_MARK;
        if (size >= 12) {
            // Strict 1:1 12x12 pixel slot icon centered for BOTH Dark & Light themes (zero fractional wobble!)
            int ox = x + (size - 12) / 2;
            int oy = y + (size - 12) / 2;
            gg.blit(mark, ox, oy, 12, 12, 66.0F + (float)(30 * slot.ordinal()), 2.0F, 24, 24, 256, 128);
            return;
        }
        gg.blit(mark, x, y, size, size, 66.0F + (float)(30 * slot.ordinal()), 2.0F, 24, 24, 256, 128);
    }
}
