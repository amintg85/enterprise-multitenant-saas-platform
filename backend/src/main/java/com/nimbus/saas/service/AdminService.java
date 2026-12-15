package com.nimbus.saas.service;

import com.nimbus.saas.billing.BillingService;
import com.nimbus.saas.domain.Enums.OrgStatus;
import com.nimbus.saas.domain.Membership;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.User;
import com.nimbus.saas.repo.BillingInvoiceRepository;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.UserRepository;
import com.nimbus.saas.security.AuthenticatedUser;
import com.nimbus.saas.security.CurrentUser;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.AdminDtos.MonthPoint;
import com.nimbus.saas.web.dto.AdminDtos.PlanSlice;
import com.nimbus.saas.web.dto.AdminDtos.PlatformKpis;
import com.nimbus.saas.web.dto.AdminDtos.PlatformOverview;
import com.nimbus.saas.web.dto.AdminDtos.TenantDetail;
import com.nimbus.saas.web.dto.AdminDtos.TenantRow;
import com.nimbus.saas.web.dto.AdminDtos.TenantUsage;
import com.nimbus.saas.web.dto.OrgDtos.MemberView;
import com.nimbus.saas.web.dto.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The platform (super admin) console: cross-tenant metrics and tenant lifecycle. Every endpoint that reaches
 * here is restricted to PLATFORM_ADMIN in SecurityConfig. Aggregates use native SQL; reads of tenant-owned
 * entities run in an explicit root scope.
 */
@Service
public class AdminService {
    private static final Map<String, String> TENANT_SORTS = Map.of(
            "name", "o.name", "createdAt", "o.created_at", "members", "members", "customers", "customers", "apiCalls30d", "api_calls");

    private final NamedParameterJdbcTemplate jdbc;
    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;
    private final UserRepository users;
    private final BillingInvoiceRepository billingInvoices;
    private final BillingService billing;
    private final AuditService audit;
    private final NotificationService notifications;
    private final CacheVersions cache;
    private final Clock clock;

    public AdminService(NamedParameterJdbcTemplate jdbc, OrganizationRepository organizations, MembershipRepository memberships,
            UserRepository users, BillingInvoiceRepository billingInvoices, BillingService billing, AuditService audit,
            NotificationService notifications, CacheVersions cache, Clock clock) {
        this.jdbc = jdbc;
        this.organizations = organizations;
        this.memberships = memberships;
        this.users = users;
        this.billingInvoices = billingInvoices;
        this.billing = billing;
        this.audit = audit;
        this.notifications = notifications;
        this.cache = cache;
        this.clock = clock;
    }

