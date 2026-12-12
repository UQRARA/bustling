import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Generate the original region drafting sheet and the 1:1 panel sprite atlas. Run from the project root. */
public class PanelArt {
    static BufferedImage image;
    static Graphics2D g;

    static void canvas(int w,int h) {
        image = new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        g = image.createGraphics();
    }
    static void save(String key) throws Exception {
        g.dispose();
        ImageIO.write(image,"png",new File("resources/assets/bustling/textures/gui/"+key+".png"));
    }
    static void rect(int x,int y,int w,int h,int col) {
        g.setColor(new Color(col));
        g.fillRect(x,y,w,h);
    }
    static void sheet() throws Exception {
        canvas(336,216);
        rect(0,0,336,216,0x354351);
        for(int x=0;x<336;x+=12) for(int y=0;y<216;y+=12) {
            rect(x,y,1,1,0x495968);
            if(x%48==0 && y%48==0) {
                rect(x-1,y,3,1,0x435665);
                rect(x,y-1,1,3,0x435665);
            }
        }
        save("background_area");
        canvas(104,104);
        // Bake the lines against the sheet color. GUI renderers can disable alpha blending.
        rect(0,0,104,104,0x354351);
        for (int x=6;x<104;x+=12) for (int y=2;y<104;y+=12) rect(x,y,1,1,0x495968);
        int[] x={12,45,68,84,91,48,21},y={34,13,25,24,57,82,66};
        g.translate(0,5);
        for(int k=0;k<3;k++) {
            g.setColor(new Color(0x183043, false));
            g.setComposite(AlphaComposite.SrcOver.derive(.27f));
            g.drawPolygon(x,y,x.length);
            g.translate(0,-3);
        }
        g.setColor(new Color(0x77b9bc));
        g.setComposite(AlphaComposite.SrcOver.derive(.17f));
        g.fillPolygon(x,y,x.length);
        g.setComposite(AlphaComposite.SrcOver.derive(.35f));
        g.drawPolygon(x,y,x.length);
        for(int i=0;i<x.length;i++) {
            rect(x[i]-2,y[i]-2,5,5,0x263b4b);
            rect(x[i]-1,y[i]-1,3,3,0xb5ddcd);
        }
        g.setComposite(AlphaComposite.SrcOver.derive(.19f));
        g.setClip(new Polygon(x,y,x.length));
        for (int i=0;i<166;i+=8) {
            g.drawLine(i,0,i-100,100);
        }
        g.setClip(null);
        g.translate(0,4);
        g.setComposite(AlphaComposite.SrcOver.derive(.25f));
        g.setColor(new Color(0x90c9cb));
        g.drawLine(8,74,46,96);
        g.drawLine(46,96,99,64);
        for(int i=0;i<4;i++) {
            rect(5,5,8,1,0x9ab7c3);
            rect(5,5,1,8,0x9ab7c3);
            g.rotate(Math.PI/2,52,52);
        }
        save("watermark_area");
    }
    static void controlPanel() throws Exception {
        canvas(336,216);
        rect(0,0,336,216,0x374454);
        for (int x=0;x<336;x+=12) for (int y=0;y<216;y+=12) rect(x,y,1,1,0x445263);
        g.setColor(new Color(0x404f60));
        for (int i=0;i<3;i++) {
            int y = 184-i*6;
            g.drawPolyline(new int[]{0,64,97,193,224,292,320,336},
                    new int[]{y,y,y-33,y-33,y-64,y-64,y-92,y-92},8);
        }
        for(int x:new int[]{64,193,292}) {
            int y = x==64 ? 178 : x==193 ? 145 : 114;
            rect(x-2,y-2,5,5,0x49596a);
            rect(x-1,y-1,3,3,0x374454);
        }
        save("background_world");
    }
    static final int DARK=0x171d27, STEEL=0x526879, LIGHT=0xa0b8bc, RIM=0x70452d, GOLD=0xcb8848, HIGH=0xf6cd82;
    static void gear(int u,int n,int teeth) {
        for(int y=0;y<n;y++) for(int x=0;x<n;x++) {
            double dx=x+.5-n/2,dy=y+.5-n/2,r=Math.hypot(dx,dy),a=Math.atan2(dy,dx);
            double edge=n/2.-3+(Math.cos(teeth*a)>.12?3:0);
            if(r>edge) continue;
            int metal=dx+dy < -2 ? HIGH : dx+dy < 5 ? GOLD : 0x9e6036;
            int c=DARK;
            if(r<edge-1) {
                if(r>n/2.-5) c=metal;
                else if(r>n/2.-6) c=RIM;
                else if(r>4.5 && Math.abs(Math.cos(3*a))>.52) continue;
                else c= r<2 ? DARK : r<3.2 ? LIGHT : r<4.6 ? STEEL : r<5.5 ? DARK : GOLD;
            }
            rect(x+u,y,1,1,c);
        }
    }
    static void hardware() throws Exception {
        canvas(128,64);
        gear(0,32,12);
        gear(32,24,8);
        // Recessed steel guide, brass keeper and two fixed screws.
        rect(64,1,10,62,DARK);
        rect(65,2,8,60,STEEL);
        rect(65,2,1,58,LIGHT);
        rect(67,6,5,51,0x26323e);
        for(int y:new int[]{2,56}) {
            rect(64,y,10,6,DARK);
            rect(65,y+1,8,4,GOLD);
            rect(65,y+1,8,1,HIGH);
            rect(68,y+2,2,2,RIM);
        }
        // Pivot at (5,7) in the rotating sprite.
        rect(82,7,7,49,DARK);
        rect(83,11,5,33,STEEL);
        rect(83,11,1,29,LIGHT);
        rect(87,11,1,29,0x344453);
        for(int y=3;y<=11;y++) {
            int d=Math.abs(7-y), inset=Math.max(0,d-2);
            rect(80+inset,y,11-2*inset,1,DARK);
            if(d<4)rect(81+inset,y,9-2*inset,1,y<6?HIGH:GOLD);
        }
        rect(83,5,5,5,RIM);
        rect(84,6,3,3,LIGHT);
        rect(84,7,3,1,STEEL);
        rect(80,35,11,26,DARK);
        rect(81,36,9,24,0x6b3729);
        rect(82,37,7,21,0xad5937);
        rect(82,38,2,18,0xd68952);
        for(int y=41;y<=56;y+=4)rect(81,y,8,1,0x763b2c);
        for(int y:new int[]{36,56}) {
            rect(81,y,9,4,RIM);
            rect(81,y,9,3,GOLD);
            rect(81,y,9,1,HIGH);
        }
        save("world_hardware");
    }
    public static void main(String[] args) throws Exception { sheet(); controlPanel(); hardware(); }
}
