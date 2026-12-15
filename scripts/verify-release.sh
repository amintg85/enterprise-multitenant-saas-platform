#!/usr/bin/env bash
# Run locally from a terminal with Docker access. Never removes volumes or deploys.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p .local
out=$(mktemp -d "$PWD/.local/release.XXXXXX")
echo "Evidence directory: $out"
failures=0
check() {
  local name=$1
  shift
  printf '\n== %s ==\n' "$name"
  if "$@" 2>&1 | tee "$out/$name.log"; then
    echo "PASS $name" >> "$out/results.txt"
  else
    echo "FAIL $name" >> "$out/results.txt"
    failures=$((failures+1))
    return 1
  fi
}
if docker compose version >/dev/null 2>&1; then
  compose=(docker compose)
else
  compose=(docker-compose)
fi
# Keep the browser suite on the local simulator, even if a test key is in .env.
export STRIPE_SECRET_KEY='' STRIPE_WEBHOOK_SECRET='' STRIPE_ALLOW_LIVE_KEYS=false
export DEMO_SEED=true E2E_BASE_URL=http://localhost:8180 AUDIT_BASE_URL=http://localhost:8180
bash scripts/bootstrap-env.sh
check compose-config "${compose[@]}" config -q
check docker docker version
if [[ $(docker context show) == colima && -z "${DOCKER_HOST:-}" ]]; then
  export DOCKER_HOST="$(docker context inspect colima --format '{{.Endpoints.docker.Host}}')"
  export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
fi
check actions actionlint .github/workflows/*.yml || :
check terraform-format terraform -chdir=infra fmt -check -recursive || :
if check terraform-init terraform -chdir=infra init -backend=false -input=false -lockfile=readonly; then
  check terraform-validate terraform -chdir=infra validate || :
fi
check secrets gitleaks dir . --redact || :
if check backend bash scripts/test-backend.sh -U -Djacoco.append=false; then
  mkdir "$out/api"
  cp backend/target/nimbus-api.jar "$out/api/"
  check api-jar trivy rootfs --scanners vuln --exit-code 1 --severity HIGH,CRITICAL "$out/api" || :
fi
if check frontend-install npm --prefix frontend ci --no-audit; then
  check frontend-tests npm --prefix frontend test || :
  check lint npm --prefix frontend run lint || :
  check web-build npm --prefix frontend run build || :
  check npm-audit npm --prefix frontend audit --audit-level=high || :
else
  echo "Frontend installation failed. Browser checks cannot run."
  exit 1
fi
check stack "${compose[@]}" up -d --build --wait
check services "${compose[@]}" ps
check readiness curl -fsS http://localhost:8181/actuator/health/readiness
check dependencies node -e 'fetch("http://localhost:8180/api/health").then(r=>r.json()).then(h=>{console.log(h);if(h.status!=="ok"||h.database!=="up"||h.redis!=="up")process.exit(1)})'
check postgres "${compose[@]}" exec -T postgres psql -v ON_ERROR_STOP=1 -U nimbus -d nimbus -c 'select version()'
check redis "${compose[@]}" exec -T redis sh -ec 'export REDISCLI_AUTH="$REDIS_PASSWORD"; redis-cli ping | grep -x PONG; redis-cli info server | grep redis_version'
check flyway "${compose[@]}" exec -T postgres psql -v ON_ERROR_STOP=1 -U nimbus -d nimbus <<'SQL'
select version, description, success from flyway_schema_history order by installed_rank;
do $$
begin
  if exists (select from flyway_schema_history where not success)
      or (select count(distinct version) from flyway_schema_history where success and version in ('1','2','3')) <> 3 then
    raise exception 'Missing or unsuccessful Flyway migration';
  end if;
end $$;
SQL
for service in api web postgres redis mailpit; do
  image=$(docker inspect --format '{{.Image}}' "$("${compose[@]}" ps -q "$service")")
  check "scan-$service" trivy image --image-src docker --scanners vuln,secret --exit-code 1 --severity HIGH,CRITICAL "$image" || :
done
if check chromium frontend/node_modules/.bin/playwright install chromium; then
  mkdir "$out/screenshots"
  if check browser env SCREENSHOTS=1 SCREENSHOT_DIR="$out/screenshots" npm --prefix frontend run test:e2e; then
    test "$(find "$out/screenshots" -name '*.png' | wc -l)" -eq 13
    cp "$out/screenshots/"*.png docs/screenshots/
  fi
fi
check persistence node scripts/verify-persistence.mjs || :
cat "$out/results.txt"
exit "$failures"
