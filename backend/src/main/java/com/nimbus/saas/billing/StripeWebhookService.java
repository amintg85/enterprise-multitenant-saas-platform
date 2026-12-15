package com.nimbus.saas.billing;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.BillingInvoice;
import com.nimbus.saas.domain.Enums.CheckoutStatus;
import com.nimbus.saas.domain.Enums.InvoiceStatus;
import com.nimbus.saas.domain.Enums.SubscriptionStatus;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.repo.BillingInvoiceRepository;
import com.nimbus.saas.repo.CheckoutSessionRepository;
import com.nimbus.saas.repo.OrganizationRepository;
import com.nimbus.saas.repo.PlanRepository;
import com.nimbus.saas.service.ApiException;
import com.nimbus.saas.service.AuditService;
import com.nimbus.saas.service.CacheVersions;
import com.nimbus.saas.service.NotificationService;
import com.nimbus.saas.tenancy.TenantContext;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.net.Webhook;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Applies Stripe billing events to organizations.
 *
 * <p>Order of operations: (1) verify the {@code Stripe-Signature} HMAC over the raw body with the signing secret
 * (5-minute tolerance, so captured events cannot be replayed later); (2) parse; (3) record the event id in
 * {@code stripe_events} — the primary key makes processing idempotent, because Stripe delivers at least once;
 * (4) apply the change. Steps 3–4 share one transaction, so a failed apply is retried on Stripe's next delivery.
 */
@Service
public class StripeWebhookService {
    public static final long TOLERANCE_SECONDS = 300;
    private static final Logger log = LoggerFactory.getLogger(StripeWebhookService.class);

    public enum Outcome { PROCESSED, DUPLICATE, IGNORED }

    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final OrganizationRepository organizations;
    private final PlanRepository plans;
    private final BillingInvoiceRepository billingInvoices;
    private final CheckoutSessionRepository checkoutSessions;
    private final AuditService audit;
    private final NotificationService notifications;
    private final CacheVersions cache;
    private final AppProperties props;
    private final Clock clock;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public StripeWebhookService(ObjectMapper json, JdbcTemplate jdbc, PlatformTransactionManager txManager,
            OrganizationRepository organizations, PlanRepository plans, BillingInvoiceRepository billingInvoices,
            CheckoutSessionRepository checkoutSessions, AuditService audit, NotificationService notifications, CacheVersions cache,
            AppProperties props, Clock clock) {
        this.json = json;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.organizations = organizations;
        this.plans = plans;
        this.billingInvoices = billingInvoices;
        this.checkoutSessions = checkoutSessions;
        this.audit = audit;
        this.notifications = notifications;
        this.cache = cache;
        this.props = props;
        this.clock = clock;
    }

