package dev.bustling;

import java.util.List;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

class CrowdWireRegression {
    static <T extends CustomPacketPayload> T roundTrip(StreamCodec<FriendlyByteBuf,T> codec, T pkt, int size) {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            b.writeResourceLocation(pkt.type().id());
            codec.encode(b, pkt);
            if (b.writerIndex() != size) throw new AssertionError("computed " + size + ", wrote " + b.writerIndex());
            if (!b.readResourceLocation().equals(pkt.type().id())) throw new AssertionError("channel");
            T result = codec.decode(b);
            if (b.isReadable()) throw new AssertionError("trailing bytes");
            return result;
        } finally { b.release(); }
    }
    private static LayoutPayloads.SyncActor actor(int i, double x, float speed, boolean hurt, int target) {
        return new LayoutPayloads.SyncActor(i, x, 64, 0, 0, speed, hurt, target >= 0, target);
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static void scheduling() {
        var near = new CrowdSyncTracker();
        var far = new CrowdSyncTracker();
        var alert = new CrowdSyncTracker();
        var calm = List.of(actor(0,1,0,false,-1));
        alert.update("d","g",1,0,0,100,64,0,calm,List.of());
        var panic = List.of(new LayoutPayloads.SyncActor(0,1,64,0,0,0,false,false,-1,true));
        check(alert.update("d","g",1,0,1,100,64,0,panic,List.of()) != null, "panic-only update skipped");
        check(alert.update("d","g",1,0,2,100,64,0,calm,List.of()) != null, "panic reset skipped");
        var start = List.of(actor(0, 1, 1, false, -1), actor(1, 2, 0, false, -1));
        var changed = List.of(actor(0, 1.15, 1, false, -1), start.get(1));
        String d = "d", g = "g";
        check(near.update(d,g,2,0,0,0,64,0,start,List.of()).full(), "join");
        check(far.update(d,g,2,0,0,100,64,0,start,List.of()).full(), "second viewer");
        var delta = near.update(d,g,2,0,1,0,64,0,changed,List.of());
        check(!delta.full() && delta.actors().equals(List.of(changed.get(0))), "near delta");
        check(far.update(d,g,2,0,1,100,64,0,changed,List.of()) == null, "far odd tick");
        check(far.update(d,g,2,0,2,100,64,0,changed,List.of()).actors().size() == 1, "far even tick");
        var hit = List.of(actor(0, 1.2, 1, true, 51), start.get(1));
        check(far.update(d,g,2,0,3,100,64,0,hit,List.of()).actors().equals(List.of(hit.get(0))), "urgent hit/aggro");
        var dead = List.of(new LayoutPayloads.SyncDeath(0, 1.2, 64, 0));
        check(far.update(d,g,2,0,4,100,64,0,List.of(start.get(1)),dead).full(), "death");
        check(!far.hasActor(0) && far.hasActor(1), "previously removed member still considered visible");
        check(far.update(d,g,2,0,5,100,64,0,List.of(start.get(1)),dead) == null, "idle");
        check(far.update(d,g,2,0,24,100,64,0,List.of(start.get(1)),dead).full(), "heartbeat");
        check(far.update(d,g,2,1,25,100,64,0,start,List.of()).full(), "day rollover");
        check(far.update(d,g,2,1,26,100,64,0,List.of(start.get(0), actor(3,6,1,false,-1)),List.of()).full(), "roster replacement");
    }
    private static void quantization() {
        var profile = new LayoutPayloads.BehaviorState(true, new BehaviorRules().encode());
        check(profile.equals(roundTrip(LayoutPayloads.BehaviorState.CODEC,profile,CrowdWireSize.behaviorWireBytes(profile))), "behavior profile");
        var rows = List.of(actor(0, -9.997, 1.135f, false, -1),
                new LayoutPayloads.SyncActor(1, 30000000, 1.1, -29999999, (float)Math.PI-.001f, -1.2f, true, true, 330),
                actor(3, 4, CrowdSeat.SITTING, false, -1),
                actor(4, 5, CrowdSeat.SLEEPING, false, -1),
                new LayoutPayloads.SyncActor(5,2,64,0,0,CrowdPanic.CROUCH,false,false,-1,true),
                new LayoutPayloads.SyncActor(6,2,64,0,0,3.5f,false,true,42,true),
                actor(304, -135, 20, false, -1));
        var p = new LayoutPayloads.CrowdComputeSync("d","跨区",305,15,false,rows,List.of());
        var q = roundTrip(LayoutPayloads.CrowdComputeSync.CODEC, p, CrowdWireSize.syncPacketWireBytes(p));
        check(!q.full() && q.actors().size() == rows.size(), "delta header");
        for (int i=0; i<rows.size(); i++) {
            var a = rows.get(i); var b = q.actors().get(i);
            double yaw = a.yaw() - b.yaw();
            check(a.index()==b.index() && a.hurt()==b.hurt() && a.aggro()==b.aggro() && a.aggroTarget()==b.aggroTarget() && a.panic()==b.panic()
                    && Math.abs(a.x()-b.x()) <= .5/256 && Math.abs(a.y()-b.y()) <= .5/256 && Math.abs(a.z()-b.z()) <= .5/256
                    && Math.abs(Math.atan2(Math.sin(yaw),Math.cos(yaw))) <= Math.PI/256+.000001
                    && Math.abs(a.speed()-b.speed()) <= .5/32, "quantized actor " + i);
        }
        var empty = new LayoutPayloads.CrowdComputeSync("d","g",0,15,true,List.of(),List.of());
        check(empty.equals(roundTrip(LayoutPayloads.CrowdComputeSync.CODEC,empty,CrowdWireSize.syncPacketWireBytes(empty))), "unload");
    }
    private static void sampleTraffic(int idlePercent, boolean distant) {
        var trackers = List.of(new CrowdSyncTracker(), new CrowdSyncTracker(), new CrowdSyncTracker());
        int bytes = 0;
        for (int tick = 0; tick < 20; tick++) {
            for (int group = 0; group < trackers.size(); group++) {
                var actors = new java.util.ArrayList<LayoutPayloads.SyncActor>();
                for (int i=0; i<(group==2?41:40); i++) {
                    boolean idle = i * 100 / (group == 2 ? 41 : 40) < idlePercent;
                    double x = (distant && i%2==0 ? 52 : 4) + i*.1 + (idle ? 0 : tick*.06);
                    actors.add(actor(i, x, idle ? 0 : 1.2f, false, -1));
                }
                var p = trackers.get(group).update("minecraft:overworld","qa-emitter-"+group,actors.size(),20,tick,0,64,0,actors,List.of());
                if (p == null) continue;
                int size = CrowdWireSize.syncPacketWireBytes(p);
                roundTrip(LayoutPayloads.CrowdComputeSync.CODEC, p, size);
                bytes += size;
            }
        }
        System.out.println("121 actors/3 groups/20 ticks; idle=" + idlePercent + "%; mixed distance=" + distant + "; bytes=" + bytes);
    }
    private static void playback() {
        for (int hz : new int[]{20, 10, 5}) {
            var clock = new SnapshotMotion();
            double spacing = 1d / hz;
            for (int i=0; i<20; i++) {
                double duration = clock.update(spacing, 3 * spacing, 0, 3, 3, 3 * spacing);
                check(Math.abs(duration-spacing)<1e-6 && Math.abs(clock.vx-3)<1e-6, "cadence at "+hz+" Hz");
            }
            double delayed = clock.update(spacing + .08, spacing * 3, 0, 3, 3, spacing * 3);
            check(delayed > spacing && SnapshotMotion.predictionTime(.05)>0, "late packet froze the pose");
            check(SnapshotMotion.predictionTime(2)==SnapshotMotion.predictionTime(.15), "unbounded dead reckoning");
            clock.update(spacing, 0,0,0,3,0);
            check(clock.vx==0 && clock.vz==0, "explicit stop kept drifting");
        }
        System.out.println("PASS snapshot interpolation at 20/10/5 Hz, jitter, bounded extrapolation and explicit stops");
    }

    public static void main(String[] args) {
        for (int r : new int[] {-30,0,30}) {
            var msg = new LayoutPayloads.PlayerInfluence(r);
            var result = roundTrip(LayoutPayloads.PlayerInfluence.CODEC, msg, msg.type().id().toString().length()+2);
            check(result.radius()==r, "signed player influence");
        }
        playback();
        scheduling();
        quantization();
        sampleTraffic(0,false);
        sampleTraffic(25,true);
        sampleTraffic(100,false);
        String dim = "minecraft:overworld", id = "路线🌱";
        var sync = new LayoutPayloads.CrowdComputeSync(dim, id, 301, -1L, true,
                List.of(new LayoutPayloads.SyncActor(300, -11.5, 120, 29999000, 0, .5f, false, false, -1)),
                List.of(new LayoutPayloads.SyncDeath(3, 2, -30, 1)));
        if (!sync.equals(roundTrip(LayoutPayloads.CrowdComputeSync.CODEC, sync, CrowdWireSize.syncPacketWireBytes(sync))))
            throw new AssertionError("sync");
        var hit = new LayoutPayloads.CrowdHitBroadcast(dim,id,302,-1,2,3,4,5,true,true,false,true,(byte)6,1,2,3,4,5,6,7,8,9);
        if (!hit.equals(roundTrip(LayoutPayloads.CrowdHitBroadcast.CODEC, hit, CrowdWireSize.hitBroadcastWireBytes(hit))))
            throw new AssertionError("hit");
        var fx = new LayoutPayloads.CrowdGunFxBroadcast(dim,id,400,1,2,3,4,5,6,true,new BlockPos(-55,90,203),(byte)2);
        if (!fx.equals(roundTrip(LayoutPayloads.CrowdGunFxBroadcast.CODEC, fx, CrowdWireSize.gunFxBroadcastWireBytes(fx))))
            throw new AssertionError("fx");
        System.out.println("Production crowd codecs: round trips and exact sizes passed");
    }
}
