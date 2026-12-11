package dev.bustling;

/** Playback clock for one actor. Other actors' delta packets must not restart this clock. */
final class SnapshotMotion {
    static final double GRACE = .15;
    private double mean;
    double vx, vz;

    void reset() { mean = vx = vz = 0; }

    double update(long previous, long now, double dx, double dz, double speed, double oldSpeed) {
        double distance = Math.hypot(dx, dz);
        double observed = (now - previous) * 1e-9;
        if (previous == 0 || oldSpeed <= .15 || observed > .65) {
            mean = 0;
            observed = distance / Math.max(.15, speed);
        }
        // Backlogged packets can arrive together. Never learn an interval below one simulation tick.
        observed = Math.clamp(observed, .05, .45);
        mean = mean == 0 ? observed : mean + .35 * (observed - mean);
        double duration = speed <= .15 ? .05 : Math.max(mean, observed * .92);
        double velocity = distance < .001 || speed <= .15 ? 0 : Math.min(speed, distance / duration) / distance;
        vx = dx * velocity;
        vz = dz * velocity;
        return duration;
    }

    // Match the segment's terminal velocity, then brake to zero. No drift during prolonged packet loss.
    static double predictionTime(double late) {
        double t = Math.clamp(late, 0, GRACE);
        return t * (1 - .5 * t / GRACE);
    }
}
