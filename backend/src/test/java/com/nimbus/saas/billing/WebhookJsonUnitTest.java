package com.nimbus.saas.billing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Stripe sends explicit nulls and expanded objects; neither may be mistaken for an identifier. */
class WebhookJsonUnitTest {
    @Test
    void absentNullAndObjectFieldsUseTheFallback() {
        JsonNode node = new ObjectMapper().readTree("{\"id\":\"cus_1\",\"customer\":null,\"expanded\":{\"id\":\"cus_2\"}}");
        assertThat(StripeWebhookService.text(node.path("id"), null)).isEqualTo("cus_1");
        assertThat(StripeWebhookService.text(node.path("customer"), null)).isNull();
        assertThat(StripeWebhookService.text(node.path("missing"), null)).isNull();
        assertThat(StripeWebhookService.text(node.path("expanded"), null)).isNull();
        assertThat(StripeWebhookService.text(node.path("customer"), "fallback")).isEqualTo("fallback");
    }
}