    /** Entry point for {@code POST /api/webhooks/stripe}: events signed by Stripe with the endpoint's signing secret. */
    public Outcome handleStripe(String payload, String signatureHeader) {
        String secret = props.stripe().webhookSecret();
        if (secret == null || secret.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Webhooks not configured",
                    "STRIPE_WEBHOOK_SECRET is not set, so Stripe events cannot be verified.", "webhook_not_configured");
        }
        return verifyAndProcess(payload, signatureHeader, secret);
    }

    /** Entry point for demo billing: events signed in-process with the demo secret, through the same verification. */
    Outcome handleDemo(String payload, String signatureHeader) {
        return verifyAndProcess(payload, signatureHeader, props.stripe().demoWebhookSecret());
    }

    Outcome verifyAndProcess(String payload, String signatureHeader, String secret) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw invalidSignature();
        }
        try {
            Webhook.Signature.verifyHeader(payload, signatureHeader, secret, TOLERANCE_SECONDS);
        } catch (SignatureVerificationException | IllegalArgumentException | IndexOutOfBoundsException e) {
            log.warn("Rejected Stripe webhook signature");
            throw invalidSignature();
        }
        JsonNode event;
        try {
            event = json.readTree(payload);
        } catch (JacksonException e) {
            throw ApiException.badRequest("Webhook payload is not valid JSON.");
        }
        String id = text(event.path("id"), "");
        String type = text(event.path("type"), "");
        boolean livemode = event.path("livemode").asBoolean(false);
        if (id.isBlank() || type.isBlank() || !event.path("data").path("object").isObject()) {
            throw ApiException.badRequest("Webhook payload is missing id, type or data.object.");
        }
        if (livemode && !props.stripe().allowLiveKeys()) {
            log.warn("Ignoring live-mode Stripe event {} because live mode is disabled", id);
            return Outcome.IGNORED;
        }
        return TenantContext.asRoot(() -> tx.execute(status -> {
            int inserted = jdbc.update("insert into stripe_events (id, type, livemode) values (?, ?, ?) on conflict (id) do nothing", id, type,
                    livemode);
            if (inserted == 0) {
                log.info("Duplicate Stripe event {} ({}) ignored", id, type);
                return Outcome.DUPLICATE;
            }
            JsonNode object = event.path("data").path("object");
            if (type.startsWith("customer.subscription.") && event.path("created").asLong(0) > 0) {
                int advanced = jdbc.update("""
                        insert into stripe_object_versions (object_id, event_created) values (?, ?)
                        on conflict (object_id) do update set event_created = excluded.event_created
                        where stripe_object_versions.event_created <= excluded.event_created
                        """, text(object.path("id"), ""), event.path("created").asLong(0));
                if (advanced == 0) return Outcome.IGNORED;
            }
            boolean handled = apply(type, object);
            jdbc.update("update stripe_events set processed_at = now() where id = ?", id);
            return handled ? Outcome.PROCESSED : Outcome.IGNORED;
        }));
    }

    private boolean apply(String type, JsonNode object) {
        switch (type) {
            case "checkout.session.completed", "checkout.session.async_payment_succeeded" -> checkoutCompleted(object);
            case "invoice.paid" -> invoicePaid(object);
            case "invoice.payment_failed" -> invoiceFailed(object);
            case "customer.subscription.updated" -> subscriptionUpdated(object);
            case "customer.subscription.deleted" -> subscriptionDeleted(object);
            default -> {
                log.debug("Unhandled Stripe event type {}", type);
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- handlers

    private void checkoutCompleted(JsonNode session) {
        if (!"paid".equals(text(session.path("payment_status"), ""))
                && !"no_payment_required".equals(text(session.path("payment_status"), ""))) return;
        Organization org = findOrganization(session.path("metadata"), text(session.path("client_reference_id"), null),
                text(session.path("customer"), null)).orElse(null);
        if (org == null) {
            log.warn("checkout.session.completed for an unknown organization ({})", text(session.path("id"), ""));
            return;
        }
        lock(org);
        String subscriptionId = text(session.path("subscription"), null);
        if (subscriptionId == null || (org.getStripeSubscriptionId() != null
                && !org.getStripeSubscriptionId().equals(subscriptionId))) return;
        var checkout = checkoutSessions.findById(text(session.path("id"), ""));
        if (checkout.isEmpty() || !checkout.get().getOrganizationId().equals(org.getId())
                || checkout.get().getStatus() != CheckoutStatus.OPEN) return;
        Plan plan = plans.findByCode(text(session.path("metadata").path("plan_code"), "")).orElse(null);
        if (plan == null) {
            log.warn("checkout.session.completed without a known plan_code for org {}", org.getId());
            return;
        }
        if (!checkout.get().getPlanId().equals(plan.getId())) return;
        long seats = jdbc.queryForObject("select count(*) from memberships where organization_id = ?", Long.class, org.getId())
                + jdbc.queryForObject("select count(*) from invitations where organization_id = ? and status = 'PENDING'", Long.class, org.getId());
        long customers = jdbc.queryForObject("select count(*) from customers where organization_id = ?", Long.class, org.getId());
        if (seats > plan.getSeatLimit() || customers > plan.getCustomerLimit()) {
            throw ApiException.conflict("Reduce usage before applying this plan. The payment event will be retried.");
        }
        Plan previous = plans.findById(org.getPlanId()).orElseThrow();
        org.setPlanId(plan.getId());
        org.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        org.setTrialEndsAt(null);
        org.setCancelAtPeriodEnd(false);
        org.setStripeCustomerId(textOrNull(session, "customer", org.getStripeCustomerId()));
        org.setStripeSubscriptionId(textOrNull(session, "subscription", org.getStripeSubscriptionId()));
        if (org.getCurrentPeriodEnd() == null || org.getCurrentPeriodEnd().isBefore(clock.instant())) {
            org.setCurrentPeriodEnd(clock.instant().plus(30, ChronoUnit.DAYS));
        }
        checkoutSessions.findById(text(session.path("id"), "")).ifPresent(cs -> {
            cs.setStatus(CheckoutStatus.COMPLETED);
            cs.setCompletedAt(clock.instant());
        });
        audit.record(org.getId(), null, "stripe", "billing.subscription_started", "organization", org.getId(),
                "Subscribed to " + plan.getName() + (previous.getId().equals(plan.getId()) ? "" : " (was " + previous.getName() + ")"),
                Map.of("plan", plan.getCode(), "previousPlan", previous.getCode()));
        notifications.notify(org.getId(), NotificationService.ADMINS, "billing.plan_changed", "You're on " + plan.getName(),
                "Payment confirmed. Your organization is now on the " + plan.getName() + " plan.", "/billing");
        cache.bumpTenant(org.getId());
    }

    private void invoicePaid(JsonNode invoice) {
        Organization org = organizationForInvoice(invoice).orElse(null);
        if (org == null) return;
        lock(org);
        BillingInvoice bi = upsertInvoice(org, invoice, InvoiceStatus.PAID);
        bi.setPaidAt(epoch(invoice.path("status_transitions").path("paid_at"), clock.instant()));
        if (isCurrentInvoice(org, bi) && (org.getSubscriptionStatus() == SubscriptionStatus.PAST_DUE
                || org.getSubscriptionStatus() == SubscriptionStatus.TRIALING)) {
            org.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        }
        if (bi.getPeriodEnd() != null && (org.getCurrentPeriodEnd() == null || bi.getPeriodEnd().isAfter(org.getCurrentPeriodEnd()))) {
            org.setCurrentPeriodEnd(bi.getPeriodEnd());
        }
        audit.record(org.getId(), null, "stripe", "billing.invoice_paid", "billing_invoice", bi.getId(),
                "Payment of " + money(bi.getAmountCents()) + " received for " + bi.getNumber(), Map.of("amountCents", bi.getAmountCents()));
        cache.bumpTenant(org.getId());
    }

    private void invoiceFailed(JsonNode invoice) {
        Organization org = organizationForInvoice(invoice).orElse(null);
        if (org == null) return;
        lock(org);
        if (billingInvoices.findByStripeInvoiceId(text(invoice.path("id"), ""))
                .filter(b -> b.getStatus() == InvoiceStatus.PAID).isPresent()) return;
        BillingInvoice bi = upsertInvoice(org, invoice, InvoiceStatus.OPEN);
        if (isCurrentInvoice(org, bi)) org.setSubscriptionStatus(SubscriptionStatus.PAST_DUE);
        audit.record(org.getId(), null, "stripe", "billing.payment_failed", "billing_invoice", bi.getId(),
                "Payment of " + money(bi.getAmountCents()) + " failed for " + bi.getNumber(), Map.of("amountCents", bi.getAmountCents()));
        notifications.notify(org.getId(), NotificationService.ADMINS, "billing.payment_failed", "Payment failed",
                "We couldn't collect " + money(bi.getAmountCents()) + ". Update your payment method to avoid interruption.", "/billing");
        cache.bumpTenant(org.getId());
    }

    private void subscriptionUpdated(JsonNode eventSubscription) {
        Organization org = findOrganization(eventSubscription.path("metadata"), null, text(eventSubscription.path("customer"), null))
                .or(() -> organizations.findByStripeSubscriptionId(text(eventSubscription.path("id"), ""))).orElse(null);
        if (org == null) return;
        lock(org);
        if (!text(eventSubscription.path("id"), "").equals(org.getStripeSubscriptionId())) return;
        JsonNode sub = currentSubscription(eventSubscription);
        SubscriptionStatus status = mapStatus(text(sub.path("status"), ""));
        boolean cancelAtEnd = sub.path("cancel_at_period_end").asBoolean(false);
        JsonNode item = sub.path("items").path("data").path(0);
        Instant periodEnd = epoch(sub.has("current_period_end") ? sub.path("current_period_end") : item.path("current_period_end"), null);
        String priceId = text(item.path("price").path("id"), null);
        Optional<Plan> plan = priceId == null ? Optional.empty() : planForPrice(priceId);
        if (priceId == null && text(sub.path("id"), "").startsWith("sub_demo_")) {
            plan = Optional.ofNullable(text(sub.path("metadata").path("plan_code"), null)).flatMap(plans::findByCode);
        }
        if (status != null) org.setSubscriptionStatus(status);
        boolean cancelChanged = org.isCancelAtPeriodEnd() != cancelAtEnd;
        org.setCancelAtPeriodEnd(cancelAtEnd);
        if (periodEnd != null) org.setCurrentPeriodEnd(periodEnd);
        if (sub.hasNonNull("id")) org.setStripeSubscriptionId(text(sub.path("id"), ""));
        plan.filter(p -> !p.getId().equals(org.getPlanId())).ifPresent(p -> {
            org.setPlanId(p.getId());
            org.advanceBillingRevision();
        });
        audit.record(org.getId(), null, "stripe", "billing.subscription_updated", "organization", org.getId(),
                cancelChanged ? (cancelAtEnd ? "Subscription set to cancel at the end of the billing period" : "Scheduled cancellation was undone")
                        : "Subscription updated (" + text(sub.path("status"), "?") + ")",
                Map.of("status", text(sub.path("status"), ""), "cancelAtPeriodEnd", cancelAtEnd));
        if (cancelChanged) {
            notifications.notify(org.getId(), NotificationService.ADMINS, "billing.cancellation",
                    cancelAtEnd ? "Subscription will end" : "Subscription renewed",
                    cancelAtEnd ? "Your plan stays active until the end of the current billing period, then ends."
                            : "Your subscription will renew as normal.", "/billing");
        }
        cache.bumpTenant(org.getId());
    }

    private void subscriptionDeleted(JsonNode sub) {
        Organization org = organizations.findByStripeSubscriptionId(text(sub.path("id"), ""))
                .or(() -> findOrganization(sub.path("metadata"), null, text(sub.path("customer"), null))).orElse(null);
        if (org == null) return;
        lock(org);
        if (!text(sub.path("id"), "").equals(org.getStripeSubscriptionId())) return;
        Plan starter = plans.findByCode("STARTER").orElseThrow();
        org.setSubscriptionStatus(SubscriptionStatus.CANCELED);
        org.setCancelAtPeriodEnd(false);
        org.setPlanId(starter.getId());
        org.setStripeSubscriptionId(null);
        org.advanceBillingRevision();
        audit.record(org.getId(), null, "stripe", "billing.subscription_canceled", "organization", org.getId(),
                "Subscription ended; the organization moved to Starter limits", Map.of());
        notifications.notify(org.getId(), NotificationService.ADMINS, "billing.canceled", "Subscription ended",
                "Your paid subscription has ended. Choose a plan to restore higher limits.", "/billing");
        cache.bumpTenant(org.getId());
    }

    // ---------------------------------------------------------------- helpers

    private BillingInvoice upsertInvoice(Organization org, JsonNode invoice, InvoiceStatus status) {
        String stripeId = text(invoice.path("id"), "");
        BillingInvoice bi = billingInvoices.findByStripeInvoiceId(stripeId).orElseGet(() -> {
            BillingInvoice created = new BillingInvoice();
            created.setOrganizationId(org.getId());
            created.setStripeInvoiceId(stripeId);
            return created;
        });
        if (!org.getId().equals(bi.getOrganizationId())) {
            throw ApiException.conflict("Invoice belongs to a different organization.");
        }
        JsonNode line = invoice.path("lines").path("data").path(0);
        bi.setNumber(text(invoice.path("number"), stripeId.length() > 14 ? stripeId.substring(stripeId.length() - 14) : stripeId));
        bi.setDescription(text(line.path("description"), "Nimbus subscription"));
        long amount = invoice.has("amount_paid") && status == InvoiceStatus.PAID ? invoice.path("amount_paid").asLong(0)
                : invoice.path("amount_due").asLong(invoice.path("total").asLong(0));
        bi.setAmountCents((int) Math.max(0, amount));
        bi.setCurrency(text(invoice.path("currency"), "usd").toUpperCase(Locale.ROOT));
        bi.setStatus(status);
        bi.setPeriodStart(epoch(line.path("period").path("start"), epoch(invoice.path("period_start"), null)));
        bi.setPeriodEnd(epoch(line.path("period").path("end"), epoch(invoice.path("period_end"), null)));
        bi.setIssuedAt(epoch(invoice.path("created"), clock.instant()));
        bi.setHostedInvoiceUrl(safeUrl(text(invoice.path("hosted_invoice_url"), null)));
        return billingInvoices.save(bi);
    }

    private Optional<Organization> organizationForInvoice(JsonNode invoice) {
        JsonNode meta = invoice.path("parent").path("subscription_details").path("metadata");
        if (meta.isMissingNode() || meta.isEmpty()) meta = invoice.path("subscription_details").path("metadata");
        Optional<Organization> org = findOrganization(meta, null, text(invoice.path("customer"), null));
        String subscription = text(invoice.path("parent").path("subscription_details").path("subscription"), null);
        if (subscription == null) subscription = text(invoice.path("subscription"), null);
        if (subscription != null && org.isPresent() && !subscription.equals(org.get().getStripeSubscriptionId())) return Optional.empty();
        if (org.isEmpty()) log.warn("Invoice event {} for an unknown customer", text(invoice.path("id"), ""));
        return org;
    }

    private Optional<Organization> findOrganization(JsonNode metadata, String clientReferenceId, String customerId) {
        for (String candidate : new String[] {metadata == null ? null : text(metadata.path("organization_id"), null), clientReferenceId}) {
            if (candidate != null) {
                try {
                    Optional<Organization> org = organizations.findById(UUID.fromString(candidate));
                    if (org.isPresent()) return org;
                } catch (IllegalArgumentException ignored) {
                    // not a UUID; fall through to the customer id
                }
            }
        }
        return customerId == null || customerId.isBlank() ? Optional.empty() : organizations.findByStripeCustomerId(customerId);
    }

    static SubscriptionStatus mapStatus(String stripeStatus) {
        return switch (stripeStatus) {
            case "active" -> SubscriptionStatus.ACTIVE;
            case "trialing" -> SubscriptionStatus.TRIALING;
            case "past_due", "unpaid", "incomplete" -> SubscriptionStatus.PAST_DUE;
            case "canceled", "incomplete_expired" -> SubscriptionStatus.CANCELED;
            default -> null;
        };
    }

    private void lock(Organization org) {
        organizations.findForUpdate(org.getId()).orElseThrow();
        entityManager.refresh(org);
    }

    private boolean isCurrentInvoice(Organization org, BillingInvoice invoice) {
        return invoice.getPeriodEnd() != null && (org.getCurrentPeriodEnd() == null
                || !invoice.getPeriodEnd().isBefore(org.getCurrentPeriodEnd()));
    }

    private Optional<Plan> planForPrice(String price) {
        return plans.findAllByOrderBySortOrder().stream().filter(p -> price.equals(props.stripe().priceFor(p.getCode()))
                || price.equals(p.getStripePriceId())).findFirst();
    }

    private JsonNode currentSubscription(JsonNode eventObject) {
        if (!props.stripe().enabled()) return eventObject;
        try {
            return json.readTree(new com.stripe.StripeClient(props.stripe().secretKey()).v1().subscriptions()
                    .retrieve(text(eventObject.path("id"), "")).toJson());
        } catch (com.stripe.exception.StripeException | JacksonException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Payment provider error", "Subscription reconciliation failed; retry the event.", "stripe_error");
        }
    }

    private static Instant epoch(JsonNode node, Instant fallback) {
        return node != null && node.isNumber() && node.asLong(0) > 0 ? Instant.ofEpochSecond(node.asLong(0)) : fallback;
    }

    /** Scalar text, or {@code fallback} when the field is absent, an explicit JSON null (which Stripe sends), or an object. */
    static String text(JsonNode node, String fallback) {
        return node == null || node.isMissingNode() || node.isNull() ? fallback : node.asString(fallback);
    }

    private static String textOrNull(JsonNode node, String field, String fallback) {
        String v = text(node.path(field), null);
        return v == null || v.isBlank() || "null".equals(v) ? fallback : v;
    }

    /** Only https links (Stripe-hosted invoices) are passed on to the browser. */
    private static String safeUrl(String url) {
        return url != null && url.startsWith("https://") ? url : null;
    }

    private static String money(long cents) {
        return String.format(Locale.US, "$%,.2f", cents / 100.0);
    }

    private static ApiException invalidSignature() {
        return new ApiException(HttpStatus.BAD_REQUEST, "Invalid signature", "The Stripe-Signature header could not be verified.",
                "invalid_signature");
    }
}
