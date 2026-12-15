package com.nimbus.saas.billing;

import com.nimbus.saas.domain.BillingInvoice;
import com.nimbus.saas.domain.CheckoutSession;
import com.nimbus.saas.domain.Enums.CheckoutMode;
import com.nimbus.saas.domain.Enums.CheckoutStatus;
import com.nimbus.saas.domain.Enums.InvitationStatus;
import com.nimbus.saas.domain.Enums.SubscriptionStatus;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.repo.BillingInvoiceRepository;
import com.nimbus.saas.repo.CheckoutSessionRepository;
import com.nimbus.saas.repo.CustomerRepository;
import com.nimbus.saas.repo.InvitationRepository;
import com.nimbus.saas.repo.MembershipRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.PlanRepository;
import com.nimbus.saas.security.AuthenticatedUser;
import com.nimbus.saas.security.CurrentUser;
import com.nimbus.saas.service.ApiException;
import com.nimbus.saas.service.AuditService;
import com.nimbus.saas.service.NotificationService;
import com.nimbus.saas.service.Scoped;
import com.nimbus.saas.service.UsageService;
import com.nimbus.saas.tenancy.TenantContext;
import com.nimbus.saas.web.dto.BillingDtos.BillingInvoiceView;
import com.nimbus.saas.web.dto.BillingDtos.CheckoutResponse;
import com.nimbus.saas.web.dto.BillingDtos.DemoCheckoutView;
import com.nimbus.saas.web.dto.BillingDtos.PlanView;
import com.nimbus.saas.web.dto.BillingDtos.SubscriptionSummary;
import com.nimbus.saas.web.dto.BillingDtos.UsageMeter;
import com.nimbus.saas.web.dto.BillingDtos.UsagePoint;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Nimbus's own subscription billing for tenants (plans, checkout, usage limits, platform invoices). */
@Service
public class BillingService {
    private static final Logger log = LoggerFactory.getLogger(BillingService.class);

    private final PlanRepository plans;
    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;
    private final InvitationRepository invitations;
    private final CustomerRepository customers;
    private final BillingInvoiceRepository billingInvoices;
    private final CheckoutSessionRepository checkoutSessions;
    private final PaymentGateway gateway;
    private final UsageService usage;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;
    private final Clock clock;

    public BillingService(PlanRepository plans, OrganizationRepository organizations, MembershipRepository memberships,
            InvitationRepository invitations, CustomerRepository customers, BillingInvoiceRepository billingInvoices,
            CheckoutSessionRepository checkoutSessions, PaymentGateway gateway, UsageService usage, JdbcTemplate jdbc, AuditService audit,
            NotificationService notifications, Clock clock) {
        this.plans = plans;
        this.organizations = organizations;
        this.memberships = memberships;
        this.invitations = invitations;
        this.customers = customers;
        this.billingInvoices = billingInvoices;
        this.checkoutSessions = checkoutSessions;
        this.gateway = gateway;
        this.usage = usage;
        this.jdbc = jdbc;
        this.audit = audit;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PlanView> plans() {
        return plans.findAllByOrderBySortOrder().stream().map(BillingService::toView).toList();
    }

    @Transactional(readOnly = true)
    public SubscriptionSummary summary() {
        UUID orgId = TenantContext.require();
        Organization org = organizations.findById(orgId).orElseThrow();
        Plan plan = plans.findById(org.getPlanId()).orElseThrow();
        List<UsageMeter> meters = List.of(
                new UsageMeter("seats", seatsUsed(orgId), plan.getSeatLimit()),
                new UsageMeter("customers", customers.countByOrganizationId(orgId), plan.getCustomerLimit()),
                new UsageMeter("api_calls", apiCallsThisMonth(orgId), plan.getApiCallLimit()));
        List<BillingInvoiceView> recent = billingInvoices.findTop24ByOrganizationIdOrderByIssuedAtDesc(orgId).stream()
                .map(BillingService::toView).toList();
        return new SubscriptionSummary(toView(plan), org.getSubscriptionStatus().name(), org.getTrialEndsAt(), org.getCurrentPeriodEnd(),
                org.isCancelAtPeriodEnd(), gateway.mode(), meters, recent);
    }

    /** Daily API calls for the last {@code days} days (persisted counts plus today's not-yet-flushed calls). */
    @Transactional(readOnly = true)
    public List<UsagePoint> usageSeries(int days) {
        return usageSeries(TenantContext.require(), Math.max(7, Math.min(days, 90)));
    }

    public List<UsagePoint> usageSeries(UUID orgId, int days) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate from = today.minusDays(days - 1L);
        Map<LocalDate, Long> stored = new java.util.HashMap<>();
        jdbc.query("select day, quantity from usage_daily where organization_id = ? and metric = ? and day >= ?",
                rs -> { stored.put(rs.getObject("day", LocalDate.class), rs.getLong("quantity")); }, orgId, UsageService.API_CALLS, from);
        return from.datesUntil(today.plusDays(1)).map(d -> new UsagePoint(d.toString(),
                stored.getOrDefault(d, 0L) + (d.equals(today) ? usage.pending(orgId, today) : 0))).toList();
    }

