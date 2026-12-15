package com.nimbus.saas.domain;

import com.nimbus.saas.domain.Enums.CheckoutMode;
import com.nimbus.saas.domain.Enums.CheckoutStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "checkout_sessions")
public class CheckoutSession extends TenantScoped {
    @Id
    private String id;
    private UUID planId;
    @Enumerated(EnumType.STRING)
    private CheckoutMode mode;
    @Enumerated(EnumType.STRING)
    private CheckoutStatus status = CheckoutStatus.OPEN;
    private UUID createdBy;
    private Instant createdAt;
    private Instant completedAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public UUID getPlanId() { return planId; }
    public void setPlanId(UUID planId) { this.planId = planId; }
    public CheckoutMode getMode() { return mode; }
    public void setMode(CheckoutMode mode) { this.mode = mode; }
    public CheckoutStatus getStatus() { return status; }
    public void setStatus(CheckoutStatus status) { this.status = status; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
}
