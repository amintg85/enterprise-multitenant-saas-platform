package com.nimbus.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import com.nimbus.saas.billing.DemoGateway;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

class BillingIntegrationTest extends IntegrationTest {
    static final String WEBHOOK_SECRET = "whsec_test_integration_secret";

    @Autowired
    JdbcTemplate jdbc;

    private String checkoutCompleted(String eventId, UUID orgId, String plan) {
        return """
                {"id":"%s","object":"event","type":"checkout.session.completed","livemode":false,
                 "data":{"object":{"id":"cs_test_%s","object":"checkout.session","payment_status":"paid","client_reference_id":"%s",
                   "customer":"cus_test_%s","subscription":"sub_test_%s","metadata":{"organization_id":"%s","plan_code":"%s"}}}}
                """.formatted(eventId, eventId, orgId, eventId, eventId, orgId, plan);
    }

    private org.springframework.test.web.servlet.ResultActions deliver(String payload, String signature) throws Exception {
        var request = post("/api/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(payload);
        if (signature != null) request.header("Stripe-Signature", signature);
        return mvc.perform(request);
    }

    @Test
    void validlySignedEventIsAppliedExactlyOnce() throws Exception {
        Session owner = register(unique("Webhook Co"));
        String eventId = "evt_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("""
                insert into checkout_sessions (id, organization_id, plan_id, mode, status)
                select ?, ?, id, 'STRIPE', 'OPEN' from plans where code = 'GROWTH'
                """, "cs_test_" + eventId, owner.orgId());
        String payload = checkoutCompleted(eventId, owner.orgId(), "GROWTH");
        String signature = DemoGateway.sign(payload, WEBHOOK_SECRET, Instant.now().getEpochSecond());

        deliver(payload, signature).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("processed"));
        JsonNode billing = getJson(owner, "/api/billing");
        assertThat(billing.path("plan").path("code").asString()).isEqualTo("GROWTH");
        assertThat(billing.path("status").asString()).isEqualTo("ACTIVE");

        // Stripe retries deliver the same event again: acknowledged, not re-applied.
        deliver(payload, signature).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("duplicate"));
        Integer audits = jdbc.queryForObject("select count(*) from audit_events where organization_id = ? and action = 'billing.subscription_started'",
                Integer.class, owner.orgId());
        assertThat(audits).isEqualTo(1);
    }

    @Test
    void unsignedForgedTamperedAndReplayedEventsAreRejected() throws Exception {
        Session owner = register(unique("Forgery Co"));
        String payload = checkoutCompleted("evt_forged_" + UUID.randomUUID(), owner.orgId(), "ENTERPRISE");
        long now = Instant.now().getEpochSecond();

        deliver(payload, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_signature"));
        deliver(payload, DemoGateway.sign(payload, "whsec_attacker_guess", now)).andExpect(status().isBadRequest());
        deliver(payload.replace("ENTERPRISE", "GROWTH"), DemoGateway.sign(payload, WEBHOOK_SECRET, now)).andExpect(status().isBadRequest());
        // Correct signature but older than the 5-minute tolerance (a captured request replayed later).
        deliver(payload, DemoGateway.sign(payload, WEBHOOK_SECRET, now - 600)).andExpect(status().isBadRequest());
        // The demo secret is not accepted on the public endpoint.
        deliver(payload, DemoGateway.sign(payload, "whsec_test_demo_secret", now)).andExpect(status().isBadRequest());

        assertThat(getJson(owner, "/api/billing").path("plan").path("code").asString()).isEqualTo("STARTER");
    }

    @Test
    void liveModeEventsAreIgnoredWhileLiveKeysAreDisabled() throws Exception {
        Session owner = register(unique("Live Co"));
        String payload = checkoutCompleted("evt_live_" + UUID.randomUUID(), owner.orgId(), "GROWTH").replace("\"livemode\":false", "\"livemode\":true");
        deliver(payload, DemoGateway.sign(payload, WEBHOOK_SECRET, Instant.now().getEpochSecond()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("ignored"));
        assertThat(getJson(owner, "/api/billing").path("plan").path("code").asString()).isEqualTo("STARTER");
    }

    @Test
    void paymentFailureMarksPastDueAndNotifiesAdmins() throws Exception {
        Session owner = register(unique("Dunning Co"));
        String payload = """
                {"id":"evt_fail_%s","type":"invoice.payment_failed","livemode":false,"data":{"object":{"id":"in_fail_%s","object":"invoice",
                 "customer":"cus_x","amount_due":19900,"currency":"usd","created":%d,"period_end":%d,
                 "parent":{"subscription_details":{"metadata":{"organization_id":"%s"}}}}}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), Instant.now().getEpochSecond(), Instant.now().plusSeconds(2592000).getEpochSecond(), owner.orgId());
        deliver(payload, DemoGateway.sign(payload, WEBHOOK_SECRET, Instant.now().getEpochSecond())).andExpect(status().isOk());
        JsonNode billing = getJson(owner, "/api/billing");
        assertThat(billing.path("status").asString()).isEqualTo("PAST_DUE");
        assertThat(billing.path("invoices").get(0).path("status").asString()).isEqualTo("OPEN");
        assertThat(getJson(owner, "/api/notifications").toString()).contains("Payment failed");
    }