    @Transactional
    public CheckoutResponse checkout(String planCode) {
        AuthenticatedUser actor = CurrentUser.get();
        Organization org = organizations.findForUpdate(actor.organizationId()).orElseThrow();
        Plan target = plans.findByCode(planCode.trim().toUpperCase(Locale.ROOT)).orElseThrow(() -> ApiException.notFound("Plan"));
        if (org.isDemo() && gateway instanceof StripeGateway) {
            throw ApiException.forbidden("Demo organizations can't start real Stripe checkouts.");
        }
        if (target.getId().equals(org.getPlanId()) && org.getSubscriptionStatus() == SubscriptionStatus.ACTIVE) {
            throw ApiException.conflict("You're already on the " + target.getName() + " plan.");
        }
        long seats = seatsUsed(org.getId());
        long customerCount = customers.countByOrganizationId(org.getId());
        if (seats > target.getSeatLimit() || customerCount > target.getCustomerLimit()) {
            throw ApiException.conflict("The " + target.getName() + " plan allows " + target.getSeatLimit() + " seats and "
                    + target.getCustomerLimit() + " customers; you use " + seats + " and " + customerCount + ". Reduce usage first.");
        }
        var pending = checkoutSessions.findFirstByOrganizationIdAndStatusOrderByCreatedAtDesc(org.getId(), CheckoutStatus.OPEN);
        if (pending.isPresent()) {
            if (pending.get().getCreatedAt().isAfter(clock.instant().minus(Duration.ofHours(24)))) {
                if (pending.get().getPlanId().equals(target.getId())) {
                    String id = pending.get().getId();
                    if (pending.get().getMode() == CheckoutMode.DEMO && gateway instanceof DemoGateway) {
                        return new CheckoutResponse(id, "/billing/checkout/" + id, gateway.mode());
                    }
                    if (pending.get().getMode() == CheckoutMode.STRIPE && gateway instanceof StripeGateway stripe) {
                        return new CheckoutResponse(id, stripe.resumeUrl(id), gateway.mode());
                    }
                }
                // The user changed their mind about the plan: close the old checkout so that it can no longer be paid.
                if (pending.get().getMode() == CheckoutMode.STRIPE) {
                    if (!(gateway instanceof StripeGateway stripe)) {
                        throw ApiException.conflict("A Stripe checkout is already pending. Complete it or wait for it to expire.");
                    }
                    stripe.expireCheckout(pending.get().getId());
                }
            }
            pending.get().setStatus(CheckoutStatus.EXPIRED);
            org.advanceBillingRevision();
        }
        PaymentGateway.Checkout checkout = gateway.startCheckout(org, target, actor.email());
        checkoutSessions.findById(checkout.sessionId()).ifPresent(cs -> cs.setCreatedBy(actor.userId()));
        audit.record("billing.checkout_started", "organization", org.getId(), "Started checkout for the " + target.getName() + " plan",
                Map.of("plan", target.getCode(), "mode", gateway.mode()));
        return new CheckoutResponse(checkout.sessionId(), checkout.url(), gateway.mode());
    }

