package dev.bustling;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

final class PanelSkin {
    static final int[] STOCK = new int[]{3818321, 4542303, 2765117, 2699323, 1514274, 7042696, 2501943, 4937062, 5924217, 15920870, 12173774, 10134450, 13084031, 8835030, 15191943, 9883556, 15178384};
    static final int[] DARK = new int[]{0x293139, 0x37414A, 0x202930, 0x242B35, 0x151920, 0x586578, 0x20252E, 0x414D56, 0x52616A, 0xF2F1E9, 0xCBD2D4, 0x99A4AB, 0xB5873B, 0x73BFD0, 0xD6B060, 0x6EB87E, 0xD46E66};
    static final int[] DAY = new int[]{0xDED4BE, 0xF0E8D6, 0xFAF7F0, 0xEAE3D3, 0x3D342A, 0xB5863C, 0xB5AB96, 0xE2D9C5, 0xEBE3D1, 0x2E2C26, 0x504838, 0x736957, 0xB5863C, 0x415D78, 0xA37424, 0x387556, 0xA1423B};
    static final ArrayDeque<int[]> saved = new ArrayDeque();
    static boolean day;
    static boolean hc;
    static boolean small;
    private static int amberLevel;
    static boolean nativeFont;
    static final Map<String, Component> normal = new HashMap<>();
    static final Map<String, Component> strong = new HashMap<>();
    static final Map<String, Component> mini = new HashMap<>();
    static final Style SIGN = Style.EMPTY.withFont(id("sign"));
    static final Style SIGNAL = Style.EMPTY.withFont(id("signal"));
    static final Style SMALL = Style.EMPTY.withFont(id("small"));
    static final ResourceLocation FOUNDRY = tex("foundry_workbench");
    static final ResourceLocation ORBIT = tex("orbit_workbench");
    static final ResourceLocation INK = tex("foundry_glyphs");
    static final ResourceLocation INK_L = tex("orbit_glyphs");

    private PanelSkin() {
    }

    static ResourceLocation id(String var0) {
        return ResourceLocation.fromNamespaceAndPath("bustling", var0);
    }

    static ResourceLocation tex(String var0) {
        return id("textures/gui/" + var0 + ".png");
    }

    static ResourceLocation paper() {
        return day ? ORBIT : FOUNDRY;
    }

    static Minecraft mc() {
        return Minecraft.getInstance();
    }

    static Font font() {
        return mc().font;
    }

    static int[] capture() {
        return new int[]{UiTheme.panel, UiTheme.card, UiTheme.field, UiTheme.list, UiTheme.outline, UiTheme.bevel, UiTheme.shade, UiTheme.button, UiTheme.hover, UiTheme.text, UiTheme.muted, UiTheme.dim, UiTheme.copper, UiTheme.area, UiTheme.path, UiTheme.walk, UiTheme.delete};
    }

    static void apply(int[] var0) {
        UiTheme.panel = var0[0];
        UiTheme.card = var0[1];
        UiTheme.field = var0[2];
        UiTheme.list = var0[3];
        UiTheme.outline = var0[4];
        UiTheme.bevel = var0[5];
        UiTheme.shade = var0[6];
        UiTheme.button = var0[7];
        UiTheme.hover = var0[8];
        UiTheme.text = var0[9];
        UiTheme.muted = var0[10];
        UiTheme.dim = var0[11];
        UiTheme.copper = var0[12];
        UiTheme.area = var0[13];
        UiTheme.path = var0[14];
        UiTheme.walk = var0[15];
        UiTheme.delete = var0[16];
    }

    static void begin(boolean var0) {
        int[] var1 = capture();
        saved.push(var1);
        day = var0;
        // One sample per frame keeps all three custom indicators in phase.
        amberLevel = (int)Math.round(15.5 - 15.5 * Math.cos((net.minecraft.Util.getMillis() % 2800L) * (Math.PI * 2 / 2800.0)));
        hc = mc().options.highContrast().get();
        nativeFont = mc().options.forceUnicodeFont().get();
        small = mc().getWindow().getGuiScale() < 1.99D;
        int[] var2 = (int[])(day ? DAY : DARK).clone();
        if (!day && !hc) {
            for(int var3 = 0; var3 < var1.length; ++var3) {
                if ((var1[var3] & 16777215) != STOCK[var3]) {
                    var2[var3] = var1[var3];
                }
            }
        }

        if (hc) {
            var2[9] = var2[10] = var2[11] = day ? 399657 : 16777215;
            var2[5] = day ? 16777215 : 12964309;
        }

        apply(var2);
    }

