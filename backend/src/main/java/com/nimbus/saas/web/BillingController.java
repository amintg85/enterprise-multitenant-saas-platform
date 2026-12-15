package com.nimbus.saas.web;

import com.nimbus.saas.billing.BillingService;
import com.nimbus.saas.billing.StripeWebhookService;
import com.nimbus.saas.web.dto.BillingDtos.CheckoutRequest;
import com.nimbus.saas.web.dto.BillingDtos.CheckoutResponse;
import com.nimbus.saas.web.dto.BillingDtos.DemoCheckoutView;
import com.nimbus.saas.web.dto.BillingDtos.PlanView;
import com.nimbus.saas.web.dto.BillingDtos.SubscriptionSummary;
import com.nimbus.saas.web.dto.BillingDtos.UsagePoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Billing")
public class BillingController {
    private final BillingService billing;
    private final StripeWebhookService webhooks;

    public BillingController(BillingService billing, StripeWebhookService webhooks) {
        this.billing = billing;
        this.webhooks = webhooks;
    }

    @GetMapping("/api/plans")
    @Operation(summary = "Public plan catalogue")
    public List<PlanView> plans() {
        return billing.plans();
    }

    @GetMapping("/api/billing")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    @SecurityRequirement(name = "bearer")
    @Operation(summary = "Current plan, subscription status, usage against limits and recent Nimbus invoices")
    public SubscriptionSummary summary() {
        return billing.summary();
    }

    @GetMapping("/api/billing/usage")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    @SecurityRequirement(name = "bearer")
    public List<UsagePoint> usage(@RequestParam(defaultValue = "30") int days) {
        return billing.usageSeries(days);
    }

    @PostMapping("/api/billing/checkout")
    @PreAuthorize("hasAuthority('BILLING_MANAGE')")
    @SecurityRequirement(name = "bearer")
    @Operation(summary = "Start checkout for a plan (Stripe test mode, or the local demo checkout)")
    public CheckoutResponse checkout(@Valid @RequestBody CheckoutRequest body) {
        return billing.checkout(body.planCode());
    }

    @GetMapping("/api/billing/demo-checkout/{id}")
    @PreAuthorize("hasAuthority('BILLING_MANAGE')")
    @SecurityRequirement(name = "bearer")
    public DemoCheckoutView demoCheckout(@PathVariable String id) {
        return billing.demoCheckout(id);
    }

    @PostMapping("/api/billing/demo-checkout/{id}/complete")
    @PreAuthorize("hasAuthority('BILLING_MANAGE')")
    @SecurityRequirement(name = "bearer")
    @Operation(summary = "Confirm a demo checkout (emits signed checkout.session.completed and invoice.paid events)")
    public SubscriptionSummary completeDemo(@PathVariable String id) {
        return billing.completeDemoCheckout(id);
    }

    @PostMapping("/api/billing/cancel")
    @PreAuthorize("hasAuthority('BILLING_MANAGE')")
    @SecurityRequirement(name = "bearer")
    @Operation(summary = "Cancel at the end of the current billing period")
    public SubscriptionSummary cancel() {
        return billing.setCancelAtPeriodEnd(true);
    }

    @PostMapping("/api/billing/resume")
    @PreAuthorize("hasAuthority('BILLING_MANAGE')")
    @SecurityRequirement(name = "bearer")
    @Operation(summary = "Undo a scheduled cancellation")
    public SubscriptionSummary resume() {
        return billing.setCancelAtPeriodEnd(false);
    }

    @PostMapping(path = "/api/webhooks/stripe", consumes = "application/json")
    @Operation(summary = "Stripe webhook endpoint (verifies the Stripe-Signature header against the raw body)")
    public Map<String, String> stripeWebhook(@RequestBody String payload,
            @RequestHeader(name = "Stripe-Signature", required = false) String signature) {
        return Map.of("result", webhooks.handleStripe(payload, signature).name().toLowerCase(java.util.Locale.ROOT));
    }
}
