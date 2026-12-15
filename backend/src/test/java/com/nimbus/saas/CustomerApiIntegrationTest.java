package com.nimbus.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class CustomerApiIntegrationTest extends IntegrationTest {

    @Test
    void searchFilterSortAndPaginate() throws Exception {
        Session s = register(unique("Paging"));
        for (int i = 0; i < 25; i++) {
            createCustomer(s, String.format("Customer %02d", i));
        }
        createCustomer(s, "Zed 100% Special_Name");

        mvc.perform(s.auth(get("/api/customers").param("size", "10").param("page", "1").param("sort", "name,asc")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(26)).andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.items[0].name").value("Customer 10"));
        // LIKE wildcards in the query are matched literally.
        mvc.perform(s.auth(get("/api/customers").param("q", "100%"))).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(s.auth(get("/api/customers").param("q", "_"))).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(s.auth(get("/api/customers").param("status", "CHURNED"))).andExpect(jsonPath("$.totalElements").value(0));
        // Page size is capped; unknown sort fields and statuses are rejected, not passed to SQL.
        mvc.perform(s.auth(get("/api/customers").param("size", "5000"))).andExpect(jsonPath("$.size").value(100));
        mvc.perform(s.auth(get("/api/customers").param("sort", "passwordHash"))).andExpect(status().isBadRequest());
        mvc.perform(s.auth(get("/api/customers").param("sort", "name;drop table customers"))).andExpect(status().isBadRequest());
        mvc.perform(s.auth(get("/api/customers").param("status", "BOGUS"))).andExpect(status().isBadRequest());
        mvc.perform(s.auth(get("/api/customers").param("page", "-1"))).andExpect(status().isBadRequest());
    }

    @Test
    void subscriptionLifecycleDrivesCustomerStatusMrrAndInvoiceNumbers() throws Exception {
        Session s = register(unique("Lifecycle"));
        String customer = createCustomer(s, "Lifecycle Customer").path("id").asString();
        JsonNode sub = readJson(mvc.perform(s.auth(post("/api/subscriptions")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("customerId", customer, "planName", "Pro", "mrrCents", 12500, "status", "ACTIVE")))).andReturn());
        assertThat(getJson(s, "/api/customers/" + customer).path("customer").path("mrrCents").asLong()).isEqualTo(12500);

        String day = LocalDate.now().toString();
        JsonNode first = readJson(mvc.perform(s.auth(post("/api/invoices")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("customerId", customer, "amountCents", 12500, "issuedOn", day, "dueOn", day)))).andReturn());
        JsonNode second = readJson(mvc.perform(s.auth(post("/api/invoices")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("customerId", customer, "amountCents", 500, "issuedOn", day, "dueOn", day)))).andReturn());
        assertThat(first.path("number").asString()).isEqualTo("INV-1001");
        assertThat(second.path("number").asString()).isEqualTo("INV-1002");
        mvc.perform(s.auth(post("/api/invoices/" + first.path("id").asString() + "/pay"))).andExpect(jsonPath("$.status").value("PAID"));
        mvc.perform(s.auth(post("/api/invoices/" + first.path("id").asString() + "/pay"))).andExpect(status().isConflict());
        mvc.perform(s.auth(post("/api/invoices/" + second.path("id").asString() + "/void"))).andExpect(jsonPath("$.status").value("VOID"));
        mvc.perform(s.auth(post("/api/invoices")).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("customerId", customer,
                "amountCents", 100, "issuedOn", day, "dueOn", LocalDate.now().minusDays(1).toString())))).andExpect(status().isBadRequest());

        mvc.perform(s.auth(patch("/api/subscriptions/" + sub.path("id").asString())).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("status", "CANCELED")))).andExpect(status().isOk());
        JsonNode detail = getJson(s, "/api/customers/" + customer);
        assertThat(detail.path("customer").path("status").asString()).isEqualTo("CHURNED");
        assertThat(detail.path("customer").path("mrrCents").asLong()).isZero();
        assertThat(detail.path("lifetimeValueCents").asLong()).isEqualTo(12500);

        JsonNode analytics = getJson(s, "/api/analytics/overview");
        assertThat(analytics.path("kpis").path("mrrCents").asLong()).isZero();
        assertThat(analytics.path("kpis").path("collected30dCents").asLong()).isEqualTo(12500);
        assertThat(analytics.path("months")).hasSize(12);
    }

    @Test
    void validationErrorsAreProblemDetailsWithFieldErrors() throws Exception {
        Session s = register(unique("Validation"));
        mvc.perform(s.auth(post("/api/customers")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("name", "", "email", "nope", "country", "usa", "status", "ACTIVE"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("validation"))
                .andExpect(jsonPath("$.errors.name").exists()).andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.country").exists()).andExpect(jsonPath("$.requestId").exists());
        mvc.perform(s.auth(post("/api/customers")).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("The request body is missing, malformed or lacks a required value."));
        mvc.perform(s.auth(get("/api/customers/not-a-uuid"))).andExpect(status().isBadRequest());
        createCustomer(s, "Twin");
        String email = getJson(s, "/api/customers").path("items").get(0).path("email").asString();
        mvc.perform(s.auth(post("/api/customers")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("name", "Twin 2", "email", email, "status", "ACTIVE")))).andExpect(status().isConflict());
    }
}