    static void end() {
        if (!saved.isEmpty()) {
            apply((int[])saved.pop());
        }

        if (saved.isEmpty()) {
            nativeFont = false;
            small = false;
            hc = false;
            day = false;
        }

    }

    static int accent(int var0) {
        int var1 = var0 & 16777215;
        if (var1 != (UiTheme.area & 16777215) && var1 != (UiTheme.path & 16777215) && var1 != (UiTheme.walk & 16777215) && var1 != (UiTheme.delete & 16777215)) {
            int var10000;
            switch (var1) {
                case 8828630:
                case 8835030:
                case 10207956:
                    var10000 = UiTheme.area;
                    break;
                case 9091500:
                case 9164965:
                case 9686698:
                case 9883556:
                case 12686323:
                    var10000 = UiTheme.walk;
                    break;
                case 14704728:
                case 15178384:
                case 15250050:
                case 15306129:
                    var10000 = UiTheme.delete;
                    break;
                default:
                    var10000 = day ? 9978138 : (var1 < 4210752 ? UiTheme.copper : var1);
            }

            return var10000;
        } else {
            return var1;
        }
    }

    static void fill(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        if (var3 > 0 && var4 > 0) {
            var0.fill(var1, var2, var1 + var3, var2 + var4, var5 | -16777216);
        }

    }

    static void edge(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        if (var3 >= 2 && var4 >= 2) {
            fill(var0, var1 + 1, var2, var3 - 2, 1, var5);
            fill(var0, var1 + 1, var2 + var4 - 1, var3 - 2, 1, var5);
            fill(var0, var1, var2 + 1, 1, var4 - 2, var5);
            fill(var0, var1 + var3 - 1, var2 + 1, 1, var4 - 2, var5);
        }
    }

    static void tile(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, int var6, int var7, int var8) {
        if (var3 > 0 && var4 > 0 && var7 > 0 && var8 > 0) {
            var0.blit(paper(), var1, var2, var3, var4, (float)var5, (float)var6, var7, var8, 512, 256);
        }

    }

    static void blit1to1(GuiGraphics gg, int x, int y, int u, int v, int w, int h) {
        if (w > 0 && h > 0) {
            gg.blit(paper(), x, y, w, h, (float) u, (float) v, w, h, 512, 256);
        }
    }

    static void frame(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        if (var3 < 1 || var4 < 1) return;
        int sx = var5 % 6 * 52;
        int sy = 40 + var5 / 6 * 44;
        // Strict 1:1 Minecraft/Create pixel tiled 9-slice on 24x24 sprites for BOTH Dark & Light themes (ZERO scaling/stretching!)
        int srcS = 24;
        int c = Math.min(var5 == 0 ? 4 : 3, Math.min(var3 / 2, var4 / 2));
        if (c < 2) {
            blit1to1(var0, var1, var2, sx, sy, Math.min(var3, srcS), Math.min(var4, srcS));
            return;
        }
        int mid = srcS - 2 * c;
        blit1to1(var0, var1, var2, sx, sy, c, c);
        blit1to1(var0, var1 + var3 - c, var2, sx + srcS - c, sy, c, c);
        blit1to1(var0, var1, var2 + var4 - c, sx, sy + srcS - c, c, c);
        blit1to1(var0, var1 + var3 - c, var2 + var4 - c, sx + srcS - c, sy + srcS - c, c, c);
        for (int dx = c; dx < var3 - c; dx += mid) {
            int sw = Math.min(mid, var3 - c - dx);
            blit1to1(var0, var1 + dx, var2, sx + c, sy, sw, c);
            blit1to1(var0, var1 + dx, var2 + var4 - c, sx + c, sy + srcS - c, sw, c);
        }
        for (int dy = c; dy < var4 - c; dy += mid) {
            int sh = Math.min(mid, var4 - c - dy);
            blit1to1(var0, var1, var2 + dy, sx, sy + c, c, sh);
            blit1to1(var0, var1 + var3 - c, var2 + dy, sx + srcS - c, sy + c, c, sh);
        }
        for (int dx = c; dx < var3 - c; dx += mid) {
            int sw = Math.min(mid, var3 - c - dx);
            for (int dy = c; dy < var4 - c; dy += mid) {
                int sh = Math.min(mid, var4 - c - dy);
                blit1to1(var0, var1 + dx, var2 + dy, sx + c, sy + c, sw, sh);
            }
        }
    }

