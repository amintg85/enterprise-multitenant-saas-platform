package com.nimbus.saas.billing;

import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;

/**
 * Where subscription payments happen. {@link StripeGateway} talks to Stripe (test-mode keys only unless live
 * keys are explicitly allowed); {@link DemoGateway} simulates checkout locally with no external calls. Both
 * report outcomes the same way: as signed Stripe-format webhook events processed by {@link StripeWebhookService}.
 */
public interface PaymentGateway {
    /** "stripe" or "demo". */
    String mode();

    Checkout startCheckout(Organization organization, Plan plan, String userEmail);

    /** Schedules cancellation at the end of the paid period ({@code cancel=true}) or undoes it. */
    void setCancelAtPeriodEnd(Organization organization, boolean cancel);

    void cancelImmediately(Organization organization);

    record Checkout(String sessionId, String url) {}
}
