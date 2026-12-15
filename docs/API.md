# API and security contracts

Live schema: [OpenAPI JSON](http://localhost:8181/v3/api-docs). Interactive documentation: [Swagger UI](http://localhost:8181/swagger-ui/index.html). The generated schema is authoritative for DTO constraints and response models.

## Main routes

| Area | Methods and routes |
| --- | --- |
| Sessions | POST `/api/auth/register`, `/login`, `/refresh`, `/logout`, `/switch`, `/password`; GET `/api/auth/me` |
| Profile | PUT `/api/account/profile` |
| Organization | GET/PUT/DELETE `/api/organization` |
| Team | GET `/api/team/members`; PATCH/DELETE `/api/team/members/{id}`; POST `/api/team/leave` |
| Invitations | GET/POST `/api/team/invitations`; POST `/{id}/resend`; DELETE `/{id}`; GET `/api/invitations/{token}`; POST `/{token}/accept` |
| Customers | GET/POST `/api/customers`; GET/PUT/DELETE `/api/customers/{id}` |
| Customer subscriptions | GET/POST `/api/subscriptions`; PATCH `/api/subscriptions/{id}` |
| Customer invoices | GET/POST `/api/invoices`; POST `/api/invoices/{id}/pay`, `/{id}/void` |
| Analytics | GET `/api/analytics/overview?months=12` |
| Workspace activity | GET `/api/audit`, `/api/notifications`, `/api/notifications/unread-count`; POST `/api/notifications/{id}/read`, `/read-all` |
| Nimbus billing | GET `/api/plans`, `/api/billing`, `/api/billing/usage`; POST `/api/billing/checkout`, `/cancel`, `/resume` |
| Webhooks | POST `/api/webhooks/stripe` (raw body + `Stripe-Signature`) |
| Platform administration | `/api/admin/**` (super admin only; see OpenAPI for tenant management endpoints) |

List endpoints accept bounded `page`/`size` parameters plus allowlisted sorts and search/filter fields. Page indices are zero-based. Tenant identity comes from the authenticated session, not a request-controlled organization header. Cross-tenant resource identifiers are rejected without disclosing their content.

## Example

```bash
jar=$(mktemp)
trap 'rm -f "$jar"' EXIT
curl -i -c "$jar" http://localhost:8181/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"owner@lumen.example","password":"Nimbus-demo-2026!"}'

# Use the returned accessToken in Authorization: Bearer <token>.
curl -i -b "$jar" -c "$jar" -X POST http://localhost:8181/api/auth/refresh \
  -H 'X-Requested-With: fetch'
```

Refresh and logout send the HttpOnly cookie and X-Requested-With header. Omit the bearer token on those requests so an expired access token cannot block cookie rotation or revocation. Refresh returns 204 with no body when there is no refresh cookie, and 401 when the cookie is invalid or expired.

Passwords need 12 to 72 characters with letters plus numbers or symbols. The published demo password is refused for new accounts and password changes, and never signs in when `APP_ENV=production`.

Access tokens expire after 15 minutes by default. Refresh tokens are opaque random values stored hashed in PostgreSQL and rotated on refresh. Tokens and cookies are secrets; avoid committing curl cookie jars. Changes to account and role state take effect through live request checks.

Errors use Problem Details with a safe `detail`, optional validation `errors`, code, and request ID. Typical statuses: 400 validation or weak password, 401 missing/expired session, 403 insufficient role, 404 missing/scoped-out resource, 409 state conflict, 429 rate/quota limit, 503 unconfigured integration.

## Stripe webhook verification

Events are verified against the raw body using the configured signing secret and timestamp tolerance before parsing or persistence. The `stripe_events` primary key prevents duplicate event application; event registration and business writes share a transaction so failed handling can be retried.

Handled events include `checkout.session.completed`, `checkout.session.async_payment_succeeded`, `invoice.paid`, `invoice.payment_failed`, `customer.subscription.updated`, `customer.subscription.deleted`. Demo checkout signs equivalent local events with a separate local demo secret. Live-mode events are not used for this portfolio.

Choosing the same plan while a checkout is open resumes the existing session. Choosing a different plan expires the open checkout and starts a new one. If a Stripe checkout is pending but Stripe is no longer configured, the request returns 409. A signed checkout must match an open session, its organization and requested plan, and have a settled payment status.

### Integration verification boundary

Signature rejection, duplicate-event behavior, and demo subscription lifecycle are executable without contacting Stripe. Hosted Stripe test checkout and real delivery ordering require a test account/webhook configuration and are not represented as executed external payments.
