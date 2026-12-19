package dev.bustling;

/** Playback clock for one actor. Other actors' delta packets must not restart this clock. */
final class SnapshotMotion {
    static final double GRACE = .15;
    private double mean;
    double vx, vz;

    void reset() { mean = vx = vz = 0; }

    double update(double elapsed, double dx, double dz, double speed, double oldSpeed, double remaining) {
        double distance = Math.hypot(dx, dz);
        if (speed <= 0) {
            reset();
            return .05;
        }
        // Measure the interval in the same game clock that consumes the track. In particular
        // a 400 ms arrival gap at /tick rate 10 represents only 200 ms of playback.
        double observed = elapsed;
        if (oldSpeed <= 0 || observed <= 0 || observed > .65) {
            mean = 0;
            observed = distance / speed;
        }
        observed = ForgeJdk.clamp(observed, .05, .6);
        mean = mean == 0 ? observed : mean + .25 * (observed - mean);

        // A packet arriving early still has part of the previous segment to play. A late
        // packet may already have been partially predicted. Correct the lag gradually
        // instead of covering either residual in exactly one packet interval.
        double travel = remaining / speed;
        double duration = ForgeJdk.clamp(travel + .2 * (mean - travel), mean * .55, mean * 1.8);
        double velocity = distance < 1e-6 ? 0 : Math.min(speed, remaining / duration) / distance;
        vx = dx * velocity;
        vz = dz * velocity;
        return duration;
    }

    // Match the segment's terminal velocity, then brake to zero. No drift during prolonged packet loss.
    static double predictionTime(double late) {
        double t = ForgeJdk.clamp(late, 0, GRACE);
        return t * (1 - .5 * t / GRACE);
    }
}
