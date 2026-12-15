package com.nimbus.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.config.StartupGuards;
import com.nimbus.saas.demo.DemoDataSeeder;
import java.time.Clock;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

/** Seeds the demo dataset into the shared test database, checks its integrity, and drives the platform console with it. */
class AdminAndSeedIntegrationTest extends IntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    @Autowired PasswordEncoder passwords;
    @Autowired AppProperties props;
    @Autowired Clock clock;

    @BeforeEach
    void seed() {
        AppProperties seeding = new AppProperties(props.environment(), props.frontendUrl(), props.corsOrigins(), props.jwt(), props.cookie(),
                props.stripe(), new AppProperties.Demo(true), props.rateLimit(), props.mail());
        DemoDataSeeder seeder = new DemoDataSeeder(jdbc, tx, passwords, seeding, clock);
        seeder.run(null);
        seeder.run(null); // idempotent: the second run is a no-op
        assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, DemoDataSeeder.SUPER_ADMIN_EMAIL))
                .isEqualTo(1);
    }

    @Test
    void seededDataIsConsistent() {
        assertThat(jdbc.queryForObject("select count(*) from organizations where demo", Integer.class)).isEqualTo(11);
        // Every invoice number is unique per tenant and every customer belongs to the same tenant as its subscriptions.
        assertThat(jdbc.queryForObject("""
                select count(*) from customer_subscriptions s join customers c on c.id = s.customer_id
                 where s.organization_id <> c.organization_id""", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from invoices i join customers c on c.id = i.customer_id where i.organization_id <> c.organization_id""",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from customers c join organizations o on o.id = c.organization_id where o.slug = 'lumen-health'",
                Integer.class)).isGreaterThanOrEqualTo(140); // other tests in this class may add customers
    }

    @Test
    void productionRefusesADatabaseWithDemoAccounts() {
        AppProperties production = new AppProperties("production", props.frontendUrl(), props.corsOrigins(),
                new AppProperties.Jwt("prod-secret-" + "x".repeat(40), props.jwt().issuer(), props.jwt().accessTtl(), props.jwt().refreshTtl()),
                new AppProperties.Cookie(true, props.cookie().name()),
                new AppProperties.Stripe("sk_test_1", "whsec_1", false, props.stripe().demoWebhookSecret(), props.stripe().prices()),
                new AppProperties.Demo(false), props.rateLimit(), props.mail());
        assertThatThrownBy(() -> new StartupGuards(production, jdbc).afterSingletonsInstantiated()).hasMessageContaining("demo accounts");
        new StartupGuards(props, jdbc).afterSingletonsInstantiated(); // outside production the same database is fine
    }

    @Test
    void demoAccountsWorkAndSeeTheirOwnData() throws Exception {
        Session owner = login("owner@lumen.example", DemoDataSeeder.DEMO_PASSWORD);
        assertThat(owner.body().path("memberships")).hasSize(2);
        JsonNode analytics = getJson(owner, "/api/analytics/overview?months=18");
        assertThat(analytics.path("months")).hasSize(18);
        assertThat(analytics.path("kpis").path("mrrCents").asLong()).isPositive();
        assertThat(analytics.path("topCustomers")).hasSize(5);
        Session viewer = login("viewer@lumen.example", DemoDataSeeder.DEMO_PASSWORD);
        assertThat(viewer.body().path("role").asString()).isEqualTo("VIEWER");
        // Cached analytics: a second call returns the same snapshot until data changes.
        JsonNode again = getJson(owner, "/api/analytics/overview?months=18");
        assertThat(again.path("generatedAt").asString()).isEqualTo(analytics.path("generatedAt").asString());
        createCustomer(owner, "Cache Buster");
        assertThat(getJson(owner, "/api/analytics/overview?months=18").path("generatedAt").asString())
                .isNotEqualTo(analytics.path("generatedAt").asString());
    }

    @Test
    void superAdminConsole() throws Exception {
        Session admin = login(DemoDataSeeder.SUPER_ADMIN_EMAIL, DemoDataSeeder.DEMO_PASSWORD);
        assertThat(admin.orgId()).isNull();
        assertThat(admin.body().path("user").path("superAdmin").asBoolean()).isTrue();

        JsonNode overview = getJson(admin, "/api/admin/overview");
        assertThat(overview.path("kpis").path("tenants").asLong()).isGreaterThanOrEqualTo(11);
        assertThat(overview.path("kpis").path("platformMrrCents").asLong()).isPositive();
        assertThat(overview.path("months")).hasSize(12);
        assertThat(overview.path("plans")).hasSize(3);

        mvc.perform(admin.auth(get("/api/admin/tenants").param("q", "lumen"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].customers").value(org.hamcrest.Matchers.greaterThanOrEqualTo(140)));
        mvc.perform(admin.auth(get("/api/admin/tenants").param("status", "SUSPENDED"))).andExpect(jsonPath("$.items[0].slug").value("pixel-forge"));
        mvc.perform(admin.auth(get("/api/admin/tenants").param("sort", "customers,desc").param("size", "2")))
                .andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(admin.auth(get("/api/admin/tenants").param("sort", "password"))).andExpect(status().isBadRequest());
        mvc.perform(admin.auth(get("/api/admin/tenants").param("status", "NOPE"))).andExpect(status().isBadRequest());

        String quill = jdbc.queryForObject("select id::text from organizations where slug = 'quill-publishing'", String.class);
        JsonNode detail = getJson(admin, "/api/admin/tenants/" + quill);
        assertThat(detail.path("members")).hasSize(1);
        assertThat(detail.path("invoices").size()).isPositive();
        assertThat(detail.path("usage")).hasSize(30);

        Session quillOwner = login("owner@quill.example", DemoDataSeeder.DEMO_PASSWORD);
        mvc.perform(admin.auth(post("/api/admin/tenants/" + quill + "/suspend")).contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("reason", "Test suspension")))).andExpect(status().isNoContent());
        mvc.perform(quillOwner.auth(get("/api/customers"))).andExpect(status().isForbidden());
        mvc.perform(admin.auth(post("/api/admin/tenants/" + quill + "/suspend"))).andExpect(status().isConflict());
        mvc.perform(admin.auth(post("/api/admin/tenants/" + quill + "/reactivate"))).andExpect(status().isNoContent());
        mvc.perform(quillOwner.auth(get("/api/customers"))).andExpect(status().isOk());

        JsonNode audit = getJson(admin, "/api/admin/audit?action=platform&organizationId=" + quill);
        assertThat(audit.path("items").toString()).contains("Test suspension");
        assertThat(getJson(admin, "/api/admin/audit?size=5").path("items")).hasSize(5);
    }
}
