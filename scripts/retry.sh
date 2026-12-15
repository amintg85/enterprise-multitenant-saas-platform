#!/usr/bin/env bash
# Runs a command up to three times with a pause, for package registries that rate-limit shared CI runners.
set -uo pipefail
for attempt in 1 2 3; do
  "$@" && exit 0
  status=$?
  echo "Attempt $attempt failed with exit code $status: $*" >&2
  [[ $attempt -lt 3 ]] && sleep $((attempt * 60))
done
exit "$status"
