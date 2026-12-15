package com.nimbus.saas.billing;

import com.nimbus.saas.config.AppProperties;
import com.nimbus.saas.domain.CheckoutSession;
import com.nimbus.saas.domain.Enums.CheckoutMode;
import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Plan;
import com.nimbus.saas.repo.CheckoutSessionRepository;
import com.nimbus.saas.service.ApiException;
import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.SubscriptionUpdateParams;
import com.stripe.param.checkout.SessionCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

/** Stripe Checkout (subscription mode). Plan changes are applied only when the signed webhook arrives. */
public class StripeGateway implements PaymentGateway {
    private static final Logger log = LoggerFactory.getLogger(StripeGateway.class);

    private final StripeClient stripe;
    private final CheckoutSessionRepository checkoutSessions;
    private final AppProperties props;

    public StripeGateway(StripeClient stripe, CheckoutSessionRepository checkoutSessions, AppProperties props) {
        this.stripe = stripe;
        this.checkoutSessions = checkoutSessions;
        this.props = props;
    }

    @Override
    public String mode() {
        return "stripe";
    }

    String resumeUrl(String sessionId) {
        try {
            Session session = stripe.v1().checkout().sessions().retrieve(sessionId);
            if (!"open".equals(session.getStatus()) || session.getUrl() == null) {
                throw ApiException.conflict("Checkout is closed. Refresh billing to see the latest status.");
            }
            return session.getUrl();
        } catch (StripeException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Payment provider error", "Could not resume checkout.", "stripe_error");
        }
    }

    /** Closes an unpaid checkout at Stripe; fails if it was already paid, so a customer can never pay for two plans. */
    void expireCheckout(String sessionId) {
        try {
            Session session = stripe.v1().checkout().sessions().retrieve(sessionId);
            if ("complete".equals(session.getStatus())) {
                throw ApiException.conflict("Your previous checkout was just paid. Refresh billing to see the latest status.");
            }
            if ("open".equals(session.getStatus())) stripe.v1().checkout().sessions().expire(sessionId);
        } catch (StripeException e) {
            log.warn("Stripe checkout expiry failed: {} ({})", e.getMessage(), e.getRequestId());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Payment provider error", "Could not close the previous checkout.", "stripe_error");
        }
    }

    @Override
    public Checkout startCheckout(Organization organization, Plan plan, String userEmail) {
        String price = props.stripe().priceFor(plan.getCode());
        if (price == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Plan not purchasable",
                    "No Stripe price is configured for the " + plan.getName() + " plan (STRIPE_PRICE_" + plan.getCode() + ").", "price_missing");
        }
        String base = props.frontendUrl().replaceAll("/+$", "");
        if (organization.getStripeSubscriptionId() != null) {
            try {
                var subscription = stripe.v1().subscriptions().retrieve(organization.getStripeSubscriptionId());
                if (subscription.getItems().getData().size() != 1) throw ApiException.conflict("This subscription requires billing support to change.");
                stripe.v1().subscriptions().update(subscription.getId(), SubscriptionUpdateParams.builder()
                        .addItem(SubscriptionUpdateParams.Item.builder().setId(subscription.getItems().getData().get(0).getId())
                                .setPrice(price).setQuantity(1L).build())
                        .setPaymentBehavior(SubscriptionUpdateParams.PaymentBehavior.PENDING_IF_INCOMPLETE)
                        .setProrationBehavior(SubscriptionUpdateParams.ProrationBehavior.ALWAYS_INVOICE).build(),
                        RequestOptions.builder().setIdempotencyKey("plan:" + organization.getId() + ":"
                                + organization.getBillingRevision() + ":" + price).build());
                return new Checkout(subscription.getId(), base + "/billing?checkout=success");
            } catch (StripeException e) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Payment provider error", "Stripe could not update the plan.", "stripe_error");
            }
        }
        SessionCreateParams.Builder params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.SUBSCRIPTION)
                .addLineItem(SessionCreateParams.LineItem.builder().setPrice(price).setQuantity(1L).build())
                .setClientReferenceId(organization.getId().toString())
                .putMetadata("organization_id", organization.getId().toString())
                .putMetadata("plan_code", plan.getCode())
                .setSubscriptionData(SessionCreateParams.SubscriptionData.builder()
                        .putMetadata("organization_id", organization.getId().toString())
                        .putMetadata("plan_code", plan.getCode())
                        .build())
                .setSuccessUrl(base + "/billing?checkout=success")
                .setCancelUrl(base + "/billing?checkout=canceled");
        if (organization.getStripeCustomerId() != null) {
            params.setCustomer(organization.getStripeCustomerId());
        } else {
            params.setCustomerEmail(organization.getBillingEmail() != null ? organization.getBillingEmail() : userEmail);
        }
        try {
            Session session = stripe.v1().checkout().sessions().create(params.build(), RequestOptions.builder()
                    .setIdempotencyKey("checkout:" + organization.getId() + ":" + organization.getBillingRevision()).build());
            CheckoutSession record = new CheckoutSession();
            record.setId(session.getId());
            record.setOrganizationId(organization.getId());
            record.setPlanId(plan.getId());
            record.setMode(CheckoutMode.STRIPE);
            checkoutSessions.save(record);
            return new Checkout(session.getId(), session.getUrl());
        } catch (StripeException e) {
            log.warn("Stripe checkout creation failed: {} ({})", e.getMessage(), e.getRequestId());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Payment provider error", "Stripe could not start checkout. Try again shortly.",
                    "stripe_error");
        }
    }

    @Override
    public void setCancelAtPeriodEnd(Organization organization, boolean cancel) {
        if (organization.getStripeSubscriptionId() == null) {
            throw ApiException.conflict("There is no paid subscription to change. Choose a plan first.");
        }
        try {
            stripe.v1().subscriptions().update(organization.getStripeSubscriptionId(),
                    SubscriptionUpdateParams.builder().setCancelAtPeriodEnd(cancel).build());
        } catch (StripeException e) {
            log.warn("Stripe subscription update failed: {} ({})", e.getMessage(), e.getRequestId());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Payment provider error", "Stripe could not update the subscription.",
                    "stripe_error");
        }
    }

    @Override
    public void cancelImmediately(Organization organization) {
        if (organization.getStripeSubscriptionId() == null) return;
        try {
            stripe.v1().subscriptions().cancel(organization.getStripeSubscriptionId());
        } catch (com.stripe.exception.InvalidRequestException e) {
            if (!"resource_missing".equals(e.getCode())) throw paymentFailure();
        } catch (StripeException e) {
            throw paymentFailure();
        }
    }

    private ApiException paymentFailure() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "Payment provider error", "Stripe cancellation failed. Retry deletion.", "stripe_error");
    }
}
