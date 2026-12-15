package com.nimbus.saas.config;

import com.nimbus.saas.demo.DemoDataSeeder;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Refuses to run production with development secrets, demo data or live Stripe keys that were not explicitly allowed.
 * Runs after migrations and before the web server accepts requests.
 */
@Component
public class StartupGuards implements SmartInitializingSingleton {
    static final String DEV_SECRET_MARKER = "dev-only";

    private final AppProperties props;
    private final JdbcTemplate jdbc;

    public StartupGuards(AppProperties props, JdbcTemplate jdbc) {
        this.props = props;
        this.jdbc = jdbc;
    }

    @Override
    public void afterSingletonsInstantiated() {
        validate(props);
        if (props.production() && hasDemoData()) {
            throw new IllegalStateException("Production refuses a database that contains demo accounts or tenants; use a separate database");
        }
    }

    /** A database seeded earlier in demo mode still holds accounts whose password is published in the README. */
    private boolean hasDemoData() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from organizations where demo) or exists (select 1 from users where email = ?)",
                Boolean.class, DemoDataSeeder.SUPER_ADMIN_EMAIL));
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
