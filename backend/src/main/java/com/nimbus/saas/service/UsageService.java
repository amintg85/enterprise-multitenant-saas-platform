package com.nimbus.saas.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Durable, replica-safe API metering. The tenant row serializes monthly quota reservation. */
@Service
public class UsageService {
    public static final String API_CALLS = "api_calls";
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public UsageService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public void recordApiCall(UUID organizationId) {
        Integer limit = jdbc.queryForObject("""
                select p.api_call_limit from organizations o join plans p on p.id = o.plan_id
                 where o.id = ? for update of o
                """, Integer.class, organizationId);
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Long used = jdbc.queryForObject("""
                select coalesce(sum(quantity), 0) from usage_daily
                 where organization_id = ? and metric = ? and day >= ? and day <= ?
                """, Long.class, organizationId, API_CALLS, today.withDayOfMonth(1), today);
        if (used != null && used >= limit) throw ApiException.planLimit("Your monthly API call allowance has been reached.");
        jdbc.update("""
                insert into usage_daily (organization_id, metric, day, quantity) values (?, ?, ?, 1)
                on conflict (organization_id, metric, day) do update set quantity = usage_daily.quantity + 1
                """, organizationId, API_CALLS, today);
    }

    /** Every accepted reservation is committed to usage_daily; there is no volatile pending buffer. */
    public long pending(UUID organizationId, LocalDate day) { return 0; }
}
