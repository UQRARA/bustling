package dev.bustling;

enum PerformancePreset {
    PERFORMANCE(0x9CD450, 12, 96, 192, .50, 1, false, false, 24, 144, 3.4),
    BALANCED(0x43A8F1, 24, 192, 512, .35, 2, false, true, 108, 240, 1.8),
    QUALITY(0xF06C68, 64, 384, 1024, .20, 4, true, true, 420, 420, .9);

    final int color, radius, visibleRadius, count, budget;
    final boolean shadows, footsteps;
    final double standing, closedGearSpeed, openGearSpeed, blinkInterval;

    PerformancePreset(int color, int radius, int visibleRadius, int count, double standing, int budget, boolean shadows,
                      boolean footsteps, double closedGearSpeed, double openGearSpeed, double blinkInterval) {
        this.color = color;
        this.radius = radius;
        this.visibleRadius = visibleRadius;
        this.count = count;
        this.standing = standing;
        this.budget = budget;
        this.shadows = shadows;
        this.footsteps = footsteps;
        this.closedGearSpeed = closedGearSpeed;
        this.openGearSpeed = openGearSpeed;
        this.blinkInterval = blinkInterval;
    }

    String key() { return name().toLowerCase(java.util.Locale.ROOT); }

    static PerformancePreset read(String value) {
        for (var preset : values()) if (preset.key().equals(value.trim())) return preset;
        return null;
    }
}
