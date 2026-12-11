#!/usr/bin/env bash
# Isolated two-start TLS ingress qualification. Requires a locally built executable RM jar.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
jar=$(realpath "${1:?Usage: bash scripts/qualification/run_rm_hostname_migration.sh target/rm-0.0.1-SNAPSHOT.jar}")
test -f "$jar"
mode="${2:-h2}"
case "$mode" in
  h2) profile=dev; runtime_env=(); probe_args=(); management_args=(); oidc_args=(); oidc_java=() ;;
  ci-postgres-rustfs)
    # Fixed disposable CI infrastructure only. No external DB/endpoint override.
    test "${GITHUB_ACTIONS:-}" = true
    test "${RM_TEST_DB_URL:-}" = jdbc:postgresql://localhost:5432/rm_test
    test "${RM_RUSTFS_E2E_ENDPOINT:-}" = http://127.0.0.1:9000
    test "$(git -C "$root" rev-parse HEAD)" = "${GITHUB_SHA:?Exact SHA required}"
    test -f "$root/target/rm-url-migration-fixture.json"
    test -f "$root/target/rm-url-native-credentials.json"
    test -f "$root/target/rm-url-management-fixture.json"
    test -f "$root/target/rm-url-oidc-credentials.json"
    test -f "$root/target/rm-url-oidc-jwks.json"
    command -v psql >/dev/null
    profile=test
    management_args=(--rm.security.native.management-http-qualification-enabled=true
      --rm.reporting.management.qualification-enabled=true --rm.evt.management.qualification-enabled=true)
    runtime_env=(RM_TEST_DB_URL=jdbc:postgresql://localhost:5432/rm_test RM_TEST_DB_USERNAME=rm RM_TEST_DB_PASSWORD=rm_ci_only
      RM_FILES_RUSTFS_ENABLED=true RM_FILES_RUSTFS_ENDPOINT=http://127.0.0.1:9000
      RM_FILES_RUSTFS_BUCKET=rm-files-e2e RM_FILES_RUSTFS_ACCESS_KEY=rm-rustfs-ci RM_FILES_RUSTFS_SECRET_KEY=rm-rustfs-ci-only-secret
      RM_FILES_CLAMAV_ENABLED=true RM_FILES_CLAMAV_HOST=127.0.0.1 RM_FILES_CLAMAV_PORT=3310)
    probe_args=(--fixture "$root/target/rm-url-migration-fixture.json" --sha "$GITHUB_SHA") ;;
  *) echo "Unsupported qualification mode"; exit 2 ;;
esac
for cmd in java python3 nginx openssl curl sha256sum; do command -v "$cmd" >/dev/null; done
jar_digest=$(sha256sum "$jar" | cut -d ' ' -f1)
work=$(mktemp -d)
mkdir -p "$work"/{client,proxy,fastcgi,uwsgi,scgi}
app_pid=
proxy_pid=
cleanup() {
  if [ -n "$app_pid" ]; then kill "$app_pid" 2>/dev/null || true; wait "$app_pid" 2>/dev/null || true; fi
  if [ -n "$proxy_pid" ]; then kill "$proxy_pid" 2>/dev/null || true; wait "$proxy_pid" 2>/dev/null || true; fi
  if [ "$mode" = ci-postgres-rustfs ]; then rm -f "$root/target/rm-url-native-credentials.json" "$root/target/rm-url-oidc-credentials.json" "$root/target/rm-url-oidc-jwks.json"; fi
  rm -rf "$work"
}
trap cleanup EXIT
# Dedicated loopback ports; fail rather than reuse a pre-existing server.
read -r backend ingress < <(python3 - <<'PY'
import socket
with socket.socket() as a, socket.socket() as b:
    a.bind(("127.0.0.1", 0))
    b.bind(("127.0.0.1", 0))
    print(a.getsockname()[1], b.getsockname()[1])
PY
)
old=rm-old.example.test
new=rm-new.example.test
openssl req -x509 -nodes -newkey rsa:2048 -days 1 -keyout "$work/key.pem" -out "$work/cert.pem" \
  -subj "/CN=$old" -addext "subjectAltName=DNS:$old,DNS:$new,IP:127.0.0.1" >/dev/null 2>&1
if [ "$mode" = ci-postgres-rustfs ]; then
  cp "$root/target/rm-url-oidc-jwks.json" "$work/oidc-jwks.json"
  keytool -importcert -noprompt -alias rm-ci-jwks -file "$work/cert.pem" \
    -keystore "$work/jwks-trust.p12" -storetype PKCS12 -storepass rm-ci-trust >/dev/null 2>&1
  oidc_java=(-Djavax.net.ssl.trustStore="$work/jwks-trust.p12" -Djavax.net.ssl.trustStorePassword=rm-ci-trust)
  oidc_args=(--rm.security.oidc.enabled=true --rm.security.binary.qualification-enabled=true
    --rm.security.oidc.issuer=https://issuer.rm.example.test/realms/rm
    --rm.security.oidc.audience=rm-api --rm.security.oidc.jwk-set-uri="https://127.0.0.1:$ingress/__rm_ci_jwks")
