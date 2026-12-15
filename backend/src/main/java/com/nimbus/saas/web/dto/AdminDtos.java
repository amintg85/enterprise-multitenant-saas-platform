package com.nimbus.saas.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AdminDtos {
    private AdminDtos() {}

    public record PlatformKpis(long tenants, long activeTenants, long trialingTenants, long pastDueTenants, long suspendedTenants,
            long users, long platformMrrCents, long revenue30dCents, long apiCalls30d) {}

    public record MonthPoint(String month, long signups, long platformMrrCents, long revenueCents) {}

    public record PlanSlice(String plan, long tenants, long mrrCents) {}

    public record TenantUsage(UUID id, String name, long apiCalls30d) {}

    public record PlatformOverview(PlatformKpis kpis, List<MonthPoint> months, List<PlanSlice> plans, List<TenantUsage> topUsage) {}

    public record TenantRow(UUID id, String name, String slug, String status, String planCode, String subscriptionStatus,
            long members, long customers, long apiCalls30d, boolean demo, Instant createdAt) {}

    public record TenantDetail(TenantRow tenant, String billingEmail, Instant trialEndsAt, Instant currentPeriodEnd,
            List<OrgDtos.MemberView> members, List<BillingDtos.BillingInvoiceView> invoices, List<BillingDtos.UsagePoint> usage) {}
}
