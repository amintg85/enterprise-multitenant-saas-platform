package com.nimbus.saas.domain;

import com.nimbus.saas.domain.Enums.SubscriptionStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** A subscription a tenant sells to one of its customers (the tenant's own revenue, not Nimbus billing). */
@Entity
@Table(name = "customer_subscriptions")
public class CustomerSubscription extends TenantScoped {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID customerId;
    private String planName;
    private int mrrCents;
    @Enumerated(EnumType.STRING)
    private SubscriptionStatus status = SubscriptionStatus.ACTIVE;
    private Instant startedAt;
    private Instant canceledAt;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private long version;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public void setCustomerId(UUID customerId) { this.customerId = customerId; }
    public String getPlanName() { return planName; }
    public void setPlanName(String planName) { this.planName = planName; }
    public int getMrrCents() { return mrrCents; }
    public void setMrrCents(int mrrCents) { this.mrrCents = mrrCents; }
    public SubscriptionStatus getStatus() { return status; }
    public void setStatus(SubscriptionStatus status) { this.status = status; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getCanceledAt() { return canceledAt; }
    public void setCanceledAt(Instant canceledAt) { this.canceledAt = canceledAt; }
    public Instant getCreatedAt() { return createdAt; }
}
