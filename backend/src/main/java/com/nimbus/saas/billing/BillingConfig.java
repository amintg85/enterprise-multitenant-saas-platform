package com.nimbus.saas.billing;

import tools.jackson.databind.ObjectMapper;
import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.repo.CheckoutSessionRepository;
import com.stripe.StripeClient;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Stripe when STRIPE_SECRET_KEY is set (test mode), otherwise local demo billing. */
@Configuration
public class BillingConfig {
    private static final Logger log = LoggerFactory.getLogger(BillingConfig.class);

    @Bean
    PaymentGateway paymentGateway(AppProperties props, CheckoutSessionRepository sessions, StripeWebhookService webhooks, ObjectMapper json,
            Clock clock) {
        if (props.stripe().enabled()) {
            log.info("Billing: Stripe ({} mode)", props.stripe().secretKey().contains("_test_") ? "test" : "LIVE");
            return new StripeGateway(new StripeClient(props.stripe().secretKey()), sessions, props);
        }
        if (props.production()) throw new IllegalStateException("Production requires Stripe billing; demo billing is disabled");
        log.info("Billing: demo mode (no Stripe key configured; checkout is simulated locally)");
        return new DemoGateway(sessions, webhooks, json, props, clock);
    }
}
