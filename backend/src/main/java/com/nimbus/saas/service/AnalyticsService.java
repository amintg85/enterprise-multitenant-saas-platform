package com.nimbus.saas.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.AnalyticsDtos.CountrySlice;
import com.nimbus.saas.web.dto.AnalyticsDtos.Kpis;
import com.nimbus.saas.web.dto.AnalyticsDtos.MonthPoint;
import com.nimbus.saas.web.dto.AnalyticsDtos.Overview;
import com.nimbus.saas.web.dto.AnalyticsDtos.PlanSlice;
import com.nimbus.saas.web.dto.AnalyticsDtos.StatusSlice;
import com.nimbus.saas.web.dto.AnalyticsDtos.TopCustomer;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Revenue analytics computed from the tenant's own customers, subscriptions and invoices.
 *
 * <p>All SQL here is native, so it bypasses Hibernate's tenant filter: every statement filters on
 * {@code organization_id = :org} explicitly, and {@code :org} always comes from the authenticated request.
 *
 * <p>Definitions: MRR is the sum of ACTIVE and PAST_DUE subscription amounts; a historical month's MRR counts
 * subscriptions started before the month ended and not canceled by then (trials excluded). Churn (30d) is
 * subscriptions canceled in the last 30 days divided by those live now plus those canceled.
 */
