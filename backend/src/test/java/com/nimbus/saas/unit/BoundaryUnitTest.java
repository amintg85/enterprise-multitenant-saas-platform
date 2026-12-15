package com.nimbus.saas.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import tools.jackson.databind.ObjectMapper;
import com.nimbus.saas.billing.DemoGateway;
import com.nimbus.saas.billing.StripeWebhookService;
import com.nimbus.saas.domain.BillingInvoice;
import com.nimbus.saas.domain.CheckoutSession;
import com.nimbus.saas.domain.Customer;
import com.nimbus.saas.domain.CustomerSubscription;
import com.nimbus.saas.domain.Invoice;
import com.nimbus.saas.domain.Notification;
import com.nimbus.saas.service.ApiException;
import com.nimbus.saas.service.Scoped;
import com.nimbus.saas.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class BoundaryUnitTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final String secret = "test-endpoint-secret";
    private final StripeWebhookService hooks = new StripeWebhookService(new ObjectMapper(), jdbc, transactions,
            null, null, null, null, null, null, null,
            SecurityUnitTest.props("test", SecurityUnitTest.SECRET, false, false, null, secret), Clock.systemUTC());

    @Test
    void rejectsInvalidSignaturesBeforeOpeningTransactions() {
        String body = "{\"id\":\"evt_test\"}";
        long now = Instant.now().getEpochSecond();
        for (String signature : List.of("", "t=", "t=bad,v1=invalid", DemoGateway.sign(body + " ", secret, now),
                DemoGateway.sign(body, secret, now - 600))) {
            assertThatThrownBy(() -> hooks.handleStripe(body, signature))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("invalid_signature"));
        }
        verifyNoInteractions(transactions, jdbc);
    }

    @Test
    void ignoresSignedLiveEventsBeforeOpeningTransactions() {
        String body = """
                {"id":"evt_live","type":"invoice.paid","livemode":true,"data":{"object":{"id":"in_test"}}}
                """;
        String signature = DemoGateway.sign(body, secret, Instant.now().getEpochSecond());
        assertThat(hooks.handleStripe(body, signature)).isEqualTo(StripeWebhookService.Outcome.IGNORED);
        verifyNoInteractions(transactions, jdbc);
    }

    @Test
    void tenantGuardRejectsForeignRecordsAndRestoresContextAfterExceptions() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        for (var row : List.of(new Customer(), new CustomerSubscription(), new Invoice(), new CheckoutSession(),
                new BillingInvoice(), new Notification())) {
            row.setOrganizationId(owner);
            assertThat(TenantContext.as(owner, () -> Scoped.require(Optional.of(row), "Record"))).isSameAs(row);
            assertThatThrownBy(() -> TenantContext.as(other, () -> Scoped.require(Optional.of(row), "Record")))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
            assertThat(TenantContext.get()).isNull();
            assertThatThrownBy(() -> Scoped.require(Optional.of(row), "Record")).isInstanceOf(IllegalStateException.class);
        }
    }
}