    static void panel(GuiGraphics var0, int var1, int var2, int var3, int var4) {
        if (var3 >= 8 && var4 >= 8) {
            frame(var0, var1, var2, var3, var4, 0);
            if (UiTheme.panel != (day ? DAY : DARK)[0]) {
                fill(var0, var1 + 3, var2 + 3, var3 - 6, var4 - 6, UiTheme.panel);
            }
        }
    }

    static void background(GuiGraphics var0, UiScreen var1) {
        if (var1.drawBackdrop() && !hc && var1.panelH >= 40 && var1.panelW >= 70) {
            int bx = var1.left + 4;
            int by = var1.top + 22;
            int bw = var1.panelW - 8;
            int bh = var1.panelH - 26;
            // Quiet, low-noise 1:1 16px Create drafting grid (decluttered, no distracting corner ticks)
            int gridCol = day ? 0xB8AE9A : 0x525E70;
            int gridAlpha = day ? 12 : 8;
            for (int gx = bx + 16; gx < bx + bw - 2; gx += 16) {
                UiKit.fillA(var0, gx, by + 1, 1, bh - 2, gridCol, gridAlpha);
            }
            for (int gy = by + 16; gy < by + bh - 2; gy += 16) {
                UiKit.fillA(var0, bx + 1, gy, bw - 2, 1, gridCol, gridAlpha);
            }
        }
    }

    static void banner(GuiGraphics var0, int var1, int var2, int var3, int var4) {
        if (var3 > 0) {
            fill(var0, var1, var2, var3, 17, day ? 0x304254 : 0x20282F);
            fill(var0, var1, var2, var3, 1, day ? 0x485B6C : 0x364149);
            fill(var0, var1, var2 + 16, var3, 1, day ? 0x26394A : 0x151C22);
            fill(var0, var1, var2 + 17, var3, 1, day ? 0xB09562 : 0xB5873B);
        }
    }

    static void glyph(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        if (var1 >= 0 && var1 < 80 && var4 >= 4) {
            int u = var1 % 16 * 32 + 4;
            int v = var1 / 16 * 32 + 4 + 160 * var5;
            ResourceLocation sheet = day ? INK_L : INK;
            // Strict 1:1 12x12 Minecraft/Create pixel icon for BOTH Dark & Light themes (ZERO stretching or squashing!)
            if (var4 >= 10) {
                int ox = var2 + (var4 - 12) / 2;
                int oy = var3 + (var4 - 12) / 2;
                var0.blit(sheet, ox, oy, 12, 12, (float) u, (float) v, 12, 12, 512, 640);
            } else {
                var0.blit(sheet, var2, var3, var4, var4, (float) u, (float) v, 12, 12, 512, 640);
            }
        }
    }

    static void bands(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        // Keep header bar completely clean & uncluttered in BOTH Dark & Light themes
    }

    static void title(GuiGraphics var0, UiScreen var1, int var2, int var3) {
        int var4 = var1.left + var1.bannerInset();
        int var5 = var1.top + var1.bannerInset();
        int var6 = var3 - var2;
        if (var6 >= 6) {
            int var7 = var1.titleIcon();
            if (var1 instanceof WorldScreen) {
                var7 = 60;
            } else if (var1 instanceof InfoPointScreen) {
                var7 = 47;
            } else if (var1 instanceof CopyFilterScreen) {
                var7 = 53;
            } else if (var1 instanceof CrowdMountScreen) {
                var7 = 57;
            } else if (var1 instanceof CrowdSeatScreen) {
                var7 = 56;
            } else if (var1 instanceof RainGearScreen) {
                var7 = 55;
            } else if (var1 instanceof MapPlannerScreen) {
                var7 = 54;
            }

            int var8 = var7 >= 0 && var6 >= 60 ? 16 : 0;
            String var9 = UiKit.ellipsis(font(), var1.titleText(), Math.max(0, var6 - var8 - 2));
            int var10 = font().width(var9) + var8;
            int var11 = Math.max(var2, Math.min(var1.left + (var1.panelW - var10) / 2, var3 - var10));
            int var12 = day ? 16448752 : 16771256;
            if (var8 > 0) {
                glyph(var0, var7, var11, var5 + 3, 12, 3);
            }

            lettering(var0, var9, var11 + var8, var5 + 5, var12, true);
        }
    }

    static int lettering(GuiGraphics var0, String var1, int var2, int var3, int var4, boolean var5) {
        return bitmap(var0, var1, var2, var3, var4, var5, nativeFont || saved.isEmpty(), small);
    }

