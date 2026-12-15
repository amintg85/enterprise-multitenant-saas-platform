package com.nimbus.saas.web.dto;

import java.util.List;

public final class AnalyticsDtos {
    private AnalyticsDtos() {}

    public record Kpis(long mrrCents, long arrCents, long activeCustomers, long arpaCents, double churnRate30d,
            long newCustomers30d, long collected30dCents, long outstandingCents, long overdueCents, long overdueInvoices,
            double mrrGrowthPct) {}

    public record MonthPoint(String month, long mrrCents, long newCustomers, long churnedCustomers, long collectedCents,
            long activeSubscriptions) {}

    public record PlanSlice(String plan, long mrrCents, long subscriptions) {}

    public record StatusSlice(String status, long count, long amountCents) {}

    public record CountrySlice(String country, long customers, long mrrCents) {}

    public record TopCustomer(String id, String name, String company, long mrrCents) {}

    public record Overview(Kpis kpis, List<MonthPoint> months, List<PlanSlice> plans, List<StatusSlice> invoiceStatus,
            List<CountrySlice> countries, List<TopCustomer> topCustomers, String generatedAt) {}
}
