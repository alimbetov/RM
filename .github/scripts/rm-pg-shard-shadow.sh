#!/usr/bin/env bash
# Isolated PostgreSQL 17 whole-suite shard; diagnostic only.
# Reviewed source: 3012b27bc5aa2a351347c608204558f99aa7caee, kms-r1-qualification.yml postgres-integration
# and rm-qr07-r0-pg.yml qr07-full-postgresql-regression.
set -euo pipefail
export PYTHONDONTWRITEBYTECODE=1
[[ "${RM_CI_SHADOW:-}" == 1 ]] || { echo 'Explicit RM_CI_SHADOW=1 required' >&2; exit 2; }
: "${GITHUB_SHA:?exact checked-out SHA required}" "${RUNNER_TEMP:?temporary directory required}" "${PG_SERVICE_ID:?dedicated disposable PG container required}"
[[ "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]] || { echo 'Exact SHA checkout required' >&2; exit 2; }
dirty="$(git status --porcelain)"
if [[ -n "$dirty" ]]; then
  printf 'Clean exact-SHA checkout required; dirty paths:\n%s\n' "$dirty" >&2
  exit 2
fi
[[ "${RM_TEST_DB_URL:-}" == jdbc:postgresql://localhost:5432/rm_test && "${RM_TEST_DB_USERNAME:-}" == rm && "${RM_TEST_DB_PASSWORD:-}" == rm_ci_only ]] || { echo 'Only dedicated local rm_test CI database allowed' >&2; exit 2; }
[[ "$(docker inspect -f '{{.Config.Image}}' "$PG_SERVICE_ID")" == postgres:17 ]] || { echo 'Expected disposable postgres:17 container' >&2; exit 2; }
docker port "$PG_SERVICE_ID" 5432/tcp | grep -Eq ':5432$'
docker exec "$PG_SERVICE_ID" psql -v ON_ERROR_STOP=1 -U rm -d rm_test -Atc "SELECT current_database() || ':' || current_user" | grep -Fx 'rm_test:rm'
# Require clean database before any mutating test. Never run against a populated/live DB.
[[ "$(docker exec "$PG_SERVICE_ID" psql -v ON_ERROR_STOP=1 -U rm -d rm_test -Atc "SELECT count(*) FROM pg_tables WHERE schemaname NOT IN ('pg_catalog','information_schema')")" == 0 ]] || { echo 'Nonempty database refused' >&2; exit 2; }
: "${RM_KMS_ROOT_KEY_BASE64:?synthetic CI key required}" "${RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64:?synthetic CI key required}" "${RM_IAM_EMAIL_LOOKUP_KEY_BASE64:?synthetic CI key required}"
: "${SHARD_ID:?explicit shard identity required}"
selection="$(python3 .github/scripts/rm_ci_pg_shard.py select "$SHARD_ID")"
export SPRING_PROFILES_ACTIVE=test
export SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=4 SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=1
export JAVA_TOOL_OPTIONS='-Dspring.test.context.cache.maxSize=4'
bash .github/scripts/test-rm-maven-preflight.sh
bash .github/scripts/rm-maven-preflight.sh verify-test-runtime
# One full Maven verify execution, with the existing Domain classpath retry contract.
(
# Generic PG qualification runs the dedicated QR-06B multi-JVM
# scenarios too. Supply the same real dependency classpath instead
# of skipping or silently downgrading those process tests.
# Retry dependency resolution only on Maven Central rate limiting.
# Never retry the qualification tests or suppress their failure.
for attempt in 1 2 3; do
  log="$RUNNER_TEMP/qr06b-classpath-attempt-$attempt.log"
  rm -f "$RUNNER_TEMP/qr06b-classpath.txt"
  if mvn -B -ntp -U org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile="$RUNNER_TEMP/qr06b-classpath.txt" >"$log" 2>&1; then
    cat "$log"
    test -s "$RUNNER_TEMP/qr06b-classpath.txt"
    break
  else
    rc=$?
    cat "$log"
    if [[ "$attempt" == 3 ]] || ! grep -Eq 'status code: 429|Too Many Requests \(429\)' "$log"; then
      exit "$rc"
    fi
    sleep "$((attempt * 30))"
  fi
done
export RM_QR06B_JAVA_CLASSPATH="$PWD/target/test-classes:$PWD/target/classes:$(cat "$RUNNER_TEMP/qr06b-classpath.txt")"
rm -rf -- target
mvn -B -ntp "-Dtest=$selection" -Dsurefire.failIfNoSpecifiedTests=true verify
) 2>&1 | tee "$RUNNER_TEMP/rm-unified-pg-shadow.log"
mkdir -p target/qr07-full-pg
cp "$RUNNER_TEMP/rm-unified-pg-shadow.log" target/qr07-full-pg/console.log
printf '%s\n' "$GITHUB_SHA" > target/qr07-full-pg/exact-sha.txt
docker cp docs/operations/RM-FINAL-SEC-GATE-DB-ROLE-QUALIFICATION.sql "${PG_SERVICE_ID}:/tmp/rm-role-gate.sql"
docker exec "${PG_SERVICE_ID}" psql -v ON_ERROR_STOP=1 -U rm -d rm_test -f /tmp/rm-role-gate.sql 2>&1 | tee target/rm-pg-shard-role.log
printf '%s\n' RM_SHARD_SQL_ROLE_GATE_PASS >> target/rm-pg-shard-role.log
test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
python3 .github/scripts/rm_ci_pg_shard.py seal "$SHARD_ID"
