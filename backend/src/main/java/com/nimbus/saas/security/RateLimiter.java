package com.nimbus.saas.security;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Fixed-window rate limiter backed by Redis (shared across API replicas). If Redis is unreachable it
 * degrades to a per-instance in-memory window rather than failing every request.
 */
@Component
public class RateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final StringRedisTemplate redis;
    private final ConcurrentHashMap<String, long[]> local = new ConcurrentHashMap<>();

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** @return true if this hit is allowed. */
    public boolean tryAcquire(String bucket, int limit, Duration window) {
        long windowId = System.currentTimeMillis() / window.toMillis();
        String key = "rl:" + bucket + ":" + windowId;
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, window.plusSeconds(1));
            }
            return count == null || count <= limit;
        } catch (RuntimeException e) {
            log.warn("Rate limiter falling back to in-memory window: {}", e.getMessage());
            if (local.size() > 50_000) {
                local.clear();
            }
            long[] slot = local.compute(bucket, (k, v) -> v == null || v[0] != windowId ? new long[] {windowId, 1} : new long[] {windowId, v[1] + 1});
            return slot[1] <= limit;
        }
    }
}
