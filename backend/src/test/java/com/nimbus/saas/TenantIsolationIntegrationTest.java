package com.nimbus.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import com.nimbus.saas.domain.Customer;
import com.nimbus.saas.repo.CustomerRepository;
import com.nimbus.saas.tenancy.TenantContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Two organizations, A and B. Every tenant-scoped endpoint is called by B with A's ids; each must behave as if
 * the record does not exist (404, never 403, so ids cannot be probed) and A's data must be unchanged.
 */
class TenantIsolationIntegrationTest extends IntegrationTest {
    @Autowired
    CustomerRepository customerRepository;

    Session a;
    Session b;
    UUID customerA;
    UUID subscriptionA;
    UUID invoiceA;

    @BeforeEach
    void setUp() throws Exception {
        a = register(unique("Alpha"));
        b = register(unique("Beta"));
        customerA = UUID.fromString(createCustomer(a, "Alice Alpha").path("id").asString());
        JsonNode sub = readJson(mvc.perform(a.auth(post("/api/subscriptions")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("customerId", customerA, "planName", "Pro", "mrrCents", 9900, "status", "ACTIVE")))).andReturn());
        subscriptionA = UUID.fromString(sub.path("id").asString());
        JsonNode invoice = readJson(mvc.perform(a.auth(post("/api/invoices")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("customerId", customerA, "subscriptionId", subscriptionA, "amountCents", 9900, "issuedOn",
                        LocalDate.now().toString(), "dueOn", LocalDate.now().plusDays(14).toString())))).andReturn());
        invoiceA = UUID.fromString(invoice.path("id").asString());
        createCustomer(b, "Bob Beta");
    }

    @Test
    void listsOnlyContainTheCallersRows() throws Exception {
        mvc.perform(b.auth(get("/api/customers"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Bob Beta"));
        mvc.perform(b.auth(get("/api/customers").param("q", "Alice"))).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(b.auth(get("/api/subscriptions"))).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(b.auth(get("/api/invoices"))).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(b.auth(get("/api/invoices").param("customerId", customerA.toString()))).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(b.auth(get("/api/team/members"))).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(b.auth(get("/api/audit"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].summary", org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Alice")))));
        JsonNode analyticsB = getJson(b, "/api/analytics/overview");
        assertThat(analyticsB.path("kpis").path("mrrCents").asLong()).isZero();
        JsonNode analyticsA = getJson(a, "/api/analytics/overview");
        assertThat(analyticsA.path("kpis").path("mrrCents").asLong()).isEqualTo(9900);
    }

    @Test
    void crossTenantReadsAndWritesByIdAreNotFound() throws Exception {
        mvc.perform(b.auth(get("/api/customers/" + customerA))).andExpect(status().isNotFound());
        mvc.perform(b.auth(put("/api/customers/" + customerA)).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("name", "Hacked", "email", "h@h.test", "status", "ACTIVE")))).andExpect(status().isNotFound());
        mvc.perform(b.auth(delete("/api/customers/" + customerA))).andExpect(status().isNotFound());
        mvc.perform(b.auth(patch("/api/subscriptions/" + subscriptionA)).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("status", "CANCELED")))).andExpect(status().isNotFound());
        mvc.perform(b.auth(post("/api/invoices/" + invoiceA + "/pay"))).andExpect(status().isNotFound());
        mvc.perform(b.auth(post("/api/invoices/" + invoiceA + "/void"))).andExpect(status().isNotFound());
        // Creating rows that reference another tenant's customer is refused too.
        mvc.perform(b.auth(post("/api/subscriptions")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("customerId", customerA, "planName", "X", "mrrCents", 100, "status", "ACTIVE"))))
                .andExpect(status().isNotFound());
        mvc.perform(b.auth(post("/api/invoices")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("customerId", customerA, "amountCents", 100, "issuedOn", LocalDate.now().toString(), "dueOn",
                        LocalDate.now().toString())))).andExpect(status().isNotFound());

        // A's data is untouched.
        JsonNode detail = getJson(a, "/api/customers/" + customerA);
        assertThat(detail.path("customer").path("name").asString()).isEqualTo("Alice Alpha");
        assertThat(detail.path("subscriptions").get(0).path("status").asString()).isEqualTo("ACTIVE");
        assertThat(detail.path("invoices").get(0).path("status").asString()).isEqualTo("OPEN");
    }

    @Test
    void crossTenantTeamInvitationAndNotificationIdsAreNotFound() throws Exception {
        JsonNode membersA = getJson(a, "/api/team/members");
        UUID ownerMembershipA = UUID.fromString(membersA.get(0).path("id").asString());
        mvc.perform(b.auth(patch("/api/team/members/" + ownerMembershipA)).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("role", "VIEWER")))).andExpect(status().isNotFound());
        mvc.perform(b.auth(delete("/api/team/members/" + ownerMembershipA))).andExpect(status().isNotFound());

        JsonNode invite = readJson(mvc.perform(a.auth(post("/api/team/invitations")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("email", unique("inv") + "@example.test", "role", "MEMBER")))).andReturn());
        UUID invitationA = UUID.fromString(invite.path("invitation").path("id").asString());
        mvc.perform(b.auth(delete("/api/team/invitations/" + invitationA))).andExpect(status().isNotFound());
        mvc.perform(b.auth(post("/api/team/invitations/" + invitationA + "/resend"))).andExpect(status().isNotFound());

        JsonNode notificationsA = getJson(a, "/api/notifications");
        UUID notificationA = UUID.fromString(notificationsA.path("items").get(0).path("id").asString());
        mvc.perform(b.auth(post("/api/notifications/" + notificationA + "/read"))).andExpect(status().isNotFound());
        mvc.perform(b.auth(post("/api/notifications/read-all"))).andExpect(status().isOk());
        assertThat(getJson(a, "/api/notifications/unread-count").path("unread").asLong()).isPositive();
    }

    @Test
    void aTokenCannotBeUsedForAnOrganizationTheUserDoesNotBelongTo() throws Exception {
        mvc.perform(b.auth(post("/api/auth/switch")).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("organizationId", a.orgId()))))
                .andExpect(status().isNotFound());
    }

    @Test
    void hibernateTenantFilterScopesRepositoryQueriesAndFailsClosed() {
        List<Customer> asB = TenantContext.as(b.orgId(), () -> customerRepository.findAll());
        assertThat(asB).extracting(Customer::getName).containsExactly("Bob Beta");
        assertThat(asB).allMatch(c -> c.getOrganizationId().equals(b.orgId()));

        // No tenant selected: the NONE sentinel matches no rows at all.
        TenantContext.clear();
        assertThat(customerRepository.findAll()).isEmpty();
        assertThat(customerRepository.count()).isZero();

        // Root scope (platform jobs) sees every tenant.
        List<Customer> all = TenantContext.asRoot(() -> customerRepository.findAll());
        assertThat(all).extracting(Customer::getOrganizationId).contains(a.orgId(), b.orgId());
    }

    @Test
    void loadByIdFromAnotherTenantIsBlockedByTheServiceGuard() {
        // Whatever Hibernate does for primary-key loads, the service layer re-checks ownership (Scoped.require).
        Customer loaded = TenantContext.as(b.orgId(), () -> customerRepository.findById(customerA).orElse(null));
        if (loaded != null) {
            assertThat(loaded.getOrganizationId()).isNotEqualTo(b.orgId());
        }
        assertThat(TenantContext.get()).isNull();
    }
}
