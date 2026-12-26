package com.liftsync.performance;

enum PerformanceCategory {

    READ(100, 500),
    WRITE(200, 1000),
    BCRYPT(300, 1500),
    HEAVY(500, 2500);

    final long objectiveMs;
    final long ceilingMs;

    PerformanceCategory(long objectiveMs, long ceilingMs) {
        this.objectiveMs = objectiveMs;
        this.ceilingMs = ceilingMs;
    }
}
