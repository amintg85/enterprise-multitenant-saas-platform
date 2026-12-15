package com.nimbus.saas.service;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Per-organization cache generation numbers. Writes bump the generation, which makes every cached
 * analytics result for that tenant unreachable at once (keys embed the generation), without scanning keys.
 */
@Component
public class CacheVersions {
    private final StringRedisTemplate redis;
    private final ConcurrentHashMap<String, AtomicLong> local = new ConcurrentHashMap<>();

    public CacheVersions(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public long current(String scope) {
        try {
            String v = redis.opsForValue().get("cv:" + scope);
            return v == null ? 0 : Long.parseLong(v);
        } catch (RuntimeException e) {
            return local.computeIfAbsent(scope, k -> new AtomicLong()).get();
        }
    }

    public void bump(String scope) {
        local.computeIfAbsent(scope, k -> new AtomicLong()).incrementAndGet();
        try {
            redis.opsForValue().increment("cv:" + scope);
        } catch (RuntimeException ignored) {
            // Redis unavailable: the in-memory generation above still invalidates this instance's view.
        }
    }

    public void bumpTenant(UUID organizationId) {
        bump("org:" + organizationId);
        bump("platform");
    }
}
