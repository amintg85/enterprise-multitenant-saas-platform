package com.nimbus.saas.domain;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.util.UUID;
import org.hibernate.annotations.TenantId;

/**
 * Base for tenant-owned rows. {@code @TenantId} makes Hibernate add {@code organization_id = :tenant}
 * to every query and stamp the current tenant on insert, so business code cannot forget the filter.
 */
@MappedSuperclass
public abstract class TenantScoped extends Identified {
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    public UUID getOrganizationId() {
        return organizationId;
    }

    /** Only honoured inside {@code TenantContext.asRoot(...)}; otherwise Hibernate enforces the current tenant. */
    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }
}
