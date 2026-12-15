# Nimbus · Enterprise Multi-Tenant SaaS Platform

A Java 21 / Spring Boot 4 subscription and revenue-operations platform with a React/TypeScript console. Built as a professional portfolio project: tenant-scoped persistence, secure sessions, team permissions, customer subscriptions, invoices, business analytics, auditable billing, and reproducible Docker development.

**Verification:** results of the latest full local run, including tests, security scans and known limits, are in the [audit report](FINAL_AUDIT_REPORT.md). Run the same checks yourself with `bash scripts/verify-release.sh`.

![Nimbus dashboard](docs/screenshots/dashboard-light.png)

## Run the complete application

Requirements: Docker Engine/Desktop with Compose, at least 6 GB of memory available to Docker, and internet access for first image/dependency downloads. Java and Node are only needed for source development and tests.

```bash
# From the repository root
bash scripts/bootstrap-env.sh
docker compose up -d --build --wait
```

On installations with a standalone Compose binary, replace `docker compose` with `docker-compose`. Local ports are intentionally separate from other portfolio projects.

| Service | URL |
| --- | --- |
| Application | http://localhost:8180 |
| REST API | http://localhost:8181/api |
| Swagger UI | http://localhost:8181/swagger-ui/index.html |
| OpenAPI JSON | http://localhost:8181/v3/api-docs |
| Readiness | http://localhost:8181/actuator/health/readiness |
| Local invitation mail inbox | http://localhost:8125 |
| PostgreSQL | localhost:5434 |
| Redis | localhost:6381 |

Stop with `docker compose stop`; start again with `docker compose up -d --wait`. **Do not use `down -v` to retain your data.** PostgreSQL and Redis use named volumes. The bootstrap script preserves an existing `.env`; never regenerate it against an existing database without coordinating password changes.

## Demo accounts

All seeded demo accounts use **`Nimbus-demo-2026!`**. These are intentionally public, local-only portfolio credentials, not production secrets. In production mode the API rejects this password and refuses to start if demo seeding is on or the database contains demo data.

| Account | Role / workspace |
| --- | --- |
| owner@lumen.example | Owner · Lumen Health |
| admin@lumen.example | Admin · Lumen Health |
| member@lumen.example | Member · Lumen Health |
| viewer@lumen.example | Viewer · Lumen Health |
| owner@brightpath.example | Owner · a separate tenant |
| superadmin@nimbus.dev | Platform super admin |

Compose builds the login screen with demo account selection when DEMO_SEED=true. Rebuild the web image after changing that flag. The standalone production Docker build hides these accounts. Registration creates an independent organization with a 14-day trial. Demo data represents fictional businesses and is prominently labeled. Analytics are calculated from actual PostgreSQL customer, subscription, and invoice records—not hardcoded dashboard numbers.

## Capabilities

- Organization-scoped customers, subscriptions, invoices, analytics, audit records, and notifications.
- Registration/login, BCrypt password hashing, short-lived JWTs, HttpOnly refresh cookies, rotation/reuse handling, password changes, and organization switching.
- Owner/admin/member/viewer permissions, invitations with expiring hashed tokens, role updates, member removal, owner safeguards, and local email delivery through Mailpit.
- Customer CRUD, server-side search/filter/sort/pagination, subscription status changes, and invoice creation/payment/voiding.
- MRR/ARR, customer movement/churn, collections, overdue receivables, plan utilization, and platform-level tenant oversight.
- Subscription checkout, billing invoices, signed webhook processing, event-id idempotency, cancellation and resumption.
- Responsive navigation, light/dark/system themes, accessible Radix/shadcn components, chart table alternatives, loading/error/empty states, and notifications.

## Billing modes and boundaries

**Local demo:** leave Stripe variables blank. Checkout simulates payments locally and sends signed Stripe-format events through the webhook verification pipeline. No card is charged and no Stripe service is called. Customer invoice “mark paid” is a manual accounting action, not card processing.

**Stripe test integration:** configure `STRIPE_SECRET_KEY=sk_test_…`, the endpoint's `STRIPE_WEBHOOK_SECRET`, and test recurring Price IDs in `STRIPE_PRICE_STARTER`, `STRIPE_PRICE_GROWTH`, and `STRIPE_PRICE_ENTERPRISE`. Deliver events to `/api/webhooks/stripe`. Supported event types and replay behavior are documented in [API](docs/API.md). Never use live keys for this project.

Real Stripe-hosted checkout cannot be certified without user-supplied test account credentials and an accessible webhook endpoint. Automated tests verify locally signed events and simulated checkout; this distinction is preserved in the audit report.

## Source development

```bash
# Data services
bash scripts/bootstrap-env.sh
docker compose up -d postgres redis mailpit

# Terminal 1: Java 21 + Maven on PATH
bash scripts/run-api-local.sh

# Terminal 2: Node 22+ / npm
cd frontend
npm ci
npm run dev
```

Vite uses http://localhost:5180 and proxies the API to :8181. Stop the Compose API/web before running source servers on conflicting ports. On macOS with Homebrew Java 21, `JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home` selects the required JDK without editing your shell profile.

## Verification

`bash scripts/verify-release.sh` runs everything below plus secret, JAR and image scans. It needs Java 21, Maven, Node 22+, Terraform, actionlint, Gitleaks and Trivy. See [local verification](docs/LOCAL_VERIFICATION.md).

```bash
bash scripts/test-backend.sh            # JUnit/Mockito + real PostgreSQL/Redis Testcontainers + JaCoCo
cd frontend
npm test
npm run lint
npm run build
npm audit --audit-level=high
npx playwright install chromium
E2E_BASE_URL=http://localhost:8180 SCREENSHOTS=1 npm run test:e2e
cd ..
node scripts/verify-persistence.mjs      # restarts Nimbus services; retains volumes
terraform -chdir=infra init -backend=false
terraform -chdir=infra validate
```

See [FINAL_AUDIT_REPORT](FINAL_AUDIT_REPORT.md) for actual executed results, defects, scan findings, and remaining limitations. Tests do not substitute for a production penetration test or real AWS/Stripe deployment verification.

## Architecture and deployment

- [Architecture, tenant model, and ER diagram](docs/ARCHITECTURE.md)
- [API contracts and security](docs/API.md)
- [AWS/Terraform deployment guide](infra/README.md)
- [Dependency findings and fixes](docs/DEPENDENCY_FINDINGS.md)
- [Third-party licenses and notices](docs/THIRD_PARTY.md)
- [Portfolio copy](docs/PORTFOLIO.md)
- [Screenshot gallery](docs/SCREENSHOTS.md)

The source lives in `backend/` and `frontend/`; `docker/` holds the patched PostgreSQL and Redis images. The root Docker Compose and GitHub Actions configurations target only the current implementation.

CI executes unit/integration tests, frontend checks, browser workflows, container scans, and Terraform validation. AWS deployment is a separate manually triggered workflow using the `production` environment. Configure required reviewers before enabling it. Nothing is pushed or provisioned automatically by local development.

## License

[MIT](LICENSE), Copyright (c) 2026 Rehan Amin. Third-party components keep their own licenses; see [third-party software](docs/THIRD_PARTY.md).
