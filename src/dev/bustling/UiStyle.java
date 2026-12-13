package dev.bustling;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;

/** Client-only skin, applied only while painting a mod screen. */
final class UiStyle {
    static final int INK = 0x203344, ORANGE = 0xd85220, BLUE = 0x205c79;
    static final int SELECTED = 0xffa6c4ca, HOVERED = 0xffe0c3a6;
    static final ResourceLocation ICONS = texture("orbit_icons");
    static final ResourceLocation HARDWARE = texture("orbit_hardware");
    private static final ResourceLocation GRID = texture("orbit_grid");
    private static boolean loaded, light, painting;

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/" + name + ".png");
    }

    private static Path file() { return ToolConfig.file().resolveSibling("bustling-ui-style.txt"); }

    static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (Files.isRegularFile(file())) light = "light".equals(Files.readString(file()).trim());
        } catch (IOException e) {
            Bustling.LOGGER.warn("Could not read Bustling panel style", e);
        }
    }

    static Component narration() {
        return Component.translatable(light ? "bustling.style.to_dark" : "bustling.style.to_light");
    }

    static void toggle() {
        light = !light;
        try {
            Path path = file();
            Files.createDirectories(path.getParent());
            Files.writeString(path, light ? "light\n" : "dark\n");
        } catch (IOException e) {
            Bustling.LOGGER.warn("Panel style changed for this session only", e);
        }
    }

    private record Palette(int panel,int card,int field,int list,int outline,int bevel,int shade,
                           int button,int hover,int text,int muted,int dim,int copper,
                           int area,int path,int walk,int delete) {
        static Palette capture() {
            return new Palette(UiTheme.panel,UiTheme.card,UiTheme.field,UiTheme.list,UiTheme.outline,
                    UiTheme.bevel,UiTheme.shade,UiTheme.button,UiTheme.hover,UiTheme.text,UiTheme.muted,
                    UiTheme.dim,UiTheme.copper,UiTheme.area,UiTheme.path,UiTheme.walk,UiTheme.delete);
        }
        void apply() {
            UiTheme.panel=panel; UiTheme.card=card; UiTheme.field=field; UiTheme.list=list;
            UiTheme.outline=outline; UiTheme.bevel=bevel; UiTheme.shade=shade; UiTheme.button=button;
            UiTheme.hover=hover; UiTheme.text=text; UiTheme.muted=muted; UiTheme.dim=dim;
            UiTheme.copper=copper; UiTheme.area=area; UiTheme.path=path; UiTheme.walk=walk; UiTheme.delete=delete;
        }
    }
    private static final Palette ORBIT = new Palette(0xbfc6c4,0xd6d9d2,0xc6d1d1,0xcdd3ce,
            INK,0xe5e8df,0x78888e,0xdadcd4,0x80adb8,0x112632,0x263e4c,0x394f5c,ORANGE,
            BLUE,0x984019,0x18665d,0xa2342a);
    private static Palette previous;
    static boolean orbit() { return painting; }

    static void begin() {
        if (!light) return;
        previous = Palette.capture();
        ORBIT.apply();
        painting = true;
    }

    static void end() {
        if (!painting) return;
        previous.apply();
        painting = false;
    }

    static int accent(int original) {
        if (!painting) return original;
        return switch (original & 0xffffff) {
            case 0x86b6d6, 0x9bc2d4 -> BLUE;
            case 0xc193f3, 0x8ab9ac, 0x8bd8a5, 0x93ceaa -> 0x12695f;
            case 0xe06058 -> 0x9e3024;
            default -> (original == UiTheme.area || original == UiTheme.path || original == UiTheme.walk
                    || original == UiTheme.delete) ? original : 0x9f431b;
        };
    }

    static void frame(GuiGraphics g,int x,int y,int w,int h) {
        UiKit.shadow(g,x,y,w,h);
        UiKit.fill(g,x+1,y+1,w-2,h-2,0xffa5b1b1);
        UiKit.border(g,x,y,w,h,INK,3);
        UiKit.border(g,x+1,y+1,w-2,h-2,UiTheme.bevel,2);
        UiKit.fill(g,x+3,y+h-3,w-6,2,0xff89999f);
        UiKit.fill(g,x+3,y+3,w-6,h-6,0xff000000 | UiTheme.panel);
        for (int i=0;i<3;i++) UiKit.fill(g,x+10+i*7,y+h-3,5,2,i==0?0xffd85220:i==1?0xff31828c:0xff243c50);
        for (int i=0;i<9;i++) UiKit.fill(g,x+w-12-i*3,y+h-3,1,2,0xff435662);
    }

    static void grid(GuiGraphics g,int x,int y,int w,int h) {
        for (int dy=0;dy<h;dy+=216) for (int dx=0;dx<w;dx+=336)
            g.blit(GRID,x+dx,y+dy,0f,0f,Math.min(336,w-dx),Math.min(216,h-dy),336,216);
    }

    static void banner(GuiGraphics g,int x,int y,int w) {
        UiKit.fill(g,x,y,w,18,0xff000000 | UiTheme.card);
        UiKit.fill(g,x,y+17,w,2,0xff243947);
        UiKit.fill(g,x,y+17,w/5,2,0xffdd5423);
        UiKit.fill(g,x+w/5+2,y+17,w/12,2,0xff317c8a);
        UiKit.fill(g,x+w/5,y+17,2,2,0xff000000 | UiTheme.card);
        UiKit.fill(g,x+w/5+2+w/12,y+17,2,2,0xff000000 | UiTheme.card);
    }

    static void key(GuiGraphics g,int x,int y,int w,int h,UiKit.BtnState state) {
        boolean down = state == UiKit.BtnState.ACTIVE;
        boolean hover = state == UiKit.BtnState.HOVER;
        int surface = down ? SELECTED : hover ? HOVERED : state == UiKit.BtnState.DISABLED ? 0xffb4bfc1 : 0xff000000 | UiTheme.button;
        UiKit.fill(g,x+1,y+1,w-2,h-2,surface);
        UiKit.border(g,x,y,w,h,hover ? ORANGE : down ? BLUE : 0x75868c,1);
        UiKit.fill(g,x+2,y+1,w-4,1,down ? 0xff79949b : 0xff000000 | UiTheme.bevel);
        UiKit.fill(g,x+1,y+h-2,w-2,1,down ? 0xffcadada : 0xffa3aead);
        if (down && w>22) UiKit.fill(g,x+2,y+3,2,h-6,0xffcf491b);
    }

    static void field(GuiGraphics g,int x,int y,int w,int h,int color) {
        UiKit.fill(g,x,y,w,h,0xff000000 | color);
        UiKit.border(g,x,y,w,h,0x748590,1);
        UiKit.fill(g,x+1,y+1,w-2,1,0x380f314b);
        UiKit.fill(g,x+1,y+h-2,w-2,1,0x85e9eeea);
    }

    static void toggleIcon(GuiGraphics g, int x, int y, int w, int h, boolean highlight) {
        int bg = light ? (highlight ? HOVERED : 0xff000000 | ORBIT.button)
                       : (highlight ? 0xff3c536a : 0xff253748);
        UiKit.fill(g, x, y, w, h, bg);
        g.renderOutline(x, y, w, h, highlight ? (light ? 0xffc45323 : 0xffeac387)
                                             : (light ? 0xff829399 : 0xff17232d));
        int cx = x + w / 2, cy = y + h / 2;
        if (light) {
            int sun = 0xffc74f1d;
            UiKit.fill(g, cx - 2, cy - 1, 5, 3, sun);
            UiKit.fill(g, cx - 1, cy - 2, 3, 5, sun);
            UiKit.fill(g, cx - 1, cy - 1, 3, 3, 0xffffbf56);
            for (int i = -1; i <= 1; i += 2) {
                UiKit.fill(g, cx + 4*i, cy, 1, 1, sun);
                UiKit.fill(g, cx, cy + 4*i, 1, 1, sun);
                UiKit.fill(g, cx + 3*i, cy - 3, 1, 1, sun);
                UiKit.fill(g, cx + 3*i, cy + 3, 1, 1, sun);
            }
        } else {
            int moon = 0xffd8edf7;
            UiKit.fill(g, cx - 4, cy - 2, 8, 5, moon);
            UiKit.fill(g, cx - 3, cy - 3, 6, 7, moon);
            UiKit.fill(g, cx - 2, cy - 4, 4, 9, moon);
            UiKit.fill(g, cx - 1, cy - 4, 5, 6, bg);
            UiKit.fill(g, cx - 2, cy - 3, 1, 4, bg);
            UiKit.fill(g, cx + 2, cy - 3, 1, 3, 0xfff8c37a);
            UiKit.fill(g, cx + 1, cy - 2, 3, 1, 0xfff8c37a);
        }
    }
}
