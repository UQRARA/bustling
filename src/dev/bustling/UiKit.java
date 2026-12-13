package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

public final class UiKit {
    public enum BtnState { NORMAL, HOVER, ACTIVE, DISABLED }

    public static final ResourceLocation TEX_PANEL = ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/panel.png");
    public static final ResourceLocation TEX_ICONS = ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/icons.png");
    public static final int FONT_H = 8;
    private static final int PANEL_BANDS = 10;
    public static final int BTN_H = 18;
    private static final int SAFE_INSET = 3;
    private static final int ICON_SIZE = 12;
    private static final int ICON_GAP = 3;
    private static final int ICON_ADVANCE = ICON_SIZE + ICON_GAP;
    private static final String[] LOCK_ROWS = {
            ".####.",
            ".#..#.",
            ".#..#.",
            "######",
            "##..##",
            "######"
    };

    private UiKit() {}

    public static void pushColor(GuiGraphics gg, int rgb) {
        gg.setColor((rgb >> 16 & 255) / 255.0f, (rgb >> 8 & 255) / 255.0f, (rgb & 255) / 255.0f, 1.0f);
    }

    public static void popColor(GuiGraphics gg) {
        gg.setColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    public static void fill(GuiGraphics gg, int x, int y, int w, int h, int argb) {
        if (w <= 0 || h <= 0) return;
        gg.fill(x, y, x + w, y + h, argb);
    }

    public static void fillA(GuiGraphics gg, int x, int y, int w, int h, int rgb, int alpha) {
        fill(gg, x, y, w, h, UiTheme.alpha(rgb, alpha));
    }

    public static void blit(GuiGraphics gg, ResourceLocation tex, int x, int y, int u, int v, int w, int h) {
        if (w <= 0 || h <= 0) return;
        gg.blit(tex, x, y, u, v, w, h);
    }

    public static void blit(GuiGraphics gg, ResourceLocation tex, int x, int y, int u, int v, int w, int h, int tintRgb) {
        if (tintRgb >= 0) pushColor(gg, tintRgb);
        blit(gg, tex, x, y, u, v, w, h);
        if (tintRgb >= 0) popColor(gg);
    }

    public static void nine(GuiGraphics gg, ResourceLocation tex, int u, int v, int srcSize, int corner,
                            int x, int y, int w, int h, int tintRgb) {
        if (w <= 0 || h <= 0) return;
        int c = Math.min(corner, Math.min(w / 2, h / 2));
        if (c != corner) {
            blit(gg, tex, x, y, u, v, w, h, tintRgb);
            return;
        }
        int midW = srcSize - 2 * corner;
        int midH = srcSize - 2 * corner;
        if (tintRgb >= 0) pushColor(gg, tintRgb);
        blit(gg, tex, x, y, u, v, c, c);
        blit(gg, tex, x + w - c, y, u + srcSize - c, v, c, c);
        blit(gg, tex, x, y + h - c, u, v + srcSize - c, c, c);
        blit(gg, tex, x + w - c, y + h - c, u + srcSize - c, v + srcSize - c, c, c);
        for (int dx = c; dx < w - c; dx += midW) {
            int slice = Math.min(midW, w - c - dx);
            blit(gg, tex, x + dx, y, u + c, v, slice, c);
            blit(gg, tex, x + dx, y + h - c, u + c, v + srcSize - c, slice, c);
        }
        for (int dy = c; dy < h - c; dy += midH) {
            int slice = Math.min(midH, h - c - dy);
            blit(gg, tex, x, y + dy, u, v + c, c, slice);
            blit(gg, tex, x + w - c, y + dy, u + srcSize - c, v + c, c, slice);
        }
        if (w - 2 * c > 0 && h - 2 * c > 0) {
            for (int dx = c; dx < w - c; dx += midW) {
                int sw = Math.min(midW, w - c - dx);
                for (int dy = c; dy < h - c; dy += midH) {
                    int sh = Math.min(midH, h - c - dy);
                    blit(gg, tex, x + dx, y + dy, u + c, v + c, sw, sh);
                }
            }
        }
        if (tintRgb >= 0) popColor(gg);
    }

    public static void panel(GuiGraphics gg, int x, int y, int w, int h) {
        if (UiStyle.orbit()) { UiStyle.frame(gg,x,y,w,h); return; }
        for (int i = 0; i < PANEL_BANDS; i++) {
            double t = i / 9.0d;
            int color = t < 0.5d ? UiTheme.lighten(UiTheme.panel, 0.05d * (1.0d - t))
                    : UiTheme.darken(UiTheme.panel, 0.05d * t);
            int y0 = y + (int)((long)h * i / PANEL_BANDS);
            int y1 = y + (int)((long)h * (i + 1) / PANEL_BANDS);
            fill(gg, x, y0, w, y1 - y0, 0xff000000 | color);
        }
        border(gg, x, y, w, h, UiTheme.outline, 2);
        fillA(gg, x + 2, y + 1, w - 4, 1, UiTheme.bevel, 120);
        fillA(gg, x + 1, y + 2, 1, h - 4, UiTheme.bevel, 90);
        fillA(gg, x + 2, y + h - 2, w - 4, 1, UiTheme.shade, 200);
        fillA(gg, x + w - 2, y + 2, 1, h - 4, UiTheme.shade, 160);
        fillA(gg, x + 2, y + 2, 3, 1, UiTheme.copper, 150);
        fillA(gg, x + 2, y + 2, 1, 3, UiTheme.copper, 150);
        fillA(gg, x + w - 5, y + 2, 3, 1, UiTheme.copper, 110);
        fillA(gg, x + w - 3, y + 2, 1, 3, UiTheme.copper, 110);
        // Subtle bottom copper corner ticks balancing the top industrial brackets
        fillA(gg, x + 2, y + h - 3, 3, 1, UiTheme.copper, 80);
        fillA(gg, x + 2, y + h - 5, 1, 3, UiTheme.copper, 80);
        fillA(gg, x + w - 5, y + h - 3, 3, 1, UiTheme.copper, 80);
        fillA(gg, x + w - 3, y + h - 5, 1, 3, UiTheme.copper, 80);
    }

    public static void border(GuiGraphics gg, int x, int y, int w, int h, int rgb, int inset) {
        int argb = 0xff000000 | rgb;
        fill(gg, x + inset, y, w - 2 * inset, 1, argb);
        fill(gg, x + inset, y + h - 1, w - 2 * inset, 1, argb);
        fill(gg, x, y + inset, 1, h - 2 * inset, argb);
        fill(gg, x + w - 1, y + inset, 1, h - 2 * inset, argb);
        for (int i = 0; i < inset; i++) {
            fill(gg, x + inset - 1 - i, y + i, 1, 1, argb);
            fill(gg, x + w - inset + i, y + i, 1, 1, argb);
            fill(gg, x + inset - 1 - i, y + h - 1 - i, 1, 1, argb);
            fill(gg, x + w - inset + i, y + h - 1 - i, 1, 1, argb);
        }
    }

    public static void banner(GuiGraphics gg, int x, int y, int w, int accent) {
        if (UiStyle.orbit()) { UiStyle.banner(gg,x,y,w); return; }
        int tint = lightPanel() ? UiTheme.mix(accent, UiTheme.panel, 0.86d)
                : UiTheme.mix(UiTheme.darken(accent, 0.34d), UiTheme.panel, 0.28d);
        int u = 0, v = 0, s = 8;
        pushColor(gg, tint);
        blit(gg, TEX_PANEL, x, y, u, v, s, 18);
        for (int dx = s; dx < w - s; dx += s) {
            int slice = Math.min(s, w - s - dx);
            blit(gg, TEX_PANEL, x + dx, y, u + s, v, slice, 18);
        }
        blit(gg, TEX_PANEL, x + w - s, y, u + 16, v, s, 18);
        popColor(gg);
        fillA(gg, x + 2, y + 18, w - 4, 1, UiTheme.copper, 120);
    }

    public static void tab(GuiGraphics gg, int x, int y, int w, int h, boolean selected, boolean hovered,
                           int accent, int icon, String label) {
        tab(gg, x, y, w, h, selected, hovered, accent, icon, label, false);
    }

    static void tab(GuiGraphics gg, int x, int y, int w, int h, boolean selected, boolean hovered,
                    int accent, int icon, String label, boolean locked) {
        if (UiStyle.orbit()) {
            fill(gg,x,y,w,h,selected ? UiStyle.SELECTED : hovered ? UiStyle.HOVERED : 0xff000000 | UiTheme.list);
            fill(gg,x,y+h-2,w,2,selected ? 0xffd85220 : 0xffa3afb2);
            if (selected) fill(gg,x,y,3,h-2,0xff203344);
        } else if (selected) {
            fill(gg, x, y, w, h, 0xff000000 | UiTheme.card);
            fillA(gg, x, y, w, 1, UiTheme.bevel, 210);
            fillA(gg, x, y, 1, h, UiTheme.bevel, 110);
            fillA(gg, x + w - 1, y, 1, h, UiTheme.shade, 170);
            fillA(gg, x, y + h - 2, w, 2, accent, 190);
        } else if (hovered) {
            fillA(gg, x, y, w, h, UiTheme.card, 90);
            fillA(gg, x, y, w, 1, UiTheme.bevel, 70);
        }
        int textColor = selected || hovered ? UiTheme.text : UiTheme.muted;
        int iconColor = selected || hovered ? accent : UiTheme.dim;
        int rightReserve = locked ? 10 : 0;
        int safeLeft = x + SAFE_INSET;
        int safeW = Math.max(0, w - 2 * SAFE_INSET - rightReserve);
        int contentH = Math.max(1, h - 2);
        int iconY = y + Math.max(1, (contentH - ICON_SIZE) / 2);
        int textY = y + Math.max(2, (contentH - FONT_H) / 2);
        drawCenteredIconAndText(gg, x, y, w, h, safeLeft, safeW, iconY, textY, icon, label, iconColor, textColor, false);
    }

    public static void lock(GuiGraphics gg, int x, int y, int rgb) {
        for (int row = 0; row < LOCK_ROWS.length; row++) {
            String line = LOCK_ROWS[row];
            for (int col = 0; col < 6; col++) {
                if (line.charAt(col) == '#') fillA(gg, x + col, y + row, 1, 1, rgb, 255);
            }
        }
    }

    public static void button(GuiGraphics gg, int x, int y, int w, int h, BtnState state, int accent,
                              int icon, String label, boolean iconOnly) {
        button(gg, x, y, w, h, state, accent, icon, label, iconOnly, 0);
    }

    static void button(GuiGraphics gg, int x, int y, int w, int h, BtnState state, int accent,
                       int icon, String label, boolean iconOnly, int rightReserve) {
        if (UiStyle.orbit()) UiStyle.key(gg,x,y,w,h,state);
        else {
            int bg = switch (state) {
                case HOVER -> UiTheme.lighten(UiTheme.button, 0.18d);
                case DISABLED -> lightPanel() ? UiTheme.mix(UiTheme.button, UiTheme.panel, 0.6d)
                        : UiTheme.darken(UiTheme.button, 0.25d);
                case ACTIVE -> UiTheme.lighten(UiTheme.button, 0.06d);
                case NORMAL -> UiTheme.button;
            };
            nine(gg, TEX_PANEL, 32, 0, 12, 4, x, y, w, h, bg);
            if (state == BtnState.HOVER) {
                fillA(gg, x + 3, y + 1, w - 6, 1, UiTheme.lighten(bg, 0.5d), 120);
            }
            if (state == BtnState.ACTIVE) {
                fillA(gg, x + 2, y + 2, w - 4, h - 4, accent, 52);
                fillA(gg, x + 3, y + h - 3, w - 6, 1, accent, 170);
            }
        }
        int textColor = state == BtnState.DISABLED ? UiTheme.dim : UiTheme.text;
        int iconColor = state == BtnState.DISABLED ? UiTheme.dim : (state == BtnState.ACTIVE ? accent : UiTheme.text);
        int iconY = y + (h - ICON_SIZE) / 2;
        if (iconOnly) {
            if (state == BtnState.DISABLED) {
                lock(gg, x + (w - 6) / 2, y + (h - 6) / 2, iconColor);
            } else if (icon >= 0) {
                drawFittedIcon(gg, icon, x, y, w, h, iconColor);
            }
            return;
        }
        boolean hasText = label != null && !label.isEmpty();
        if (icon >= 0 && !hasText) {
            if (state == BtnState.DISABLED) lock(gg, x + (w - 6) / 2, y + (h - 6) / 2, iconColor);
            else drawFittedIcon(gg, icon, x, y, w, h, iconColor);
            return;
        }
        int safeLeft = x + SAFE_INSET;
        int safeW = Math.max(0, w - 2 * SAFE_INSET - Math.max(0, rightReserve));
        int textY = y + (h - FONT_H) / 2;
        if (icon < 0 && state == BtnState.DISABLED && hasText) {
            lock(gg, safeLeft + 1, y + (h - 6) / 2, iconColor);
            safeLeft += 9;
            safeW = Math.max(0, safeW - 9);
        }
        drawCenteredIconAndText(gg, x, y, w, h, safeLeft, safeW, iconY, textY,
                icon, label, iconColor, textColor, state == BtnState.DISABLED);
    }

    private static void drawCenteredIconAndText(GuiGraphics gg, int bx, int by, int bw, int bh,
                                                int safeLeft, int safeW, int iconY, int textY,
                                                int icon, String label, int iconColor, int textColor, boolean disabledLock) {
        if (bw <= 2 || bh <= 2) return;
        Font font = Minecraft.getInstance().font;
        String raw = label == null ? "" : label;
        boolean hasIcon = icon >= 0;
        int maxTextW = Math.max(0, safeW - (hasIcon ? ICON_ADVANCE : 0));
        String drawn = raw.isEmpty() ? "" : ellipsis(font, raw, maxTextW);
        int textW = drawn.isEmpty() ? 0 : font.width(drawn);

        int clipTop = bh <= ICON_SIZE ? by : by + 1;
        int clipBottom = bh <= ICON_SIZE ? by + bh : by + bh - 1;
        gg.enableScissor(bx + 1, clipTop, bx + bw - 1, clipBottom);
        try {
            if (hasIcon && textW > 0) {
                int totalW = ICON_ADVANCE + textW;
                int startX = safeLeft + Math.max(0, (safeW - totalW) / 2);
                if (disabledLock) lock(gg, startX + 3, iconY + 3, iconColor);
                else icon(gg, icon, startX, iconY, iconColor);
                gg.drawString(font, drawn, startX + ICON_ADVANCE, textY, textColor, !lightPanel());
            } else if (hasIcon) {
                int ix = safeLeft + Math.max(0, (safeW - ICON_SIZE) / 2);
                if (disabledLock) lock(gg, ix + 3, iconY + 3, iconColor);
                else icon(gg, icon, ix, iconY, iconColor);
            } else if (textW > 0) {
                int tx = safeLeft + Math.max(0, (safeW - textW) / 2);
                gg.drawString(font, drawn, tx, textY, textColor, !lightPanel());
            }
        } finally {
            gg.disableScissor();
        }
    }

    public static void field(GuiGraphics gg, int x, int y, int w, int h, int rgb) {
        if (UiStyle.orbit()) { UiStyle.field(gg,x,y,w,h,rgb); return; }
        nine(gg, TEX_PANEL, 72, 0, 12, 4, x, y, w, h, rgb);
        fillA(gg, x + 2, y + 1, w - 4, 1, 0, 46);
        fillA(gg, x + 1, y + 2, 1, h - 4, 0, 34);
        fillA(gg, x + 2, y + h - 2, w - 4, 1, 0xffffff, 18);
        fillA(gg, x + w - 2, y + 2, 1, h - 4, 0xffffff, 12);
    }

    public static void listBox(GuiGraphics gg, int x, int y, int w, int h) {
        field(gg, x, y, w, h, UiTheme.list);
    }

    public static void shadow(GuiGraphics gg, int x, int y, int w, int h) {
        fillA(gg, x + 3, y + 3, w, h, 0, 34);
        fillA(gg, x + 2, y + 2, w, h, 0, 52);
        fillA(gg, x + 1, y + 1, w, h, 0, 72);
    }

    public static void rule(GuiGraphics gg, int x, int y, int w) {
        if (w <= 4) return;
        fillA(gg, x + 2, y, w - 4, 1, UiTheme.copper, 150);
        fillA(gg, x + 2, y + 1, w - 4, 1, UiTheme.shade, 120);
        // Crisp 1px copper rivet dots at rule ends
        fillA(gg, x, y, 1, 1, UiTheme.copper, 110);
        fillA(gg, x + w - 1, y, 1, 1, UiTheme.copper, 110);
    }

    /** Recessed dark-slate grouping card with subtle bevel and optional left accent rail. */
    public static void sectionCard(GuiGraphics gg, UiRect rect, int accent) {
        if (rect == null || rect.isEmpty()) return;
        int x = rect.x(), y = rect.y(), w = rect.w(), h = rect.h();
        fillA(gg, x, y, w, h, UiTheme.card, 110);
        fillA(gg, x, y, w, 1, UiTheme.bevel, 65);
        fillA(gg, x, y + h - 1, w, 1, UiTheme.shade, 150);
        fillA(gg, x, y, 1, h, UiTheme.bevel, 45);
        fillA(gg, x + w - 1, y, 1, h, UiTheme.shade, 120);
        if (accent >= 0 && h > 4) {
            fillA(gg, x + 1, y + 2, 2, h - 4, accent, 175);
        }
    }

    /**
     * Draws a safe-width left label (optional 12x12 icon + truncated text) paired with a right-aligned control.
     * Automatically drops the icon when tight so text never collides with the control.
     */
    public static void labeledRow(GuiGraphics gg, Font font, UiRect row, int controlW, int gap,
                                  int icon, String label, int iconColor, int textColor) {
        if (row == null || row.isEmpty() || label == null || label.isEmpty()) return;
        UiRect labelArea = row.trimRight(controlW, gap);
        if (labelArea.w() <= 4) return;
        try (var clip = UiScissor.push(gg, labelArea)) {
            int tx = labelArea.x();
            int avail = labelArea.w();
            if (icon >= 0 && font.width(label) + ICON_ADVANCE + 1 <= avail) {
                icon(gg, icon, tx, labelArea.y() + (labelArea.h() - ICON_SIZE) / 2, iconColor);
                tx += ICON_ADVANCE + 1;
                avail -= ICON_ADVANCE + 1;
            }
            String fitted = ellipsis(font, label, avail);
            if (!fitted.isEmpty()) {
                text(gg, fitted, tx, labelArea.y() + (labelArea.h() - FONT_H) / 2, textColor);
            }
        }
    }

    /** Draws a compact right-aligned status pill badge. Returns the drawn width. */
    public static int badge(GuiGraphics gg, Font font, int rightX, int y, String label, int accent) {
        if (label == null || label.isEmpty()) return 0;
        int tw = font.width(label);
        int bw = tw + 8;
        int bx = rightX - bw;
        fillA(gg, bx, y, bw, 11, UiTheme.field, 210);
        fillA(gg, bx, y, bw, 11, accent, 42);
        gg.renderOutline(bx, y, bw, 11, UiTheme.alpha(accent, 155));
        text(gg, label, bx + 4, y + 2, accent);
        return bw;
    }

    public static void led(GuiGraphics gg, int x, int y, boolean on, int accent) {
        if (UiStyle.orbit()) {
            fill(gg,x-1,y,8,6,0xff304653);
            fill(gg,x,y+1,6,4,on ? 0xff309286 : 0xffa5b0af);
            fill(gg,x+(on?3:0),y+1,3,4,0xff000000 | UiTheme.bevel);
            return;
        }
        blit(gg, TEX_PANEL, x, y, on ? 174 : 184, 0, 6, 6, on ? accent : UiTheme.dim);
    }

    public static void chevron(GuiGraphics gg, int dir, int x, int y, int rgb) {
        int u = switch (dir) {
            case 0 -> 198;
            case 1 -> 208;
            case 2 -> 218;
            default -> 228;
        };
        blit(gg, TEX_PANEL, x, y, u, 0, 6, 6, rgb);
    }

    private static void drawFittedIcon(GuiGraphics gg, int icon, int x, int y, int w, int h, int color) {
        int maxSpan = Math.max(4, Math.min(w - 4, h - 4));
        if (maxSpan >= ICON_SIZE) {
            icon(gg, icon, x + (w - ICON_SIZE) / 2, y + (h - ICON_SIZE) / 2, color);
            return;
        }
        float scale = maxSpan / (float) ICON_SIZE;
        float drawn = ICON_SIZE * scale;
        gg.pose().pushPose();
        gg.pose().translate(x + (w - drawn) * 0.5f, y + (h - drawn) * 0.5f, 0);
        gg.pose().scale(scale, scale, 1f);
        icon(gg, icon, 0, 0, color);
        gg.pose().popPose();
    }

    public static void icon(GuiGraphics gg, int index, int x, int y, int rgb) {
        if (index < 0) return;
        int[] uv = UiIcons.uv(index);
        if (UiStyle.orbit()) {
            // The day atlas already has its own ink and signal colors. Applying a second tint
            // would collapse its highlights and strokes into one dark silhouette.
            int bank = rgb == UiTheme.dim ? 64 : 0;
            blit(gg, UiStyle.ICONS, x, y, uv[0], uv[1] + bank, ICON_SIZE, ICON_SIZE);
            return;
        }
        blit(gg, TEX_ICONS, x, y, uv[0], uv[1], ICON_SIZE, ICON_SIZE, rgb);
    }

    public static int text(GuiGraphics gg, String s, int x, int y, int rgb) {
        return gg.drawString(Minecraft.getInstance().font, s, x, y, rgb, !lightPanel());
    }

    public static int textCenter(GuiGraphics gg, String s, int cx, int y, int rgb) {
        Font font = Minecraft.getInstance().font;
        return gg.drawString(font, s, cx - font.width(s) / 2, y, rgb, !lightPanel());
    }

    public static int textRight(GuiGraphics gg, String s, int rx, int y, int rgb) {
        Font font = Minecraft.getInstance().font;
        return gg.drawString(font, s, rx - font.width(s), y, rgb, !lightPanel());
    }

    public static String ellipsis(Font font, String s, int maxW) {
        if (maxW <= 0) return "";
        if (font.width(s) <= maxW) return s;
        int target = maxW - font.width("…");
        if (target < 0) return "";
        int lo = 0, hi = s.codePointCount(0, s.length());
        while (lo < hi) {
            int mid = lo + (hi - lo + 1) / 2;
            int end = s.offsetByCodePoints(0, mid);
            if (font.width(s.substring(0, end)) <= target) lo = mid;
            else hi = mid - 1;
        }
        return s.substring(0, s.offsetByCodePoints(0, lo)) + "…";
    }

    public static void tooltip(GuiGraphics gg, String text, int x, int y) {
        UiKit2.tooltip(gg, text, x, y);
    }

    private static boolean lightPanel() {
        return (UiTheme.panel >> 16 & 255) * 299 + (UiTheme.panel >> 8 & 255) * 587 + (UiTheme.panel & 255) * 114 >= 160000;
    }
}
