#!/usr/bin/env bash
# Runs the API from source against the Docker data services (docker-compose up -d postgres redis mailpit).
set -euo pipefail
cd "$(dirname "$0")/.."
set -a; source .env; set +a
export SPRING_PROFILES_ACTIVE=local
export DATABASE_PASSWORD="$POSTGRES_PASSWORD"
if [[ -z "${JAVA_HOME:-}" && -x /opt/homebrew/opt/openjdk@21/bin/java ]]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@21
fi
cd backend && exec mvn -q -B spring-boot:run
