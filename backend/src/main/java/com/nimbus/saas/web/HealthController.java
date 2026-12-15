package com.nimbus.saas.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Liveness plus dependency checks, without exposing versions or configuration. */
@RestController
@Tag(name = "Health")
public class HealthController {
    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public HealthController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @GetMapping("/api/health")
    @Operation(summary = "Service health (database and Redis)")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        boolean db = check(() -> jdbc.queryForObject("select 1", Integer.class));
        boolean cache = check(() -> redis.execute((org.springframework.data.redis.core.RedisCallback<String>) c -> c.ping()));
        body.put("status", db ? (cache ? "ok" : "degraded") : "down");
        body.put("database", db ? "up" : "down");
        body.put("redis", cache ? "up" : "down");
        return ResponseEntity.status(db ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    private static boolean check(java.util.function.Supplier<?> probe) {
        try {
            probe.get();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
