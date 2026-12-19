package dev.bustling;

/** Detect sustained lack of net displacement, including walkers shuffling in place.
 * The caller still sweeps and reserves every step. Never teleports or changes the destination. */
final class CrowdRelief {
    private long start, last, until, cooldown;
    private double originX, originZ, heading;
    private int peers;
    private double freeX, freeZ;

    boolean sample(long tick, int index, double x, double z) {
        if (tick < until && tick >= last && tick - last <= 5) { last = tick; return false; }
        if (tick - last > 5 || tick < last || tick < cooldown || Math.hypot(x-originX,z-originZ) > .34) {
            start = tick;
            originX = x;
            originZ = z;
            until = 0;
        }
        last = tick;
        if (tick-start < 32 + (index & 7)) return false;
        start = tick;
        originX = x;
        originZ = z;
        peers = 0;
        freeX = freeZ = 0;
        return true;
    }

    void observe(double dx, double dz) {
        double d = Math.hypot(dx,dz);
        if (d > 1.6) return;
        peers++;
        if (d < 1e-5) return;
        freeX -= dx * (1.65-d) / d;
        freeZ -= dz * (1.65-d) / d;
    }

    interface Clear { boolean test(double x, double z); }

    void choose(int index, Clear clear) {
        if (peers < 3) return;
        double outward = Math.hypot(freeX,freeZ) < .15 ? index * 2.399963 : Math.atan2(freeX,freeZ);
        for (int k=0; k<5; k++) {
            int side = ((k+index)&1) == 0 ? 1 : -1;
            double angle = outward + side*((k+1)/2)*.78;
            if (!clear.test(originX+.8*Math.sin(angle),originZ+.8*Math.cos(angle))) continue;
            heading = angle;
            until = last + 15;
            cooldown = until + 24;
            break;
        }
    }

    boolean escaping(long tick) { return tick < until && tick >= last; }
    double heading() { return heading; }
}
