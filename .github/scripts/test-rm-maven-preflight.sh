#!/usr/bin/env bash
set -euo pipefail
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin" "$work/project"
touch "$work/project/pom.xml"
cd "$work/project"
cat > "$work/bin/mvn" <<'MOCK'
#!/usr/bin/env bash
set -eu
n=$(cat "$MOCK_COUNT")
n=$((n+1)); echo "$n" > "$MOCK_COUNT"
[[ ! -e target ]] || exit 98
mkdir target
expected='-B -ntp'
if [[ "$n" != 1 ]]; then expected+=' -U'; fi
case "${MOCK_PREFLIGHT_MODE:-test-compile}" in
  skip-tests) expected+=' -DskipTests test' ;;
  verify-skip-tests) expected+=' -DskipTests verify' ;;
  verify-test-runtime) expected+=' -DskipTests verify org.apache.maven.plugins:maven-dependency-plugin:3.9.0:get -Dartifact=org.apache.maven.surefire:surefire-junit-platform:3.5.6 -Dtransitive=true org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath -Dmdep.includeScope=test'; expected+=" -Dmdep.outputFile=$RUNNER_TEMP/rm-maven-runtime-classpath.txt" ;;
  test-compile) expected+=' test-compile' ;;
  *) exit 97 ;;
esac
[[ "$*" == "$expected" ]] || exit 99
if [[ "$MOCK_MODE" == compile ]]; then
  echo '[ERROR] Compilation failure'; exit 7
fi
if [[ "$MOCK_MODE" == missing ]]; then
  echo '[ERROR] Could not find artifact p in central (https://repo.maven.apache.org/maven2)'; exit 9
fi
if [[ "$MOCK_MODE" == recover || "$MOCK_MODE" == unavailable || "$MOCK_MODE" == timeout ]]; then
  [[ "$n" == 3 ]] && exit 0
fi
if [[ "$MOCK_MODE" == late-recover && "$n" == 6 ]]; then exit 0; fi
if [[ "$MOCK_MODE" == noncentral ]]; then
  echo '[ERROR] Could not transfer artifact p from/to other: status code: 429'; exit 10
fi
if [[ "$MOCK_MODE" == unavailable ]]; then
  echo '[ERROR] Could not transfer artifact p from/to central (https://repo.maven.apache.org/maven2): status code: 503'; exit 8
fi
if [[ "$MOCK_MODE" == timeout ]]; then
  echo '[ERROR] Could not transfer artifact p from/to central (https://repo.maven.apache.org/maven2): Read timed out'; exit 8
fi
echo '[ERROR] Could not transfer artifact p from/to central (https://repo.maven.apache.org/maven2): status code: 429, reason phrase: Too Many Requests (429)'
exit 8
MOCK
cat > "$work/bin/sleep" <<'MOCK'
#!/usr/bin/env bash
printf '%s\n' "$1" >> "$MOCK_DELAYS"
MOCK
chmod +x "$work/bin/"*
export PATH="$work/bin:$PATH" RUNNER_TEMP="$work"
export MOCK_COUNT="$work/count" MOCK_DELAYS="$work/delays"
run_case() {
  export MOCK_MODE="$1"
  echo 0 > "$MOCK_COUNT"; : > "$MOCK_DELAYS"
  local rc=0
  bash "$script_dir/rm-maven-preflight.sh" "${MOCK_PREFLIGHT_MODE:-test-compile}" > "$work/output" 2>&1 || rc=$?
  [[ "$rc" == "$2" && "$(cat "$MOCK_COUNT")" == "$3" ]]
  [[ "$(wc -l < "$MOCK_DELAYS")" -eq $(($3-1)) ]]
  local delay base=30
  while read -r delay; do
    (( delay >= base && delay <= base + 15 ))
    base=$((base*2))
    if (( base > 120 )); then base=120; fi
  done < "$MOCK_DELAYS"
}
unset MOCK_PREFLIGHT_MODE
run_case recover 0 3
run_case exhausted 8 6
run_case compile 7 1
run_case unavailable 0 3
run_case timeout 0 3
run_case missing 9 1
export MOCK_PREFLIGHT_MODE=skip-tests
run_case recover 0 3
run_case compile 7 1
export MOCK_PREFLIGHT_MODE=verify-skip-tests
run_case recover 0 3
run_case exhausted 8 6
run_case compile 7 1
run_case missing 9 1
run_case late-recover 0 6
run_case noncentral 10 1
export MOCK_PREFLIGHT_MODE=verify-test-runtime
run_case recover 0 3
run_case exhausted 8 6
run_case compile 7 1
run_case missing 9 1
run_case noncentral 10 1
printf 'Maven preflight: 19/19 mock cases passed\n'
