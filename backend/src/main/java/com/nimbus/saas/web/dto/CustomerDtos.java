package com.nimbus.saas.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class CustomerDtos {
    private CustomerDtos() {}

    public record CustomerRequest(
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @Size(max = 160) String company,
            @Pattern(regexp = "^[A-Z]{2}$", message = "must be an ISO 3166-1 alpha-2 country code") String country,
            @NotNull String status,
            @Size(max = 2000) String notes) {}

    public record CustomerView(UUID id, String name, String email, String company, String country, String status, String notes,
            long mrrCents, Instant createdAt, Instant updatedAt) {}

    public record CustomerDetail(CustomerView customer, List<SubscriptionView> subscriptions, List<InvoiceView> invoices,
            long lifetimeValueCents, long outstandingCents) {}

    public record SubscriptionRequest(@NotNull UUID customerId, @NotBlank @Size(max = 80) String planName,
            @Min(0) @Max(100_000_000) int mrrCents, @NotNull String status, LocalDate startedOn) {}

    public record SubscriptionView(UUID id, UUID customerId, String customerName, String planName, int mrrCents, String status,
            Instant startedAt, Instant canceledAt) {}

    public record InvoiceRequest(@NotNull UUID customerId, UUID subscriptionId, @Min(1) @Max(100_000_000) int amountCents,
            @NotNull LocalDate issuedOn, @NotNull LocalDate dueOn) {}

    public record InvoiceView(UUID id, String number, UUID customerId, String customerName, UUID subscriptionId, int amountCents,
            String currency, String status, boolean overdue, Instant issuedAt, Instant dueAt, Instant paidAt) {}
}
