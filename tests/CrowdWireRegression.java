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
    public static void main(String[] args) {
        String dim = "minecraft:overworld", id = "路线🌱";
        var sync = new LayoutPayloads.CrowdComputeSync(dim, id, 301, -1L,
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