    static int bitmap(GuiGraphics var0, String var1, int var2, int var3, int var4, boolean var5, boolean var6, boolean var7) {
        if (var1 != null && !var1.isEmpty()) {
            Font var8 = font();
            if (!var6 && var1.indexOf(167) < 0 && var1.chars().anyMatch((var0x) -> var0x >= 19968 && var0x <= 40959)) {
                Map var9 = var7 ? mini : (var5 ? strong : normal);
                Object var10 = (Component)var9.get(var1);
                if (var10 == null) {
                    var10 = Component.literal(var1).setStyle(var7 ? SMALL : (var5 ? SIGNAL : SIGN));
                    if (var9.size() > 1024) {
                        var9.clear();
                    }

                    var9.put(var1, var10);
                }

                if (var8.width((FormattedText)var10) == var8.width(var1)) {
                    return var0.drawString(var8, (Component)var10, var2, var3, var4, false);
                }
            }

            return var0.drawString(var8, var1, var2, var3, var4, false);
        } else {
            return var2;
        }
    }

    static int text(GuiGraphics var0, String var1, int var2, int var3, int var4) {
        return lettering(var0, var1, var2, var3, var4, false);
    }

    static int textCenter(GuiGraphics var0, String var1, int var2, int var3, int var4) {
        return text(var0, var1, var2 - font().width(var1) / 2, var3, var4);
    }

    static int textRight(GuiGraphics var0, String var1, int var2, int var3, int var4) {
        return text(var0, var1, var2 - font().width(var1), var3, var4);
    }

    static void icon(GuiGraphics var0, int var1, int var2, int var3, int var4) {
        glyph(var0, var1, var2, var3, 12, var4 == UiTheme.dim ? 1 : 0);
    }

    static void field(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        frame(var0, var1, var2, var3, var4, 2);
        if ((var5 & 16777215) != (UiTheme.field & 16777215)) {
            fill(var0, var1 + 2, var2 + 2, var3 - 4, var4 - 4, var5);
        }

    }

    static void sectionCard(GuiGraphics var0, UiRect var1, int var2) {
        if (var1 != null && !var1.isEmpty()) {
            frame(var0, var1.x(), var1.y(), var1.w(), var1.h(), 1);
            if (UiTheme.card != (day ? DAY : DARK)[1]) {
                fill(var0, var1.x() + 2, var1.y() + 2, var1.w() - 4, var1.h() - 4, UiTheme.card);
            }

            if (var2 >= 0 && var1.h() >= 10) {
                fill(var0, var1.x() + 1, var1.y() + 3, 1, var1.h() - 6, accent(var2));
            }

        }
    }

    static void rule(GuiGraphics var0, int var1, int var2, int var3) {
        if (var3 >= 6) {
            fill(var0, var1, var2, var3, 1, day ? 0xC4BBA6 : 0x1D232C);
            fill(var0, var1, var2 + 1, var3, 1, day ? 0xF7F3E8 : 0x424C5C);
        }
    }

    static void led(GuiGraphics var0, int var1, int var2, boolean var3, int var4) {
        int var5 = var3 ? (day ? 485460 : 7923885) : (day ? 4809589 : 8557465);
        fill(var0, var1, var2 + 1, 6, 4, UiTheme.outline);
        fill(var0, var1 + 1, var2, 4, 6, UiTheme.outline);
        fill(var0, var1 + 1, var2 + 1, 4, 4, var5);
        if (var3) {
            fill(var0, var1 + 1, var2 + 1, 3, 1, day ? 8639684 : 15335396);
        } else {
            fill(var0, var1 + 2, var2 + 2, 2, 2, UiTheme.outline);
        }

    }

    private static final String[] LOCK_ROWS = new String[]{
        ".####.", ".#..#.", ".#..#.", "######", "##..##", "######"
    };

    static void lock(GuiGraphics var0, int var1, int var2, int var3) {
        // Strict 1:1 6x6 0.18 pixel padlock for BOTH Dark & Light themes (zero scaling, zero recursion!)
        for (int ry = 0; ry < LOCK_ROWS.length; ry++) {
            String row = LOCK_ROWS[ry];
            for (int rx = 0; rx < row.length(); rx++) {
                if (row.charAt(rx) == '#') {
                    fill(var0, var1 + rx, var2 + ry, 1, 1, var3);
                }
            }
        }
    }

    static void chevron(GuiGraphics var0, int var1, int var2, int var3, int var4) {
        blit1to1(var0, var2, var3, 208 + 16 * (var1 & 3), 132, 6, 6);
    }