    public PlatformOverview overview() {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("now", Timestamp.from(clock.instant()))
                .addValue("ago30", Timestamp.from(clock.instant().minus(Duration.ofDays(30))))
                .addValue("day30", java.time.LocalDate.now(clock.withZone(java.time.ZoneOffset.UTC)).minusDays(29));
        // Platform MRR: list price of every active or past-due tenant subscription that isn't suspended.
        PlatformKpis kpis = jdbc.queryForObject("""
                select
                  (select count(*) from organizations) as tenants,
                  (select count(*) from organizations where status = 'ACTIVE' and subscription_status = 'ACTIVE') as active,
                  (select count(*) from organizations where subscription_status = 'TRIALING') as trialing,
                  (select count(*) from organizations where subscription_status = 'PAST_DUE') as past_due,
                  (select count(*) from organizations where status = 'SUSPENDED') as suspended,
                  (select count(*) from users) as users,
                  (select coalesce(sum(p.monthly_price_cents), 0) from organizations o join plans p on p.id = o.plan_id
                    where o.status = 'ACTIVE' and o.subscription_status in ('ACTIVE', 'PAST_DUE')) as mrr,
                  (select coalesce(sum(amount_cents), 0) from billing_invoices where status = 'PAID' and paid_at >= :ago30) as revenue30,
                  (select coalesce(sum(quantity), 0) from usage_daily where metric = 'api_calls' and day >= :day30) as calls30
                """, p, (rs, i) -> new PlatformKpis(rs.getLong("tenants"), rs.getLong("active"), rs.getLong("trialing"), rs.getLong("past_due"),
                rs.getLong("suspended"), rs.getLong("users"), rs.getLong("mrr"), rs.getLong("revenue30"), rs.getLong("calls30")));

        // Monthly series from billing records: MRR at month end = paid invoices whose service period spans that instant.
        List<MonthPoint> months = jdbc.query("""
                with bounds as (
                  select m as m_start, least(m + interval '1 month', cast(:now as timestamptz)) as m_end
                    from generate_series(date_trunc('month', cast(:now as timestamptz), 'UTC') - interval '11 months',
                                         date_trunc('month', cast(:now as timestamptz), 'UTC'), interval '1 month') as m
                )
                select to_char(b.m_start at time zone 'UTC', 'YYYY-MM') as month,
                  (select count(*) from organizations o where o.created_at >= b.m_start and o.created_at < b.m_end) as signups,
                  (select coalesce(sum(bi.amount_cents), 0) from billing_invoices bi where bi.status = 'PAID'
                     and bi.period_start < b.m_end and bi.period_end >= b.m_end - interval '1 second') as mrr,
                  (select coalesce(sum(bi.amount_cents), 0) from billing_invoices bi where bi.status = 'PAID'
                     and bi.paid_at >= b.m_start and bi.paid_at < b.m_end) as revenue
                from bounds b order by b.m_start
                """, p, (rs, i) -> new MonthPoint(rs.getString("month"), rs.getLong("signups"), rs.getLong("mrr"), rs.getLong("revenue")));

        List<PlanSlice> plans = jdbc.query("""
                select p.name, count(o.id) as tenants,
                       coalesce(sum(case when o.status = 'ACTIVE' and o.subscription_status in ('ACTIVE', 'PAST_DUE')
                                         then p.monthly_price_cents else 0 end), 0) as mrr
                  from plans p left join organizations o on o.plan_id = p.id
                 group by p.name, p.sort_order order by p.sort_order
                """, p, (rs, i) -> new PlanSlice(rs.getString("name"), rs.getLong("tenants"), rs.getLong("mrr")));

        List<TenantUsage> usage = jdbc.query("""
                select o.id, o.name, coalesce(sum(u.quantity), 0) as calls
                  from organizations o left join usage_daily u on u.organization_id = o.id and u.metric = 'api_calls' and u.day >= :day30
                 group by o.id, o.name order by calls desc, o.name limit 6
                """, p, (rs, i) -> new TenantUsage(rs.getObject("id", UUID.class), rs.getString("name"), rs.getLong("calls")));
        return new PlatformOverview(kpis, months, plans, usage);
    }

