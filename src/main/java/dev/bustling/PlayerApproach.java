package dev.bustling;

/** Horizontal movement constraints for a crowd that faces and approaches a player. */
final class PlayerApproach {
    static final double HOLD_DISTANCE = 2.0;
    static final double RETREAT_DISTANCE = 2.20;
    static final int ATTRACTION_TICKS = 200;
    static final int FEAR_TICKS = ATTRACTION_TICKS / 2;

    private PlayerApproach() {}

    static double displacement(double distance, double maxStep) {
        return ForgeJdk.clamp(HOLD_DISTANCE - distance, -maxStep, maxStep);
    }

    static boolean seesDirection(double yaw, double x, double z, boolean tracking) {
        double distance = Math.hypot(x, z);
        double forward = Math.sin(yaw) * x + Math.cos(yaw) * z;
        return distance < .001 || forward >= distance * (tracking ? .27 : .5);
    }

    static int dwellTicks(int mode) {
        return mode < 0 ? ATTRACTION_TICKS : FEAR_TICKS;
    }

    static boolean perceptive(int index) {
        return Math.floorMod(index * 73 + 13, 5) == 0;
    }

    static int noticeDelay(int index, int mode) {
        return dwellTicks(mode) + Math.floorMod(index * 19, 25);
    }

    static boolean allowsStep(double x, double z, double dx, double dz) {
        double lengthSquared = dx * dx + dz * dz;
        if (lengthSquared == 0) return true;
        double towardClosest = ForgeJdk.clamp(-(x * dx + z * dz) / lengthSquared, 0, 1);
        double nearestX = x + towardClosest * dx;
        double nearestZ = z + towardClosest * dz;
        double minimumSquared = Math.min(HOLD_DISTANCE * HOLD_DISTANCE, x * x + z * z);
        return nearestX * nearestX + nearestZ * nearestZ >= minimumSquared - 1e-8;
    }
}