    static int badge(GuiGraphics var0, Font var1, int var2, int var3, String var4, int var5) {
        if (var4 != null && !var4.isEmpty()) {
            int var6 = var1.width(var4) + 8;
            int var7 = var2 - var6;
            int var8 = accent(var5);
            int var9 = day ? 0xE3DBC6 : 0x2B353C;
            fill(var0, var7 + 1, var3, var6 - 2, 11, var9);
            fill(var0, var7, var3 + 1, var6, 9, var9);
            edge(var0, var7, var3, var6, 11, UiTheme.mix(var8, var9, 0.68D));
            lettering(var0, var4, var7 + 4, var3 + 2, day ? 0x2E2C26 : 0xF2F1E9, false);
            return var6;
        } else {
            return 0;
        }
    }

    static void labeledRow(GuiGraphics var0, Font var1, UiRect var2, int var3, int var4, int var5, String var6, int var7, int var8) {
        if (var2 != null && !var2.isEmpty() && var6 != null && !var6.isEmpty()) {
            UiRect var9 = var2.trimRight(var3, var4);
            if (var9.w() >= 4) {
                int var10 = var9.x();
                int var11 = var9.y();
                int var12 = var9.w();
                int var13 = var9.h();
                int var14 = var1.width(var6);
                int var15 = var14 + 19 <= var12 ? 4 : 0;
                if (var5 == 11 && var6.equals(Texts.tr("tool.speed_max"))) {
                    var5 = 62;
                }

                if (var5 == 16 && var6.equals(Texts.tr("point.type"))) {
                    var5 = 47;
                }

                if (var5 == 13 && var6.equals(Texts.tr("world.push_radius"))) {
                    var5 = 78;
                }

                if (var5 == 26 && (var6.equals(Texts.tr("point.radius")) || var6.equals(Texts.tr("common.radius")))) {
                    var5 = 78;
                }

                if (var5 == 33 && (var6.equals(Texts.tr("world.active_radius_short")) || var6.equals(Texts.tr("common.radius")))) {
                    var5 = 78;
                }

                if (var5 == 32 && var6.equals(Texts.tr("world.visible_radius_short"))) {
                    var5 = 67;
                }

                if (var5 >= 0 && var14 + 15 <= var12) {
                    int var16 = Math.min(var13, 12);
                    glyph(var0, var5, var10 + var15, var11 + (var13 - var16) / 2, var16, 0);
                    var10 += 15 + var15;
                    var12 -= 15 + var15;
                } else if (var14 + 2 <= var12) {
                    var10 += 2;
                    var12 -= 2;
                }

                lettering(var0, UiKit.ellipsis(var1, var6, var12), var10, var11 + (var13 - 8) / 2, var8, false);
            }
        }
    }

    static void caption(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, String var6, boolean var7, int var8, int var9, boolean var10) {
        if (var3 >= 4 && var4 >= 4) {
            if (!var7 && var6 != null && !var6.isEmpty()) {
                Font var17 = font();
                int var12 = var3 - 4;
                int var13 = Math.min(12, var4 - 2);
                int var14 = var5 >= 0 && var17.width(var6) + var13 + 3 <= var12 ? var13 + 3 : 0;
                String var15 = UiKit.ellipsis(var17, var6, var12 - var14);
                int var16 = var1 + (var3 - var17.width(var15) - var14) / 2;
                if (var14 > 0) {
                    glyph(var0, var5, var16, var2 + (var4 - var13) / 2, var13, var9);
                }

                lettering(var0, var15, var16 + var14, var2 + (var4 - 8) / 2, var8, var10);
            } else {
                int var11 = Math.min(12, Math.min(var3, var4) - 2);
                glyph(var0, var5, var1 + (var3 - var11) / 2, var2 + (var4 - var11) / 2, var11, var9);
            }
        }
    }

    private static void headerIcon(GuiGraphics g, int id, int x, int y, int w, int h) {
        ResourceLocation atlas = day ? INK_L : INK;
        int u = (id % 16) * 32 + 20;
        int v = (id / 16) * 32 + 484;
        g.blit(atlas, x + (w - 8) / 2, y + (h - 8) / 2, 8, 8, (float)u, (float)v, 8, 8, 512, 640);
    }

    static void toggleIcon(GuiGraphics var0, int var1, int var2, int var3, int var4, boolean var5) {
        frame(var0, var1, var2, var3, var4, var5 ? 10 : 9);
        headerIcon(var0, day ? 59 : 58, var1, var2, var3, var4);
    }

