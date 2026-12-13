import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Light console glyphs in UiIcons order. Each 12px cell has two independent ink levels
 * plus a small signal color. A second bank at v + 64 is for muted labels. */
public final class OrbitIcons {
    private static final int INK = 0x294f61, BLUE = 0x497e89, SIGNAL = 0xd05822;
    private static final int COUNT = 53;
    private static Graphics2D g;
    private static boolean muted;

    private static void color(int c) {
        g.setColor(new Color(!muted ? c : c == INK ? 0x647783 : 0x849598));
    }
    private static void fill(int c, int x, int y, int w, int h) {
        color(c);
        g.fillRect(x,y,w,h);
    }
    private static void line(int c, int... p) {
        color(c);
        for (int i=2; i<p.length; i+=2) g.drawLine(p[i-2],p[i-1],p[i],p[i+1]);
    }
    private static void ring(int c, int x, int y, int size) {
        color(c);
        g.drawOval(x,y,size-1,size-1);
    }
    private static void box(int c, int x, int y, int w, int h) {
        color(c);
        g.drawRect(x,y,w-1,h-1);
    }
    private static void node(int x, int y) { fill(SIGNAL,x,y,2,2); }
    private static void person(int x, int y, int c) {
        fill(c,x+1,y,2,2);
        line(c,x,y+6,x,y+3,x+3,y+3,x+3,y+6);
        fill(c,x+1,y+4,2,5);
    }
    private static void crosshair() {
        for (int i : new int[]{0,9}) {
            fill(INK,5,i,1,3);
            fill(INK,i,5,3,1);
        }
    }
    private static void glyph(int id) {
        switch (id) {
            case 0 -> {
                for (int i : new int[]{1,10}) {
                    fill(BLUE,4,i,4,1); fill(BLUE,i,4,1,4);
                    node(i-1,0); node(i-1,9);
                }
            }
            case 1 -> {
                line(INK,1,9,1,6,5,6,9,2);
                node(0,9); node(5,5); node(9,1);
            }
            case 2,18 -> {
                line(INK,2,4,3,10,8,10,9,4); fill(INK,1,2,10,1); fill(SIGNAL,4,0,4,1);
                fill(BLUE,5,5,1,4); fill(BLUE,7,5,1,4);
            }
            case 3,44 -> {
                node(6,0); line(INK,1,6,3,4,6,3,5,7,2,10);
                line(INK,6,3,8,6,10,6); line(BLUE,5,7,8,8,8,11);
            }
            case 4,5 -> {
                box(INK,4,1,4,4); line(INK,2,10,2,7,5,6,9,7,9,10,2,10);
                if (id==5) fill(SIGNAL,4,2,4,1);
            }
            case 6,7,8,43 -> {
                line(INK,0,3,5,1,11,3,6,5,0,3);
                line(BLUE,0,6,6,8,11,6);
                if (id==43) line(INK,0,9,6,11,11,9);
                if (id==7 || id==8) fill(SIGNAL,4,10,5,1);
                if (id==7) fill(SIGNAL,6,8,1,4);
            }
            case 9 -> {
                for(int y=1;y<=9;y+=4) for(int x=1;x<=9;x+=4)
                    fill(x==5 && y==5 ? SIGNAL : INK,x,y,2,2);
            }
            case 10,12 -> {
                if (id==12) { fill(BLUE,0,1,1,10); fill(BLUE,11,1,1,10); }
                line(INK,4,3,1,6,4,9); line(INK,7,3,10,6,7,9);
                fill(SIGNAL,4,6,4,1);
            }
            case 11 -> {
                for(int x=1;x<=6;x+=5) line(x==1 ? BLUE : INK,x,2,x+4,6,x,10);
                fill(SIGNAL,0,6,3,1);
            }
            case 13,14,15 -> {
                ring(INK,2,2,8); node(5,5);
                if(id==15) { fill(BLUE,0,5,2,2); fill(BLUE,10,5,2,2); }
                if(id==14) fill(SIGNAL,3,5,6,2);
                if(id==13) line(SIGNAL,5,1,10,1,10,5);
            }
            case 16 -> { line(INK,1,1,9,5,6,6,9,10,7,11,4,7,2,9,1,1); node(2,3); }
            case 17 -> {
                line(INK,2,4,4,2,8,2,10,4,10,8,8,10,4,10,2,8);
                line(SIGNAL,1,1,1,5,5,5);
            }
            case 19,29 -> { line(INK,2,2,9,9); line(INK,2,9,9,2); }
            case 20,21 -> { fill(INK,1,5,10,2); if(id==20) fill(INK,5,1,2,10); }
            case 22,23 -> { int x=id==22 ? 3 : 8; line(INK,11-x,1,x,6,11-x,10); }
            case 24 -> { person(0,2,BLUE); person(8,2,BLUE); person(4,0,INK); node(5,0); }
            case 25 -> { box(INK,0,3,12,6); for(int i=2;i<=10;i+=2) fill(BLUE,i,4,1,i%4==0?2:1); }
            case 26,27 -> { box(INK,1,1,10,10); line(SIGNAL,4,7,7,4); if(id==27) line(BLUE,4,4,7,4,7,7); }
            case 28 -> line(INK,1,6,4,9,10,2);
            case 30 -> { ring(INK,2,2,8); crosshair(); node(5,5); }
            case 31 -> {
                line(INK,3,2,1,4,1,8,3,10,8,10,10,8,10,4,8,2);
                fill(SIGNAL,5,0,2,6);
            }
            case 32 -> { box(INK,1,1,5,5); line(BLUE,3,7,6,7,10,10,6,10,3,7); fill(SIGNAL,7,3,3,1); }
            case 33 -> { line(INK,0,6,2,6,4,1,7,10,9,6,11,6); node(3,1); }
            case 34 -> { person(4,0,INK); fill(BLUE,1,10,10,1); }
            case 35 -> { box(INK,2,5,8,6); line(INK,3,5,3,2,5,1,7,1,8,2,8,5); fill(SIGNAL,5,7,2,2); }
            case 36 -> { ring(INK,1,1,10); ring(BLUE,3,3,6); node(5,5); }
            case 37 -> { line(INK,0,10,0,8,4,8,4,5,8,5,8,2,11,2); line(SIGNAL,1,5,1,1,4,1); }
            case 38 -> { for(int x=1;x<=10;x+=3) fill(x==1?SIGNAL:INK,x,x-1,2,11-x); }
            case 39 -> {
                ring(SIGNAL,1,1,6);
                line(INK,1,8,3,7,5,4,8,4,10,7,11,8,10,10,2,10,1,8);
            }
            case 40 -> { line(INK,0,10,0,2,4,2,5,4,11,4,11,10,0,10); fill(SIGNAL,2,6,4,1); }
            case 41 -> {
                box(INK,2,2,8,8); fill(SIGNAL,4,4,4,4);
                for(int i=3;i<=9;i+=2) for(int j : new int[]{0,10}) {fill(BLUE,i,j,1,2);fill(BLUE,j,i,2,1);}
            }
            case 42 -> {
                line(INK,0,4,2,4,5,1,5,10,2,7,0,7,0,4);
                line(BLUE,7,4,8,6,7,7); line(SIGNAL,9,2,11,5,11,6,9,9);
            }
            case 45 -> {
                line(INK,0,3,3,1,4,3,7,3,8,1,11,3,10,6,9,5,9,10,2,10,2,5,1,6,0,3);
                fill(SIGNAL,6,5,2,1);
            }
            case 46 -> { line(INK,0,9,5,5,11,5); box(BLUE,3,3,5,5); node(4,4); }
            case 47 -> { ring(INK,2,0,8); line(INK,3,6,5,11,8,6); node(5,3); }
            case 48 -> { ring(BLUE,1,1,10); line(INK,3,8,8,3,6,7,3,8); node(7,2); }
            case 49 -> { line(INK,1,2,10,2,10,6,1,6,1,10,10,10); node(0,1); node(9,9); }
            case 50,51,52 -> {
                for(int i=0;i<3;i++) {
                    int h=3+3*i;
                    if (i<=id-50) fill(i==id-50?SIGNAL:INK,1+i*4,11-h,2,h);
                    else box(BLUE,1+i*4,11-h,2,h);
                }
            }
            default -> throw new AssertionError(id);
        }
    }

    public static void main(String[] args) throws Exception {
        BufferedImage atlas = new BufferedImage(256,256,BufferedImage.TYPE_INT_ARGB);
        for (int bank=0;bank<2;bank++) for (int i=0;i<COUNT;i++) {
            muted = bank==1;
            g = atlas.createGraphics();
            g.translate(2+i%16*16,2+i/16*16+bank*64);
            glyph(i);
            g.dispose();
        }
        for (int y=0;y<256;y++) for (int x=0;x<256;x++) {
            if (atlas.getRGB(x,y)==0) continue;
            if (x%16<2 || x%16>13 || y%16<2 || y%16>13 || y>=128)
                throw new AssertionError("Outside 12px safe area");
        }
        ImageIO.write(atlas,"png",new File("resources/assets/bustling/textures/gui/orbit_icons.png"));
    }
}
