#!/usr/bin/env bash
# Dependency/compile preflight only; never runs the qualification tests.
set -euo pipefail
: "${RUNNER_TEMP:?RUNNER_TEMP is required}"
for attempt in 1 2 3 4; do
  log="$RUNNER_TEMP/rm-maven-preflight-$attempt.log"
  if mvn -B -ntp -U clean test-compile >"$log" 2>&1; then
    cat "$log"
    exit 0
  else
    rc=$?
    cat "$log"
    if [[ "$attempt" == 4 ]] || ! grep -Eq 'Could not transfer artifact.*from/to central.*(status code: 429|Too Many Requests \(429\))' "$log"; then
      exit "$rc"
    fi
    delay=$((30 * (1 << (attempt - 1)) + RANDOM % 16))
    echo "::warning::Maven Central HTTP 429; retrying dependency preflight only in ${delay}s (attempt $attempt/4)"
    sleep "$delay"
  fi
done