    @Test
    void demoCheckoutUpgradesThroughTheVerifiedWebhookPathAndCancelResumeWork() throws Exception {
        Session owner = register(unique("Demo Checkout"));
        JsonNode checkout = readJson(mvc.perform(owner.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "GROWTH")))).andExpect(status().isOk()).andReturn());
        assertThat(checkout.path("mode").asString()).isEqualTo("demo");
        String id = checkout.path("sessionId").asString();

        mvc.perform(owner.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "GROWTH")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(id));

        Session other = register(unique("Other Org"));
        mvc.perform(other.auth(get("/api/billing/demo-checkout/" + id))).andExpect(status().isNotFound());
        mvc.perform(other.auth(post("/api/billing/demo-checkout/" + id + "/complete"))).andExpect(status().isNotFound());

        mvc.perform(owner.auth(post("/api/billing/demo-checkout/" + id + "/complete"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.code").value("GROWTH")).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.invoices[0].status").value("PAID")).andExpect(jsonPath("$.invoices[0].amountCents").value(19900));
        mvc.perform(owner.auth(post("/api/billing/demo-checkout/" + id + "/complete"))).andExpect(status().isConflict());

        mvc.perform(owner.auth(post("/api/billing/cancel"))).andExpect(status().isOk()).andExpect(jsonPath("$.cancelAtPeriodEnd").value(true));
        mvc.perform(owner.auth(post("/api/billing/cancel"))).andExpect(status().isConflict());
        mvc.perform(owner.auth(post("/api/billing/resume"))).andExpect(status().isOk()).andExpect(jsonPath("$.cancelAtPeriodEnd").value(false));
        Integer events = jdbc.queryForObject("select count(*) from stripe_events where id in (?, ?)", Integer.class,
                "evt_" + id + "_checkout", "evt_" + id + "_invoice");
        assertThat(events).isEqualTo(2);
    }

    @Test
    void choosingAnotherPlanSupersedesAnAbandonedCheckout() throws Exception {
        Session owner = register(unique("Mind Changer"));
        String growth = readJson(mvc.perform(owner.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "GROWTH")))).andExpect(status().isOk()).andReturn()).path("sessionId").asString();
        String enterprise = readJson(mvc.perform(owner.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "ENTERPRISE")))).andExpect(status().isOk()).andReturn()).path("sessionId").asString();
        assertThat(enterprise).isNotEqualTo(growth);

        mvc.perform(owner.auth(post("/api/billing/demo-checkout/" + growth + "/complete"))).andExpect(status().isConflict());
        mvc.perform(owner.auth(post("/api/billing/demo-checkout/" + enterprise + "/complete"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.code").value("ENTERPRISE"));
    }

    @Test
    void checkoutValidatesThePlanCode() throws Exception {
        Session owner = register(unique("Downgrade"));
        mvc.perform(owner.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "NOPE")))).andExpect(status().isNotFound());
        // Starter → Starter while trialing is allowed (it starts the paid subscription).
        mvc.perform(owner.auth(post("/api/billing/checkout")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("planCode", "STARTER")))).andExpect(status().isOk());
    }
}
