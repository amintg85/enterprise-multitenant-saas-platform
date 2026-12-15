package com.nimbus.saas.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Links a user to an organization with a role. Queried across organizations (org switcher), so not @TenantId. */
@Entity
@Table(name = "memberships")
public class Membership extends Identified {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID organizationId;
    private UUID userId;
    @Enumerated(EnumType.STRING)
    private Role role;
    private Instant createdAt;

    protected Membership() {}

    public Membership(UUID organizationId, UUID userId, Role role) {
        this.organizationId = organizationId;
        this.userId = userId;
        this.role = role;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getUserId() { return userId; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
