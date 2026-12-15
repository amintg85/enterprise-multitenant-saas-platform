package com.nimbus.saas.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "plans")
public class Plan {
    @Id
    private UUID id;
    @Column(nullable = false, unique = true)
    private String code;
    private String name;
    private String description;
    private int monthlyPriceCents;
    private int seatLimit;
    private int customerLimit;
    private int apiCallLimit;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<String> features;
    private String stripePriceId;
    private int sortOrder;

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public int getMonthlyPriceCents() { return monthlyPriceCents; }
    public int getSeatLimit() { return seatLimit; }
    public int getCustomerLimit() { return customerLimit; }
    public int getApiCallLimit() { return apiCallLimit; }
    public List<String> getFeatures() { return features; }
    public String getStripePriceId() { return stripePriceId; }
    public int getSortOrder() { return sortOrder; }
}
