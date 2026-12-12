package dev.bustling;

/** One reaction per encounter with a cluster. A death site is never a movement boundary. */
final class CrowdFear {
    private static final double RADIUS = 12;
    private long lastExposure = Long.MIN_VALUE, started;
    private int duration;
    private double x, z;
    int direction;
    double intensity;

    /** Reused scratch, independently owned by the server and local planners. */
    static final class Field {
        double dx, dz, nearestX, nearestY, nearestZ, strength, total;
        void reset() {
            dx = dz = strength = total = 0;
        }

        void add(double x, double y, double z) {
            double squared = x*x + z*z;
            if (Math.abs(y) >= 4 || squared >= RADIUS*RADIUS) return;
            double distance = Math.sqrt(squared);
            double weight = 1 - distance / RADIUS;
            if (weight > strength) {
                nearestX = x;
                nearestY = y;
                nearestZ = z;
                strength = weight;
            }
            total += weight;
            double scale = weight / Math.max(distance, .35);
            dx += x * scale;
            dz += z * scale;
        }
    }

    boolean react(Field f, long tick, int index, double heading, boolean line) {
        intensity = 0;
        if (f.strength <= 0) return false;
        boolean fresh = lastExposure == Long.MIN_VALUE || tick < lastExposure || tick - lastExposure > 40;
        lastExposure = tick;
        if (fresh) {
            started = tick;
            duration = 14 + (int)(50 * f.strength) + Math.floorMod(index * 7, 9);
            direction = 0;
            x = f.dx;
            z = f.dz;
            double length = Math.hypot(x, z);
            if (length < .24 * f.total) {
                // Opposing sources cancel at the midpoint. Take a tangent in open
                // space, or continue down the existing lane on a narrow path.
                if (line || Math.hypot(f.nearestX, f.nearestZ) < .01) {
                    x = Math.sin(heading);
                    z = Math.cos(heading);
                } else {
                    double side = (index & 1) == 0 ? 1 : -1;
                    x = side * f.nearestZ;
                    z = -side * f.nearestX;
                }
                length = Math.hypot(x, z);
            }
            x /= length;
            z /= length;
        }
        long remaining = duration - (tick - started);
        if (remaining <= 0) return false;
        intensity = f.strength * Math.min(1, remaining / 12.0);
        return true;
    }

    double dx() { return x; }
    double dz() { return z; }
}
