import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Generate seamless panel textures and the 1:1 panel sprite atlas. Run from the project root. */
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
    // Periods divide the canvas dimensions exactly. No illustrations under controls.
    static void patterns() throws Exception {
        for (String mode : new String[]{"area","path","edit","world","copy","diffuser","point","delete"}) {
            canvas(336,216);
            for (int y=0;y<216;y++) for (int x=0;x<336;x++) {
                boolean grid = x%24==0 || y%24==0;
                int rising = Math.floorMod(x+y,24);
                int falling = Math.floorMod(x-y,24);
                int ring = (int)Math.hypot(x%168-84, y%216-108);
                boolean ink = switch(mode) {
                    case "area" -> rising==0 || falling==0;
                    case "path" -> falling==0 || falling==4;
                    case "edit" -> grid;
                    case "world" -> x%8==0 && y%8==0;
                    case "copy" -> y%12==0;
                    case "diffuser" -> ring%14==0;
                    case "point" -> (x+(y/6%2)*4)%8==0 && y%6==0;
                    default -> rising%12==0;
                };
                image.setRGB(x,y,ink ? 0xff404e5f : 0xff364251);
            }
            save("background_"+mode);
        }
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
    public static void main(String[] args) throws Exception { patterns(); hardware(); }
}
