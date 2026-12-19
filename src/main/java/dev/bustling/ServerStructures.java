package dev.bustling;

import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** Geometry caches are confined to one dimension, never shared with the integrated client. */
final class ServerStructures {
    private final CreateObstacles create = new CreateObstacles();
    private final SableObstacles sable = new SableObstacles();
    boolean active;

    void begin(ServerLevel level, long tick, double range, List<ServerPlayer> viewers) {
        sable.begin(level);
        boolean first = true;
        for (var player : viewers) {
            if (first) create.begin(level,player.position(),tick,range,false);
            else create.scan(level,player.position(),tick,range,false);
            first = false;
        }
        if (first) create.clear();
        active = sable.enabled() || create.hasNearbyStructures();
    }

    double escape(double x,double y,double z,double r,double h) {
        var body = new AABB(x-r,y,z-r,x+r,y+h,z+r);
        var threat = create.threat(body);
        if (threat != null) return CreateObstacles.escapeHeading(body,threat);
        var approach = sable.approaching(body);
        return approach == null ? Double.NaN : approach.heading();
    }

    boolean blocks(ServerLevel level,CrowdData.Emitter row,double x,double y,double z,double r,double h,
                   double dx,double dy,double dz) {
        var body = new AABB(x-r,y+.01,z-r,x+r,y+h,z+r);
        if (row.subLevel == null && create.blocks(body,dx,dy,dz)) return true;
        if (!sable.enabled()) return false;
        var frame = row.subLevel == null ? null : SablePlots.frame(level,row,false);
        if (row.subLevel != null && frame == null) return false;
        return sable.blocks(row.subLevel,frame,body,dx,dy,dz);
    }
}
