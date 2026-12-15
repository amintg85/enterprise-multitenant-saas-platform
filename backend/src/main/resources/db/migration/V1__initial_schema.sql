-- Nimbus: multi-tenant subscription & revenue operations platform.
-- Tenant-owned tables carry organization_id; the application enforces isolation through Hibernate's
-- @TenantId discriminator and every native query filters on organization_id explicitly.

-- ---------------------------------------------------------------- platform catalogue
create table plans (
    id                  uuid primary key,
    code                varchar(32)  not null unique,
    name                varchar(80)  not null,
    description         varchar(255) not null,
    monthly_price_cents integer      not null check (monthly_price_cents >= 0),
    seat_limit          integer      not null check (seat_limit > 0),
    customer_limit      integer      not null check (customer_limit > 0),
    api_call_limit      integer      not null check (api_call_limit > 0),
    features            jsonb        not null default '[]'::jsonb,
    stripe_price_id     varchar(100),
    sort_order          integer      not null default 0
);

-- ---------------------------------------------------------------- identity & tenancy
create table organizations (
    id                     uuid primary key,
    name                   varchar(120) not null,
    slug                   varchar(80)  not null unique,
    status                 varchar(16)  not null default 'ACTIVE' check (status in ('ACTIVE', 'SUSPENDED')),
    plan_id                uuid         not null references plans (id),
    subscription_status    varchar(16)  not null check (subscription_status in ('TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED')),
    trial_ends_at          timestamptz,
    current_period_end     timestamptz,
    cancel_at_period_end   boolean      not null default false,
    billing_email          varchar(254),
    stripe_customer_id     varchar(64) unique,
    stripe_subscription_id varchar(64) unique,
    demo                   boolean      not null default false,
    created_at             timestamptz  not null default now(),
    updated_at             timestamptz  not null default now(),
    version                bigint       not null default 0
);
create index organizations_created_idx on organizations (created_at);

create table users (
    id            uuid primary key,
    email         varchar(254) not null unique,
    password_hash varchar(100) not null,
    full_name     varchar(120) not null,
    platform_role varchar(16)  not null default 'USER' check (platform_role in ('USER', 'SUPER_ADMIN')),
    active        boolean      not null default true,
    failed_logins integer      not null default 0,
    locked_until  timestamptz,
    last_login_at timestamptz,
    created_at    timestamptz  not null default now(),
    updated_at    timestamptz  not null default now(),
    version       bigint       not null default 0,
    constraint users_email_lowercase check (email = lower(email))
);

create table memberships (
    id              uuid primary key,
    organization_id uuid        not null references organizations (id) on delete cascade,
    user_id         uuid        not null references users (id) on delete cascade,
    role            varchar(16) not null check (role in ('OWNER', 'ADMIN', 'MEMBER', 'VIEWER')),
    created_at      timestamptz not null default now(),
    unique (organization_id, user_id)
);
create index memberships_user_idx on memberships (user_id);

create table invitations (
    id              uuid primary key,
    organization_id uuid         not null references organizations (id) on delete cascade,
    email           varchar(254) not null,
    role            varchar(16)  not null check (role in ('ADMIN', 'MEMBER', 'VIEWER')),
    token_hash      char(64)     not null unique,
    invited_by      uuid         references users (id) on delete set null,
    status          varchar(16)  not null default 'PENDING' check (status in ('PENDING', 'ACCEPTED', 'REVOKED')),
    expires_at      timestamptz  not null,
    accepted_at     timestamptz,
    created_at      timestamptz  not null default now()
);
create unique index invitations_one_pending_per_email on invitations (organization_id, email) where status = 'PENDING';

create table refresh_tokens (
    id              uuid primary key,
    user_id         uuid        not null references users (id) on delete cascade,
    organization_id uuid        references organizations (id) on delete cascade,
    family_id       uuid        not null,
    token_hash      char(64)    not null unique,
    expires_at      timestamptz not null,
    revoked_at      timestamptz,
    replaced_by     uuid,
    ip              varchar(64),
    user_agent      varchar(255),
    created_at      timestamptz not null default now()
);
create index refresh_tokens_family_idx on refresh_tokens (family_id);
create index refresh_tokens_user_idx on refresh_tokens (user_id);

-- ---------------------------------------------------------------- tenant business data
create table customers (
    id              uuid primary key,
    organization_id uuid         not null references organizations (id) on delete cascade,
    name            varchar(160) not null,
    email           varchar(254) not null,
    company         varchar(160),
    country         char(2),
    status          varchar(16)  not null check (status in ('ACTIVE', 'TRIAL', 'CHURNED')),
    notes           varchar(2000),
    created_at      timestamptz  not null default now(),
    updated_at      timestamptz  not null default now(),
    version         bigint       not null default 0,
    unique (organization_id, email)
);
create index customers_org_status_idx on customers (organization_id, status);
create index customers_org_created_idx on customers (organization_id, created_at);

