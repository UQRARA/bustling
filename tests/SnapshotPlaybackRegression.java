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

    private static CrowdNavigation.SyncedActor receive(double x, float speed, long nanos, boolean full) throws Exception {
        var incoming = new CrowdNavigation.SyncedActor(0,x,0,0,1.57f,speed,false,false,-1,nanos);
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

        var first = receive(0,2,1_000_000_000L,true);
        sync.invoke(null,agent,first,1.0,20L,false);
        var moving = receive(.4,2,1_200_000_000L,false);
        sync.invoke(null,agent,moving,1.2,24L,false);
        // Full roster heartbeat with no change and a delta containing only other actors.
        if (receive(.4,2,1_300_000_000L,true) != moving) throw new AssertionError("heartbeat restarted playback");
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
        var stopped = receive(.4,0,2_000_000_000L,false);
        sync.invoke(null,agent,stopped,2.0,40L,false);
        render.invoke(null,agent,2.2);
        if (Math.abs(.4-field(type,"renderX").getDouble(agent))>1e-6) throw new AssertionError("stop did not reconcile");
        System.out.println("PASS production snapshot heartbeat, delta merge, frame interpolation, prediction and stop");
    }
}
