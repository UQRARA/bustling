package dev.bustling;

/** Encoded custom payload including the UTF channel ID, before Minecraft framing/compression. */
final class CrowdWireSize {
    private CrowdWireSize() {}
    private static final int SYNC_CHANNEL = utfBytes(LayoutPayloads.CrowdComputeSync.TYPE.id().toString());
    private static final int HIT_CHANNEL = utfBytes(LayoutPayloads.CrowdHitBroadcast.TYPE.id().toString());
    private static final int FX_CHANNEL = utfBytes(LayoutPayloads.CrowdGunFxBroadcast.TYPE.id().toString());
    static int varIntSize(int value) {
        int v = value;
        for (int i = 1; i < 5; i++) {
            if ((v & ~0x7F) == 0) return i;
            v >>>= 7;
        }
        return 5;
    }

    private static int varLongSize(long value) {
        long v = value;
        for (int i = 1; i < 10; i++) {
            if ((v & ~0x7FL) == 0L) return i;
            v >>>= 7;
        }
        return 10;
    }

    private static int utfBytes(String s) {
        int utfLen = io.netty.buffer.ByteBufUtil.utf8Bytes(s);
        return varIntSize(utfLen) + utfLen;
    }

    static int behaviorWireBytes(LayoutPayloads.BehaviorState state) {
        return utfBytes(state.type().id().toString()) + 1 + utfBytes(state.rules());
    }

    static int syncPacketWireBytes(LayoutPayloads.CrowdComputeSync pkt) {
        int size = SYNC_CHANNEL + utfBytes(pkt.dim()) + utfBytes(pkt.emitterId())
                + varIntSize(pkt.totalCount()) + varLongSize(pkt.worldDay())
                + varIntSize(pkt.actors().size()) + varIntSize(pkt.deaths().size());
        size += 1 + CrowdSyncCodec.actorSectionBytes(pkt.actors());
        for (LayoutPayloads.SyncDeath d : pkt.deaths()) {
            size += varIntSize(d.index()) + 24;
        }
        return size;
    }

    static int hitBroadcastWireBytes(LayoutPayloads.CrowdHitBroadcast b) {
        return HIT_CHANNEL + utfBytes(b.dim()) + utfBytes(b.emitterId())
                + varIntSize(b.actorIndex()) + varIntSize(b.attackerEntityId()) + varIntSize(b.partOrdinal())
                + 12 + 2 + 36;
    }

    static int gunFxBroadcastWireBytes(LayoutPayloads.CrowdGunFxBroadcast b) {
        return FX_CHANNEL + utfBytes(b.dim()) + utfBytes(b.emitterId()) + varIntSize(b.actorIndex()) + 24 + 1 + 8 + 1;
    }

}