    public PageResponse<TenantRow> tenants(String q, String status, String plan, int page, int size, String sort) {
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("day30", java.time.LocalDate.now(clock.withZone(java.time.ZoneOffset.UTC)).minusDays(29));
        if (q != null && !q.isBlank()) {
            where.append(" and (lower(o.name) like :q escape '\\' or lower(o.slug) like :q escape '\\' or lower(coalesce(o.billing_email, '')) like :q escape '\\')");
            p.addValue("q", Params.likePattern(q));
        }
        if (status != null && !status.isBlank()) {
            String s = status.trim().toUpperCase(Locale.ROOT);
            if (s.equals("SUSPENDED") || s.equals("ACTIVE_ORG")) {
                where.append(" and o.status = :status");
                p.addValue("status", s.equals("SUSPENDED") ? "SUSPENDED" : "ACTIVE");
            } else {
                Params.parse(com.nimbus.saas.domain.Enums.SubscriptionStatus.class, s, "status");
                where.append(" and o.subscription_status = :status");
                p.addValue("status", s);
            }
        }
        if (plan != null && !plan.isBlank()) {
            where.append(" and p.code = :plan");
            p.addValue("plan", plan.trim().toUpperCase(Locale.ROOT));
        }
        String order = "o.created_at desc";
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String column = TENANT_SORTS.get(parts[0].trim());
            if (column == null) {
                throw ApiException.badRequest("Cannot sort by '" + parts[0].trim() + "'. Allowed: " + String.join(", ", TENANT_SORTS.keySet()) + ".");
            }
            order = column + (parts.length > 1 && parts[1].trim().equalsIgnoreCase("asc") ? " asc" : " desc");
        }
        int bounded = Math.max(1, Math.min(size, Params.MAX_PAGE_SIZE));
        if (page < 0) throw ApiException.badRequest("page must be 0 or greater.");
        p.addValue("limit", bounded).addValue("offset", (long) page * bounded);
        String from = " from organizations o join plans p on p.id = o.plan_id" + where;
        Long total = jdbc.queryForObject("select count(*)" + from, p, Long.class);
        List<TenantRow> rows = jdbc.query("""
                select o.id, o.name, o.slug, o.status, p.code as plan_code, o.subscription_status, o.demo, o.created_at,
                  (select count(*) from memberships m where m.organization_id = o.id) as members,
                  (select count(*) from customers c where c.organization_id = o.id) as customers,
                  (select coalesce(sum(u.quantity), 0) from usage_daily u where u.organization_id = o.id and u.metric = 'api_calls'
                     and u.day >= :day30) as api_calls
                """ + from + " order by " + order + ", o.id limit :limit offset :offset", p, AdminService::tenantRow);
        long totalElements = total == null ? 0 : total;
        return new PageResponse<>(rows, page, bounded, totalElements, (int) Math.ceil(totalElements / (double) bounded));
    }

    public TenantDetail tenant(UUID id) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("id", id)
                .addValue("day30", java.time.LocalDate.now(clock.withZone(java.time.ZoneOffset.UTC)).minusDays(29));
        List<TenantRow> rows = jdbc.query("""
                select o.id, o.name, o.slug, o.status, p.code as plan_code, o.subscription_status, o.demo, o.created_at,
                  (select count(*) from memberships m where m.organization_id = o.id) as members,
                  (select count(*) from customers c where c.organization_id = o.id) as customers,
                  (select coalesce(sum(u.quantity), 0) from usage_daily u where u.organization_id = o.id and u.metric = 'api_calls'
                     and u.day >= :day30) as api_calls
                  from organizations o join plans p on p.id = o.plan_id where o.id = :id
                """, p, AdminService::tenantRow);
        if (rows.isEmpty()) throw ApiException.notFound("Organization");
        Organization org = organizations.findById(id).orElseThrow();
        List<Membership> list = memberships.findByOrganizationIdOrderByCreatedAt(id);
        Map<UUID, User> byId = users.findAllById(list.stream().map(Membership::getUserId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<MemberView> members = list.stream().map(m -> OrganizationService.toView(m, byId.get(m.getUserId()))).toList();
        var invoices = TenantContext.asRoot(() -> billingInvoices.findTop24ByOrganizationIdOrderByIssuedAtDesc(id)).stream()
                .map(BillingService::toView).toList();
        return new TenantDetail(rows.get(0), org.getBillingEmail(), org.getTrialEndsAt(), org.getCurrentPeriodEnd(), members, invoices,
                billing.usageSeries(id, 30));
    }

    @Transactional
    public void setSuspended(UUID id, boolean suspended, String reason) {
        AuthenticatedUser actor = CurrentUser.get();
        Organization org = organizations.findById(id).orElseThrow(() -> ApiException.notFound("Organization"));
        OrgStatus target = suspended ? OrgStatus.SUSPENDED : OrgStatus.ACTIVE;
        if (org.getStatus() == target) {
            throw ApiException.conflict("The organization is already " + target.name().toLowerCase(Locale.ROOT) + ".");
        }
        if (suspended && actor.organizationId() != null && actor.organizationId().equals(id)) {
            throw ApiException.badRequest("You can't suspend the organization you're signed in to.");
        }
        org.setStatus(target);
        String why = reason == null || reason.isBlank() ? "" : reason.trim();
        audit.record(id, actor.userId(), actor.email(), suspended ? "platform.tenant_suspended" : "platform.tenant_reactivated", "organization", id,
                (suspended ? "Suspended " : "Reactivated ") + org.getName() + " (platform admin)" + (why.isEmpty() ? "" : ": " + why),
                why.isEmpty() ? Map.of() : Map.of("reason", why));
        if (!suspended) {
            notifications.notify(id, NotificationService.ADMINS, "platform.reactivated", "Access restored",
                    "Your organization was reactivated by the Nimbus team.", "/");
        }
        cache.bumpTenant(id);
    }

    private static TenantRow tenantRow(ResultSet rs, int i) throws SQLException {
        return new TenantRow(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("slug"), rs.getString("status"),
                rs.getString("plan_code"), rs.getString("subscription_status"), rs.getLong("members"), rs.getLong("customers"),
                rs.getLong("api_calls"), rs.getBoolean("demo"), rs.getTimestamp("created_at").toInstant());
    }
}