    static void tab(GuiGraphics var0, int var1, int var2, int var3, int var4, boolean var5, boolean var6, int var7, int var8, String var9, boolean var10) {
        boolean var11 = var5 && !var10;
        boolean var12 = var11 && var8 == 2;
        int var13 = var10 ? 7 : (var12 ? 8 : (var11 ? 6 : (var6 ? 5 : 4)));
        frame(var0, var1, var2, var3, var4, var13);
        if (var11 && !var12 && var3 >= 68 && var4 >= 14 && !hc) {
            // Only the active tab carries paired end stops. Leave the central caption untouched.
            int stop = day ? 0xC3B493 : 0x88663D;
            fill(var0, var1 + 3, var2 + 4, 1, var4 - 8, stop);
            fill(var0, var1 + var3 - 4, var2 + 4, 1, var4 - 8, stop);
        }
        if (var6 && var11) {
            edge(var0, var1, var2, var3, var4, day ? 0xDFBE74 : 0xF5D996);
        }

        int var14 = var10 ? UiTheme.dim : (var12 ? 0xF7F5EE : (var11 ? (day ? 0xF7F5EE : 0x1F140A) : UiTheme.text));
        int var15 = var10 ? 10 : 0;
        caption(var0, var1, var2, var3 - var15, var4, var8, var9, false, var14, var10 ? 1 : (var12 ? 3 : (var11 ? 2 : 0)), var11);
        if (var10) {
            lock(var0, var1 + var3 - 10, var2 + (var4 - 6) / 2, var14);
        }
    }

    static void button(GuiGraphics var0, int var1, int var2, int var3, int var4, UiKit.BtnState var5, int var6, int var7, String var8, boolean var9, int var10) {
        boolean var11 = var5 == UiKit.BtnState.DISABLED;
        boolean var12 = var5 == UiKit.BtnState.HOVER;
        boolean var13 = var5 == UiKit.BtnState.ACTIVE;
        boolean var14 = var4 == 14 && var3 <= 16 && (var7 == 17 || var7 == 19 || var7 == 22 || var7 == 30 || var7 == 43 || var7 == 44 || var7 == 40 || var7 == 20 || var7 == 53);
        boolean var15 = (var7 == 2 || var7 == 18 || var7 == 29) && !var11 && (var12 || var13);
        int var16 = var11 ? (var14 && day ? 9 : 7) : (var14 ? (var12 ? 10 : 9) : (var15 ? 8 : (var13 ? 6 : (var12 ? 5 : 4))));
        if (var14 && var12 && var7 == 19) {
            var16 = 8;
            var15 = true;
        }

        frame(var0, var1, var2, var3, var4, var16);
        if (var14 && !var11 && var3 >= 12 && (var9 || var8 == null || var8.isEmpty())) {
            headerIcon(var0, var7, var1, var2, var3, var4);
            return;
        }
        if (var7 < 0 && var8 != null && !var8.isEmpty()) {
            if (var8.equals(Texts.tr("copy.all"))) {
                var7 = 69;
            } else if (var8.equals(Texts.tr("copy.none"))) {
                var7 = 70;
            } else if (var8.equals(Texts.tr("copy.invert"))) {
                var7 = 71;
            }
        }

        int lockCol = var14 && day ? 0x8A98A8 : UiTheme.dim;
        if (!var11 || !var9 && var8 != null && !var8.isEmpty()) {
            int var17 = var11 ? lockCol : (var15 ? 0xF7F5EE : (var13 ? (day ? 0xF7F5EE : 0x1F140A) : UiTheme.text));
            int var18 = var11 ? 1 : (!var15 && !var14 ? (var13 ? 2 : 0) : 3);
            boolean var19 = var11 && var3 > 30;
            if (var19) {
                lock(var0, var1 + 4, var2 + (var4 - 6) / 2, lockCol);
            }

            caption(var0, var1 + (var19 ? 10 : 0), var2, var3 - var10 - (var19 ? 10 : 0), var4, var19 ? -1 : var7, var8, var9, var17, var18, var13);
        } else {
            lock(var0, var1 + (var3 - 6) / 2, var2 + (var4 - 6) / 2, lockCol);
        }
    }