@Service
public class AnalyticsService {
    private static final Logger log = LoggerFactory.getLogger(AnalyticsService.class);
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);

    private static final String MRR_AT = """
            (select coalesce(sum(s.mrr_cents), 0) from customer_subscriptions s
              where s.organization_id = :org and s.status <> 'TRIALING' and s.started_at < %1$s
                and (s.canceled_at is null or s.canceled_at >= %1$s))""";

    private final NamedParameterJdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final CacheVersions versions;
    private final ObjectMapper json;
    private final Clock clock;

    public AnalyticsService(NamedParameterJdbcTemplate jdbc, StringRedisTemplate redis, CacheVersions versions, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.versions = versions;
        this.json = json;
        this.clock = clock;
    }

    public Overview overview(int months) {
        UUID org = TenantContext.require();
        int span = Math.max(3, Math.min(months, 24));
        String key = "analytics:" + org + ":" + versions.current("org:" + org) + ":" + span;
        String cached = readCache(key);
        if (cached != null) {
            try {
                return json.readValue(cached, Overview.class);
            } catch (JacksonException e) {
                log.warn("Discarding unreadable analytics cache entry: {}", e.getOriginalMessage());
            }
        }
        Overview fresh = compute(org, span);
        writeCache(key, fresh);
        return fresh;
    }

    Overview compute(UUID org, int span) {
        Instant now = clock.instant();
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("org", org)
                .addValue("now", Timestamp.from(now))
                .addValue("ago30", Timestamp.from(now.minus(Duration.ofDays(30))))
                .addValue("span", span);

        Kpis kpis = jdbc.queryForObject("""
                select
                  (select coalesce(sum(mrr_cents), 0) from customer_subscriptions
                    where organization_id = :org and status in ('ACTIVE', 'PAST_DUE')) as mrr,
                  (select count(*) from customers where organization_id = :org and status = 'ACTIVE') as active_customers,
                  (select count(distinct customer_id) from customer_subscriptions
                    where organization_id = :org and status in ('ACTIVE', 'PAST_DUE')) as paying,
                  (select count(*) from customer_subscriptions
                    where organization_id = :org and status in ('ACTIVE', 'PAST_DUE')) as live_subs,
                  (select count(*) from customer_subscriptions
                    where organization_id = :org and canceled_at >= :ago30) as canceled_30d,
                  (select count(*) from customers where organization_id = :org and created_at >= :ago30) as new_30d,
                  (select coalesce(sum(amount_cents), 0) from invoices
                    where organization_id = :org and status = 'PAID' and paid_at >= :ago30) as collected_30d,
                  (select coalesce(sum(amount_cents), 0) from invoices where organization_id = :org and status = 'OPEN') as outstanding,
                  (select coalesce(sum(amount_cents), 0) from invoices
                    where organization_id = :org and status = 'OPEN' and due_at < :now) as overdue,
                  (select count(*) from invoices where organization_id = :org and status = 'OPEN' and due_at < :now) as overdue_count,
                  %s as mrr_now_hist,
                  %s as mrr_30d_hist
                """.formatted(MRR_AT.formatted(":now"), MRR_AT.formatted(":ago30")), p, (rs, i) -> {
            long mrr = rs.getLong("mrr");
            long paying = rs.getLong("paying");
            long live = rs.getLong("live_subs");
            long canceled = rs.getLong("canceled_30d");
            long histNow = rs.getLong("mrr_now_hist");
            long hist30 = rs.getLong("mrr_30d_hist");
            return new Kpis(mrr, mrr * 12, rs.getLong("active_customers"), paying == 0 ? 0 : mrr / paying,
                    live + canceled == 0 ? 0 : round1(100.0 * canceled / (live + canceled)), rs.getLong("new_30d"),
                    rs.getLong("collected_30d"), rs.getLong("outstanding"), rs.getLong("overdue"), rs.getLong("overdue_count"),
                    hist30 == 0 ? 0 : round1(100.0 * (histNow - hist30) / hist30));
        });

        List<MonthPoint> monthSeries = jdbc.query("""
                with bounds as (
                  select m as m_start, least(m + interval '1 month', cast(:now as timestamptz)) as m_end
                    from generate_series(date_trunc('month', cast(:now as timestamptz), 'UTC') - (:span - 1) * interval '1 month',
                                         date_trunc('month', cast(:now as timestamptz), 'UTC'), interval '1 month') as m
                )
                select to_char(b.m_start at time zone 'UTC', 'YYYY-MM') as month,
                  %s as mrr,
                  (select count(*) from customer_subscriptions s where s.organization_id = :org and s.status <> 'TRIALING'
                     and s.started_at < b.m_end and (s.canceled_at is null or s.canceled_at >= b.m_end)) as active_subs,
                  (select count(*) from customers c where c.organization_id = :org
                     and c.created_at >= b.m_start and c.created_at < b.m_end) as new_customers,
                  (select count(distinct s.customer_id) from customer_subscriptions s where s.organization_id = :org
                     and s.canceled_at >= b.m_start and s.canceled_at < b.m_end) as churned,
                  (select coalesce(sum(i.amount_cents), 0) from invoices i where i.organization_id = :org and i.status = 'PAID'
                     and i.paid_at >= b.m_start and i.paid_at < b.m_end) as collected
                from bounds b order by b.m_start
                """.formatted(MRR_AT.formatted("b.m_end")), p,
                (rs, i) -> new MonthPoint(rs.getString("month"), rs.getLong("mrr"), rs.getLong("new_customers"), rs.getLong("churned"),
                        rs.getLong("collected"), rs.getLong("active_subs")));

        List<PlanSlice> plans = jdbc.query("""
                select plan_name, sum(mrr_cents) as mrr, count(*) as subs from customer_subscriptions
                 where organization_id = :org and status in ('ACTIVE', 'PAST_DUE')
                 group by plan_name order by mrr desc limit 8
                """, p, (rs, i) -> new PlanSlice(rs.getString("plan_name"), rs.getLong("mrr"), rs.getLong("subs")));

        List<StatusSlice> statuses = jdbc.query("""
                select case when status = 'OPEN' and due_at < :now then 'OVERDUE' else status end as s,
                       count(*) as n, coalesce(sum(amount_cents), 0) as amount
                  from invoices where organization_id = :org
                 group by 1 order by 2 desc
                """, p, (rs, i) -> new StatusSlice(rs.getString("s"), rs.getLong("n"), rs.getLong("amount")));

        List<CountrySlice> countries = jdbc.query("""
                select coalesce(c.country, '--') as country, count(*) as customers,
                       coalesce(sum((select coalesce(sum(s.mrr_cents), 0) from customer_subscriptions s
                         where s.organization_id = :org and s.customer_id = c.id and s.status in ('ACTIVE', 'PAST_DUE'))), 0) as mrr
                  from customers c where c.organization_id = :org
                 group by 1 order by mrr desc, customers desc limit 8
                """, p, (rs, i) -> new CountrySlice(rs.getString("country"), rs.getLong("customers"), rs.getLong("mrr")));

        List<TopCustomer> top = jdbc.query("""
                select c.id, c.name, c.company, sum(s.mrr_cents) as mrr
                  from customers c join customer_subscriptions s on s.customer_id = c.id and s.organization_id = :org
                 where c.organization_id = :org and s.status in ('ACTIVE', 'PAST_DUE')
                 group by c.id, c.name, c.company order by mrr desc limit 5
                """, p, (rs, i) -> new TopCustomer(rs.getString("id"), rs.getString("name"), rs.getString("company"), rs.getLong("mrr")));

        return new Overview(kpis, monthSeries, plans, statuses, countries, top, now.toString());
    }

    private String readCache(String key) {
        try {
            return redis.opsForValue().get(key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void writeCache(String key, Overview value) {
        try {
            redis.opsForValue().set(key, json.writeValueAsString(value), CACHE_TTL);
        } catch (RuntimeException e) {
            log.debug("Analytics cache write skipped: {}", e.getMessage());
        }
    }

    static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
