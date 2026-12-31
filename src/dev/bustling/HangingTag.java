package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** Noninteractive clue for the lowest axle. The string and the card have separate inertia. */
final class HangingTag {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("bustling","textures/gui/axle_tag.png");
    private long lastMs;
    // Angles are measured from true vertical. A single displacement on opening
    // is released under gravity. There is no continuous drive or rest offset.
    private double swing=.166, speed, turn=.105, spin;
    private boolean near;
    private long lastNudge;

    void tug() {
        // An impulse at the eyelet starts the string first. Don't accumulate
        // energy when the wheel is toggled several times in quick succession.
        speed=Math.clamp(speed+.77,-.78,.78);
        spin=Math.clamp(spin-.25,-.55,.55);
    }

    private void advance(long now,boolean hover,double length,double scale) {
        double dt = lastMs==0 ? 0 : Math.clamp((now-lastMs)*.001,0,.12);
        lastMs = now;
        if (hover && !near && now-lastNudge>900) {
            speed=Math.min(.65,speed+.30);
            lastNudge=now;
        }
        near=hover;
        // Massless tether and a rectangular card, hinged at the punched hole.
        // c is the distance to the mass centre. j includes the inertia about it.
        double c=10*scale, j=c+scale*scale*(16*16+26*26)/(12*c);
        double gravity=790*scale;
        while(dt>0) {
            double h=Math.min(dt,1.0/180);
            double sin=Math.sin(swing-turn), cos=Math.cos(swing-turn);
            double line=-gravity*Math.sin(swing)-c*spin*spin*sin;
            double card=-gravity*Math.sin(turn)+length*speed*speed*sin;
            double accel=(card-cos*line)/(j-c*cos*cos);
            double cable=(line-c*cos*accel)/length;
            double friction=2.6*(spin-speed);
            speed+=h*(cable-1.65*speed+friction*c/length);
            spin+=h*(accel-1.65*spin-friction);
            swing+=h*speed;
            turn+=h*spin;
            dt-=h;
        }
    }

    private static void strip(VertexConsumer out, Matrix4f m, int ink, float r,
                              float x,float y,float nx,float ny,float u,float v,float nu,float nv) {
        out.addVertex(m,x-r*nx,y-r*ny,0).setColor(ink);
        out.addVertex(m,u-r*nu,v-r*nv,0).setColor(ink);
        out.addVertex(m,u+r*nu,v+r*nv,0).setColor(ink);
        out.addVertex(m,x+r*nx,y+r*ny,0).setColor(ink);
    }

    // Sample a flexible strand between two fixed eyelets. Both bend terms vanish at the endpoints.
    private static void cord(GuiGraphics g, float dx,float dy,float curve,float scale,boolean day) {
        VertexConsumer out=g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m=g.pose().last().pose();
        float x=0,y=0,nx=0,ny=0;
        for(int i=0;i<=12;i++) {
            float t=i/12f;
            float arch=4*t*(1-t);
            float u=dx*t+arch*curve;
            float v=dy*t;
            float slope=dx+4*(1-2*t)*curve;
            float inv=(float)(1/Math.hypot(dy,slope));
            float nu=dy*inv,nv=-slope*inv;
            if (i>0) {
                int shade=day?0xff162737:0xff271c18;
                int thread=day?(i<5?0xff7393a3:0xff99b6bf):(i<5?0xffad7949:0xffd2a26c);
                strip(out,m,shade,1.16f*scale,x,y,nx,ny,u,v,nu,nv);
                strip(out,m,thread,.51f*scale,x,y,nx,ny,u,v,nu,nv);
            }
            x=u; y=v; nx=nu; ny=nv;
        }
    }

    void render(GuiGraphics g,int mx,int my,int left,int top,int bottom,long now,boolean gearHovered) {
        // The little brass eye on the lower-left rim of the hub takes the weight.
        // Only the rigid eye extends sideways. The cord hangs directly below it.
        float x=WheelSet.axleX(left)-8f;
        float y=WheelSet.centreY(left,top,2)+5f;
        float span=Math.min(g.guiHeight()-3,bottom-3)-y;
        float scale=Math.min(.875f,Math.min(span/59f,(left-7f)/20f));
        if (scale < .56f) return;
        float length=36*scale;
        boolean day=UiStyle.orbit();
        boolean overTag=Math.abs(mx-x+length*Math.sin(swing))<7*scale && Math.abs(my-y-length-10*scale)<12*scale;
        advance(now,gearHovered||overTag,length,scale);
        float angle=PanelSkin.hc?0:(float)swing;
        float tilt=PanelSkin.hc?0:(float)turn;
        float dx=-length*(float)Math.sin(angle);
        float dy=length*(float)Math.cos(angle);
        // Rare rapid inputs may otherwise push the outer corner over the first text column.
        float reach=dx+8*scale-23*scale*Math.min(0,tilt);
        if(reach>12.5f){
            float limit=5.5f/(reach-8*scale);
            dx*=limit;
            tilt*=limit;
            dy=(float)Math.sqrt(length*length-dx*dx);
        }
        float curve=PanelSkin.hc?0:(float)(.42*scale*Math.tanh(speed-spin));
        var pose=g.pose();
        pose.pushPose();
        try {
            pose.translate(x,y,0);
            cord(g,dx,dy,curve,scale,day);
            // A short rigid tab fixes the cord to the axle, clear of the green centre light.
            int dark=day?0xff14293c:0xff30221a, brass=day?0xff82acbe:0xffbd874b;
            g.fill(0,-3,6,0,dark);
            g.fill(-2,-2,2,2,dark);
            g.fill(0,-2,5,-1,brass);
            g.fill(-1,-1,1,1,day?0xffc6e4e8:0xffedc27e);
            g.flush();
            pose.translate(dx,dy,0);
            pose.mulPose(Axis.ZP.rotation(tilt));
            pose.scale(scale,scale,1);
            g.blit(TEXTURE,-8,-3,16,26,day?16f:0f,0f,16,26,32,26);
        } finally { pose.popPose(); }
        if (Math.abs(mx-x-dx+10*scale*Math.sin(tilt)) <= 7*scale && Math.abs(my-y-dy-10*scale) <= 12*scale) {
            g.flush();
            UiKit.tooltip(g,Texts.tr("world.tag_hint"),mx,my);
        }
    }
}
