package com.nimbus.saas.domain;

import com.nimbus.saas.domain.Enums.InvoiceStatus;
import jakarta.persistence.Column;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** An invoice from Nimbus to a tenant for its plan (created from Stripe invoice events). */
@Entity
@Table(name = "billing_invoices")
public class BillingInvoice extends TenantScoped {
    @Id
    private UUID id = UUID.randomUUID();
    private String stripeInvoiceId;
    private String number;
    private String description;
    private int amountCents;
    @Column(length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency = "USD";
    @Enumerated(EnumType.STRING)
    private InvoiceStatus status;
    private Instant periodStart;
    private Instant periodEnd;
    private Instant issuedAt;
    private Instant paidAt;
    private String hostedInvoiceUrl;
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getStripeInvoiceId() { return stripeInvoiceId; }
    public void setStripeInvoiceId(String v) { this.stripeInvoiceId = v; }
    public String getNumber() { return number; }
    public void setNumber(String number) { this.number = number; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public int getAmountCents() { return amountCents; }
    public void setAmountCents(int amountCents) { this.amountCents = amountCents; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public InvoiceStatus getStatus() { return status; }
    public void setStatus(InvoiceStatus status) { this.status = status; }
    public Instant getPeriodStart() { return periodStart; }
    public void setPeriodStart(Instant periodStart) { this.periodStart = periodStart; }
    public Instant getPeriodEnd() { return periodEnd; }
    public void setPeriodEnd(Instant periodEnd) { this.periodEnd = periodEnd; }
    public Instant getIssuedAt() { return issuedAt; }
    public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
    public Instant getPaidAt() { return paidAt; }
    public void setPaidAt(Instant paidAt) { this.paidAt = paidAt; }
    public String getHostedInvoiceUrl() { return hostedInvoiceUrl; }
    public void setHostedInvoiceUrl(String v) { this.hostedInvoiceUrl = v; }
}
