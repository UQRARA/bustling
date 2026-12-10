package dev.bustling;

/** Encoded custom payload including the UTF channel ID, before Minecraft framing/compression. */
final class CrowdWireSize {
    private CrowdWireSize() {}
    private static final int SYNC_CHANNEL = utfBytes(LayoutPayloads.CrowdComputeSync.TYPE.id().toString());
    private static final int HIT_CHANNEL = utfBytes(LayoutPayloads.CrowdHitBroadcast.TYPE.id().toString());
    private static final int FX_CHANNEL = utfBytes(LayoutPayloads.CrowdGunFxBroadcast.TYPE.id().toString());
    private static int varIntSize(int value) {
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
        if (s == null || s.isEmpty()) return 1;
        int utfLen = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x80) utfLen += 1;
            else if (c < 0x800) utfLen += 2;
            else if (Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                utfLen += 4;
                i++;
            } else utfLen += 3;
        }
        return varIntSize(utfLen) + utfLen;
    }

    static int syncPacketWireBytes(LayoutPayloads.CrowdComputeSync pkt) {
        int size = SYNC_CHANNEL + utfBytes(pkt.dim()) + utfBytes(pkt.emitterId())
                + varIntSize(pkt.totalCount()) + varLongSize(pkt.worldDay())
                + varIntSize(pkt.actors().size()) + varIntSize(pkt.deaths().size());
        for (LayoutPayloads.SyncActor a : pkt.actors()) {
            size += varIntSize(a.index()) + 24 + 8 + 1 + varIntSize(a.aggroTarget());
        }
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