    static void row(GuiGraphics var0, UiButton var1, String var2, int var3, boolean var4) {
        int var5 = var1.getX();
        int var6 = var1.getY();
        int var7 = var1.getWidth();
        int var8 = var1.getHeight();
        boolean var9 = !var1.active;
        boolean var10 = var1.isSelected();
        boolean var11 = var1.isHoveredOrFocused() && !var9;
        if (var7 > 5 && var8 >= 7) {
            // Let the switch describe its own state. Reserve a full outline for keyboard or mouse focus.
            int var12 = var9 ? (day ? 0xE4DCC9 : 0x303940)
                : var11 ? (day ? 0xFBF6E9 : 0x485760)
                : var10 ? (day ? 0xE8E2D1 : 0x3E4A50)
                : (day ? 0xEBE4D3 : 0x333C44);
            fill(var0, var5 + 1, var6, var7 - 2, var8, var12);
            fill(var0, var5, var6 + 1, var7, var8 - 2, var12);
            if (var11 || hc) {
                edge(var0, var5, var6, var7, var8, day ? 0x657A88 : 0xC69E65);
            } else {
                fill(var0, var5 + 1, var6 + var8 - 1, var7 - 2, 1, day ? 0xD9CFBA : 0x2D373E);
            }

            if (var10 && !var9 && !var4) {
                fill(var0, var5, var6 + 2, 2, var8 - 4, day ? 0x415D78 : 0xB5873B);
            }

            int var14 = font().width(var2);
            int var15 = var4 ? Math.min(var8 >= 14 ? 22 : 18, Math.max(0, var7 / 4)) : 0;
            int var16 = var4 ? var15 + 6 : 4;
            int var17 = 4;
            boolean var18 = var3 == 23 && !var4;
            if (var18 && var14 + 34 < var7) {
                glyph(var0, 23, var5 + var7 - 14, var6 + (var8 - 10) / 2, 10, var9 ? 1 : 0);
                var16 += 12;
                var3 = -1;
            }

            if (var18 && var2.equals(Texts.tr("seat.title"))) {
                var3 = 56;
            }

            if (var18 && var2.equals(Texts.tr("rain_gear.title"))) {
                var3 = 55;
            }

            if (var2.equals(Texts.tr("copy.field.redstone"))) {
                var3 = 68;
            }

            if (var2.equals(Texts.tr("world.server_compute"))) {
                var3 = 66;
            }

            if (var3 == 9 && var2.equals(Texts.tr("world.original"))) {
                var3 = 77;
            }

            // At narrow widths keep one clear pixel between the last character and the switch.
            if (var4 && var14 + 43 <= var7 && var14 + var16 + 19 > var7) {
                var16 = 24;
            }
            if (var14 + var16 + 19 > var7 && var4 && var14 + var16 + 4 <= var7) {
                var3 = -1;
            }

            if (var14 + var16 + 4 > var7 && var4 && var7 >= 48 && var14 + 19 <= var7) {
                var15 = 14;
                var16 = 24;
                var3 = -1;
            }

            if (var9) {
                lock(var0, var5 + 5, var6 + (var8 - 6) / 2, UiTheme.dim);
                var17 = 16;
            } else if (var3 >= 0) {
                glyph(var0, var3, var5 + 4, var6 + (var8 - 12) / 2, 12, 0);
                var17 = 19;
            }

            String var19 = UiKit.ellipsis(font(), var2, Math.max(0, var7 - var17 - var16));
            lettering(var0, var19, var5 + var17, var6 + (var8 - 8) / 2, var9 ? UiTheme.dim : UiTheme.text, false);
            if (var4 && var15 > 0) {
                // Strict 1:1 20x10 Minecraft Create switch for BOTH Dark & Light themes (ZERO stretching or squashing!)
                int sw = 20, sh = 10;
                if (var7 >= sw + 8 && var8 >= sh) {
                    blit1to1(var0, var5 + var7 - sw - 3, var6 + (var8 - sh) / 2, (var10 ? 48 : 0) + (var9 ? 96 : 0), 132, sw, sh);
                }
            }

        }
    }

    static void number(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, UiValue var6, int var7, boolean var8) {
        field(var0, var1, var2, var3, var4, var5);
        if (var6.active && var3 > var7 * 2 + 4) {
            int var9 = day ? 0xDED4BE : 0x344049;
            int var10 = day ? 0xB8AE9A : 0x1B2328;
            if ((var5 & 16777215) == (UiTheme.field & 16777215)) {
                fill(var0, var1 + 2, var2 + 2, var7 - 2, var4 - 4, var9);
                fill(var0, var1 + var3 - var7, var2 + 2, var7 - 2, var4 - 4, var9);
                fill(var0, var1 + var7 - 1, var2 + 2, 1, var4 - 4, var10);
                fill(var0, var1 + var3 - var7, var2 + 2, 1, var4 - 4, var10);
            }

            if (var8 || var6.isHoveredOrFocused()) {
                edge(var0, var1, var2, var3, var4, day ? 0x415D78 : 0xB5873B);
            }
        }

    }

