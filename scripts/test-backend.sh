#!/usr/bin/env bash
# Runs backend unit + integration tests (Testcontainers needs a Docker daemon; Colima is detected automatically).
set -euo pipefail
cd "$(dirname "$0")/../backend"
if [[ -z "${JAVA_HOME:-}" && -x /opt/homebrew/opt/openjdk@21/bin/java ]]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@21
fi
if [[ -z "${DOCKER_HOST:-}" && -S "$HOME/.colima/default/docker.sock" ]]; then
  export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
  export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
fi
exec mvn -B verify "$@"
