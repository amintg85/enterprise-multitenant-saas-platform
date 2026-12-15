# Architecture

## Local request path

```mermaid
flowchart LR
  Browser[React SPA / TanStack Query] --> Web[Non-root Nginx :8180]
  Web --> API[Java 21 / Spring Boot 4 :8181]
  API --> Security[JWT verification / live membership / RBAC]
  Security --> Tenant[Tenant context / Hibernate TenantId / explicit ownership checks]
  Tenant --> PG[(PostgreSQL 16)]
  API --> Redis[(Redis 7: rate limits / usage / cache)]
  API --> Mail[Mailpit invitation delivery]
  API --> Billing{Payment gateway}
  Billing --> Demo[Explicit local simulation]
  Billing --> Stripe[Optional Stripe test account]
  Demo --> Hooks[Signature verification / idempotent event transaction]
  Stripe --> Hooks
  Hooks --> PG
```

Stateless API processes share PostgreSQL and Redis. The access JWT resides in browser memory, not localStorage. The refresh cookie is HttpOnly, SameSite=Strict and path-scoped to authentication endpoints; production requires Secure cookies. Role/account/organization state is re-read for each authenticated request. CORS is allowlisted and cookie-sensitive endpoints require a custom header.

## Production safeguards

`APP_ENV` defaults to `production`. After migrations and before accepting requests, the API checks its configuration and stops if any of these is true in production:

- demo seeding is on, or the database contains demo tenants or the demo administrator
- the JWT secret is a development value (a minimum length applies in every mode)
- cookies are not marked Secure
- Stripe or its webhook signing secret is not configured

Live Stripe keys are refused in every mode unless explicitly allowed. As a second layer, production never accepts the published demo password, and the default web image leaves out the demo account shortcuts.

## Tenant isolation

Tenant-owned entities inherit a Hibernate discriminator. The request establishes the tenant before business transactions open; tenant-aware queries additionally include explicit organization predicates where required. Primary-key access uses explicit `Scoped` ownership checks to prevent IDOR despite Hibernate primary-key-loading nuances. The root context is reserved for registration, token-addressed invitation acceptance, verified webhooks, seed jobs, and authorized platform administration. Repository use must not expand this exception to ordinary tenant routes.

PostgreSQL row-level security is not enabled: isolation is enforced by the API and ORM. Production DB users must not be exposed to tenants. A database-level RLS policy would be a further defense-in-depth extension, not a claimed existing protection.

## Entity relationships

```mermaid
erDiagram
  PLANS ||--o{ ORGANIZATIONS : entitles
  ORGANIZATIONS ||--o{ MEMBERSHIPS : has
  USERS ||--o{ MEMBERSHIPS : joins
  USERS ||--o{ REFRESH_TOKENS : authenticates
  ORGANIZATIONS ||--o{ INVITATIONS : invites
  ORGANIZATIONS ||--o{ CUSTOMERS : owns
  CUSTOMERS ||--o{ CUSTOMER_SUBSCRIPTIONS : buys
  CUSTOMERS ||--o{ INVOICES : owes
  CUSTOMER_SUBSCRIPTIONS o|--o{ INVOICES : generates
  ORGANIZATIONS ||--o{ BILLING_INVOICES : pays_Nimbus
  ORGANIZATIONS ||--o{ CHECKOUT_SESSIONS : starts
  ORGANIZATIONS ||--o{ AUDIT_EVENTS : records
  ORGANIZATIONS ||--o{ NOTIFICATIONS : receives
  ORGANIZATIONS ||--o{ USAGE_DAILY : meters
  USERS ||--o{ NOTIFICATION_READS : marks_read
  NOTIFICATIONS ||--o{ NOTIFICATION_READS : read_by
```

`invoices` tracks the tenant's receivables from customers; `billing_invoices` tracks the tenant's own Nimbus subscription fees. These two revenue domains are deliberately separate. Monetary values use integer cents. Foreign keys, uniqueness constraints, enums/check constraints, and Flyway migrations enforce data invariants. No `ddl-auto=update` schema mutation occurs at runtime.

## Analytics provenance

MRR is derived from customer subscriptions, revenue/collection metrics from invoice records, and historical series from subscription start/cancellation and invoice dates. Redis caches are invalidated by tenant version after writes. Seed data is fictional and labeled; the charts query the same persistent domain tables used by CRUD and billing workflows.

## AWS target

```mermaid
flowchart TB
  Internet --> TLS[HTTPS ALB / ACM certificate]
  TLS --> Private[Private subnets across two AZs]
  subgraph Private
    ECS[ECS Fargate ARM64: Nginx + API tasks]
    RDS[(Encrypted Multi-AZ RDS PostgreSQL)]
    Cache[(Encrypted TLS ElastiCache Redis)]
    ECS --> RDS
    ECS --> Cache
  end
  ECS --> Secrets[Secrets Manager]
  ECS --> Logs[CloudWatch logs / container insights]
  ECS -. reserved asset storage .-> S3[Private encrypted versioned S3]
  ECS --> NAT[NAT gateway for approved outbound services]
  GitHub[Manual approved GitHub Actions / OIDC] --> ECR[Immutable ARM64 ECR images]
  ECR --> ECS
```

The Terraform configuration is validation-tested, not cloud-deployed. S3 is provisioned as private asset storage infrastructure; the app has no implemented object-upload workflow and no broad S3 task-role permissions. Certificate/DNS, ECR repositories, deployment OIDC role, SMTP delivery credentials, and Stripe test secrets are deployment prerequisites. See the infrastructure guide for cost and operational tradeoffs.
