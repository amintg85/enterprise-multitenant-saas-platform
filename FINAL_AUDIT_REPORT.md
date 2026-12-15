# Nimbus final audit

December 15, 2026 · local verification of the source in this repository

**Result:** all 29 checks in `scripts/verify-release.sh` pass. Trivy reports no high or critical vulnerabilities in the API JAR or any of the five runtime images. Hosted Stripe checkout and AWS deployment have not been tested.

## Verification results

| Check | Result |
| --- | --- |
| Backend (JUnit, Mockito, Testcontainers with PostgreSQL and Redis) | 59 of 59 passed |
| Backend coverage (JaCoCo) | 85.9% of lines (2,181/2,539), 64.0% of branches (678/1,060) |
| Frontend unit and component tests (Vitest) | 28 of 28 passed |
| Frontend lint and production build | Passed, with five Fast Refresh lint warnings |
| Browser tests (Playwright, Chromium) | 27 of 27 passed, including 4 screenshot captures |
| Docker Compose stack | All five services running; API health reports the database and Redis up |
| Database migrations | Flyway V1 to V3 applied successfully |
| Persistence | Data kept after restarting PostgreSQL, Redis, API and web |
| Clean install | New stack with empty volumes started; 23 workflow tests and 4 captures passed |
| Terraform | Formatting, init without a backend, and validation passed. No plan or apply was run |
| GitHub Actions | Both workflows pass actionlint. See the repository's Actions tab for hosted CI runs |

## Security scans

| Scan | Result |
| --- | --- |
| API JAR (Trivy, high and critical) | 0 |
| API, web, PostgreSQL, Redis and Mailpit images (Trivy, high and critical, plus secrets) | 0 in each |
| npm audit, high and above | Passed |
| Gitleaks | No leaks found |

The earlier build had 16 high and critical Java findings. Two of them, in Spring MVC, had no open-source fix in the Spring 6.2 line, so the API moved from Spring Boot 3.5.16 to 4.1.3. Nothing is suppressed. See [dependency findings](docs/DEPENDENCY_FINDINGS.md). Scans reflect advisory data on the date above, and lower severities are not part of the release gate.

Manual checks against the running API covered 13 cross-tenant requests (all returned 404), the role matrix, a forged organization claim and an unsigned token (both rejected with 401).

## Demo credentials in production

The demo password is public, so production mode was tested with the real API container:

| Situation with `APP_ENV=production` | Result |
| --- | --- |
| Empty database | Starts; all six documented demo accounts are rejected with 401 |
| Demo seeding switched on | Refuses to start |
| Database previously seeded in demo mode | Refuses to start |

The default web image contains no demo account names or password.

## Defects fixed in this audit

- **Demo accounts:** a database seeded in demo mode and later used in production kept working demo sign-ins, including the platform administrator. Production now refuses such a database and the published password.

- **Command palette:** opening it with ⌘K crashed the page.
- **Deep links:** signing in lost the page the user had asked for.
- **Sessions:** a temporary network or server error during token refresh signed the user out. Only a rejected session does so now.
- **Signed-out visitors:** the refresh endpoint returned 401 and logged a console error on every visit. It now returns 204.
- **Billing:** an abandoned checkout blocked choosing a different plan. A new choice now replaces it.
- **Webhooks:** JSON null values are handled explicitly after the Jackson 3 migration.
- **Interface:** page titles, notification badge position, card alignment, chart margins and KPI labels.
- **Containers:** all five images had high or critical findings and were updated or rebuilt.
- **CI:** actions are updated and pinned to commit SHAs.

## Licensing

The source is released under the [MIT License](LICENSE). The [third-party review](docs/THIRD_PARTY.md) found no conflicts, and required notices are included.

## Known limits

- Demo checkout is a local simulation using signed Stripe-format events. Hosted Stripe checkout, real webhook delivery and event ordering need a Stripe test account.
- The AWS configuration has never been applied. DNS, certificate, SMTP, ECR, OIDC and state storage need setup first.
- Tenant isolation is enforced in the API and ORM. PostgreSQL row-level security is not enabled.
- OpenAPI and Swagger pages are public in every mode, including production. Disable or restrict them before a real deployment if that is not wanted.
- Browser tests run in Chromium only.
- This is not a penetration test, a complete OWASP assessment or a load test.

## Run it locally

See the [README](README.md) for setup, URLs and demo accounts, and the [screenshot gallery](docs/SCREENSHOTS.md) for the interface.
