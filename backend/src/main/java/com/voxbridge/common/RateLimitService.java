package com.voxbridge.common;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory per-user sliding-window rate limiter for expensive upload and job-creation endpoints.
 */
@Service
public class RateLimitService {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private final Map<String, Deque<Instant>> requestTimestamps = new ConcurrentHashMap<>();

    public boolean tryConsume(String bucketKey, int maxRequestsPerMinute) {
        if (maxRequestsPerMinute <= 0) {
            return false;
        }
        Instant now = Instant.now();
        Instant cutoff = now.minus(WINDOW);

        Deque<Instant> timestamps = requestTimestamps.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxRequestsPerMinute) {
                return false;
            }
            timestamps.addLast(now);
            return true;
        }
    }

    public void reset() {
        requestTimestamps.clear();
    }
}
