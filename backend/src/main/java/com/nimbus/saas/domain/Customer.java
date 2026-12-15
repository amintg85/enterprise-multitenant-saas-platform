package com.nimbus.saas.domain;

import com.nimbus.saas.domain.Enums.CustomerStatus;
import jakarta.persistence.Column;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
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
import org.hibernate.annotations.Formula;

@Entity
@Table(name = "customers")
public class Customer extends TenantScoped {
    @Id
    private UUID id = UUID.randomUUID();
    private String name;
    private String email;
    private String company;
    @Column(length = 2)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String country;
    @Enumerated(EnumType.STRING)
    private CustomerStatus status = CustomerStatus.ACTIVE;
    private String notes;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private long version;

    /** Current monthly recurring revenue across the customer's live subscriptions (read-only, computed by SQL). */
    @Formula("(select coalesce(sum(s.mrr_cents), 0) from customer_subscriptions s "
            + "where s.customer_id = id and s.status in ('ACTIVE', 'PAST_DUE'))")
    private long mrrCents;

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
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getCompany() { return company; }
    public void setCompany(String company) { this.company = company; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public CustomerStatus getStatus() { return status; }
    public void setStatus(CustomerStatus status) { this.status = status; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getMrrCents() { return mrrCents; }
    public long getVersion() { return version; }
}