create table customer_subscriptions (
    id              uuid primary key,
    organization_id uuid        not null references organizations (id) on delete cascade,
    customer_id     uuid        not null references customers (id) on delete cascade,
    plan_name       varchar(80) not null,
    mrr_cents       integer     not null check (mrr_cents >= 0),
    status          varchar(16) not null check (status in ('TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED')),
    started_at      timestamptz not null,
    canceled_at     timestamptz,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    version         bigint      not null default 0,
    check (canceled_at is null or canceled_at >= started_at)
);
create index customer_subscriptions_org_status_idx on customer_subscriptions (organization_id, status);
create index customer_subscriptions_customer_idx on customer_subscriptions (customer_id);

create table invoices (
    id              uuid primary key,
    organization_id uuid        not null references organizations (id) on delete cascade,
    customer_id     uuid        not null references customers (id) on delete cascade,
    subscription_id uuid        references customer_subscriptions (id) on delete set null,
    number          varchar(32) not null,
    amount_cents    integer     not null check (amount_cents > 0),
    currency        char(3)     not null default 'USD',
    status          varchar(16) not null check (status in ('OPEN', 'PAID', 'VOID', 'UNCOLLECTIBLE')),
    issued_at       timestamptz not null,
    due_at          timestamptz not null,
    paid_at         timestamptz,
    created_at      timestamptz not null default now(),
    version         bigint      not null default 0,
    unique (organization_id, number),
    check (due_at >= issued_at),
    check ((status = 'PAID') = (paid_at is not null))
);
create index invoices_org_status_due_idx on invoices (organization_id, status, due_at);
create index invoices_org_issued_idx on invoices (organization_id, issued_at);
create index invoices_customer_idx on invoices (customer_id);

-- ---------------------------------------------------------------- platform billing (Nimbus -> tenant)
create table billing_invoices (
    id                 uuid primary key,
    organization_id    uuid         not null references organizations (id) on delete cascade,
    stripe_invoice_id  varchar(255) unique,
    number             varchar(40)  not null,
    description        varchar(255) not null,
    amount_cents       integer      not null check (amount_cents >= 0),
    currency           char(3)      not null default 'USD',
    status             varchar(16)  not null check (status in ('OPEN', 'PAID', 'VOID', 'UNCOLLECTIBLE')),
    period_start       timestamptz,
    period_end         timestamptz,
    issued_at          timestamptz  not null,
    paid_at            timestamptz,
    hosted_invoice_url varchar(500),
    created_at         timestamptz  not null default now()
);
create index billing_invoices_org_idx on billing_invoices (organization_id, issued_at);

create table checkout_sessions (
    id              varchar(255) primary key,
    organization_id uuid        not null references organizations (id) on delete cascade,
    plan_id         uuid        not null references plans (id),
    mode            varchar(8)  not null check (mode in ('DEMO', 'STRIPE')),
    status          varchar(16) not null check (status in ('OPEN', 'COMPLETED', 'EXPIRED')),
    created_by      uuid        references users (id) on delete set null,
    created_at      timestamptz not null default now(),
    completed_at    timestamptz
);
create index checkout_sessions_org_idx on checkout_sessions (organization_id);

-- Stripe event ids we have processed; the primary key makes webhook handling idempotent.
create table stripe_events (
    id           varchar(255) primary key,
    type         varchar(100) not null,
    livemode     boolean      not null default false,
    received_at  timestamptz  not null default now(),
    processed_at timestamptz
);

create table usage_daily (
    organization_id uuid        not null references organizations (id) on delete cascade,
    metric          varchar(32) not null,
    day             date        not null,
    quantity        bigint      not null default 0 check (quantity >= 0),
    primary key (organization_id, metric, day)
);

-- ---------------------------------------------------------------- audit & notifications
create table audit_events (
    id              uuid primary key,
    organization_id uuid         references organizations (id) on delete cascade,
    actor_user_id   uuid,
    actor_email     varchar(254),
    action          varchar(64)  not null,
    target_type     varchar(40),
    target_id       varchar(64),
    summary         varchar(500) not null,
    metadata        jsonb        not null default '{}'::jsonb,
    ip              varchar(64),
    request_id      varchar(64),
    created_at      timestamptz  not null default now()
);
create index audit_events_org_created_idx on audit_events (organization_id, created_at desc);
create index audit_events_created_idx on audit_events (created_at desc);
create index audit_events_action_idx on audit_events (action);

create table notifications (
    id              uuid primary key,
    organization_id uuid         not null references organizations (id) on delete cascade,
    user_id         uuid         not null references users (id) on delete cascade,
    type            varchar(40)  not null,
    title           varchar(160) not null,
    body            varchar(500) not null,
    link            varchar(255),
    read_at         timestamptz,
    created_at      timestamptz  not null default now()
);
create index notifications_user_idx on notifications (user_id, organization_id, read_at, created_at desc);
