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
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** An invoice a tenant issued to one of its customers. "Overdue" is derived: OPEN and past due_at. */
@Entity
@Table(name = "invoices")
public class Invoice extends TenantScoped {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID customerId;
    private UUID subscriptionId;
    private String number;
    private int amountCents;
    @Column(length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency = "USD";
    @Enumerated(EnumType.STRING)
    private InvoiceStatus status = InvoiceStatus.OPEN;
    private Instant issuedAt;
    private Instant dueAt;
    private Instant paidAt;
    private Instant createdAt;
    @Version
    private long version;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public boolean isOverdue(Instant now) {
        return status == InvoiceStatus.OPEN && dueAt.isBefore(now);
    }

    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public void setCustomerId(UUID customerId) { this.customerId = customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public void setSubscriptionId(UUID subscriptionId) { this.subscriptionId = subscriptionId; }
    public String getNumber() { return number; }
    public void setNumber(String number) { this.number = number; }
    public int getAmountCents() { return amountCents; }
    public void setAmountCents(int amountCents) { this.amountCents = amountCents; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public InvoiceStatus getStatus() { return status; }
    public void setStatus(InvoiceStatus status) { this.status = status; }
    public Instant getIssuedAt() { return issuedAt; }
    public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
    public Instant getDueAt() { return dueAt; }
    public void setDueAt(Instant dueAt) { this.dueAt = dueAt; }
    public Instant getPaidAt() { return paidAt; }
    public void setPaidAt(Instant paidAt) { this.paidAt = paidAt; }
}
