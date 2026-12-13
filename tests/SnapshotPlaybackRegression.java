package dev.bustling;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/** Feed the production delta merge, animation planner and renderer clock without launching a window. */
public final class SnapshotPlaybackRegression {
    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static CrowdNavigation.SyncedActor receive(double x, float speed, boolean full) throws Exception {
        var incoming = new CrowdNavigation.SyncedActor(0,x,0,0,1.57f,speed,false,false,-1);
        CrowdNavigation.applyServerSnapshot("qa","walk",1,0,full,List.of(incoming),List.of());
        var groups = (Map<?,?>)field(CrowdNavigation.class,"SERVER_SNAPSHOTS").get(null);
        Object snapshot = groups.get("qa:walk");
        return (CrowdNavigation.SyncedActor)((Map<?,?>)field(snapshot.getClass(),"alive").get(snapshot)).get(0);
    }

    public static void main(String[] args) throws Exception {
        WorldSystem.footsteps = false;
        WorldSystem.serverComputeActive = true;
        var type = Class.forName(CrowdNavigation.class.getName()+"$Agent");
        var ctor = type.getDeclaredConstructor();
        ctor.setAccessible(true);
        var agent = ctor.newInstance();
        var flow = field(type,"flow");
        var fc = flow.getType().getDeclaredConstructor();
        fc.setAccessible(true);
        flow.set(agent,fc.newInstance());
        field(type,"body").set(agent,new CrowdSpacing.Body(0));
        var sync = CrowdNavigation.class.getDeclaredMethod("syncExternalPose", type, CrowdNavigation.SyncedActor.class,
                double.class,long.class,boolean.class);
        var render = CrowdNavigation.class.getDeclaredMethod("display",type,double.class);
        sync.setAccessible(true);
        render.setAccessible(true);

        var first = receive(0,2,true);
        sync.invoke(null,agent,first,1.0,20L,false);
        var drawable = CrowdNavigation.class.getDeclaredMethod("drawable",CrowdData.Emitter.class,type,CrowdSampler.Ghost.class);
        drawable.setAccessible(true);
        var row = new CrowdData.Emitter("qa","line");
        row.a = new double[]{50,0,50};
        row.b = new double[]{55,0,50};
        var ghost = new CrowdSampler.Ghost(0,0,0,0,1,1.875f,0,0,0,0);
        if (!(boolean)drawable.invoke(null,row,agent,ghost)) throw new AssertionError("server pose clipped by local fence");
        field(type,"hidden").setBoolean(agent,true);
        if ((boolean)drawable.invoke(null,row,agent,ghost)) throw new AssertionError("hidden actor remained selectable");
        field(type,"hidden").setBoolean(agent,false);
        var moving = receive(.4,2,false);
        sync.invoke(null,agent,moving,1.2,24L,false);
        // Full roster heartbeat with no change and a delta containing only other actors.
        if (receive(.4,2,true) != moving) throw new AssertionError("heartbeat restarted playback");
        CrowdNavigation.applyServerSnapshot("qa","walk",1,0,false,List.of(),List.of());
        double last = 0;
        for (int i=1; i<=30; i++) {
            render.invoke(null,agent,1.2+i*.01);
            double x = field(type,"renderX").getDouble(agent);
            if (x<=last) throw new AssertionError("walk froze between packets at frame "+i);
            last=x;
        }
        render.invoke(null,agent,2.0);
        double capped = field(type,"renderX").getDouble(agent);
        if (capped<=.4 || capped>.551) throw new AssertionError("uncapped prediction "+capped);
        var stopped = receive(.4,0,false);
        sync.invoke(null,agent,stopped,2.0,40L,false);
        render.invoke(null,agent,2.2);
        if (Math.abs(.4-field(type,"renderX").getDouble(agent))>1e-6) throw new AssertionError("stop did not reconcile");
        // A minimum-speed walker advances just one quantization unit on many ticks.
        sync.invoke(null,agent,receive(.4 + 1d/256,.09375f,false),2.25,45L,false);
        render.invoke(null,agent,2.275);
        double slow = field(type,"renderX").getDouble(agent);
        if (slow <= .4 || slow >= .4 + 1d/256) throw new AssertionError("slow step skipped or snapped");

        // Alternate 150/250 ms deliveries of nominal 5 Hz samples, then batch two steps.
        double time = 3;
        double x = 10;
        sync.invoke(null,agent,receive(x,2,true),time,60L,false);
        double prev = x;
        double worst = 0;
        for (int packet = 0; packet < 32; packet++) {
            double gap = packet == 0 ? .2 : packet % 2 == 0 ? .15 : .25;
            if (packet == 17) gap = .4;
            for (int frame = 1; frame <= Math.round(gap * 100); frame++) {
                render.invoke(null,agent,time + frame * .01);
                double current = field(type,"renderX").getDouble(agent);
                if (packet > 2 && packet < 17) worst = Math.max(worst, Math.abs((current-prev)*100 - 2));
                if (current < prev - 1e-8) throw new AssertionError("forward stream reversed");
                prev = current;
            }
            time += gap;
            x += packet == 17 ? .8 : .4;
            sync.invoke(null,agent,receive(x,2,false),time,Math.round(time*20),false);
        }
        if (worst > .85) throw new AssertionError("5 Hz jitter speed error " + worst);
        if (x-prev > .65) throw new AssertionError("batched samples left a permanent backlog");
        var motion = (CrowdNavigation.MotionPose)field(type,"motionPose").get(agent);
        var hide = new CrowdNavigation.SyncedActor(0,x,0,0,-1.57f,CrowdPanic.CROUCH,false,false,-1,true);
        sync.invoke(null,agent,hide,time,Math.round(time*20),false);
        render.invoke(null,agent,time+.05);
        if (motion.crouch<=0 || motion.crouch>=1) throw new AssertionError("crouch snapped or missing");
        for (int frame=2;frame<=12;frame++) render.invoke(null,agent,time+.05*frame);
        if (motion.crouch<.95 || motion.panic<.95) throw new AssertionError("cover pose did not settle");
        if (Math.cos(field(type,"renderYaw").getDouble(agent)+1.57)<.98)
            throw new AssertionError("lost threat bearing while hidden");
        var flee = new CrowdNavigation.SyncedActor(0,x+.4,0,0,1.57f,3.2f,false,false,-1,true);
        sync.invoke(null,agent,flee,time+.6,Math.round(time*20)+12,false);
        for (int frame=13;frame<=24;frame++) render.invoke(null,agent,time+.05*frame);
        if (Math.cos(field(type,"renderYaw").getDouble(agent)-1.57)<.98)
            throw new AssertionError("still facing threat during flight");
        if (motion.crouch>.01 || motion.panic<.95) throw new AssertionError("running panic incorrectly reset");
        sync.invoke(null,agent,receive(x+.4,0,false),time+1.2,Math.round(time*20)+24,false);
        for (int frame=25;frame<=38;frame++) render.invoke(null,agent,time+.05*frame);
        if (motion.panic>.01) throw new AssertionError("panic stuck");
        var local = ctor.newInstance();
        var panic = (CrowdPanic)field(type,"panic").get(local);
        var look = CrowdNavigation.class.getDeclaredMethod("lookTowardsInterest",type,double.class);
        look.setAccessible(true);
        for (int i=0;i<16;i++) {
            double angle = i*Math.PI/8;
            field(CrowdPanic.class,"threatX").setDouble(panic,4*Math.sin(angle));
            field(CrowdPanic.class,"threatZ").setDouble(panic,4*Math.cos(angle));
            field(type,"renderYaw").setDouble(local,angle+Math.PI);
            panic.active = panic.crouching = true;
            for (int frame=0;frame<10;frame++) look.invoke(null,local,.05);
            double facing = field(type,"gazeYaw").getDouble(local);
            if (!Double.isFinite(facing) || Math.cos(facing-angle)<.999)
                throw new AssertionError("lost local cover bearing");
            panic.crouching = false;
            for (int frame=0;frame<10;frame++) look.invoke(null,local,.05);
            if (!Double.isNaN(field(type,"gazeYaw").getDouble(local)))
                throw new AssertionError("local escape still locked to threat");
        }
        System.out.println("PASS local and synced cover gaze, forward flight and recovery blends");
        System.out.println("PASS production snapshot heartbeat, delta merge, frame interpolation, prediction and stop");
    }
}
