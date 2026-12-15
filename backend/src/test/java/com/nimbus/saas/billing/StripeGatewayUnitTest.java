package com.nimbus.saas.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.CheckoutSession;
import com.nimbus.saas.domain.Enums.CheckoutMode;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.repo.CheckoutSessionRepository;
import com.nimbus.saas.service.ApiException;
import com.stripe.StripeClient;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.SubscriptionUpdateParams;
import com.stripe.param.checkout.SessionCreateParams;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Exercise the production adapter and real Stripe parameter builders without network calls. */
class StripeGatewayUnitTest {
    private final StripeClient client = mock(StripeClient.class, RETURNS_DEEP_STUBS);
    private final CheckoutSessionRepository records = mock(CheckoutSessionRepository.class);
    private final AppProperties config = mock(AppProperties.class);
    private final StripeGateway gateway = new StripeGateway(client, records, config);
    private final Organization org = new Organization();

    @Test
    void checkoutBindsPriceAndOrganizationAndPersistsProviderId() throws Exception {
        Plan plan = mock(Plan.class);
        when(plan.getId()).thenReturn(UUID.randomUUID());
        when(plan.getCode()).thenReturn("GROWTH");
        when(config.frontendUrl()).thenReturn("http://localhost:8180/");
        when(config.stripe()).thenReturn(new AppProperties.Stripe(null, null, false, null, Map.of("growth", "price_test")));
        Session session = new Session();
        session.setId("cs_test_local");
        session.setUrl("https://checkout.stripe.com/example");
        var sessions = client.v1().checkout().sessions();
        when(sessions.create(any(SessionCreateParams.class), any(RequestOptions.class))).thenReturn(session);

        var result = gateway.startCheckout(org, plan, "owner@example.test");
        assertThat(result.url()).isEqualTo(session.getUrl());
        var params = ArgumentCaptor.forClass(SessionCreateParams.class);
        var options = ArgumentCaptor.forClass(RequestOptions.class);
        verify(sessions).create(params.capture(), options.capture());
        var request = params.getValue();
        assertThat(request.getMode()).isEqualTo(SessionCreateParams.Mode.SUBSCRIPTION);
        assertThat(request.getLineItems().getFirst().getPrice()).isEqualTo("price_test");
        assertThat(request.getClientReferenceId()).isEqualTo(org.getId().toString());
        assertThat(request.getSubscriptionData().getMetadata()).isEqualTo(request.getMetadata())
                .containsEntry("organization_id", org.getId().toString()).containsEntry("plan_code", "GROWTH");
        assertThat(request.getSuccessUrl()).isEqualTo("http://localhost:8180/billing?checkout=success");
        assertThat(options.getValue().getIdempotencyKey()).isEqualTo("checkout:" + org.getId() + ":0");
        var record = ArgumentCaptor.forClass(CheckoutSession.class);
        verify(records).save(record.capture());
        assertThat(record.getValue().getMode()).isEqualTo(CheckoutMode.STRIPE);
        assertThat(record.getValue().getId()).isEqualTo(result.sessionId());
        assertThat(record.getValue().getOrganizationId()).isEqualTo(org.getId());
        assertThat(record.getValue().getPlanId()).isEqualTo(plan.getId());
    }

    @Test
    void onlyOpenSessionsCanResume() throws Exception {
        Session session = new Session();
        session.setUrl("https://checkout.stripe.com/example");
        session.setStatus("open");
        when(client.v1().checkout().sessions().retrieve("cs_test")).thenReturn(session);
        assertThat(gateway.resumeUrl("cs_test")).isEqualTo(session.getUrl());
        session.setStatus("expired");
        assertThatThrownBy(() -> gateway.resumeUrl("cs_test")).isInstanceOf(ApiException.class);
    }

    @Test
    void supersededCheckoutIsExpiredUnlessAlreadyPaid() throws Exception {
        Session session = new Session();
        session.setStatus("open");
        var sessions = client.v1().checkout().sessions();
        when(sessions.retrieve("cs_test")).thenReturn(session);
        gateway.expireCheckout("cs_test");
        verify(sessions).expire("cs_test");
        session.setStatus("complete");
        assertThatThrownBy(() -> gateway.expireCheckout("cs_test")).isInstanceOf(ApiException.class);
        verify(sessions, times(1)).expire("cs_test");
    }

    @Test
    void cancellationAndRenewalUseTheExistingSubscription() throws Exception {
        org.setStripeSubscriptionId("sub_test");
        gateway.setCancelAtPeriodEnd(org, true);
        gateway.setCancelAtPeriodEnd(org, false);
        var params = ArgumentCaptor.forClass(SubscriptionUpdateParams.class);
        verify(client.v1().subscriptions(), times(2)).update(eq("sub_test"), params.capture());
        assertThat(params.getAllValues()).extracting(SubscriptionUpdateParams::getCancelAtPeriodEnd).containsExactly(true, false);
        verifyNoInteractions(records);
    }
}
