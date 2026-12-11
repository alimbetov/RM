#!/usr/bin/env bash
# Dependency/compile/package preflight only; never runs the qualification tests.
set -euo pipefail
: "${RUNNER_TEMP:?RUNNER_TEMP is required}"
# Use the normal Maven lifecycle without forcing an unrelated clean-plugin download.
# The project uses Maven's standard target directory.
case "${1:-test-compile}" in
  test-compile) goals=(test-compile) ;;
  skip-tests) goals=(-DskipTests test) ;;
  verify-skip-tests) goals=(-DskipTests verify) ;;
  # The effective Spring Boot parent currently uses Surefire 3.5.6.
  # Pin and warm the exact child-JVM classpath goal as well as the lazy provider.
  # The classpath is runner-local diagnostic output, never reused as evidence.
  verify-test-runtime) goals=(-DskipTests verify org.apache.maven.plugins:maven-dependency-plugin:3.9.0:get -Dartifact=org.apache.maven.surefire:surefire-junit-platform:3.5.6 -Dtransitive=true org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile="$RUNNER_TEMP/rm-maven-runtime-classpath.txt") ;;
  *) echo "Unknown preflight mode: $1" >&2; exit 2 ;;
esac
if [[ "$#" -gt 1 || ! -f pom.xml ]]; then
  echo "Run preflight from the Maven project root" >&2
  exit 2
fi
for attempt in 1 2 3 4 5 6; do
  rm -rf -- target
  update=()
  if [[ "$attempt" != 1 ]]; then update=(-U); fi
  log="$RUNNER_TEMP/rm-maven-preflight-$attempt.log"
  if mvn -B -ntp "${update[@]}" "${goals[@]}" >"$log" 2>&1; then
    cat "$log"
    exit 0
  else
    rc=$?
    cat "$log"
    if [[ "$attempt" == 6 ]] || ! grep -Eiq 'Could not transfer artifact.*from/to central.*(status code: (429|502|503|504)|Too Many Requests \(429\)|Connection (reset|timed out)|Read timed out)' "$log"; then
      exit "$rc"
    fi
    base=$((30 * (1 << (attempt - 1))))
    if (( base > 120 )); then base=120; fi
    delay=$((base + RANDOM % 16))
    echo "::warning::Maven Central transient transfer failure; retrying dependency preflight only in ${delay}s (attempt $attempt/6)"
    sleep "$delay"
  fi
done