    static void preset(GuiGraphics var0, AbstractWidget var1, PerformancePreset var2) {
        int var3 = var1.getX();
        int var4 = var1.getY();
        int var5 = var1.getWidth();
        int var6 = var1.getHeight();
        PerformancePreset active = WorldSystem.performancePreset();
        int x = var3 + (var5 - 14) / 2, y = var4 + (var6 - 14) / 2;
        if (active == null) {
            blit1to1(var0, x, y, 16 * amberLevel, 180, 14, 14);
            if (var1.isHoveredOrFocused()) edge(var0,x,y,14,14,day ? 0x775329 : 0xD5BF8A);
        } else {
            int state = active == var2 ? 2 : (var1.isHoveredOrFocused() ? 1 : 0);
            blit1to1(var0, x, y, var2.ordinal() * 48 + state * 16, 156, 14, 14);
        }
    }

    static void mapButton(GuiGraphics var0, AbstractWidget var1) {
        int var2 = var1.getX();
        int var3 = var1.getY();
        int var4 = var1.getWidth();
        int var5 = var1.getHeight();
        frame(var0, var2, var3, var4, var5, var1.isHoveredOrFocused() ? 5 : 4);
        // Strict 1:1 16x16 Create map sprite for BOTH Dark & Light themes (ZERO stretching or squashing!)
        blit1to1(var0, var2 + (var4 - 16) / 2, var3 + (var5 - 16) / 2, 320, 40, 16, 16);
    }

    static void option(GuiGraphics var0, AbstractWidget var1, CrowdSettings.Field var2) {
        int var3 = var1.getX();
        int var4 = var1.getY();
        int var5 = var1.getWidth();
        int var6 = var1.getHeight();
        boolean var7 = WorldSystem.copyFields.contains(var2);
        int var8 = Math.min(var6, 12);
        if (var1.isHoveredOrFocused()) {
            fill(var0, var3, var4, var5, var6, day ? 14149613 : 4675942);
        }

        glyph(var0, var7 ? 69 : 70, var3, var4 + (var6 - var8) / 2, var8, var7 ? 0 : 1);
        lettering(var0, UiKit.ellipsis(font(), var1.getMessage().getString(), var5 - 15), var3 + 14, var4 + (var6 - 8) / 2, var7 ? UiTheme.text : UiTheme.muted, false);
    }

    static void readoutStrip(GuiGraphics g, UiRect r) {
        if (hc || r == null || r.h() < 13 || r.w() < 50) return;
        fill(g, r.x(), r.y(), r.w(), 1, day ? 0xD2C8B2 : 0x273139);
        fill(g, r.x(), r.y()+1, r.w(), r.h()-1, day ? 0xE9E0CA : 0x313A42);
    }

    static void status(GuiGraphics var0, UiRect var1, String var2, String var3, int var4) {
        int var5 = var1.y() + var1.h() / 2;
        int var6 = var1.x() + 4;
        int var7 = var1.w() - 12;
        boolean var8 = var2.equals(Texts.tr("world.compute_source"));
        int var9 = var8 ? (WorldSystem.serverComputeActive ? 66 : 64) : (WorldSystem.ragdollCombat ? 44 : 65);
        String var10 = UiKit.ellipsis(font(), var3, Math.max(8, var7 - 24));
        int var11 = badge(var0, font(), var1.right() - 2, var5 - 5, var10, accent(var4));
        if (font().width(var2) + var11 + 27 <= var1.w()) {
            glyph(var0, var9, var6, var5 - 6, 12, 0);
            var6 += 15;
        }

        text(var0, UiKit.ellipsis(font(), var2, var1.right() - var6 - var11 - 5), var6, var5 - 4, UiTheme.muted);
    }

    static void pointSample(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, UiButton var6, UiButton var7) {
        if (var6 == var7) {
            byte var10000;
            switch (var5 & 16777215) {
                case 9164965:
                    var10000 = 72;
                    break;
                case 10403839:
                    var10000 = 74;
                    break;
                case 12090614:
                    var10000 = 75;
                    break;
                case 15306129:
                    var10000 = 73;
                    break;
                case 15922424:
                    var10000 = 76;
                    break;
                default:
                    var10000 = 47;
            }

            int var8 = var10000;
            glyph(var0, var8, var1 - 3, var2 - 3, 12, 0);
        } else {
            fill(var0, var1 - 1, var2 - 1, var3 - var1 + 2, var4 - var2 + 2, UiTheme.outline);
            var0.fill(var1, var2, var3, var4, var5);
        }

    }

    static void legacyDim(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, int var6) {
    }

    static void legacyLock(GuiGraphics var0, int var1, int var2, int var3) {
    }
}






