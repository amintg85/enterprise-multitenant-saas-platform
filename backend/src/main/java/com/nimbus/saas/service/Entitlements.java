package com.nimbus.saas.service;

import com.nimbus.saas.domain.Organization;
import com.nimbus.saas.domain.Enums.SubscriptionStatus;
import java.time.Clock;

/** Evaluated under the organization's capacity lock before consuming a paid entitlement. */
public final class Entitlements {
    private Entitlements() {}

    public static void requireWritable(Organization org, Clock clock) {
        boolean trial = org.getSubscriptionStatus() == SubscriptionStatus.TRIALING
                && org.getTrialEndsAt() != null && org.getTrialEndsAt().isAfter(clock.instant());
        if (!trial && org.getSubscriptionStatus() != SubscriptionStatus.ACTIVE) {
            throw ApiException.planLimit("An active subscription is required. Choose a plan to continue adding data or teammates.");
        }
    }
}
