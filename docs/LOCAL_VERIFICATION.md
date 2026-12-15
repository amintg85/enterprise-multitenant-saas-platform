# Local release verification

Run these commands in a terminal from the repository root. The examples use macOS with Colima; on Docker Desktop, skip the Colima and `DOCKER_HOST` lines.

## Full local run

Use the existing Colima installation, Java 21, Maven, Node 22+, npm, Terraform, actionlint, Gitleaks and Trivy. The first successful run needs internet access. Use the default Colima instance with the existing Nimbus volumes. Do not switch Docker contexts to a different database.

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
colima status || colima start
export DOCKER_HOST="$(docker context inspect colima --format '{{.Endpoints.docker.Host}}')"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
docker version && bash scripts/verify-release.sh
```

The runner builds the API, runs unit and Testcontainers suites, checks Terraform without remote state, checks the frontend and launches the demo stack. It checks the database, Redis, Flyway V1–V3 and API health, scans all five images, runs Chromium and restarts the local services for a persistence check. It never deletes volumes. The browser suite creates demo records and briefly suspends the seeded Quill tenant. Use a local demo database only. The script explicitly sets simulated billing for this run and does not edit an existing .env.

Logs go to a new ignored `.local/release.*` folder. Check the exit status and the last log if a required step stops the run. Review the Playwright report with `cd frontend && npx playwright show-report`. The runner copies the 13 portfolio PNGs into docs/screenshots only after the full browser suite succeeds. Check each screenshot visually before publishing. Keep traces and logs private.

## Focused retries

After the full run, use the same Terminal session for individual checks. Replace `docker-compose` with `docker compose` if you use the plugin.

```bash
bash scripts/test-backend.sh -U -Djacoco.append=false
docker-compose ps
curl -fsS http://localhost:8181/actuator/health/readiness
curl -fsS http://localhost:8180/api/health
docker-compose exec -T postgres psql -U nimbus -d nimbus -c 'select version, description, success from flyway_schema_history order by installed_rank'
docker-compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli ping'
terraform -chdir=infra init -backend=false -input=false -lockfile=readonly
terraform -chdir=infra validate
(cd frontend && npx playwright install chromium && E2E_BASE_URL=http://localhost:8180 SCREENSHOTS=1 npm run test:e2e)
```

## Separate Stripe sandbox run

The simulator never verifies hosted checkout. Use an authenticated [Stripe CLI](https://docs.stripe.com/webhooks) in a sandbox, with three recurring test prices from that same sandbox. Do not use live mode. Finish the demo checks first.

Terminal 1

```bash
stripe listen --events checkout.session.completed,checkout.session.async_payment_succeeded,invoice.paid,invoice.payment_failed,customer.subscription.updated,customer.subscription.deleted --forward-to http://localhost:8181/api/webhooks/stripe
```

Terminal 2, using the Mac's default zsh. Enter only sandbox values at the prompts. The signing secret comes from the running listener. The subshell keeps credentials out of the parent shell and the repository.

```zsh
(
  read -rs 'STRIPE_SECRET_KEY?Sandbox key (sk_test_...): '; echo
  read -rs 'STRIPE_WEBHOOK_SECRET?Listener signing secret (whsec_...): '; echo
  read 'STRIPE_PRICE_STARTER?Starter price ID: '
  read 'STRIPE_PRICE_GROWTH?Growth price ID: '
  read 'STRIPE_PRICE_ENTERPRISE?Enterprise price ID: '
  [[ $STRIPE_SECRET_KEY == sk_test_?* && $STRIPE_WEBHOOK_SECRET == whsec_?* ]] || exit 1
  for price in "$STRIPE_PRICE_STARTER" "$STRIPE_PRICE_GROWTH" "$STRIPE_PRICE_ENTERPRISE"; do
    [[ $price == price_?* ]] || exit 1
  done
  export STRIPE_SECRET_KEY STRIPE_WEBHOOK_SECRET STRIPE_PRICE_STARTER STRIPE_PRICE_GROWTH STRIPE_PRICE_ENTERPRISE
  docker-compose up -d --wait api web
)
```

Register a fresh organization at http://localhost:8180/register. Seeded demo tenants cannot start hosted checkout. Choose Growth in Billing, use [Stripe test payment details](https://docs.stripe.com/testing), and inspect the CLI delivery results. Verify the subscription and invoice after refreshing. Schedule cancellation, confirm the signed update, then undo cancellation. Record any out-of-order or missing events. Do not publish any keys or customer information.

Stop the listener with Ctrl+C and restore the demo API from the same project directory.

```bash
STRIPE_SECRET_KEY='' STRIPE_WEBHOOK_SECRET='' docker-compose up -d --wait api web
```
