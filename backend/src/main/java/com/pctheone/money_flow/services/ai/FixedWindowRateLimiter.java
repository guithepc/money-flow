package com.pctheone.money_flow.services.ai;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

//---- In-memory fixed-window counter per key (an IP plus what it is doing). One backend instance today, so memory
//---- is enough; with more instances this moves to Postgres or Redis. Old windows are swept when the map grows.
public class FixedWindowRateLimiter {

    static final int SWEEP_ABOVE = 10_000;

    private record Window(long startMillis, int count) {}

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public FixedWindowRateLimiter(Clock clock) {
        this.clock = clock;
    }

    //---- Counts this attempt and tells whether it is within the limit.
    public boolean allow(String key, int limit, Duration window) {
        long now = clock.millis();
        long length = window.toMillis();
        if (windows.size() > SWEEP_ABOVE)
            windows.entrySet().removeIf(entry -> now - entry.getValue().startMillis() >= length);
        Window updated = windows.compute(key, (k, current) -> current == null || now - current.startMillis() >= length
                ? new Window(now, 1)
                : new Window(current.startMillis(), current.count() + 1));
        return updated.count() <= limit;
    }
}