    @Transactional(readOnly = true)
    public DemoCheckoutView demoCheckout(String sessionId) {
        CheckoutSession session = demoSession(sessionId);
        Plan plan = plans.findById(session.getPlanId()).orElseThrow();
        Organization org = organizations.findById(session.getOrganizationId()).orElseThrow();
        return new DemoCheckoutView(session.getId(), session.getStatus().name(), toView(plan), org.getName());
    }

    /** Not transactional: the payment events are processed in their own (root) transactions by the webhook handler. */
    public SubscriptionSummary completeDemoCheckout(String sessionId) {
        if (!(gateway instanceof DemoGateway demo)) {
            throw ApiException.notFound("Checkout session");
        }
        CheckoutSession session = demoSession(sessionId);
        if (session.getStatus() != CheckoutStatus.OPEN) {
            throw ApiException.conflict("This checkout session is already " + session.getStatus().name().toLowerCase(Locale.ROOT) + ".");
        }
        if (session.getCreatedAt() != null && session.getCreatedAt().isBefore(clock.instant().minus(Duration.ofHours(24)))) {
            throw ApiException.conflict("This checkout session has expired. Start a new one.");
        }
        Organization org = organizations.findById(session.getOrganizationId()).orElseThrow();
        Plan plan = plans.findById(session.getPlanId()).orElseThrow();
        demo.complete(session, org, plan);
        return summary();
    }

    public SubscriptionSummary setCancelAtPeriodEnd(boolean cancel) {
        Organization org = organizations.findById(TenantContext.require()).orElseThrow();
        if (org.isCancelAtPeriodEnd() == cancel) {
            throw ApiException.conflict(cancel ? "Cancellation is already scheduled." : "The subscription is not scheduled to cancel.");
        }
        gateway.setCancelAtPeriodEnd(org, cancel);
        return summary();
    }

    /** Hourly: trials that ended without a paid plan become past due (their admins are told once). */
    @Scheduled(cron = "${app.billing.trial-check-cron:0 7 * * * *}")
    public void expireTrials() {
        TenantContext.asRoot(() -> {
            List<UUID> expired = jdbc.queryForList("""
                    update organizations set subscription_status = 'PAST_DUE', updated_at = now(), version = version + 1
                     where subscription_status = 'TRIALING' and trial_ends_at < now() and stripe_subscription_id is null
                    returning id
                    """, UUID.class);
            for (UUID orgId : expired) {
                audit.record(orgId, null, "system", "billing.trial_ended", "organization", orgId, "Free trial ended without a paid plan", Map.of());
                notifications.notify(orgId, NotificationService.ADMINS, "billing.trial_ended", "Your trial has ended",
                        "Choose a plan to keep adding customers and teammates.", "/billing");
            }
            if (!expired.isEmpty()) log.info("Marked {} expired trial(s) as past due", expired.size());
        });
    }

    private CheckoutSession demoSession(String sessionId) {
        CheckoutSession session = Scoped.require(checkoutSessions.findById(sessionId == null ? "" : sessionId), "Checkout session");
        if (session.getMode() != CheckoutMode.DEMO) throw ApiException.notFound("Checkout session");
        return session;
    }

    private long seatsUsed(UUID orgId) {
        return memberships.countByOrganizationId(orgId) + invitations.countByOrganizationIdAndStatus(orgId, InvitationStatus.PENDING);
    }

    private long apiCallsThisMonth(UUID orgId) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Long stored = jdbc.queryForObject("select coalesce(sum(quantity), 0) from usage_daily where organization_id = ? and metric = ? and day >= ?",
                Long.class, orgId, UsageService.API_CALLS, today.withDayOfMonth(1));
        return (stored == null ? 0 : stored) + usage.pending(orgId, today);
    }

    static PlanView toView(Plan p) {
        return new PlanView(p.getId(), p.getCode(), p.getName(), p.getDescription(), p.getMonthlyPriceCents(), p.getSeatLimit(),
                p.getCustomerLimit(), p.getApiCallLimit(), p.getFeatures());
    }

    public static BillingInvoiceView toView(BillingInvoice b) {
        return new BillingInvoiceView(b.getId(), b.getNumber(), b.getDescription(), b.getAmountCents(), b.getCurrency(), b.getStatus().name(),
                b.getPeriodStart(), b.getPeriodEnd(), b.getIssuedAt(), b.getPaidAt(), b.getHostedInvoiceUrl());
    }
}
