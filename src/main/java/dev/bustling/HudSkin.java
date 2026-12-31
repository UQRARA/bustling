package dev.bustling;

import dev.bustling.ToolItems.Kind;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.world.entity.HumanoidArm;

final class HudSkin {
    private static boolean lit;

    private HudSkin() {
    }

    static void meter(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        UiStyle.load();
        UiStyle.begin();

        try {
            lit = PanelSkin.day;
            PanelSkin.frame(var0, var1 - 1, var2 - 1, var3 + 2, var4 + 2, 0);
            PanelSkin.fill(var0, var1 + 2, var2 + 2, var3 - 4, 13, lit ? 0x2D3C4E : 0x232A34);
            PanelSkin.fill(var0, var1 + 2, var2 + 15, var3 - 4, 1, lit ? 0xB88B42 : 0xB5873B);

            for(int var6 = 0; var6 < 6; ++var6) {
                int var7 = var2 + 17 + var6 * 12;
                PanelSkin.fill(var0, var1 + 3, var7, var3 - 6, 12, lit ? (var6 % 2 == 0 ? 0xEFE9DB : 0xE6DFCE) : (var6 % 2 == 0 ? 0x2A313C : 0x303742));
            }

            if (var4 > 99) {
                PanelSkin.fill(var0, var1 + 3, var2 + 91, var3 - 6, var4 - 96, lit ? 0xE6DFCE : 0x242B35);
            }
        } finally {
            UiStyle.end();
        }

    }

    static void divide(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
        PanelSkin.fill(var0, var1, var2, var3 - var1, var4 - var2, lit ? 0x9A6A28 : 0x7A5422);
    }

    static int label(GuiGraphics var0, Font var1, String var2, int var3, int var4, int var5, boolean var6, int var7) {
        int var8;
        if (var7 == 1) {
            var8 = lit ? 0xFFF8EC : 0xF4EBD6;
        } else if (var7 == 2) {
            var8 = var5 == -1598832 ? 16755859 : (lit ? 0x5A4736 : 0xC5B89E);
        } else if (var7 == 3) {
            var8 = lit ? 0x2A6B5C : 0x2C6B5B;
        } else if (!lit) {
            int var10000;
            switch (var5) {
                case -9047134:
                    var10000 = 10086070;
                    break;
                case -2968577:
                    var10000 = 13944319;
                    break;
                case -1585273:
                    var10000 = 16107390;
                    break;
                case -36501:
                    var10000 = 16750728;
                    break;
                default:
                    var10000 = 15985362;
            }

            var8 = var10000;
        } else {
            int var9;
            switch (var5) {
                case -9047134:
                    var9 = 878166;
                    break;
                case -2968577:
                    var9 = 5848953;
                    break;
                case -1598832:
                case -36501:
                    var9 = 10693156;
                    break;
                case -1585273:
                    var9 = 8798227;
                    break;
                default:
                    var9 = 1064537;
            }

            var8 = var9;
        }

        return PanelSkin.bitmap(var0, var2, var3, var4, var8, var7 == 1, PanelSkin.mc().options.forceUnicodeFont().get(), PanelSkin.mc().getWindow().getGuiScale() < 1.99D);
    }

    private static int themeFill(int accentRgb) {
        if (PanelSkin.day) {
            int r = (242 * 4 + ((accentRgb >> 16) & 255)) / 5;
            int g = (240 * 4 + ((accentRgb >> 8) & 255)) / 5;
            int b = (234 * 4 + (accentRgb & 255)) / 5;
            return 0xE8000000 | (r << 16) | (g << 8) | b;
        }
        int r = (168 + ((accentRgb >> 16) & 255)) / 5;
        int g = (196 + ((accentRgb >> 8) & 255)) / 5;
        int b = (244 + (accentRgb & 255)) / 5;
        return 0xE5000000 | (r << 16) | (g << 8) | b;
    }

    static void tool(GuiGraphics var0, String var1, String var2, int var3, int var4, int var5, ToolItems.Kind var6) {
        UiStyle.load();
        UiStyle.begin();

        try {
            int accentRgb = var5 & 0x00FFFFFF;
            int primaryW = PanelSkin.font().width(var1);
            int secondaryW = PanelSkin.font().width(var2);
            int contentW = Math.max(primaryW, secondaryW);
            int boxW = Math.min(contentW + 12, var0.guiWidth() - 16);
            int boxX = (var0.guiWidth() - boxW) / 2;

            // 0.18.0 compact iconless prompt box layout adapted cleanly to the current Create light/dark theme
            int outline = PanelSkin.day ? 0xF02B3B52 : 0xF0192129;
            int bg = themeFill(accentRgb);
            int topBar = 0xFF000000 | accentRgb;
            int innerEdge = UiTheme.alpha(PanelSkin.day ? 0x526E91 : 0xB68C50, PanelSkin.day ? 130 : 96);

            var0.fill(boxX - 1, var3 - 1, boxX + boxW + 1, var4 + 1, outline);
            var0.fill(boxX, var3, boxX + boxW, var4, bg);
            var0.fill(boxX, var3, boxX + boxW, var3 + 1, topBar);
            var0.fill(boxX, var4 - 1, boxX + boxW, var4, innerEdge);

            int centerX = boxX + boxW / 2;
            int primaryTextColor = PanelSkin.day ? 0x202D40 : 0xF8EEDB;
            int secondaryTextColor = PanelSkin.day ? UiTheme.mix(0x36455A, accentRgb, 0.15) : UiTheme.mix(0xD9CEB7, accentRgb, 0.16);

            PanelSkin.textCenter(var0, var1, centerX, var4 - 13, primaryTextColor);
            if (!var2.isEmpty()) {
                PanelSkin.textCenter(var0, var2, centerX, var4 - 26, secondaryTextColor);
            }
        } finally {
            UiStyle.end();
        }

    }

    static void slider(GuiGraphics var0, AbstractWidget var1, double var2) {
        int var4 = var1.getX();
        int var5 = var1.getY();
        int var6 = var1.getWidth();
        int var7 = var1.getHeight();
        int var8 = var5 + var7 / 2;
        PanelSkin.frame(var0, var4, var5, var6, var7, var1.isHoveredOrFocused() && var1.active ? 3 : 2);
        int var9 = var4 + 4 + (int)Math.round((double)(var6 - 8) * var2);
        int var10 = PanelSkin.day ? 0x3B5B8C : 0xB5873B;
        PanelSkin.fill(var0, var4 + 4, var8 - 1, var6 - 8, 2, PanelSkin.day ? 0xBFB6A1 : 0x353E4B);
        PanelSkin.fill(var0, var4 + 4, var8 - 1, var9 - var4 - 4, 2, var1.active ? var10 : UiTheme.dim);
        PanelSkin.fill(var0, var9 - 3, var8 - 5, 6, 10, UiTheme.outline);
        PanelSkin.fill(var0, var9 - 2, var8 - 4, 4, 8, var1.active ? (PanelSkin.day ? 0xC99848 : 0xC49646) : UiTheme.dim);
        PanelSkin.fill(var0, var9 - 2, var8 - 4, 4, 1, PanelSkin.day ? 0xF5E3B3 : 0xE6C67E);
        PanelSkin.fill(var0, var9 - 1, var8 - 2, 1, 4, PanelSkin.day ? 0x7D591E : 0x755420);
    }
}

