package com.nimbus.saas.billing;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.CheckoutSession;
import com.nimbus.saas.domain.Enums.CheckoutMode;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.repo.CheckoutSessionRepository;
import com.nimbus.saas.service.ApiException;
import com.nimbus.saas.service.AuthService;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Local billing without Stripe. Checkout happens on an in-app page (no card data is collected); confirming it
 * emits the same events Stripe would send ({@code checkout.session.completed}, {@code invoice.paid}), signed
 * with the demo webhook secret and run through the verifying webhook handler, so the code path that changes
 * plans is the one used with real Stripe.
 */
public class DemoGateway implements PaymentGateway {
    private final CheckoutSessionRepository checkoutSessions;
    private final StripeWebhookService webhooks;
    private final ObjectMapper json;
    private final AppProperties props;
    private final Clock clock;

    public DemoGateway(CheckoutSessionRepository checkoutSessions, StripeWebhookService webhooks, ObjectMapper json, AppProperties props,
            Clock clock) {
        this.checkoutSessions = checkoutSessions;
        this.webhooks = webhooks;
        this.json = json;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public String mode() {
        return "demo";
    }

    @Override
    public Checkout startCheckout(Organization organization, Plan plan, String userEmail) {
        CheckoutSession session = new CheckoutSession();
        session.setId("cs_demo_" + AuthService.randomToken().substring(0, 24));
        session.setOrganizationId(organization.getId());
        session.setPlanId(plan.getId());
        session.setMode(CheckoutMode.DEMO);
        checkoutSessions.save(session);
        return new Checkout(session.getId(), props.frontendUrl().replaceAll("/+$", "") + "/billing/checkout/" + session.getId());
    }

    /** Completes a demo checkout: emits and processes the payment events. */
    public void complete(CheckoutSession session, Organization organization, Plan plan) {
        String customer = organization.getStripeCustomerId() != null ? organization.getStripeCustomerId() : "cus_demo_" + organization.getId();
        String subscription = organization.getStripeSubscriptionId() != null ? organization.getStripeSubscriptionId() : "sub_demo_" + organization.getId();
        long now = clock.instant().getEpochSecond();
        long periodEnd = clock.instant().plus(Duration.ofDays(30)).getEpochSecond();

        ObjectNode checkout = json.createObjectNode();
        checkout.put("id", session.getId()).put("object", "checkout.session").put("mode", "subscription").put("payment_status", "paid")
                .put("client_reference_id", organization.getId().toString()).put("customer", customer).put("subscription", subscription)
                .put("amount_total", plan.getMonthlyPriceCents()).put("currency", "usd");
        checkout.putObject("metadata").put("organization_id", organization.getId().toString()).put("plan_code", plan.getCode());
        send("checkout.session.completed", checkout, "evt_" + session.getId() + "_checkout");

        ObjectNode invoice = json.createObjectNode();
        invoice.put("id", "in_" + session.getId()).put("object", "invoice").put("customer", customer).put("status", "paid")
                .put("number", "NIM-" + YearMonth.now(clock.withZone(ZoneOffset.UTC)).toString().replace("-", "") + "-"
                        + id(4).toUpperCase(Locale.ROOT))
                .put("amount_paid", plan.getMonthlyPriceCents()).put("amount_due", plan.getMonthlyPriceCents()).put("currency", "usd")
                .put("created", now);
        invoice.putObject("status_transitions").put("paid_at", now);
        ObjectNode line = invoice.putObject("lines").putArray("data").addObject();
        line.put("description", "Nimbus " + plan.getName() + " (monthly)");
        line.putObject("period").put("start", now).put("end", periodEnd);
        invoice.putObject("parent").putObject("subscription_details").put("subscription", subscription).putObject("metadata")
                .put("organization_id", organization.getId().toString()).put("plan_code", plan.getCode());
        send("invoice.paid", invoice, "evt_" + session.getId() + "_invoice");
    }

    @Override
    public void setCancelAtPeriodEnd(Organization organization, boolean cancel) {
        if (organization.getStripeSubscriptionId() == null) {
            throw ApiException.conflict("There is no paid subscription to change. Choose a plan first.");
        }
        ObjectNode sub = json.createObjectNode();
        sub.put("id", organization.getStripeSubscriptionId()).put("object", "subscription").put("customer", organization.getStripeCustomerId())
                .put("status", "active").put("cancel_at_period_end", cancel);
        if (organization.getCurrentPeriodEnd() != null) {
            sub.put("current_period_end", organization.getCurrentPeriodEnd().getEpochSecond());
        }
        sub.putObject("metadata").put("organization_id", organization.getId().toString());
        send("customer.subscription.updated", sub);
    }

    private void send(String type, ObjectNode object) {
        send(type, object, "evt_demo_" + id(24));
    }

    private void send(String type, ObjectNode object, String eventId) {
        ObjectNode event = json.createObjectNode();
        event.put("id", eventId).put("object", "event").put("type", type).put("livemode", false)
                .put("created", clock.instant().getEpochSecond()).put("api_version", "demo");
        event.putObject("data").set("object", object);
        String payload = event.toString();
        webhooks.handleDemo(payload, sign(payload, props.stripe().demoWebhookSecret(), clock.instant().getEpochSecond()));
    }

    @Override
    public void cancelImmediately(Organization organization) {
        // Demo subscriptions have no external billing obligation.
    }

    /** Builds a {@code Stripe-Signature} header: {@code t=<unix>,v1=<hex HMAC-SHA256(secret, "t.payload")>}. */
    public static String sign(String payload, String secret, long timestamp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8));
            return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String id(int length) {
        return AuthService.randomToken().replaceAll("[^A-Za-z0-9]", "").substring(0, length);
    }
}
