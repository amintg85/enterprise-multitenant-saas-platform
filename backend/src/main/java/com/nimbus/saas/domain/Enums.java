package com.nimbus.saas.domain;

/** Shared enumerations persisted as strings (see CHECK constraints in V1__initial_schema.sql). */
public final class Enums {
    private Enums() {}

    public enum OrgStatus { ACTIVE, SUSPENDED }

    public enum SubscriptionStatus { TRIALING, ACTIVE, PAST_DUE, CANCELED }

    public enum PlatformRole { USER, SUPER_ADMIN }

    public enum CustomerStatus { ACTIVE, TRIAL, CHURNED }

    public enum InvoiceStatus { OPEN, PAID, VOID, UNCOLLECTIBLE }

    public enum InvitationStatus { PENDING, ACCEPTED, REVOKED }

    public enum CheckoutMode { DEMO, STRIPE }

    public enum CheckoutStatus { OPEN, COMPLETED, EXPIRED }
}
