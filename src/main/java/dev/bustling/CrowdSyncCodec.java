package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import static dev.bustling.LayoutPayloads.*;

/** Each packet is independently decodable. Delta semantics apply only to roster membership. */
final class CrowdSyncCodec {
    private static final int HURT = 1, AGGRO = 2, TARGET = 4, WIDE = 8, NEXT = 16, RAW_SPEED = 32, LEVEL_Y = 64, PANIC = 128;
    private static final int SCALE = 256;
    private static final double YAW_STEP = Math.PI / 128;
    private record Anchor(int x, int y, int z) {}
    private static Anchor anchor(List<SyncActor> actors) {
        var a = ForgeJdk.first(actors);
        return new Anchor((int)Math.floor(a.x()), (int)Math.floor(a.y()), (int)Math.floor(a.z()));
    }
    private static long offset(double value, int origin) { return Math.round((value - origin) * SCALE); }
    private static boolean fits(double value, int origin) {
        long v = offset(value, origin);
        return Double.isFinite(value) && v >= Short.MIN_VALUE && v <= Short.MAX_VALUE;
    }
    private static int flags(SyncActor a, int previous, Anchor base) {
        int flags = (a.hurt() ? HURT : 0) | (a.aggro() ? AGGRO : 0);
        if (a.panic()) flags |= PANIC;
        if (a.aggroTarget() >= 0) flags |= TARGET;
        if (a.index() == previous + 1) flags |= NEXT;
        if (!fits(a.x(), base.x) || !fits(a.y(), base.y) || !fits(a.z(), base.z)) flags |= WIDE;
        else if (offset(a.y(), base.y) == 0) flags |= LEVEL_Y;
        if (!(a.speed() >= 0 && a.speed() <= 255 / 32f)) flags |= RAW_SPEED;
        return flags;
    }
    static int actorSectionBytes(List<SyncActor> actors) {
        if (actors.isEmpty()) return 0;
        Anchor base = anchor(actors);
        int size = 12, previous = -1;
        for (var a : actors) {
            int f = flags(a, previous, base);
            size += 2 + ((f & WIDE) != 0 ? 24 : 6) + ((f & RAW_SPEED) != 0 ? 4 : 1);
            if ((f & LEVEL_Y) != 0) size -= 2;
            if ((f & NEXT) == 0) size += CrowdWireSize.varIntSize(a.index());
            if ((f & TARGET) != 0) size += CrowdWireSize.varIntSize(a.aggroTarget());
            previous = a.index();
        }
        return size;
    }
    static void write(FriendlyByteBuf b, CrowdComputeSync p) {
        b.writeUtf(p.dim(), 128);
        b.writeUtf(p.emitterId(), 160);
        b.writeVarInt(p.totalCount());
        b.writeVarLong(p.worldDay());
        b.writeBoolean(p.full());
        b.writeVarInt(p.actors().size());
        if (!p.actors().isEmpty()) {
            Anchor base = anchor(p.actors());
            b.writeInt(base.x); b.writeInt(base.y); b.writeInt(base.z);
            int previous = -1;
            for (var a : p.actors()) {
                int f = flags(a, previous, base);
                b.writeByte(f);
                if ((f & NEXT) == 0) b.writeVarInt(a.index());
                if ((f & WIDE) != 0) {
                    b.writeDouble(a.x()); b.writeDouble(a.y()); b.writeDouble(a.z());
                } else {
                    b.writeShort((int)offset(a.x(), base.x));
                    if ((f & LEVEL_Y) == 0) b.writeShort((int)offset(a.y(), base.y));
                    b.writeShort((int)offset(a.z(), base.z));
                }
                b.writeByte((int)Math.round(a.yaw() / YAW_STEP));
                if ((f & RAW_SPEED) != 0) b.writeFloat(a.speed());
                else b.writeByte(Math.round(a.speed() * 32));
                if ((f & TARGET) != 0) b.writeVarInt(a.aggroTarget());
                previous = a.index();
            }
        }
        b.writeVarInt(p.deaths().size());
        for (var d : p.deaths()) {
            b.writeVarInt(d.index()); b.writeDouble(d.x()); b.writeDouble(d.y()); b.writeDouble(d.z());
        }
    }
    private static int count(FriendlyByteBuf b) {
        int n = b.readVarInt();
        if (n < 0 || n > 20000) throw new IllegalArgumentException("Invalid crowd roster size " + n);
        return n;
    }
    static CrowdComputeSync read(FriendlyByteBuf b) {
        String dim = b.readUtf(128), id = b.readUtf(160);
        int total = b.readVarInt();
        long day = b.readVarLong();
        boolean full = b.readBoolean();
        int n = count(b);
        var actors = new ArrayList<SyncActor>(n);
        if (n > 0) {
            Anchor base = new Anchor(b.readInt(), b.readInt(), b.readInt());
            int previous = -1;
            for (int i = 0; i < n; i++) {
                int f = b.readUnsignedByte();
                int index = (f & NEXT) != 0 ? previous + 1 : b.readVarInt();
                boolean wide = (f & WIDE) != 0;
                double x = wide ? b.readDouble() : base.x + b.readShort() / (double) SCALE;
                double y = wide ? b.readDouble() : base.y + ((f & LEVEL_Y) == 0 ? b.readShort() / (double) SCALE : 0);
                double z = wide ? b.readDouble() : base.z + b.readShort() / (double) SCALE;
                float yaw = (float)(b.readByte() * YAW_STEP);
                float speed = (f & RAW_SPEED) != 0 ? b.readFloat() : b.readUnsignedByte() / 32f;
                int target = (f & TARGET) != 0 ? b.readVarInt() : -1;
                actors.add(new SyncActor(index, x, y, z, yaw, speed, (f & HURT) != 0, (f & AGGRO) != 0, target, (f & PANIC) != 0));
                previous = index;
            }
        }
        int dead = count(b);
        var deaths = new ArrayList<SyncDeath>(dead);
        for (int i = 0; i < dead; i++)
            deaths.add(new SyncDeath(b.readVarInt(), b.readDouble(), b.readDouble(), b.readDouble()));
        return new CrowdComputeSync(dim, id, total, day, full, actors, deaths);
    }
}