fi
cat > "$work/nginx.conf" <<EOF
pid $work/nginx.pid;
error_log $work/nginx-error.log;
events { worker_connections 64; }
http {
  access_log off;
  client_body_temp_path $work/client;
  proxy_temp_path $work/proxy;
  fastcgi_temp_path $work/fastcgi;
  uwsgi_temp_path $work/uwsgi;
  scgi_temp_path $work/scgi;
  server {
    listen 127.0.0.1:$ingress ssl;
    server_name $old $new;
    ssl_certificate $work/cert.pem;
    ssl_certificate_key $work/key.pem;
    proxy_set_header Host \$host;
    proxy_set_header Forwarded "";
    proxy_set_header X-Forwarded-Host \$host;
    proxy_set_header X-Forwarded-Proto https;
    proxy_set_header X-Forwarded-Port $ingress;
    proxy_set_header X-Forwarded-Prefix "";
    # Disposable test issuer public JWK, never forwarded to RM.
    location = /__rm_ci_jwks { default_type application/json; alias $work/oidc-jwks.json; }
    location /rm/ { proxy_pass http://127.0.0.1:$backend/; }
    location / { proxy_pass http://127.0.0.1:$backend; }
  }
}
EOF
nginx -t -e "$work/bootstrap.log" -p "$work" -c "$work/nginx.conf"
nginx -e "$work/bootstrap.log" -p "$work" -c "$work/nginx.conf" -g 'daemon off;' >"$work/proxy.log" 2>&1 &
proxy_pid=$!
start_app() {
  local host=$1 prefix=$2
  # Isolated environment; H2 default, or fixed disposable CI PostgreSQL/RustFS.
  (
    cd "$work"
    exec env -i PATH="$PATH" HOME="$work" \
      SPRING_PROFILES_ACTIVE="$profile" SERVER_PORT="$backend" SERVER_ADDRESS=127.0.0.1 \
      RM_HOSTNAME="$host" RM_URL_SCHEME=https RM_URL_PORT="$ingress" RM_CONTEXT_PATH="$prefix" \
      RM_URL_STRICT_DEPLOYMENT=true RM_SECURITY_NATIVE_QUALIFICATION_ENABLED=true \
      RM_SECURITY_OIDC_ENABLED=false RM_SECURITY_BINARY_QUALIFICATION_ENABLED=false \
      RM_SECURITY_PUBLIC_STOREFRONT_QUALIFICATION_ENABLED=true \
      RM_SECURITY_PUBLIC_COMMUNICATIONS_QUALIFICATION_ENABLED=false \
      RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA= \
      RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA= \
      RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE= \
      RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI= \
      RM_IAM_NATIVE_RATE_KEY_BASE64=BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU= \
      RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM= \
      RM_IAM_PHONE_LOOKUP_KEY_BASE64=BAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQ= \
      RM_KMS_ROTATION_ENABLED=false RM_KMS_MIGRATION_ENABLED=false RM_KMS_ROTATION_PREPARE_ENABLED=false \
      "${runtime_env[@]}" java "${oidc_java[@]}" -jar "$jar" "${management_args[@]}" "${oidc_args[@]}"
  ) >"$work/app.log" 2>&1 &
  app_pid=$!
  for n in $(seq 1 120); do
    kill -0 "$app_pid" 2>/dev/null || { echo "RM test application exited"; return 1; }
    if curl --noproxy '*' -fsS --max-time 2 "http://127.0.0.1:$backend/api/v1/health" >/dev/null 2>&1; then return 0; fi
    sleep 1
  done
  echo "RM test application readiness timeout"
  return 1
}
stop_app() { kill "$app_pid"; wait "$app_pid" || true; app_pid=; }
qualify() {
  local host=$1 prefix=$2 previous=$3 output=$4
  test "$(sha256sum "$jar" | cut -d ' ' -f1)" = "$jar_digest"
  start_app "$host" "$prefix"
  env -i PATH="$PATH" RM_HOSTNAME="$host" RM_URL_SCHEME=https RM_URL_PORT="$ingress" \
    RM_CONTEXT_PATH="$prefix" RM_URL_STRICT_DEPLOYMENT=true \
    python3 "$root/scripts/qualification/render_rm_openapi.py" --source "$root/docs/api" --output "$work/$output"
  local native_args=()
  if [ "$mode" = ci-postgres-rustfs ]; then
    native_args=(--native-credentials "$root/target/rm-url-native-credentials.json"
      --native-state "$work/native-state.json" --native-phase "${output%-contracts}"
      --management-fixture "$root/target/rm-url-management-fixture.json" --management-completion "$work/management-completion.json"
      --oidc-credentials "$root/target/rm-url-oidc-credentials.json")
  fi
  python3 "$root/scripts/qualification/probe_rm_hostname_migration.py" \
    --base "https://$host:$ingress$prefix" --previous-origin "https://$previous:$ingress" \
    --contracts "$work/$output" --ca-file "$work/cert.pem" --connect-ip 127.0.0.1 "${probe_args[@]}" "${native_args[@]}"
  stop_app
}
qualify "$old" "" "$new" old-contracts
if [ "$mode" = ci-postgres-rustfs ]; then
  # Explicit test-only one-job worker runs with the application stopped.
  # No scheduler or test route in the executable jar.
  (
    cd "$root"
    RM_URL_MANAGEMENT_SEED=true mvn -B -ntp \
      -Dtest=ManagementRuntimeInfrastructureFixtureTest#completeTlsRegisteredJobsPg \
      -Drm.management.runtime.state="$work/native-state.json" \
      -Drm.management.runtime.completion="$work/management-completion.json" test >"$work/management-worker.log" 2>&1
  ) || { echo "Management report worker qualification failed"; exit 1; }
  grep -q '^RM_MANAGEMENT_RUNTIME_REAL_REPORT_PUBLICATION_PASS$' "$work/management-worker.log"
  echo "RM_MANAGEMENT_RUNTIME_REAL_REPORT_PUBLICATION_PASS"
fi
qualify "$new" "/rm" "$old" new-contracts
test "$(sha256sum "$jar" | cut -d ' ' -f1)" = "$jar_digest"
echo "RM_HOSTNAME_MIGRATION_INGRESS_PASS mode=$mode"
