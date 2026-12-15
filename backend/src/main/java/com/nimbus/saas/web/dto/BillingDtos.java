package com.nimbus.saas.web.dto;

import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class BillingDtos {
    private BillingDtos() {}

    public record PlanView(UUID id, String code, String name, String description, int monthlyPriceCents, int seatLimit,
            int customerLimit, int apiCallLimit, List<String> features) {}

    public record UsageMeter(String metric, long used, long limit) {}

    public record SubscriptionSummary(PlanView plan, String status, Instant trialEndsAt, Instant currentPeriodEnd,
            boolean cancelAtPeriodEnd, String billingMode, List<UsageMeter> usage, List<BillingInvoiceView> invoices) {}

    public record BillingInvoiceView(UUID id, String number, String description, int amountCents, String currency, String status,
            Instant periodStart, Instant periodEnd, Instant issuedAt, Instant paidAt, String hostedInvoiceUrl) {}

    public record CheckoutRequest(@NotBlank String planCode) {}

    /** {@code url} is a Stripe Checkout URL (Stripe mode) or the in-app demo checkout page (demo mode). */
    public record CheckoutResponse(String sessionId, String url, String mode) {}

    public record DemoCheckoutView(String sessionId, String status, PlanView plan, String organizationName) {}

    public record UsagePoint(String day, long apiCalls) {}
}
