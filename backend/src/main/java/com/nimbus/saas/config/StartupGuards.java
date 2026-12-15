package com.nimbus.saas.config;

import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Refuses to run production with development secrets, demo data or live Stripe keys that were not explicitly allowed. */
@Component
public class StartupGuards {
    static final String DEV_SECRET_MARKER = "dev-only";

    private final AppProperties props;

    public StartupGuards(AppProperties props) {
        this.props = props;
    }

    @EventListener(ApplicationStartedEvent.class)
    public void check() {
        validate(props);
    }

    static void validate(AppProperties props) {
        String secret = props.jwt().secret();
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret must be at least 32 bytes");
        }
        String stripeKey = props.stripe().secretKey();
        if (stripeKey != null && stripeKey.contains("_live_") && !props.stripe().allowLiveKeys()) {
            throw new IllegalStateException("Live Stripe keys are disabled; set app.stripe.allow-live-keys=true deliberately to use them");
        }
        if (props.production()) {
            if (!props.stripe().enabled()) {
                throw new IllegalStateException("Production requires Stripe billing; demo billing is disabled");
            }
            if (secret.contains(DEV_SECRET_MARKER)) {
                throw new IllegalStateException("Production requires a real app.jwt.secret");
            }
            if (props.demo().seed()) {
                throw new IllegalStateException("Demo data seeding must be disabled in production");
            }
            if (!props.cookie().secure()) {
                throw new IllegalStateException("Production requires secure cookies");
            }
            if (props.stripe().enabled() && (props.stripe().webhookSecret() == null || props.stripe().webhookSecret().isBlank())) {
                throw new IllegalStateException("A Stripe webhook signing secret is required when Stripe is enabled");
            }
        }
    }
}
