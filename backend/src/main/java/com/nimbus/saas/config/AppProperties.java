package com.nimbus.saas.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Typed application settings (prefix {@code app}); every value can be overridden by environment variables. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @NotBlank String environment,
        @NotBlank String frontendUrl,
        @NotNull List<String> corsOrigins,
        @Valid @NotNull Jwt jwt,
        @Valid @NotNull Cookie cookie,
        @Valid @NotNull Stripe stripe,
        @Valid @NotNull Demo demo,
        @Valid @NotNull RateLimit rateLimit,
        @Valid @NotNull Mail mail) {

    public record Jwt(@NotBlank String secret, @NotBlank String issuer, @NotNull Duration accessTtl, @NotNull Duration refreshTtl) {}

    public record Cookie(boolean secure, @NotBlank String name) {}

    /**
     * Stripe settings. With an empty secret key the platform runs "demo billing": checkout is simulated
     * and the resulting events are signed with {@code demoWebhookSecret} and processed through the same
     * verified webhook path as real Stripe events.
     */
    public record Stripe(String secretKey, String webhookSecret, boolean allowLiveKeys, @NotBlank String demoWebhookSecret,
            Map<String, String> prices) {
        public boolean enabled() {
            return secretKey != null && !secretKey.isBlank();
        }

        /** The Stripe Price id configured for a plan code (STRIPE_PRICE_STARTER, ...), or null. */
        public String priceFor(String planCode) {
            String price = prices == null ? null : prices.get(planCode.toLowerCase(java.util.Locale.ROOT));
            return price == null || price.isBlank() ? null : price;
        }
    }

    public record Demo(boolean seed) {}

    public record RateLimit(@Min(1) int loginPerMinute, @Min(1) int apiPerMinute) {}

    public record Mail(@NotBlank String from, boolean enabled) {}

    public boolean production() {
        return "production".equalsIgnoreCase(environment);
    }
}
